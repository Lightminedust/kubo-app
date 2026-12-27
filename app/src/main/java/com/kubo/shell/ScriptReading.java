package com.kubo.shell;

import com.kubo.shell.ShellLexer.Kind;
import com.kubo.shell.ShellLexer.Token;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a shell script does, read from its text without running it: each line's action, the paths it reads, writes,
 * moves or deletes, the machines it reaches, the services and containers it drives, what it needs from outside
 * (arguments, environment, programs, other scripts) and the few mistakes that cost the most on a server. What it
 * says is what the text says: a path built at run time is shown as written.
 */
public record ScriptReading(
        List<Act> acts,
        List<Touch> touches,
        List<Remote> remotes,
        List<Unit> units,
        List<Called> programs,
        List<Variable> variables,
        List<String> arguments,
        List<String> options,
        List<String> functions,
        List<Finding> findings,
        Map<Integer, Act.Kind> lines,
        String interpreter,
        boolean strict,
        boolean crlf,
        List<ShellSecrets.Secret> secrets) {

    /** One command of the script and what it does. */
    public record Act(int line, Kind kind, String command, List<String> targets, boolean sudo) {

        /** The strongest first: a line that both deletes and prints is a line that deletes. */
        public enum Kind {
            POWER, USERS, FIREWALL, PACKAGES, DELETES, RIGHTS, SERVICE, CONTAINER, SCHEDULE, DATABASE, MOVES,
            WRITES, COPIES, PACKS, NETWORK, RUNS, STOPS, ASKS, PRINTS, READS, GOES, WAITS, EXITS, OTHER
        }
    }

    /** What the script does to a path; the strongest first. */
    public enum Role { DELETES, MOVES, WRITES, CHANGES, LOGS, RUNS, WORKS_IN, READS }

    /** A path and what the script does to it, on which lines. */
    public record Touch(String path, Role role, List<Integer> lines) {
    }

    /** A machine reached: a host or an address, and how. */
    public record Remote(String host, String how, List<Integer> lines) {
    }

    /** A service, a container or a compose project, and what is asked of it. */
    public record Unit(String name, String kind, String verb, List<Integer> lines) {
    }

    /** A program the script calls. */
    public record Called(String name, List<Integer> lines) {
    }

    /**
     * A variable.
     *
     * @param set    lines where it is given a value; empty when it comes from outside
     * @param system true for one the system gives every script: HOME, PATH, USER
     */
    public record Variable(String name, List<Integer> set, List<Integer> used, boolean exported, boolean system,
                           String value) {

        public boolean fromOutside() {
            return set.isEmpty();
        }
    }

    /** Something worth knowing before it runs, on a line. */
    public record Finding(int line, Kind kind, String subject) {

        public enum Kind {
            /** Windows line endings: bash reads "\r" as part of each word. */
            CRLF,
            /** No first line saying which shell reads it. */
            NO_SHEBANG,
            /** A #! line below the first: the system reads only line 1, so it is a comment. */
            SHEBANG_LATE,
            /** A secret written in plain text: whoever reads the file, or a picture of it, has it. */
            SECRET,
            /** rm on a variable without quotes: a space in it, and two paths are removed. */
            RM_UNQUOTED,
            /** rm on a path made from a variable the script never sets: empty, the path starts at "/". */
            RM_EMPTY,
            /** cd whose failure is not checked: what follows runs in the wrong folder. */
            CD_UNCHECKED,
            /** sudo inside: it may stop and wait for a password nobody types. */
            SUDO
        }
    }

    private static final Set<String> SYSTEM = Set.of("HOME", "PATH", "USER", "LOGNAME", "PWD", "OLDPWD", "HOSTNAME",
            "SHELL", "LANG", "LC_ALL", "TERM", "UID", "EUID", "PPID", "RANDOM", "SECONDS", "LINENO", "BASH_SOURCE",
            "FUNCNAME", "IFS", "BASH_VERSION", "OSTYPE", "HOSTTYPE", "TMPDIR", "OPTARG", "OPTIND", "REPLY",
            "PIPESTATUS", "BASH", "BASHPID", "EPOCHSECONDS", "SSH_CLIENT", "SSH_CONNECTION", "DISPLAY", "MAIL",
            "XDG_RUNTIME_DIR", "COLUMNS", "LINES", "TZ", "EDITOR");
    private static final Set<String> BUILTINS = Set.of("echo", "printf", "read", "cd", "pwd", "exit", "return",
            "export", "local", "readonly", "declare", "typeset", "unset", "set", "shift", "source", ".", "eval",
            "exec", "trap", "wait", "true", "false", ":", "test", "[", "[[", "let", "alias", "unalias", "type",
            "hash", "getopts", "break", "continue", "command", "builtin", "jobs", "fg", "bg", "kill", "umask",
            "ulimit", "times", "shopt", "mapfile", "readarray", "caller", "enable", "help", "history", "pushd",
            "popd", "dirs", "disown", "suspend", "logout", "compgen", "complete");
    private static final Set<String> LEADING = Set.of("if", "then", "else", "elif", "while", "until", "do", "!",
            "{", "time");
    private static final Map<String, Act.Kind> KINDS = new HashMap<>();

    static {
        put(Act.Kind.PRINTS, "echo", "printf", "logger", "wall", "notify-send");
        put(Act.Kind.READS, "cat", "less", "more", "head", "tail", "grep", "egrep", "fgrep", "zgrep", "awk",
                "sed", "cut", "sort", "uniq", "wc", "diff", "cmp", "stat", "ls", "find", "du", "df", "file", "jq",
                "yq", "md5sum", "sha1sum", "sha256sum", "sha512sum", "readlink", "realpath", "tac", "nl", "od",
                "xxd", "strings", "journalctl", "zcat", "xzcat", "bzcat", "comm", "join", "paste", "tr", "column",
                "test", "[", "[[", "lsof", "fuser", "ss", "netstat", "ps", "free", "uptime", "id", "whoami",
                "getent", "date", "hostname", "uname", "env", "printenv", "which", "type", "command");
        put(Act.Kind.WRITES, "touch", "mkdir", "tee", "truncate", "ln", "install", "dd", "mktemp", "mkfifo",
                "split", "csplit", "patch");
        put(Act.Kind.MOVES, "mv", "rename");
        put(Act.Kind.COPIES, "cp", "rsync");
        put(Act.Kind.DELETES, "rm", "rmdir", "unlink", "shred", "srm");
        put(Act.Kind.PACKS, "tar", "zip", "unzip", "gzip", "gunzip", "bzip2", "bunzip2", "xz", "unxz", "zstd",
                "unzstd", "7z", "pigz");
        put(Act.Kind.NETWORK, "curl", "wget", "ssh", "scp", "sftp", "nc", "ncat", "netcat", "ping", "dig",
                "nslookup", "host", "telnet", "ftp", "mail", "sendmail", "mutt", "aws", "gsutil", "rclone",
                "s3cmd", "certbot", "openssl", "git");
        put(Act.Kind.SERVICE, "systemctl", "service", "supervisorctl", "pm2", "nginx", "apachectl",
                "apache2ctl", "httpd", "php-fpm", "postfix", "rc-service", "invoke-rc.d", "update-rc.d");
        put(Act.Kind.CONTAINER, "docker", "docker-compose", "podman", "podman-compose", "kubectl", "helm",
                "lxc", "ctr", "nerdctl");
        put(Act.Kind.RIGHTS, "chmod", "chown", "chgrp", "setfacl", "chattr", "chcon", "restorecon");
        put(Act.Kind.FIREWALL, "ufw", "iptables", "ip6tables", "nft", "firewall-cmd", "wg", "wg-quick", "ip",
                "ifconfig", "route", "ipset", "fail2ban-client", "tc");
        put(Act.Kind.PACKAGES, "apt", "apt-get", "dpkg", "yum", "dnf", "rpm", "pacman", "zypper", "apk", "snap",
                "flatpak", "pip", "pip3", "npm", "yarn", "pnpm", "gem", "composer", "cargo", "go");
        put(Act.Kind.USERS, "useradd", "usermod", "userdel", "adduser", "deluser", "passwd", "chpasswd",
                "groupadd", "groupdel", "gpasswd", "visudo", "chsh", "chage");
        put(Act.Kind.SCHEDULE, "crontab", "at", "batch", "systemd-run");
        put(Act.Kind.DATABASE, "mysql", "mariadb", "mysqldump", "mariadb-dump", "mysqladmin", "psql",
                "pg_dump", "pg_dumpall", "pg_restore", "sqlite3", "redis-cli", "mongo", "mongosh", "mongodump",
                "mongorestore", "influx", "clickhouse-client");
        put(Act.Kind.RUNS, "bash", "sh", "dash", "zsh", "ksh", "source", ".", "python", "python3", "node", "php",
                "perl", "ruby", "java", "eval");
        put(Act.Kind.ASKS, "read", "select");
        put(Act.Kind.STOPS, "kill", "pkill", "killall");
        put(Act.Kind.POWER, "reboot", "shutdown", "poweroff", "halt");
        put(Act.Kind.GOES, "cd", "pushd", "popd");
        put(Act.Kind.WAITS, "sleep", "wait");
        put(Act.Kind.EXITS, "exit", "return");
    }

    private static void put(Act.Kind kind, String... names) {
        for (String name : names) {
            KINDS.put(name, kind);
        }
    }

    /** What a command does by its name alone: what a reader would assume before its arguments. */
    public static Act.Kind kindOf(String command) {
        return KINDS.getOrDefault(command, Act.Kind.OTHER);
    }

    // Reading

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?|ftp|sftp|ssh|s3|rsync)://([^/\\s\"'`:@]+@)?([^/\\s\"'`:]+)");
    private static final Pattern REMOTE = Pattern.compile("^(?:[A-Za-z0-9._-]+@)?([A-Za-z0-9.-]+\\.[A-Za-z]{2,}|[0-9]{1,3}(?:\\.[0-9]{1,3}){3}|[A-Za-z0-9_-]+):(.*)$");
    private static final Pattern NAME = Pattern.compile("\\$\\{?#?!?([A-Za-z_][A-Za-z0-9_]*|[0-9]+|[@*#?$!-])");

    /** Reads a script; the name of its file says which shell when the first line does not. */
    public static ScriptReading read(String text, String fileName) {
        return new Reader(text == null ? "" : text, fileName == null ? "" : fileName).read();
    }

    /** One word of a command: as written, and with its quotes taken off. */
    record Word(String raw, String value, int start, Kind kind) {
    }

    /** A command and the redirections on it. */
    record Command(int line, List<Word> words, List<String[]> redirects) {
    }

    private static final class Reader {
        private final String text;
        private final String fileName;
        private final int[] lineStarts;
        private final List<Command> commands = new ArrayList<>();
        private final List<Act> acts = new ArrayList<>();
        private final Map<String, Touch> touches = new LinkedHashMap<>();
        private final Map<String, Remote> remotes = new LinkedHashMap<>();
        private final Map<String, Unit> units = new LinkedHashMap<>();
        private final Map<String, List<Integer>> programs = new TreeMap<>();
        private final Map<String, VariableDraft> variables = new LinkedHashMap<>();
        private final Map<String, String> values = new HashMap<>();
        private final Set<String> arguments = new java.util.TreeSet<>();
        private final List<String> options = new ArrayList<>();
        private final Set<String> functions = new java.util.LinkedHashSet<>();
        private final List<Finding> findings = new ArrayList<>();
        private boolean strict;

        Reader(String text, String fileName) {
            this.text = text;
            this.fileName = fileName;
            List<Integer> starts = new ArrayList<>();
            starts.add(0);
            for (int k = 0; k < text.length(); k++) {
                if (text.charAt(k) == '\n') {
                    starts.add(k + 1);
                }
            }
            lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        }

        ScriptReading read() {
            List<Token> tokens = ShellLexer.lex(text);
            split(tokens, 0);
            // Functions first: a call to one is not a program the server must have.
            Matcher definition = Pattern.compile("(?m)^\\s*(?:function\\s+([A-Za-z_][A-Za-z0-9_:-]*)"
                    + "|([A-Za-z_][A-Za-z0-9_:-]*)\\s*\\(\\s*\\))").matcher(text);
            while (definition.find()) {
                functions.add(definition.group(1) != null ? definition.group(1) : definition.group(2));
            }
            List<int[]> bodies = functionBodies(tokens);
            for (Token token : tokens) {
                if (token.kind() == Kind.VARIABLE) {
                    use(token.text(text), line(token.start()), inside(bodies, token.start()));
                }
            }
            for (Command command : commands) {
                read(command);
            }
            String interpreter = interpreter();
            boolean crlf = text.contains("\r\n");
            List<Finding> all = new ArrayList<>();
            if (crlf) {
                all.add(new Finding(1, Finding.Kind.CRLF, ""));
            }
            int late = lateShebang();
            if (late > 0) {
                all.add(new Finding(late, Finding.Kind.SHEBANG_LATE, ""));
            } else if (!text.startsWith("#!") && !text.isBlank()) {
                all.add(new Finding(1, Finding.Kind.NO_SHEBANG, ""));
            }
            List<ShellSecrets.Secret> secrets = ShellSecrets.find(text);
            for (ShellSecrets.Secret secret : secrets) {
                all.add(new Finding(secret.line(), Finding.Kind.SECRET, secret.kind()));
            }
            all.addAll(findings);
            List<Variable> vars = new ArrayList<>();
            for (VariableDraft draft : variables.values()) {
                vars.add(new Variable(draft.name, List.copyOf(draft.set), List.copyOf(draft.used), draft.exported,
                        SYSTEM.contains(draft.name), values.getOrDefault(draft.name, "")));
            }
            Map<Integer, Act.Kind> byLine = new TreeMap<>();
            for (Act act : acts) {
                byLine.merge(act.line(), act.kind(), (a, b) -> a.ordinal() <= b.ordinal() ? a : b);
            }
            List<Called> called = new ArrayList<>();
            programs.forEach((name, lines) -> called.add(new Called(name, List.copyOf(lines))));
            List<Touch> touched = new ArrayList<>(touches.values());
            touched.sort((a, b) -> a.role() != b.role() ? Integer.compare(a.role().ordinal(), b.role().ordinal())
                    : a.path().compareTo(b.path()));
            return new ScriptReading(List.copyOf(acts), List.copyOf(touched), List.copyOf(remotes.values()),
                    List.copyOf(units.values()), List.copyOf(called), List.copyOf(vars), List.copyOf(arguments),
                    List.copyOf(options), List.copyOf(functions), List.copyOf(all), byLine, interpreter, strict,
                    crlf, secrets);
        }

        /** Where each function's body is: "$1" there is the function's argument, not the script's. */
        private List<int[]> functionBodies(List<Token> tokens) {
            List<int[]> bodies = new ArrayList<>();
            for (int k = 0; k < tokens.size(); k++) {
                Token token = tokens.get(k);
                boolean defines = token.kind() == Kind.KEYWORD && token.text(text).equals("function")
                        || token.kind() == Kind.COMMAND && k + 1 < tokens.size()
                        && tokens.get(k + 1).kind() == Kind.OPERATOR && tokens.get(k + 1).text(text).equals("()");
                if (!defines) {
                    continue;
                }
                int open = -1;
                for (int j = k + 1; j < tokens.size() && j <= k + 4; j++) {
                    if (tokens.get(j).text(text).equals("{")) {
                        open = j;
                        break;
                    }
                }
                if (open < 0) {
                    continue;
                }
                int depth = 1;
                int end = text.length();
                for (int j = open + 1; j < tokens.size(); j++) {
                    Token one = tokens.get(j);
                    if (one.kind() == Kind.KEYWORD && one.text(text).equals("{")) {
                        depth++;
                    } else if (one.kind() == Kind.KEYWORD && one.text(text).equals("}") && --depth == 0) {
                        end = one.end();
                        break;
                    }
                }
                bodies.add(new int[]{tokens.get(open).start(), end});
            }
            return bodies;
        }

        private static boolean inside(List<int[]> bodies, int offset) {
            for (int[] body : bodies) {
                if (offset >= body[0] && offset < body[1]) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The line of a #! that is not the file's very first bytes, because blank lines or an invisible mark come
         * before it; 0 when there is none.
         */
        private int lateShebang() {
            if (text.startsWith("#!")) {
                return 0;
            }
            String[] lines = text.split("\n", -1);
            for (int k = 0; k < lines.length; k++) {
                String line = lines[k].replace("\uFEFF", "").strip();
                if (line.isEmpty()) {
                    continue;
                }
                return line.startsWith("#!") ? k + 1 : 0;
            }
            return 0;
        }

        private String interpreter() {
            String first = text.lines().map(line -> line.replace("\uFEFF", "").strip())
                    .filter(line -> !line.isEmpty()).findFirst().orElse("");
            if (first.startsWith("#!")) {
                String[] parts = first.substring(2).strip().split("\\s+");
                String program = parts.length == 0 ? "" : parts[0];
                if (program.endsWith("/env") && parts.length > 1) {
                    program = parts[parts.length - 1];
                }
                int slash = program.lastIndexOf('/');
                return slash >= 0 ? program.substring(slash + 1) : program;
            }
            return fileName.endsWith(".bash") ? "bash" : "sh";
        }

        // Splitting tokens into commands

        private void split(List<Token> tokens, int depth) {
            List<Word> words = new ArrayList<>();
            List<String[]> redirects = new ArrayList<>();
            StringBuilder raw = null;
            StringBuilder value = null;
            int wordStart = -1;
            Kind wordKind = null;
            int lastEnd = -1;
            String redirect = null;
            boolean skipNext = false;
            int commandLine = -1;
            int cases = 0;
            // What comes before the ")" of a choice is compared to something: it is not run.
            boolean choice = false;
            for (int k = 0; k < tokens.size(); k++) {
                Token token = tokens.get(k);
                int last = depth < 4 && token.kind() == Kind.SUBSTITUTION && token.text(text).equals("$(")
                        ? closing(tokens, k) : -1;
                if (last > 0) {
                    // $(...) outside quotes is a piece of the word it stands in, as it is inside them.
                    token = new Token(token.start(), tokens.get(last).end(), Kind.SUBSTITUTION, true);
                    k = last;
                }
                boolean adjacent = token.start() == lastEnd;
                boolean newLine = lastEnd >= 0 && crossesLine(lastEnd, token.start());
                Kind kind = token.kind();
                boolean breaks = kind == Kind.OPERATOR || kind == Kind.REDIRECT || kind == Kind.COMMENT
                        || kind == Kind.SHEBANG || kind == Kind.HEREDOC
                        || kind == Kind.SUBSTITUTION && isDelimiter(token);
                if (raw != null && (!adjacent || breaks || newLine)) {
                    Word word = new Word(raw.toString(), unescape(value.toString()), wordStart, wordKind);
                    if (redirect != null) {
                        redirects.add(new String[]{redirect, word.value(), String.valueOf(line(word.start()))});
                        redirect = null;
                    } else if (skipNext) {
                        skipNext = false;
                    } else {
                        words.add(word);
                    }
                    raw = null;
                }
                if (newLine || breaks && kind != Kind.REDIRECT) {
                    boolean ends = !words.isEmpty() && words.get(0).value().equals("esac");
                    if ((!choice || ends) && (!words.isEmpty() || !redirects.isEmpty())) {
                        commands.add(new Command(commandLine, List.copyOf(words), List.copyOf(redirects)));
                    }
                    if (words.stream().anyMatch(word -> word.kind() == Kind.KEYWORD && word.value().equals("case"))) {
                        cases++;
                        choice = true;
                    } else if (ends) {
                        cases = Math.max(0, cases - 1);
                        choice = false;
                    }
                    words = new ArrayList<>();
                    redirects = new ArrayList<>();
                    commandLine = -1;
                    redirect = null;
                }
                lastEnd = token.end();
                if (kind == Kind.OPERATOR && cases > 0) {
                    String sign = token.text(text);
                    choice = !sign.equals(")") && (choice || sign.startsWith(";") && sign.length() > 1);
                }
                if (kind == Kind.REDIRECT) {
                    String op = token.text(text);
                    if (op.contains("<<") && !op.contains("<<<")) {
                        skipNext = true;
                    } else if (!op.matches(".*>&\\d+$") && !op.matches("\\d*<&\\d+")) {
                        redirect = op;
                    }
                    if (commandLine < 0) {
                        commandLine = line(token.start());
                    }
                    continue;
                }
                if (breaks) {
                    continue;
                }
                if (kind == Kind.SUBSTITUTION && depth < 4) {
                    // "$(...)" or `...` inside quotes: the command inside is read on its own.
                    String inner = token.text(text);
                    int open = inner.startsWith("$(") ? 2 : inner.startsWith("`") ? 1 : 0;
                    int close = inner.endsWith(")") || inner.endsWith("`") ? 1 : 0;
                    if (inner.length() > open + close) {
                        Reader sub = new Reader(text, fileName);
                        List<Token> innerTokens = new ArrayList<>();
                        for (Token one : ShellLexer.lex(inner.substring(open, inner.length() - close))) {
                            innerTokens.add(new Token(one.start() + token.start() + open,
                                    one.end() + token.start() + open, one.kind(), one.quoted()));
                        }
                        sub.split(innerTokens, depth + 1);
                        commands.addAll(sub.commands);
                    }
                }
                if (raw == null) {
                    raw = new StringBuilder();
                    value = new StringBuilder();
                    wordStart = token.start();
                    wordKind = kind;
                    if (commandLine < 0) {
                        commandLine = line(token.start());
                    }
                }
                String piece = token.text(text);
                raw.append(piece);
                value.append(switch (kind) {
                    case STRING -> stripQuotes(piece);
                    default -> piece;
                });
            }
            if (raw != null) {
                Word word = new Word(raw.toString(), unescape(value.toString()), wordStart, wordKind);
                if (redirect != null) {
                    redirects.add(new String[]{redirect, word.value(), String.valueOf(line(word.start()))});
                } else if (!skipNext) {
                    words.add(word);
                }
            }
            if (!words.isEmpty() || !redirects.isEmpty()) {
                commands.add(new Command(commandLine, List.copyOf(words), List.copyOf(redirects)));
            }
        }

        /** The token that closes the "$(" of this one, or -1 when nothing on its line does. */
        private int closing(List<Token> tokens, int open) {
            int deep = 0;
            for (int k = open; k < tokens.size(); k++) {
                Token token = tokens.get(k);
                if (crossesLine(tokens.get(open).start(), token.start())) {
                    return -1;
                }
                if (token.kind() == Kind.SUBSTITUTION) {
                    String piece = token.text(text);
                    if (piece.equals("$(") || piece.equals("<(")) {
                        deep++;
                    } else if (piece.equals(")") && --deep == 0) {
                        return k;
                    }
                }
            }
            return -1;
        }

        private boolean isDelimiter(Token token) {
            String piece = token.text(text);
            return piece.equals("$(") || piece.equals(")") || piece.equals("`") || piece.equals("<(");
        }

        private boolean crossesLine(int from, int to) {
            for (int k = from; k < to && k < text.length(); k++) {
                if (text.charAt(k) == '\n' && !(k > 0 && text.charAt(k - 1) == '\\')) {
                    return true;
                }
            }
            return false;
        }

        // Reading one command

        private void read(Command command) {
            int line = command.line();
            List<Word> words = new ArrayList<>(command.words());
            for (String[] redirect : command.redirects()) {
                String op = redirect[0];
                String target = expand(redirect[1]);
                int at = Integer.parseInt(redirect[2]);
                if (target.isEmpty() || target.equals("/dev/null") || target.startsWith("/dev/std")) {
                    continue;
                }
                if (op.contains("<")) {
                    touch(target, Role.READS, at);
                } else {
                    boolean log = target.endsWith(".log") || target.startsWith("/var/log/") || op.contains(">>");
                    touch(target, log ? Role.LOGS : Role.WRITES, at);
                    acts.add(new Act(at, Act.Kind.WRITES, ">", List.of(target), false));
                }
            }
            // NAME=value before a command, or alone.
            while (!words.isEmpty() && words.get(0).kind() == Kind.ASSIGN) {
                Word assign = words.remove(0);
                int eq = assign.value().indexOf('=');
                String name = assign.value().substring(0, eq).replace("+", "").replaceAll("\\[.*", "");
                set(name, assign.value().substring(eq + 1), line, false);
            }
            // "if", "while", "then", "!"...: the command is what follows them.
            while (!words.isEmpty() && words.get(0).kind() == Kind.KEYWORD
                    && LEADING.contains(words.get(0).value())) {
                words.remove(0);
            }
            if (words.isEmpty()) {
                return;
            }
            boolean sudo = false;
            int at = 0;
            while (at < words.size()) {
                String name = words.get(at).value();
                if (!ShellLexer.PREFIXES.contains(name) && !name.equals("time")) {
                    break;
                }
                if (name.equals("sudo") || name.equals("doas")) {
                    sudo = true;
                }
                at++;
                // Their own options, and the value some take.
                while (at < words.size() && (words.get(at).value().startsWith("-")
                        || name.equals("env") && words.get(at).value().matches("[A-Za-z_][A-Za-z0-9_]*=.*"))) {
                    String option = words.get(at).value();
                    at++;
                    if (name.equals("sudo") && option.matches("-[ugCDhpr]") || name.equals("nice") && option.equals("-n")
                            || name.equals("xargs") && option.matches("-[nIPdLsE]") || name.equals("ionice")
                            && option.matches("-[cnp]") || name.equals("timeout") && option.matches("-[sk]")) {
                        at++;
                    }
                }
                if (name.equals("timeout") && at < words.size() && words.get(at).value().matches("[0-9.]+[smhd]?")) {
                    at++;
                }
            }
            if (sudo) {
                findings.add(new Finding(line, Finding.Kind.SUDO, ""));
            }
            if (at >= words.size()) {
                return;
            }
            String written = words.get(at).value();
            List<Word> args = words.subList(at + 1, words.size());
            String name = base(written);
            if (ShellLexer.KEYWORDS.contains(written) && !written.equals("[[")) {
                return;
            }
            if (functions.contains(written)) {
                acts.add(new Act(line, Act.Kind.OTHER, written, List.of(), sudo));
                return;
            }
            Act.Kind kind = KINDS.getOrDefault(name, Act.Kind.OTHER);
            if (written.contains("/") || name.endsWith(".sh")) {
                // A script or a program called by its path.
                String path = expand(written);
                touch(path, Role.RUNS, line);
                if (name.endsWith(".sh") || written.startsWith("./")) {
                    kind = Act.Kind.RUNS;
                }
            }
            if (!BUILTINS.contains(name) && !written.contains("/") && !written.startsWith("$")
                    && !name.isEmpty() && name.matches("[A-Za-z0-9._+-]+")) {
                programs.computeIfAbsent(name, key -> new ArrayList<>()).add(line);
            }
            List<String> targets = new ArrayList<>();
            kind = details(name, kind, args, line, targets);
            // "date", "id", "test": reading nothing named is not worth a sign.
            if (kind == Act.Kind.READS && targets.isEmpty()) {
                kind = Act.Kind.OTHER;
            }
            acts.add(new Act(line, kind, name, List.copyOf(targets), sudo));
        }

        /** Looks at the arguments: the paths and their roles, the hosts, the services; may change the kind. */
        private Act.Kind details(String name, Act.Kind kind, List<Word> args, int line, List<String> targets) {
            List<String> plain = new ArrayList<>();
            for (Word arg : args) {
                plain.add(arg.value());
            }
            for (Word arg : args) {
                Matcher url = URL.matcher(arg.value());
                while (url.find()) {
                    remote(url.group(2), name, line);
                    targets.add(url.group(2));
                }
            }
            switch (name) {
                case "export", "local", "readonly", "declare", "typeset" -> {
                    for (String arg : plain) {
                        int eq = arg.indexOf('=');
                        if (arg.startsWith("-")) {
                            continue;
                        }
                        String variable = eq > 0 ? arg.substring(0, eq) : arg;
                        if (variable.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                            VariableDraft draft = set(variable, eq > 0 ? arg.substring(eq + 1) : null, line,
                                    name.equals("export"));
                            draft.exported |= name.equals("export") || name.equals("declare") && plain.contains("-x");
                        }
                    }
                    return Act.Kind.OTHER;
                }
                case "read" -> {
                    for (int k = 0; k < plain.size(); k++) {
                        String arg = plain.get(k);
                        if (arg.matches("-[pdtnNuai]")) {
                            k++;
                            continue;
                        }
                        if (!arg.startsWith("-") && arg.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                            set(arg, null, line, false);
                        }
                    }
                    return Act.Kind.ASKS;
                }
                case "for", "select" -> {
                    return Act.Kind.OTHER;
                }
                case "getopts" -> {
                    if (!plain.isEmpty()) {
                        String spec = plain.get(0);
                        for (int k = 0; k < spec.length(); k++) {
                            char c = spec.charAt(k);
                            if (Character.isLetterOrDigit(c)) {
                                boolean value = k + 1 < spec.length() && spec.charAt(k + 1) == ':';
                                options.add("-" + c + (value ? " …" : ""));
                            }
                        }
                        if (plain.size() > 1) {
                            set(plain.get(1), null, line, false);
                        }
                    }
                    return Act.Kind.OTHER;
                }
                case "set" -> {
                    String all = String.join(" ", plain);
                    if (all.matches(".*(-[a-z]*e|-o errexit).*")) {
                        strict = true;
                    }
                    return Act.Kind.OTHER;
                }
                case "cd", "pushd" -> {
                    String target = plain.stream().filter(arg -> !arg.startsWith("-")).findFirst().orElse("~");
                    touch(expand(target), Role.WORKS_IN, line);
                    targets.add(expand(target));
                    if (!strict && !checked(line)) {
                        findings.add(new Finding(line, Finding.Kind.CD_UNCHECKED, target));
                    }
                    return Act.Kind.GOES;
                }
                case "source", "." -> {
                    if (!plain.isEmpty()) {
                        touch(expand(plain.get(0)), Role.RUNS, line);
                        targets.add(expand(plain.get(0)));
                    }
                    return Act.Kind.RUNS;
                }
                case "bash", "sh", "dash", "zsh", "ksh", "python", "python3", "node", "php", "perl", "ruby" -> {
                    for (String arg : plain) {
                        if (arg.startsWith("-")) {
                            if (arg.equals("-c")) {
                                return Act.Kind.RUNS;
                            }
                            continue;
                        }
                        touch(expand(arg), Role.RUNS, line);
                        targets.add(expand(arg));
                        break;
                    }
                    return Act.Kind.RUNS;
                }
                case "systemctl", "service", "rc-service", "supervisorctl", "pm2" -> {
                    services(name, plain, line, targets);
                    boolean reads = plain.stream().anyMatch(arg -> arg.matches("status|is-active|is-enabled|"
                            + "is-failed|list-units|list-timers|show|cat"));
                    return reads && plain.stream().noneMatch(arg -> arg.matches("start|stop|restart|reload|enable|"
                            + "disable|mask|unmask|kill|daemon-reload")) ? Act.Kind.READS : Act.Kind.SERVICE;
                }
                case "docker", "podman", "docker-compose", "podman-compose", "nerdctl" -> {
                    return containers(name, plain, line, targets);
                }
                case "git" -> {
                    String verb = plain.stream().filter(arg -> !arg.startsWith("-")).findFirst().orElse("");
                    if (verb.matches("clone|pull|push|fetch|ls-remote|submodule")) {
                        return Act.Kind.NETWORK;
                    }
                    return verb.matches("status|log|diff|show|branch|rev-parse|describe") ? Act.Kind.READS
                            : Act.Kind.WRITES;
                }
                case "curl", "wget" -> {
                    for (int k = 0; k < plain.size(); k++) {
                        String arg = plain.get(k);
                        if ((arg.equals("-o") || arg.equals("--output") || arg.equals("-O") && name.equals("wget")
                                || arg.equals("-P")) && k + 1 < plain.size()) {
                            String out = expand(plain.get(k + 1));
                            touch(out, Role.WRITES, line);
                            targets.add(out);
                        }
                    }
                    return Act.Kind.NETWORK;
                }
                case "ssh", "scp", "sftp", "rsync" -> {
                    boolean far = false;
                    List<String> local = new ArrayList<>();
                    for (int k = 0; k < plain.size(); k++) {
                        String arg = plain.get(k);
                        if (arg.matches("-[iFpPloeJ]") && k + 1 < plain.size()) {
                            if (arg.equals("-i") || arg.equals("-F")) {
                                touch(expand(plain.get(k + 1)), Role.READS, line);
                            }
                            k++;
                            continue;
                        }
                        if (arg.startsWith("-")) {
                            continue;
                        }
                        Matcher remote = REMOTE.matcher(arg);
                        if (remote.matches() && !arg.startsWith("/") && !arg.startsWith(".")) {
                            remote(remote.group(1), name, line);
                            targets.add(arg);
                            far = true;
                        } else if (name.equals("ssh") && !far) {
                            String host = arg.contains("@") ? arg.substring(arg.indexOf('@') + 1) : arg;
                            remote(host, name, line);
                            targets.add(host);
                            far = true;
                            break;
                        } else {
                            local.add(expand(arg));
                        }
                    }
                    if (!local.isEmpty() && !name.equals("ssh")) {
                        for (int k = 0; k < local.size(); k++) {
                            boolean last = k == local.size() - 1 && !far;
                            touch(local.get(k), last && local.size() > 1 ? Role.WRITES : Role.READS, line);
                            targets.add(local.get(k));
                        }
                    }
                    return far || !name.equals("rsync") ? Act.Kind.NETWORK : Act.Kind.COPIES;
                }
                case "ping", "nc", "ncat", "netcat", "dig", "nslookup", "host", "telnet" -> {
                    for (String arg : plain) {
                        if (!arg.startsWith("-") && !arg.matches("\\d+") && arg.matches("[A-Za-z0-9.:-]+")) {
                            remote(arg, name, line);
                            targets.add(arg);
                            break;
                        }
                    }
                    return Act.Kind.NETWORK;
                }
                case "kill", "pkill", "killall" -> {
                    plain.stream().filter(arg -> !arg.startsWith("-")).forEach(targets::add);
                    return Act.Kind.STOPS;
                }
                case "find" -> {
                    boolean deletes = plain.contains("-delete") || String.join(" ", plain).matches(".*-exec\\s+rm\\b.*");
                    for (String arg : plain) {
                        if (arg.startsWith("-") || arg.equals("!") || arg.equals("(")) {
                            break;
                        }
                        touch(expand(arg), deletes ? Role.DELETES : Role.READS, line);
                        targets.add(expand(arg));
                    }
                    return deletes ? Act.Kind.DELETES : Act.Kind.READS;
                }
                case "tar" -> {
                    return tar(plain, line, targets);
                }
                case "sed", "awk" -> {
                    boolean inPlace = plain.stream().anyMatch(arg -> arg.startsWith("-i") || arg.equals("inplace"));
                    List<String> files = operands(plain, 1, Set.of("-e", "-f"));
                    for (String file : files) {
                        touch(expand(file), inPlace ? Role.WRITES : Role.READS, line);
                        targets.add(expand(file));
                    }
                    return inPlace ? Act.Kind.WRITES : Act.Kind.READS;
                }
                case "grep", "egrep", "fgrep", "zgrep" -> {
                    boolean pattern = plain.stream().noneMatch(arg -> arg.equals("-e") || arg.equals("-f"));
                    for (String file : operands(plain, pattern ? 1 : 0, Set.of("-e", "-f", "-m", "-A", "-B", "-C"))) {
                        touch(expand(file), Role.READS, line);
                        targets.add(expand(file));
                    }
                    return Act.Kind.READS;
                }
                case "head", "tail" -> {
                    for (String file : operands(plain, 0, Set.of("-n", "-c"))) {
                        if (!file.matches("[+-]?\\d+")) {
                            touch(expand(file), Role.READS, line);
                            targets.add(expand(file));
                        }
                    }
                    return Act.Kind.READS;
                }
                case "chmod", "chown", "chgrp", "setfacl", "chattr" -> {
                    List<String> files = operands(plain, name.equals("setfacl") ? 0 : 1, Set.of("-m", "-x", "-M"));
                    for (String file : files) {
                        touch(expand(file), Role.CHANGES, line);
                        targets.add(expand(file));
                    }
                    return Act.Kind.RIGHTS;
                }
                case "cp", "mv", "ln", "install", "rename" -> {
                    List<String> files = operands(plain, 0, Set.of("-m", "-o", "-g", "-S", "--suffix"));
                    String into = null;
                    for (int k = 0; k < plain.size(); k++) {
                        if ((plain.get(k).equals("-t") || plain.get(k).equals("--target-directory"))
                                && k + 1 < plain.size()) {
                            into = plain.get(k + 1);
                            files.remove(into);
                        }
                    }
                    if (into == null && files.size() > 1) {
                        into = files.remove(files.size() - 1);
                    }
                    for (String file : files) {
                        touch(expand(file), name.equals("mv") || name.equals("rename") ? Role.MOVES : Role.READS,
                                line);
                        targets.add(expand(file));
                    }
                    if (into != null) {
                        touch(expand(into), Role.WRITES, line);
                        targets.add(expand(into));
                    }
                    return kind;
                }
                case "rm", "rmdir", "unlink", "shred" -> {
                    for (Word arg : args) {
                        String value = arg.value();
                        if (value.startsWith("-")) {
                            continue;
                        }
                        touch(expand(value), Role.DELETES, line);
                        targets.add(expand(value));
                        checkRemoval(arg, line);
                    }
                    return Act.Kind.DELETES;
                }
                case "dd" -> {
                    for (String arg : plain) {
                        if (arg.startsWith("if=")) {
                            touch(expand(arg.substring(3)), Role.READS, line);
                        } else if (arg.startsWith("of=")) {
                            touch(expand(arg.substring(3)), Role.WRITES, line);
                            targets.add(expand(arg.substring(3)));
                        }
                    }
                    return Act.Kind.WRITES;
                }
                case "crontab" -> {
                    return plain.contains("-l") ? Act.Kind.READS : Act.Kind.SCHEDULE;
                }
                case "mysqldump", "mariadb-dump", "pg_dump", "pg_dumpall", "mongodump" -> {
                    plain.stream().filter(arg -> !arg.startsWith("-")).reduce((a, b) -> b).ifPresent(targets::add);
                    return Act.Kind.DATABASE;
                }
                default -> {
                    if (kind == Act.Kind.READS || kind == Act.Kind.WRITES || kind == Act.Kind.PACKS
                            || kind == Act.Kind.COPIES) {
                        for (String file : operands(plain, 0, Set.of("-m", "-n", "-o", "-k", "-t", "-d", "-S"))) {
                            if (looksLikeFile(file)) {
                                touch(expand(file), kind == Act.Kind.WRITES ? Role.WRITES : Role.READS, line);
                                targets.add(expand(file));
                            }
                        }
                    } else if (kind == Act.Kind.PRINTS && !plain.isEmpty()) {
                        String said = String.join(" ", plain.stream().filter(arg -> !arg.matches("-[neE]+")).toList());
                        targets.add(said.length() > 80 ? said.substring(0, 79) + "…" : said);
                    } else if (kind == Act.Kind.WAITS && !plain.isEmpty()) {
                        targets.add(plain.get(0));
                    }
                    return kind;
                }
            }
        }

        private Act.Kind tar(List<String> plain, int line, List<String> targets) {
            String flags = plain.isEmpty() ? "" : plain.get(0);
            boolean create = false;
            boolean extract = false;
            String archive = null;
            String into = null;
            List<String> rest = new ArrayList<>();
            for (int k = 0; k < plain.size(); k++) {
                String arg = plain.get(k);
                if (k == 0 && !arg.startsWith("-") && arg.matches("[A-Za-z]+")) {
                    create = arg.contains("c");
                    extract = arg.contains("x");
                    if (arg.contains("f") && k + 1 < plain.size()) {
                        archive = plain.get(++k);
                    }
                    continue;
                }
                if (arg.startsWith("-") && !arg.startsWith("--")) {
                    create |= arg.contains("c");
                    extract |= arg.contains("x");
                    if (arg.endsWith("f") && k + 1 < plain.size()) {
                        archive = plain.get(++k);
                    } else if (arg.equals("-C") && k + 1 < plain.size()) {
                        into = plain.get(++k);
                    }
                    continue;
                }
                if (arg.startsWith("--file=")) {
                    archive = arg.substring(7);
                } else if (arg.startsWith("--directory=")) {
                    into = arg.substring(12);
                } else if (arg.equals("--create")) {
                    create = true;
                } else if (arg.equals("--extract")) {
                    extract = true;
                } else if (!arg.startsWith("-")) {
                    rest.add(arg);
                }
            }
            if (archive != null && !archive.equals("-")) {
                touch(expand(archive), create ? Role.WRITES : Role.READS, line);
                targets.add(expand(archive));
            }
            if (into != null) {
                touch(expand(into), extract ? Role.WRITES : Role.WORKS_IN, line);
                targets.add(expand(into));
            }
            for (String file : rest) {
                String name = expand(file);
                // What it packs is named from the folder -C went into.
                String full = into == null || !create || name.equals(".") || name.startsWith("/") ? name
                        : expand(into).replaceFirst("/+$", "") + "/" + name;
                touch(full, Role.READS, line);
                targets.add(full);
            }
            return flags.isEmpty() && !create && !extract ? Act.Kind.READS : Act.Kind.PACKS;
        }

        private void services(String name, List<String> plain, int line, List<String> targets) {
            List<String> words = plain.stream().filter(arg -> !arg.startsWith("-")).toList();
            if (words.isEmpty()) {
                return;
            }
            if (name.equals("service") || name.equals("rc-service")) {
                String verb = words.size() > 1 ? words.get(1) : "";
                unit(words.get(0), "service", verb, line);
                targets.add(words.get(0));
                return;
            }
            String verb = words.get(0);
            for (String unit : words.subList(1, words.size())) {
                unit(unit, "service", verb, line);
                targets.add(unit);
            }
        }

        private Act.Kind containers(String name, List<String> plain, int line, List<String> targets) {
            List<String> words = new ArrayList<>();
            for (int k = 0; k < plain.size(); k++) {
                String arg = plain.get(k);
                if (arg.matches("-[fpe]|--file|--project-name|--env-file|-w|--workdir|-u|--user|--name|-v|--volume"
                        + "|--network|--entrypoint|-l|--label")) {
                    if ((arg.equals("-f") || arg.equals("--file")) && k + 1 < plain.size()) {
                        touch(expand(plain.get(k + 1)), Role.READS, line);
                    }
                    k++;
                    continue;
                }
                if (!arg.startsWith("-")) {
                    words.add(arg);
                }
            }
            if (words.isEmpty()) {
                return Act.Kind.CONTAINER;
            }
            boolean compose = name.endsWith("compose") || words.get(0).equals("compose");
            List<String> rest = compose && words.get(0).equals("compose") ? words.subList(1, words.size()) : words;
            String verb = rest.isEmpty() ? "" : rest.get(0);
            if (compose) {
                unit(rest.size() > 1 ? rest.get(1) : "compose", "compose", verb, line);
                targets.add(verb);
            } else if (verb.matches("restart|stop|start|kill|rm|exec|logs|inspect|pause|unpause|update") && rest.size() > 1) {
                unit(rest.get(1), "container", verb, line);
                targets.add(rest.get(1));
            } else if (verb.equals("run") && rest.size() > 1) {
                unit(rest.get(1), "image", verb, line);
                targets.add(rest.get(1));
            }
            return verb.matches("ps|logs|inspect|images|stats|top|version|info") ? Act.Kind.READS : Act.Kind.CONTAINER;
        }

        /** rm on "$X", $X, "$X/": an empty or spaced variable removes what nobody meant. */
        private void checkRemoval(Word arg, int line) {
            String raw = arg.raw();
            Matcher name = NAME.matcher(raw);
            if (!name.find()) {
                return;
            }
            String variable = name.group(1);
            boolean quoted = raw.startsWith("\"") || raw.contains("\"$");
            if (!quoted) {
                findings.add(new Finding(line, Finding.Kind.RM_UNQUOTED, "$" + variable));
            }
            boolean firstPart = raw.replace("\"", "").startsWith("$");
            VariableDraft draft = variables.get(variable);
            boolean neverSet = draft == null || draft.set.isEmpty();
            boolean guarded = raw.contains(":?") || raw.contains(":-");
            if (firstPart && neverSet && !guarded && !SYSTEM.contains(variable) && raw.contains("/")) {
                findings.add(new Finding(line, Finding.Kind.RM_EMPTY, "$" + variable));
            }
        }

        /** True when the line reacts to the command failing: "cd x || exit", "if cd x". */
        private boolean checked(int line) {
            String lineText = lineText(line);
            return lineText.contains("||") || lineText.contains("&&") || lineText.matches("\\s*(if|while|until)\\b.*");
        }

        // Bookkeeping

        private void touch(String written, Role role, int line) {
            String path = written == null ? null : written.length() > 1 ? written.replaceAll("/+$", "") : written;
            if (path == null || path.isBlank() || path.equals("-") || path.startsWith("/dev/null")
                    || path.startsWith("/dev/std") || path.startsWith("/proc/self") || path.equals(".")
                    || path.equals("..") || path.isEmpty()) {
                return;
            }
            Touch before = touches.get(path);
            if (before == null) {
                touches.put(path, new Touch(path, role, new ArrayList<>(List.of(line))));
                return;
            }
            List<Integer> lines = new ArrayList<>(before.lines());
            if (!lines.contains(line)) {
                lines.add(line);
            }
            touches.put(path, new Touch(path, role.ordinal() < before.role().ordinal() ? role : before.role(), lines));
        }

        private void remote(String host, String how, int line) {
            String key = host.toLowerCase(Locale.ROOT);
            if (key.isEmpty() || key.startsWith("$")) {
                return;
            }
            Remote before = remotes.get(key);
            List<Integer> lines = before == null ? new ArrayList<>() : new ArrayList<>(before.lines());
            if (!lines.contains(line)) {
                lines.add(line);
            }
            remotes.put(key, new Remote(host, before == null ? how : before.how(), lines));
        }

        private void unit(String name, String kind, String verb, int line) {
            String key = kind + ":" + name;
            Unit before = units.get(key);
            List<Integer> lines = before == null ? new ArrayList<>() : new ArrayList<>(before.lines());
            if (!lines.contains(line)) {
                lines.add(line);
            }
            String verbs = before == null || before.verb().isEmpty() ? verb
                    : before.verb().contains(verb) ? before.verb() : before.verb() + ", " + verb;
            units.put(key, new Unit(name, kind, verbs, lines));
        }

        private VariableDraft set(String name, String value, int line, boolean exported) {
            VariableDraft draft = variables.computeIfAbsent(name, VariableDraft::new);
            draft.set.add(line);
            draft.exported |= exported;
            if (value != null) {
                String expanded = expand(value);
                if (!expanded.contains("$(") && !expanded.contains("`")) {
                    values.put(name, expanded);
                } else {
                    values.remove(name);
                }
            }
            return draft;
        }

        private void use(String token, int line, boolean inFunction) {
            Matcher name = NAME.matcher(token);
            if (!name.find()) {
                return;
            }
            String variable = name.group(1);
            if (variable.matches("[0-9]+") && !variable.equals("0") || variable.equals("@") || variable.equals("*")
                    || variable.equals("#")) {
                if (!inFunction) {
                    arguments.add("$" + variable);
                }
                return;
            }
            if (!variable.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                return;
            }
            variables.computeIfAbsent(variable, VariableDraft::new).used.add(line);
        }

        /** A path with the variables set earlier to a plain value put back in it; the others kept as written. */
        private String expand(String path) {
            if (path == null || !path.contains("$")) {
                return path;
            }
            StringBuilder out = new StringBuilder();
            int k = 0;
            while (k < path.length()) {
                char c = path.charAt(k);
                if (c == '$' && k + 1 < path.length() && path.charAt(k + 1) == '{') {
                    int close = path.indexOf('}', k);
                    if (close > 0) {
                        String inner = path.substring(k + 2, close);
                        String value = inner.matches("[A-Za-z_][A-Za-z0-9_]*") ? values.get(inner) : null;
                        out.append(value == null || value.isEmpty() ? path.substring(k, close + 1) : value);
                        k = close + 1;
                        continue;
                    }
                } else if (c == '$' && k + 1 < path.length()
                        && (Character.isLetter(path.charAt(k + 1)) || path.charAt(k + 1) == '_')) {
                    int end = k + 1;
                    while (end < path.length() && (Character.isLetterOrDigit(path.charAt(end))
                            || path.charAt(end) == '_')) {
                        end++;
                    }
                    String value = values.get(path.substring(k + 1, end));
                    out.append(value == null || value.isEmpty() ? path.substring(k, end) : value);
                    k = end;
                    continue;
                }
                out.append(c);
                k++;
            }
            return out.toString();
        }

        private List<String> operands(List<String> plain, int skip, Set<String> valued) {
            List<String> found = new ArrayList<>();
            int skipped = 0;
            boolean ended = false;
            for (int k = 0; k < plain.size(); k++) {
                String arg = plain.get(k);
                if (!ended && arg.equals("--")) {
                    ended = true;
                    continue;
                }
                if (!ended && arg.startsWith("-") && arg.length() > 1) {
                    if (valued.contains(arg) && k + 1 < plain.size()) {
                        k++;
                    }
                    continue;
                }
                if (skipped < skip) {
                    skipped++;
                    continue;
                }
                found.add(arg);
            }
            return found;
        }

        private static boolean looksLikeFile(String word) {
            return word.contains("/") || word.matches("[\\w.@%+~-]+\\.[A-Za-z0-9]{1,8}") || word.startsWith("$");
        }

        private int line(int offset) {
            int index = java.util.Arrays.binarySearch(lineStarts, offset);
            return (index >= 0 ? index : -index - 2) + 1;
        }

        private String lineText(int line) {
            int start = lineStarts[Math.max(0, Math.min(lineStarts.length - 1, line - 1))];
            int end = text.indexOf('\n', start);
            return text.substring(start, end < 0 ? text.length() : end);
        }
    }

    private static final class VariableDraft {
        final String name;
        final List<Integer> set = new ArrayList<>();
        final List<Integer> used = new ArrayList<>();
        boolean exported;

        VariableDraft(String name) {
            this.name = name;
        }
    }

    static String stripQuotes(String piece) {
        if (piece.length() >= 2 && (piece.startsWith("'") && piece.endsWith("'")
                || piece.startsWith("\"") && piece.endsWith("\""))) {
            return piece.substring(1, piece.length() - 1);
        }
        if (piece.startsWith("'") || piece.startsWith("\"")) {
            return piece.substring(1);
        }
        if (piece.endsWith("\"") || piece.endsWith("'")) {
            return piece.substring(0, piece.length() - 1);
        }
        return piece;
    }

    static String unescape(String value) {
        if (!value.contains("\\")) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int k = 0; k < value.length(); k++) {
            char c = value.charAt(k);
            if (c == '\\' && k + 1 < value.length()) {
                out.append(value.charAt(++k));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String base(String command) {
        int slash = command.lastIndexOf('/');
        return slash >= 0 ? command.substring(slash + 1) : command;
    }

    // Answers for the screen

    /** The kinds of action the script has, the strongest first, each once. */
    public List<Act.Kind> kinds() {
        Set<Act.Kind> seen = new java.util.TreeSet<>();
        for (Act act : acts) {
            if (act.kind() != Act.Kind.OTHER && act.kind() != Act.Kind.EXITS) {
                seen.add(act.kind());
            }
        }
        return List.copyOf(seen);
    }

    /** The strongest kind of action, or null for a script that does nothing worth naming. */
    public Act.Kind strongest() {
        List<Act.Kind> kinds = kinds();
        return kinds.isEmpty() ? null : kinds.get(0);
    }

    /** Variables the script uses and never sets, which must come from whoever runs it. */
    public List<Variable> needed() {
        return variables.stream().filter(variable -> variable.fromOutside() && !variable.system()
                && !variable.used().isEmpty()).toList();
    }

    /** Acts on one line. */
    public List<Act> actsOn(int line) {
        return acts.stream().filter(act -> act.line() == line).toList();
    }

    /** All lines of a group of things, for showing where they are. */
    public static List<Integer> linesOf(Collection<Integer> lines) {
        return new ArrayList<>(new java.util.TreeSet<>(lines));
    }

    /** Programs the script calls whose absence would stop it: neither builtins nor its own functions. */
    public List<String> programNames() {
        List<String> names = new ArrayList<>();
        for (Called called : programs) {
            names.add(called.name());
        }
        return names;
    }

    /** The absolute paths it names, to ask the server whether they are there. */
    public List<String> absolutePaths() {
        Set<String> paths = new java.util.LinkedHashSet<>();
        for (Touch touch : touches) {
            if (touch.path().startsWith("/") && !touch.path().contains("$") && !touch.path().contains("*")) {
                paths.add(touch.path());
            }
        }
        return new ArrayList<>(paths).subList(0, Math.min(paths.size(), 60));
    }

    /**
     * The relative paths it names before its first cd, made absolute from the folder it starts in: the script's
     * own, since Kubo runs it from there, by hand and from cron. A path named after a cd is left out: it may be
     * anywhere.
     */
    public Map<String, String> startPaths(String folder) {
        int firstCd = acts.stream().filter(act -> act.kind() == Act.Kind.GOES).mapToInt(Act::line).min()
                .orElse(Integer.MAX_VALUE);
        Map<String, String> found = new LinkedHashMap<>();
        for (Touch touch : touches) {
            String written = touch.path();
            if (written.isEmpty() || written.startsWith("/") || written.startsWith("~") || written.contains("$")
                    || written.contains("*") || written.equals("-") || touch.lines().isEmpty()
                    || java.util.Collections.min(touch.lines()) > firstCd) {
                continue;
            }
            found.put(written, normal(folder + "/" + written));
            if (found.size() >= 30) {
                break;
            }
        }
        return found;
    }

    /** A path with its "." and ".." walked, and no slash at its end. */
    public static String normal(String path) {
        java.util.Deque<String> parts = new java.util.ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                parts.pollLast();
            } else {
                parts.addLast(part);
            }
        }
        return "/" + String.join("/", parts);
    }

    /** Lines with something to look at first, for a quick count. */
    public Set<Integer> findingLines() {
        Set<Integer> lines = new HashSet<>();
        for (Finding finding : findings) {
            lines.add(finding.line());
        }
        return lines;
    }
}
