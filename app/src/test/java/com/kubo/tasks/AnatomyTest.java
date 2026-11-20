package com.kubo.tasks;

import com.kubo.model.tasks.Anatomy;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnatomyTest {

    private static Task cron(String source, CronSource.Kind kind, String text) {
        CronSource from = new CronSource(kind, source, text);
        List<CronJob> jobs = TaskCommands.parseSource(from);
        TasksReport report = new TasksReport(Instant.now(), ZoneOffset.UTC, "xana", List.of(from), jobs, List.of(),
                List.of(), null, false, List.of(), List.of());
        return Task.of(report).get(0);
    }

    private static String describe(Anatomy anatomy) {
        StringBuilder out = new StringBuilder();
        for (Anatomy.Part part : anatomy.parts()) {
            out.append(part.role()).append(' ').append(part.path().isEmpty() ? part.label() : part.path()).append('\n');
        }
        return out.toString();
    }

    @Test
    void aCronLineSaysWhereItIsWrittenWhatItRunsAndWhereItsOutputGoes() {
        Anatomy backup = Anatomy.plan(cron("xana", CronSource.Kind.USER,
                "30 3 * * * /opt/backup/run.sh --full >> /var/log/backup.log 2>&1\n"));
        assertEquals("WRITTEN_IN crontab of xana\nRUNS /opt/backup/run.sh\nLOGS /var/log/backup.log\n",
                describe(backup));
        assertEquals("/opt/backup/run.sh", backup.script().path());

        Anatomy artisan = Anatomy.plan(cron("xana", CronSource.Kind.USER,
                "0 */4 * * * cd /var/www/gemmie && /usr/bin/php artisan app:prune-sessions\n"));
        assertEquals("WRITTEN_IN crontab of xana\nWORKS_IN /var/www/gemmie\nRUNS /var/www/gemmie/artisan\n",
                describe(artisan), "the script php runs, found in the folder the line goes to");

        Anatomy daily = Anatomy.plan(cron("/etc/crontab", CronSource.Kind.FILE,
                "25 6\t* * *\troot\ttest -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.daily; }\n"));
        assertEquals("WRITTEN_IN /etc/crontab\nRUNS /etc/cron.daily\n", describe(daily),
                "the anacron check and the braces are not what it runs");
    }

    @Test
    void aTimerSaysWhichFilesItAndItsServiceAreWrittenIn() {
        TimerTask timer = new TimerTask("backup.timer", "Backup", "backup.service", "*-*-* 03:00:00", null, null,
                true, "enabled", "success", 0, false, "/usr/local/bin/backup --all",
                Map.of("TimerFragmentPath", "/etc/systemd/system/backup.timer",
                        "FragmentPath", "/etc/systemd/system/backup.service",
                        "WorkingDirectory", "/srv/backup", "StandardOutput", "append:/var/log/backup.log",
                        "EnvironmentFiles", "/etc/default/backup (ignore_errors=yes)", "User", "backup"));
        TasksReport report = new TasksReport(Instant.now(), ZoneOffset.UTC, "xana", List.of(), List.of(),
                List.of(timer), List.of(), null, false, List.of(), List.of());
        Task task = Task.of(report).get(0);
        assertEquals("backup", task.user(), "the service's User");
        assertEquals("WRITTEN_IN /etc/systemd/system/backup.timer\nSTARTS /etc/systemd/system/backup.service\n"
                + "WORKS_IN /srv/backup\nRUNS /usr/local/bin/backup\nLOGS /var/log/backup.log\n"
                + "READS /etc/default/backup\n", describe(Anatomy.plan(task)));
    }

    @Test
    void aScriptSaysWhatItReadsWritesLogsAndDeletes() {
        String script = """
                #!/bin/bash
                # Nightly backup. /this/is/a/comment
                set -euo pipefail
                source /etc/backup.conf
                BACKUP_DIR=/mnt/backup
                LOG=/var/log/backup.log
                echo "start" >> "$LOG"
                pg_dump gemmie > "$BACKUP_DIR/db-$(date +%F).sql"
                tar czf "$BACKUP_DIR/files.tgz" /srv/gemmie/uploads /etc/nginx
                rsync -a /var/www/gemmie/storage/ "${BACKUP_DIR}/storage/"
                find /mnt/backup/old -mtime +14 -delete
                rm -f /tmp/backup.lock
                curl -fsS https://hc-ping.com/5f1c > /dev/null
                /usr/bin/logger "backup done"
                """;
        List<Anatomy.Part> touched = Anatomy.touches(script, "/opt/backup/run.sh", "");
        String said = touched.stream().map(part -> part.role() + " " + part.path()).reduce("", (a, b) -> a + b + "\n");
        assertTrue(said.contains("READS /etc/backup.conf\n"), said);
        assertTrue(said.contains("WRITES /mnt/backup\n"), "a dump named by date: the folder it lands in\n" + said);
        assertTrue(said.contains("WRITES /mnt/backup/files.tgz\n"), said);
        assertTrue(said.contains("READS /srv/gemmie/uploads\n"), said);
        assertTrue(said.contains("WRITES /mnt/backup/storage\n"), said);
        assertTrue(said.contains("READS /var/www/gemmie/storage\n"), said);
        assertTrue(said.contains("DELETES /mnt/backup/old\n"), said);
        assertTrue(said.contains("DELETES /tmp/backup.lock\n"), said);
        assertTrue(said.contains("LOGS /var/log/backup.log\n"), said);
        assertTrue(!said.contains("hc-ping") && !said.contains("/dev/null") && !said.contains("/usr/bin/logger")
                && !said.contains("/this/is"), "no url, no device, no program, no comment\n" + said);
        assertEquals(Anatomy.Role.DELETES, touched.get(0).role(), "what deletes comes first");
    }
}
