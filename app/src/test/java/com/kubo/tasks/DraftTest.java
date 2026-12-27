package com.kubo.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Single;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftTest {

    private static final CronSchedule NIGHT = CronSchedule.parse("0 3 * * *");

    private static Draft draft(String title, String command, boolean kept, boolean single) {
        return new Draft(title, "nell", NIGHT, command, kept, single);
    }

    private static TasksReport report(String text) {
        CronSource source = new CronSource(CronSource.Kind.USER, "nell", text);
        return new TasksReport(Instant.parse("2026-12-24T08:41:00Z"), ZoneOffset.ofHours(1), "nell", new TasksReport.Host(
                TasksReport.Daemon.RUNNING, true, true, false, "", Map.of("nell", "/home/nell")), List.of(source), Crontab.jobs(source),
                List.of(), List.of(), Findings.NONE, List.of());
    }

    @Test
    void theLineIsWrittenWithWhatWasChosen() {
        assertEquals("0 3 * * * /opt/x.sh", draft("", "/opt/x.sh", false, false).line("cron-x", CronSource.Kind.USER));
        assertEquals("0 3 * * * nell /opt/x.sh", draft("", "/opt/x.sh", false, false).line("cron-x", CronSource.Kind.FILE));
        String both = draft("", "/opt/x.sh", true, true).written("cron-x");
        assertEquals("/opt/x.sh", Single.bare(Kept.read(both).command()));
        assertTrue(both.startsWith("systemd-cat -t cron-x "), "what it writes when it gives up is kept too");
    }

    @Test
    void aLineOfTheServerIsReadBackAsItWasChosen() {
        for (boolean kept : new boolean[]{true, false}) {
            for (boolean single : new boolean[]{true, false}) {
                Draft made = draft("stock", "cd /srv/shop && ./stock.sh", kept, single);
                CronJob job = report("# stock\n" + made.line("cron-stock", CronSource.Kind.USER) + "\n").cron().get(0);
                assertEquals(made, Draft.of(job));
            }
        }
    }

    @Test
    void itsRunsHaveANameNoOtherLineHas() {
        TasksReport report = report("# stock\n0 1 * * * " + Kept.wrap("cron-stock", "/opt/stock.sh") + "\n");
        assertEquals("cron-stock-2", draft("Stock", "/opt/other.sh", true, false).name(report, null));
        assertEquals("cron-other", draft("", "/opt/other.sh", true, false).name(report, null));
        assertEquals("cron-stock", draft("a new title", "/opt/stock.sh", true, false).name(report, report.cron().get(0)),
                "the one it had, so that its past stays with it");
    }

    @Test
    void keepingResultsDoesNotThrowThemAway() {
        assertEquals("/opt/x.sh", draft("", "/opt/x.sh > /dev/null 2>&1", false, false).keeping(true).command());
        assertEquals("/opt/x.sh", draft("", "/opt/x.sh &>/dev/null", false, false).keeping(true).command());
        assertEquals("/opt/x.sh > /dev/null", draft("", "/opt/x.sh > /dev/null", false, false).keeping(true).command(),
                "its errors were kept already");
        assertEquals("/opt/x.sh >> /var/log/x.log 2>&1", draft("", "/opt/x.sh >> /var/log/x.log 2>&1", false, false).keeping(true).command());
        assertTrue(draft("", "/opt/x.sh > /dev/null 2>&1", false, false).thrown());
        assertFalse(draft("", "/opt/x.sh", false, false).thrown());
    }

    @Test
    void whatCannotBeWrittenSaysWhy() {
        assertNotNull(draft("", " ", false, false).problem("cron-x"));
        assertNull(draft("", "/opt/x.sh", true, true).problem("cron-x"));
        assertNotNull(draft("", "echo " + "x".repeat(1_000), true, false).problem("cron-x"), "Debian's cron cuts a longer line in two");
    }

    @Test
    void theTaskItWouldBeIsKnownBeforeItIsWritten() {
        Task task = TaskService.drafted(report("PATH=/opt/node/bin:/usr/bin\n"), draft("digest", "node /srv/x.js", false, false), null);
        assertEquals("digest", task.title());
        assertEquals("/opt/node/bin:/usr/bin", task.cron().env().get("PATH"), "what the crontab sets for its lines is set for it");
        assertEquals(Instant.parse("2026-12-25T02:00:00Z"), task.next());
        assertEquals("cron-digest", task.journal());
    }
}
