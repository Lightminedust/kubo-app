package com.kubo.apps;

import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What happened to an application, read in the journals PM2 7 and supervisor 4 really wrote. */
class LifeCommandsTest {

    private static final LocalDateTime BOOTED = LocalDateTime.parse("2026-12-20T09:59:40");

    private static String at(String time, String said) {
        return "2026-12-20T" + time + ": PM2 log: " + said + "\n";
    }

    private static String starts(String time, String process) {
        return at(time, "App [" + process + "] starting in -fork mode-") + at(time, "App [" + process + "] online");
    }

    private static String ends(String time, String process, int code, String signal) {
        return at(time, "App [" + process + "] exited with code [" + code + "] via signal [" + signal + "]");
    }

    private static String stops(String time, String name, String id) {
        return at(time, "Stopping app:" + name + " id:" + id) + ends(time, name + ":" + id, 0, "SIGINT")
                + at(time, "pid=302 msg=process tree killed (1 pids)");
    }

    private static final String DAEMON = "--- New PM2 Daemon started ----------------------------------------------------";

    private static AppLife life(String app, String journal) {
        return LifeCommands.life(Set.of(app), LifeCommands.parsePm2(journal), BOOTED);
    }

    private static List<Kind> kinds(AppLife life) {
        return life.moments().stream().map(Moment::kind).toList();
    }

    @Test
    void anApplicationThatEndsUnaskedFell() {
        AppLife life = life("web", at("10:00:00", DAEMON) + starts("10:00:01", "web:0") + ends("14:02:10", "web:0", 1, "SIGINT")
                + starts("14:02:10", "web:0") + ends("18:30:00", "web:0", 0, "SIGKILL") + starts("18:30:01", "web:0"));
        assertEquals(List.of(Kind.STARTED, Kind.FELL, Kind.FELL), kinds(life));
        Moment first = life.moments().get(1);
        assertEquals(1, first.code());
        assertEquals("", first.signal(), "PM2 writes SIGINT when no signal ended it");
        assertTrue(first.up());
        assertEquals("SIGKILL", life.trouble().signal());
        assertEquals(1, life.falls(LocalDateTime.parse("2026-12-20T15:00:00")));
        assertFalse(life.cut());
    }

    @Test
    void oneThatFallsUntilPm2GivesUpIsOneTrouble() {
        StringBuilder journal = new StringBuilder(at("10:00:00", DAEMON) + starts("10:00:01", "worker:6"));
        for (int i = 0; i < 16; i++) {
            journal.append(ends("10:00:02", "worker:6", 1, "SIGINT"));
            if (i < 15) {
                journal.append(starts("10:00:02", "worker:6"));
            }
        }
        journal.append(at("10:00:02", "Script /srv/worker.js had too many unstable restarts (16). Stopped. \"errored\""));
        AppLife life = life("worker", journal.toString());
        assertEquals(List.of(Kind.STARTED, Kind.GIVEN_UP), kinds(life));
        Moment last = life.moments().get(1);
        assertEquals(16, last.count());
        assertEquals(1, last.code());
        assertFalse(last.up());
    }

    @Test
    void whatWasAskedIsNotAFall() {
        AppLife life = life("web", at("10:00:00", DAEMON) + starts("10:00:01", "web:0") + stops("11:00:00", "web", "0")
                + starts("11:00:00", "web:0") + stops("12:00:00", "web", "0") + starts("13:00:00", "web:0")
                + stops("14:00:00", "web", "0"));
        assertEquals(List.of(Kind.STARTED, Kind.RESTARTED, Kind.STOPPED, Kind.STARTED, Kind.STOPPED), kinds(life));
        assertFalse(life.moments().get(4).up());
        assertNull(life.trouble());
    }

    @Test
    void theReasonOfARestartIsTheLineBeforeIt() {
        AppLife life = life("img", at("10:00:00", DAEMON) + starts("10:00:01", "img:7")
                + at("11:00:00", "[PM2][WORKER] Process 7 restarted because it exceeds --max-memory-restart value "
                + "(current_memory=414699520 max_memory_limit=94371840 [octets])")
                + at("11:00:00", "Process 7 in a stopped status, starting it")
                + stops("11:00:00", "img", "7") + starts("11:00:00", "img:7")
                + at("12:00:00", "Change detected on path app.js for app img - restarting")
                + stops("12:00:00", "img", "7") + starts("12:00:00", "img:7"));
        assertEquals(List.of(Kind.STARTED, Kind.TOO_BIG, Kind.CHANGED), kinds(life));
    }

    @Test
    void theProcessesOfAClusterDoOneThingTogether() {
        StringBuilder journal = new StringBuilder(at("10:00:00", DAEMON));
        for (int id = 0; id < 4; id++) {
            journal.append(starts("10:00:01", "api:" + id));
        }
        // A reload: the new one starts before the one it replaces is stopped.
        for (int id = 0; id < 4; id++) {
            journal.append(starts("11:00:0" + id, "api:" + id)).append(at("11:00:0" + id, "-reload- New worker listening"))
                    .append(stops("11:00:0" + id, "api", "_old_" + id));
        }
        // One of them is taken away: the application goes on.
        journal.append(stops("12:00:00", "api", "3"));
        // A restart of the three others, one after the other.
        for (int id = 0; id < 3; id++) {
            journal.append(stops("13:00:0" + id, "api", "" + id)).append(starts("13:00:0" + id, "api:" + id));
        }
        AppLife life = life("api", journal.toString());
        assertEquals(List.of(Kind.STARTED, Kind.RELOADED, Kind.RESTARTED), kinds(life));
        assertEquals(4, life.moments().get(1).processes());
        assertEquals(1, life.moments().get(1).count());
        assertEquals(3, life.moments().get(2).processes());
        assertEquals(1, life.moments().get(2).count());
    }

    @Test
    void aRestartOfTheServerIsToldFromOneOfPm2() {
        String journal = at("08:00:00", DAEMON) + starts("08:00:01", "web:0") + starts("08:00:01", "old:1")
                + stops("08:30:00", "old", "1")
                + stops("09:59:00", "web", "0") + at("09:59:01", "PM2 successfully stopped")
                + at("10:00:00", DAEMON) + starts("10:00:01", "web:0")
                + at("10:04:00", "pm2 has been killed by signal, dumping process list before exit...")
                + stops("10:04:00", "web", "0")
                + at("10:04:05", DAEMON) + starts("10:04:06", "web:0");
        assertEquals(List.of(Kind.STARTED, Kind.REBOOTED, Kind.RETURNED), kinds(life("web", journal)));
        assertEquals(List.of(Kind.STARTED, Kind.STOPPED), kinds(life("old", journal)));
        // Without the hour of the last start of the server, only the manager is spoken of.
        assertEquals(List.of(Kind.STARTED, Kind.RETURNED, Kind.RETURNED), kinds(LifeCommands.life(Set.of("web"),
                LifeCommands.parsePm2(journal), null)));
    }

    @Test
    void oneStartedByHandRightAfterTheServerIsNotSaidToComeBackWithIt() {
        String before = starts("08:00:00", "web:0") + starts("08:00:01", "old:1") + stops("08:10:00", "old", "1");
        String journal = before + at("10:00:20", DAEMON) + starts("10:00:21", "web:0") + starts("10:01:30", "old:1");
        assertEquals(List.of(Kind.STARTED, Kind.STOPPED, Kind.STARTED), kinds(life("old", journal)));
        assertEquals(List.of(Kind.STARTED, Kind.REBOOTED), kinds(life("web", journal)));

        // A slow server is still going through its list a minute later.
        String slow = before + at("10:00:20", DAEMON) + starts("10:00:36", "web:0") + starts("10:00:52", "api:2")
                + starts("10:01:08", "old:1");
        assertEquals(List.of(Kind.STARTED, Kind.STOPPED, Kind.REBOOTED), kinds(life("old", slow)));

        // One that keeps falling does not make the list any longer.
        StringBuilder loop = new StringBuilder(before + at("10:00:20", DAEMON) + starts("10:00:21", "web:0"));
        for (int second = 25; second < 60; second += 10) {
            loop.append(ends("10:00:" + second, "web:0", 1, "SIGINT")).append(starts("10:00:" + (second + 1), "web:0"));
        }
        assertEquals(List.of(Kind.STARTED, Kind.STOPPED, Kind.STARTED), kinds(life("old", loop + starts("10:01:05", "old:1"))));
    }

    @Test
    void aServerThatWasCutOffLeavesNoLineBehind() {
        AppLife life = life("web", at("08:00:00", DAEMON) + starts("08:00:01", "web:0")
                + at("10:00:00", DAEMON) + starts("10:00:01", "web:3"));
        assertEquals(List.of(Kind.STARTED, Kind.REBOOTED), kinds(life));
    }

    @Test
    void anOlderPm2NamesItsProcessesOtherwise() {
        AppLife life = life("web", at("08:00:01", "App [web:0] starting in -fork mode-")
                + at("09:00:00", "App [web] with id [0] and pid [1234], exited with code [1] via signal [SIGINT]"));
        assertEquals(List.of(Kind.STARTED, Kind.FELL), kinds(life));
        assertFalse(life.moments().get(1).up());
    }

    @Test
    void aLongLifeIsToldInAFewMoments() {
        List<Moment> moments = new ArrayList<>();
        LocalDateTime start = LocalDateTime.parse("2026-12-01T00:00:00");
        moments.add(new Moment(Kind.STARTED, start, start, 1, 1, 0, "", true));
        for (int day = 1; day <= 10; day++) {
            LocalDateTime when = start.plusDays(day);
            moments.add(new Moment(day == 5 ? Kind.RESTARTED : Kind.FELL, when, when, 2, 1, 1, "", true));
        }
        AppLife told = new AppLife(moments, false).told(4);
        assertEquals(List.of(Kind.STARTED, Kind.FELL, Kind.RESTARTED, Kind.FELL), kinds(told));
        assertEquals(8, told.moments().get(1).count());
        assertEquals(start.plusDays(4), told.moments().get(1).last());
        assertFalse(told.cut());
        // What cannot be told with something like it goes, the oldest first.
        AppLife less = new AppLife(moments, false).told(2);
        assertEquals(List.of(Kind.RESTARTED, Kind.FELL), kinds(less));
        assertTrue(less.cut());
    }

    @Test
    void supervisorTellsTheSameStory() {
        String journal = String.join("\n",
                "2026-12-20 10:00:00,100 INFO supervisord started with pid 31",
                "2026-12-20 10:00:01,867 INFO spawned: 'queue' with pid 32",
                "2026-12-20 10:00:01,869 INFO spawned: 'report' with pid 33",
                "2026-12-20 10:00:02,869 INFO success: queue entered RUNNING state, process has stayed up for > than 1 seconds (startsecs)",
                "2026-12-20 10:00:02,950 WARN exited: report (exit status 3; not expected)",
                "2026-12-20 10:00:04,955 INFO spawned: 'report' with pid 66",
                "2026-12-20 10:00:04,985 WARN exited: report (exit status 3; not expected)",
                "2026-12-20 10:00:05,986 INFO gave up: report entered FATAL state, too many start retries too quickly",
                "2026-12-20 11:00:00,100 INFO waiting for queue to stop",
                "2026-12-20 11:00:00,150 INFO stopped: queue (terminated by SIGTERM)",
                "2026-12-20 11:00:00,200 INFO spawned: 'queue' with pid 80",
                "2026-12-20 12:00:00,200 WARN exited: queue (terminated by SIGKILL; not expected)",
                "2026-12-20 12:00:01,200 INFO spawned: 'queue' with pid 81",
                "2026-12-20 13:00:00,000 WARN received SIGTERM indicating exit request",
                "2026-12-20 13:00:00,100 INFO waiting for queue to die",
                "2026-12-20 13:00:00,150 INFO stopped: queue (terminated by SIGTERM)",
                "2026-12-20 13:00:05,100 INFO supervisord started with pid 700",
                "2026-12-20 13:00:06,867 INFO spawned: 'queue' with pid 702");
        AppLife queue = LifeCommands.life(Set.of("queue"), LifeCommands.parseSupervisor(journal), BOOTED);
        assertEquals(List.of(Kind.STARTED, Kind.RESTARTED, Kind.FELL, Kind.RETURNED), kinds(queue));
        assertEquals("SIGKILL", queue.moments().get(2).signal());
        AppLife report = LifeCommands.life(Set.of("report"), LifeCommands.parseSupervisor(journal), BOOTED);
        assertEquals(List.of(Kind.STARTED, Kind.GIVEN_UP), kinds(report));
        assertEquals(2, report.moments().get(1).count());
        assertEquals(3, report.moments().get(1).code());
    }

    @Test
    void whatSupervisorStartsByItselfIsRead() {
        assertEquals(Map.of("queue", true, "seasonal", false, "worker:worker_00", true), LifeCommands.parseAutostart(
                "queue                            in use    auto      999:999\n"
                        + "seasonal                         in use    manual    999:999\n"
                        + "worker:worker_00                 avail     auto      999:999\n"
                        + "error: <class 'PermissionError'>, [Errno 13] Permission denied: file: /usr/lib/python3/client.py"));
    }

    @Test
    void theClockAndTheLengthOfTheJournalComeWithIt() {
        String output = "@@clock\n2026-12-24T03:10:00 +0100\n@@booted\n2026-12-20T09:59:40\n@@size\n22514\n@@life\n@@end\n";
        assertEquals(22514, LifeCommands.size(output));
        assertEquals(ZoneOffset.ofHours(1), LifeCommands.clock(output).getOffset());
        assertEquals(BOOTED, LifeCommands.booted(output));
        assertNull(LifeCommands.clock("sh: date: not found"));
        assertNull(LifeCommands.booted("@@booted\n@@end\n"));
        assertEquals(0, LifeCommands.size(""));
        assertTrue(LifeCommands.pm2(500).contains("-ge 500 ]; then tail -c +501 "));
    }
}
