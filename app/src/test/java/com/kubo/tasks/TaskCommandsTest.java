package com.kubo.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.TasksReport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskCommandsTest {

    private static final TasksReport.Host HOST = new TasksReport.Host(TasksReport.Daemon.RUNNING, true, true, false, "",
            Map.of("nell", "/home/nell", "www-data", "/var/www"));

    private static CronJob job(String user, String command, Map<String, String> env) {
        return new CronJob(new CronSource(CronSource.Kind.USER, user, ""), 0, user, "@daily", command, "", false).with(env);
    }

    private static void refused(Runnable command) {
        assertThrows(IllegalArgumentException.class, command::run);
    }

    @Test
    void aLineAloneKeepsWhatIsSetForIt() {
        assertEquals("LEVEL=\"it's 9\"\n* * * * * backup 100\\%\n",
                TaskCommands.alone(job("nell", "backup 100\\%", Map.of("LEVEL", "it's 9"))));
    }

    @Test
    void aNameFromTheServerIsCheckedBeforeItIsSent() {
        String bad = "x; rm -rf ~";
        refused(() -> TaskCommands.runNow(job(bad, "true", Map.of()), "cron-x", HOST, true));
        refused(() -> TaskCommands.runNow(job("nell", "true", Map.of()), bad, HOST, false));
        refused(() -> TaskCommands.startUnit(bad));
        refused(() -> TaskCommands.stopUnit("a b.service"));
        refused(() -> TaskCommands.timerSwitch("../x.timer", true));
        refused(() -> TaskCommands.timerHours(bad));
        refused(() -> TaskCommands.readCrontab(bad, false));
        refused(() -> TaskCommands.writeFile("/etc/passwd"));
        refused(() -> TaskCommands.writeFile("/etc/cron.d/../passwd"));
        refused(() -> TaskCommands.rename("/etc/cron.d/x y"));
        refused(() -> TaskCommands.letIn("/etc", List.of("x")));
        refused(() -> TaskCommands.letIn("/etc/cron.daily", List.of("../../bin/x")));
        refused(() -> TaskCommands.tail("relative.log", 10));
        refused(() -> TaskCommands.peek("/srv/../etc/shadow"));
        refused(() -> TaskCommands.executable("/srv/$(id).sh"));
        refused(() -> TaskCommands.output("not a run", false, 10, 0, 0));
    }

    @Test
    void aRunByHandHasWhatCronGivesAndNothingMore() {
        String command = TaskCommands.runNow(job("nell", "node x.js && echo 'it'\\''s done'", Map.of("MAILTO", "x@example.com", "PATH",
                "/opt/node/bin:/bin", "TOKEN_FILE", "/srv/it's")), "cron-x", HOST, false);
        assertTrue(command.startsWith("date +%s; cd '/home/nell'"), command);
        assertTrue(command.contains("env -i HOME='/home/nell' LOGNAME='nell' SHELL='/bin/sh' PATH='/opt/node/bin:/bin'"), command);
        assertTrue(command.contains(" TOKEN_FILE='/srv/it'\\''s'"), command);
        assertFalse(command.contains("MAILTO"), command);
        assertTrue(command.contains("| setsid env -i"), "it goes on when the session ends: " + command);
        assertFalse(command.contains("runuser"), command);
        assertTrue(command.endsWith("> /dev/null 2>&1 &"), command);
        assertTrue(TaskCommands.runNow(job("www-data", "true", Map.of()), "cron-x", HOST, true)
                .contains("| LC_ALL=C setsid runuser -u 'www-data' -- env -i HOME='/var/www'"));
    }

    @Test
    void whatIsReadIsGivenToTheRunByHandToo() {
        String command = TaskCommands.runHere(job("nell", "cat%one%two", Map.of()), "cron-x", HOST, false);
        assertTrue(command.contains("printf '%s' 'one\ntwo\n' | setsid env -i HOME="), command);
        assertTrue(command.contains("PATH='/usr/bin:/bin'"), command);
        assertTrue(command.endsWith("; echo \"exit $?\"' cron-x 'cat' 2>&1"), "listened to, and found again to be stopped: " + command);
    }

    @Test
    void onlyWhatIsStillThereIsStopped() {
        Findings.Alive one = new Findings.Alive(4210, 4209, "nell", Instant.EPOCH, "x");
        String asked = TaskCommands.stop(one, false);
        assertTrue(asked.contains("ps -o pgid= -p 4210"), asked);
        assertTrue(asked.startsWith("g=4209;"), asked);
        assertTrue(asked.contains("kill -TERM -$g"), asked);
        assertFalse(asked.contains("KILL"), "it is asked first");
        assertTrue(TaskCommands.stop(one, true).contains("kill -KILL -$g"));
    }

    @Test
    void otherHoursAreWrittenBesideTheTimer() {
        assertEquals("[Timer]\nOnBootSec=\nOnCalendar=\nOnCalendar=*-*-* 03:00:00\n", TaskCommands.hours("*-*-* 03:00:00"));
        String other = TaskCommands.timerHours("restic.timer");
        assertTrue(other.contains("cat > '/etc/systemd/system/restic.timer.d/zz-kubo.conf'"), other);
        assertTrue(other.endsWith("systemctl daemon-reload && LC_ALL=C systemctl restart 'restic.timer'"), other);
        String own = TaskCommands.timerOwnHours("restic.timer");
        assertTrue(own.startsWith("rm -f -- '/etc/systemd/system/restic.timer.d/zz-kubo.conf'; rmdir -- "), own);
        assertTrue(TaskCommands.hasHours("/etc/systemd/system/restic.timer.d/zz-kubo.conf"));
        assertFalse(TaskCommands.hasHours("/etc/systemd/system/restic.timer.d/override.conf"));
    }

    @Test
    void aFileIsGivenANameDebianTakes() {
        assertEquals("/etc/cron.d/vacuum", TaskCommands.plainName("/etc/cron.d/vacuum.cron"));
        assertEquals("/etc/cron.d/shop-example-com", TaskCommands.plainName("/etc/cron.d/shop.example.com"));
        assertEquals("/etc/cron.d/clean", TaskCommands.plainName("/etc/cron.d/clean.sh"));
        String rename = TaskCommands.rename("/etc/cron.d/vacuum.cron");
        assertTrue(rename.startsWith("[ ! -e '/etc/cron.d/vacuum' ] || "), "it takes the place of nothing: " + rename);
        String in = TaskCommands.letIn("/etc/cron.daily", List.of("clean.sh", "notes"));
        assertEquals("cd '/etc/cron.daily' || exit 1; chmod 755 -- 'clean.sh'; [ -e 'clean' ] || mv -- 'clean.sh' 'clean'; chmod 755 -- 'notes'",
                in);
    }

    @Test
    void aCrontabIsWrittenFromWhatIsGivenToIt() {
        assertEquals("crontab -", TaskCommands.writeCrontab("nell", true));
        assertEquals("crontab -u 'www-data' -", TaskCommands.writeCrontab("www-data", false));
        assertEquals("cat > '/etc/cron.d/certs' && chmod 644 '/etc/cron.d/certs'", TaskCommands.writeFile("/etc/cron.d/certs"));
        assertEquals("cat '/etc/crontab'", TaskCommands.readFile("/etc/crontab"));
    }

    @Test
    void theScriptsThatReadTheServerReachItWithoutTheEndsOfWindows() {
        assertFalse(TaskReading.READ.contains("\r"));
        assertFalse(TaskReading.ask(TasksReport.EMPTY).command().contains("\r"));
    }

    @Test
    void cronIsPutInOnlyWhenThereIsNone() {
        assertFalse(TaskCommands.startCron(false).contains("install"));
        assertTrue(TaskCommands.startCron(true).contains("apt-get install -y cron;"));
        assertTrue(TaskCommands.startCron(true).contains("systemctl enable --now $u.service"));
    }
}
