package com.kubo.model.tasks;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A scheduled task, cron line or systemd timer, the way the screen shows it: what it runs, when, how it has been going
 * and what is wrong with it.
 *
 * @param written  its schedule as it is written: five fields, a shortcut, or what systemd has
 * @param schedule the same read, null when nothing here can read it
 * @param next     when it runs next, null when nobody knows or it does not
 * @param troubles what is wrong with it, the worst first
 * @param runs     the runs known of, and the ones that did not happen, oldest first
 * @param alive    what is running of it now
 * @param system   true when the distribution brought it, to look after itself
 */
public record Task(Kind kind, String key, String title, String command, String user, String written,
                   CronSchedule schedule, Instant next, State state, List<Trouble> troubles, List<Run> runs,
                   List<Findings.Alive> alive, Doing doing, boolean system, CronJob cron, TimerTask timer) {

    public enum Kind { CRON, TIMER }

    /** How it has been going, worst first. */
    public enum State {
        /** Nothing starts it. */
        NEVER,
        /** It ran and did not end well, or what it runs is missing and it cannot. */
        FAILED,
        /** It should have run and nothing shows it did. */
        MISSED,
        /** Running at this moment. */
        RUNNING,
        /** It ran and ended well. */
        OK,
        /** It was started, and nobody knows how it went. */
        STARTED,
        /** No run is known of yet. */
        WAITING,
        /** Paused: kept, not run. */
        OFF
    }

    /** A run counts as seen when the log has one this close to the minute it was due. */
    private static final Duration SLACK = Duration.ofMinutes(3);
    /** What is logged when it starts and what is seen running are the same run when they are this close. */
    private static final Duration MOMENT = Duration.ofSeconds(20);
    /** A run due this recently may simply not be logged yet. */
    private static final Duration GRACE = Duration.ofMinutes(5);
    /** Sooner than this it runs again by itself, and what it missed while the machine was off is made up for. */
    private static final Duration SOON = Duration.ofHours(20);
    /** Before its line was last changed, only a schedule it kept for this long says it was due. */
    private static final Duration HELD = Duration.ofDays(7);
    /** A line that leaves its work to anacron or to a timer of systemd, which do it once the machine is back. */
    private static final Pattern MADE_UP_FOR = Pattern.compile("/anacron\\b|/run/systemd/system\\b");
    /** What a package brings and people still want to hear of. */
    private static final Pattern WATCHED = Pattern.compile("certbot|acme|letsencrypt|(?<!dpkg-db-)backup|borg|restic|rsnapshot|snapper|"
            + "sanoid|syncoid|zfs-auto|btrbk|pgbackrest|barman|wal-g|gitlab|nextcloud|unattended", Pattern.CASE_INSENSITIVE);
    private static final int MOST = 60;

    public Task {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        troubles = List.copyOf(troubles);
        runs = List.copyOf(runs);
        alive = List.copyOf(alive);
    }

    /** Every task of a reading, in no order that matters. */
    public static List<Task> of(TasksReport report) {
        List<Task> tasks = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (TimerTask timer : report.timers()) {
            tasks.add(timer(timer, report));
        }
        for (CronJob job : report.cron()) {
            String key = job.key();
            // The same line twice in one crontab is two tasks.
            for (int again = 2; !keys.add(key); again++) {
                key = job.key() + "#" + again;
            }
            tasks.add(cron(job, key, report));
        }
        return tasks;
    }

    // What it says

    /** The worst thing there is to say of it, null when all is well. */
    public Trouble trouble() {
        return troubles.isEmpty() ? null : troubles.get(0);
    }

    public boolean off() {
        return state == State.OFF;
    }

    /** The last run that started, null when none is known. */
    public Run last() {
        for (int i = runs.size() - 1; i >= 0; i--) {
            if (runs.get(i).ran()) {
                return runs.get(i);
            }
        }
        return null;
    }

    /** Whether how it ends is written down somewhere. */
    public boolean kept() {
        return kind == Kind.TIMER || cron.isKept();
    }

    /** The name its runs have in the journal, when they are kept there; a run by hand has it too. */
    public String journal() {
        return kind == Kind.TIMER ? timer.unit() : cron.isKept() ? cron.kept() : Kept.nameFor(title);
    }

    /** Its next runs, as many as asked for, none when they are not known. */
    public List<Instant> coming(TasksReport report, int count) {
        if (off() || schedule == null || next == null) {
            return next == null ? List.of() : List.of(next);
        }
        return schedule.next(report.now(), zone(report), count);
    }

    /** The clock its hours are read on, null when its crontab asks for one nobody here knows. */
    public ZoneId zone(TasksReport report) {
        return cron == null ? report.zone() : report.zone(cron.env());
    }

    /** When it runs next, or would if it were not paused; null when nobody knows. */
    public Instant due(Instant now, TasksReport report) {
        ZoneId zone = zone(report);
        return next != null ? next : schedule == null || zone == null ? null : schedule.next(now, zone);
    }

    // Made from what was read

    private static Task timer(TimerTask timer, TasksReport report) {
        Findings found = report.found();
        List<Run> runs = new ArrayList<>(found.own().getOrDefault(timer.key(), List.of()));
        if (runs.isEmpty() && timer.last() != null) {
            runs.add(timer.run());
        }
        CronSchedule schedule = timer.calendar();
        List<Trouble> troubles = new ArrayList<>();
        if (timer.active()) {
            if (timer.details().getOrDefault("LoadState", "").equals("not-found")) {
                troubles.add(Trouble.of(Trouble.Kind.NO_SERVICE, timer.unit()));
            }
            Instant due = schedule == null || timer.catchesUp() ? null : schedule.previous(report.now(), report.zone(), 40);
            Run last = runs.isEmpty() ? null : runs.get(runs.size() - 1);
            if (due != null && found.wasOff(due) && (last == null || last.at().isBefore(due.minus(SLACK)))
                    && timer.next() != null && Duration.between(due, timer.next()).compareTo(SOON) > 0) {
                runs.add(Run.due(due, true));
            }
            if (timer.lostAtBoot()) {
                troubles.add(Trouble.of(Trouble.Kind.NOT_AT_BOOT, timer.id()));
            }
        }
        String user = timer.details().getOrDefault("User", "");
        String folder = timer.details().getOrDefault("WorkingDirectory", "").replaceFirst("^[!-]+", "");
        Doing doing = Doing.of(timer.command(), folder.startsWith("/") ? folder : "/", "").with(found, "", timer.command());
        return ended(Kind.TIMER, timer.key(), timer.shortName(), timer.command(), user.isEmpty() ? "root" : user,
                timer.schedule(), schedule, timer.active() ? timer.next() : null, !timer.active(), timer.running(),
                troubles, runs, List.of(), doing, timer.shipped() && !WATCHED.matcher(timer.id()).find(), null, timer);
    }

    private static Task cron(CronJob job, String key, TasksReport report) {
        Findings found = report.found();
        TasksReport.Host host = report.host();
        String title = job.title().isEmpty() ? Doing.nameOf(job.shell()) : job.title();
        TasksReport.Folder folder = report.folder(job.shell());
        String home = host.homes().getOrDefault(job.user(), "");
        Doing doing = folder != null ? Doing.of(folder) : Doing.of(job.shell(), home, home).with(found, home, job.shell());
        CronSchedule schedule = job.parsedSchedule();
        ZoneId zone = report.zone(job.env());
        List<CronRun> starts = found.runs().stream().filter(run -> run.user().equals(job.user())
                && (run.command().equals(job.logged()) || run.command().equals(job.shell()))).toList();
        List<Findings.Alive> alive = found.alive().stream().filter(one -> runs(one, job, title, starts)).toList();
        List<Run> runs = merged(starts, found.own().getOrDefault(job.isKept() ? job.kept() : Kept.nameFor(title), List.of()),
                alive, found.at());
        if (Single.read(job.command()) != null) {
            runs.replaceAll(run -> run.result() == Run.Result.FAILED && run.code() == Single.GAVE_UP ? run.skipped() : run);
        }
        List<Trouble> troubles = new ArrayList<>();
        if (!job.off()) {
            stops(job, report).forEach(troubles::add);
            if (schedule != null && !any(troubles, Trouble.Weight.NEVER)) {
                // One that ended well does without what it calls, or finds it by itself.
                if (troubles.isEmpty() && (runs.isEmpty() || runs.get(runs.size() - 1).result() != Run.Result.OK)) {
                    troubles.addAll(calls(job, doing, report));
                }
                runs = zone == null ? runs : withGaps(job, schedule, zone, starts, runs, report);
            }
            if (folder != null) {
                List<String> out = folder.scripts().stream().filter(script -> !script.runs() && !script.shipped())
                        .map(TasksReport.Script::name).toList();
                if (!out.isEmpty()) {
                    troubles.add(new Trouble(Trouble.Kind.SCRIPTS, String.join(", ", out), folder.path(), out.size()));
                }
            }
            if (alive.size() > 1) {
                troubles.add(new Trouble(Trouble.Kind.PILED, title, "", alive.size()));
            }
        }
        boolean system = folder != null ? folder.scripts().stream().allMatch(TasksReport.Script::shipped)
                : job.source().shipped() && !job.source().name().equals("/etc/crontab")
                && !WATCHED.matcher(job.source().name() + " " + job.command()).find();
        return ended(Kind.CRON, key, title, job.command(), job.user(), job.schedule(), schedule,
                schedule == null || zone == null || job.off() || any(troubles, Trouble.Weight.NEVER) ? null
                        : schedule.next(report.now(), zone),
                job.off(), !alive.isEmpty() || runs.stream().anyMatch(run -> run.result() == Run.Result.RUNNING), troubles, runs,
                alive, doing, system, job, null);
    }

    private static boolean any(List<Trouble> troubles, Trouble.Weight weight) {
        return troubles.stream().anyMatch(one -> one.weight() == weight);
    }

    /** The same for both kinds: what its runs say, and the word for all of it. */
    private static Task ended(Kind kind, String key, String title, String command, String user, String written,
                              CronSchedule schedule, Instant next, boolean off, boolean running, List<Trouble> troubles,
                              List<Run> runs, List<Findings.Alive> alive, Doing doing, boolean system, CronJob cron,
                              TimerTask timer) {
        Run last = null;
        for (Run run : runs) {
            last = run.result() == Run.Result.RUNNING || run.result() == Run.Result.SKIPPED ? last : run;
        }
        boolean never = any(troubles, Trouble.Weight.NEVER);
        boolean broken = any(troubles, Trouble.Weight.BROKEN);
        // How it went last is only the consequence of what keeps it from running.
        if (!off && last != null && last.bad() && !never && !broken) {
            Trouble.Kind how = switch (last.result()) {
                case FAILED -> Trouble.Kind.FAILED;
                case CUT -> Trouble.Kind.CUT;
                case ASLEEP -> Trouble.Kind.ASLEEP;
                default -> Trouble.Kind.MISSED;
            };
            troubles.add(new Trouble(how, last.reason(), last.how(), last.code()));
        }
        Doing.Fact empty = off || running ? null : doing.empty();
        if (empty != null) {
            troubles.add(new Trouble(Trouble.Kind.EMPTY, empty.path(), "", (int) empty.size()));
        }
        troubles.sort(Comparator.comparing(Trouble::kind));
        State state = off ? State.OFF : never ? State.NEVER : running ? State.RUNNING : broken ? State.FAILED
                : last == null ? State.WAITING : switch (last.result()) {
                    case FAILED, CUT -> State.FAILED;
                    case MISSED, ASLEEP -> State.MISSED;
                    case STARTED, STOPPED -> State.STARTED;
                    default -> State.OK;
                };
        return new Task(kind, key, title, command, user, written, schedule, next, state, troubles,
                runs.size() > MOST ? runs.subList(runs.size() - MOST, runs.size()) : runs, alive, doing, system, cron, timer);
    }

    /** What keeps it from ever running. */
    private static List<Trouble> stops(CronJob job, TasksReport report) {
        TasksReport.Host host = report.host();
        List<Trouble> found = new ArrayList<>();
        if (host.daemon() == TasksReport.Daemon.STOPPED || host.daemon() == TasksReport.Daemon.ABSENT) {
            found.add(new Trouble(Trouble.Kind.CRON_STOPPED, "", host.daemon().name(), -1));
        }
        Trouble file = job.source().ignored(host.debian());
        if (file != null) {
            found.add(file);
        }
        if (job.parsedSchedule() == null) {
            found.add(new Trouble(Trouble.Kind.SCHEDULE, job.schedule(), "", job.line() + 1));
            return found;
        }
        if (host.debian()) {
            // One line its cron does not take, for its schedule or its account, and it takes none of the file.
            report.cron().stream().filter(other -> other.source().kind() == job.source().kind()
                    && other.source().name().equals(job.source().name()) && !other.off() && other.line() != job.line()
                    && (other.parsedSchedule() == null || nobody(other, report))).findFirst().ifPresent(other ->
                    found.add(new Trouble(Trouble.Kind.FILE_LINE, job.source().name(), "", other.line() + 1)));
        }
        for (Need need : Need.of(job, host)) {
            Findings.Sight sight = report.found().sight(need);
            Trouble.Kind kind = switch (sight.found()) {
                case MISSING -> need.sort() == Need.Sort.USER ? Trouble.Kind.NO_USER
                        : need.sort() == Need.Sort.PROGRAM ? Trouble.Kind.NOT_FOUND : Trouble.Kind.GONE;
                case NOT_EXECUTABLE -> need.runs() ? Trouble.Kind.NOT_EXECUTABLE : null;
                case WINDOWS -> Trouble.Kind.WINDOWS;
                case NO_READER -> need.runs() ? Trouble.Kind.NOT_FOUND : null;
                default -> null;
            };
            if (kind != null) {
                boolean reader = sight.found() == Findings.Sight.Found.NO_READER;
                found.add(new Trouble(kind, reader ? Paths.base(sight.where()) : need.what(), reader ? "" : sight.where(), -1));
            }
        }
        return found;
    }

    /** Whether the account it runs as does not exist. */
    private static boolean nobody(CronJob job, TasksReport report) {
        return Need.of(job, report.host()).stream().anyMatch(need -> need.sort() == Need.Sort.USER
                && report.found().sight(need).found() == Findings.Sight.Found.MISSING);
    }

    /**
     * The programs its script calls that are not where cron looks. The line that calls one may never be reached, so it is
     * said only of one the server has, elsewhere.
     */
    private static List<Trouble> calls(CronJob job, Doing doing, TasksReport report) {
        return Need.inside(job, doing, report).stream()
                .filter(need -> report.found().sight(need).found() == Findings.Sight.Found.MISSING
                        && !report.found().sight(need).where().isEmpty())
                .map(need -> new Trouble(Trouble.Kind.CALLS, need.what(), report.found().sight(need).where(), need.line()))
                .toList();
    }

    /** Whether this process is this line's: started for it, or by hand from here under its name. */
    private static boolean runs(Findings.Alive one, CronJob job, String title, List<CronRun> starts) {
        if (!one.user().isEmpty() && !one.user().equals(job.user())) {
            return false;
        }
        if (one.words().contains(Kept.AROUND)) {
            return one.words().contains(" " + (job.isKept() ? job.kept() : Kept.nameFor(title)) + " ");
        }
        return starts.stream().anyMatch(run -> run.pid() == one.pid() && near(run.at(), one.since()))
                || !job.shell().isBlank() && one.words().contains(job.shell());
    }

    private static boolean near(Instant one, Instant other) {
        return other != null && within(one, other, MOMENT);
    }

    private static boolean within(Instant one, Instant other, Duration most) {
        return Math.abs(one.getEpochSecond() - other.getEpochSecond()) <= most.toSeconds();
    }

    /** What cron started, with how it went when that was kept. */
    private static List<Run> merged(List<CronRun> starts, List<Run> own, List<Findings.Alive> alive, Instant looked) {
        List<Run> runs = new ArrayList<>();
        for (Run run : own) {
            // Listened to from here, its end will be heard; one the journal has says nothing when it is killed.
            boolean goes = run.result() == Run.Result.RUNNING && !run.log().isEmpty();
            // Started before what runs was looked at, and not there: it ended without a word.
            boolean gone = goes && looked != null && run.at().isBefore(looked.minusSeconds(2))
                    && alive.stream().noneMatch(one -> near(run.at(), one.since()));
            runs.add(gone ? run.cut() : run);
        }
        for (CronRun start : starts) {
            if (runs.stream().noneMatch(run -> near(start.at(), run.at()) && !run.log().isEmpty())) {
                boolean going = start.end() == null && alive.stream().anyMatch(one -> start.pid() > 0
                        ? one.pid() == start.pid() || one.group() == start.pid() : near(start.at(), one.since()));
                Run run = Run.started(start.at(), start.end());
                runs.add(going ? run.going() : run);
            }
        }
        runs.sort(Comparator.comparing(Run::at));
        return runs;
    }

    /** The same runs with the ones that were due and that nothing shows. */
    private static List<Run> withGaps(CronJob job, CronSchedule schedule, ZoneId zone, List<CronRun> starts, List<Run> runs,
                                      TasksReport report) {
        Findings found = report.found();
        if (found.from() == null || found.closed() || schedule.atReboot()) {
            return runs;
        }
        Instant now = report.now();
        Duration spread = report.spread(job.env());
        int days = Math.max(8, Math.min(MOST, 200 / Math.max(1, schedule.perDay()) + 1));
        Instant start = latest(found.from(), now.minus(Duration.ofDays(days)));
        if (starts.size() >= found.most()) {
            start = latest(start, starts.get(0).at().minus(SLACK));
        }
        Instant changed = job.source().changed();
        Instant sure = changed == null || changed.isBefore(found.from()) ? found.from() : changed;
        List<Run> gaps = new ArrayList<>();
        Instant held = null;
        int count = 0;
        Run last = null;
        List<Instant> dues = schedule.between(start, now.minus(GRACE).minus(spread), zone, 20_000);
        for (Instant due : dues.subList(Math.max(0, dues.size() - 200), dues.size())) {
            boolean seen = runs.stream().anyMatch(run -> !run.at().isBefore(due.minus(SLACK))
                    && !run.at().isAfter(due.plus(SLACK).plus(spread)));
            boolean counts = !due.isBefore(sure) || count >= 3 && !due.isBefore(held.plus(HELD));
            last = null;
            if (seen || counts) {
                held = held == null ? due : held;
                count++;
                if (!seen) {
                    last = Run.due(due, found.wasOff(due));
                    gaps.add(last);
                }
            } else {
                held = null;
                count = 0;
            }
        }
        // Off when it was due, and due again before long or made up for by something else: nothing to say.
        Instant after = last == null ? null : schedule.next(last.at(), zone);
        boolean fine = last != null && last.result() == Run.Result.ASLEEP && (MADE_UP_FOR.matcher(job.command()).find()
                || after != null && Duration.between(last.at(), after).compareTo(SOON) <= 0);
        if (fine) {
            Instant until = last.at();
            while (!gaps.isEmpty() && gaps.get(gaps.size() - 1).result() == Run.Result.ASLEEP
                    && !gaps.get(gaps.size() - 1).at().isAfter(until)) {
                gaps.remove(gaps.size() - 1);
            }
        }
        List<Run> all = new ArrayList<>(runs);
        all.addAll(gaps);
        all.sort(Comparator.comparing(Run::at));
        return all;
    }

    private static Instant latest(Instant one, Instant other) {
        return one.isAfter(other) ? one : other;
    }
}
