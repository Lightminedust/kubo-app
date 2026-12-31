package com.kubo.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Doing.Step;
import com.kubo.model.tasks.Doing.Verb;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a task says of itself, in the language chosen: when it runs, what it does, how it has been going. */
public final class TaskWords {

    private static final String[] DAYS = {"sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday"};
    private static final String[] EACH = {"sundays", "mondays", "tuesdays", "wednesdays", "thursdays", "fridays", "saturdays"};
    private static final String[] MONTHS = {"january", "february", "march", "april", "may", "june", "july", "august",
        "september", "october", "november", "december"};
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern MONOTONIC = Pattern.compile("On(\\w+)Sec=(.+)");
    private static final Pattern SPAN = Pattern.compile("(\\d+)(y|month|w|d|h|min|s)\\b");
    /** From this many runs a day on, the time of the next one says less than how often it runs. */
    public static final int ALL_DAY = 12;

    private TaskWords() {
    }

    // When

    /** When it runs. What nobody says in words stays as it is written. */
    public static String when(Task task) {
        if (task.schedule() != null) {
            return when(task.schedule());
        }
        Matcher after = MONOTONIC.matcher(task.written());
        if (after.matches()) {
            String span = span(after.group(2));
            if (after.group(2).equals("0")) {
                return after.group(1).equals("Startup") ? t("when a session opens") : t("at every boot");
            }
            // Hours and minutes are of one gender in French, days and weeks of the other.
            return after.group(1).startsWith("Unit") ? span.matches(".*(h|min|s)") ? t("every {0}", span)
                    : Words.context("days", "every {0}").replace("{0}", span) : after.group(1).equals("Boot")
                    || after.group(1).equals("Startup") ? t("{0} after a start", span) : t("once, after {0}", span);
        }
        return task.written();
    }

    /** The same with what its crontab adds to its hours. */
    public static String when(Task task, TasksReport report) {
        return task.cron() == null || task.schedule() == null ? when(task) : when(task.schedule(), task.cron().env(), report);
    }

    /** A schedule with what its crontab adds to it: whose clock its hours are on, how late it may be started. */
    public static String when(CronSchedule schedule, Map<String, String> settings, TasksReport report) {
        if (schedule.atReboot()) {
            return when(schedule);
        }
        ZoneId zone = report.zone(settings);
        boolean always = schedule.hours().cardinality() == 24 && schedule.days() == null && schedule.weekdays() == null
                && schedule.months() == null;
        String town = always ? "" : zone == null ? report.clock(settings) : zone.getRules().equals(report.zone().getRules()) ? ""
                : zone(zone);
        long late = report.spread(settings).toMinutes();
        // A town stays in one piece where the line is broken.
        return when(schedule) + (town.isEmpty() ? "" : " (" + town.replace(' ', '\u00a0') + ")")
                + (late == 0 ? "" : ", " + t("up to {0} min late", late));
    }

    public static String when(CronSchedule schedule) {
        if (schedule.atReboot()) {
            return t("at every boot");
        }
        String days = days(schedule);
        String times = times(schedule);
        String only = only(schedule);
        if (days == null || times == null) {
            return schedule.expression();
        }
        String said = !clocked(schedule) ? days.isEmpty() ? times : times + " · " + days
                : days.isEmpty() ? t("every day at {0}", times) : t("{0} at {1}", days, times);
        return only.isEmpty() ? said : said + ", " + only;
    }

    /** How often it runs, in two or three letters: 5 min, 1 h; null for one that does not run all day. */
    public static String pace(CronSchedule schedule) {
        if (schedule == null || schedule.atReboot() || schedule.perDay() < ALL_DAY) {
            return null;
        }
        int step = apart(schedule.minutes(), 60);
        int minutes = schedule.every() > 0 ? schedule.every() : step;
        return minutes <= 0 ? "×" + schedule.perDay() : minutes < 60 ? minutes + " min" : minutes / 60 + " h";
    }

    /** Whether it runs at a few times of the day that can all be named. */
    private static boolean clocked(CronSchedule schedule) {
        return schedule.perDay() <= 4 && (schedule.every() == 0 || schedule.perDay() <= 2);
    }

    private static String times(CronSchedule schedule) {
        BitSet minutes = schedule.minutes();
        BitSet hours = schedule.hours();
        if (clocked(schedule)) {
            List<String> times = new ArrayList<>();
            hours.stream().forEach(hour -> minutes.stream().forEach(minute -> times.add(clock(hour, minute))));
            return and(times);
        }
        int even = schedule.every();
        int first = minutes.nextSetBit(0);
        if (even == 1) {
            return t("every minute");
        }
        if (even > 0 && even < 60) {
            return t("every {0} minutes", even);
        }
        if (even >= 60) {
            String past = String.format(Locale.ROOT, "%02d", first);
            return even == 60 ? first == 0 ? t("every hour") : t("every hour at :{0}", past)
                    : first == 0 ? t("every {0} hours", even / 60) : t("every {0} hours at :{1}", even / 60, past);
        }
        int from = hours.nextSetBit(0);
        int to = hours.length() - 1;
        boolean straight = hours.cardinality() == to - from + 1;
        int step = apart(minutes, 60);
        String start = clock(from, first);
        String end = clock(to, minutes.length() - 1);
        if (straight && step > 0) {
            return step == 60 ? t("every hour from {0} to {1}", start, end) : step == 1
                    ? t("every minute from {0} to {1}", start, end) : t("every {0} minutes from {1} to {2}", step, start, end);
        }
        return t("{0} times a day", schedule.perDay());
    }

    /** How many minutes apart they are around the hour, 0 when that changes. */
    private static int apart(BitSet set, int around) {
        int count = set.cardinality();
        if (count == 0 || around % count != 0) {
            return 0;
        }
        int step = around / count;
        int first = set.nextSetBit(0);
        for (int i = 0; i < count; i++) {
            if (!set.get(first + i * step)) {
                return 0;
            }
        }
        return step;
    }

    /** Which days, empty for every day, null for what takes more words than its five fields. */
    private static String days(CronSchedule schedule) {
        BitSet weekdays = schedule.weekdays();
        BitSet days = schedule.days();
        String week = weekdays == null ? "" : week(weekdays);
        String month = days == null ? "" : month(days);
        if (month.isEmpty() || week.isEmpty()) {
            return month + week;
        }
        return schedule.eitherDay() ? t("{0} and {1}", month, week) : null;
    }

    private static String week(BitSet weekdays) {
        // Monday first, Sunday last.
        List<Integer> days = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            if (weekdays.get(i % 7)) {
                days.add(i);
            }
        }
        if (days.equals(List.of(6, 7))) {
            return t("weekends");
        }
        int first = days.get(0);
        int last = days.get(days.size() - 1);
        if (days.size() >= 3 && days.size() == last - first + 1) {
            return t("{0} to {1}", day(first), day(last));
        }
        return and(days.stream().map(day -> t(EACH[day % 7])).toList());
    }

    public static String day(int weekday) {
        return t(DAYS[weekday % 7]);
    }

    /** A month in three or four letters: Jan, janv. */
    public static String month(int month) {
        return java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.SHORT, locale()).replace(".", "");
    }

    private static String month(BitSet days) {
        if (days.equals(steps(2))) {
            return t("every other day");
        }
        for (int step = 3; step <= 10; step++) {
            if (days.equals(steps(step))) {
                return t("every {0} days", step);
            }
        }
        List<String> each = days.stream().mapToObj(TaskWords::nth).toList();
        return each.size() == 1 ? t("the {0} of the month", each.get(0)) : each.size() <= 3
                ? t("days {0} of the month", and(each)) : t("{0} days a month", each.size());
    }

    private static BitSet steps(int step) {
        BitSet set = new BitSet();
        for (int day = 1; day <= 31; day += step) {
            set.set(day);
        }
        return set;
    }

    private static String only(CronSchedule schedule) {
        BitSet months = schedule.months();
        if (months == null) {
            return "";
        }
        int step = 12 / Math.max(1, months.cardinality());
        int first = months.nextSetBit(0);
        boolean even = months.cardinality() > 1 && 12 % months.cardinality() == 0;
        for (int i = 0; even && i < months.cardinality(); i++) {
            even = months.get(first + i * step);
        }
        if (even && months.cardinality() > 2) {
            return t("every {0} months", step);
        }
        return months.cardinality() > 3 ? t("{0} months a year", months.cardinality()) : t("only in {0}",
                and(months.stream().mapToObj(month -> t(MONTHS[month - 1])).toList()));
    }

    /** 1st, 2nd, 3rd in English; only the first is said another way in French. */
    public static String nth(int day) {
        if (Words.french()) {
            return day == 1 ? "1er" : String.valueOf(day);
        }
        return day + switch (day) {
            case 1, 21, 31 -> "st";
            case 2, 22 -> "nd";
            case 3, 23 -> "rd";
            default -> "th";
        };
    }

    private static String and(List<String> words) {
        int last = words.size() - 1;
        return last == 0 ? words.get(0) : t("{0} and {1}", String.join(", ", words.subList(0, last)), words.get(last));
    }

    public static String clock(int hour, int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", hour, minute);
    }

    public static String clock(Instant at, ZoneId zone) {
        return LocalDateTime.ofInstant(at, zone).format(HOUR);
    }

    /** A day beside today: today, tomorrow, "Sat 27 Dec". */
    public static String day(Instant at, Instant now, ZoneId zone) {
        LocalDate day = LocalDate.ofInstant(at, zone);
        long away = ChronoUnit.DAYS.between(LocalDate.ofInstant(now, zone), day);
        return away == 0 ? t("today") : away == 1 ? t("tomorrow") : away == -1 ? t("yesterday")
                : day.format(DateTimeFormatter.ofPattern(Math.abs(away) > 300 ? "d MMM yyyy" : "EEE d MMM", locale()));
    }

    /** The day in a column of its own: 27 Dec. */
    public static String date(Instant at, ZoneId zone) {
        return LocalDate.ofInstant(at, zone).format(DateTimeFormatter.ofPattern("d MMM", locale())).replace(".", "");
    }

    /** "03:00" today, "yesterday 03:00" or "Sat 27 Dec 03:00" otherwise. */
    public static String moment(Instant at, Instant now, ZoneId zone) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        return LocalDate.ofInstant(at, zone).equals(today) ? clock(at, zone) : day(at, now, zone) + " " + clock(at, zone);
    }

    public static Locale locale() {
        return Words.french() ? Locale.FRENCH : Locale.ENGLISH;
    }

    // How long

    /** 40 s, 12 min, 9 h 12, 2 d 4 h. */
    public static String left(Duration duration) {
        long seconds = Math.max(0, duration.getSeconds());
        if (seconds < 60) {
            return seconds + " s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + " min";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return hours + " h " + String.format(Locale.ROOT, "%02d", minutes % 60);
        }
        return hours / 24 + " " + Words.context("days", "d") + (hours < 24 * 10 && hours % 24 > 0 ? " " + hours % 24 + " h" : "");
    }

    /** How long a run took: 40 ms, 4.2 s, 2 min 13, 1 h 04. */
    public static String took(Duration duration) {
        long millis = Math.max(0, duration.toMillis());
        if (millis < 1_000) {
            return millis < 10 ? t("under a second") : millis + " ms";
        }
        if (millis < 10_000) {
            return String.format(locale(), "%.1f s", millis / 1_000.0);
        }
        long seconds = millis / 1_000;
        return seconds < 60 ? seconds + " s" : seconds < 3_600 ? seconds / 60 + " min " + String.format(Locale.ROOT, "%02d",
                seconds % 60) : left(duration);
    }

    public static String in(Duration duration) {
        return t("in {0}", left(duration));
    }

    public static String ago(Duration duration) {
        return t("{0} ago", left(duration));
    }

    /** What systemd writes "1d 2h 30min", in the words of the language. */
    private static String span(String text) {
        List<String> parts = new ArrayList<>();
        Matcher part = SPAN.matcher(text);
        while (part.find()) {
            parts.add(part.group(1) + " " + switch (part.group(2)) {
                case "d" -> Words.context("days", "d");
                case "w" -> Words.context("days", "w");
                case "y" -> Words.context("days", "y");
                default -> part.group(2);
            });
        }
        return parts.isEmpty() ? text.strip() : String.join(" ", parts);
    }

    /** A size the way it is said: 694 Mo in French, 694 MB otherwise. */
    public static String bytes(long value) {
        boolean french = Words.french();
        String unit = french ? "o" : "B";
        if (value < 1_024) {
            return value + " " + unit;
        }
        double size = value / 1_024.0;
        String[] steps = french ? new String[]{"Ko", "Mo", "Go", "To"} : new String[]{"KB", "MB", "GB", "TB"};
        int step = 0;
        while (size >= 1_000 && step < steps.length - 1) {
            size /= 1_024;
            step++;
        }
        return (size < 10 ? String.format(locale(), "%.1f", size) : String.valueOf(Math.round(size))) + " " + steps[step];
    }

    // How it went

    /** How one run went, in a few words. */
    public static String result(Run run) {
        return switch (run.result()) {
            case OK -> t("ended well");
            case FAILED -> ended(run.how(), run.code());
            case CUT -> t("never said it ended");
            case RUNNING -> Words.context("task", "running");
            case STOPPED -> Words.context("task", "stopped");
            case STARTED -> t("started, its end is not known");
            case MISSED -> t("did not run");
            case ASLEEP -> t("server off");
            case SKIPPED -> t("left out, the last one was still running");
        };
    }

    /** Why it ended badly: the word systemd has, or the code it gave. */
    public static String ended(String how, int code) {
        return switch (how) {
            case "timeout" -> t("took too long, stopped");
            case "oom-kill" -> t("killed, no memory left");
            case "signal", "core-dump" -> Words.context("task", "killed");
            default -> {
                String known = com.kubo.command.ExitCodes.known(code);
                yield code == -1 ? Words.context("task", "failed") : code == Kept.STOPPED ? Words.context("task", "stopped")
                        : known != null ? known : t("exit code {0}", com.kubo.command.ExitCodes.written(code));
            }
        };
    }

    /** Who wrote these lines when it is one and the same, what systemd says aside: it is not repeated on each. */
    public static String writer(List<JournalEntry> lines) {
        List<String> all = lines.stream().map(JournalEntry::process).filter(name -> !name.isEmpty() && !name.equals("systemd"))
                .distinct().limit(2).toList();
        return all.size() == 1 ? all.get(0) : "";
    }

    /** What is wrong, with the names of what it is about; what it takes to set it right is a verb beside it. */
    public static String trouble(Trouble trouble, Task task, Instant now, ZoneId zone) {
        String what = trouble.what();
        String name = what.substring(what.lastIndexOf('/') + 1);
        Run last = task.runs().isEmpty() ? null : task.runs().get(task.runs().size() - 1);
        return switch (trouble.kind()) {
            case CRON_STOPPED -> trouble.where().equals(TasksReport.Daemon.ABSENT.name()) ? t("cron is not installed")
                    : t("cron is stopped");
            case FILE_NAME -> t("cron skips {0}: a dot in its name", name);
            case FILE_RIGHTS -> trouble.where().isEmpty() ? t("cron skips {0}: others may write it", name)
                    : t("cron skips {0}: it belongs to {1}", name, trouble.where());
            case FILE_END -> t("cron skips {0}: no end to its last line", name);
            case FILE_LINE -> t("cron skips {0}: line {1} is wrong", name, trouble.count());
            case SCHEDULE -> t("not a time cron knows: {0}", what);
            case NO_USER -> t("no user {0} on this server", what);
            case NOT_FOUND -> trouble.where().isEmpty() ? t("{0} is not installed", name) : t("cron does not see {0}", name);
            case GONE -> t("{0} is not there", name);
            case NOT_EXECUTABLE -> t("{0} is not executable", name);
            case WINDOWS -> t("{0} has the line ends of Windows", name);
            case NO_SERVICE -> t("{0} does not exist", name);
            case CALLS -> t("line {0}: cron does not see {1}", trouble.count(), name);
            case FAILED -> trouble.what().isEmpty() ? ended(trouble.where(), trouble.count()) : what;
            case CUT -> t("never said it ended");
            case EMPTY -> trouble.count() > 0 ? t("{0} is as good as empty", name) : t("{0} is empty", name);
            case PILED -> t("{0} of it at once", trouble.count());
            case SCRIPTS -> t("left out: {0}", what);
            case MISSED -> last == null || last.ran() ? t("did not run") : t("did not run, {0}", moment(last.at(), now, zone));
            case ASLEEP -> last == null || last.ran() ? t("server off") : t("server off, {0}", moment(last.at(), now, zone));
            case NOT_AT_BOOT -> t("not started after a reboot");
        };
    }

    /** The same in fewer words, where the name of its file is said elsewhere. */
    public static String brief(Trouble trouble, Task task, Instant now, ZoneId zone) {
        return switch (trouble.kind()) {
            case FILE_NAME -> t("file skipped: a dot in its name");
            case FILE_RIGHTS -> trouble.where().isEmpty() ? t("file skipped: others may write it")
                    : t("file skipped: it belongs to {0}", trouble.where());
            case FILE_END -> t("file skipped: no end to its last line");
            case FILE_LINE -> t("file skipped: line {0} is wrong", trouble.count());
            default -> trouble(trouble, task, now, zone);
        };
    }

    // What it does

    /** What a step does, in a word or two; what it does it to is named beside it. */
    public static String verb(Step step) {
        return switch (step.verb()) {
            case READS -> step.thing() == Doing.Thing.DATABASE ? Words.context("step", "saves the database") : !step.saved()
                    ? Words.context("step", "reads") : step.program().matches("restic|borg") ? Words.context("step", "saves")
                    : Words.context("step", "copies");
            case WRITES -> step.thing() == Doing.Thing.DATABASE ? Words.context("step", "fills the database") : Words.context("step", "writes");
            case LOGS -> Words.context("step", "writes its log");
            case DELETES -> Words.context("step", "deletes");
            case SENDS -> Words.context("step", "sends to");
            case FETCHES -> Words.context("step", "fetches from");
            case CALLS -> Words.context("step", "calls");
            case USES -> step.thing() == Doing.Thing.DATABASE ? Words.context("step", "works in the database") : Words.context("step", "works on");
            case STARTS -> Words.context("step", "starts");
            case STOPS -> step.thing() == Doing.Thing.MACHINE ? Words.context("step", "turns off") : Words.context("step", "stops");
            case RESTARTS -> Words.context("step", "restarts");
            case RELOADS -> Words.context("step", "reloads");
            case RENEWS -> Words.context("step", "renews");
            case UPDATES -> Words.context("step", "updates");
            case CLEANS -> step.thing() == Doing.Thing.DATABASE ? Words.context("step", "tidies the database")
                    : Words.context("step", "removes");
            case REBOOTS -> Words.context("step", "restarts");
            case RUNS -> Words.context("step", "runs");
        };
    }

    /** What it does it to. */
    public static String thing(Step step) {
        String name = step.name();
        return switch (step.thing()) {
            case FILE -> name.isEmpty() ? step.program() : step.pattern() != null ? step.pattern() : name;
            case SCRIPT -> name.isEmpty() ? step.program() : (name + " " + step.more()).strip();
            case CERTIFICATES -> t("the certificates");
            case PACKAGES -> t("the programs of the server");
            case UNUSED -> t("what docker does not use");
            case MACHINE -> t("the server");
            case NOTHING -> name.isEmpty() ? step.program() : name;
            case MAIL -> name.isEmpty() ? t("mail") : name;
            case SITE, SERVER -> name.isEmpty() ? step.program() : name;
            default -> name.isEmpty() ? step.program() : name;
        };
    }

    /** What the server says of what a step is about, empty when there is nothing to say. */
    public static String fact(Step step, Doing.Fact fact, Instant now, ZoneId zone) {
        if (step.verb() == Verb.DELETES) {
            String old = step.days() < 0 ? "" : t("after {0} days", step.days());
            String many = fact == null || fact.kind() != Doing.Fact.Kind.FILE || step.more().isEmpty() ? "" : fact.count() == 1
                    ? t("1 kept") : t("{0} kept", fact.count());
            return old.isEmpty() || many.isEmpty() ? old + many : old + " · " + many;
        }
        if (fact == null) {
            return step.more().isEmpty() || step.thing() == Doing.Thing.SCRIPT ? "" : t("in {0}", step.more());
        }
        return switch (fact.kind()) {
            case FILE -> step.verb() == Verb.RUNS || step.verb() == Verb.READS ? "" : bytes(fact.size()) + " · "
                    + moment(fact.at(), now, zone) + (fact.count() > 1 ? " · " + t("{0} in all", fact.count()) : "");
            case FOLDER -> fact.at() == null || step.verb() == Verb.RUNS || step.verb() == Verb.READS ? ""
                    : moment(fact.at(), now, zone);
            case MISSING -> step.verb() == Verb.WRITES || step.verb() == Verb.LOGS ? t("not written yet") : t("not there");
            case CLOSED -> t("closed to this account");
        };
    }

    /** The time of the person at this computer when the server has another, empty when it is the same. */
    public static String yours(Instant at, ZoneId zone) {
        String here = LocalTime.ofInstant(at, ZoneId.systemDefault()).format(HOUR);
        return here.equals(clock(at, zone)) ? "" : here;
    }

    /** The name of the time zone the way people say it. */
    public static String zone(ZoneId zone) {
        String id = zone.getId();
        return id.equals("Z") || id.equals("Etc/UTC") || id.equals("UTC") ? "UTC" : id.contains("/")
                ? id.substring(id.lastIndexOf('/') + 1).replace('_', ' ') : id;
    }
}
