package com.kubo.github;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The repositories on the server: finding them, reading one, and the few things Kubo does to one.
 *
 * <p>Git runs as the account Kubo signed in with. When root is on and a repository belongs to another account,
 * Kubo runs git as that account instead, so a pull into /var/www never leaves files owned by somebody else and git
 * never refuses a repository for belonging to another user. Methods block: call them off the UI thread.
 */
public final class GitService {

    private static final Duration READ = Duration.ofSeconds(40);
    private static final Duration NETWORK = Duration.ofMinutes(3);
    private static final Duration CLONE = Duration.ofMinutes(15);

    /** How a command reaches the server, so tests can stand in for it. */
    interface Wire {
        CommandEntry run(String command, byte[] input, Consumer<String> watch, Duration timeout);
    }

    private final Wire wire;
    private final CommandService commands;
    private final RootSession root;
    private final String me;

    public GitService(ServerConnection connection, CommandService commands, RootSession root) {
        this((command, input, watch, timeout) -> watch == null ? connection.exec(command, input, timeout)
                        : connection.execWatching(command, input, watch, timeout), commands, root,
                connection.target().username());
    }

    GitService(Wire wire, CommandService commands, RootSession root, String me) {
        this.wire = Objects.requireNonNull(wire, "wire");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.root = root;
        this.me = me == null ? "" : me;
    }

    /** The account Kubo is signed in as. */
    public String me() {
        return OnlyReading.of(() -> meNow());
    }

    private String meNow() {
        return me;
    }

    /** True when root is on, which is what working in another account's repository takes. */
    public boolean elevated() {
        return root != null && root.isElevated();
    }

    /** The version git reports, or empty when the server has no git. */
    public String version() {
        return OnlyReading.of(() -> versionNow());
    }

    private String versionNow() {
        String output = run(GitCommands.VERSION, null, false, null, READ).answered().output().strip();
        return output.startsWith("git version ") ? output.substring("git version ".length()) : "";
    }

    /** Every repository under the usual folders. With root on, the ones in other accounts' homes too. */
    public List<Git.Summary> find() {
        return OnlyReading.of(() -> findNow());
    }

    private List<Git.Summary> findNow() {
        CommandEntry entry = run(GitCommands.find(), null, elevated(), null, READ).answered();
        return Git.parseFound(entry.output());
    }

    /** One repository in full. */
    public Git.Repository read(String path, String owner) {
        return OnlyReading.of(() -> readNow(path, owner));
    }

    private Git.Repository readNow(String path, String owner) {
        CommandEntry entry = as(GitCommands.read(path), owner, null, READ).answered();
        Git.Repository repository = Git.parseRepository(path, entry.output());
        if (owner == null && !repository.owner().isEmpty() && !repository.owner().equals(me) && elevated()
                && !repository.problem().isEmpty()) {
            // Refused for belonging to someone else: read it again as its owner.
            return read(path, repository.owner());
        }
        return repository;
    }

    /** What changed in one file since the last commit. */
    public String diff(String path, String owner, String file) {
        return OnlyReading.of(() -> diffNow(path, owner, file));
    }

    private String diffNow(String path, String owner, String file) {
        CommandEntry entry = as(GitCommands.diff(path, file), owner, null, READ).answered();
        return entry.output();
    }

    // One file

    /** What git knows of a file, wherever it is: nothing when it is in no repository. */
    public FileStory about(String file) {
        if (file.contains("/.git/")) {
            // What git keeps for itself is in no commit, and never will be.
            return FileStory.parse("");
        }
        return OnlyReading.of(() -> {
            String owner = elevated() ? run(GitCommands.owner(file), GitCommands.owner(file), true, null, READ).answered().output().strip() : "";
            return FileStory.parse(as(GitCommands.about(file), owner, null, READ).answered().output());
        });
    }

    /** The files of a repository that are about git and GitHub themselves. */
    public RepoFiles files(String path, String owner) {
        return OnlyReading.of(() -> RepoFiles.parse(as(GitCommands.files(path), owner, null, READ).answered().output()));
    }

    /** Makes room for one that is not there yet. */
    public CommandEntry roomFor(String path, String owner, String file) {
        return as(GitCommands.folder(path, file), owner, null, READ);
    }

    /** A file as it was in a commit, "HEAD" for the last one; empty when it was not in it. The journal does not keep what is in it. */
    public java.util.Optional<String> version(String path, String owner, String commit, String file) {
        return OnlyReading.of(() -> {
            CommandEntry entry = as(GitCommands.version(path, commit, file), owner, null, null, READ, false).answered();
            return entry.output().isEmpty() && !entry.error().isBlank() ? java.util.Optional.empty() : java.util.Optional.of(entry.output());
        });
    }

    /** Who last wrote each line of a file, as it was committed. */
    public java.util.Map<Integer, Git.Commit> written(String path, String owner, String file) {
        return OnlyReading.of(() -> FileStory.written(as(GitCommands.written(path, file), owner, null, READ).answered().output()));
    }

    /** The history as a graph, newest first. */
    public List<Git.GraphCommit> graph(String path, String owner, boolean all) {
        return OnlyReading.of(() -> graphNow(path, owner, all));
    }

    private List<Git.GraphCommit> graphNow(String path, String owner, boolean all) {
        CommandEntry entry = as(GitCommands.graph(path, all), owner, null, READ).answered();
        return Git.parseGraph(entry.output());
    }

    /** One commit in full, or null when git did not know it. */
    public Git.CommitDetail commit(String path, String owner, String hash) {
        return OnlyReading.of(() -> commitNow(path, owner, hash));
    }

    private Git.CommitDetail commitNow(String path, String owner, String hash) {
        CommandEntry entry = as(GitCommands.commit(path, hash), owner, null, READ).answered();
        return Git.parseCommit(entry.output());
    }

    /** What one commit changed in one file. */
    public String commitDiff(String path, String owner, String hash, String file) {
        return OnlyReading.of(() -> commitDiffNow(path, owner, hash, file));
    }

    private String commitDiffNow(String path, String owner, String hash, String file) {
        CommandEntry entry = as(GitCommands.commitDiff(path, hash, file), owner, null, READ).answered();
        return entry.output();
    }

    public CommandEntry fetch(String path, String owner, Consumer<String> watch) {
        return as(GitCommands.fetch(path), owner, watch, NETWORK);
    }

    public CommandEntry pull(String path, String owner, Consumer<String> watch) {
        return as(GitCommands.pull(path), owner, watch, NETWORK);
    }

    public CommandEntry join(String path, String owner, boolean known, Consumer<String> watch) {
        return as(GitCommands.join(path, known), owner, watch, NETWORK);
    }

    /** @param changes the files that go in, or null for all of them */
    public CommandEntry commit(String path, String owner, List<Git.Change> changes, String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("A commit has a message.");
        }
        return as(GitCommands.commit(path, changes), owner, message.strip().replace("\r", "") + "\n", null, READ);
    }

    public CommandEntry uncommit(String path, String owner) {
        return as(GitCommands.uncommit(path), owner, null, READ);
    }

    public CommandEntry push(String path, String owner, String branch, Consumer<String> watch) {
        return as(GitCommands.push(path, branch), owner, watch, NETWORK);
    }

    public CommandEntry newBranch(String path, String owner, String branch) {
        return as(GitCommands.newBranch(path, branch), owner, null, READ);
    }

    public CommandEntry author(String path, String owner, String name, String email) {
        return as(GitCommands.author(path, name, email), owner, null, READ);
    }

    public CommandEntry useAccount(String path, String repository, String owner) {
        return as(GitCommands.useAccount(path, repository), owner, null, READ);
    }

    // The GitHub account of the server

    /** Whether somebody is signed in to GitHub on the server, as this account. */
    public ServerGitHub.State signedIn(String owner) {
        return OnlyReading.of(() -> ServerGitHub.parse(as(ServerGitHub.STATE, owner, null, READ).answered().output()));
    }

    /**
     * Signs the server in to GitHub: hands over the code to type on github.com, then waits until that was done.
     *
     * @param onCode told the code once GitHub gave it, on a thread of its own
     */
    public CommandEntry signIn(String owner, Consumer<String> onCode) {
        return as(ServerGitHub.SIGN_IN, owner, line -> ServerGitHub.code(line).ifPresent(onCode), ServerGitHub.PATIENCE.plusSeconds(20));
    }

    /** Stops waiting for the code to be typed. */
    public void forgetSignIn(String owner) {
        as(ServerGitHub.FORGET, owner, null, READ);
    }

    public CommandEntry signOut(String owner) {
        return as(ServerGitHub.SIGN_OUT, owner, null, READ);
    }

    public CommandEntry switchTo(String path, String owner, String branch) {
        return as(GitCommands.switchTo(path, branch), owner, null, READ);
    }

    public CommandEntry stash(String path, String owner) {
        return as(GitCommands.stash(path), owner, null, READ);
    }

    public CommandEntry unstash(String path, String owner) {
        return as(GitCommands.unstash(path), owner, null, READ);
    }

    /**
     * Who a clone into this folder would belong to, and whether the folder is already full.
     *
     * @return the account, then "full" or "free"
     */
    public Destination destination(String folder) {
        return OnlyReading.of(() -> destinationNow(folder));
    }

    private Destination destinationNow(String folder) {
        CommandEntry entry = run(GitCommands.ownerOf(folder), null, false, null, READ).answered();
        String[] lines = entry.output().strip().split("\\R");
        String owner = lines.length > 0 ? lines[0].strip() : "";
        boolean full = lines.length > 1 && lines[1].strip().equals("full");
        String as = elevated() && !owner.isEmpty() ? owner : me;
        return new Destination(folder, owner, as, full);
    }

    /**
     * @param owner who owns the nearest folder that exists
     * @param as    who the clone would run as: that owner when root is on, the signed in account otherwise
     */
    public record Destination(String folder, String owner, String as, boolean full) {
    }

    /** Makes the deploy key for a repository, as the account that will pull with it, and returns its public half. */
    public String deployKey(String repository, String as) {
        CommandEntry entry = as(GitCommands.deployKey(repository), as, null, READ);
        String key = entry.output().strip();
        String[] lines = key.split("\\R");
        String last = lines[lines.length - 1].strip();
        if (!entry.success() || !last.startsWith("ssh-ed25519 ")) {
            throw new IllegalStateException(entry.ran() ? com.kubo.i18n.Words.t("key not made: {0}", firstLine(entry))
                    : com.kubo.i18n.Words.t("the server did not answer"));
        }
        return last;
    }

    /** Copies a repository onto the server, handing over every line git prints. */
    public CommandEntry cloneInto(String repository, String folder, String branch, boolean key, String as,
                                  Consumer<String> watch) {
        return as(GitCommands.cloneInto(repository, folder, branch, key), as, watch, CLONE);
    }

    /** Points a repository at GitHub over SSH with its deploy key. */
    public CommandEntry useKey(String path, String repository, String owner) {
        return as(GitCommands.useKey(path, repository), owner, null, READ);
    }

    /**
     * Runs a git command as the account that owns the repository when that is someone else and root is on, and as
     * the signed in account otherwise.
     */
    private CommandEntry as(String command, String owner, Consumer<String> watch, Duration timeout) {
        return as(command, owner, null, watch, timeout);
    }

    /** @param said what it reads on its standard input, null for nothing */
    private CommandEntry as(String command, String owner, String said, Consumer<String> watch, Duration timeout) {
        return as(command, owner, said, watch, timeout, true);
    }

    /** @param kept whether the journal keeps what was answered */
    private CommandEntry as(String command, String owner, String said, Consumer<String> watch, Duration timeout, boolean kept) {
        boolean other = owner != null && !owner.isEmpty() && !owner.equals(me);
        if (other && elevated()) {
            return run(GitCommands.asOwner(owner, command), command, true, said, watch, timeout, kept);
        }
        return run(command, null, false, said, watch, timeout, kept);
    }

    private CommandEntry run(String command, String shown, boolean asRoot, Consumer<String> watch, Duration timeout) {
        return run(command, shown, asRoot, null, watch, timeout, true);
    }

    /**
     * @param shown what the journal records, when the command sent wraps it: the log says what Kubo asked for
     */
    private CommandEntry run(String command, String shown, boolean asRoot, String said, Consumer<String> watch, Duration timeout,
                             boolean kept) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("cancelled");
        }
        String sent = command;
        byte[] input = said == null ? null : said.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (asRoot) {
            Privilege.Command wrapped = said == null ? root.privilege().asRoot(AdminPath.with(command))
                    : root.privilege().asRootReadingInput(AdminPath.with(command));
            sent = wrapped.command();
            input = joined(wrapped.input(), input);
        }
        CommandEntry raw = wire.run(sent, input, watch, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), shown != null ? shown : command, asRoot,
                raw.exitCode(), raw.output(), raw.error(), raw.duration());
        commands.add(kept ? entry : new CommandEntry(entry.executedAt(), entry.command(), asRoot, entry.exitCode(), "", entry.error(),
                entry.duration()),
                CommandService.Origin.GITHUB);
        return entry;
    }

    private static byte[] joined(byte[] first, byte[] second) {
        if (first == null || second == null) {
            return first == null ? second : first;
        }
        byte[] both = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    /** The line of an answer worth showing: the first one where git says why, or else the last one. */
    public static String firstLine(CommandEntry entry) {
        String text = (entry.output() + "\n" + entry.error()).strip();
        String[] lines = text.split("\\R");
        for (String raw : lines) {
            String line = raw.strip();
            if (line.startsWith("fatal:") || line.startsWith("error:") || line.startsWith("ERROR:")) {
                return line.replaceFirst("^(fatal|error|ERROR):\\s*", "");
            }
        }
        for (int i = lines.length - 1; i >= 0; i--) {
            if (!lines[i].isBlank()) {
                return lines[i].strip();
            }
        }
        return "exit " + entry.exitCode();
    }
}
