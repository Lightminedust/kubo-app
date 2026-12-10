package com.kubo.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TasksTest {

    private static final ZoneOffset PARIS = ZoneOffset.ofHours(1);

    private static Instant at(String local) {
        return LocalDateTime.parse(local).toInstant(PARIS);
    }

    // Schedules

    @Test
    void theNextRunIsReadOnTheServersClock() {
        CronSchedule nightly = CronSchedule.parse("30 3 * * *");
        assertEquals(at("2026-11-18T03:30:00"), nightly.next(at("2026-11-17T12:00:00"), PARIS));
        assertEquals(at("2026-11-17T03:30:00"), nightly.previous(at("2026-11-17T12:00:00"), PARIS, 8));
        assertEquals("every day at 03:30", nightly.words());
    }

    @Test
    void stepsListsRangesAndNamesAreUnderstood() {
        assertEquals("every 5 minutes", CronSchedule.parse("*/5 * * * *").words());
        assertEquals("every hour at :15", CronSchedule.parse("15 * * * *").words());
        assertEquals("mondays, fridays at 04:30", CronSchedule.parse("30 4 * * 1,5").words());
        assertEquals("the 1st of every month at 00:00", CronSchedule.parse("@monthly").words());
        assertEquals("sundays at 02:00", CronSchedule.parse("0 2 * * 7").words(), "7 is Sunday too");
        CronSchedule weekdays = CronSchedule.parse("0 9 * * mon-fri");
        assertEquals(at("2026-11-23T09:00:00"), weekdays.next(at("2026-11-21T10:00:00"), PARIS), "after a saturday");
        assertEquals(4, CronSchedule.parse("0 */6 * * *").between(at("2026-11-17T00:00:00"),
                at("2026-11-17T23:59:00"), PARIS, 100).size());
    }

    @Test
    void whenBothDayFieldsAreSetEitherOneIsEnough() {
        // Cron's own rule: the 1st of the month, and every monday.
        CronSchedule either = CronSchedule.parse("0 6 1 * 1");
        assertTrue(either.matches(LocalDateTime.parse("2026-11-16T06:00:00")), "a monday");
        assertTrue(either.matches(LocalDateTime.parse("2026-12-01T06:00:00")), "the 1st");
        assertFalse(either.matches(LocalDateTime.parse("2026-11-17T06:00:00")));
    }

    @Test
    void whatCronWouldRefuseIsSaidInWords() {
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("61 * * * *"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("* * *"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("*/0 * * * *"));
        assertTrue(CronSchedule.parse("@reboot").atReboot());
        assertNull(CronSchedule.parse("@reboot").next(Instant.now(), PARIS));
        assertEquals("at every boot", CronSchedule.parse("@reboot").words());
    }

    // Sources

    private static final String CRONTAB = """
            MAILTO=""
            # nightly backup
            30 3 * * * /opt/backup/run.sh --full >> /var/log/backup.log 2>&1

            */5 * * * * /usr/bin/php /var/www/app/artisan schedule:run
            #kubo-off 0 4 * * 1 /usr/local/bin/cleanup.sh
            # 0 5 * * * /usr/local/bin/old.sh
            """;

    @Test
    void aCrontabGivesItsLinesNamedByTheCommentAboveThem() {
        List<CronJob> jobs = TaskCommands.parseSource(new CronSource(CronSource.Kind.USER, "xana", CRONTAB));
        assertEquals(3, jobs.size(), "a commented-out line is a comment, a line Kubo turned off is a job");
        assertEquals("nightly backup", jobs.get(0).title());
        assertEquals("/opt/backup/run.sh --full >> /var/log/backup.log 2>&1", jobs.get(0).command());
        assertEquals("xana", jobs.get(0).user());
        assertEquals("", jobs.get(1).title());
        assertTrue(jobs.get(2).off());
        assertEquals("0 4 * * 1", jobs.get(2).schedule());
    }

    @Test
    void aSystemFileNamesTheUserOfEachLine() {
        String crontab = """
                SHELL=/bin/sh
                17 *\t* * *\troot\tcd / && run-parts --report /etc/cron.hourly
                25 6\t* * *\troot\ttest -x /usr/sbin/anacron || ( cd / && run-parts --report /etc/cron.daily )
                @reboot www-data /usr/local/bin/warm-cache
                """;
        List<CronJob> jobs = TaskCommands.parseSource(new CronSource(CronSource.Kind.FILE, "/etc/crontab", crontab));
        assertEquals(3, jobs.size());
        assertEquals("root", jobs.get(0).user());
        assertEquals("www-data", jobs.get(2).user());
        assertEquals("@reboot", jobs.get(2).schedule());
        assertEquals("cron.hourly", Task.nameOf(jobs.get(0).command()));
        assertEquals("cron.daily", Task.nameOf(jobs.get(1).command()));
        assertEquals("run.sh", Task.nameOf("/opt/backup/run.sh --full"));
        assertEquals("e2scrub_all", Task.nameOf(
                "test -e /run/systemd/system || SERVICE_MODE=1 /sbin/e2scrub_all -A -r"), "the test is not the task");
        assertEquals("artisan", Task.nameOf("cd /var/www && /usr/bin/php artisan"), "the first word after cd is php");
    }

    @Test
    void theReadingIsCutIntoItsSectionsAndFiles() {
        String output = """
                @@now
                1763380800
                +0100
                @@login
                xana
                @@me
                root
                @@crontab
                no crontab for root

                @@spool
                @@@ xana
                30 3 * * * /opt/backup/run.sh

                @@system
                @@@ /etc/cron.d/certs
                0 */12 * * * root /usr/local/bin/renew

                @@periodic
                daily /etc/cron.daily/logrotate
                @@timers
                apt-daily.timer loaded active waiting Daily apt download activities
                logrotate.timer loaded active waiting Daily rotation of log files
                @@end
                """;
        assertEquals(Instant.ofEpochSecond(1763380800L), TaskCommands.now(output));
        assertEquals(PARIS, TaskCommands.offset(output));
        assertEquals("", TaskCommands.ownCrontab(output));
        Map<String, String> spool = TaskCommands.files(TaskCommands.section(output, "spool"));
        assertEquals("30 3 * * * /opt/backup/run.sh\n", spool.get("xana"));
        assertTrue(TaskCommands.files(TaskCommands.section(output, "system")).containsKey("/etc/cron.d/certs"));
        assertEquals(List.of("apt-daily.timer", "logrotate.timer"), TaskCommands.timerNames(output));
    }

    @Test
    void aCrontabReadInTheSpoolLosesTheHeaderCrontabListLeavesOut() {
        String spool = "# DO NOT EDIT THIS FILE - edit the master and reinstall.\n"
                + "# (/tmp/crontab.Ab12Cd installed on Thu Dec 10 03:40:01 2026)\n"
                + "# (Cron version -- $Id: crontab.c,v 2.13 1994/01/17 03:20:37 vixie Exp $)\n"
                + "# backup.sh\n30 2 * * * bash /home/deploy/jobs/backup.sh\n";
        assertEquals("# backup.sh\n30 2 * * * bash /home/deploy/jobs/backup.sh\n", TaskCommands.withoutHeader(spool));
        assertEquals("# my own note\n0 1 * * * x\n", TaskCommands.withoutHeader("# my own note\n0 1 * * * x\n"));
        String jobs = TaskCommands.withoutHeader(spool);
        String paused = TaskCommands.withLine(jobs, 1, TaskCommands.Change.OFF);
        assertTrue(paused.contains(CronJob.OFF + "30 2 * * *"), paused);
    }

    // Runs

    @Test
    void runsAreReadFromTheJournalAndAMissingOneIsNamed() {
        Instant now = at("2026-11-17T12:00:00");
        String log = "@@journal\n"
                + now.minusSeconds(3 * 86_400 + 8 * 3600 + 1800).getEpochSecond() + ".204551 vps CRON[811]: (xana) CMD (/opt/backup/run.sh)\n"
                + now.minusSeconds(2 * 86_400 + 8 * 3600 + 1800).getEpochSecond() + ".118000 vps CRON[902]: (xana) CMD (/opt/backup/run.sh)\n"
                + "@@syslog\n@@end\n";
        List<CronRun> runs = TaskCommands.parseRuns(log, now, PARIS);
        assertEquals(2, runs.size());
        assertEquals(at("2026-11-14T03:30:00"), runs.get(0).at());

        CronSource source = new CronSource(CronSource.Kind.USER, "xana", "30 3 * * * /opt/backup/run.sh\n");
        CronJob job = TaskCommands.parseSource(source).get(0);
        TasksReport report = new TasksReport(now, PARIS, "xana", List.of(source), List.of(job), List.of(), runs,
                runs.get(0).at(), false, List.of(), List.of());
        Task task = Task.of(report).get(0);
        assertEquals(Task.State.MISSED, task.state(), "the 16th and the 17th were due and not seen");
        assertEquals(List.of(at("2026-11-16T03:30:00"), at("2026-11-17T03:30:00")), task.missed());
        assertEquals(at("2026-11-15T03:30:00"), task.last());
        assertEquals(at("2026-11-18T03:30:00"), task.next());
    }

    @Test
    void withoutALogNothingIsCalledMissed() {
        Instant now = at("2026-11-17T12:00:00");
        CronSource source = new CronSource(CronSource.Kind.USER, "xana", "30 3 * * * /opt/backup/run.sh\n");
        TasksReport report = new TasksReport(now, PARIS, "xana", List.of(source), TaskCommands.parseSource(source),
                List.of(), List.of(), null, true, List.of(), List.of());
        Task task = Task.of(report).get(0);
        assertEquals(Task.State.UNCHECKED, task.state());
        assertTrue(task.missed().isEmpty());
    }

    @Test
    void aTimerSaysWhenItRunsAndHowItsServiceEnded() {
        String shown = """
                Id=backup.timer
                Description=Nightly backup
                Unit=backup.service
                NextElapseUSecRealtime=Wed 2026-11-18 03:00:00 CET
                LastTriggerUSec=Tue 2026-11-17 03:00:04 CET
                TimersCalendar={ OnCalendar=*-*-* 03:00:00 ; next_elapse=Wed 2026-11-18 03:00:00 CET }
                TimersMonotonic=
                ActiveState=active
                UnitFileState=enabled

                Id=backup.service
                ActiveState=failed
                SubState=failed
                Result=exit-code
                ExecMainStatus=2
                ExecStart={ path=/opt/backup/run.sh ; argv[]=/opt/backup/run.sh --full ; ignore_errors=no }
                """;
        Map<String, Map<String, String>> units = TaskCommands.parseShow(shown);
        TimerTask timer = TaskCommands.timer(units.get("backup.timer"), units.get("backup.service"), PARIS);
        assertEquals(at("2026-11-18T03:00:00"), timer.next());
        assertEquals("*-*-* 03:00:00", timer.schedule());
        assertEquals("/opt/backup/run.sh --full", timer.command());
        assertTrue(timer.failed());
        Task task = Task.of(new TasksReport(Instant.now(), PARIS, "xana", List.of(), List.of(), List.of(timer),
                List.of(), null, false, List.of(), List.of())).get(0);
        assertEquals(Task.State.FAILED, task.state());
        assertEquals("every day at 03:00", task.when());
    }

    // Changes

    @Test
    void aLineIsTurnedOffOnAndDeletedLeavingTheRestAsItWas() {
        CronSource source = new CronSource(CronSource.Kind.USER, "xana", CRONTAB);
        CronJob backup = TaskCommands.parseSource(source).get(0);
        String off = TaskCommands.withLine(CRONTAB, backup.line(), TaskCommands.Change.OFF);
        assertTrue(off.contains("#kubo-off 30 3 * * * /opt/backup/run.sh"));
        assertTrue(off.contains("*/5 * * * * /usr/bin/php"), "the other lines stay");
        String on = TaskCommands.withLine(off, backup.line(), TaskCommands.Change.ON);
        assertEquals(CRONTAB.strip(), on.strip());
        String gone = TaskCommands.withLine(CRONTAB, backup.line(), TaskCommands.Change.DELETE);
        assertFalse(gone.contains("run.sh"));
        assertFalse(gone.contains("nightly backup"), "its name goes with it");
        assertTrue(gone.contains("MAILTO"));
    }

    @Test
    void aNewLineIsWrittenWithItsNameAndWhatCronWouldRefuseIsNot() {
        String added = TaskCommands.withAdded("", "rotate", TaskCommands.line("0 2 * * *", "/usr/local/bin/rotate"));
        assertEquals("# rotate\n0 2 * * * /usr/local/bin/rotate\n", added);
        assertTrue(TaskCommands.problem("0 25 * * *", "/bin/true", "x").contains("hour"));
        assertEquals("the command stays on one line", TaskCommands.problem("@daily", "a\nb", ""));
        assertNull(TaskCommands.problem("@daily", "/bin/true", "x"));
    }

    @Test
    void namesFromTheServerAreCheckedBeforeTheyAreSent() {
        assertEquals("runuser -u 'www-data' -- /bin/sh -c '/usr/local/bin/warm'",
                TaskCommands.runCron("www-data", "/usr/local/bin/warm", true));
        assertThrows(IllegalArgumentException.class, () -> TaskCommands.runCron("x; rm -rf /", "true", true));
        assertThrows(IllegalArgumentException.class, () -> TaskCommands.runService("a b.service"));
        assertThrows(IllegalArgumentException.class, () -> TaskCommands.writeFile("/etc/passwd"));
        assertEquals("cat > '/etc/cron.d/certs' && chmod 644 '/etc/cron.d/certs'", TaskCommands.writeFile("/etc/cron.d/certs"));
        assertTrue(new CronJob(new CronSource(CronSource.Kind.USER, "x", ""), 0, "x", "@daily", "date +%F", "", false)
                .usesPercent());
    }
}
