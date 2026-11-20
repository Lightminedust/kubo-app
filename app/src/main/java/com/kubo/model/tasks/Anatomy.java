package com.kubo.model.tasks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a scheduled task is made of on the disk: the file it is written in, the unit it starts, the program or
 * script it runs, and what that script reads, writes, logs and deletes.
 *
 * <p>Built in two steps, both without the server. {@link #plan} reads the task itself: its line, or its timer and
 * service. {@link #touches} reads the script, once its text has come back. Whether each path exists is asked of
 * the server between the two, and set with {@link Part#seen}.
 *
 * <p>What a script touches is read from its text, not from running it: a path written in a string, the target
 * of a redirection, the last argument of a copy. It is what the script says, which is what a person reading it
 * would see, and it is shown as that.
 */
public record Anatomy(List<Part> parts, int own) {

    /** What a path is to the task. In the order they are drawn, and for the files a script touches, the order of
     * how much they matter: deleting before writing before logging before reading. */
    public enum Role {
        /** The crontab or the timer file it is written in. */
        WRITTEN_IN,
        /** The service a timer starts. */
        STARTS,
        /** The folder it runs from. */
        WORKS_IN,
        /** The program or script it runs. */
        RUNS,
        /** What it removes. */
        DELETES,
        /** What it writes to, or creates. */
        WRITES,
        /** Where its output goes. */
        LOGS,
        /** What it reads: data, a configuration it loads. */
        READS
    }

    /** What the server said about a path. */
    public enum Seen {
        /** Not asked yet. */
        UNKNOWN,
        /** A file. */
        FILE,
        /** A folder. */
        FOLDER,
        /** Something else: a socket, a device. */
        OTHER,
        /** Not there. For the script a task runs, the task is broken. */
        MISSING
    }

    /**
     * One piece.
     *
     * @param path  the path on the server; empty for a piece with none, such as a user's crontab
     * @param label how to name it when the path says nothing: "crontab of xana"
     * @param note  how it was found or what is true about it: "line 12", "from PATH"
     * @param text  true for a file whose text the editor can open
     * @param size  its size in bytes, when it is a file
     */
    public record Part(Role role, String path, String label, String note, Seen seen, boolean text, long size) {

        public Part {
            Objects.requireNonNull(role, "role");
            path = path == null ? "" : path;
            label = label == null ? "" : label;
            note = note == null ? "" : note;
            seen = seen == null ? Seen.UNKNOWN : seen;
        }

        Part(Role role, String path, String note) {
            this(role, path, "", note, Seen.UNKNOWN, false, 0);
        }

        /** The same piece, with what the server said about it. */
        public Part seen(Seen what, boolean isText, long bytes) {
            return new Part(role, path, label, note, what, isText, bytes);
        }

        /** True when this piece points at a path the server can be asked about. */
        public boolean hasPath() {
            return path.startsWith("/");
        }
    }

    /**
     * @param own how many of the parts come from the task itself; the ones after are what its script touches
     */
    public Anatomy {
        parts = List.copyOf(parts);
        own = Math.max(0, Math.min(own, parts.size()));
    }

    /** Pieces that all come from the task itself. */
    public Anatomy(List<Part> parts) {
        this(parts, parts.size());
    }

    /** The piece the task runs: the script when there is one, else the program. */
    public Part script() {
        Part found = null;
        for (Part part : parts) {
            if (part.role() == Role.RUNS && part.hasPath()) {
                found = part;
            }
        }
        return found;
    }

    /** The folder it runs from, or empty. */
    public String workingDirectory() {
        for (Part part : parts) {
            if (part.role() == Role.WORKS_IN) {
                return part.path();
            }
        }
        return "";
    }

    /** The paths to ask the server about. */
    public List<String> paths() {
        return parts.stream().filter(Part::hasPath).map(Part::path).distinct().toList();
    }

    /** The same anatomy with what the server said about each path. */
    public Anatomy seen(Map<String, Part> facts) {
        List<Part> updated = new ArrayList<>();
        for (Part part : parts) {
            Part fact = facts.get(part.path());
            updated.add(fact == null ? part : part.seen(fact.seen(), fact.text(), fact.size()));
        }
        return new Anatomy(updated, own);
    }

    /** The same anatomy with what the script touches added after its own pieces. */
    public Anatomy with(List<Part> touched) {
        List<Part> all = new ArrayList<>(parts);
        java.util.Set<String> known = new java.util.HashSet<>(paths());
        for (Part part : touched) {
            if (known.add(part.path())) {
                all.add(part);
            }
        }
        return new Anatomy(all, own);
    }

    // From the task

    private static final Set<String> INTERPRETERS = Set.of("php", "python", "python3", "python2", "node", "nodejs",
            "bash", "sh", "dash", "zsh", "perl", "ruby", "deno", "bun");
    private static final Set<String> WRAPPERS = Set.of("nice", "ionice", "flock", "timeout", "env", "sudo",
            "runuser", "chronic", "nohup", "setsid", "exec", "time", "cronic");
    private static final Pattern REDIRECT = Pattern.compile("(?:^|[^0-9&<>])(\\d?)(>>?)\\s*(/[^\\s;&|)]+)");

    /**
     * The pieces a task shows without reading anything more: where it is written, the unit, the folder it runs
     * from, the program or script, and where a redirection sends its output.
     */
    public static Anatomy plan(Task task) {
        List<Part> parts = new ArrayList<>();
        String command;
        if (task.kind() == Task.Kind.TIMER && task.timer() != null) {
            TimerTask timer = task.timer();
            Map<String, String> details = timer.details();
            String timerFile = details.getOrDefault("TimerFragmentPath", "");
            parts.add(new Part(Role.WRITTEN_IN, timerFile, timer.id(), timerFile.isEmpty() ? "" : "the timer",
                    Seen.UNKNOWN, false, 0));
            String serviceFile = details.getOrDefault("FragmentPath", "");
            parts.add(new Part(Role.STARTS, serviceFile, timer.unit(), "the service it starts", Seen.UNKNOWN, false,
                    0));
            String directory = details.getOrDefault("WorkingDirectory", "");
            if (directory.startsWith("/")) {
                parts.add(new Part(Role.WORKS_IN, directory, "WorkingDirectory"));
            }
            for (String key : List.of("StandardOutput", "StandardError")) {
                String value = details.getOrDefault(key, "");
                int colon = value.indexOf(':');
                if (colon > 0 && value.substring(colon + 1).startsWith("/")) {
                    parts.add(new Part(Role.LOGS, value.substring(colon + 1), key + "=" + value.substring(0, colon)));
                }
            }
            for (String file : environmentFiles(details.getOrDefault("EnvironmentFiles", ""))) {
                parts.add(new Part(Role.READS, file, "EnvironmentFile"));
            }
            command = timer.command();
        } else if (task.cron() != null) {
            CronJob job = task.cron();
            if (job.source().kind() == CronSource.Kind.USER) {
                parts.add(new Part(Role.WRITTEN_IN, "", "crontab of " + job.source().name(),
                        "kubo changes it through crontab", Seen.UNKNOWN, false, 0));
            } else {
                parts.add(new Part(Role.WRITTEN_IN, job.source().name(), "", "line " + (job.line() + 1),
                        Seen.UNKNOWN, false, 0));
            }
            command = job.command();
        } else {
            return new Anatomy(parts);
        }
        parts.addAll(fromCommand(command, parts.stream().filter(part -> part.role() == Role.WORKS_IN)
                .map(Part::path).findFirst().orElse("")));
        return new Anatomy(dedupe(parts));
    }

    /** systemd's EnvironmentFiles, "/etc/default/x (ignore_errors=no)" one after the other. */
    private static List<String> environmentFiles(String value) {
        List<String> files = new ArrayList<>();
        Matcher found = Pattern.compile("(/[^\\s()]+)").matcher(value);
        while (found.find()) {
            files.add(found.group(1));
        }
        return files;
    }

    /** The folder, the program and its script, and the redirections of a command line. */
    static List<Part> fromCommand(String command, String directory) {
        List<Part> parts = new ArrayList<>();
        String text = command == null ? "" : command.strip();
        // Where its output goes: the redirections, not counting the ones to nowhere.
        Matcher redirect = REDIRECT.matcher(text);
        while (redirect.find()) {
            String path = clean(redirect.group(3));
            if (!path.startsWith("/dev/")) {
                parts.add(new Part(redirect.group(1).equals("2") || path.endsWith(".log") || path.startsWith("/var/log")
                        ? Role.LOGS : Role.WRITES, path, redirect.group(2) + " in the line"));
            }
        }
        String bare = REDIRECT.matcher(text).replaceAll(" ");
        String folder = directory;
        String[] words = bare.split("\\s+");
        boolean program = false;
        for (int i = 0; i < words.length; i++) {
            String word = clean(words[i]);
            if (word.isEmpty() || word.equals("&&") || word.equals(";") || word.equals("||") || word.equals("(")
                    || word.equals("{") || word.equals("}")) {
                if (word.equals("&&") || word.equals(";") || word.equals("||")) {
                    program = false;
                }
                continue;
            }
            if (word.equals("cd") && i + 1 < words.length) {
                String target = clean(words[++i]);
                if (target.startsWith("/") && target.length() > 1) {
                    folder = target;
                    parts.add(new Part(Role.WORKS_IN, target, "cd in the line"));
                }
                continue;
            }
            if (program) {
                // After the program: a script for an interpreter, and the paths it is given.
                if (word.startsWith("-")) {
                    continue;
                }
                String path = resolve(word, folder);
                if (path != null) {
                    parts.add(new Part(Role.READS, path, "an argument"));
                }
                continue;
            }
            if (word.contains("=") && !word.startsWith("/") || WRAPPERS.contains(base(word)) || word.startsWith("-")
                    || word.matches("\\d+")) {
                continue;
            }
            if (word.equals("test") || word.equals("[")) {
                // test -x /usr/sbin/anacron || ...: a check, not what it runs.
                while (i + 1 < words.length && !words[i + 1].equals("||") && !words[i + 1].equals("&&")) {
                    i++;
                }
                continue;
            }
            if (word.equals("run-parts")) {
                for (int j = i + 1; j < words.length; j++) {
                    String target = clean(words[j]);
                    if (target.startsWith("/")) {
                        parts.add(new Part(Role.RUNS, target, "every script in the folder, one after the other"));
                        break;
                    }
                }
                program = true;
                i = words.length;
                continue;
            }
            program = true;
            String name = base(word);
            if (INTERPRETERS.contains(name)) {
                // The script is the first argument that is not an option.
                for (int j = i + 1; j < words.length; j++) {
                    String next = clean(words[j]);
                    if (next.equals("-c")) {
                        break;
                    }
                    if (next.startsWith("-") || next.isEmpty()) {
                        continue;
                    }
                    String path = resolve(next, folder);
                    if (path != null) {
                        parts.add(new Part(Role.RUNS, path, "run by " + name));
                    }
                    i = j;
                    break;
                }
                continue;
            }
            String path = resolve(word, folder);
            if (path != null) {
                parts.add(new Part(Role.RUNS, path, ""));
            } else {
                parts.add(new Part(Role.RUNS, "", word, "found in the PATH", Seen.UNKNOWN, false, 0));
            }
        }
        return parts;
    }

    /** An absolute path for a word, against the folder the line runs in, or null for a word that is not a path. */
    private static String resolve(String word, String folder) {
        if (word.startsWith("/")) {
            return word;
        }
        if (word.contains("$") || word.contains("`") || word.contains("*") || word.contains("~")) {
            return null;
        }
        boolean looksLikeFile = word.startsWith("./") || word.contains("/") || word.matches(".+\\.[A-Za-z0-9]{1,5}")
                || word.equals("artisan") || word.equals("manage.py");
        if (!looksLikeFile || folder.isEmpty()) {
            return null;
        }
        String relative = word.startsWith("./") ? word.substring(2) : word;
        return folder.endsWith("/") ? folder + relative : folder + "/" + relative;
    }

    // From the script

    private static final Pattern ASSIGN = Pattern.compile(
            "^\\s*(?:export\\s+|readonly\\s+|local\\s+|declare\\s+(?:-\\w+\\s+)?)?([A-Za-z_][A-Za-z0-9_]*)=[\"']?([^\"'\\s;]*)");
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{?([A-Za-z_][A-Za-z0-9_]*)}?");
    private static final Pattern PATH = Pattern.compile("(?<![A-Za-z0-9_.$:/-])(/(?:[A-Za-z0-9._@%+=:,~-]+/?)+)");
    /** Paths that are the system's, not the task's: programs it calls, devices, the kernel's files. */
    private static final List<String> NOISE = List.of("/dev/", "/proc/", "/sys/", "/bin/", "/sbin/", "/usr/bin/",
            "/usr/sbin/", "/usr/lib/", "/lib/", "/usr/share/", "/usr/local/bin/", "/usr/local/sbin/", "/run/systemd/");
    private static final Set<String> NOISE_EXACT = Set.of("/", "/dev/null", "/bin", "/usr/bin", "/tmp", "/dev",
            "/usr", "/etc", "/var");
    private static final int MOST = 24;

    /**
     * What a script's text says it touches: the paths in it, with a variable set to a path once followed where it
     * is used, each with the role its line gives it. For a shell script the comments are left out.
     *
     * @param directory the folder it runs from, for nothing more than the paths written relative to it
     */
    public static List<Part> touches(String text, String scriptPath, String directory) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        boolean shell = text.startsWith("#!") && text.lines().findFirst().orElse("").matches(".*\\b(ba|da|z)?sh\\b.*")
                || scriptPath.endsWith(".sh");
        Map<String, String> variables = new HashMap<>();
        if (!directory.isEmpty()) {
            variables.put("PWD", directory);
        }
        Map<String, Part> found = new LinkedHashMap<>();
        String[] lines = text.split("\\R");
        for (int index = 0; index < lines.length && index < 4000; index++) {
            String line = lines[index];
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) {
                continue;
            }
            Matcher assign = ASSIGN.matcher(line);
            if (shell && assign.find()) {
                String value = expand(assign.group(2), variables);
                if (value.startsWith("/")) {
                    variables.put(assign.group(1), value);
                }
            }
            String expanded = shell ? expand(line, variables) : line;
            Matcher path = PATH.matcher(expanded);
            List<int[]> spans = new ArrayList<>();
            List<String> paths = new ArrayList<>();
            while (path.find()) {
                String clean = clean(path.group(1));
                char after = path.end(1) < expanded.length() ? expanded.charAt(path.end(1)) : ' ';
                if ("$`*{?[(".indexOf(after) >= 0) {
                    // A name built when it runs, a date in it: the folder it is made in is what is known.
                    int slash = clean.lastIndexOf('/');
                    clean = slash > 0 ? clean.substring(0, slash) : "";
                }
                if (clean.length() < 2 || noise(clean)) {
                    continue;
                }
                paths.add(clean);
                spans.add(new int[]{path.start(1), path.end(1)});
            }
            for (int i = 0; i < paths.size(); i++) {
                Role role = roleOf(expanded, spans.get(i)[0], paths.get(i), i, paths.size());
                String p = paths.get(i);
                Part part = new Part(role, p, "line " + (index + 1));
                Part before = found.get(p);
                if (before == null || role.ordinal() < before.role().ordinal()) {
                    found.put(p, before == null ? part : new Part(role, p, before.note()));
                }
            }
        }
        List<Part> list = new ArrayList<>(found.values());
        list.removeIf(part -> part.path().equals(scriptPath));
        list.sort((a, b) -> Integer.compare(a.role().ordinal(), b.role().ordinal()));
        return list.size() > MOST ? list.subList(0, MOST) : list;
    }

    private static boolean noise(String path) {
        if (NOISE_EXACT.contains(path) || path.startsWith("//")) {
            return true;
        }
        for (String prefix : NOISE) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** What a line does with one of its paths. */
    private static Role roleOf(String line, int start, String path, int index, int count) {
        boolean last = index == count - 1;
        String before = line.substring(0, start);
        String lower = line.toLowerCase(Locale.ROOT).strip();
        if (before.matches(".*\\d?>>?\\s*[\"']?$") || before.matches(".*\\btee\\s+(-a\\s+)?[\"']?$")) {
            return path.endsWith(".log") || path.startsWith("/var/log") ? Role.LOGS : Role.WRITES;
        }
        if (lower.matches("^(sudo\\s+)?rm\\s.*") || lower.contains("-delete") || lower.matches(".*\\bunlink\\b.*")
                || lower.matches(".*\\brmdir\\b.*")) {
            return Role.DELETES;
        }
        if (lower.matches("^(sudo\\s+)?(mkdir|touch|truncate|chmod|chown|ln)\\s.*")) {
            return Role.WRITES;
        }
        if (lower.matches("^(sudo\\s+)?tar\\s+-?[a-z]*c[a-z]*\\s.*")) {
            // tar c: the first path is the archive it makes, the others what goes in.
            return index == 0 ? Role.WRITES : Role.READS;
        }
        if (lower.matches("^(sudo\\s+)?(cp|mv|rsync|scp|install)\\s.*")) {
            return last && count > 1 ? Role.WRITES : Role.READS;
        }
        if (before.matches(".*\\b(-f|--file|-o|--output|--result-file|--log-file)[ =]\\s*$")
                && lower.matches("^(sudo\\s+)?(tar|zip|pg_dump|mysqldump|mongodump|curl|wget|gzip|xz|zstd)\\s.*")) {
            return Role.WRITES;
        }
        if (before.matches(".*\\bcd\\s+$")) {
            return Role.WORKS_IN;
        }
        if (path.endsWith(".log") || path.startsWith("/var/log")) {
            return Role.LOGS;
        }
        return Role.READS;
    }

    private static String expand(String text, Map<String, String> variables) {
        if (variables.isEmpty() || !text.contains("$")) {
            return text;
        }
        Matcher variable = VARIABLE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (variable.find()) {
            String value = variables.get(variable.group(1));
            variable.appendReplacement(out, Matcher.quoteReplacement(value == null ? variable.group() : value));
        }
        variable.appendTail(out);
        return out.toString();
    }

    /** A path without the quotes, brackets and punctuation around it. */
    private static String clean(String word) {
        String text = word.replaceAll("^[\"'(`]+", "").replaceAll("[\"'`);,:.]+$", "");
        int glob = indexOfAny(text, "*?[{$");
        if (glob >= 0) {
            // A pattern or a name built at run time: the folder it lives in is what can be shown.
            int slash = text.lastIndexOf('/', glob);
            text = slash > 0 ? text.substring(0, slash) : slash == 0 ? "/" : "";
        }
        return text.length() > 1 && text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
    }

    private static int indexOfAny(String text, String characters) {
        int best = -1;
        for (char c : characters.toCharArray()) {
            int at = text.indexOf(c);
            if (at >= 0 && (best < 0 || at < best)) {
                best = at;
            }
        }
        return best;
    }

    private static String base(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    /** The pieces in their order, one per path, the strongest role kept. */
    private static List<Part> dedupe(List<Part> parts) {
        Map<String, Part> byPath = new LinkedHashMap<>();
        List<Part> pathless = new ArrayList<>();
        for (Part part : parts) {
            if (!part.hasPath()) {
                pathless.add(part);
                continue;
            }
            Part before = byPath.get(part.path());
            if (before == null || part.role().ordinal() < before.role().ordinal()) {
                byPath.put(part.path(), before == null ? part : new Part(part.role(), part.path(),
                        part.label().isEmpty() ? before.label() : part.label(), part.note(), Seen.UNKNOWN, false, 0));
            }
        }
        List<Part> all = new ArrayList<>(pathless);
        all.addAll(byPath.values());
        all.sort((a, b) -> Integer.compare(a.role().ordinal(), b.role().ordinal()));
        return all;
    }
}
