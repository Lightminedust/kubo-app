package com.kubo.tasks;

import com.kubo.files.ShellQuote;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.TimerTask;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The commands that read and change scheduled tasks, and the readers of what they print.
 *
 * <p>Every command here is a fixed template. What comes from the server, a unit name or a user name, is checked
 * against the shape such a name has before it goes anywhere near a command, and quoted on the way. A crontab is
 * a file, so its content travels on standard input and never in a command.
 */
public final class TaskCommands {

    /** A unit name as systemd writes one. */
    private static final Pattern UNIT = Pattern.compile("^[A-Za-z0-9@._:\\\\-]{1,200}\\.(timer|service)$");
    /** A user name the system takes. */
    private static final Pattern USER = Pattern.compile("^[a-z_][a-z0-9_.-]{0,31}\\$?$");
    /** The system cron files Kubo writes: /etc/crontab and the files of /etc/cron.d. */
    private static final Pattern CRON_FILE = Pattern.compile("^/etc/crontab$|^/etc/cron\\.d/[A-Za-z0-9_.-]{1,100}$");
    private static final Pattern ENV = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*\\s*=.*");
    private static final Pattern STAMP = Pattern.compile("(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})");
    private static final DateTimeFormatter STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** "(user) CMD (command)" as cron logs a run. */
    private static final Pattern CMD = Pattern.compile("\\((\\S+)\\) CMD \\((.*)\\)\\s*$");
    private static final Pattern SYSLOG = Pattern.compile("^([A-Z][a-z]{2})\\s+(\\d{1,2}) (\\d{2}):(\\d{2}):(\\d{2}) ");
    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
        "Nov", "Dec"};

    private TaskCommands() {
    }

    /**
     * One round trip: the clock, who is asking, every crontab that can be read, the system cron files, the
     * periodic folders, and the timers. Run as root when root is on, which is what makes other users' crontabs
     * readable; as the account otherwise.
     */
    public static final String READ = String.join(" ",
            "echo '@@now'; date +%s; date +%z;",
            "echo '@@login'; echo \"${SUDO_USER:-$(id -un)}\";",
            "echo '@@me'; id -un;",
            "echo '@@crontab'; crontab -l 2>&1; echo;",
            "echo '@@spool'; for f in /var/spool/cron/crontabs/* /var/spool/cron/*; do",
            "[ -f \"$f\" ] && [ -r \"$f\" ] && { echo \"@@@ ${f##*/}\"; cat \"$f\"; echo; }; done 2>/dev/null;",
            "echo '@@system'; for f in /etc/crontab /etc/cron.d/*; do",
            "[ -f \"$f\" ] && [ -r \"$f\" ] && { echo \"@@@ $f\"; cat \"$f\"; echo; }; done 2>/dev/null;",
            "echo '@@periodic'; for d in hourly daily weekly monthly; do for f in /etc/cron.$d/*; do",
            "[ -f \"$f\" ] && echo \"$d $f\"; done; done 2>/dev/null;",
            "echo '@@timers'; systemctl list-units --type=timer --all --no-legend --plain --no-pager 2>/dev/null;",
            "echo '@@end'");

    /** What a timer and its service say about themselves. */
    public static final String SHOW_PROPERTIES = "Id,Description,Unit,NextElapseUSecRealtime,LastTriggerUSec,"
            + "TimersCalendar,TimersMonotonic,ActiveState,SubState,UnitFileState,Result,ExecMainStatus,ExecStart,"
            + "FragmentPath,WorkingDirectory,StandardOutput,StandardError,EnvironmentFiles,User";

    /**
     * The cron runs of the last eight days, from the journal, or from the syslog files where cron still writes
     * there. Run as root when root is on: cron's lines are the system's, closed to most accounts.
     */
    public static final String CRON_LOG = String.join(" ",
            "if command -v journalctl >/dev/null 2>&1; then",
            "echo '@@journal'; LC_ALL=C journalctl -q --no-pager -o short-unix --since -8days",
            "-u cron -u crond -u cronie 2>&1 | grep -e ' CMD ' -e 'not seeing' -e 'No journal files' | tail -n 4000;",
            "fi;",
            "echo '@@syslog'; grep -h ' CMD ' /var/log/cron /var/log/syslog 2>/dev/null | tail -n 4000;",
            "echo '@@end'");

    // Reading what came back

    /** The text between {@code @@name} and the next marker. */
    public static String section(String output, String name) {
        StringBuilder found = new StringBuilder();
        boolean inside = false;
        for (String line : (output == null ? "" : output).split("\\R", -1)) {
            Matcher marker = Pattern.compile("^@@([a-z]+)\\s*$").matcher(line);
            if (marker.matches()) {
                if (inside) {
                    break;
                }
                inside = marker.group(1).equals(name);
                continue;
            }
            if (inside) {
                found.append(line).append('\n');
            }
        }
        return found.toString();
    }

    /** The files of a section, each introduced by {@code @@@ name}, in order. */
    public static Map<String, String> files(String section) {
        Map<String, String> files = new LinkedHashMap<>();
        String current = null;
        StringBuilder text = new StringBuilder();
        for (String line : section.split("\\R", -1)) {
            if (line.startsWith("@@@ ")) {
                if (current != null) {
                    files.put(current, trimEnd(text.toString()));
                }
                current = line.substring(4).strip();
                text.setLength(0);
                continue;
            }
            if (current != null) {
                text.append(line).append('\n');
            }
        }
        if (current != null) {
            files.put(current, trimEnd(text.toString()));
        }
        return files;
    }

    /**
     * A crontab as {@code crontab -l} gives it. Read straight from the spool, Debian's and Ubuntu's carry three
     * lines of header that {@code crontab -l} leaves out and {@code crontab -} writes back itself: kept, the text
     * would never match a fresh reading, and every change would be refused as made meanwhile.
     */
    public static String withoutHeader(String text) {
        if (text == null || !text.startsWith("# DO NOT EDIT THIS FILE")) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        int skip = 1;
        while (skip < 3 && skip < lines.length && lines[skip].startsWith("# (")) {
            skip++;
        }
        return String.join("\n", java.util.Arrays.copyOfRange(lines, skip, lines.length));
    }

    private static String trimEnd(String text) {
        String trimmed = text.replaceAll("\\s+$", "");
        return trimmed.isEmpty() ? "" : trimmed + "\n";
    }

    public static Instant now(String output) {
        String[] lines = section(output, "now").strip().split("\\R");
        try {
            return Instant.ofEpochSecond(Long.parseLong(lines[0].strip()));
        } catch (RuntimeException e) {
            return Instant.now();
        }
    }

    public static ZoneOffset offset(String output) {
        String[] lines = section(output, "now").strip().split("\\R");
        if (lines.length < 2) {
            return ZoneOffset.UTC;
        }
        String text = lines[1].strip();
        try {
            return ZoneOffset.of(text.length() == 5 ? text.substring(0, 3) + ":" + text.substring(3) : text);
        } catch (RuntimeException e) {
            return ZoneOffset.UTC;
        }
    }

    /** A crontab as {@code crontab -l} prints it, or empty when the account has none. */
    public static String ownCrontab(String output) {
        String text = section(output, "crontab");
        if (text.strip().startsWith("no crontab for") || text.contains("crontab: command not found")
                || text.strip().startsWith("crontab:")) {
            return "";
        }
        return trimEnd(text);
    }

    /**
     * The lines of one source that cron runs, and the ones Kubo turned off. A comment just above a line names
     * it, the way people label their crontabs.
     */
    public static List<CronJob> parseSource(CronSource source) {
        List<CronJob> jobs = new ArrayList<>();
        List<String> lines = source.lines();
        String comment = "";
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String line = raw.strip();
            boolean off = line.startsWith(CronJob.OFF.strip());
            if (off) {
                line = line.substring(CronJob.OFF.strip().length()).strip();
            }
            if (line.isEmpty()) {
                comment = "";
                continue;
            }
            if (!off && line.startsWith("#")) {
                String text = line.replaceFirst("^#+", "").strip();
                comment = text.length() <= 60 && !looksLikeJob(text, source.kind()) ? text : "";
                continue;
            }
            if (ENV.matcher(line).matches()) {
                comment = "";
                continue;
            }
            CronJob job = parseLine(source, i, line, comment, off);
            if (job != null) {
                jobs.add(job);
            }
            comment = "";
        }
        return jobs;
    }

    private static boolean looksLikeJob(String text, CronSource.Kind kind) {
        return parseLine(new CronSource(kind, "-", ""), 0, text, "", false) != null
                && com.kubo.model.tasks.CronSchedule.valid(scheduleOf(text));
    }

    private static String scheduleOf(String line) {
        String[] words = line.split("\\s+");
        if (words.length > 0 && words[0].startsWith("@")) {
            return words[0];
        }
        return words.length >= 5 ? String.join(" ", words[0], words[1], words[2], words[3], words[4]) : line;
    }

    private static CronJob parseLine(CronSource source, int index, String line, String title, boolean off) {
        boolean shortcut = line.startsWith("@");
        int fields = shortcut ? 1 : 5;
        if (source.kind() == CronSource.Kind.FILE) {
            fields++;
        }
        Matcher words = Pattern.compile("\\S+").matcher(line);
        List<String> taken = new ArrayList<>();
        int end = 0;
        while (taken.size() < fields && words.find()) {
            taken.add(words.group());
            end = words.end();
        }
        if (taken.size() < fields) {
            return null;
        }
        String command = line.substring(end).strip();
        if (command.isEmpty()) {
            return null;
        }
        String schedule = shortcut ? taken.get(0) : String.join(" ", taken.subList(0, 5));
        String user = source.kind() == CronSource.Kind.FILE ? taken.get(taken.size() - 1) : source.name();
        if (!shortcut && !looksLikeSchedule(taken.subList(0, 5))) {
            return null;
        }
        return new CronJob(source, index, user, schedule, command, title, off);
    }

    private static boolean looksLikeSchedule(List<String> fields) {
        for (String field : fields) {
            if (!field.matches("[0-9A-Za-z*/,\\-]+")) {
                return false;
            }
        }
        return true;
    }

    /** The timers {@code systemctl list-units --type=timer} lists, by name. */
    public static List<String> timerNames(String output) {
        List<String> names = new ArrayList<>();
        for (String line : section(output, "timers").split("\\R")) {
            String first = line.strip().split("\\s+")[0];
            if (UNIT.matcher(first).matches() && first.endsWith(".timer")) {
                names.add(first);
            }
        }
        return names;
    }

    /** {@code systemctl show} for these units, the properties the screen uses. */
    public static String show(List<String> units) {
        StringBuilder command = new StringBuilder("LC_ALL=C systemctl show --no-pager --property=")
                .append(SHOW_PROPERTIES);
        for (String unit : units) {
            command.append(' ').append(ShellQuote.quote(checkedUnit(unit)));
        }
        return command.toString();
    }

    /** The blocks {@code systemctl show} prints, one map per unit, by Id. */
    public static Map<String, Map<String, String>> parseShow(String output) {
        Map<String, Map<String, String>> units = new LinkedHashMap<>();
        Map<String, String> current = new LinkedHashMap<>();
        for (String line : (output == null ? "" : output + "\n").split("\\R", -1)) {
            if (line.isBlank()) {
                if (current.containsKey("Id")) {
                    units.put(current.get("Id"), current);
                }
                current = new LinkedHashMap<>();
                continue;
            }
            int equals = line.indexOf('=');
            if (equals > 0) {
                current.put(line.substring(0, equals), line.substring(equals + 1));
            }
        }
        return units;
    }

    /** A timer and its service, from what {@code systemctl show} said about both. */
    public static TimerTask timer(Map<String, String> timer, Map<String, String> service, ZoneOffset offset) {
        String calendar = innerValue(timer.getOrDefault("TimersCalendar", ""), "OnCalendar");
        String monotonic = monotonic(timer.getOrDefault("TimersMonotonic", ""));
        String schedule = !calendar.isEmpty() ? calendar : monotonic;
        Map<String, String> unit = service == null ? Map.of() : service;
        int status;
        try {
            status = Integer.parseInt(unit.getOrDefault("ExecMainStatus", "0").strip());
        } catch (NumberFormatException e) {
            status = 0;
        }
        String serviceState = unit.getOrDefault("ActiveState", "");
        return new TimerTask(timer.get("Id"), timer.getOrDefault("Description", ""),
                timer.getOrDefault("Unit", ""), schedule, stamp(timer.get("NextElapseUSecRealtime"), offset),
                stamp(timer.get("LastTriggerUSec"), offset), timer.getOrDefault("ActiveState", "").equals("active"),
                timer.getOrDefault("UnitFileState", ""), unit.getOrDefault("Result", ""), status,
                serviceState.equals("activating") || serviceState.equals("active")
                        && unit.getOrDefault("SubState", "").equals("running"),
                argv(unit.getOrDefault("ExecStart", "")), details(timer, unit));
    }

    /** Where the timer and its service are written, and what the service says about its files and its user. */
    private static Map<String, String> details(Map<String, String> timer, Map<String, String> unit) {
        Map<String, String> details = new java.util.HashMap<>();
        for (String key : List.of("FragmentPath", "WorkingDirectory", "StandardOutput", "StandardError",
                "EnvironmentFiles", "User")) {
            String value = unit.getOrDefault(key, "").strip();
            if (!value.isEmpty()) {
                details.put(key, value);
            }
        }
        String timerFile = timer.getOrDefault("FragmentPath", "").strip();
        if (!timerFile.isEmpty()) {
            details.put("TimerFragmentPath", timerFile);
        }
        return details;
    }

    private static String innerValue(String block, String key) {
        Matcher found = Pattern.compile(key + "=([^;}]+)").matcher(block);
        return found.find() ? found.group(1).strip() : "";
    }

    private static String monotonic(String block) {
        Matcher found = Pattern.compile("On(UnitActive|Boot|Startup|UnitInactive|Active)USec=([^;}]+)").matcher(block);
        if (!found.find()) {
            return "";
        }
        String after = switch (found.group(1)) {
            case "UnitActive" -> "after its last run";
            case "UnitInactive" -> "after it last ended";
            case "Boot" -> "after boot";
            case "Startup" -> "after systemd started";
            default -> "after the timer started";
        };
        return found.group(2).strip() + " " + after;
    }

    private static String argv(String execStart) {
        Matcher found = Pattern.compile("argv\\[]=([^;]+)").matcher(execStart);
        return found.find() ? found.group(1).strip() : "";
    }

    /** A timestamp as systemctl prints it, read on the server's clock; null for "n/a" or nothing. */
    public static Instant stamp(String text, ZoneOffset offset) {
        if (text == null) {
            return null;
        }
        Matcher found = STAMP.matcher(text);
        if (!found.find()) {
            return null;
        }
        try {
            return LocalDateTime.parse(found.group(1), STAMP_FORMAT).toInstant(offset);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The runs cron logged, from the journal when it answered, from the syslog files otherwise. */
    public static List<CronRun> parseRuns(String output, Instant now, ZoneOffset offset) {
        List<CronRun> runs = new ArrayList<>();
        for (String line : section(output, "journal").split("\\R")) {
            Matcher cmd = CMD.matcher(line);
            if (!cmd.find()) {
                continue;
            }
            int space = line.indexOf(' ');
            try {
                double seconds = Double.parseDouble(line.substring(0, space).strip());
                runs.add(new CronRun(cmd.group(1), cmd.group(2), Instant.ofEpochSecond((long) seconds)));
            } catch (RuntimeException e) {
                // Not a short-unix line: left out.
            }
        }
        if (!runs.isEmpty()) {
            return runs;
        }
        LocalDateTime here = LocalDateTime.ofInstant(now, offset);
        for (String line : section(output, "syslog").split("\\R")) {
            Matcher cmd = CMD.matcher(line);
            Matcher when = SYSLOG.matcher(line);
            if (!cmd.find() || !when.find()) {
                continue;
            }
            int month = java.util.Arrays.asList(MONTHS).indexOf(when.group(1)) + 1;
            if (month == 0) {
                continue;
            }
            LocalDateTime at = LocalDateTime.of(here.getYear(), month, Integer.parseInt(when.group(2)),
                    Integer.parseInt(when.group(3)), Integer.parseInt(when.group(4)), Integer.parseInt(when.group(5)));
            if (at.isAfter(here.plusDays(1))) {
                at = at.minusYears(1);
            }
            runs.add(new CronRun(cmd.group(1), cmd.group(2), at.toInstant(offset)));
        }
        return runs;
    }

    /** True when the journal answered with its hint that system lines are hidden from this account. */
    public static boolean logClosed(String output) {
        String journal = section(output, "journal");
        return journal.contains("not seeing") || journal.contains("No journal files");
    }

    // Changing

    public static String checkedUnit(String unit) {
        if (unit == null || !UNIT.matcher(unit).matches()) {
            throw new IllegalArgumentException("Not a unit name Kubo sends: " + unit);
        }
        return unit;
    }

    public static String checkedUser(String user) {
        if (user == null || !USER.matcher(user).matches()) {
            throw new IllegalArgumentException("Not a user name Kubo sends: " + user);
        }
        return user;
    }

    public static String checkedFile(String path) {
        if (path == null || !CRON_FILE.matcher(path).matches()) {
            throw new IllegalArgumentException("Kubo only writes /etc/crontab and the files of /etc/cron.d");
        }
        return path;
    }

    // What a task is made of

    /** A path Kubo asks about: absolute, one line, no shell in it. It is quoted or sent on stdin all the same. */
    private static final Pattern ASKED_PATH = Pattern.compile("^/[A-Za-z0-9._@%+=:,~/-]{0,400}$");

    /**
     * Says, for each path on standard input, one per line, what it is: a folder, a file with its size and whether
     * it reads as text, something else, or nothing. The paths come from the task and its script, so they travel
     * as data, never inside the command.
     */
    public static final String INSPECT = String.join(" ",
            "while IFS= read -r p; do",
            "if [ -d \"$p\" ]; then echo \"d 0 - $p\";",
            "elif [ -f \"$p\" ]; then s=$(stat -c %s -- \"$p\" 2>/dev/null || echo 0);",
            "if [ ! -r \"$p\" ]; then t=closed; elif [ ! -s \"$p\" ] || grep -Iq . -- \"$p\" 2>/dev/null; then t=text;"
                    + " else t=binary; fi;",
            "echo \"f $s $t $p\";",
            "elif [ -e \"$p\" ]; then echo \"o 0 - $p\";",
            "else echo \"- 0 - $p\"; fi;",
            "done");

    /** The paths worth asking about: the ones of the right shape, each once. */
    public static String inspectInput(List<String> paths) {
        StringBuilder input = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String path : paths) {
            if (path != null && ASKED_PATH.matcher(path).matches() && seen.add(path) && seen.size() <= 60) {
                input.append(path).append('\n');
            }
        }
        return input.toString();
    }

    /** What {@link #INSPECT} printed, by path. */
    public static Map<String, com.kubo.model.tasks.Anatomy.Part> inspected(String output) {
        Map<String, com.kubo.model.tasks.Anatomy.Part> facts = new java.util.HashMap<>();
        for (String line : output.split("\\R")) {
            String[] parts = line.split(" ", 4);
            if (parts.length < 4 || !parts[3].startsWith("/")) {
                continue;
            }
            com.kubo.model.tasks.Anatomy.Seen seen = switch (parts[0]) {
                case "d" -> com.kubo.model.tasks.Anatomy.Seen.FOLDER;
                case "f" -> com.kubo.model.tasks.Anatomy.Seen.FILE;
                case "o" -> com.kubo.model.tasks.Anatomy.Seen.OTHER;
                case "-" -> com.kubo.model.tasks.Anatomy.Seen.MISSING;
                default -> com.kubo.model.tasks.Anatomy.Seen.UNKNOWN;
            };
            long size;
            try {
                size = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                size = 0;
            }
            facts.put(parts[3], new com.kubo.model.tasks.Anatomy.Part(com.kubo.model.tasks.Anatomy.Role.READS,
                    parts[3], "", parts[2].equals("closed") ? "closed to this account" : "", seen,
                    parts[2].equals("text"), size));
        }
        return facts;
    }

    /** The beginning of a script, enough to read what it touches. */
    public static String readScript(String path) {
        if (path == null || !ASKED_PATH.matcher(path).matches() || path.contains("/../")) {
            throw new IllegalArgumentException("Not a path Kubo reads: " + path);
        }
        return "head -c 65536 -- " + ShellQuote.quote(path);
    }

    /**
     * The beginning of a file to look at: its text, or a word saying it is not text or not readable. The path
     * is checked and quoted; nothing of it is run.
     */
    public static String peek(String path) {
        if (path == null || !ASKED_PATH.matcher(path).matches() || path.contains("/../")) {
            throw new IllegalArgumentException("Not a path Kubo reads: " + path);
        }
        return "p=" + ShellQuote.quote(path) + "; if [ ! -r \"$p\" ]; then echo '@@closed';"
                + " elif [ -s \"$p\" ] && ! grep -Iq . -- \"$p\" 2>/dev/null; then echo \"@@binary $(stat -c %s -- \"$p\")\";"
                + " else head -c 65536 -- \"$p\"; fi";
    }

    /** Starts the service a timer starts, now, outside its schedule. */
    public static String runService(String unit) {
        return "LC_ALL=C systemctl start " + ShellQuote.quote(checkedUnit(unit));
    }

    /** Turns a timer on, now and at every boot, or off, now and at boot. */
    public static String timerSwitch(String timer, boolean on) {
        return "LC_ALL=C systemctl " + (on ? "enable --now " : "disable --now ") + ShellQuote.quote(checkedUnit(timer));
    }

    public static String journal(String unit, int lines) {
        return "LC_ALL=C journalctl --no-pager -o short-iso -n " + Math.max(1, Math.min(lines, 2000)) + " -u "
                + ShellQuote.quote(checkedUnit(unit)) + " 2>&1";
    }

    /**
     * Runs a cron line's command by hand, the way cron would: through /bin/sh, as its user. As the account
     * itself when it is the account's own line; through runuser as root for anybody else's.
     */
    public static String runCron(String user, String command, boolean asSomebodyElse) {
        String shell = "/bin/sh -c " + ShellQuote.quote(command);
        return asSomebodyElse ? "runuser -u " + ShellQuote.quote(checkedUser(user)) + " -- " + shell : "cd ~ && " + shell;
    }

    /** Reads one crontab again, just before writing it, to check nobody changed it since. */
    public static String readCrontab(String user, boolean own) {
        return own ? "crontab -l 2>/dev/null; true" : "crontab -l -u " + ShellQuote.quote(checkedUser(user))
                + " 2>/dev/null; true";
    }

    /** Writes a crontab: its whole content comes on standard input. */
    public static String writeCrontab(String user, boolean own) {
        return own ? "crontab -" : "crontab -u " + ShellQuote.quote(checkedUser(user)) + " -";
    }

    public static String readFile(String path) {
        return "cat " + ShellQuote.quote(checkedFile(path));
    }

    /** Writes a system cron file whole, from standard input, keeping it root's and readable. */
    public static String writeFile(String path) {
        String file = ShellQuote.quote(checkedFile(path));
        return "cat > " + file + " && chmod 644 " + file;
    }

    /** The source's text with one line turned off, on again, or gone. Every other line stays as it was. */
    public static String withLine(String text, int index, Change change) {
        List<String> lines = new ArrayList<>(List.of(text.split("\\R", -1)));
        if (index < 0 || index >= lines.size()) {
            throw new IllegalArgumentException("That line is not in the file any more");
        }
        String line = lines.get(index);
        switch (change) {
            case OFF -> {
                if (!line.strip().startsWith(CronJob.OFF.strip())) {
                    lines.set(index, CronJob.OFF + line.strip());
                }
            }
            case ON -> lines.set(index, line.strip().startsWith(CronJob.OFF.strip())
                    ? line.strip().substring(CronJob.OFF.strip().length()).strip() : line);
            case DELETE -> {
                lines.remove(index);
                // The name written just above it goes with it, unless it heads other lines too.
                boolean named = index > 0 && lines.get(index - 1).strip().startsWith("#")
                        && !lines.get(index - 1).strip().startsWith(CronJob.OFF.strip())
                        && lines.get(index - 1).strip().replaceFirst("^#+", "").strip().length() <= 60;
                boolean alone = index >= lines.size() || lines.get(index).isBlank()
                        || (lines.get(index).strip().startsWith("#")
                        && !lines.get(index).strip().startsWith(CronJob.OFF.strip()));
                if (named && alone) {
                    lines.remove(index - 1);
                }
            }
        }
        return trimEnd(String.join("\n", lines));
    }

    /** The source's text with a line put in place of another, the name above it kept or written. */
    public static String withReplaced(String text, int index, String title, String line) {
        List<String> lines = new ArrayList<>(List.of(text.split("\\R", -1)));
        if (index < 0 || index >= lines.size()) {
            throw new IllegalArgumentException("That line is not in the file any more");
        }
        lines.set(index, line);
        boolean named = index > 0 && lines.get(index - 1).strip().startsWith("#")
                && !lines.get(index - 1).strip().startsWith(CronJob.OFF.strip());
        if (title != null && !title.isBlank()) {
            if (named) {
                lines.set(index - 1, "# " + title.strip());
            } else {
                lines.add(index, "# " + title.strip());
            }
        }
        return trimEnd(String.join("\n", lines));
    }

    /** The source's text with a new line at the end, its name written above it. */
    public static String withAdded(String text, String title, String line) {
        StringBuilder out = new StringBuilder(trimEnd(text));
        if (out.length() > 0) {
            out.append('\n');
        }
        if (title != null && !title.isBlank()) {
            out.append("# ").append(title.strip()).append('\n');
        }
        out.append(line).append('\n');
        return out.toString();
    }

    public enum Change { OFF, ON, DELETE }

    /**
     * What is wrong with a line about to be written, or null. A schedule cron would not take, a command over
     * several lines, a name that would break the comment above it.
     */
    public static String problem(String schedule, String command, String title) {
        if (!com.kubo.model.tasks.CronSchedule.valid(schedule)) {
            try {
                com.kubo.model.tasks.CronSchedule.parse(schedule);
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        }
        if (command == null || command.isBlank()) {
            return "it needs something to run";
        }
        if (command.contains("\n") || command.contains("\r")) {
            return "the command stays on one line";
        }
        if (title != null && (title.contains("\n") || title.contains("\r"))) {
            return "the name stays on one line";
        }
        return null;
    }

    /** A cron line from its parts. */
    public static String line(String schedule, String command) {
        return schedule.strip() + " " + command.strip();
    }
}
