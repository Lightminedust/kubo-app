package com.kubo.shell;

import com.kubo.command.AdminPath;
import com.kubo.files.ShellQuote;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the server says about a script, in one round trip: whether its shell reads it without a syntax error,
 * which of the programs it calls are there, which of its paths exist, the cron lines and the systemd units that
 * run it, what shellcheck finds when the server has it, and the commands the server knows, for completion.
 *
 * <p>The text checked is the one in the editor, sent on standard input into a temporary file removed at once:
 * what is checked is what is being written, saved or not. Nothing of the script runs.
 */
public final class ScriptCheck {

    private ScriptCheck() {
    }

    /** Shells Kubo asks to read a script; anything else is read by bash. */
    private static final Set<String> SHELLS = Set.of("bash", "sh", "dash", "zsh", "ksh");
    private static final int PROGRAMS = 80;
    private static final int PATHS = 60;

    /** A line found wrong, by the shell or by shellcheck. */
    public record Problem(int line, int column, String level, String code, String message) {
    }

    /**
     * The answer.
     *
     * @param syntaxRead false when the shell could not be asked
     * @param have       programs found on the server
     * @param paths      each path asked: "d" a folder, "f" anything else that is there, "-" absent, "?" closed
     * @param cron       cron lines naming the script, as "where: line"
     * @param units      systemd unit files naming it
     * @param shellcheck true when shellcheck ran
     * @param mode       the file's rights in octal, its owner after a space; empty when not read
     * @param commands   every command name the server knows, when bash could list them
     * @param reach      whether every account can walk to the file, each folder above it letting others through:
     *                   "yes", "no", "?" when a folder could not be read, empty when not asked
     */
    public record Result(boolean syntaxRead, List<Problem> syntax, Set<String> have, Map<String, String> paths,
                         List<String> cron, List<String> units, boolean shellcheck, List<Problem> lint,
                         String mode, Set<String> commands, String reach) {

        public static final Result NONE = new Result(false, List.of(), Set.of(), Map.of(), List.of(), List.of(),
                false, List.of(), "", Set.of(), "");

        public boolean executable() {
            return mode.matches("[0-7]*[1357][0-7]{2}( .*)?") || mode.matches("[0-7]*[0-7][1357][0-7]( .*)?")
                    || mode.matches("[0-7]*[0-7]{2}[1357]( .*)?");
        }

        public boolean missing(String program) {
            return !have.contains(program);
        }
    }

    /**
     * The command; the script's text goes on standard input.
     *
     * @param path        the script's path on the server, for its rights and for what runs it
     * @param interpreter the shell its first line names
     * @param programs    the programs it calls
     * @param paths       the absolute paths it names
     */
    public static String command(String path, String interpreter, List<String> programs, List<String> paths) {
        String shell = SHELLS.contains(interpreter) ? interpreter : "bash";
        String dialect = shell.equals("sh") || shell.equals("dash") ? "sh" : shell.equals("ksh") ? "ksh" : "bash";
        StringBuilder out = new StringBuilder();
        out.append("T=$(mktemp) && E=$(mktemp) || exit 1; trap 'rm -f \"$T\" \"$E\"' EXIT; cat > \"$T\"; ");
        out.append("echo '@@syntax'; S=").append(shell).append("; command -v $S >/dev/null 2>&1 || S=bash; ")
                .append("if command -v $S >/dev/null 2>&1; then $S -n \"$T\" > \"$E\" 2>&1; ")
                .append("echo \"@@status $?\"; head -n 40 \"$E\"; else echo '@@noshell'; fi; ");
        out.append("echo '@@have'; for P in");
        programs.stream().filter(name -> name.matches("[A-Za-z0-9._+-]+")).limit(PROGRAMS)
                .forEach(name -> out.append(' ').append(ShellQuote.quote(name)));
        out.append("; do command -v -- \"$P\" >/dev/null 2>&1 && printf '%s\\n' \"$P\"; done; ");
        out.append("echo '@@paths'; for F in");
        paths.stream().limit(PATHS).forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
        out.append("; do if [ -d \"$F\" ]; then printf 'd %s\\n' \"$F\"; elif [ -e \"$F\" ] || [ -L \"$F\" ]; ")
                .append("then printf 'f %s\\n' \"$F\"; elif [ -r \"$(dirname -- \"$F\")\" ] || [ \"$F\" = / ]; ")
                .append("then printf -- '- %s\\n' \"$F\"; else printf '? %s\\n' \"$F\"; fi; done; ");
        String quoted = ShellQuote.quote(path);
        String name = ShellQuote.quote(path.substring(path.lastIndexOf('/') + 1));
        out.append("echo '@@mode'; stat -c '%a %U' -- ").append(quoted).append(" 2>/dev/null; ");
        // Whether others may walk to it: each folder above it must let them through (x for others).
        out.append("echo '@@reach'; D=$(dirname -- ").append(quoted).append("); R=yes; ")
                .append("while [ \"$D\" != / ] && [ \"$D\" != . ]; do M=$(stat -c %a -- \"$D\" 2>/dev/null) ")
                .append("|| { R='?'; break; }; case $M in *[1357]) ;; *) R=no; break;; esac; ")
                .append("D=$(dirname -- \"$D\"); done; echo \"$R\"; ");
        // As root every account's crontab is read in the spool, the account's own included; otherwise its own.
        out.append("echo '@@cron'; { if [ \"$(id -u)\" = 0 ]; then ")
                .append("grep -sH '' /var/spool/cron/crontabs/* /var/spool/cron/* 2>/dev/null ")
                .append("| sed 's|^/var/spool/cron/crontabs/|crontab of |; s|^/var/spool/cron/|crontab of |'; ")
                .append("else crontab -l 2>/dev/null | sed 's/^/crontab: /'; fi; ")
                .append("grep -H '' /etc/crontab /etc/cron.d/* 2>/dev/null; } | grep -F -- ").append(name)
                .append(" | grep -v '^[^:]*: *#' | head -n 20; ");
        out.append("echo '@@units'; grep -rlsF -- ").append(quoted)
                .append(" /etc/systemd/system /lib/systemd/system /usr/lib/systemd/system 2>/dev/null | head -n 10; ");
        out.append("echo '@@lint'; if command -v shellcheck >/dev/null 2>&1; then ")
                .append("shellcheck -f gcc -s ").append(dialect).append(" \"$T\" 2>&1 | head -n 200; ")
                .append("else echo '@@absent'; fi; ");
        out.append("echo '@@commands'; if command -v bash >/dev/null 2>&1; then ")
                .append("bash -c 'compgen -c' 2>/dev/null | sort -u | head -n 4000; fi; echo '@@end'");
        return AdminPath.with(out.toString());
    }

    private static final Pattern BASH_LINE = Pattern.compile("line (\\d+): (.*)");
    private static final Pattern SH_LINE = Pattern.compile(":\\s*(\\d+):\\s*(.*)");
    private static final Pattern GCC = Pattern.compile("^[^:]*:(\\d+):(\\d+):\\s*(\\w+):\\s*(.*?)\\s*\\[SC(\\d+)]\\s*$");

    public static Result parse(String output) {
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String current = null;
        for (String raw : output.split("\\R")) {
            if (raw.startsWith("@@") && raw.matches("@@[a-z]+")) {
                current = raw.substring(2);
                sections.put(current, new ArrayList<>());
                continue;
            }
            if (current != null) {
                sections.get(current).add(raw);
            }
        }
        List<String> syntaxLines = sections.getOrDefault("syntax", List.of());
        boolean syntaxRead = sections.containsKey("syntax") && !sections.containsKey("noshell");
        List<Problem> syntax = new ArrayList<>();
        for (String line : syntaxLines) {
            if (line.startsWith("@@")) {
                continue;
            }
            Matcher bash = BASH_LINE.matcher(line);
            Matcher sh = SH_LINE.matcher(line);
            if (bash.find()) {
                syntax.add(new Problem(Integer.parseInt(bash.group(1)), 0, "error", "", clean(bash.group(2))));
            } else if (sh.find()) {
                syntax.add(new Problem(Integer.parseInt(sh.group(1)), 0, "error", "", clean(sh.group(2))));
            } else if (!line.isBlank()) {
                syntax.add(new Problem(0, 0, "error", "", clean(line)));
            }
        }
        if (syntaxRead && syntax.isEmpty() && syntaxLines.stream().anyMatch(line -> line.matches("@@status [1-9]\\d*"))) {
            syntax.add(new Problem(0, 0, "error", "", "syntax error"));
        }
        Set<String> have = new LinkedHashSet<>();
        for (String line : sections.getOrDefault("have", List.of())) {
            if (!line.isBlank()) {
                have.add(line.strip());
            }
        }
        Map<String, String> paths = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("paths", List.of())) {
            if (line.length() > 2 && line.charAt(1) == ' ') {
                paths.put(line.substring(2), line.substring(0, 1));
            }
        }
        String mode = sections.getOrDefault("mode", List.of()).stream().filter(line -> !line.isBlank())
                .findFirst().orElse("").strip();
        List<String> cron = sections.getOrDefault("cron", List.of()).stream().filter(line -> !line.isBlank())
                .map(String::strip).toList();
        List<String> units = sections.getOrDefault("units", List.of()).stream().filter(line -> !line.isBlank())
                .map(String::strip).toList();
        List<String> lintLines = sections.getOrDefault("lint", List.of());
        boolean shellcheck = sections.containsKey("lint") && !sections.containsKey("absent");
        List<Problem> lint = new ArrayList<>();
        for (String line : lintLines) {
            Matcher gcc = GCC.matcher(line);
            if (gcc.find()) {
                lint.add(new Problem(Integer.parseInt(gcc.group(1)), Integer.parseInt(gcc.group(2)), gcc.group(3),
                        "SC" + gcc.group(5), gcc.group(4)));
            }
        }
        Set<String> commands = new LinkedHashSet<>();
        for (String line : sections.getOrDefault("commands", List.of())) {
            String name = line.strip();
            if (name.matches("[A-Za-z0-9._+-]{2,}")) {
                commands.add(name);
            }
        }
        String reach = sections.getOrDefault("reach", List.of()).stream().map(String::strip)
                .filter(line -> line.matches("yes|no|\\?")).findFirst().orElse("");
        return new Result(syntaxRead, List.copyOf(syntax), Set.copyOf(have), paths, cron, units, shellcheck,
                List.copyOf(lint), mode, commands, reach);
    }

    /** The shell's words without the temporary file's name. */
    private static String clean(String message) {
        return message.replaceAll("/tmp/tmp\\.[A-Za-z0-9]+:?\\s*", "").strip();
    }
}
