package com.kubo.shell;

import com.kubo.shell.ShellLexer.Kind;
import com.kubo.shell.ShellLexer.Token;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What can be typed where the caret is: a command at the start of a command, its options after it, a variable
 * after "$", a file of the server after a "/". The words come from the script itself first, then from what the
 * shell and the server know.
 */
public final class ShellCompletion {

    private ShellCompletion() {
    }

    public enum Context { COMMAND, OPTION, WORD, VARIABLE, PATH, NONE }

    public enum ItemKind { SNIPPET, FUNCTION, COMMAND, OPTION, VERB, VARIABLE, FOLDER, FILE, KEY, VALUE, NAME }

    /** Marks where the caret goes in a snippet. */
    public static final char CARET = '\u0001';

    /**
     * One proposal.
     *
     * @param insert what replaces the word being typed; may hold {@link #CARET} and line breaks
     * @param hint   a few words in English, for {@code t()}, or a value shown as it is ({@code literal})
     * @param kind   what the command does, for a command: its colour
     */
    public record Item(String insert, String label, String hint, boolean literal, ItemKind type,
                       ScriptReading.Act.Kind kind) {
    }

    /**
     * Where the caret is.
     *
     * @param from    where the word being typed starts, the part replaced by a proposal
     * @param prefix  what is typed of it
     * @param command the command the word belongs to, for options and verbs
     * @param folder  for a path, the folder whose names are proposed, as typed ("/etc/", "~/")
     */
    public record Ask(Context context, int from, int caret, String prefix, String command, String folder) {
    }

    private static final String STOPS = " \t\n;|&()<>\"'`=";

    public static Ask at(String text, int caret) {
        int at = Math.max(0, Math.min(caret, text.length()));
        int from = at;
        while (from > 0 && STOPS.indexOf(text.charAt(from - 1)) < 0) {
            from--;
        }
        // "${NA": the brace is part of what is typed.
        String prefix = text.substring(from, at);
        int lineStart = text.lastIndexOf('\n', Math.max(0, from - 1)) + 1;
        if (from > 0 && text.charAt(from - 1) == '\n') {
            lineStart = from;
        }
        if (inComment(text, lineStart, from)) {
            return new Ask(Context.NONE, from, at, prefix, "", "");
        }
        if (prefix.startsWith("$") && !prefix.contains("/")) {
            if (prefix.startsWith("$(")) {
                return commandAt(text, lineStart, from + 2, at);
            }
            return new Ask(Context.VARIABLE, from, at, prefix, "", "");
        }
        int slash = prefix.lastIndexOf('/');
        if (slash >= 0 && (prefix.startsWith("/") || prefix.startsWith("~/") || prefix.startsWith("./")
                || prefix.startsWith("../") || prefix.startsWith("$"))) {
            return new Ask(Context.PATH, from + slash + 1, at, prefix.substring(slash + 1), "",
                    prefix.substring(0, slash + 1));
        }
        return commandAt(text, lineStart, from, at);
    }

    private static Ask commandAt(String text, int lineStart, int from, int at) {
        String prefix = text.substring(from, at);
        String before = text.substring(lineStart, from);
        List<Token> tokens = ShellLexer.lex(before + (prefix.isEmpty() ? "x" : prefix));
        Token last = tokens.isEmpty() ? null : tokens.get(tokens.size() - 1);
        String source = before + (prefix.isEmpty() ? "x" : prefix);
        String command = "";
        for (Token token : tokens) {
            if (token != last && token.kind() == Kind.COMMAND) {
                command = token.text(source);
            } else if (token != last && (token.kind() == Kind.OPERATOR || token.kind() == Kind.SUBSTITUTION)) {
                command = "";
            }
        }
        if (last == null || last.kind() == Kind.COMMAND || last.kind() == Kind.KEYWORD && command.isEmpty()) {
            return new Ask(Context.COMMAND, from, at, prefix, "", "");
        }
        if (prefix.startsWith("-")) {
            return new Ask(Context.OPTION, from, at, prefix, command, "");
        }
        return new Ask(command.isEmpty() ? Context.NONE : Context.WORD, from, at, prefix, command, "");
    }

    private static boolean inComment(String text, int lineStart, int from) {
        return ShellFixes.commentAt(text.substring(lineStart, from)) >= 0;
    }

    // Proposals

    private static final int MOST = 60;

    /**
     * The proposals for a place, without the files: those come from the server, see {@link #paths}.
     *
     * @param server the commands the server knows, empty until read
     */
    public static List<Item> items(Ask ask, ScriptReading reading, Collection<String> server) {
        List<Item> found = new ArrayList<>();
        String prefix = ask.prefix();
        switch (ask.context()) {
            case COMMAND -> {
                for (Map.Entry<String, String> snippet : SNIPPETS.entrySet()) {
                    if (snippet.getKey().startsWith(prefix)) {
                        found.add(new Item(snippet.getValue(), snippet.getKey(), "block", false, ItemKind.SNIPPET,
                                ScriptReading.Act.Kind.OTHER));
                    }
                }
                Set<String> seen = new LinkedHashSet<>();
                if (reading != null) {
                    for (String function : reading.functions()) {
                        if (function.startsWith(prefix) && seen.add(function)) {
                            found.add(new Item(function, function, "function of this script", false,
                                    ItemKind.FUNCTION, ScriptReading.Act.Kind.OTHER));
                        }
                    }
                }
                for (String name : COMMON) {
                    if (name.startsWith(prefix) && seen.add(name)) {
                        ScriptReading.Act.Kind kind = ScriptReading.kindOf(name);
                        found.add(new Item(name, name, word(kind), false, ItemKind.COMMAND, kind));
                    }
                }
                if (prefix.length() >= 1) {
                    for (String name : server) {
                        if (found.size() >= MOST) {
                            break;
                        }
                        if (name.startsWith(prefix) && seen.add(name)) {
                            ScriptReading.Act.Kind kind = ScriptReading.kindOf(name);
                            found.add(new Item(name, name, word(kind), false, ItemKind.COMMAND, kind));
                        }
                    }
                }
            }
            case OPTION -> {
                for (String[] option : OPTIONS.getOrDefault(ask.command(), List.of())) {
                    if (option[0].startsWith(prefix)) {
                        found.add(new Item(option[0], option[0], option[1], false, ItemKind.OPTION,
                                ScriptReading.Act.Kind.OTHER));
                    }
                }
            }
            case WORD -> {
                for (String[] verb : VERBS.getOrDefault(ask.command(), List.of())) {
                    if (verb[0].startsWith(prefix)) {
                        boolean literal = verb[1].startsWith("=");
                        found.add(new Item(verb[0], verb[0], literal ? verb[1].substring(1) : verb[1], literal,
                                ItemKind.VERB, ScriptReading.Act.Kind.OTHER));
                    }
                }
            }
            case VARIABLE -> {
                boolean braced = prefix.startsWith("${");
                String typed = prefix.substring(braced ? 2 : 1);
                Set<String> seen = new LinkedHashSet<>();
                if (reading != null) {
                    // Those the script sets first; the word being typed is not one to propose.
                    List<ScriptReading.Variable> variables = new ArrayList<>(reading.variables());
                    variables.sort((a, b) -> Boolean.compare(a.fromOutside(), b.fromOutside()));
                    for (ScriptReading.Variable variable : variables) {
                        String name = variable.name();
                        boolean typing = name.equals(typed) && variable.fromOutside() && variable.used().size() <= 1;
                        if (name.startsWith(typed) && !typing && seen.add(name)) {
                            String hint = variable.fromOutside() && !variable.system() ? "from outside"
                                    : variable.value().isEmpty() ? "set here" : variable.value();
                            found.add(new Item(braced ? "${" + name + "}" : "$" + name, "$" + name, hint,
                                    !variable.value().isEmpty() && !variable.fromOutside(), ItemKind.VARIABLE,
                                    ScriptReading.Act.Kind.OTHER));
                        }
                    }
                }
                for (String[] special : SPECIAL) {
                    if (special[0].startsWith(typed) && seen.add(special[0])) {
                        found.add(new Item(braced ? "${" + special[0] + "}" : "$" + special[0], "$" + special[0],
                                special[1], false, ItemKind.VARIABLE, ScriptReading.Act.Kind.OTHER));
                    }
                }
            }
            default -> {
            }
        }
        return found.size() > MOST ? List.copyOf(found.subList(0, MOST)) : List.copyOf(found);
    }

    /** The names of a folder that fit what is typed; folders end with "/" so the next one can be typed on. */
    public static List<Item> paths(Ask ask, Collection<String> folders, Collection<String> files) {
        List<Item> found = new ArrayList<>();
        boolean hidden = ask.prefix().startsWith(".");
        for (String name : folders) {
            if (name.startsWith(ask.prefix()) && (hidden || !name.startsWith("."))) {
                found.add(new Item(escape(name) + "/", name + "/", "", true, ItemKind.FOLDER,
                        ScriptReading.Act.Kind.OTHER));
            }
        }
        for (String name : files) {
            if (name.startsWith(ask.prefix()) && (hidden || !name.startsWith("."))) {
                found.add(new Item(escape(name), name, "", true, ItemKind.FILE, ScriptReading.Act.Kind.OTHER));
            }
        }
        return found.size() > MOST ? List.copyOf(found.subList(0, MOST)) : List.copyOf(found);
    }

    /**
     * The folder to list for a path being typed: "~/" is the home, relative ones start from the script's, a
     * variable the script set to a plain path stands for it. Empty when it cannot be known.
     */
    public static String folderToList(String folder, String home, String scriptFolder, ScriptReading reading) {
        if (folder.startsWith("~/")) {
            return home.replaceAll("/+$", "") + "/" + folder.substring(2);
        }
        if (folder.startsWith("$HOME/") || folder.startsWith("${HOME}/")) {
            return home.replaceAll("/+$", "") + "/" + folder.substring(folder.indexOf('/') + 1);
        }
        if (folder.startsWith("$") && reading != null) {
            String name = folder.substring(1, folder.indexOf('/')).replace("{", "").replace("}", "");
            for (ScriptReading.Variable variable : reading.variables()) {
                if (variable.name().equals(name) && variable.value().startsWith("/")) {
                    return variable.value().replaceAll("/+$", "") + "/" + folder.substring(folder.indexOf('/') + 1);
                }
            }
            return "";
        }
        if (folder.startsWith("./") || folder.startsWith("../")) {
            return scriptFolder.replaceAll("/+$", "") + "/" + folder;
        }
        return folder.startsWith("/") ? folder : "";
    }

    /** The text put in place of the word, with the snippet's lines indented like the line it starts on. */
    public static String indented(String insert, String indent) {
        return insert.replace("\n", "\n" + indent);
    }

    private static String escape(String name) {
        StringBuilder out = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (" \t'\"\\$`&;|()<>*?[]{}!#".indexOf(c) >= 0) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    /** A few words for what a command does, in English for {@code t()}. */
    public static String word(ScriptReading.Act.Kind kind) {
        return switch (kind) {
            case POWER -> "stops the machine";
            case USERS -> "changes accounts";
            case FIREWALL -> "changes the network";
            case PACKAGES -> "installs";
            case DELETES -> "deletes";
            case RIGHTS -> "changes rights";
            case SERVICE -> "drives services";
            case CONTAINER -> "drives containers";
            case SCHEDULE -> "schedules";
            case DATABASE -> "database";
            case MOVES -> "moves";
            case WRITES -> "writes";
            case COPIES -> "copies";
            case PACKS -> "packs";
            case NETWORK -> "reaches out";
            case RUNS -> "runs code";
            case STOPS -> "stops processes";
            case ASKS -> "asks";
            case PRINTS -> "prints";
            case READS -> "reads";
            case GOES -> "changes folder";
            case WAITS -> "waits";
            case EXITS -> "ends";
            case OTHER -> "";
        };
    }

    private static final Map<String, String> SNIPPETS = new LinkedHashMap<>();
    private static final List<String> COMMON = List.of("echo", "printf", "cd", "ls", "cat", "grep", "find", "cp",
            "mv", "rm", "mkdir", "chmod", "chown", "tar", "gzip", "rsync", "curl", "wget", "ssh", "scp",
            "systemctl", "docker", "git", "sed", "awk", "head", "tail", "sort", "uniq", "wc", "cut", "tr", "date",
            "sleep", "read", "test", "exit", "return", "export", "local", "source", "trap", "set", "shift",
            "logger", "mysqldump", "pg_dump", "crontab", "kill", "pkill", "touch", "ln", "df", "du", "tee",
            "xargs", "jq", "basename", "dirname", "realpath", "mktemp", "flock", "timeout", "nohup", "sudo");
    private static final Map<String, List<String[]>> OPTIONS = new LinkedHashMap<>();
    private static final Map<String, List<String[]>> VERBS = new LinkedHashMap<>();
    private static final List<String[]> SPECIAL = List.of(
            new String[]{"1", "first argument"}, new String[]{"2", "second argument"},
            new String[]{"@", "every argument"}, new String[]{"#", "how many arguments"},
            new String[]{"?", "last exit status"}, new String[]{"0", "this script"},
            new String[]{"HOME", "home folder"}, new String[]{"USER", "who runs it"},
            new String[]{"PWD", "current folder"}, new String[]{"HOSTNAME", "this machine"},
            new String[]{"PATH", "where programs are"}, new String[]{"RANDOM", "a random number"});

    static {
        SNIPPETS.put("if", "if [ " + CARET + " ]; then\n  \nfi");
        SNIPPETS.put("for", "for f in " + CARET + "; do\n  \ndone");
        SNIPPETS.put("while", "while read -r line; do\n  " + CARET + "\ndone < ");
        SNIPPETS.put("until", "until " + CARET + "; do\n  sleep 1\ndone");
        SNIPPETS.put("case", "case \"$1\" in\n  " + CARET + ") ;;\n  *) ;;\nesac");
        SNIPPETS.put("function", "name() {\n  " + CARET + "\n}");

        options("rm", "-r", "recursive", "-f", "no questions", "-i", "asks first", "-v", "says each one");
        options("cp", "-r", "recursive", "-a", "keeps everything", "-p", "keeps rights and dates", "-u",
                "newer only", "-v", "says each one");
        options("mv", "-f", "no questions", "-i", "asks first", "-n", "never replaces", "-v", "says each one");
        options("mkdir", "-p", "parents too, no error if there", "-m", "rights");
        options("chmod", "-R", "recursive");
        options("chown", "-R", "recursive");
        options("ls", "-l", "details", "-a", "hidden ones too", "-h", "readable sizes", "-t", "newest first",
                "-1", "one per line");
        options("tar", "-c", "create", "-x", "extract", "-t", "list", "-z", "gzip", "-j", "bzip2", "-J", "xz",
                "-f", "archive file", "-C", "into folder", "-v", "says each one");
        options("find", "-name", "by name", "-type", "f file, d folder", "-mtime", "days old", "-size", "by size",
                "-delete", "deletes", "-exec", "runs on each", "-maxdepth", "depth");
        options("grep", "-r", "recursive", "-i", "any case", "-v", "lines without", "-n", "line numbers", "-c",
                "count", "-l", "file names", "-E", "extended", "-q", "quiet");
        options("curl", "-f", "fails on error", "-s", "silent", "-S", "shows errors", "-L", "follows",
                "-o", "to a file", "-X", "method", "-H", "header", "-d", "data");
        options("wget", "-q", "quiet", "-O", "to a file", "-P", "into folder", "-c", "continues");
        options("rsync", "-a", "keeps everything", "-z", "compressed", "-v", "says each one", "--delete",
                "deletes what is not in the source", "-n", "dry run", "-e", "how to connect", "--exclude", "skips");
        options("sed", "-i", "in place", "-n", "quiet", "-e", "script", "-E", "extended");
        options("head", "-n", "lines");
        options("tail", "-n", "lines", "-f", "follows");
        options("sort", "-n", "numbers", "-r", "reverse", "-u", "unique", "-k", "key");
        options("echo", "-n", "no newline", "-e", "reads \\n");
        options("read", "-r", "keeps backslashes", "-p", "prompt", "-s", "hidden", "-t", "timeout");
        options("ssh", "-i", "key", "-p", "port", "-o", "option");
        options("set", "-e", "stops on error", "-u", "unset is an error", "-x", "prints each line", "-o",
                "option");
        options("mysqldump", "--single-transaction", "no lock", "--routines", "procedures too", "-u", "user");
        options("df", "-h", "readable sizes");
        options("du", "-s", "total only", "-h", "readable sizes");
        options("systemctl", "--now", "now too", "--quiet", "quiet");
        options("docker", "-d", "in the background");

        verbs("systemctl", "start", "", "stop", "", "restart", "", "reload", "", "status", "", "enable", "",
                "disable", "", "is-active", "", "daemon-reload", "");
        verbs("service", "start", "", "stop", "", "restart", "", "status", "");
        verbs("docker", "ps", "", "logs", "", "exec", "", "restart", "", "start", "", "stop", "", "compose", "",
                "run", "", "pull", "", "images", "");
        verbs("git", "pull", "", "status", "", "fetch", "", "checkout", "", "log", "", "reset", "", "clone", "");
        verbs("apt-get", "update", "", "install", "", "upgrade", "", "remove", "");
        verbs("apt", "update", "", "install", "", "upgrade", "", "remove", "");
        verbs("date", "+%F", "=2026-12-10", "+%F_%H%M", "=2026-12-10_1430", "+%T", "=14:30:00", "+%s",
                "seconds since 1970", "'+%F %T'", "=2026-12-10 14:30:00");
    }

    private static void options(String command, String... pairs) {
        List<String[]> list = new ArrayList<>();
        for (int k = 0; k + 1 < pairs.length; k += 2) {
            list.add(new String[]{pairs[k], pairs[k + 1]});
        }
        OPTIONS.put(command, list);
    }

    private static void verbs(String command, String... pairs) {
        List<String[]> list = new ArrayList<>();
        for (int k = 0; k + 1 < pairs.length; k += 2) {
            list.add(new String[]{pairs[k], pairs[k + 1]});
        }
        VERBS.put(command, list);
    }

    /** Every hint in English, for the French list. */
    public static Set<String> hints() {
        Set<String> all = new LinkedHashSet<>();
        OPTIONS.values().forEach(list -> list.forEach(option -> all.add(option[1])));
        VERBS.values().forEach(list -> list.forEach(verb -> {
            if (!verb[1].isEmpty() && !verb[1].startsWith("=")) {
                all.add(verb[1]);
            }
        }));
        SPECIAL.forEach(special -> all.add(special[1]));
        for (ScriptReading.Act.Kind kind : ScriptReading.Act.Kind.values()) {
            if (!word(kind).isEmpty()) {
                all.add(word(kind));
            }
        }
        all.add("block");
        all.add("function of this script");
        all.add("from outside");
        all.add("set here");
        return all;
    }
}
