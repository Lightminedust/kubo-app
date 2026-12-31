package com.kubo.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.privilege.Privilege;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.OnlyReading;
import com.kubo.model.files.Account;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.FileText;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.tools.PackageManager;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

/**
 * Reads and changes the server's files over an open connection, and runs commands typed by the user.
 * Every command goes into the session history. Methods block: call them off the UI thread.
 */
public final class FileBrowser {

    private static final Duration QUICK = Duration.ofSeconds(15);
    private static final Duration SAVE = Duration.ofSeconds(60);
    /** Enough for most folders. A larger one is counted when somebody asks for it. */
    private static final Duration IN_PASSING = Duration.ofSeconds(5);
    // Copying, moving across disks or deleting a large folder can take a while.
    private static final Duration LONG = Duration.ofMinutes(10);
    /** A search ends by itself a little before. */
    private static final Duration SEARCH = Duration.ofSeconds(60);
    // Packages install while the package manager updates its lists first.
    private static final Duration INSTALL = Duration.ofMinutes(8);

    private final ServerConnection connection;
    private final CommandService commands;
    private final List<Consumer<CommandEntry>> listeners = new CopyOnWriteArrayList<>();

    /**
     * The session's root state, or null when this browser can never act as root. Read at every call, because the
     * user may turn root on and off while the window is open.
     */
    private com.kubo.privilege.RootSession root;

    /**
     * Gives this browser the session's root state, so file operations can run as root while root mode is on.
     */
    public void setRootSession(com.kubo.privilege.RootSession root) {
        this.root = root;
    }

    /**
     * True when the next command should run as root: root mode is on and the password, if one is needed, is here.
     */
    public boolean elevated() {
        return root != null && root.isElevated() && root.privilege() != null
                && root.privilege().available() && !root.privilege().needsPassword();
    }

    /**
     * Runs an already-formed sudo check, so the UI can tell whether the password is right before anything real
     * happens. Never recorded: the history has no business holding a password check.
     */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), QUICK);
    }

    /** The connection this browser reads and writes through. */
    /** Where what is asked of this server is kept. */
    public CommandService commands() {
        return commands;
    }

    /** The root state of this server, null when nobody gave it one. */
    public com.kubo.privilege.RootSession root() {
        return root;
    }

    public ServerConnection connection() {
        return connection;
    }

    public FileBrowser(ServerConnection connection, CommandService commands) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
    }

    public String target() {
        return connection.target().toString();
    }

    /**
     * Receives each command this browser sends on its own (not the ones typed by the user), once finished,
     * on the thread that ran it.
     */
    public void addListener(Consumer<CommandEntry> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * The connected user: id, name, groups and home folder.
     */
    public Optional<Account> account() {
        return FileCommands.parseAccount(askAccount());
    }

    /**
     * The same, for whoever would conclude from an empty answer that the account has no home.
     *
     * @throws com.kubo.command.NoAnswer when the server did not answer
     */
    public Optional<Account> accountAnswered() {
        return FileCommands.parseAccount(askAccount().answered());
    }

    private CommandEntry askAccount() {
        return OnlyReading.of(() -> run(FileCommands.ACCOUNT, Origin.FILES));
    }

    /**
     * GNU tools Kubo needs that the server lacks (BusyBox, BSD, macOS…); empty on a regular Linux server.
     */
    public List<String> missingGnuTools() {
        return FileCommands.parseMissingTools(OnlyReading.of(() -> run(FileCommands.GNU_TOOLS, Origin.FILES)));
    }

    public DirectoryListing list(String path) {
        return OnlyReading.of(() -> listNow(path));
    }

    private DirectoryListing listNow(String path) {
        CommandEntry entry = run(ListingParser.command(path), Origin.FILES);
        if (!entry.ran()) {
            return DirectoryListing.unread(path, entry.error());
        }
        return ListingParser.parse(path, entry.output(), entry.error());
    }

    /**
     * Total size of everything under a path, empty when it cannot be measured in time.
     */
    public OptionalLong measure(String path) {
        return OnlyReading.of(() -> measureNow(path));
    }

    private OptionalLong measureNow(String path) {
        CommandEntry entry = run("du -sb -- " + ShellQuote.quote(path) + " 2>/dev/null | cut -f1", Origin.FILES);
        String value = entry.output().strip();
        try {
            return entry.ran() && !value.isEmpty() ? OptionalLong.of(Long.parseLong(value)) : OptionalLong.empty();
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    /** The size of a file, links followed, empty when it cannot be read. */
    public OptionalLong sizeOf(String path) {
        return OnlyReading.of(() -> sizeOfNow(path));
    }

    private OptionalLong sizeOfNow(String path) {
        CommandEntry entry = run("stat -L -c %s -- " + ShellQuote.quote(path), Origin.FILES);
        String value = entry.output().strip();
        try {
            return entry.success() && !value.isEmpty() ? OptionalLong.of(Long.parseLong(value)) : OptionalLong.empty();
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    /**
     * Receives a file or a folder of another server into a folder of this one. What the other server sends is
     * streamed straight into what this one writes, through this computer and never onto its disk; it lands under a
     * hidden name and takes its own only once whole, as an upload does.
     *
     * @param size     the file's size, for a file; ignored for a folder
     * @param onSent   bytes received here so far
     * @return how the writing here went; what went wrong over there is added to its error
     */
    public CommandEntry receiveFrom(FileBrowser from, RemoteEntry entry, long size, String folder, String name,
                                    UploadCommands.Conflict conflict, LongConsumer onSent, BooleanSupplier cancelled) {
        PipedInputStream input = new PipedInputStream(1024 * 1024);
        // Over: the other server is told to stop. Drained: this side has it whole, what still comes (the padding
        // at the end of a tar) is read and dropped, so the other server's own exit says whether it read it all.
        java.util.concurrent.atomic.AtomicBoolean over = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean drained = new java.util.concurrent.atomic.AtomicBoolean();
        CommandEntry[] sent = {null};
        Thread producer;
        try {
            PipedOutputStream pipe = new PipedOutputStream(input);
            OutputStream sink = new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    if (!drained.get()) {
                        pipe.write(b);
                    }
                }

                @Override
                public void write(byte[] bytes, int offset, int length) throws IOException {
                    if (!drained.get()) {
                        pipe.write(bytes, offset, length);
                    }
                }

                @Override
                public void flush() throws IOException {
                    if (!drained.get()) {
                        pipe.flush();
                    }
                }
            };
            producer = new Thread(() -> {
                try (pipe) {
                    sent[0] = from.readInto(entry.isDirectory() ? DownloadCommands.folder(entry.path())
                                    : DownloadCommands.file(entry.path()), sink, received -> { },
                            () -> over.get() || cancelled.getAsBoolean(), QUICK, Origin.FILES);
                } catch (IOException | RuntimeException e) {
                    if (sent[0] == null) {
                        sent[0] = localFailure(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    }
                }
            }, "kubo-send");
            producer.setDaemon(true);
            producer.start();
        } catch (IOException e) {
            return localFailure(e.getMessage());
        }
        try {
            String command = entry.isDirectory() ? UploadCommands.folderFromServer(folder, name, conflict)
                    : UploadCommands.file(folder, name, size, conflict);
            CommandEntry written = run(command, input, onSent, cancelled, LONG, Origin.FILES);
            if (written.success()) {
                drained.set(true);
                producer.join(30_000);
            }
            over.set(true);
            closeQuietly(input);
            producer.join(10_000);
            CommandEntry read = sent[0];
            String problems = read == null ? "" : DownloadCommands.problems(read.error());
            if (!written.success() && !problems.isBlank()) {
                return new CommandEntry(written.executedAt(), written.command(), written.asRoot(), written.exitCode(),
                        written.output(), problems + '\n' + written.error(),
                        written.duration());
            }
            if (written.success() && (read == null || !read.success())) {
                // Written whole here, but the other server stopped before the end or skipped what it could not
                // read: kept, and said, so a move never takes the original away.
                return new CommandEntry(written.executedAt(), written.command(), written.asRoot(),
                        FileCommands.PARTIAL_EXIT, written.output(),
                        problems.isBlank() ? t("not all of it could be read over there") : problems,
                        written.duration());
            }
            return written;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return localFailure(t("Interrupted"));
        } finally {
            over.set(true);
            closeQuietly(input);
        }
    }

    public FileText read(String path) {
        return OnlyReading.of(() -> readNow(path));
    }

    private FileText readNow(String path) {
        return FileCommands.parseRead(path, run(FileCommands.read(path), Origin.FILES));
    }

    /** Reads a file only to look at it: larger files are allowed than for editing. */
    public FileText readToLook(String path) {
        return OnlyReading.of(() -> readToLookNow(path));
    }

    private FileText readToLookNow(String path) {
        return FileCommands.parseRead(path, run(FileCommands.readToLook(path), null, SAVE, Origin.FILES));
    }

    /**
     * What the server says of a script being written: its shell's syntax check, its programs and paths, what
     * runs it, shellcheck's findings and the commands known. The text checked is the one given, saved or not;
     * nothing of it runs.
     */
    public com.kubo.shell.ScriptCheck.Result checkScript(String path, String interpreter, List<String> programs,
                                                        List<String> paths, String text) {
        CommandEntry entry = run(com.kubo.shell.ScriptCheck.command(path, interpreter, programs, paths),
                text.getBytes(StandardCharsets.UTF_8), SAVE, Origin.FILES);
        return entry.output().contains("@@end") ? com.kubo.shell.ScriptCheck.parse(entry.output())
                : com.kubo.shell.ScriptCheck.Result.NONE;
    }

    /**
     * What the server says of a configuration file and of everything it names, in one round trip that changes
     * nothing; the text checked is the one given, saved or not.
     */
    public com.kubo.conf.ConfCheck.Result checkConf(com.kubo.conf.ConfReading reading, String path, String text) {
        com.kubo.conf.ConfCheck.Session session = new com.kubo.conf.ConfCheck.Session(
                connection.target().username(), connection.target().port(), connection.keyFingerprint().isPresent());
        CommandEntry entry = run(com.kubo.conf.ConfCheck.command(reading, path, session),
                text.getBytes(StandardCharsets.UTF_8), SAVE, Origin.FILES);
        return entry.output().contains("@@end") ? com.kubo.conf.ConfCheck.parse(reading, entry.output())
                : com.kubo.conf.ConfCheck.Result.NONE;
    }

    /** How Kubo signed in on this server: whom as, on which port, with a key or a password. */
    public com.kubo.conf.ConfCheck.Session signedIn() {
        return OnlyReading.of(() -> signedInNow());
    }

    private com.kubo.conf.ConfCheck.Session signedInNow() {
        return new com.kubo.conf.ConfCheck.Session(connection.target().username(), connection.target().port(),
                connection.keyFingerprint().isPresent());
    }

    /** A saved configuration tested by its program and, when the test passes, read again by it. */
    public com.kubo.conf.ConfApply.Outcome applyConf(com.kubo.conf.ConfKind kind, String path) {
        CommandEntry entry = run(com.kubo.conf.ConfApply.command(kind, path), null, LONG, Origin.FILES);
        return com.kubo.conf.ConfApply.parse(entry.output());
    }

    /** What a command that only reads says; empty when it could not be asked. */
    public String look(String command) {
        CommandEntry entry = run(command, null, SAVE, Origin.FILES);
        return entry.success() ? entry.output() : "";
    }

    /** The settings of Docker itself, taken by it or put back as they were. */
    public CommandEntry engine(String before, String text, boolean crlf, Optional<String> expectedVersion) {
        return run(com.kubo.docker.EngineCommands.apply(before, text, expectedVersion), FileCommands.encode(text, crlf), LONG, Origin.FILES);
    }

    /** A command of the configuration workbench: a restart, a link made. */
    public CommandEntry confAction(String command) {
        return run(command, null, LONG, Origin.FILES);
    }

    /** The last lines of a file, such as the log a scheduled script writes. */
    public CommandEntry tail(String path, int lines) {
        return OnlyReading.of(() -> tailNow(path, lines));
    }

    private CommandEntry tailNow(String path, int lines) {
        return run("tail -n " + Math.max(1, Math.min(500, lines)) + " -- " + ShellQuote.quote(path), Origin.FILES);
    }

    /**
     * The last lines of a file in an account's home folder, the server finding that folder: what {@code $HOME/x}
     * means in that account's crontab, whoever Kubo runs as.
     */
    public CommandEntry tailInHome(String account, String path, int lines) {
        return OnlyReading.of(() -> tailInHomeNow(account, path, lines));
    }

    private CommandEntry tailInHomeNow(String account, String path, int lines) {
        if (account == null || !account.matches("[a-z_][a-z0-9_.-]*\\$?")) {
            throw new IllegalArgumentException("not an account name: " + account);
        }
        return run("tail -n " + Math.max(1, Math.min(500, lines)) + " -- ~" + account + "/" + ShellQuote.quote(path),
                Origin.FILES);
    }

    /** The scheduled tasks, read and changed with this browser's root state as it is now. */
    public com.kubo.tasks.TaskService tasks() {
        return new com.kubo.tasks.TaskService(connection, commands, elevated() ? root.privilege() : null);
    }

    /** The schema and row counts of an SQLite database, opened read-only on the server. */
    public CommandEntry sqlite(String path) {
        return run(FileCommands.sqlite(path), null, SAVE, Origin.FILES);
    }

    /**
     * Saves a text over the file. Fails with {@link FileCommands#CHANGED_EXIT} when the file changed since
     * {@code expectedVersion}; on success the output is the new version.
     */
    public CommandEntry write(String path, String text, boolean crlf, Optional<String> expectedVersion) {
        byte[] bytes = FileCommands.encode(text, crlf);
        return run(FileCommands.write(path, bytes.length, expectedVersion), bytes, SAVE, Origin.FILES);
    }

    /** Deletes several entries for good, stopping at the first command that fails. */
    public CommandEntry deleteAll(List<RemoteEntry> entries) {
        CommandEntry last = null;
        for (int from = 0; from < entries.size(); from += 200) {
            last = run(FileCommands.deleteAll(entries.subList(from, Math.min(entries.size(), from + 200))), null, LONG,
                    Origin.FILES);
            if (!last.success()) {
                return last;
            }
        }
        return last;
    }

    public CommandEntry delete(RemoteEntry entry) {
        return run(FileCommands.delete(entry), null, LONG, Origin.FILES);
    }

    /**
     * @param destination the full path of the copy, which must not exist yet
     */
    public CommandEntry copy(String source, String destination) {
        return run(FileCommands.copy(source, destination), null, LONG, Origin.FILES);
    }

    /**
     * Moves or renames; {@code destination} is the full new path, which must not exist yet.
     */
    public CommandEntry move(String source, String destination) {
        return run(FileCommands.move(source, destination), null, LONG, Origin.FILES);
    }

    public CommandEntry changeMode(String path, PermissionMode mode) {
        return run(FileCommands.changeMode(path, mode), Origin.FILES);
    }

    public CommandEntry createFolder(String path) {
        return run(FileCommands.createFolder(path), Origin.FILES);
    }

    public CommandEntry createFile(String path) {
        return run(FileCommands.createFile(path), Origin.FILES);
    }

    /**
     * Sends a local file or folder into a folder of the server. Folders travel as one tar stream.
     * On success the output is the path the upload ended at.
     *
     * @param onSent    bytes sent so far, out of {@link #uploadBytes}
     * @param cancelled checked while sending
     */
    public CommandEntry upload(LocalScan scan, String folder, String name, UploadCommands.Conflict conflict,
                               LongConsumer onSent, BooleanSupplier cancelled) {
        if (!scan.isDirectory()) {
            try (InputStream input = Files.newInputStream(scan.root())) {
                return run(UploadCommands.file(folder, name, scan.totalBytes(), conflict), input, onSent, cancelled,
                        LONG, Origin.FILES);
            } catch (IOException e) {
                return localFailure(t("Cannot read {0}: {1}", scan.root(), e.getMessage()));
            }
        }
        // The archive is written by a second thread straight into the command's input.
        PipedInputStream input = new PipedInputStream(256 * 1024);
        String[] producerError = {null};
        Thread producer;
        try {
            PipedOutputStream pipe = new PipedOutputStream(input);
            producer = new Thread(() -> writeArchive(scan, pipe, producerError), "kubo-tar");
            producer.setDaemon(true);
            producer.start();
        } catch (IOException e) {
            return localFailure(e.getMessage());
        }
        try {
            CommandEntry entry = run(UploadCommands.folder(folder, name, scan.items().size(), conflict), input, onSent,
                    cancelled, LONG, Origin.FILES);
            closeQuietly(input);
            producer.join(5_000);
            if (!entry.success() && producerError[0] != null) {
                return new CommandEntry(entry.executedAt(), entry.command(), entry.asRoot(), entry.exitCode(),
                        entry.output(), producerError[0] + "\n" + entry.error(), entry.duration());
            }
            return entry;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return localFailure(t("Interrupted"));
        } finally {
            closeQuietly(input);
        }
    }

    /**
     * Saves a file or folder of the server into a local folder under {@code name}. It is written aside first
     * (a hidden ".kubo-part" file or ".kubo-download" folder) and only takes its name once complete, so a cancelled
     * or broken download leaves nothing behind.
     *
     * @param replace   overwrite a local file of the same name; folders are never replaced
     * @param onReceived bytes received so far
     */
    public Download download(RemoteEntry entry, Path folder, String name, boolean replace, LongConsumer onReceived,
                             BooleanSupplier cancelled) {
        Path target = folder.resolve(name);
        return entry.isDirectory()
                ? downloadFolder(entry, folder, target, onReceived, cancelled)
                : downloadFile(entry, folder, target, replace, onReceived, cancelled);
    }

    private Download downloadFile(RemoteEntry entry, Path folder, Path target, boolean replace, LongConsumer onReceived,
                                  BooleanSupplier cancelled) {
        Path part = folder.resolve("." + target.getFileName() + ".kubo-part");
        CommandEntry result;
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(part))) {
            result = readInto(DownloadCommands.file(entry.path()), out, onReceived, cancelled, QUICK,
                    Origin.FILES);
        } catch (IOException e) {
            deleteQuietly(part);
            return Download.failed(t("Cannot write {0}: {1}", part, e.getMessage()));
        }
        try {
            if (cancelled.getAsBoolean() || result.error().equals("Cancelled")) {
                deleteQuietly(part);
                return Download.cancelledByUser();
            }
            var announced = DownloadCommands.announced(result.error());
            if (!result.success() || announced.isEmpty() || announced.get().size() != Files.size(part)) {
                deleteQuietly(part);
                String problem = DownloadCommands.problems(result.error());
                return Download.failed(problem.isEmpty() ? t("Download incomplete, nothing was kept") : problem);
            }
            if (replace) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(part, target);
            }
            if (announced.get().modified() > 0) {
                Files.setLastModifiedTime(target, FileTime.fromMillis(announced.get().modified() * 1000));
            }
            return new Download(target, "", false, 0, 0);
        } catch (IOException e) {
            deleteQuietly(part);
            return Download.failed(t("Cannot save {0}: {1}", target, e.getMessage()));
        }
    }

    private Download downloadFolder(RemoteEntry entry, Path folder, Path target, LongConsumer onReceived,
                                    BooleanSupplier cancelled) {
        Path temporary;
        try {
            temporary = Files.createTempDirectory(folder, ".kubo-download-");
        } catch (IOException e) {
            return Download.failed(t("Cannot write in {0}: {1}", folder, e.getMessage()));
        }
        try {
            TarExtractor extractor = new TarExtractor(temporary);
            CommandEntry result;
            try (extractor) {
                result = readInto(DownloadCommands.folder(entry.path()), extractor, onReceived,
                        cancelled, QUICK, Origin.FILES);
            }
            if (cancelled.getAsBoolean() || result.error().equals("Cancelled")) {
                return Download.cancelledByUser();
            }
            String problems = DownloadCommands.problems(result.error());
            // tar exits with an error when some entries were unreadable, yet the archive it sent is complete.
            if (!extractor.finished() || extractor.rootName() == null) {
                return Download.failed(problems.isEmpty() ? t("Download incomplete, nothing was kept") : problems);
            }
            Path root = temporary.resolve(extractor.rootName());
            if (!Files.isDirectory(root)) {
                return Download.failed(t("The server sent no folder"));
            }
            Files.move(root, target);
            int unreadable = (int) problems.lines().filter(line -> line.contains("Cannot") || line.contains("denied")).count();
            return new Download(target, "", false, unreadable + extractor.skipped(), extractor.renamed());
        } catch (IOException e) {
            return Download.failed(t("Cannot save {0}: {1}", target, e.getMessage()));
        } finally {
            deleteTree(temporary);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A leftover hidden part file is harmless.
        }
    }

    private static void deleteTree(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(FileBrowser::deleteQuietly);
        } catch (IOException ignored) {
            // Best effort: only a hidden temporary folder can remain.
        }
    }

    /**
     * Bytes {@link #upload} will send for a scan.
     */
    public static long uploadBytes(LocalScan scan) {
        return scan.isDirectory() ? scan.tarBytes() : scan.totalBytes();
    }

    private static void writeArchive(LocalScan scan, PipedOutputStream pipe, String[] error) {
        try (pipe) {
            TarWriter tar = new TarWriter(pipe);
            for (LocalScan.Item item : scan.items()) {
                if (item.directory()) {
                    tar.directory(LocalScan.tarPath(item), item.modified());
                } else {
                    try (InputStream content = Files.newInputStream(item.path())) {
                        tar.file(LocalScan.tarPath(item), item.size(), item.modified(), content);
                    }
                }
            }
            tar.finish();
        } catch (IOException e) {
            // Either a local file could not be read, or the upload stopped reading (cancelled or refused).
            error[0] = "Local: " + e.getMessage();
        }
    }

    private static CommandEntry localFailure(String reason) {
        return new CommandEntry(Instant.now(), "(local)", false, CommandEntry.NOT_RUN, "", reason, Duration.ZERO);
    }

    private static void closeQuietly(InputStream input) {
        try {
            input.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    // Archives

    /** Which programs archives and properties use the server has; unknown when it would not say. */
    public ServerTools tools() {
        return OnlyReading.of(() -> toolsNow());
    }

    private ServerTools toolsNow() {
        CommandEntry entry = run(ServerTools.PROBE, Origin.FILES);
        return entry.success() ? ServerTools.parse(entry.output()) : ServerTools.unknown();
    }

    /**
     * Lists an archive without extracting anything, counting its entries as they arrive.
     *
     * @param packed the archive's size, which says whether gzip's count of what it holds can be trusted
     */
    public ArchiveListing listArchive(ArchiveSource source, long packed, IntConsumer onCount, BooleanSupplier cancelled) {
        ArchiveReader reader = new ArchiveReader(onCount);
        CommandEntry entry = readInto(ArchiveCommands.list(source), reader, received -> { }, cancelled, LONG,
                Origin.FILES);
        if (cancelled.getAsBoolean() || entry.error().equals("Cancelled")) {
            return ArchiveListing.failed(t("Cancelled"));
        }
        String name = source.member() == null ? RemoteEntry.folder(source.diskPath()).name() : source.member().name();
        return reader.finish(name, packed, entry);
    }

    /**
     * Reads a file of an archive to look at it, straight out of the archive: its start or, with {@code end}, its
     * end, {@link FileCommands#MAX_READ_BYTES} at most.
     *
     * @param treePath where it shows in the tree
     */
    public FileText readMember(ArchiveSource source, String engine, ArchiveMember member, String treePath,
                               boolean end) {
        long most = FileCommands.MAX_READ_BYTES;
        CommandEntry entry = run(ArchiveCommands.read(source, engine, member, most, end), null, LONG, Origin.FILES);
        return ArchiveCommands.parseText(treePath, entry, most, end, member.sizeKnown() ? member.size() : -1);
    }

    /**
     * Saves a file of an archive on this computer, straight out of the archive, written aside first as a download
     * is, so a stopped one leaves nothing.
     */
    public Download downloadMember(ArchiveSource source, String engine, ArchiveMember member, Path folder, String name,
                                   boolean replace, LongConsumer onReceived, BooleanSupplier cancelled) {
        Path target = folder.resolve(name);
        Path part = folder.resolve("." + name + ".kubo-part");
        CommandEntry result;
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(part))) {
            result = readInto(ArchiveCommands.stream(source, engine, member), out, onReceived, cancelled, LONG,
                    Origin.FILES);
        } catch (IOException e) {
            deleteQuietly(part);
            return Download.failed(t("Cannot write {0}: {1}", part, e.getMessage()));
        }
        try {
            if (cancelled.getAsBoolean() || result.error().equals("Cancelled")) {
                deleteQuietly(part);
                return Download.cancelledByUser();
            }
            long size = Files.size(part);
            if (!result.success() || member.sizeKnown() && member.size() != size) {
                deleteQuietly(part);
                String problem = DownloadCommands.problems(result.error());
                return Download.failed(problem.isEmpty() ? t("Download incomplete, nothing was kept") : problem);
            }
            if (replace) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(part, target);
            }
            if (member.modified().getEpochSecond() > 0) {
                Files.setLastModifiedTime(target, FileTime.from(member.modified()));
            }
            return new Download(target, "", false, 0, 0);
        } catch (IOException e) {
            deleteQuietly(part);
            return Download.failed(t("Cannot save {0}: {1}", target, e.getMessage()));
        }
    }

    /**
     * Extracts on the server, a line per entry into {@code lines} as it goes. The result and a refusal for want of
     * room come as marks in {@code lines}, see {@link ArchiveCommands#parseResult}.
     */
    public CommandEntry extract(ArchiveSource source, String engine, ArchiveCommands.Extraction what, JobLines lines,
                                BooleanSupplier cancelled) {
        CommandEntry entry = readInto(ArchiveCommands.extract(source, engine, what), lines, received -> { }, cancelled,
                LONG, Origin.FILES);
        lines.finish();
        return entry;
    }

    /** Packs entries of a folder into a new archive, a line per entry into {@code lines} as it goes. */
    public CommandEntry compress(String folder, List<String> names, String output, ArchiveFormat format,
                                 boolean replace, JobLines lines, BooleanSupplier cancelled) {
        CommandEntry entry = readInto(ArchiveCommands.compress(folder, names, output, format, replace), lines,
                received -> { }, cancelled, LONG, Origin.FILES);
        lines.finish();
        return entry;
    }

    /** Reads an archive to its end without writing anything, to tell whether it is whole. */
    public ArchiveCommands.Test test(ArchiveSource source, String engine, BooleanSupplier cancelled) {
        ByteArrayOutputStream counted = new ByteArrayOutputStream();
        CommandEntry raw = readInto(ArchiveCommands.test(source, engine), counted, received -> { }, cancelled, LONG,
                Origin.FILES);
        if (cancelled.getAsBoolean() || raw.error().equals("Cancelled")) {
            return new ArchiveCommands.Test(false, OptionalLong.empty(), t("Cancelled"));
        }
        return ArchiveCommands.parseTest(new CommandEntry(raw.executedAt(), raw.command(), raw.asRoot(),
                raw.exitCode(), counted.toString(StandardCharsets.UTF_8), raw.error(), raw.duration()));
    }

    /**
     * Measures entries before they are packed: their bytes, how many, what cannot be read, the room there is, and
     * whether the archive's name is taken.
     */
    public Optional<ArchiveCommands.Measure> measure(String folder, List<String> names, String destination,
                                                     String output) {
        return ArchiveCommands.parseMeasure(run(ArchiveCommands.measure(folder, names, destination, output), null, SAVE,
                Origin.FILES));
    }

    // Properties

    /** Everything about a path in one round trip, see {@link FileFacts#command}. */
    public CommandEntry facts(String path) {
        return OnlyReading.of(() -> factsNow(path));
    }

    private CommandEntry factsNow(String path) {
        return run(FileFacts.command(path), null, SAVE, Origin.FILES);
    }

    /** What a folder weighs, looked at in passing: {@link FolderSize} says when these few seconds were not enough. */
    public CommandEntry weigh(String path) {
        return OnlyReading.of(() -> sized(path, IN_PASSING, false, QUICK));
    }

    /** What a folder weighs however long it takes, and what in it weighs the most. */
    public CommandEntry folderSize(String path) {
        return OnlyReading.of(() -> sized(path, LONG.minusMinutes(1), true, LONG));
    }

    private CommandEntry sized(String path, Duration given, boolean inside, Duration timeout) {
        return saying(FolderSize.command(path, given.toSeconds(), inside), FolderSize.said(path, inside), timeout);
    }

    /** What every entry of a folder weighs, by path; empty when it was not read. */
    public java.util.Map<String, Long> weighEach(String path) {
        return OnlyReading.of(() -> {
            CommandEntry entry = saying(FolderSize.eachCommand(path, SAVE.toSeconds() - 5), FolderSize.said(path, true), SAVE);
            return FolderSize.each(path, entry.output());
        });
    }

    /** Runs a script, told in the journal by the one command that says the same. */
    private CommandEntry saying(String command, String said, Duration timeout) {
        CommandEntry raw;
        boolean asRoot = elevated();
        if (asRoot) {
            Privilege.Command wrapped = root.privilege().asRoot(command);
            raw = connection.exec(wrapped.command(), wrapped.input(), timeout);
        } else {
            raw = connection.exec(command, null, timeout);
        }
        return record(new CommandEntry(raw.executedAt(), said, asRoot, raw.exitCode(), raw.output(), raw.error(),
                raw.duration()), Origin.FILES);
    }

    /** What the folders of this server are for; empty when it did not answer. */
    public Optional<com.kubo.model.files.PlaceBook> places() {
        return OnlyReading.of(() -> {
            CommandEntry entry = saying(Places.COMMAND, "systemctl show; docker inspect; crontab -l; df", SAVE);
            return entry.ran() ? Optional.of(Places.parse(entry.output())) : Optional.empty();
        });
    }

    /** The first lines of a file, or its last ones. */
    public Peek peek(String path, boolean end) {
        return OnlyReading.of(() -> {
            CommandEntry entry = saying(Peek.command(path, end), Peek.said(path, end), QUICK);
            return Peek.parse(entry.output(), entry.ran());
        });
    }

    /** The bytes of a small file, to show a picture beside the tree; empty when it could not be read whole. */
    public Optional<byte[]> bytes(String path, long most) {
        return OnlyReading.of(() -> {
            String quoted = ShellQuote.quote(path);
            String command = "[ \"$(stat -L -c %s -- " + quoted + ")\" -le " + most + " ] && base64 -w 0 -- " + quoted;
            Privilege.Command wrapped = elevated() ? root.privilege().asRoot(command) : null;
            CommandEntry raw = wrapped == null ? connection.exec(command, null, SAVE)
                    : connection.exec(wrapped.command(), wrapped.input(), SAVE);
            // The picture itself is no line of a journal.
            record(new CommandEntry(raw.executedAt(), command, wrapped != null, raw.exitCode(), "", raw.error(),
                    raw.duration()), Origin.FILES);
            if (!raw.success() || raw.output().isBlank()) {
                return Optional.empty();
            }
            try {
                return Optional.of(java.util.Base64.getDecoder().decode(raw.output().strip()));
            } catch (IllegalArgumentException cut) {
                return Optional.empty();
            }
        });
    }

    /** Files under a folder by what they hold, what they weigh or when they changed. */
    public FileSearch.Result search(FileSearch.Ask ask, String folder, String text) {
        return OnlyReading.of(() -> {
            CommandEntry entry = saying(FileSearch.command(ask, folder, text), FileSearch.said(ask, folder, text), SEARCH);
            return FileSearch.parse(ask, entry.output(), entry.error(), entry.ran());
        });
    }

    // The trash

    /** How throwing entries away went: the last command sent, and each path. */
    public record ThrownAway(CommandEntry entry, List<Trash.Went> went) {
    }

    /** Moves these to the account's trash, on the disk each is on. */
    public ThrownAway throwAway(List<String> paths) {
        List<Trash.Went> went = new java.util.ArrayList<>();
        CommandEntry last = null;
        for (String command : Trash.put(paths)) {
            last = saying(command, "mv -- " + (paths.size() == 1 ? ShellQuote.quote(paths.get(0))
                    : paths.size() + " entries") + " ~/.local/share/Trash/files/", LONG);
            went.addAll(Trash.went(last.output()));
            if (!last.ran()) {
                break;
            }
        }
        return new ThrownAway(last, went);
    }

    /** What is in the trash, the last thrown first; empty when the server did not answer. */
    public Optional<List<Trash.Thrown>> trash() {
        return OnlyReading.of(() -> {
            CommandEntry entry = saying(Trash.LIST, "ls -l ~/.local/share/Trash/files", SAVE);
            return entry.ran() && entry.output().contains("@@end") ? Optional.of(Trash.list(entry.output().replace("@@end\n", "")))
                    : Optional.empty();
        });
    }

    /** Puts one thing of the trash back where it was. */
    public CommandEntry putBack(List<Trash.Thrown> things) {
        String said = things.size() == 1 ? "mv -T -- " + ShellQuote.quote(things.get(0).trash() + "/files/"
                + things.get(0).name()) + " " + ShellQuote.quote(things.get(0).path())
                : "mv -- ~/.local/share/Trash/files/(" + things.size() + ")";
        CommandEntry wrong = null;
        CommandEntry last = null;
        for (String command : Trash.back(things)) {
            last = saying(command, said, LONG);
            if (!last.success() && wrong == null) {
                wrong = last;
            }
            if (!last.ran()) {
                break;
            }
        }
        return wrong == null ? last : wrong;
    }

    /** Takes these out of the trash for good. */
    public CommandEntry emptyTrash(List<Trash.Thrown> things) {
        CommandEntry last = null;
        for (int from = 0; from < things.size(); from += 300) {
            List<Trash.Thrown> part = things.subList(from, Math.min(things.size(), from + 300));
            last = saying(Trash.empty(part), "rm -rf -- ~/.local/share/Trash/files/" + (things.size() == 1
                    ? ShellQuote.quote(things.get(0).name()) : "(" + things.size() + ")"), LONG);
            if (!last.success()) {
                return last;
            }
        }
        return last;
    }

    /** A fingerprint of a file: sha256, sha1 or md5. */
    public CommandEntry fingerprint(String path, String algorithm) {
        return OnlyReading.of(() -> fingerprintNow(path, algorithm));
    }

    private CommandEntry fingerprintNow(String path, String algorithm) {
        return run(FileFacts.sum(path, algorithm), null, LONG, Origin.FILES);
    }

    /**
     * A fingerprint of a file of an archive, read straight out of it; empty when it could not be read whole.
     */
    public Optional<String> fingerprintMember(ArchiveSource source, String engine, ArchiveMember member,
                                              String algorithm) {
        CommandEntry entry = run(ArchiveCommands.sum(source, engine, member, algorithm), null, LONG, Origin.FILES);
        String sum = entry.output().strip();
        return entry.success() && !entry.error().contains("@@BROKEN") && sum.matches("[0-9a-f]{32,64}")
                ? Optional.of(sum) : Optional.empty();
    }

    /** Entries under a folder whose name holds the text, see {@link NameSearch}. */
    public NameSearch.Result find(String folder, String text) {
        return OnlyReading.of(() -> findNow(folder, text));
    }

    private NameSearch.Result findNow(String folder, String text) {
        CommandEntry entry = run(NameSearch.command(folder, text), null, SAVE, Origin.FILES);
        return NameSearch.parse(entry.output(), entry.error(), entry.ran());
    }

    /** Who has a path open. */
    public CommandEntry holders(String path) {
        return OnlyReading.of(() -> holdersNow(path));
    }

    private CommandEntry holdersNow(String path) {
        return run(FileFacts.users(path), null, SAVE, Origin.FILES);
    }

    /** Where a path comes from: a package, a git repository, a container. */
    public CommandEntry origin(String path) {
        return OnlyReading.of(() -> originNow(path));
    }

    private CommandEntry originNow(String path) {
        return run(FileFacts.origin(path), null, SAVE, Origin.FILES);
    }

    /**
     * Installs a package with the server's package manager, as root, telling each line it prints. Only ever called
     * on the user's click.
     */
    public CommandEntry install(String packageName, PackageManager manager, Consumer<String> onLine) {
        if (!elevated()) {
            return localFailure(t("needs root"));
        }
        String command = manager.install(packageName);
        Privilege.Command wrapped = root.privilege().asRoot(AdminPath.with(command));
        return recordAsRoot(connection.execWatching(wrapped.command(), wrapped.input(), onLine, INSTALL), command,
                Origin.FILES);
    }

    /**
     * Runs a command typed by the user, from the given folder.
     */
    public CommandEntry runIn(String directory, String command) {
        return run("cd -- " + ShellQuote.quote(directory) + " && " + command, Origin.USER);
    }

    /**
     * Resolves {@code cd target} from a folder; empty when the folder does not exist or cannot be entered.
     */
    public Optional<String> changeDirectory(String directory, String target) {
        return OnlyReading.of(() -> changeDirectoryNow(directory, target));
    }

    private Optional<String> changeDirectoryNow(String directory, String target) {
        CommandEntry entry = run("cd -- " + ShellQuote.quote(directory) + " && cd " + target.strip() + " && pwd",
                Origin.USER).answered();
        String path = entry.output().strip();
        return entry.success() && path.startsWith("/") ? Optional.of(path) : Optional.empty();
    }

    private CommandEntry run(String command, Origin origin) {
        return run(command, null, QUICK, origin);
    }

    /**
     * Runs a command, as root when root mode is on.
     *
     * <p>When there is data to send, it goes on the same standard input the sudo password uses, so the wrapper that
     * always consumes exactly one password line is used and the password is written ahead of the data.
     */
    private CommandEntry run(String command, byte[] input, Duration timeout, Origin origin) {
        if (!elevated()) {
            return record(origin == Origin.USER ? connection.execTyped(command, timeout)
                    : connection.exec(command, input, timeout), origin);
        }
        Privilege privilege = root.privilege();
        if (input == null) {
            Privilege.Command wrapped = privilege.asRoot(command);
            return recordAsRoot(connection.exec(wrapped.command(), wrapped.input(), timeout), command, origin);
        }
        Privilege.Command wrapped = privilege.asRootReadingInput(command);
        return recordAsRoot(connection.exec(wrapped.command(), join(wrapped.input(), input), timeout),
                command, origin);
    }

    private CommandEntry run(String command, InputStream input, LongConsumer onSent, BooleanSupplier cancelled,
                             Duration timeout, Origin origin) {
        if (!elevated()) {
            return record(connection.exec(command, input, onSent, cancelled, timeout), origin);
        }
        Privilege.Command wrapped = root.privilege().asRootReadingInput(command);
        InputStream stream = wrapped.input() == null ? input
                : new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(wrapped.input()), input);
        return recordAsRoot(connection.exec(wrapped.command(), stream, onSent, cancelled, timeout), command, origin);
    }

    /**
     * Reads a command's output, as root when root mode is on. The password goes on standard input and the file's
     * bytes come back on standard output, so the two never mix.
     */
    private CommandEntry readInto(String command, java.io.OutputStream sink, LongConsumer onReceived,
                                  BooleanSupplier cancelled, Duration timeout, Origin origin) {
        if (!elevated()) {
            return record(connection.execInto(command, sink, onReceived, cancelled, timeout), origin);
        }
        Privilege.Command wrapped = root.privilege().asRoot(command);
        // The password goes in. Closing the input without it is what sudo calls "no password was provided".
        return recordAsRoot(connection.execInto(wrapped.command(), wrapped.input(), sink, onReceived,
                cancelled, timeout), command, origin);
    }

    /**
     * The password line first, then the data. Only used where the command reads its own input.
     */
    private static byte[] join(byte[] password, byte[] data) {
        if (password == null || password.length == 0) {
            return data;
        }
        byte[] both = new byte[password.length + data.length];
        System.arraycopy(password, 0, both, 0, password.length);
        System.arraycopy(data, 0, both, password.length, data.length);
        return both;
    }

    /**
     * Records the plain command with its root flag — never the sudo wrapper, and never the password.
     */
    private CommandEntry recordAsRoot(CommandEntry raw, String plain, Origin origin) {
        return record(new CommandEntry(raw.executedAt(), plain, true, raw.exitCode(), raw.output(), raw.error(),
                raw.duration()), origin);
    }

    private CommandEntry record(CommandEntry entry, Origin origin) {
        commands.add(entry, origin);
        // What was left before its end, for another folder picked, is no news to whoever is watching.
        if (origin == Origin.FILES && !Thread.currentThread().isInterrupted()) {
            for (Consumer<CommandEntry> listener : listeners) {
                listener.accept(entry);
            }
        }
        return entry;
    }
}
