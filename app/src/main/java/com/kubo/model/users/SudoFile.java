package com.kubo.model.users;

import static com.kubo.i18n.Words.t;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The rule Kubo writes for one account in its own sudoers file, {@code /etc/sudoers.d/kubo-NAME}: the commands sudo
 * runs as root for it, and whether it asks the account's password first. Nothing else in sudoers is ever touched.
 *
 * <p>A command is a full path and plain words, nothing sudoers reads as syntax: no comma, colon, equals sign,
 * backslash, wildcard or quote. Some programs given through sudo hand out a root shell whatever their arguments
 * (an editor, a pager, an interpreter): {@link #escapes(String)} names them, so a rule that looks narrow is not
 * taken for one.
 *
 * @param commands   the commands, each a full path and its arguments
 * @param noPassword true when sudo runs them without asking anything
 */
public record SudoFile(List<String> commands, boolean noPassword) {

    public static final SudoFile NONE = new SudoFile(List.of(), true);

    /** Where sudo reads the files of its folder from. */
    public static final String FOLDER = "/etc/sudoers.d";

    private static final Pattern COMMAND = Pattern.compile("^/[A-Za-z0-9._/+-]{1,120}( [A-Za-z0-9._/@+-]{1,80}){0,8}$");
    private static final Pattern UNIT = Pattern.compile("^[A-Za-z0-9@._-]{1,120}$");

    /** What systemctl may be asked to do for one service: nothing that opens a pager or an editor. */
    public static final List<String> VERBS = List.of("restart", "reload", "start", "stop");

    /**
     * Programs that give a root shell when sudo runs them, whatever they are asked: shells, editors and pagers, the
     * interpreters, and the tools that run another command or write any file.
     */
    private static final Set<String> SHELLS = Set.of("sh", "bash", "dash", "zsh", "ksh", "fish", "csh", "tcsh",
            "su", "sudo", "env", "vi", "vim", "nvim", "view", "nano", "pico", "ed", "emacs", "less", "more", "most",
            "man", "find", "awk", "gawk", "mawk", "nawk", "perl", "python", "python2", "python3", "ruby", "lua",
            "node", "php", "tar", "zip", "unzip", "git", "docker", "cp", "mv", "tee", "chmod", "chown", "dd",
            "journalctl", "apt", "apt-get", "dpkg", "pip", "pip3", "npm", "rsync", "scp", "ssh", "crontab", "mount",
            "ln", "chroot", "nsenter", "screen", "tmux", "script", "xargs", "nice", "timeout", "watch", "strace",
            "gdb", "make", "busybox", "flock", "setsid", "stdbuf", "taskset", "ionice", "nohup", "socat", "nc",
            "wget", "curl", "sed", "install", "systemd-run");

    /** What systemctl does without opening anything a person could type into. */
    private static final Set<String> QUIET_SYSTEMCTL = Set.of("start", "stop", "restart", "reload", "try-restart",
            "reload-or-restart", "try-reload-or-restart", "is-active", "is-enabled", "is-failed", "enable",
            "disable", "kill");

    public SudoFile {
        commands = commands == null ? List.of() : List.copyOf(commands);
    }

    public boolean any() {
        return !commands.isEmpty();
    }

    /** The file of an account. sudo skips the files of its folder whose name holds a dot: a dot becomes "_". */
    public static String pathFor(String user) {
        return FOLDER + "/kubo-" + user.replace('.', '_');
    }

    /** The file's whole text, as sudoers reads it. */
    public String text(String user) {
        if (!any()) {
            return "";
        }
        return "# Written by Kubo from its users screen: " + commands.size()
                + (commands.size() == 1 ? " command" : " commands") + " for " + user + ".\n"
                + user + " ALL=(root) " + (noPassword ? "NOPASSWD: " : "") + String.join(", ", commands) + "\n";
    }

    public SudoFile with(String command) {
        if (commands.contains(command)) {
            return this;
        }
        List<String> more = new ArrayList<>(commands);
        more.add(command);
        return new SudoFile(more, noPassword);
    }

    public SudoFile without(String command) {
        List<String> fewer = new ArrayList<>(commands);
        fewer.remove(command);
        return new SudoFile(fewer, noPassword);
    }

    public SudoFile asking(boolean asks) {
        return new SudoFile(commands, !asks);
    }

    /** What is wrong with a command typed for the file, or null when sudoers can take it as it is. */
    public static String problem(String command) {
        if (command == null || command.isBlank()) {
            return t("a command");
        }
        String text = command.strip();
        if (!text.startsWith("/")) {
            return t("a full path, from /");
        }
        if (text.contains("/../") || text.endsWith("/..") || text.contains("/./")) {
            return t("a plain path");
        }
        if (!COMMAND.matcher(text).matches()) {
            return t("letters, digits and . _ / @ + - only");
        }
        return null;
    }

    /** The command that does one thing to one service, or null when the service's name is not one. */
    public static String serviceCommand(String systemctl, String verb, String unit) {
        if (!VERBS.contains(verb) || unit == null || !UNIT.matcher(unit.strip()).matches()
                || systemctl == null || !systemctl.startsWith("/")) {
            return null;
        }
        return systemctl + " " + verb + " " + unit.strip();
    }

    /** True when sudo running this gives a root shell, whatever it was meant for. */
    public static boolean escapes(String command) {
        if (command == null || command.isBlank()) {
            return false;
        }
        String[] words = command.strip().split("\\s+");
        String program = words[0].substring(words[0].lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (program.equals("all")) {
            return true;
        }
        if (program.equals("systemctl")) {
            return words.length < 2 || !QUIET_SYSTEMCTL.contains(words[1]);
        }
        if (program.startsWith("python") || program.startsWith("perl") || program.startsWith("php")
                || program.startsWith("ruby") || program.startsWith("lua")) {
            return true;
        }
        return SHELLS.contains(program);
    }

    /** The rule Kubo wrote, from its file's lines: the commands after the run-as part, and NOPASSWD or not. */
    public static SudoFile parse(List<String> lines, String user) {
        for (String line : lines) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#") || !text.startsWith(user + " ")) {
                continue;
            }
            int close = text.indexOf(')');
            String rest = close < 0 ? text.substring(text.indexOf('=') + 1) : text.substring(close + 1);
            rest = rest.strip();
            boolean free = false;
            if (rest.startsWith("NOPASSWD:")) {
                free = true;
                rest = rest.substring("NOPASSWD:".length());
            } else if (rest.startsWith("PASSWD:")) {
                rest = rest.substring("PASSWD:".length());
            }
            List<String> found = new ArrayList<>();
            for (String command : rest.split(",")) {
                if (!command.isBlank()) {
                    found.add(command.strip());
                }
            }
            return new SudoFile(found, free);
        }
        return NONE;
    }
}
