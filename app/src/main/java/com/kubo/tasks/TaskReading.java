package com.kubo.tasks;

import com.kubo.command.Script;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Need;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * What the server prints of its scheduled tasks, read back. It is asked twice: {@code read.sh} gives the tasks
 * themselves, at once; {@code look.sh} says what is there of what they need, what they wrote and what the logs have of
 * them, once Kubo knows what to ask.
 */
public final class TaskReading {

    /** Everything the tasks are made of, in one command. */
    static final String READ = Script.of(TaskReading.class, "read.sh");
    private static final String LOOK = Script.of(TaskReading.class, "look.sh");

    private static final char FIELD = '\037';
    private static final Pattern MARKER = Pattern.compile("^@@([a-z]+)\\s*$");
    private static final Pattern STAMP = Pattern.compile("(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})");
    private static final DateTimeFormatter STAMPED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern BOOT = Pattern.compile("\"first_entry\":\\s*(\\d+)\\s*,\\s*\"last_entry\":\\s*(\\d+)");
    private static final Pattern SPAN = Pattern.compile("([\\d.]+)(y|month|w|d|h|min|ms|us|s)\\b");
    private static final Pattern KEPT = Pattern.compile("cron-[A-Za-z0-9_-]{1,60}");
    private static final Pattern PLAIN = Pattern.compile("[^\\p{Cntrl}]{1,600}");
    private static final int MOST = 60;

    private static final String STARTING = "7d4958e842da4a758f6c1cdc7b36dcc5";
    private static final String STARTED = "39f53479d3a045ac8e11786248231fbf";
    private static final String GONE = "7ad2d189f7e94e70a38c781354912448";
    private static final String EXITED = "98e322203f7a4ed290d09fe03c09fe15";
    private static final String FAILED = "d9b373ed55a64feb8242e02dbe79a49c";
    /** Said when somebody asked for it, and not when it ends by itself. */
    private static final String STOPPED = "9d1aaa27d60140bd96365438aad20286";

    private TaskReading() {
    }

    // The tasks

    /** What {@code read.sh} printed. */
    public static TasksReport report(String output, List<String> notes) {
        Map<String, String> parts = sections(output);
        List<String> clock = lines(parts, "now");
        Instant now = clock.isEmpty() ? Instant.now() : Instant.ofEpochSecond(whole(clock.get(0), Instant.now().getEpochSecond()));
        Instant booted = clock.size() < 2 ? null : now.minusSeconds((long) decimal(clock.get(1)));
        List<String> who = lines(parts, "who");
        String login = who.isEmpty() ? "" : who.get(0);
        String me = who.size() < 2 ? login : who.get(1);

        Set<String> shipped = new HashSet<>();
        Set<String> strangers = new HashSet<>();
        for (String line : lines(parts, "shipped")) {
            (line.startsWith("! ") ? strangers : shipped).add(line.startsWith("! ") ? line.substring(2) : line);
        }
        boolean rpm = shipped.remove("rpm");

        List<CronSource> sources = new ArrayList<>();
        List<CronSource> spool = files(parts.getOrDefault("spool", ""), CronSource.Kind.USER, name -> false);
        if (spool.stream().noneMatch(source -> source.name().equals(me))) {
            String own = own(parts.getOrDefault("crontab", ""));
            if (!own.isBlank() || me.equals(login)) {
                sources.add(new CronSource(CronSource.Kind.USER, me, own));
            }
        }
        sources.addAll(spool);
        if (!login.isEmpty() && sources.stream().noneMatch(source -> source.name().equals(login))) {
            // Root is on, and the account's own crontab is empty: still where a new task goes.
            sources.add(new CronSource(CronSource.Kind.USER, login, ""));
        }
        sources.addAll(files(parts.getOrDefault("system", ""), CronSource.Kind.FILE,
                name -> rpm ? !strangers.contains(name) : shipped.contains(name)));
        List<CronJob> cron = new ArrayList<>();
        sources.forEach(source -> cron.addAll(Crontab.jobs(source)));

        Map<String, Map<String, String>> units = shown(parts.getOrDefault("services", ""));
        List<TimerTask> timers = new ArrayList<>();
        for (Map<String, String> timer : shown(parts.getOrDefault("timers", "")).values()) {
            if (!timer.getOrDefault("LoadState", "loaded").equals("loaded")) {
                continue;
            }
            timers.add(timer(timer, units.getOrDefault(timer.getOrDefault("Unit", ""), Map.of()), booted));
        }
        List<TasksReport.Folder> folders = folders(parts.getOrDefault("folders", ""),
                name -> rpm ? !strangers.contains(name) : shipped.contains(name));
        return new TasksReport(now, zone(lines(parts, "zone")), login, host(parts), sources, cron, timers, folders,
                Findings.NONE, notes);
    }

    private static TasksReport.Host host(Map<String, String> parts) {
        List<String> has = lines(parts, "daemon");
        String process = has.stream().filter(line -> line.matches("crond?\\s.*")).findFirst().orElse("");
        Map<String, Map<String, String>> units = shown(parts.getOrDefault("cron", ""));
        boolean active = units.values().stream().anyMatch(unit -> unit.getOrDefault("ActiveState", "").equals("active"));
        boolean loaded = units.values().stream().anyMatch(unit -> unit.getOrDefault("LoadState", "").equals("loaded"));
        TasksReport.Daemon daemon = active || !process.isEmpty() ? TasksReport.Daemon.RUNNING
                : loaded || has.contains("crontab") ? TasksReport.Daemon.STOPPED
                : units.isEmpty() ? TasksReport.Daemon.UNKNOWN : TasksReport.Daemon.ABSENT;
        boolean crond = process.startsWith("crond") || process.isEmpty() && units.getOrDefault("crond.service", Map.of())
                .getOrDefault("LoadState", "").equals("loaded");
        // Told not to set one, cron gives its lines the folders the machine gives everybody.
        String path = "";
        if (process.matches(".*\\s-\\w*P\\w*(?:\\s.*)?")) {
            path = has.stream().filter(line -> line.startsWith("PATH=")).findFirst().orElseGet(() -> has.stream()
                    .filter(line -> line.startsWith("manager PATH=")).map(line -> line.substring(8)).findFirst().orElse(""));
            path = path.replaceFirst("^PATH=", "").replace("\"", "").replace("'", "");
        }
        Map<String, String> homes = new HashMap<>();
        for (String line : lines(parts, "homes")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                homes.put(line.substring(0, colon), line.substring(colon + 1));
            }
        }
        return new TasksReport.Host(daemon, has.contains("debian") && !crond, has.contains("keeps"), has.contains("mails"),
                path, homes);
    }

    /** The time zone cron reads its schedules in: the name the system has for it, or its distance to universal time. */
    private static ZoneId zone(List<String> said) {
        for (String line : said) {
            String name = line.contains("zoneinfo/") ? line.substring(line.indexOf("zoneinfo/") + 9) : line;
            try {
                return ZoneId.of(name.matches("[+-]\\d{4}") ? name.substring(0, 3) + ":" + name.substring(3) : name);
            } catch (java.time.DateTimeException e) {
                // Not a name anybody else knows: the next line says it another way.
            }
        }
        return ZoneOffset.UTC;
    }

    /** The files of a section, each introduced by {@code @@@ name|rights|owner|written at|ended}. */
    private static List<CronSource> files(String section, CronSource.Kind kind, java.util.function.Predicate<String> shipped) {
        List<CronSource> sources = new ArrayList<>();
        for (String[] file : named(section)) {
            String[] said = file[0].split("\\|", -1);
            String name = said[0];
            Instant changed = said.length > 3 && !said[3].isBlank() ? Instant.ofEpochSecond(whole(said[3], 0)) : null;
            String text = Crontab.ended(file[1]);
            sources.add(new CronSource(kind, name, kind == CronSource.Kind.USER ? Crontab.withoutHeader(text) : text,
                    said.length > 1 ? said[1] : "", said.length > 2 ? said[2] : "", said.length < 5 || !said[4].equals("0"),
                    shipped.test(name), changed));
        }
        return sources;
    }

    private static List<TasksReport.Folder> folders(String section, java.util.function.Predicate<String> shipped) {
        List<TasksReport.Folder> folders = new ArrayList<>();
        for (String[] one : named(section)) {
            String path = "/etc/cron." + one[0];
            List<String> lines = one[1].lines().toList();
            List<TasksReport.Script> scripts = new ArrayList<>();
            for (String line : lines) {
                if (line.startsWith("x ") || line.startsWith("- ")) {
                    String name = line.substring(2);
                    boolean executable = line.startsWith("x ");
                    boolean runs = lines.contains("listed") ? lines.contains("> " + name) : executable && !name.contains(".");
                    scripts.add(new TasksReport.Script(name, runs, executable, shipped.test(path + "/" + name)));
                }
            }
            folders.add(new TasksReport.Folder(one[0], path, scripts));
        }
        return folders;
    }

    /** A crontab as {@code crontab -l} prints it, or empty when the account has none. */
    private static String own(String section) {
        String text = section.strip();
        return text.startsWith("no crontab for") || text.startsWith("crontab:") || text.contains("crontab: command not found")
                || text.contains("crontab: not found") ? "" : Crontab.ended(section);
    }

    // Timers

    private static TimerTask timer(Map<String, String> timer, Map<String, String> unit, Instant booted) {
        String schedule = String.join("; ", all(timer.getOrDefault("TimersCalendar", ""), "OnCalendar=([^;}]+)"));
        if (schedule.isEmpty()) {
            // How often it comes back says more than how long after the start it comes first.
            List<String> after = all(timer.getOrDefault("TimersMonotonic", ""), "(On\\w+USec=[^;}]+)");
            schedule = after.stream().filter(one -> one.startsWith("OnUnit")).findFirst().orElse(after.isEmpty() ? ""
                    : after.get(0)).replace("USec=", "Sec=");
        }
        Instant next = stamp(timer.get("NextElapseUSecRealtime"));
        String since = timer.getOrDefault("NextElapseUSecMonotonic", "").strip();
        if (next == null && booted != null && SPAN.matcher(since).find()) {
            next = booted.plusSeconds(span(since));
        }
        String state = unit.getOrDefault("ActiveState", "");
        Map<String, String> details = new HashMap<>();
        for (String key : List.of("FragmentPath", "LoadState", "WorkingDirectory", "StandardOutput", "StandardError",
                "EnvironmentFiles", "User", "InvocationID")) {
            put(details, key, unit.get(key));
        }
        put(details, "TimerFragmentPath", timer.get("FragmentPath"));
        put(details, "Persistent", timer.get("Persistent"));
        put(details, "DropInPaths", timer.get("DropInPaths"));
        return new TimerTask(timer.get("Id"), timer.getOrDefault("Description", ""), timer.getOrDefault("Unit", ""), schedule,
                next, stamp(timer.get("LastTriggerUSec")), timer.getOrDefault("ActiveState", "").equals("active"),
                timer.getOrDefault("UnitFileState", ""), unit.getOrDefault("Result", ""),
                (int) whole(unit.getOrDefault("ExecMainStatus", "0"), 0), state.equals("activating")
                || state.equals("active") && unit.getOrDefault("SubState", "").equals("running"),
                stamp(unit.get("ExecMainExitTimestamp")), inner(unit.getOrDefault("ExecStart", ""), "argv\\[]"), details);
    }

    private static void put(Map<String, String> details, String key, String value) {
        if (value != null && !value.isBlank()) {
            details.put(key, value.strip());
        }
    }

    /** Everything this is found as, in order. */
    private static List<String> all(String text, String what) {
        return Pattern.compile(what).matcher(text).results().map(found -> found.group(1).strip()).toList();
    }

    private static String inner(String block, String key) {
        Matcher found = Pattern.compile(key + "=([^;}]+)").matcher(block);
        return found.find() ? found.group(1).strip() : "";
    }

    /** A time as systemctl prints it when asked in universal time; null for "n/a" or nothing. */
    private static Instant stamp(String text) {
        Matcher found = STAMP.matcher(text == null ? "" : text);
        return found.find() ? LocalDateTime.parse(found.group(1), STAMPED).toInstant(ZoneOffset.UTC) : null;
    }

    /** {@code 1d 2h 3min 4.5s}, in seconds. */
    private static long span(String text) {
        double seconds = 0;
        Matcher part = SPAN.matcher(text);
        while (part.find()) {
            seconds += decimal(part.group(1)) * switch (part.group(2)) {
                case "y" -> 31_557_600;
                case "month" -> 2_629_800;
                case "w" -> 604_800;
                case "d" -> 86_400;
                case "h" -> 3_600;
                case "min" -> 60;
                case "s" -> 1;
                default -> 0;
            };
        }
        return Math.round(seconds);
    }

    /** The blocks {@code systemctl show} prints, one map per unit, by Id, whatever the order of what it says. */
    static Map<String, Map<String, String>> shown(String output) {
        Map<String, Map<String, String>> units = new LinkedHashMap<>();
        for (String block : output.split("\\n\\s*\\n")) {
            Map<String, String> one = new LinkedHashMap<>();
            for (String line : block.split("\\R")) {
                int equals = line.indexOf('=');
                if (equals > 0) {
                    // Said as many times as a timer has hours.
                    one.merge(line.substring(0, equals), line.substring(equals + 1), (before, more) -> before + " " + more);
                }
            }
            if (one.containsKey("Id")) {
                units.put(one.get("Id"), one);
            }
        }
        return units;
    }

    // What is asked next

    /**
     * A question and what it is about, so its answer can be put back in its place.
     *
     * @param about a {@link Need#key} for something a line needs, the path of a script, the name of a file
     */
    private record Question(char sort, String about, String line) {
    }

    /**
     * The questions of one round trip, and what is sent for them.
     *
     * @param names the names in the journal whose runs are asked for
     * @param units the services, the same
     */
    public record Asked(List<?> questions, Set<String> names, Set<String> units, String command, String input) {
    }

    /** What to ask of the tasks once they are known, and of all the logs have. */
    public static Asked ask(TasksReport report) {
        return ask(report, new TaskHistory(), true);
    }

    /**
     * What to ask of the tasks once they are known.
     *
     * @param history what the logs have told already: only what is new is asked for
     * @param logs    false to leave the logs alone, for a line that is not written yet
     */
    static Asked ask(TasksReport report, TaskHistory history, boolean logs) {
        List<Question> questions = new ArrayList<>();
        Set<String> names = new java.util.TreeSet<>();
        Set<String> units = new java.util.TreeSet<>();
        for (Task task : Task.of(report)) {
            if (task.cron() != null) {
                Need.of(task.cron(), report.host()).forEach(need -> need(questions, need, report, task.user()));
                names.add(task.journal());
            } else if (task.timer().unit().matches("[A-Za-z0-9@._:\\\\-]{1,200}\\.service")) {
                units.add(task.timer().unit());
            }
            String script = task.doing().script();
            if (task.doing().reading() == Doing.Reading.WAITING) {
                add(questions, 'S', script, script, "-", "-");
            }
        }
        names.removeIf(name -> !KEPT.matcher(name).matches());
        return asked(questions, names, units, logs ? history.next(names, units) : "- - -");
    }

    /** What to ask once their scripts have been read: the programs these call, the files these write. */
    public static Asked askMore(TasksReport report) {
        List<Question> questions = new ArrayList<>();
        for (Task task : Task.of(report)) {
            if (task.cron() != null) {
                Need.inside(task.cron(), task.doing(), report).forEach(need -> need(questions, need, report, task.user()));
            }
            task.doing().patterns().forEach(pattern -> add(questions, 'A', pattern, pattern, "-", "-"));
        }
        return asked(questions, Set.of(), Set.of(), "- - -");
    }

    private static void need(List<Question> questions, Need need, TasksReport report, String user) {
        char sort = switch (need.sort()) {
            case USER -> 'U';
            case FOLDER -> 'D';
            case PROGRAM -> 'P';
            case FILE -> need.runs() ? 'F' : 'G';
        };
        add(questions, sort, need.key(), need.what(), need.path(), report.host().homes().getOrDefault(user, ""));
    }

    private static void add(List<Question> questions, char sort, String about, String what, String path, String home) {
        String line = String.join(String.valueOf(FIELD), String.valueOf(sort), path.isEmpty() ? "-" : path, what,
                home.isEmpty() ? "-" : home);
        if (questions.size() < 1_500 && PLAIN.matcher(what).matches() && PLAIN.matcher(path + home + "-").matches()
                && questions.stream().noneMatch(one -> one.line().equals(line))) {
            questions.add(new Question(sort, about, line));
        }
    }

    private static Asked asked(List<Question> questions, Set<String> names, Set<String> units, String logs) {
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            input.append(i).append(FIELD).append(questions.get(i).line()).append('\n');
        }
        String command = "set -- '" + (names.isEmpty() ? "-" : String.join(" ", names)) + "' '" + (units.isEmpty() ? "-"
                : String.join(" ", units)) + "' " + logs + "\n" + LOOK;
        return new Asked(questions, names, units, command, input.toString());
    }

    // What was answered

    /** The report with what {@code look.sh} printed. */
    public static TasksReport found(TasksReport report, Asked asked, String output) {
        return found(report, asked, sections(output));
    }

    static TasksReport found(TasksReport report, Asked asked, Map<String, String> parts) {
        Answers answers = answers(asked, parts);
        List<CronRun> runs = new ArrayList<>();
        Map<String, Instant> replaced = new HashMap<>();
        Instant from = null;
        for (String line : lines(parts, "log")) {
            String[] said = line.split("\t", 6);
            if (said[0].equals("C") && said.length == 6) {
                runs.add(new CronRun(said[4], said[5].strip(), second(said[1]), said[2].isEmpty() ? null : second(said[2]),
                        (int) whole(said[3], 0)));
            } else if (said[0].equals("R") && said.length > 2) {
                replaced.put(said[2], second(said[1]));
            } else if (said[0].equals("F") && said.length > 1) {
                from = second(said[1]);
            }
        }
        boolean closed = lines(parts, "log").contains("closed");
        if (runs.isEmpty()) {
            for (String line : lines(parts, "syslog")) {
                CronRun run = Syslog.run(line, report.now(), report.zone());
                if (run != null) {
                    runs.add(run);
                    closed = false;
                }
            }
            from = runs.stream().map(CronRun::at).min(Instant::compareTo).orElse(from);
        }
        runs.sort(Comparator.comparing(CronRun::at));

        List<String> at = lines(parts, "at");
        Instant looked = at.isEmpty() ? report.now() : second(at.get(0));
        Map<String, List<Run>> own = own(lines(parts, "own"));
        own.putAll(units(lines(parts, "units"), report));
        // Whose crontab was put in place when the log says so, when its file is closed to this account.
        List<CronSource> sources = report.sources().stream().map(source -> source.kind() == CronSource.Kind.USER
                && source.changed() == null && replaced.containsKey(source.name()) ? source.changed(replaced.get(source.name()))
                : source).toList();
        List<CronJob> cron = report.cron().stream().map(job -> job.in(sources)).toList();
        Findings findings = new Findings(true, closed, looked, from, runs, MOST, own, on(parts.getOrDefault("boots", ""), looked),
                alive(lines(parts, "alive"), looked), answers.sights(), answers.scripts(), Map.of());
        return new TasksReport(looked, report.zone(), report.login(), report.host(), sources, cron, report.timers(),
                report.folders(), findings, report.notes());
    }

    /** The same with what was asked about the scripts themselves. */
    public static TasksReport foundMore(TasksReport report, Asked asked, String output) {
        Answers answers = answers(asked, sections(output));
        return report.with(report.found().with(answers.sights(), answers.facts()));
    }

    private record Answers(Map<String, Findings.Sight> sights, Map<String, String> scripts, Map<String, Doing.Fact> facts) {
    }

    private static Answers answers(Asked asked, Map<String, String> parts) {
        Answers answers = new Answers(new HashMap<>(), new HashMap<>(), new HashMap<>());
        for (String line : parts.getOrDefault("answers", "").split("\n")) {
            String[] said = line.split(String.valueOf(FIELD), 3);
            int number = said.length < 3 ? -1 : (int) whole(said[0], -1);
            if (number < 0 || number >= asked.questions().size()) {
                continue;
            }
            Question question = (Question) asked.questions().get(number);
            switch (question.sort()) {
                case 'S' -> {
                    String text = said[1].equals("text") ? unpacked(said[2]) : null;
                    if (text != null) {
                        answers.scripts().put(question.about(), text);
                    }
                }
                case 'A' -> answers.facts().put(question.about(), fact(said[1], said[2]));
                default -> answers.sights().put(question.about(), new Findings.Sight(switch (said[1]) {
                    case "there" -> Findings.Sight.Found.THERE;
                    case "notexec" -> Findings.Sight.Found.NOT_EXECUTABLE;
                    case "windows" -> Findings.Sight.Found.WINDOWS;
                    case "noreader" -> Findings.Sight.Found.NO_READER;
                    case "missing" -> Findings.Sight.Found.MISSING;
                    default -> Findings.Sight.Found.UNKNOWN;
                }, question.sort() == 'P' ? said[2].replaceFirst("/[^/]*$", "") : said[2]));
            }
        }
        return answers;
    }

    private static Doing.Fact fact(String found, String said) {
        String[] parts = said.split(" ", 4);
        boolean there = parts.length == 4;
        Doing.Fact.Kind kind = found.equals("missing") ? Doing.Fact.Kind.MISSING : !there ? Doing.Fact.Kind.CLOSED
                : found.equals("folder") ? Doing.Fact.Kind.FOLDER : Doing.Fact.Kind.FILE;
        return there ? new Doing.Fact(kind, parts[3], whole(parts[0], 0), second(parts[1]), (int) whole(parts[2], 1))
                : new Doing.Fact(kind, "", 0, null, 0);
    }

    private static String unpacked(String packed) {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(Base64.getMimeDecoder().decode(packed)))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    private static List<Findings.Alive> alive(List<String> lines, Instant looked) {
        List<Findings.Alive> alive = new ArrayList<>();
        for (String line : lines) {
            // pid, its parent, its group, whose it is, for how many seconds, and its words as they are.
            String[] said = line.strip().split("\\s+", 6);
            if (said.length == 6) {
                alive.add(new Findings.Alive((int) whole(said[0], 0), (int) whole(said[2], 0), said[3],
                        looked.minusSeconds(whole(said[4], 0)), said[5]));
            }
        }
        return alive;
    }

    /**
     * When the machine was on, oldest first, as the journal keeps it: in JSON, or on lines before systemd 253. It has
     * been on since the last start: somebody answers.
     */
    private static List<Findings.On> on(String boots, Instant looked) {
        List<Findings.On> found = new ArrayList<>();
        Matcher json = BOOT.matcher(boots);
        while (json.find()) {
            found.add(new Findings.On(micro(json.group(1)), micro(json.group(2))));
        }
        if (found.isEmpty()) {
            for (String line : boots.split("\\R")) {
                List<Instant> both = STAMP.matcher(line).results().map(at -> stamp(at.group())).toList();
                if (both.size() == 2) {
                    found.add(new Findings.On(both.get(0), both.get(1)));
                }
            }
        }
        if (!found.isEmpty() && found.get(found.size() - 1).to().isBefore(looked)) {
            found.set(found.size() - 1, new Findings.On(found.get(found.size() - 1).from(), looked));
        }
        return found;
    }

    /** The runs whose output was kept, by the name they have: {@code K name time stream start}, newest first. */
    private static Map<String, List<Run>> own(List<String> lines) {
        Map<String, Map<String, Run>> runs = new LinkedHashMap<>();
        Map<String, String> last = new HashMap<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            String[] said = lines.get(i).split("\t", 5);
            if (said[0].equals("L") && said.length > 2) {
                last.put(said[1], lines.get(i).split("\t", 3)[2]);
            }
            if (!said[0].equals("K") || said.length < 5) {
                continue;
            }
            Instant at = micro(said[2]);
            Map<String, Run> one = runs.computeIfAbsent(said[1], key -> new LinkedHashMap<>());
            if (said[4].equals("start")) {
                one.put(said[3], new Run(at, null, Run.Result.RUNNING, -1, "", "", said[3]));
            } else if (one.containsKey(said[3])) {
                int code = (int) whole(said[4].replaceFirst("^exit ", ""), -1);
                one.put(said[3], new Run(one.get(said[3]).at(), at, code == 0 ? Run.Result.OK : code == Kept.STOPPED
                        ? Run.Result.STOPPED : Run.Result.FAILED, code, "", "", said[3]));
            }
        }
        Map<String, List<Run>> own = new HashMap<>();
        runs.forEach((name, all) -> own.put(name, because(new ArrayList<>(all.values()), last.get(name))));
        return own;
    }

    /** The last run with the last thing it wrote, when it went wrong. */
    private static List<Run> because(List<Run> runs, String words) {
        Run run = runs.isEmpty() ? null : runs.get(runs.size() - 1);
        if (run != null && words != null && run.result() == Run.Result.FAILED) {
            runs.set(runs.size() - 1, new Run(run.at(), run.end(), run.result(), run.code(), run.how(), words, run.log()));
        }
        return runs;
    }

    /** The runs of the services the timers start, by the key of the timer. */
    private static Map<String, List<Run>> units(List<String> lines, TasksReport report) {
        Map<String, Map<String, List<String[]>>> units = new HashMap<>();
        Map<String, String> last = new HashMap<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            String[] said = lines.get(i).split("\t", -1);
            if (said[0].equals("L") && said.length > 2) {
                last.put(said[1], lines.get(i).split("\t", 3)[2]);
            } else if (said[0].equals("T") && said.length > 4) {
                // What it had nothing to say of is not there.
                said = java.util.Arrays.stream(java.util.Arrays.copyOf(said, 8)).map(one -> one == null ? "" : one)
                        .toArray(String[]::new);
                units.computeIfAbsent(said[1], key -> new LinkedHashMap<>()).computeIfAbsent(said[3], key -> new ArrayList<>())
                        .add(said);
            }
        }
        Map<String, List<Run>> found = new HashMap<>();
        for (TimerTask timer : report.timers()) {
            Map<String, List<String[]>> runs = units.get(timer.unit());
            if (runs != null) {
                List<Run> all = new ArrayList<>();
                runs.forEach((id, said) -> all.add(run(id, said, timer)));
                all.sort(Comparator.comparing(Run::at));
                found.put(timer.key(), because(all, last.get(timer.unit())));
            }
        }
        return found;
    }

    /** One run of a service, from what systemd said of it, in order. */
    private static Run run(String id, List<String[]> said, TimerTask timer) {
        Instant at = micro(said.get(0)[2]);
        boolean oneshot = said.stream().anyMatch(line -> line[4].equals(STARTING));
        Instant end = null;
        Run.Result result = null;
        int code = -1;
        String how = "";
        boolean stopped = false;
        for (String[] line : said) {
            switch (line[4]) {
                case EXITED -> code = (int) whole(line[6], -1);
                case FAILED -> {
                    result = Run.Result.FAILED;
                    how = line[7];
                    end = micro(line[2]);
                }
                case GONE -> {
                    result = result == null ? Run.Result.OK : result;
                    end = micro(line[2]);
                }
                case STARTED -> {
                    // For what runs once and ends, "started" is said when it has ended.
                    if (oneshot && end == null) {
                        result = Run.Result.OK;
                        end = micro(line[2]);
                    }
                }
                case STOPPED -> {
                    stopped = true;
                    end = end == null ? micro(line[2]) : end;
                }
                default -> {
                }
            }
        }
        if (stopped) {
            return new Run(at, end, Run.Result.STOPPED, Kept.STOPPED, "", "", id);
        }
        if (result == null) {
            boolean now = timer.running() && id.equals(timer.details().getOrDefault("InvocationID", ""));
            result = now ? Run.Result.RUNNING : Run.Result.CUT;
        }
        return new Run(at, end, result, result == Run.Result.OK ? 0 : code, how, "", id);
    }

    // Pieces

    /** What each {@code @@name} introduces. */
    static Map<String, String> sections(String output) {
        Map<String, StringBuilder> found = new LinkedHashMap<>();
        StringBuilder current = null;
        for (String line : (output == null ? "" : output).split("\n", -1)) {
            Matcher marker = MARKER.matcher(line);
            if (marker.matches()) {
                current = found.computeIfAbsent(marker.group(1), key -> new StringBuilder());
            } else if (current != null) {
                current.append(line).append('\n');
            }
        }
        Map<String, String> sections = new HashMap<>();
        found.forEach((name, text) -> sections.put(name, text.toString()));
        return sections;
    }

    private static List<String> lines(Map<String, String> parts, String name) {
        return parts.getOrDefault(name, "").lines().map(line -> line.replaceAll("\\s+$", "")).filter(line -> !line.isBlank())
                .toList();
    }

    /** The files of a section, each introduced by {@code @@@ name}, in order. */
    private static List<String[]> named(String section) {
        List<String[]> files = new ArrayList<>();
        for (String line : section.split("\n", -1)) {
            if (line.startsWith("@@@ ")) {
                files.add(new String[]{line.substring(4).strip(), ""});
            } else if (!files.isEmpty()) {
                String[] file = files.get(files.size() - 1);
                file[1] += line + "\n";
            }
        }
        return files;
    }

    private static Instant second(String text) {
        return Instant.ofEpochSecond(whole(text, 0));
    }

    private static Instant micro(String text) {
        return Instant.ofEpochMilli(whole(text, 0) / 1_000);
    }

    private static long whole(String text, long otherwise) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    private static double decimal(String text) {
        try {
            return Double.parseDouble(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
