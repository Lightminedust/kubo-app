package com.kubo.model.tasks;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A scheduled task, cron line or systemd timer, the way the screen shows it: what it runs, when, and how it has
 * been going.
 *
 * @param group   where it is written: "timers", "cron · xana", "cron · system"
 * @param ran     when it was seen running, oldest first: every run the cron log kept, the last one for a timer
 * @param missed  runs its schedule called for, inside the time the log covers, that the log does not show
 */
public record Task(Kind kind, String key, String title, String command, String user, String when, String schedule,
                   Instant next, Instant last, State state, String group, List<Instant> ran, List<Instant> missed,
                   String from, CronJob cron, TimerTask timer) {

    public enum Kind { CRON, TIMER }

    /** How it has been going, worst first. */
    public enum State {
        /** It ran and did not end well. */
        FAILED,
        /** It should have run and the log does not show it. */
        MISSED,
        /** Running at this moment. */
        RUNNING,
        /** Ran as it should. */
        OK,
        /** Nothing to check it against: no log, or a timer that never ran yet. */
        UNCHECKED,
        /** Turned off: kept, not run. */
        OFF
    }

    /** A run counts as seen when the log has one this close to the minute it was due. */
    private static final Duration SLACK = Duration.ofMinutes(3);
    /** A run due this recently may simply not be logged yet. */
    private static final Duration GRACE = Duration.ofMinutes(5);
    /** How far back runs are looked for. */
    public static final int DAYS_BACK = 8;

    public Task {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        ran = List.copyOf(ran);
        missed = List.copyOf(missed);
    }

    /** Every task of a reading: timers first, then each cron source in turn. */
    public static List<Task> of(TasksReport report) {
        List<Task> tasks = new ArrayList<>();
        for (TimerTask timer : report.timers()) {
            tasks.add(timer(timer));
        }
        for (CronJob job : report.cron()) {
            tasks.add(cron(job, report));
        }
        return tasks;
    }

    private static Task timer(TimerTask timer) {
        State state = !timer.active() ? State.OFF : timer.running() ? State.RUNNING : timer.failed() ? State.FAILED
                : timer.last() == null ? State.UNCHECKED : State.OK;
        String title = timer.description().isEmpty() ? timer.shortName() : timer.shortName();
        String user = timer.details().getOrDefault("User", "");
        return new Task(Kind.TIMER, timer.key(), title, timer.command(), user.isEmpty() ? "root" : user,
                timerWords(timer.schedule()),
                timer.schedule(), timer.next(), timer.last(), state, "timers",
                timer.last() == null ? List.of() : List.of(timer.last()), List.of(), timer.id(), null, timer);
    }

    private static Task cron(CronJob job, TasksReport report) {
        CronSchedule schedule = job.parsedSchedule();
        Instant now = report.now();
        Instant next = schedule == null || job.off() ? null : schedule.next(now, report.offset());
        List<Instant> ran = new ArrayList<>();
        for (CronRun run : report.runs()) {
            if (run.user().equals(job.user()) && run.command().strip().equals(job.command().strip())) {
                ran.add(run.at());
            }
        }
        ran.sort(null);
        List<Instant> missed = new ArrayList<>();
        Instant from = report.logFrom();
        if (schedule != null && !job.off() && from != null && !report.logClosed()) {
            Instant start = now.minus(Duration.ofDays(DAYS_BACK));
            if (start.isBefore(from)) {
                start = from;
            }
            for (Instant due : schedule.between(start, now.minus(GRACE), report.offset(), 400)) {
                boolean seen = ran.stream().anyMatch(at -> !at.isBefore(due.minus(SLACK)) && !at.isAfter(due.plus(SLACK)));
                if (!seen) {
                    missed.add(due);
                }
            }
        }
        Instant last = ran.isEmpty() ? null : ran.get(ran.size() - 1);
        State state;
        if (job.off()) {
            state = State.OFF;
        } else if (schedule == null) {
            state = State.FAILED;
        } else if (!missed.isEmpty()) {
            state = State.MISSED;
        } else if (from == null || report.logClosed() || schedule.atReboot() || last == null) {
            state = State.UNCHECKED;
        } else {
            state = State.OK;
        }
        String title = job.title().isEmpty() ? nameOf(job.command()) : job.title();
        String when = schedule == null ? "cron would not take “" + job.schedule() + "”" : schedule.words();
        return new Task(Kind.CRON, job.key(), title, job.command(), job.user(), when, job.schedule(), next, last,
                state, job.source().group(), ran, missed, job.source().describe(), job, null);
    }

    /** {@code test -e /somewhere || command}, {@code [ -x /somewhere ] && command}: what matters is the command. */
    private static final java.util.regex.Pattern TESTED = java.util.regex.Pattern.compile(
            "^(?:test\\s+-\\w\\s+\\S+|\\[\\s+-\\w\\s+\\S+\\s+])\\s*(?:\\|\\||&&)\\s*([^\\s].*)$");

    /**
     * A name for a command nobody named: the script it runs, or for a run-parts line the folder it runs.
     */
    public static String nameOf(String command) {
        String text = command.strip();
        int parts = text.lastIndexOf("run-parts");
        if (parts >= 0) {
            String rest = text.substring(parts).replaceAll("[()]", " ").strip();
            String[] words = rest.split("\\s+");
            for (int i = words.length - 1; i > 0; i--) {
                if (words[i].startsWith("/")) {
                    return base(words[i]);
                }
            }
        }
        java.util.regex.Matcher tested = TESTED.matcher(text);
        if (tested.matches()) {
            return nameOf(tested.group(1));
        }
        String[] words = text.split("\\s+");
        java.util.Set<String> interpreters = java.util.Set.of("php", "python", "python3", "node", "bash", "sh",
                "perl", "ruby", "env", "nice", "ionice", "flock", "timeout");
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (word.isEmpty() || word.contains("=") || word.equals("&&") || word.equals("test") || word.startsWith("-")
                    || word.equals("||") || word.equals("(") || word.equals("[") || word.equals("/") || word.equals("~")) {
                continue;
            }
            if (word.equals("cd")) {
                i++;
                continue;
            }
            if (interpreters.contains(base(word)) && i + 1 < words.length) {
                continue;
            }
            return base(word);
        }
        return text.length() > 30 ? text.substring(0, 30) + "…" : text;
    }

    private static String base(String path) {
        String clean = path.replaceAll("[;'\"]", "");
        int slash = clean.lastIndexOf('/');
        return slash >= 0 && slash < clean.length() - 1 ? clean.substring(slash + 1) : clean;
    }

    /** systemd's calendar words, said the way the cron words are. */
    static String timerWords(String schedule) {
        String text = schedule.strip();
        if (text.isEmpty()) {
            return "no schedule read";
        }
        return switch (text.toLowerCase(java.util.Locale.ROOT)) {
            case "daily", "*-*-* 00:00:00" -> "every day at 00:00";
            case "weekly", "mon *-*-* 00:00:00" -> "mondays at 00:00";
            case "monthly", "*-*-01 00:00:00" -> "the 1st of every month at 00:00";
            case "hourly", "*-*-* *:00:00" -> "every hour";
            default -> {
                java.util.regex.Matcher daily = java.util.regex.Pattern
                        .compile("^\\*-\\*-\\* (\\d{1,2}(?:,\\d{1,2})*):(\\d{2})(:00)?$").matcher(text);
                if (!daily.matches()) {
                    yield text;
                }
                java.util.List<String> times = new java.util.ArrayList<>();
                for (String hour : daily.group(1).split(",")) {
                    times.add((hour.length() == 1 ? "0" : "") + hour + ":" + daily.group(2));
                }
                yield "every day at " + String.join(", ", times);
            }
        };
    }
}
