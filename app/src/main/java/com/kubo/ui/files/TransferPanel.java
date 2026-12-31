package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ServerConnection;
import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveSource;
import com.kubo.files.Download;
import com.kubo.files.FileBrowser;
import com.kubo.files.FileCommands;
import com.kubo.files.JobLines;
import com.kubo.files.LocalNames;
import com.kubo.files.LocalScan;
import com.kubo.files.UploadCommands;
import com.kubo.files.UploadCommands.Conflict;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.LiveTimer;
import com.kubo.ui.files.Transfer.State;
import com.kubo.ui.look.Framed;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uploads and downloads, one after the other. Each is a {@link Transfer} shown by a {@link TransferRow};
 * this panel queues them, runs them on its own thread, and asks what to do when a name is already taken.
 * Archives made, extracted or read through on the server are shown the same way, counted in entries, and run on a
 * thread of their own so a long one does not hold the transfers back.
 */
final class TransferPanel extends VBox {

    private static final double WIDTH = 400;

    private final FilesView view;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-transfer");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService jobs = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-jobs");
        thread.setDaemon(true);
        return thread;
    });
    /** One the line breaks under this often is left to whoever started it. */
    private static final int AGAIN = 3;

    private final Map<Transfer, TransferRow> transfers = new LinkedHashMap<>();
    /** The lines looked at because something broke with them, and what ends it. */
    private final Map<ServerConnection, Runnable> watched = new HashMap<>();
    private final VBox rows = new VBox(2);
    private final ScrollPane scroll = new ScrollPane(rows);
    private final Label summary = label("", "metric-label");
    private final Button collapse = new Button("▾");
    private final LiveTimer timer;
    private double clock;
    private boolean collapsed;

    TransferPanel(FilesView view) {
        this.view = view;
        getStyleClass().addAll("float-card", "upload-card");
        Framed.on(this);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        setMaxHeight(Region.USE_PREF_SIZE);

        Label title = label(t("transfers"), "local-kicker");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button clear = new Button(t("clear"));
        clear.getStyleClass().add("ghost-button");
        clear.setFocusTraversable(false);
        clear.setOnAction(event -> clearFinished());
        collapse.getStyleClass().add("ghost-button");
        collapse.setFocusTraversable(false);
        collapse.setOnAction(event -> setCollapsed(!collapsed));
        title.setMinWidth(Region.USE_PREF_SIZE);
        clear.setMinWidth(Region.USE_PREF_SIZE);
        collapse.setMinWidth(Region.USE_PREF_SIZE);
        summary.setMinWidth(0);
        HBox header = new HBox(12, title, summary, spacer, clear, collapse);
        header.setAlignment(Pos.CENTER_LEFT);

        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMaxHeight(360);
        // The pane measures its rows as if no line was wrapped, and would hide the end of the last one.
        rows.heightProperty().addListener((observable, before, now) -> scroll.setPrefViewportHeight(now.doubleValue()));
        rows.setPadding(new Insets(4, 0, 0, 0));
        getChildren().addAll(header, scroll);
        setSpacing(8);
        setVisible(false);
        setManaged(false);

        timer = new LiveTimer(this, LiveTimer.AMBIENT, time -> {
            clock = time;
            refresh();
        });
    }

    /**
     * Queues local files and folders for one folder of the server.
     */
    void upload(List<Path> paths, RemoteEntry folder) {
        for (Path path : paths) {
            Path fileName = path.getFileName();
            Transfer transfer = add(new Transfer(false, path, folder, fileName == null ? path.toString() : fileName.toString()));
            var problem = FileCommands.nameProblem(transfer.name);
            if (problem.isPresent()) {
                finish(transfer, State.FAILED, problem.get());
            } else {
                submit(transfer);
            }
        }
        reveal();
    }

    /**
     * Queues a file or folder of the server for a local folder.
     */
    void download(RemoteEntry entry, Path folder) {
        Transfer transfer = add(new Transfer(true, folder, entry, LocalNames.sanitize(entry.name())));
        transfer.total = entry.isDirectory() ? -1 : entry.sizeBytes();
        if (Files.exists(folder.resolve(transfer.name), LinkOption.NOFOLLOW_LINKS)) {
            conflict(transfer, false);
        } else {
            submit(transfer);
        }
        reveal();
    }

    /**
     * Queues a file or folder of another server for a folder of this one; with {@code move}, the original goes once
     * the copy is whole.
     *
     * @param moved told once a moved original is gone
     */
    void receive(FileBrowser from, String fromName, RemoteEntry entry, RemoteEntry folder, boolean move,
                 Runnable moved) {
        Transfer transfer = add(new Transfer(from, fromName, entry, folder, move));
        transfer.moved = moved == null ? () -> { } : moved;
        var problem = FileCommands.nameProblem(transfer.name);
        if (problem.isPresent()) {
            finish(transfer, State.FAILED, problem.get());
        } else {
            submit(transfer);
        }
        reveal();
    }

    /**
     * Queues a file or folder of this server for a folder of another one, shown here while it travels.
     *
     * @param moved  told once a moved original is gone here
     * @param landed told where it landed over there
     */
    void send(FileBrowser from, String fromName, RemoteEntry entry, FileBrowser to, String toName, RemoteEntry folder,
              boolean move, Runnable moved, java.util.function.Consumer<String> landed) {
        Transfer transfer = add(new Transfer(from, fromName, entry, folder, move, to, toName));
        transfer.moved = moved == null ? () -> { } : moved;
        transfer.landed = landed == null ? destination -> { } : landed;
        var problem = FileCommands.nameProblem(transfer.name);
        if (problem.isPresent()) {
            finish(transfer, State.FAILED, problem.get());
        } else {
            submit(transfer);
        }
        reveal();
    }

    /**
     * Queues a file of an archive for a folder of this computer, read straight out of the archive.
     *
     * @param entry the file in the tree
     */
    void downloadMember(ArchiveSource source, String engine, ArchiveMember member, RemoteEntry entry, Path folder) {
        FileBrowser browser = view.browser();
        Transfer transfer = add(new Transfer(true, folder, entry, LocalNames.sanitize(entry.name())));
        transfer.total = member.sizeKnown() ? member.size() : -1;
        transfer.work = () -> {
            transfer.start(System.nanoTime());
            Download result = browser.downloadMember(source, engine, member, transfer.local, transfer.name,
                    transfer.conflict == Conflict.REPLACE, received -> transfer.sent = received,
                    () -> transfer.cancelled);
            Platform.runLater(() -> downloaded(transfer, result));
        };
        if (Files.exists(folder.resolve(transfer.name), LinkOption.NOFOLLOW_LINKS)) {
            conflict(transfer, false);
        } else {
            submit(transfer);
        }
        reveal();
    }

    /**
     * Packs entries of a folder into an archive on the server.
     *
     * @param entries how many entries it holds, for its progress; 0 when not measured
     */
    void pack(String folder, List<String> names, String output, ArchiveFormat format, boolean replace, long entries) {
        FileBrowser browser = view.browser();
        String into = RemoteEntry.parentOf(output).orElse("/");
        Transfer transfer = add(Transfer.job(Transfer.Job.PACK, RemoteEntry.folder(output).name(),
                RemoteEntry.folder(into)));
        transfer.total = entries > 0 ? entries : -1;
        transfer.conflict = replace ? Conflict.REPLACE : Conflict.REFUSE;
        transfer.work = () -> {
            JobLines lines = lines(transfer, false);
            transfer.start(System.nanoTime());
            String target = RemoteEntry.join(into, transfer.name);
            CommandEntry result = browser.compress(folder, names, target, format,
                    transfer.conflict == Conflict.REPLACE, lines, () -> transfer.cancelled);
            Platform.runLater(() -> packed(transfer, result, lines));
        };
        submit(transfer);
        reveal();
    }

    /**
     * Extracts on the server.
     *
     * @param entries  how many entries it writes, for its progress; 0 when not known
     * @param hexNames the archive is a zip read by Kubo's own Python, which names entries in hexadecimal
     */
    void extract(ArchiveSource source, String engine, ArchiveCommands.Extraction what, String archiveName,
                 long entries, boolean hexNames) {
        FileBrowser browser = view.browser();
        Transfer transfer = add(Transfer.job(Transfer.Job.UNPACK, archiveName, RemoteEntry.folder(what.destination())));
        transfer.total = entries > 0 ? entries : -1;
        transfer.work = () -> {
            JobLines lines = lines(transfer, hexNames);
            transfer.start(System.nanoTime());
            CommandEntry result = browser.extract(source, engine, what, lines, () -> transfer.cancelled);
            Platform.runLater(() -> extracted(transfer, what, result, lines));
        };
        submit(transfer);
        reveal();
    }

    /** Reads an archive to its end on the server, to say whether it is whole. */
    void test(ArchiveSource source, String engine, String archiveName, int entries) {
        FileBrowser browser = view.browser();
        Transfer transfer = add(Transfer.job(Transfer.Job.TEST, archiveName,
                RemoteEntry.folder(RemoteEntry.parentOf(source.file()).orElse("/"))));
        transfer.work = () -> {
            transfer.start(System.nanoTime());
            ArchiveCommands.Test test = browser.test(source, engine, () -> transfer.cancelled);
            Platform.runLater(() -> tested(transfer, test, entries));
        };
        submit(transfer);
        reveal();
    }

    /** The lines of a job counted into its transfer as they come. */
    private static JobLines lines(Transfer transfer, boolean hexNames) {
        JobLines[] lines = new JobLines[1];
        lines[0] = new JobLines(count -> {
            transfer.sent = count;
            transfer.current = lines[0].last();
        }, hexNames);
        return lines[0];
    }

    private void packed(Transfer transfer, CommandEntry result, JobLines lines) {
        Optional<ArchiveCommands.Result> done = ArchiveCommands.parseResult(lines.marks());
        transfer.current = "";
        if (done.isPresent() && result.success()) {
            String made = done.get().path();
            transfer.destination = made;
            transfer.partial = done.get().code() != 0;
            String left = transfer.partial ? "  ·  " + t("some entries could not be read") : "";
            finish(transfer, State.DONE, t("packed into {0}", made) + left);
            transfers.get(transfer).showActions(List.of(button(t("show"), "ghost-button",
                    () -> view.revealInTree(made, false))));
            view.changed(made, RemoteEntry.parentOf(made).orElse(null));
        } else if (transfer.cancelled || result.error().equals("Cancelled")) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (result.exitCode() == FileCommands.EXISTS_EXIT) {
            transfer.message = t("{0} exists in {1}", transfer.name, transfer.remote.path());
            conflict(transfer, false);
        } else {
            failed(transfer, result, lines);
        }
        refresh();
    }

    private void extracted(Transfer transfer, ArchiveCommands.Extraction what, CommandEntry result, JobLines lines) {
        Optional<ArchiveCommands.Result> done = ArchiveCommands.parseResult(lines.marks());
        transfer.current = "";
        if (done.isPresent() && result.success()) {
            String landed = done.get().path();
            transfer.destination = landed;
            transfer.partial = done.get().code() != 0;
            String left = transfer.partial ? "  ·  " + t("some entries left out") : "";
            finish(transfer, State.DONE, t("extracted to {0}", landed) + left);
            boolean merged = what.placement() == ArchiveCommands.Placement.MERGE;
            transfers.get(transfer).showActions(List.of(button(t("show"), "ghost-button",
                    () -> view.revealInTree(landed, merged))));
            view.changed(merged ? null : landed, what.destination());
        } else if (transfer.cancelled || result.error().equals("Cancelled")) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (result.exitCode() == ArchiveCommands.NO_ROOM_EXIT) {
            Optional<long[]> room = ArchiveCommands.parseRoom(lines.marks());
            finish(transfer, State.FAILED, room.map(sizes -> t("needs {0}, {1} free", Format.bytes(sizes[0]),
                    Format.bytes(sizes[1]))).orElse(t("not enough room")));
        } else {
            failed(transfer, result, lines);
        }
        refresh();
    }

    private void tested(Transfer transfer, ArchiveCommands.Test test, int entries) {
        transfer.current = "";
        if (transfer.cancelled) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (test.whole()) {
            long counted = test.entries().orElse(entries);
            transfer.sent = counted;
            finish(transfer, State.DONE, counted > 0 ? t("whole  ·  {0} entries read", Format.count(counted))
                    : t("whole"));
        } else {
            finish(transfer, State.FAILED, t("damaged") + (test.problem().isBlank() ? ""
                    : "  ·  " + test.problem().lines().findFirst().orElse("")));
        }
        refresh();
    }

    /**
     * A job that went wrong: what the server said first. A program it lacks is offered to install, and the job runs
     * again once it is.
     */
    private void failed(Transfer transfer, CommandEntry result, JobLines lines) {
        java.util.regex.Matcher missing = java.util.regex.Pattern.compile("(?m)^(\\S+) is not installed$")
                .matcher(result.error());
        if (result.exitCode() == 127 && missing.find()) {
            String program = missing.group(1);
            finish(transfer, State.FAILED, t("needs {0}", program));
            transfers.get(transfer).showActions(List.of(button(t("install {0}", program), "ghost-button",
                    () -> view.offerInstall(program, transfer.remote.path(), () -> retry(transfer,
                            transfer.conflict)))));
            return;
        }
        String said = lines.problems().stream().findFirst().orElse("");
        finish(transfer, State.FAILED, said.isEmpty() ? FileCommands.problem(result) : said);
    }

    boolean active() {
        return transfers.keySet().stream().anyMatch(Transfer::running);
    }

    void shutdown() {
        transfers.keySet().forEach(transfer -> transfer.cancelled = true);
        watched.values().forEach(Runnable::run);
        timer.stop();
        worker.shutdownNow();
        jobs.shutdownNow();
    }

    /**
     * Shows a transfer in a given state without running it; for previews.
     */
    void addSample(boolean download, String name, Path local, RemoteEntry remote, State state, long sent, long total,
                   double speed, String message) {
        Transfer transfer = add(new Transfer(download, local, remote, name));
        transfer.state = state;
        transfer.sent = sent;
        transfer.total = total;
        transfer.setSpeed(speed);
        transfer.message = message;
        if (state == State.CONFLICT) {
            conflict(transfer, false);
        }
        if (state == State.DONE && download) {
            transfer.saved = local.resolve(name);
            showSaved(transfer);
        }
        setVisible(true);
        setManaged(true);
        clock = 1.3;
        refresh();
    }

    /**
     * Shows a copy from another server in a given state without running it; for previews.
     */
    void addCopySample(String fromName, RemoteEntry source, RemoteEntry folder, boolean move, State state, long sent,
                       long total, double speed, String message) {
        Transfer transfer = add(new Transfer(null, fromName, source, folder, move));
        transfer.state = state;
        transfer.sent = sent;
        transfer.total = total;
        transfer.setSpeed(speed);
        transfer.message = message;
        setVisible(true);
        setManaged(true);
        clock = 1.3;
        refresh();
    }

    private Transfer add(Transfer transfer) {
        TransferRow row = new TransferRow(transfer, WIDTH, () -> closeOrCancel(transfer));
        transfers.put(transfer, row);
        rows.getChildren().add(row);
        return transfer;
    }

    private void reveal() {
        setVisible(true);
        setManaged(true);
        setCollapsed(false);
        timer.start();
        Platform.runLater(() -> scroll.setVvalue(1));
    }

    private void submit(Transfer transfer) {
        transfer.state = State.WAITING;
        transfer.cancelled = false;
        transfer.cut = false;
        transfer.started = Instant.now();
        transfers.get(transfer).hideActions();
        FileBrowser browser = transfer.outgoing() ? transfer.to : view.browser();
        if (browser == null) {
            return;
        }
        if (transfer.work != null) {
            (transfer.job != null ? jobs : worker).execute(() -> {
                if (!transfer.cancelled) {
                    transfer.work.run();
                }
            });
            return;
        }
        worker.execute(() -> {
            if (transfer.cancelled) {
                return;
            }
            if (transfer.between()) {
                runCopy(browser, transfer);
            } else if (transfer.download) {
                runDownload(browser, transfer);
            } else {
                runUpload(browser, transfer);
            }
        });
    }

    private void runUpload(FileBrowser browser, Transfer transfer) {
        try {
            if (transfer.scan == null) {
                transfer.state = State.READING;
                transfer.scan = LocalScan.of(transfer.local);
                transfer.total = FileBrowser.uploadBytes(transfer.scan);
            }
        } catch (IOException e) {
            Platform.runLater(() -> stopped(transfer, t("cannot read it here: ") + e.getMessage()));
            return;
        }
        if (transfer.cancelled) {
            return;
        }
        transfer.start(System.nanoTime());
        CommandEntry result = browser.upload(transfer.scan, transfer.remote.path(), transfer.name, transfer.conflict,
                sent -> transfer.sent = sent, () -> transfer.cancelled);
        Platform.runLater(() -> uploaded(transfer, result));
    }

    private void runCopy(FileBrowser browser, Transfer transfer) {
        if (transfer.total < 0) {
            transfer.state = State.READING;
            if (transfer.source.isDirectory()) {
                transfer.total = transfer.from.measure(transfer.source.path()).orElse(-1);
                transfer.estimated = true;
            } else {
                OptionalLong size = transfer.from.sizeOf(transfer.source.path());
                if (size.isEmpty()) {
                    Platform.runLater(() -> failed(transfer, t("{0} could not read it", transfer.fromName)));
                    return;
                }
                transfer.total = size.getAsLong();
            }
        }
        if (transfer.cancelled) {
            return;
        }
        transfer.start(System.nanoTime());
        CommandEntry result = browser.receiveFrom(transfer.from, transfer.source, transfer.total,
                transfer.remote.path(), transfer.name, transfer.conflict, sent -> transfer.sent = sent,
                () -> transfer.cancelled);
        CommandEntry gone = result.success() && transfer.move ? transfer.from.delete(transfer.source) : null;
        Platform.runLater(() -> copied(transfer, result, gone));
    }

    private void copied(Transfer transfer, CommandEntry result, CommandEntry gone) {
        if (result.success()) {
            transfer.destination = UploadCommands.parseDestination(result)
                    .orElse(RemoteEntry.join(transfer.remote.path(), transfer.name));
            // Sent to another server, the place is named the way scp names it.
            String there = transfer.outgoing() ? transfer.toName + ":" + transfer.destination : transfer.destination;
            String said = !transfer.move ? t("copied over to {0}", there)
                    : gone != null && gone.success() ? t("moved over to {0}", there)
                    : t("copied over to {0}, still on {1}", there, transfer.fromName);
            finish(transfer, gone != null && !gone.success() ? State.FAILED : State.DONE, said);
            landed(transfer, transfer.destination);
            if (gone != null && gone.success()) {
                transfer.moved.run();
            }
        } else if (result.exitCode() == FileCommands.PARTIAL_EXIT) {
            // What arrived is kept and shown; a move leaves the original where it was.
            String landed = UploadCommands.parseDestination(result)
                    .orElse(RemoteEntry.join(transfer.remote.path(), transfer.name));
            transfer.destination = landed;
            String first = result.error().lines().filter(line -> !line.isBlank()).findFirst().orElse("");
            finish(transfer, State.FAILED, t("partly copied to {0}", landed)
                    + (first.isEmpty() ? "" : "  ·  " + first)
                    + (transfer.move ? "  ·  " + t("still on {0}", transfer.fromName) : ""));
            landed(transfer, landed);
        } else if (transfer.cancelled || result.error().equals("Cancelled")) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (result.exitCode() == FileCommands.EXISTS_EXIT) {
            boolean folderInTheWay = transfer.conflict == Conflict.REPLACE;
            transfer.message = folderInTheWay
                    ? t("a folder has this name")
                    : t("{0} exists in {1}", transfer.name, transfer.remote.path());
            conflict(transfer, folderInTheWay);
        } else {
            failed(transfer, FileCommands.problem(result));
        }
        refresh();
    }

    /** What shows the folder it landed in reads it again: this tree, or the other server's card. */
    private void landed(Transfer transfer, String destination) {
        if (transfer.outgoing()) {
            transfer.landed.accept(destination);
        } else {
            view.changed(destination, transfer.remote.path());
        }
    }

    private void runDownload(FileBrowser browser, Transfer transfer) {
        if (transfer.remote.isDirectory() && transfer.total < 0) {
            transfer.state = State.READING;
            OptionalLong size = browser.measure(transfer.remote.path());
            transfer.total = size.orElse(-1);
            transfer.estimated = true;
        }
        if (transfer.cancelled) {
            return;
        }
        transfer.start(System.nanoTime());
        Download result = browser.download(transfer.remote, transfer.local, transfer.name,
                transfer.conflict == Conflict.REPLACE, received -> transfer.sent = received, () -> transfer.cancelled);
        Platform.runLater(() -> downloaded(transfer, result));
    }

    private void uploaded(Transfer transfer, CommandEntry result) {
        if (result.success()) {
            transfer.destination = UploadCommands.parseDestination(result)
                    .orElse(RemoteEntry.join(transfer.remote.path(), transfer.name));
            String skipped = transfer.scan.skipped() > 0
                    ? "  ·  " + t("{0} skipped", transfer.scan.skipped()) : "";
            finish(transfer, State.DONE, t("sent to {0}", transfer.destination) + skipped);
            view.changed(transfer.destination, transfer.remote.path());
        } else if (transfer.cancelled || result.error().equals("Cancelled")) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (result.exitCode() == FileCommands.EXISTS_EXIT) {
            boolean folderInTheWay = transfer.conflict == Conflict.REPLACE;
            transfer.message = folderInTheWay
                    ? t("a folder has this name")
                    : t("{0} exists in {1}", transfer.name, transfer.remote.path());
            conflict(transfer, folderInTheWay);
        } else {
            failed(transfer, FileCommands.problem(result));
        }
        refresh();
    }

    private void downloaded(Transfer transfer, Download result) {
        if (result.success()) {
            transfer.saved = result.saved();
            List<String> notes = new ArrayList<>();
            if (result.left() > 0) {
                notes.add(t("{0} failed", result.left()));
            }
            if (result.renamed() > 0) {
                notes.add(t("{0} renamed", result.renamed()));
            }
            finish(transfer, State.DONE, t("saved to {0}", result.saved())
                    + (notes.isEmpty() ? "" : "  ·  " + String.join("  ·  ", notes)));
            showSaved(transfer);
            view.downloaded(result.saved());
        } else if (result.cancelled() || transfer.cancelled) {
            finish(transfer, State.CANCELLED, t("cancelled"));
        } else if (!transfer.remote.isDirectory() && Files.exists(transfer.local.resolve(transfer.name))
                && transfer.conflict != Conflict.REPLACE) {
            conflict(transfer, false);
        } else {
            failed(transfer, result.problem().lines().findFirst().orElse(""));
        }
        refresh();
    }

    /**
     * Nothing of it landed: what is sent is written aside and takes its name once it is whole. Broken with the line, it
     * starts again by itself when that one is back; otherwise it says why, with the button to try again.
     */
    private void failed(Transfer transfer, String why) {
        // One more under a free name could be a second copy of what landed as the line broke.
        boolean safe = transfer.download || transfer.conflict != Conflict.KEEP_BOTH;
        if (safe && transfer.again < AGAIN && lines(transfer).stream().anyMatch(line -> line.brokeSince(transfer.started))) {
            transfer.again++;
            transfer.cut = true;
            transfer.state = State.WAITING;
            for (ServerConnection line : lines(transfer)) {
                watched.computeIfAbsent(line, one -> one.onState(now -> Platform.runLater(this::startAgain)));
            }
            startAgain();
            return;
        }
        stopped(transfer, why);
    }

    /** It says why, with the button to try again. */
    private void stopped(Transfer transfer, String why) {
        finish(transfer, State.FAILED, why);
        transfers.get(transfer).showActions(List.of(button(t("try again"), "ghost-button", () -> {
            transfer.again = 0;
            transfer.forget();
            retry(transfer, transfer.conflict);
        })));
    }

    /** What broke with a line starts again once every line it goes through is back. */
    private void startAgain() {
        for (Transfer transfer : List.copyOf(transfers.keySet())) {
            if (transfer.cut && !transfer.cancelled && lines(transfer).stream().allMatch(line -> line.state().up())) {
                transfer.forget();
                submit(transfer);
            }
        }
    }

    /** The lines a transfer goes through: this server's, and the other one's for a copy between the two. */
    private List<ServerConnection> lines(Transfer transfer) {
        List<ServerConnection> all = new ArrayList<>();
        for (FileBrowser end : new FileBrowser[]{transfer.outgoing() ? transfer.to : view.browser(), transfer.from}) {
            if (end != null && end.connection() != null) {
                all.add(end.connection());
            }
        }
        return all;
    }

    /**
     * The destination already has the name: replace (files only), keep both or skip.
     */
    private void conflict(Transfer transfer, boolean folderInTheWay) {
        transfer.state = State.CONFLICT;
        if (transfer.message.isEmpty() || transfer.download) {
            transfer.message = t("{0} exists in {1}", transfer.name,
                    transfer.download ? transfer.local : transfer.remote.path());
        }
        boolean folder = transfer.between() ? transfer.source.isDirectory()
                : transfer.download ? transfer.remote.isDirectory()
                : transfer.scan != null && transfer.scan.isDirectory();
        boolean localFolderInTheWay = transfer.download && Files.isDirectory(transfer.local.resolve(transfer.name));
        List<Button> buttons = new ArrayList<>();
        if (!folderInTheWay && !folder && !localFolderInTheWay) {
            buttons.add(button(t("replace"), "danger-button", () -> retry(transfer, Conflict.REPLACE)));
        }
        buttons.add(button(t("keep both"), "ghost-button", () -> retry(transfer, Conflict.KEEP_BOTH)));
        buttons.add(button(t("skip"), "ghost-button", () -> finish(transfer, State.CANCELLED, t("skipped"))));
        transfers.get(transfer).showActions(buttons);
    }

    private void retry(Transfer transfer, Conflict conflict) {
        transfer.conflict = conflict;
        transfer.message = "";
        if (transfer.download && conflict == Conflict.KEEP_BOTH) {
            // Locally, the free name is known right away.
            transfer.name = LocalNames.freeName(transfer.local, transfer.name, transfer.remote.isDirectory());
        }
        if (transfer.job == Transfer.Job.PACK && conflict == Conflict.KEEP_BOTH) {
            // The next name free in the folder as it was read; the server still refuses one taken since.
            transfer.name = freeArchiveName(transfer.remote.path(), transfer.name);
        }
        submit(transfer);
        timer.start();
    }

    /** "site.tar.gz" taken: "site-2.tar.gz", or the next one free in the folder as last read. */
    private String freeArchiveName(String folder, String name) {
        Set<String> taken = new HashSet<>();
        view.entriesOf(folder).forEach(entry -> taken.add(entry.name()));
        taken.add(name);
        String base = ArchiveFormat.baseName(name);
        String ending = name.substring(base.length());
        for (int i = 2; i < 10_000; i++) {
            String candidate = base + "-" + i + ending;
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
        return name;
    }

    private void showSaved(Transfer transfer) {
        transfers.get(transfer).showActions(List.of(button(t("show in folder"), "ghost-button", () -> reveal(transfer.saved))));
    }

    private static void reveal(Path saved) {
        try {
            com.kubo.platform.Host.reveal(saved);
        } catch (IOException ignored) {
            // No file manager answered: the path is already shown on the card.
        }
    }

    private void finish(Transfer transfer, State state, String message) {
        transfer.state = state;
        transfer.cut = false;
        transfer.message = message;
        transfer.finishedAt = clock;
        transfers.get(transfer).hideActions();
        refresh();
    }

    private void closeOrCancel(Transfer transfer) {
        if (transfer.running()) {
            transfer.cancelled = true;
            if (transfer.state != State.SENDING) {
                finish(transfer, State.CANCELLED, transfer.cut ? t("cancelled") : t("cancelled before starting"));
            }
            return;
        }
        rows.getChildren().remove(transfers.remove(transfer));
        hideIfEmpty();
    }

    private void clearFinished() {
        transfers.entrySet().removeIf(entry -> {
            State state = entry.getKey().state;
            boolean finished = state == State.DONE || state == State.CANCELLED;
            if (finished) {
                rows.getChildren().remove(entry.getValue());
            }
            return finished;
        });
        hideIfEmpty();
    }

    private void hideIfEmpty() {
        if (transfers.isEmpty()) {
            setVisible(false);
            setManaged(false);
            timer.stop();
        }
    }

    private void setCollapsed(boolean value) {
        collapsed = value;
        scroll.setVisible(!value);
        scroll.setManaged(!value);
        collapse.setText(value ? "▴" : "▾");
    }

    private void refresh() {
        Set<String> incoming = new HashSet<>();
        Set<String> outgoing = new HashSet<>();
        long now = System.nanoTime();
        double up = 0;
        double down = 0;
        double across = 0;
        int waiting = 0;
        for (Map.Entry<Transfer, TransferRow> entry : transfers.entrySet()) {
            Transfer transfer = entry.getKey();
            if (transfer.state == State.SENDING && transfer.job != null) {
                // Work on the server: what it makes streams into the folder it lands in.
                if (transfer.job != Transfer.Job.TEST) {
                    incoming.add(transfer.remote.path());
                }
            } else if (transfer.state == State.SENDING) {
                (transfer.download ? outgoing : incoming).add(transfer.remote.path());
                transfer.measureSpeed(now);
                if (transfer.between()) {
                    across += transfer.speed();
                } else if (transfer.download) {
                    down += transfer.speed();
                } else {
                    up += transfer.speed();
                }
            } else if (transfer.state == State.WAITING || transfer.state == State.READING) {
                waiting++;
            }
            entry.getValue().update(clock);
        }
        view.canvas().setIncoming(incoming);
        view.canvas().setOutgoing(outgoing);
        List<String> parts = new ArrayList<>();
        if (up > 0) {
            parts.add("⇪ " + Format.bytes((long) up) + "/S");
        }
        if (down > 0) {
            parts.add("⇩ " + Format.bytes((long) down) + "/S");
        }
        if (across > 0) {
            parts.add("⇄ " + Format.bytes((long) across) + "/S");
        }
        if (waiting > 0) {
            parts.add(t("{0} waiting", waiting));
        }
        summary.setText(String.join("  ·  ", parts));
        if (!active() && transfers.keySet().stream().noneMatch(t -> t.finishedAt >= 0 && clock - t.finishedAt < 1.2)) {
            timer.stop();
        }
    }

    private static Button button(String text, String styleClass, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add(styleClass);
        if (styleClass.equals("danger-button")) {
            button.getStyleClass().add("compact-danger");
        }
        button.setFocusTraversable(false);
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }
}
