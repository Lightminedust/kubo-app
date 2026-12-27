package com.kubo.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Doing.Fact;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Findings.Alive;
import com.kubo.model.tasks.Findings.On;
import com.kubo.model.tasks.Findings.Sight;
import com.kubo.model.tasks.Findings.Sight.Found;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Need;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Single;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TasksReport.Daemon;
import com.kubo.model.tasks.TasksReport.Folder;
import com.kubo.model.tasks.TasksReport.Host;
import com.kubo.model.tasks.TasksReport.Script;
import com.kubo.model.tasks.Trouble;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a task goes and what is wrong with it, from what the server said. */
class TaskTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final String NOW = "2026-11-17T12:00:00";
    private static final Map<String, String> HOMES = Map.of("nell", "/home/nell", "root", "/root");
    private static final Host DEBIAN = new Host(Daemon.RUNNING, true, true, false, "", HOMES);
    private static final Host ROCKY = new Host(Daemon.RUNNING, false, true, false, "", HOMES);

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(PARIS).toInstant();
    }

    /** What a server says, a word at a time. */
    private static final class Server {

        private Host host = DEBIAN;
        private Instant now = at(NOW);
        private Instant from = at("2026-11-01T00:00:00");
        private boolean closed;
        private int most = 60;
        private final List<CronSource> sources = new ArrayList<>();
        private final List<CronRun> runs = new ArrayList<>();
        private final Map<String, List<Run>> own = new HashMap<>();
        private List<On> on = List.of();
        private final List<Alive> alive = new ArrayList<>();
        private final Map<String, Sight> sights = new HashMap<>();
        private final Map<String, String> scripts = new HashMap<>();
        private final Map<String, Fact> facts = new HashMap<>();
        private final List<Folder> folders = new ArrayList<>();

        Server crontab(String text) {
            sources.add(new CronSource(CronSource.Kind.USER, "nell", text));
            return this;
        }

        Server file(String path, String text, String rights, String owner, boolean ended) {
            sources.add(new CronSource(CronSource.Kind.FILE, path, text, rights, owner, ended, false, null));
            return this;
        }

        Server ran(String command, String... when) {
            for (String one : when) {
                runs.add(new CronRun("nell", command, at(one), null, 0));
            }
            return this;
        }

        Server kept(String name, Run... all) {
            own.put(name, List.of(all));
            return this;
        }

        /** What is said of the thing of this sort and name a line needs. */
        Server sees(Need.Sort sort, String what, Found found, String where) {
            String path = sort == Need.Sort.USER || sort == Need.Sort.FOLDER ? "" : host.path();
            sights.put(sort.name().charAt(0) + "\t" + path + "\t" + what, new Sight(found, where));
            return this;
        }

        TasksReport report() {
            List<CronJob> jobs = new ArrayList<>();
            sources.forEach(source -> jobs.addAll(Crontab.jobs(source)));
            return new TasksReport(now, PARIS, "nell", host, sources, jobs, List.of(), folders, new Findings(true, closed, now, from,
                    runs, most, own, on, alive, sights, scripts, facts), List.of());
        }

        List<Task> tasks() {
            return Task.of(report());
        }

        Task task() {
            return tasks().get(0);
        }
    }

    private static Server nightly() {
        return new Server().crontab("30 3 * * * /opt/backup.sh\n");
    }

    private static List<Trouble.Kind> kinds(Task task) {
        return task.troubles().stream().map(Trouble::kind).toList();
    }

    private static List<String> missing(Task task) {
        return task.runs().stream().filter(run -> !run.ran()).map(run -> LocalDateTime.ofInstant(run.at(), PARIS) + " " + run.result())
                .toList();
    }

    // What its log says

    @Test
    void whatWasDueAndIsNotInTheLogDidNotRun() {
        Server server = nightly().ran("/opt/backup.sh", "2026-11-14T03:30:01", "2026-11-15T03:30:01");
        server.from = at("2026-11-14T00:00:00");
        Task task = server.task();
        assertEquals(Task.State.MISSED, task.state());
        assertEquals(List.of(Trouble.Kind.MISSED), kinds(task));
        assertEquals(List.of("2026-11-16T03:30 MISSED", "2026-11-17T03:30 MISSED"), missing(task));
        assertEquals(at("2026-11-15T03:30:01"), task.last().at());
        assertEquals(at("2026-11-18T03:30:00"), task.next());
        assertEquals(List.of(at("2026-11-18T03:30:00"), at("2026-11-19T03:30:00")), task.coming(server.report(), 2));
    }

    @Test
    void withoutALogNothingIsSaidToHaveBeenMissed() {
        Server closed = nightly();
        closed.closed = true;
        closed.from = null;
        assertEquals(Task.State.WAITING, closed.task().state());
        assertEquals(List.of(), kinds(closed.task()));
        Server started = nightly().ran("/opt/backup.sh", "2026-11-17T03:30:01", "2026-11-16T03:30:01");
        started.from = at("2026-11-16T00:00:00");
        assertEquals(Task.State.STARTED, started.task().state(), "cron says it started it, and nothing more");
    }

    @Test
    void oneDueAMomentAgoIsGivenTheTimeToBeLogged() {
        Server server = nightly();
        server.now = at("2026-11-17T03:32:00");
        server.from = at("2026-11-17T03:00:00");
        assertEquals(Task.State.WAITING, server.task().state());
    }

    @Test
    void aLineJustWrittenDidNotMissTheHoursBeforeIt() {
        Server server = nightly();
        server.sources.set(0, server.sources.get(0).changed(at("2026-11-17T11:00:00")));
        assertEquals(Task.State.WAITING, server.task().state());
        Server older = nightly();
        older.sources.set(0, older.sources.get(0).changed(at("2026-11-16T11:00:00")));
        assertEquals(List.of("2026-11-17T03:30 MISSED"), missing(older.task()));
    }

    @Test
    void aCommandIsFoundAgainTheWayCronWritesIt() {
        // Cron takes the backslash off before it logs: the line and the log are not the same text.
        Server server = new Server().crontab("30 3 * * * pg_dump shop > /srv/shop-$(date +\\%F).sql\n")
                .ran("pg_dump shop > /srv/shop-$(date +%F).sql", "2026-11-16T03:30:01", "2026-11-17T03:30:01");
        server.from = at("2026-11-16T00:00:00");
        assertEquals(Task.State.STARTED, server.task().state());
        assertEquals(2, server.task().runs().size());
    }

    @Test
    void theOldestRunReadIsNotTheOldestThereWas() {
        // Its log says sixty of them, and goes further back: what came before those was not asked.
        Server server = new Server().crontab("*/5 * * * * /opt/tick.sh\n");
        server.most = 3;
        server.ran("/opt/tick.sh", "2026-11-17T11:45:01", "2026-11-17T11:50:01", "2026-11-17T11:55:01");
        assertEquals(List.of(), missing(server.task()));
        server.most = 60;
        assertFalse(missing(server.task()).isEmpty());
    }

    @Test
    void itsHoursAreOnTheClockItsCrontabAsksFor() {
        String text = "CRON_TZ=America/New_York\n30 3 * * * /opt/backup.sh\n";
        Server rocky = new Server().crontab(text).ran("/opt/backup.sh", "2026-11-16T09:30:01", "2026-11-17T09:30:01");
        rocky.host = ROCKY;
        rocky.from = at("2026-11-16T00:00:00");
        Task task = rocky.task();
        assertEquals(at("2026-11-18T09:30:00"), task.next());
        assertEquals(List.of(at("2026-11-18T09:30:00"), at("2026-11-19T09:30:00")), task.coming(rocky.report(), 2));
        assertEquals(List.of(), missing(task), "it ran at its hour, which is not the server's");
        assertEquals("every day at 03:30 (New\u00a0York)", TaskWords.when(task, rocky.report()));

        // The cron of Debian does not know this setting: its lines go by the clock of the server.
        Server debian = new Server().crontab(text);
        assertEquals(at("2026-11-18T03:30:00"), debian.task().next());
        assertEquals("every day at 03:30", TaskWords.when(debian.task(), debian.report()));

        Server nowhere = new Server().crontab("CRON_TZ=Nowhere/Town\n30 3 * * * /opt/backup.sh\n*/5 * * * * /opt/tick.sh\n");
        nowhere.host = ROCKY;
        assertNull(nowhere.task().next());
        assertEquals(List.of(), missing(nowhere.task()), "nobody can say when it was due");
        assertEquals("every day at 03:30 (Nowhere/Town)", TaskWords.when(nowhere.task(), nowhere.report()));
        assertEquals("every 5 minutes", TaskWords.when(nowhere.tasks().get(1), nowhere.report()), "the same on any clock");
    }

    @Test
    void aLineItsCronSpreadsIsNotMissed() {
        String text = "RANDOM_DELAY=45\n30 3 * * * /opt/backup.sh\n";
        Server rocky = new Server().crontab(text).ran("/opt/backup.sh", "2026-11-16T03:58:01", "2026-11-17T03:58:01");
        rocky.host = ROCKY;
        rocky.from = at("2026-11-15T00:00:00");
        assertEquals(List.of("2026-11-15T03:30 MISSED"), missing(rocky.task()));
        assertEquals("every day at 03:30, up to 45 min late", TaskWords.when(rocky.task(), rocky.report()));
        rocky.now = at("2026-11-17T04:00:00");
        rocky.runs.remove(1);
        assertEquals(List.of("2026-11-15T03:30 MISSED"), missing(rocky.task()), "it has until 04:15 to start");
    }

    // A machine that sleeps

    private static List<On> evenings() {
        return List.of(on("2026-11-14T18:00:00", "2026-11-15T04:00:00"), on("2026-11-15T18:00:00", "2026-11-15T23:30:00"),
                on("2026-11-16T18:00:00", "2026-11-16T23:30:00"), on("2026-11-17T08:00:00", NOW));
    }

    private static On on(String from, String to) {
        return new On(at(from), at(to));
    }

    @Test
    void whatWasDueWhileTheMachineWasOffSaysSo() {
        Server server = nightly().ran("/opt/backup.sh", "2026-11-15T03:30:01");
        server.on = evenings();
        server.from = at("2026-11-14T18:00:00");
        Task task = server.task();
        assertEquals(List.of(Trouble.Kind.ASLEEP), kinds(task));
        assertEquals(Trouble.Weight.LATE, task.trouble().weight());

        Server anacron = new Server().crontab("30 3 * * * test -x /usr/sbin/anacron || /opt/backup.sh\n")
                .ran("test -x /usr/sbin/anacron || /opt/backup.sh", "2026-11-15T03:30:01");
        anacron.on = evenings();
        anacron.from = at("2026-11-14T18:00:00");
        assertEquals(List.of(), kinds(anacron.task()), "anacron runs it once the machine is back");

        Server hourly = new Server().crontab("17 * * * * /opt/sync.sh\n").ran("/opt/sync.sh", "2026-11-17T08:17:01",
                "2026-11-17T09:17:01", "2026-11-17T10:17:01", "2026-11-17T11:17:01");
        hourly.on = List.of(on("2026-11-16T18:00:00", "2026-11-16T18:10:00"), on("2026-11-17T08:00:00", NOW));
        hourly.from = at("2026-11-16T18:00:00");
        assertEquals(List.of(), kinds(hourly.task()), "it ran again since");
    }

    @Test
    void beforeTheOldestStartItsJournalKnowsNobodyCanSayItWasOff() {
        Findings found = new Findings(true, false, null, null, List.of(), 60, Map.of(), List.of(on("2026-11-16T08:40:00",
                "2026-11-16T10:40:00"), on("2026-11-17T07:50:00", "2026-11-17T09:10:00")), List.of(), Map.of(), Map.of(), Map.of());
        assertFalse(found.wasOff(at("2026-11-15T03:30:00")));
        assertFalse(found.wasOff(at("2026-11-16T09:00:00")));
        assertTrue(found.wasOff(at("2026-11-16T22:00:00")));
        assertTrue(found.wasOff(at("2026-11-17T07:50:30")), "cron was not started yet");
        assertFalse(Findings.NONE.wasOff(at("2026-11-17T07:50:30")));
    }

    // Runs that are kept

    private static final String KEPT = "30 3 * * * " + Kept.wrap("cron-backup", "/opt/backup.sh") + "\n";
    private static final String LOG = "0123456789abcdef0123456789abcdef";

    private static Run ended(String from, int seconds, int code) {
        return new Run(at(from), at(from).plusSeconds(seconds), code == 0 ? Run.Result.OK : Run.Result.FAILED, code, "", code == 0 ? ""
                : "no space left on device", LOG);
    }

    private static Server kept(Run... runs) {
        Server server = new Server().crontab(KEPT);
        for (Run run : runs) {
            server.runs.add(new CronRun("nell", Kept.words("cron-backup", "/opt/backup.sh"), run.at().minusSeconds(1), null, 0));
        }
        server.from = at("2026-11-16T00:00:00");
        return server.kept("cron-backup", runs);
    }

    @Test
    void aRunThatIsKeptSaysHowItEnded() {
        Task good = kept(ended("2026-11-16T03:30:01", 40, 0), ended("2026-11-17T03:30:01", 45, 0)).task();
        assertEquals(Task.State.OK, good.state());
        assertEquals(2, good.runs().size(), "what cron logs and what it kept are one run");
        assertEquals(Duration.ofSeconds(45), good.last().took());
        Task bad = kept(ended("2026-11-16T03:30:01", 40, 0), ended("2026-11-17T03:30:01", 2, 1)).task();
        assertEquals(Task.State.FAILED, bad.state());
        assertEquals("no space left on device", bad.trouble().what());
        assertEquals(1, bad.trouble().count());
    }

    @Test
    void oneThatStartedAndIsNotThereAnyMoreWasCut() {
        Run going = new Run(at("2026-11-17T03:30:01"), null, Run.Result.RUNNING, -1, "", "", LOG);
        Server gone = kept(ended("2026-11-16T03:30:01", 40, 0), going);
        assertEquals(List.of(Trouble.Kind.CUT), kinds(gone.task()));
        Server there = kept(ended("2026-11-16T03:30:01", 40, 0), going);
        there.alive.add(new Alive(812, 812, "nell", at("2026-11-17T03:30:01"), Kept.words("cron-backup", "/opt/backup.sh")));
        assertEquals(Task.State.RUNNING, there.task().state());
        assertEquals(List.of(), kinds(there.task()));
    }

    @Test
    void oneThatGaveUpForTheOneBeforeDidNotFail() {
        Server server = new Server().crontab("30 3 * * * " + Kept.wrap("cron-backup", Single.wrap("cron-backup", "/opt/backup.sh"))
                + "\n").kept("cron-backup", ended("2026-11-16T03:30:01", 40, 0), ended("2026-11-17T03:30:01", 0, Single.GAVE_UP));
        server.from = at("2026-11-16T00:00:00");
        Task task = server.task();
        assertEquals(Task.State.OK, task.state());
        assertEquals(Run.Result.SKIPPED, task.runs().get(1).result());
        Server plain = kept(ended("2026-11-16T03:30:01", 40, 0), ended("2026-11-17T03:30:01", 0, Single.GAVE_UP));
        assertEquals(Task.State.FAILED, plain.task().state(), "without the lock, 75 is a code like another");
    }

    @Test
    void whatRunsIsToldByWhatCronStarted() {
        Server server = nightly();
        server.runs.add(new CronRun("nell", "/opt/backup.sh", at("2026-11-17T11:58:00"), null, 4210));
        server.alive.add(new Alive(4210, 4210, "nell", at("2026-11-17T11:58:00"), "/bin/sh -c /opt/backup.sh"));
        server.from = at("2026-11-17T11:00:00");
        assertEquals(Task.State.RUNNING, server.task().state());
        assertEquals(1, server.task().alive().size());
        server.alive.clear();
        server.alive.add(new Alive(4210, 4210, "alex", at("2026-11-17T11:58:00"), "/bin/sh -c /opt/backup.sh"));
        assertEquals(List.of(), server.task().alive(), "somebody else's is not it");
    }

    @Test
    void severalOfItAtOnceIsSaid() {
        Server server = new Server().crontab("*/5 * * * * /opt/slow.sh\n");
        server.from = at("2026-11-17T11:50:00");
        IntStream.range(0, 3).forEach(i -> server.alive.add(new Alive(100 + i, 100 + i, "nell", at("2026-11-17T11:4" + i + ":00"),
                "/bin/sh -c /opt/slow.sh")));
        Trouble piled = server.task().troubles().stream().filter(one -> one.kind() == Trouble.Kind.PILED).findFirst().orElseThrow();
        assertEquals(3, piled.count());
    }

    // What keeps it from running

    private static Trouble.Kind first(Server server) {
        Trouble trouble = server.task().trouble();
        return trouble == null ? null : trouble.kind();
    }

    @Test
    void whenCronDoesNotRunNoneOfItsLinesDoes() {
        Server stopped = nightly();
        stopped.host = new Host(Daemon.STOPPED, true, true, false, "", HOMES);
        assertEquals(Trouble.Kind.CRON_STOPPED, first(stopped));
        assertEquals(Task.State.NEVER, stopped.task().state());
        assertNull(stopped.task().next());
        Server unknown = nightly();
        unknown.host = new Host(Daemon.UNKNOWN, true, true, false, "", HOMES);
        assertFalse(kinds(unknown.task()).contains(Trouble.Kind.CRON_STOPPED), "nobody said it is stopped");
    }

    @Test
    void aFileDebianLeavesOutSaysWhy() {
        String line = "0 5 * * * nell /opt/x.sh\n";
        assertEquals(Trouble.Kind.FILE_NAME, first(new Server().file("/etc/cron.d/vacuum.cron", line, "644", "root", true)));
        assertEquals(Trouble.Kind.FILE_RIGHTS, first(new Server().file("/etc/cron.d/vacuum", line, "666", "root", true)));
        assertEquals(Trouble.Kind.FILE_END, first(new Server().file("/etc/cron.d/vacuum", line, "644", "root", false)));
        Trouble owner = new Server().file("/etc/cron.d/vacuum", line, "644", "nell", true).task().trouble();
        assertEquals(Trouble.Kind.FILE_RIGHTS, owner.kind());
        assertEquals("nell", owner.where());
        assertNotNull(new Server().file("/etc/cron.d/vacuum", line, "644", "root", true).task().next());
        Server rocky = new Server().file("/etc/cron.d/vacuum.cron", line, "644", "root", true);
        rocky.host = ROCKY;
        assertFalse(kinds(rocky.task()).contains(Trouble.Kind.FILE_NAME), "cronie takes a dot in the name");
        Server runnable = new Server().file("/etc/cron.d/vacuum", line, "755", "root", true);
        assertFalse(kinds(runnable.task()).contains(Trouble.Kind.FILE_RIGHTS));
        runnable.host = ROCKY;
        assertEquals(Trouble.Kind.FILE_RIGHTS, first(runnable), "and refuses one that may be run");
    }

    @Test
    void oneWrongLineTakesTheOthersWithItOnDebianOnly() {
        String text = "0 5 * * * nell /opt/x.sh\n0 25 * * * nell /opt/y.sh\n";
        Server debian = new Server().file("/etc/cron.d/shop", text, "644", "root", true);
        Trouble trouble = debian.task().trouble();
        assertEquals(Trouble.Kind.FILE_LINE, trouble.kind());
        assertEquals(2, trouble.count(), "the line that is wrong");
        assertEquals(Trouble.Kind.SCHEDULE, debian.tasks().get(1).trouble().kind());
        Server rocky = new Server().file("/etc/cron.d/shop", text, "644", "root", true);
        rocky.host = ROCKY;
        assertFalse(kinds(rocky.task()).contains(Trouble.Kind.FILE_LINE));
        assertEquals(Trouble.Kind.SCHEDULE, rocky.tasks().get(1).trouble().kind());
    }

    @Test
    void anAccountThatIsNotThereTakesTheWholeFileToo() {
        String text = "0 5 * * * nell /opt/x.sh\n0 6 * * * ghost /opt/y.sh\n";
        Server debian = new Server().file("/etc/cron.d/shop", text, "644", "root", true).sees(Need.Sort.USER, "ghost", Found.MISSING, "");
        assertEquals(List.of(Trouble.Kind.FILE_LINE), kinds(debian.task()).stream().filter(kind -> kind != Trouble.Kind.MISSED).toList());
        assertEquals(Trouble.Kind.NO_USER, debian.tasks().get(1).trouble().kind());
        Server paused = new Server().file("/etc/cron.d/shop", text.replace("0 6", "#kubo-off 0 6"), "644", "root", true)
                .sees(Need.Sort.USER, "ghost", Found.MISSING, "");
        assertFalse(kinds(paused.task()).contains(Trouble.Kind.FILE_LINE), "paused, it is a comment for cron");
    }

    @Test
    void whatALineNeedsAndIsNotThereIsNamed() {
        Server node = new Server().crontab("0 5 * * * node /srv/x.js\n").sees(Need.Sort.PROGRAM, "node", Found.MISSING, "/usr/local/bin");
        assertEquals(new Trouble(Trouble.Kind.NOT_FOUND, "node", "/usr/local/bin", -1), node.task().trouble());
        assertEquals(Trouble.Kind.GONE, first(nightly().sees(Need.Sort.FILE, "/opt/backup.sh", Found.MISSING, "")));
        assertEquals(Trouble.Kind.NOT_EXECUTABLE, first(nightly().sees(Need.Sort.FILE, "/opt/backup.sh", Found.NOT_EXECUTABLE, "")));
        assertEquals(Trouble.Kind.WINDOWS, first(nightly().sees(Need.Sort.FILE, "/opt/backup.sh", Found.WINDOWS, "")));
        assertEquals("zsh", nightly().sees(Need.Sort.FILE, "/opt/backup.sh", Found.NO_READER, "/usr/bin/zsh").task().trouble().what());
        Server given = new Server().crontab("30 3 * * * bash /opt/backup.sh\n").sees(Need.Sort.FILE, "/opt/backup.sh",
                Found.NOT_EXECUTABLE, "");
        assertFalse(kinds(given.task()).contains(Trouble.Kind.NOT_EXECUTABLE), "bash only has to read it");
        assertFalse(kinds(nightly().sees(Need.Sort.FILE, "/opt/backup.sh", Found.UNKNOWN, "").task()).contains(Trouble.Kind.GONE),
                "closed to this account: nobody can say");
    }

    @Test
    void whatCronStartsAndCannotRunStillHasItsHour() {
        Server gone = nightly().ran("/opt/backup.sh", "2026-11-16T03:30:01", "2026-11-17T03:30:01")
                .sees(Need.Sort.FILE, "/opt/backup.sh", Found.MISSING, "");
        gone.from = at("2026-11-16T00:00:00");
        Task task = gone.task();
        assertEquals(Trouble.Weight.BROKEN, task.trouble().weight());
        assertEquals(Task.State.FAILED, task.state());
        assertEquals(at("2026-11-18T03:30:00"), task.next(), "cron starts it all the same: never is for what it leaves out");
        assertEquals(2, task.coming(gone.report(), 2).size());
        gone.from = at("2026-11-15T00:00:00");
        assertEquals(List.of("2026-11-15T03:30 MISSED"), missing(gone.task()));

        Server failed = kept(ended("2026-11-16T03:30:01", 1, 127), ended("2026-11-17T03:30:01", 1, 127))
                .sees(Need.Sort.FILE, "/opt/backup.sh", Found.MISSING, "");
        assertEquals(List.of(Trouble.Kind.GONE), kinds(failed.task()), "that it failed is the consequence, and is not said twice");

        Server left = new Server().file("/etc/cron.d/vacuum.cron", "0 5 * * * nell /opt/x.sh\n", "644", "root", true)
                .sees(Need.Sort.FILE, "/opt/x.sh", Found.MISSING, "");
        assertEquals(List.of(Trouble.Kind.FILE_NAME, Trouble.Kind.GONE), kinds(left.task()));
        assertEquals(Task.State.NEVER, left.task().state());
        assertNull(left.task().next());
    }

    @Test
    void aRunListenedToFromHereGoesOnUntilItsEndIsHeard() {
        Server server = nightly();
        server.from = at("2026-11-17T11:00:00");
        Run going = new Run(at("2026-11-17T11:50:00"), null, Run.Result.RUNNING, -1, "", "", "");
        TasksReport read = server.report();
        TasksReport heard = read.with(read.found().heard(Map.of("cron-backup", going)));
        Task task = Task.of(heard).get(0);
        assertEquals(Task.State.RUNNING, task.state(), "nothing on the server says so, and it is known here");
        assertEquals(going, task.last());
        Run over = new Run(going.at(), going.at().plusSeconds(4), Run.Result.OK, 0, "", "", "");
        Task after = Task.of(heard.with(heard.found().heard(Map.of("cron-backup", over)))).get(0);
        assertEquals(List.of(over), after.runs(), "the same run, that has ended");
        assertEquals(Task.State.OK, after.state());
    }

    @Test
    void aProgramItsScriptCallsIsLookedForWhereCronLooks() {
        Server server = nightly().ran("/opt/backup.sh", "2026-11-17T03:30:01").sees(Need.Sort.PROGRAM, "node", Found.MISSING, "/usr/local/bin")
                .sees(Need.Sort.PROGRAM, "nowhere", Found.MISSING, "");
        server.from = at("2026-11-17T00:00:00");
        server.scripts.put("/opt/backup.sh", "#!/bin/sh\nset -e\nnode /srv/x.js\nnowhere\n");
        assertEquals(new Trouble(Trouble.Kind.CALLS, "node", "/usr/local/bin", 3), server.task().trouble());
        assertEquals(1, server.task().troubles().size(), "a line that may never be reached accuses nobody");
        server.scripts.put("/opt/backup.sh", "#!/bin/sh\nPATH=/usr/local/bin:$PATH\nnode /srv/x.js\n");
        assertEquals(List.of(), kinds(server.task()), "it says itself where to look");
        Server fine = kept(ended("2026-11-16T03:30:01", 4, 0), ended("2026-11-17T03:30:01", 4, 0)).sees(Need.Sort.PROGRAM, "node",
                Found.MISSING, "/usr/local/bin");
        fine.scripts.put("/opt/backup.sh", "#!/bin/sh\nnode /srv/x.js\n");
        assertEquals(List.of(), kinds(fine.task()), "it ended well: it does without it");
    }

    @Test
    void theScriptsAFolderLeavesOutAreNamed() {
        Server server = new Server().file("/etc/crontab", "25 6 * * * root cd / && run-parts --report /etc/cron.daily\n", "644", "root",
                true);
        server.from = null;
        server.folders.add(new Folder("daily", "/etc/cron.daily", List.of(new Script("logrotate", true, true, true),
                new Script("clean.sh", false, true, false), new Script("notes", false, false, false))));
        Task task = server.task();
        assertEquals(new Trouble(Trouble.Kind.SCRIPTS, "clean.sh, notes", "/etc/cron.daily", 2), task.trouble());
        assertFalse(task.system(), "one of its scripts is somebody's");
        assertEquals("cron.daily", task.title());
        assertEquals(1, task.doing().steps().size());
    }

    @Test
    void aBackupThatSavedNothingIsSaid() {
        Server server = new Server().crontab("30 3 * * * pg_dump shop | gzip > /srv/shop.sql.gz\n")
                .ran("pg_dump shop | gzip > /srv/shop.sql.gz", "2026-11-17T03:30:01");
        server.from = at("2026-11-17T00:00:00");
        server.facts.put("/srv/shop.sql.gz", new Fact(Fact.Kind.FILE, "/srv/shop.sql.gz", 20, at("2026-11-17T03:30:01"), 1));
        assertEquals(new Trouble(Trouble.Kind.EMPTY, "/srv/shop.sql.gz", "", 20), server.task().trouble());
    }

    // The rest

    @Test
    void whatIsPausedHasNothingWrongWithIt() {
        Server server = new Server().crontab("#kubo-off 0 5 * * * node /srv/x.js\n").sees(Need.Sort.PROGRAM, "node", Found.MISSING, "/usr/local/bin");
        assertTrue(server.task().off());
        assertEquals(List.of(), kinds(server.task()));
        assertNull(server.task().next());
    }

    @Test
    void theSameLineTwiceIsTwoTasks() {
        List<Task> tasks = new Server().crontab("0 5 * * * /opt/x.sh\n0 5 * * * /opt/x.sh\n").tasks();
        assertEquals(2, tasks.stream().map(Task::key).distinct().count());
    }

    @Test
    void aTaskIsTheSameWhetherItsRunsAreKeptOrNot() {
        assertEquals(nightly().task().key(), new Server().crontab(KEPT).task().key(), "it stays picked once its results are kept");
        assertEquals("cron-backup", new Server().crontab(KEPT).task().journal());
        assertEquals("cron-backup", nightly().task().journal(), "a run by hand has the same name");
    }
}
