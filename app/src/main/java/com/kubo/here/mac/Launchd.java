package com.kubo.here.mac;

import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.system.Clock;
import com.kubo.here.system.Unit;
import com.kubo.here.system.Units;
import com.kubo.model.tasks.CronSchedule;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What launchd runs behind on this Mac, and what it does at given hours. */
final class Launchd extends Units {

    private static final Pattern RUNS = Pattern.compile("^\\s*(\\d+)\\s+(\\S+)\\s+(\\S.*?)\\s*$");
    private static final Pattern SWITCHED = Pattern.compile("^\\s*\"(.+)\" => (true|false|disabled|enabled)\\s*$");
    private static final String[] DAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    /**
     * Something launchd keeps.
     *
     * @param domain who it is run for: {@code system}, or the session of an account
     * @param file   where it is written, or null for what no file says
     * @param held   true when launchd took it in
     * @param left   what it left when it ended, or null when it never did
     */
    record Job(String label, String domain, Path file, Map<String, Object> says, boolean held, boolean off, long pid, Integer left) {

        String target() {
            return domain + "/" + label;
        }

        /** True for what runs as long as this Mac does. */
        boolean kept() {
            Object alive = says.get("KeepAlive");
            return Plist.yes(alive) || alive instanceof Map<?, ?>;
        }

        boolean starts() {
            return kept() || Plist.yes(says.get("RunAtLoad"));
        }

        boolean timed() {
            return says.containsKey("StartCalendarInterval") || Plist.whole(says.get("StartInterval")) > 0;
        }

        /** What stopped by a signal was told to: that is no fall. */
        boolean failed() {
            return pid == 0 && held && !off && left != null && left > 0 && (starts() || timed());
        }

        String unit() {
            return Bytes.in(label.replace(' ', '_'));
        }

        List<String> words() {
            List<String> all = new ArrayList<>();
            Plist.list(says.get("ProgramArguments")).forEach(one -> all.add(Bytes.in(Plist.word(one))));
            return all;
        }

        /** Its program, as a script names it. */
        String program() {
            String said = Plist.word(says.get("Program"));
            return !said.isEmpty() ? Bytes.in(said) : words().isEmpty() ? "" : words().get(0);
        }
    }

    private final Mac mac;
    private final Kept<Map<String, Job>> all = new Kept<>(Duration.ofMillis(2500), this::read);
    private final Kept<List<Object[]>> written = new Kept<>(Duration.ofSeconds(30), this::files);

    Launchd(Mac mac) {
        super(mac);
        this.mac = mac;
    }

    void forget() {
        all.forget();
        written.forget();
    }

    private String mine() throws IOException, InterruptedException {
        return "gui/" + mac.owner();
    }

    /** Those that are written down: for the whole Mac, then for whoever sits at it. */
    private List<Object[]> files() throws IOException, InterruptedException {
        List<Object[]> found = new ArrayList<>();
        Path home = Path.of(mac.home());
        for (Path folder : List.of(Path.of("/Library/LaunchDaemons"), Path.of("/System/Library/LaunchDaemons"), home.resolve("Library/LaunchAgents"),
                Path.of("/Library/LaunchAgents"))) {
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.plist")) {
                for (Path file : files) {
                    try {
                        Map<String, Object> says = Plist.map(Files.readAllBytes(file));
                        if (!Plist.word(says.get("Label")).isEmpty()) {
                            found.add(new Object[]{folder.endsWith("LaunchDaemons") ? "system" : mine(), file, says});
                        }
                    } catch (IOException unread) {
                        // One this account may not read, or that is written wrongly.
                    }
                }
            } catch (IOException shut) {
                // Not every Mac has them all.
            }
        }
        return found;
    }

    private Map<String, Job> read() throws IOException, InterruptedException {
        Map<String, Job> jobs = new LinkedHashMap<>();
        for (String domain : List.of("system", mine())) {
            Map<String, String[]> held = new LinkedHashMap<>();
            Set<String> off = new HashSet<>();
            told(mac.say("launchctl", "print", domain), held, off);
            for (Object[] file : written.get()) {
                if (!file[0].equals(domain)) {
                    continue;
                }
                Map<String, Object> says = Plist.map(file[2]);
                String label = Plist.word(says.get("Label"));
                String[] now = held.remove(label);
                put(jobs, new Job(label, domain, (Path) file[1], says, now != null, off.contains(label), now == null ? 0 : Mac.whole(now[0]), left(now)));
            }
            if (domain.equals("system")) {
                held.forEach((label, now) -> put(jobs, new Job(label, domain, null, Map.of(), true, off.contains(label), Mac.whole(now[0]), left(now))));
            }
        }
        return jobs;
    }

    private static void put(Map<String, Job> jobs, Job job) {
        jobs.putIfAbsent(job.unit().toLowerCase(Locale.ROOT), job);
    }

    private static Integer left(String[] now) {
        try {
            return now == null ? null : Integer.valueOf(now[1]);
        } catch (NumberFormatException never) {
            return null;
        }
    }

    /** Reads what {@code launchctl print} says of a domain: what it holds, and what was switched off. */
    static void told(String said, Map<String, String[]> held, Set<String> off) {
        String part = "";
        for (String line : said.split("\n")) {
            if (line.endsWith("= {")) {
                part = line.substring(0, line.length() - 3).strip();
            } else if (line.strip().equals("}")) {
                part = "";
            } else if (part.equals("services")) {
                Matcher one = RUNS.matcher(line);
                if (one.matches()) {
                    held.put(one.group(3), new String[]{one.group(1), one.group(2)});
                }
            } else if (part.equals("disabled services")) {
                Matcher one = SWITCHED.matcher(line);
                if (one.matches() && (one.group(2).equals("true") || one.group(2).equals("disabled"))) {
                    off.add(one.group(1));
                }
            }
        }
    }

    Job of(String unit) throws IOException, InterruptedException {
        return all.get().get(unit.replaceFirst("\\.(service|timer)$", "").toLowerCase(Locale.ROOT));
    }

    // As units

    /** The service a process is, by its number. */
    Map<Long, String> byProcess() throws IOException, InterruptedException {
        Map<Long, String> found = new LinkedHashMap<>();
        for (Job job : all.get().values()) {
            if (job.pid() > 0) {
                found.put(job.pid(), job.unit() + ".service");
            }
        }
        return found;
    }

    @Override
    protected Collection<Unit> units() throws IOException, InterruptedException {
        List<Unit> units = new ArrayList<>();
        for (Job job : all.get().values()) {
            if (!job.timed()) {
                units.add(unit(job));
            }
        }
        return units;
    }

    @Override
    protected Unit unit(String name) throws IOException, InterruptedException {
        Job job = name.endsWith(".timer") ? null : of(name);
        return job == null || job.timed() ? null : unit(job);
    }

    private Unit unit(Job job) {
        String active = job.pid() > 0 ? "active" : job.failed() ? "failed" : "inactive";
        // Most of those of Apple are started by what needs them: they need nobody to come back.
        String enabled = job.off() ? "disabled" : job.starts() ? "enabled" : "static";
        String who = Plist.word(job.says().get("UserName"));
        List<String> words = job.words();
        return new Unit(job.unit() + ".service", job.unit(), active, job.pid() > 0 ? "running" : job.failed() ? "failed" : "dead", enabled, job.starts() && !job.off(),
                !job.kept() && job.starts(), job.kept() ? "always" : "no", job.failed(), job.failed() ? job.left() : 0, job.pid(), job.pid() > 0, job.program(),
                String.join(" ", (words.isEmpty() && !job.program().isEmpty() ? List.of(job.program()) : words).stream().map(Clock::quoted).toList()),
                who.isEmpty() ? job.domain().equals("system") ? "root" : mac.name() : Bytes.in(who), List.of());
    }

    @Override
    protected List<Clock> clocks() throws IOException, InterruptedException {
        return all.get().values().stream().filter(Job::timed).map(this::clock).toList();
    }

    @Override
    protected Clock clock(String unit) throws IOException, InterruptedException {
        Job job = of(unit);
        return job == null || !job.timed() ? null : clock(job);
    }

    private Clock clock(Job job) {
        List<String> rules = new ArrayList<>();
        long next = 0;
        long every = Plist.whole(job.says().get("StartInterval"));
        if (every > 0) {
            rules.add("OnUnitActiveUSec=" + span(every));
        }
        Object when = job.says().get("StartCalendarInterval");
        for (Object one : when instanceof List<?> many ? many : when == null ? List.of() : List.of(when)) {
            Map<String, Object> moment = Plist.map(one);
            rules.add(calendar(moment));
            Instant then = next(moment);
            next = then == null ? next : next == 0 ? then.getEpochSecond() : Math.min(next, then.getEpochSecond());
        }
        List<String> words = job.words();
        String file = job.file() == null ? "" : Bytes.in(job.file().toString().replaceFirst("\\.plist$", ""));
        return new Clock(job.unit(), job.unit(), job.held() && !job.off(), job.pid() > 0, 0, job.left(), next, rules, job.program(),
                String.join(" ", (words.isEmpty() ? words : words.subList(1, words.size())).stream().map(Clock::quoted).toList()),
                Bytes.in(Plist.word(job.says().get("WorkingDirectory"))), Bytes.in(Plist.word(job.says().get("UserName"))), file);
    }

    private static String span(long seconds) {
        return seconds % 86_400 == 0 ? seconds / 86_400 + "d" : seconds % 3600 == 0 ? seconds / 3600 + "h" : seconds % 60 == 0 ? seconds / 60 + "min" : seconds + "s";
    }

    private static String part(Map<String, Object> moment, String key) {
        return moment.get(key) instanceof Number number ? String.format("%02d", number.longValue()) : "*";
    }

    /** A moment of launchd in the words of systemd: what it does not say is any. */
    static String calendar(Map<String, Object> moment) {
        String day = moment.get("Weekday") instanceof Number number ? DAYS[(int) (number.longValue() % 7 + 7) % 7] + " " : "";
        return day + "*-" + part(moment, "Month") + "-" + part(moment, "Day") + " " + part(moment, "Hour") + ":" + part(moment, "Minute") + ":00";
    }

    /** launchd counts as cron does, down to a day of the month and one of the week that are either. */
    private static Instant next(Map<String, Object> moment) {
        List<String> fields = new ArrayList<>();
        for (String key : List.of("Minute", "Hour", "Day", "Month", "Weekday")) {
            fields.add(moment.get(key) instanceof Number number ? Long.toString(number.longValue()) : "*");
        }
        try {
            return CronSchedule.parse(String.join(" ", fields)).next(Instant.now(), ZoneId.systemDefault());
        } catch (RuntimeException odd) {
            return null;
        }
    }

    // What it is told to do

    @Override
    protected String act(String verb, String unit, boolean now) throws IOException, InterruptedException {
        Job job = of(unit);
        try {
            boolean timer = unit.endsWith(".timer");
            return switch (verb) {
                case "start" -> timer ? take(job) : start(job, false);
                case "restart", "reload-or-restart" -> timer ? take(job) : start(job, true);
                case "try-restart" -> job.pid() > 0 ? start(job, true) : "";
                case "stop" -> timer ? drop(job) : job.kept() ? drop(job) : job.pid() > 0 ? tell("kill", "SIGTERM", job.target()) : "";
                case "reload" -> tell("kill", "SIGHUP", job.target());
                case "enable" -> {
                    String why = tell("enable", job.target());
                    yield why.isEmpty() && now ? timer ? take(job) : start(job, false) : why;
                }
                case "disable" -> {
                    String why = tell("disable", job.target());
                    yield why.isEmpty() && now ? drop(job) : why;
                }
                default -> "not something macOS does";
            };
        } finally {
            mac.changed();
        }
    }

    private String take(Job job) throws IOException, InterruptedException {
        if (job.held()) {
            return "";
        }
        if (job.file() == null) {
            return "nothing says how it is started";
        }
        // One that is switched off is not taken in.
        String why = job.off() ? tell("enable", job.target()) : "";
        return why.isEmpty() ? tell("bootstrap", job.domain(), job.file().toString()) : why;
    }

    private String start(Job job, boolean again) throws IOException, InterruptedException {
        String why = take(job);
        return !why.isEmpty() ? why : again ? tell("kickstart", "-k", job.target()) : tell("kickstart", job.target());
    }

    private String drop(Job job) throws IOException, InterruptedException {
        return job.held() ? tell("bootout", job.target()) : "";
    }

    private String tell(String... words) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("launchctl"));
        command.addAll(List.of(words));
        return mac.tell(command.toArray(String[]::new));
    }

    @Override
    protected String leave(boolean again) throws IOException, InterruptedException {
        return mac.tell("shutdown", again ? "-r" : "-h", "now");
    }
}
