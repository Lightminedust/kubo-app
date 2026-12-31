package com.kubo.here.windows;

import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.system.Clock;
import com.kubo.model.tasks.CronSchedule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Windows does at given hours. Its own tasks are told as timers; those somebody writes in Kubo are lines of a crontab,
 * kept in a file of this account and given to Windows to run.
 */
final class Jobs {

    private static final String[] DAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    private static final String[] DAY_NAMES = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
    private static final String[] MONTH_NAMES = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
            "November", "December"};
    /** What the last run left, when it is no exit code of its program. */
    private static final long RUNNING = 0x41301;
    private static final long NEVER_RAN = 0x41303;
    /** As many moments as Windows takes for one task. */
    private static final int MOST = 48;
    private static final Pattern LINE = Pattern.compile("^\\s*(@\\w+|(?:\\S+\\s+){4}\\S+)\\s+(.*)$");
    private static final Pattern SETTING = Pattern.compile("^\\s*[A-Za-z_][A-Za-z0-9_]*\\s*=.*$");

    /**
     * @param unit  what a script calls it, without what kind of unit it is
     * @param state 0 unknown, 1 switched off, 2 waiting its turn, 3 ready, 4 running
     */
    record Job(String unit, String path, boolean on, int state, long last, long result, long next, List<String> when, String program, String given,
               String folder, String as, boolean high, String says) {

        boolean running() {
            return state == 4 || result == RUNNING;
        }

        boolean ran() {
            return last > 0 && result != NEVER_RAN;
        }

        boolean windows() {
            return path.startsWith("\\Microsoft\\");
        }
    }

    private final Windows windows;
    private final Kept<Map<String, Job>> all;

    Jobs(Windows windows) {
        this.windows = windows;
        this.all = new Kept<>(Duration.ofSeconds(8), this::read);
    }

    void forget() {
        all.forget();
    }

    private Map<String, Job> read() throws IOException, InterruptedException {
        Map<String, Job> units = new LinkedHashMap<>();
        for (String line : windows.power().lines("jobs")) {
            String[] f = line.split("\t", -1);
            // Those that Kubo runs for a line of the crontab are told by that line.
            if (f.length < 15 || f[1].startsWith("\\Kubo\\kubo-")) {
                continue;
            }
            if (f[1].startsWith("\\Kubo\\close-")) {
                // It closes a port at its hour, and comes back only for a computer that was off then.
                f[7] = f[7].replace("|PT1M|", "||");
            }
            String name = java.text.Normalizer.normalize(f[1].substring(f[1].lastIndexOf('\\') + 1), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                    .replaceAll("[^A-Za-z0-9@._:-]+", "_").replaceAll("^_+(?=.)|_+$", "");
            String cut = name.length() > 120 ? name.substring(0, 120) : name;
            String unit = cut;
            for (int i = 2; units.containsKey(unit.toLowerCase(Locale.ROOT)); i++) {
                unit = cut + "-" + i;
            }
            units.put(unit.toLowerCase(Locale.ROOT), new Job(unit, f[1], f[2].equals("1"), (int) Windows.whole(f[3]), Windows.whole(f[4]),
                    Windows.whole(f[5]) & 0xffffffffL, Windows.whole(f[6]), f[7].isEmpty() ? List.of() : List.of(f[7].split(";")), Bytes.in(f[8]), Bytes.in(f[9]),
                    Bytes.in(f[10]), Bytes.in(f[11]), f[12].equals("1"), Bytes.in(f[13].startsWith("$(") ? "" : f[13])));
        }
        return units;
    }

    /** The one a unit stands for, or null: a timer, or what it starts. */
    Job of(String unit) throws IOException, InterruptedException {
        String bare = unit.replaceFirst("\\.(timer|service)$", "");
        if (!unit.endsWith(".timer") && windows.services().named(unit) != null) {
            return null;
        }
        return all.get().get(bare.toLowerCase(Locale.ROOT));
    }

    List<Job> timers() throws IOException, InterruptedException {
        return List.copyOf(all.get().values());
    }

    // As units

    static Clock clock(Job job) {
        String program = job.program().replace("\"", "");
        return new Clock(job.unit(), job.says().isEmpty() ? Bytes.in(job.path().substring(job.path().lastIndexOf('\\') + 1)) : job.says(), job.on(), job.running(),
                job.ran() ? job.last() : 0, job.ran() ? (int) job.result() : null, job.next(), job.when().stream().map(Jobs::rule).toList(),
                program.isEmpty() ? "" : Services.file(program), job.given(), job.folder(), job.as().substring(job.as().lastIndexOf('\\') + 1),
                (job.windows() ? "/usr/lib/systemd/system/" : "/etc/systemd/system/") + job.unit());
    }

    /** What sets a task off, in the words of systemd: a calendar, or a rule that begins with On. */
    static String rule(String trigger) {
        String[] f = trigger.split("\\|", -1);
        String hour = "00:00:00";
        LocalDateTime first = null;
        try {
            first = f[1].isEmpty() ? null : f[1].matches(".*(Z|[+-]\\d\\d:\\d\\d)$")
                    ? OffsetDateTime.parse(f[1]).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() : LocalDateTime.parse(f[1]);
            hour = first == null ? hour : String.format("%02d:%02d:%02d", first.getHour(), first.getMinute(), first.getSecond());
        } catch (java.time.DateTimeException odd) {
            // Written by hand, and not as Windows writes them.
        }
        if (!f[2].isEmpty() && !f[0].equals("8") && !f[0].equals("9")) {
            return "OnUnitActiveUSec=" + span(f[2]);
        }
        int days = (int) Windows.whole(f[5]);
        return switch (f[0]) {
            case "1" -> first == null ? "" : first.toLocalDate() + " " + hour;
            case "2" -> Windows.whole(f[3]) > 1 ? "OnUnitActiveUSec=" + f[3] + "d" : "*-*-* " + hour;
            case "3" -> Windows.whole(f[4]) > 1 ? "OnUnitActiveUSec=" + f[4] + "w" : week(days) + " *-*-* " + hour;
            case "4" -> "*-" + numbers(Windows.whole(f[7]), 12) + "-" + (f[9].equals("True") && Windows.whole(f[6]) == 0 ? "28" : numbers(Windows.whole(f[6]), 31))
                    + " " + hour;
            case "5" -> {
                int week = Integer.numberOfTrailingZeros((int) Windows.whole(f[8]) | 32);
                yield week(days) + " *-*-" + String.format("%02d..%02d", 1 + 7 * Math.min(week, 4), week >= 4 ? 31 : 7 + 7 * week) + " " + hour;
            }
            case "8" -> "OnBootUSec=0";
            case "9" -> "OnStartupUSec=0";
            default -> "";
        };
    }

    private static String week(int mask) {
        List<String> all = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            if ((mask & 1 << i % 7) != 0) {
                all.add(DAYS[i % 7]);
            }
        }
        return String.join(",", all);
    }

    private static String numbers(long mask, int most) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < most; i++) {
            if ((mask & 1L << i) != 0) {
                all.add(String.format("%02d", i + 1));
            }
        }
        return all.isEmpty() || all.size() == most ? "*" : String.join(",", all);
    }

    /** {@code PT1H30M} as {@code 1h 30min}. */
    private static String span(String said) {
        Matcher part = Pattern.compile("(\\d+)([DHMS])").matcher(said);
        List<String> all = new ArrayList<>();
        while (part.find()) {
            all.add(part.group(1) + switch (part.group(2)) {
                case "D" -> "d";
                case "H" -> "h";
                case "M" -> "min";
                default -> "s";
            });
        }
        return all.isEmpty() ? "1d" : String.join(" ", all);
    }

    /** True when it was told; false when what is asked is nothing Windows does with a task. */
    boolean act(String verb, Job job, boolean timer, boolean now) throws IOException, InterruptedException {
        String does = switch (verb) {
            case "start", "restart" -> timer ? "enable" : "start";
            case "stop" -> timer ? "disable" : "stop";
            case "enable" -> "enable";
            case "disable", "mask" -> "disable";
            default -> "";
        };
        if (does.isEmpty()) {
            return false;
        }
        windows.power().read("job-do", does, job.path());
        return true;
    }

    // As a crontab

    private static Path kept() {
        return Path.of(System.getProperty("user.home"), ".kubo", "crontab");
    }

    int crontab(Call call) throws IOException, InterruptedException {
        List<String> words = new ArrayList<>(call.args());
        int who = words.indexOf("-u");
        if (who >= 0 && who + 1 < words.size()) {
            if (!words.get(who + 1).equals(Bytes.in(com.kubo.here.Here.account()))) {
                return call.fail("must be privileged to use -u");
            }
            words.remove(who);
            words.remove(who);
        }
        Path file = kept();
        if (words.contains("-l")) {
            if (!Files.exists(file) || Files.size(file) == 0) {
                call.complain("no crontab for " + Bytes.in(com.kubo.here.Here.account()));
                return 1;
            }
            call.say(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1));
            return 0;
        }
        byte[] text = words.contains("-r") ? new byte[0] : words.isEmpty() || words.get(0).equals("-") ? call.in().readAllBytes() : call.all(words.get(0));
        Map<String, String> tasks = new LinkedHashMap<>();
        try {
            for (Entry one : entries(new String(text, StandardCharsets.UTF_8))) {
                try {
                    tasks.put("kubo-" + String.format("%08x", (one.hours() + one.command()).hashCode()) + (tasks.size() + 1), task(one));
                } catch (IllegalArgumentException wrong) {
                    throw new IllegalArgumentException("\"-\":" + one.number() + ": " + wrong.getMessage());
                }
            }
        } catch (IllegalArgumentException wrong) {
            return call.fail(wrong.getMessage() + "\nerrors in crontab file, can't install.");
        }
        List<String> given = new ArrayList<>(List.of("write"));
        tasks.forEach((name, made) -> {
            given.add(name);
            given.add(made);
        });
        try {
            windows.power().read("job-do", given.toArray(String[]::new));
        } catch (Power.Refused refused) {
            return Windows.refused(call, refused.getMessage());
        } finally {
            forget();
        }
        Files.createDirectories(file.getParent());
        Path beside = file.resolveSibling("crontab.new");
        Files.write(beside, text);
        Files.move(beside, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return 0;
    }

    /** One line of a crontab that runs something, with what the lines above it set. */
    record Entry(int number, CronSchedule when, String hours, String command, String line, Map<String, String> sets) {

        /** What it runs, without what a crontab needs around it: its first percent sign ends it, unless one is written before it. */
        String bare() {
            com.kubo.model.tasks.Kept kept = com.kubo.model.tasks.Kept.read(command);
            return (kept == null ? command : kept.command()).split("(?<!\\\\)%", 2)[0].replace("\\%", "%");
        }
    }

    /** @throws IllegalArgumentException saying which line is wrong, and why */
    static List<Entry> entries(String text) {
        List<Entry> all = new ArrayList<>();
        Map<String, String> sets = new LinkedHashMap<>();
        int number = 0;
        for (String line : text.lines().toList()) {
            number++;
            if (line.isBlank() || line.strip().startsWith("#")) {
                continue;
            }
            if (SETTING.matcher(line).matches()) {
                int equal = line.indexOf('=');
                sets.put(line.substring(0, equal).strip(), line.substring(equal + 1).strip().replaceAll("^([\"'])(.*)\\1$", "$2"));
                continue;
            }
            Matcher part = LINE.matcher(line);
            if (!part.matches()) {
                throw new IllegalArgumentException("\"-\":" + number + ": bad minute");
            }
            try {
                all.add(new Entry(number, CronSchedule.parse(part.group(1)), part.group(1), part.group(2), line, new LinkedHashMap<>(sets)));
            } catch (IllegalArgumentException wrong) {
                throw new IllegalArgumentException("\"-\":" + number + ": " + wrong.getMessage());
            }
        }
        return all;
    }

    /** One line of a crontab as Windows keeps a task. */
    static String task(Entry one) {
        CronSchedule when = one.when();
        StringBuilder all = new StringBuilder("<Task version=\"1.2\" xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\"><RegistrationInfo><Description>")
                .append(xml(one.line().strip())).append("</Description></RegistrationInfo><Triggers>");
        if (when.atReboot()) {
            all.append("<LogonTrigger><UserId>").append(xml(System.getenv("USERDOMAIN") + "\\" + System.getProperty("user.name"))).append("</UserId></LogonTrigger>");
        } else {
            triggers(when, all);
        }
        com.kubo.model.tasks.Kept kept = com.kubo.model.tasks.Kept.read(one.command());
        String script = kept != null ? Runs.script(kept.name(), one.bare(), one.sets()) : Runs.sets(one.sets()) + Runs.asWindows(one.bare());
        return all.append("</Triggers><Settings><MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>")
                .append("<StopIfGoingOnBatteries>false</StopIfGoingOnBatteries><ExecutionTimeLimit>PT0S</ExecutionTimeLimit><Hidden>false</Hidden></Settings>")
                // A console of its own would show up on the screen each time.
                .append("<Actions><Exec><Command>conhost.exe</Command><Arguments>")
                .append(Runs.hidden(script)).append("</Arguments><WorkingDirectory>").append(xml(System.getProperty("user.home"))).append("</WorkingDirectory></Exec></Actions></Task>")
                .toString();
    }

    private static void triggers(CronSchedule when, StringBuilder all) {
        String every = null;
        int first = when.hours().nextSetBit(0) * 60 + when.minutes().nextSetBit(0);
        int step = step(when);
        List<Integer> moments = new ArrayList<>();
        if (step > 0) {
            every = "<Repetition><Interval>PT" + (step % 60 == 0 ? step / 60 + "H" : step + "M") + "</Interval><Duration>P1D</Duration></Repetition>";
            moments.add(first);
        } else {
            when.hours().stream().forEach(hour -> when.minutes().stream().forEach(minute -> moments.add(hour * 60 + minute)));
        }
        List<String> days = new ArrayList<>();
        boolean months = when.months() != null && when.months().cardinality() < 12;
        if (every(when) && !months) {
            days.add("<ScheduleByDay><DaysInterval>1</DaysInterval></ScheduleByDay>");
        }
        if (days.isEmpty() && (when.days() != null || when.weekdays() == null)) {
            StringBuilder one = new StringBuilder("<ScheduleByMonth><DaysOfMonth>");
            all(when.days(), 1, 31).stream().forEach(day -> one.append("<Day>").append(day).append("</Day>"));
            one.append("</DaysOfMonth>").append(months(when.months())).append("</ScheduleByMonth>");
            days.add(one.toString());
        }
        if (when.weekdays() != null) {
            StringBuilder names = new StringBuilder("<DaysOfWeek>");
            when.weekdays().stream().forEach(day -> names.append('<').append(DAY_NAMES[day]).append("/>"));
            names.append("</DaysOfWeek>");
            days.add(!months ? "<ScheduleByWeek><WeeksInterval>1</WeeksInterval>" + names + "</ScheduleByWeek>"
                    : "<ScheduleByMonthDayOfWeek><Weeks><Week>1</Week><Week>2</Week><Week>3</Week><Week>4</Week><Week>Last</Week></Weeks>" + names
                    + months(when.months()) + "</ScheduleByMonthDayOfWeek>");
        }
        if (moments.size() * days.size() > MOST) {
            throw new IllegalArgumentException("Windows takes " + MOST + " moments at most for one task, and these are " + moments.size() * days.size());
        }
        for (String day : days) {
            for (int moment : moments) {
                all.append("<CalendarTrigger>").append(every == null ? "" : every).append("<StartBoundary>").append(LocalDate.now())
                        .append(String.format("T%02d:%02d:00", moment / 60, moment % 60)).append("</StartBoundary>").append(day).append("</CalendarTrigger>");
            }
        }
    }

    /** The numbers of a field, all of them when it says any. */
    private static BitSet all(BitSet set, int first, int last) {
        if (set != null) {
            return set;
        }
        BitSet whole = new BitSet();
        whole.set(first, last + 1);
        return whole;
    }

    private static boolean every(CronSchedule when) {
        return when.days() == null && when.weekdays() == null;
    }

    private static String months(BitSet months) {
        StringBuilder all = new StringBuilder("<Months>");
        all(months, 1, 12).stream().forEach(month -> all.append('<').append(MONTH_NAMES[month - 1]).append("/>"));
        return all.append("</Months>").toString();
    }

    /** How many minutes there are between its moments when it is the same all day and all night, else 0. */
    private static int step(CronSchedule when) {
        int first = -1;
        int before = -1;
        int step = 0;
        for (int at = 0; at < 1440; at++) {
            if (when.hours().get(at / 60) && when.minutes().get(at % 60)) {
                if (before >= 0) {
                    if (step != 0 && at - before != step) {
                        return 0;
                    }
                    step = at - before;
                }
                first = first < 0 ? at : first;
                before = at;
            }
        }
        return step > 0 && first + 1440 - before == step ? step : 0;
    }

    private static String xml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replaceAll("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f]", " ");
    }
}
