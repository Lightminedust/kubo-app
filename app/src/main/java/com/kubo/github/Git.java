package com.kubo.github;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * What git said about repositories on the server, read from the answers to {@link GitCommands}.
 *
 * <p>Every parser takes whatever the server printed and never throws on it: a line it cannot read is left out.
 */
public final class Git {

    private Git() {
    }

    /** How a file differs from the last commit. */
    public enum Kind {
        MODIFIED("changed"), ADDED("new"), DELETED("deleted"), RENAMED("renamed"), UNTRACKED("not in git"),
        CONFLICT("conflict");

        private final String word;

        Kind(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * One changed file.
     *
     * @param from what it was called before, empty unless it was renamed
     */
    public record Change(String file, Kind kind, boolean staged, String from) {

        public Change(String file, Kind kind, boolean staged) {
            this(file, kind, staged, "");
        }
    }

    /**
     * Who a commit made here would be from, and what is under way.
     *
     * @param name    empty when git does not know it
     * @param merging a merge was begun and is not over: everything goes in one commit
     */
    public record Author(String name, String email, boolean merging) {

        public static final Author NOBODY = new Author("", "", false);

        public boolean known() {
            return !name.isEmpty() && !email.isEmpty();
        }
    }

    /** One commit. */
    public record Commit(String hash, String author, Instant when, String subject) {
    }

    /**
     * One branch.
     *
     * @param remote   true for origin/something
     * @param upstream the branch it follows, empty when none
     */
    public record Branch(String name, boolean remote, String upstream, Instant when, String subject) {

        /** The name to switch to: a remote branch is switched to by its own name, git makes the local one. */
        public String local() {
            return remote && name.contains("/") ? name.substring(name.indexOf('/') + 1) : name;
        }
    }

    /**
     * One repository as the list shows it.
     *
     * @param branch   empty when detached
     * @param upstream empty when the branch follows nothing
     * @param fetched  when the server last asked its remote, null when never
     */
    public record Summary(String path, String owner, String branch, String upstream, int ahead, int behind,
                          int changes, int conflicts, String origin, String github, Instant last, String lastSubject,
                          Instant fetched) {

        public String name() {
            int slash = path.lastIndexOf('/');
            return slash < 0 || slash == path.length() - 1 ? path : path.substring(slash + 1);
        }

        /** Something to look at, in order: a conflict, then changes, then commits waiting. */
        public State state() {
            return conflicts > 0 ? State.CONFLICT : changes > 0 ? State.CHANGED : behind > 0 ? State.BEHIND
                    : ahead > 0 ? State.AHEAD : upstream.isEmpty() ? State.ALONE : State.CLEAN;
        }
    }

    /** What a repository needs, in one word: what the colour on its row says. */
    public enum State {
        CONFLICT("a conflict"), CHANGED("changed here"), BEHIND("can pull"), AHEAD("not pushed"),
        ALONE("follows nothing"), CLEAN("up to date");

        private final String word;

        State(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * One repository in full.
     *
     * @param problem what git said instead of a status, empty when it answered
     * @param key     the ssh command the repository pulls with, empty when the account's own keys
     */
    public record Repository(String path, String owner, String branch, String head, String upstream, int ahead,
                             int behind, boolean upstreamGone, List<Change> changes, List<Commit> history,
                             List<Commit> incoming, List<Commit> outgoing, List<Branch> branches, String origin,
                             String github, int stashes, Instant fetched, String key, String problem, Author author) {

        public Repository(String path, String owner, String branch, String head, String upstream, int ahead, int behind,
                          boolean upstreamGone, List<Change> changes, List<Commit> history, List<Commit> incoming,
                          List<Commit> outgoing, List<Branch> branches, String origin, String github, int stashes,
                          Instant fetched, String key, String problem) {
            this(path, owner, branch, head, upstream, ahead, behind, upstreamGone, changes, history, incoming, outgoing,
                    branches, origin, github, stashes, fetched, key, problem, Author.NOBODY);
        }

        /** Whether what is committed here has not reached GitHub yet: a branch that follows nothing never did. */
        public boolean unsent() {
            return !branch.isEmpty() && !origin.isEmpty() && (ahead > 0 || (upstream.isEmpty() || upstreamGone) && !head.isEmpty());
        }

        public boolean kubosKey() {
            return key.contains("/.ssh/kubo_");
        }

        public long conflicts() {
            return changes.stream().filter(change -> change.kind() == Kind.CONFLICT).count();
        }
    }

    /** What a name on a commit is: a branch here, a branch on a remote, a tag, or HEAD on its own. */
    public enum RefKind { LOCAL, REMOTE, TAG, HEAD }

    /**
     * One name on a commit.
     *
     * @param head true for the branch HEAD points at, or for a detached HEAD
     */
    public record Ref(String name, RefKind kind, boolean head) {
    }

    /** One commit of the graph, with its parents in order: the first is the line it continues. */
    public record GraphCommit(String hash, List<String> parents, String author, Instant when, List<Ref> refs,
                              String subject) {

        public String shortHash() {
            return hash.length() > 7 ? hash.substring(0, 7) : hash;
        }

        public boolean merge() {
            return parents.size() > 1;
        }
    }

    /** One file a commit changed, with its lines added and taken out; -1 for a binary file. */
    public record FileStat(String file, String shown, int added, int deleted) {

        public boolean binary() {
            return added < 0;
        }
    }

    /** One commit in full: its whole message and the files it changed. */
    public record CommitDetail(String hash, List<String> parents, String author, Instant when, String subject,
                               String body, List<FileStat> files) {
    }

    /** The answer to {@link GitCommands#graph(String, boolean)}: newest first, every parent before its child. */
    public static List<GraphCommit> parseGraph(String output) {
        List<GraphCommit> commits = new ArrayList<>();
        if (output == null) {
            return commits;
        }
        for (String line : output.split("\\R")) {
            String[] parts = line.split("\u001f", 6);
            if (parts.length < 6 || !parts[0].matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
                continue;
            }
            List<String> parents = parts[1].isBlank() ? List.of() : List.of(parts[1].strip().split(" "));
            commits.add(new GraphCommit(parts[0], parents, parts[2], seconds(parts[3]), refs(parts[4]),
                    parts[5]));
        }
        return List.copyOf(commits);
    }

    /** The names on a commit, from a %D printed with --decorate=full. */
    static List<Ref> refs(String decoration) {
        List<Ref> refs = new ArrayList<>();
        if (decoration == null || decoration.isBlank()) {
            return refs;
        }
        String headOn = null;
        for (String raw : decoration.split(", ")) {
            String item = raw.strip();
            if (item.startsWith("HEAD -> ")) {
                headOn = item.substring("HEAD -> ".length());
                item = headOn;
            } else if (item.equals("HEAD")) {
                refs.add(new Ref("HEAD", RefKind.HEAD, true));
                continue;
            }
            if (item.startsWith("tag: ")) {
                item = item.substring("tag: ".length());
            }
            if (item.startsWith("refs/heads/")) {
                refs.add(new Ref(item.substring("refs/heads/".length()), RefKind.LOCAL, item.equals(headOn)));
            } else if (item.startsWith("refs/remotes/") && !item.endsWith("/HEAD")) {
                refs.add(new Ref(item.substring("refs/remotes/".length()), RefKind.REMOTE, false));
            } else if (item.startsWith("refs/tags/")) {
                refs.add(new Ref(item.substring("refs/tags/".length()), RefKind.TAG, false));
            }
        }
        // The branch HEAD is on first, then the other branches, the remotes, the tags.
        refs.sort(java.util.Comparator.comparing((Ref ref) -> !ref.head()).thenComparing(Ref::kind));
        return List.copyOf(refs);
    }

    /** The answer to {@link GitCommands#commit(String, String)}. */
    public static CommitDetail parseCommit(String output) {
        if (output == null) {
            return null;
        }
        int end = output.indexOf('\u001e');
        if (end < 0) {
            return null;
        }
        String[] head = output.substring(0, end).split("\u001f", 6);
        if (head.length < 6 || !head[0].strip().matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
            return null;
        }
        String message = head[5].strip();
        int newline = message.indexOf('\n');
        String subject = newline < 0 ? message : message.substring(0, newline).strip();
        String body = newline < 0 ? "" : message.substring(newline + 1).strip();
        List<FileStat> files = new ArrayList<>();
        for (String line : output.substring(end + 1).split("\\R")) {
            String[] stat = line.split("\t", 3);
            if (stat.length < 3) {
                continue;
            }
            boolean binary = stat[0].equals("-");
            files.add(new FileStat(renamedTo(stat[2]), stat[2], binary ? -1 : number(stat[0]),
                    binary ? -1 : number(stat[1])));
        }
        List<String> parents = head[1].isBlank() ? List.of() : List.of(head[1].strip().split(" "));
        return new CommitDetail(head[0].strip(), parents, head[2], seconds(head[4]), subject, body,
                List.copyOf(files));
    }

    /** The path a rename ended at, from numstat's "src/{a => b}.js" or "a.js => b.js". */
    static String renamedTo(String shown) {
        int open = shown.indexOf('{');
        int arrow = shown.indexOf(" => ");
        if (open >= 0 && arrow > open) {
            int close = shown.indexOf('}', arrow);
            if (close > arrow) {
                String result = shown.substring(0, open) + shown.substring(arrow + 4, close) + shown.substring(close + 1);
                return result.replace("//", "/");
            }
        }
        return arrow >= 0 ? shown.substring(arrow + 4) : shown;
    }

    /** The answer to {@link GitCommands#find()}. */
    public static List<Summary> parseFound(String output) {
        List<Summary> found = new ArrayList<>();
        if (output == null) {
            return found;
        }
        Builder current = null;
        for (String line : output.split("\\R")) {
            if (line.startsWith("@@repo\t")) {
                if (current != null) {
                    found.add(current.summary());
                }
                current = new Builder(line.substring("@@repo\t".length()));
                continue;
            }
            if (current == null) {
                continue;
            }
            if (line.startsWith("# ")) {
                current.header(line);
                continue;
            }
            int tab = line.indexOf('\t');
            if (tab < 0) {
                continue;
            }
            String key = line.substring(0, tab);
            String value = line.substring(tab + 1).strip();
            switch (key) {
                case "owner" -> current.owner = value;
                case "changes" -> current.changes = number(value);
                case "conflicts" -> current.conflicts = number(value);
                case "origin" -> current.origin = clean(value);
                case "last" -> {
                    String[] parts = value.split("\u001f", 2);
                    current.last = seconds(parts[0]);
                    current.lastSubject = parts.length > 1 ? parts[1] : "";
                }
                case "fetched" -> current.fetched = seconds(value);
                default -> { }
            }
        }
        if (current != null) {
            found.add(current.summary());
        }
        return found;
    }

    /** The answer to {@link GitCommands#read(String)}. */
    public static Repository parseRepository(String path, String output) {
        Builder header = new Builder(path);
        List<Change> changes = new ArrayList<>();
        String problem = "";
        for (String line : section(output, "status").split("\\R")) {
            if (line.startsWith("# ")) {
                header.header(line);
            } else if (line.startsWith("fatal:") || line.startsWith("error:")) {
                problem = problem.isEmpty() ? line.substring(line.indexOf(':') + 1).strip() : problem;
            } else {
                Change change = change(line);
                if (change != null) {
                    changes.add(change);
                }
            }
        }
        String origin = clean(section(output, "origin").strip());
        List<Branch> branches = new ArrayList<>();
        for (String line : section(output, "branches").split("\\R")) {
            String[] parts = line.split("\u001f", -1);
            if (parts.length < 4 || parts[0].endsWith("/HEAD")) {
                continue;
            }
            boolean remote = parts[0].startsWith("refs/remotes/");
            String name = parts[0].replaceFirst("^refs/(heads|remotes)/", "");
            branches.add(new Branch(name, remote, parts[1], seconds(parts[2]), parts[3]));
        }
        String owner = section(output, "owner").strip();
        return new Repository(path, owner, header.branch, header.head, header.upstream, header.ahead, header.behind,
                header.gone, List.copyOf(changes), commits(section(output, "log")),
                commits(section(output, "incoming")), commits(section(output, "outgoing")), List.copyOf(branches),
                origin, GitHubCommands.repository(origin).orElse(""), number(section(output, "stash").strip()),
                seconds(section(output, "fetched").strip()), section(output, "key").strip(), problem,
                new Author(section(output, "name").strip(), section(output, "email").strip(),
                        section(output, "merging").strip().equals("yes")));
    }

    /** One line of porcelain v2 status, or null for a header or a line it cannot read. */
    static Change change(String line) {
        if (line.startsWith("? ")) {
            return new Change(unquote(line.substring(2)), Kind.UNTRACKED, false);
        }
        String[] parts;
        if (line.startsWith("1 ")) {
            parts = line.split(" ", 9);
            if (parts.length < 9) {
                return null;
            }
            return new Change(unquote(parts[8]), kind(parts[1]), parts[1].charAt(0) != '.');
        }
        if (line.startsWith("2 ")) {
            parts = line.split(" ", 10);
            if (parts.length < 10) {
                return null;
            }
            String file = parts[9];
            int tab = file.indexOf('\t');
            return new Change(unquote(tab < 0 ? file : file.substring(0, tab)), Kind.RENAMED,
                    parts[1].charAt(0) != '.', tab < 0 ? "" : unquote(file.substring(tab + 1)));
        }
        if (line.startsWith("u ")) {
            parts = line.split(" ", 11);
            return parts.length < 11 ? null : new Change(unquote(parts[10]), Kind.CONFLICT, false);
        }
        return null;
    }

    private static Kind kind(String xy) {
        if (xy.length() < 2) {
            return Kind.MODIFIED;
        }
        if (xy.indexOf('A') >= 0) {
            return Kind.ADDED;
        }
        if (xy.indexOf('D') >= 0) {
            return Kind.DELETED;
        }
        if (xy.indexOf('R') >= 0 || xy.indexOf('C') >= 0) {
            return Kind.RENAMED;
        }
        return Kind.MODIFIED;
    }

    static List<Commit> commits(String block) {
        List<Commit> commits = new ArrayList<>();
        for (String line : block.split("\\R")) {
            String[] parts = line.split("\u001f", 4);
            if (parts.length == 4 && parts[0].matches("[0-9a-f]{4,40}")) {
                commits.add(new Commit(parts[0], parts[1], seconds(parts[2]), parts[3]));
            }
        }
        return List.copyOf(commits);
    }

    /** A remote as it can be shown: any user and password in it taken out. */
    static String clean(String remote) {
        if (remote == null) {
            return "";
        }
        return remote.strip().replaceFirst("^(https?://)[^/@]*@", "$1");
    }

    /** A C-quoted path as git prints one with unusual characters, read back as far as plain text goes. */
    public static String unquote(String file) {
        if (file.length() < 2 || !file.startsWith("\"") || !file.endsWith("\"")) {
            return file;
        }
        // Quoted like a C string, an accent as the octal of each of its bytes.
        byte[] bytes = file.substring(1, file.length() - 1).getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream plain = new ByteArrayOutputStream(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] != '\\' || i + 1 == bytes.length) {
                plain.write(bytes[i]);
                continue;
            }
            char next = (char) bytes[++i];
            if (next >= '0' && next <= '3' && i + 2 < bytes.length) {
                plain.write((next - '0') * 64 + (bytes[i + 1] - '0') * 8 + bytes[i + 2] - '0');
                i += 2;
            } else {
                int known = "abtnvfr".indexOf(next);
                plain.write(known < 0 ? next : 7 + known);
            }
        }
        return plain.toString(StandardCharsets.UTF_8);
    }

    static String section(String output, String name) {
        return com.kubo.network.LinkCommands.section(output, name);
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Instant seconds(String text) {
        try {
            long value = Long.parseLong(text.strip());
            return value > 0 ? Instant.ofEpochSecond(value) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "3 days ago", the way every age in Kubo is said. */
    public static String age(Instant when, Instant now) {
        if (when == null) {
            return com.kubo.i18n.Words.t("never");
        }
        long seconds = Math.max(0, now.getEpochSecond() - when.getEpochSecond());
        if (seconds < 90) {
            return com.kubo.i18n.Words.t("just now");
        }
        if (seconds < 3600) {
            return com.kubo.i18n.Words.t("{0} min ago", seconds / 60);
        }
        if (seconds < 86_400 * 2) {
            return com.kubo.i18n.Words.t("{0} h ago", seconds / 3600);
        }
        if (seconds < 86_400 * 60) {
            return com.kubo.i18n.Words.t("{0} days ago", seconds / 86_400);
        }
        return com.kubo.i18n.Words.t("{0} months ago", seconds / (86_400 * 30));
    }

    /** The header lines a repository's status starts with, gathered while reading. */
    private static final class Builder {
        final String path;
        String owner = "";
        String branch = "";
        String head = "";
        String upstream = "";
        int ahead;
        int behind;
        boolean gone;
        boolean counted;
        int changes;
        int conflicts;
        String origin = "";
        Instant last;
        String lastSubject = "";
        Instant fetched;

        Builder(String path) {
            this.path = path;
        }

        void header(String line) {
            String[] parts = line.split(" ", 3);
            if (parts.length < 3) {
                return;
            }
            switch (parts[1]) {
                case "branch.oid" -> head = parts[2].startsWith("(") ? "" : parts[2].substring(0,
                        Math.min(7, parts[2].length()));
                case "branch.head" -> branch = parts[2].startsWith("(") ? "" : parts[2];
                case "branch.upstream" -> {
                    upstream = parts[2];
                    gone = !counted;
                }
                case "branch.ab" -> {
                    counted = true;
                    gone = false;
                    for (String part : parts[2].split(" ")) {
                        if (part.startsWith("+")) {
                            ahead = number(part.substring(1));
                        } else if (part.startsWith("-")) {
                            behind = number(part.substring(1));
                        }
                    }
                }
                default -> { }
            }
        }

        Summary summary() {
            return new Summary(path, owner, branch, upstream, ahead, behind, changes, conflicts, origin,
                    GitHubCommands.repository(origin).orElse(""), last, lastSubject, fetched);
        }
    }
}
