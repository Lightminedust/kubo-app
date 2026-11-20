package com.kubo.health;

import com.kubo.model.server.DiskPartition;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.users.Account;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.tasks.TaskCommands;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HealthCheckTest {

    private static final long GB = 1024L * 1024 * 1024;

    @Test
    void aDiskNearlyFullIsToFixAndOneFillingUpIsToLookAt() {
        List<Finding> found = HealthCheck.disks(List.of(
                new DiskPartition("/", 40 * GB, 39 * GB, GB / 2),
                new DiskPartition("/srv", 100 * GB, 88 * GB, 12 * GB),
                new DiskPartition("/boot", GB, GB / 10, GB * 9 / 10)));
        assertEquals(2, found.size(), "the one with room is not said when others are not fine");
        assertEquals(Finding.Severity.FIX, found.get(0).severity());
        assertEquals("/ is 98% full", found.get(0).title());
        assertEquals(Finding.Severity.LOOK, found.get(1).severity());
        Finding fine = HealthCheck.disks(List.of(new DiskPartition("/", 40 * GB, 10 * GB, 30 * GB))).get(0);
        assertEquals(Finding.Severity.FINE, fine.severity());
        assertEquals("/ 25%", fine.detail());
    }

    @Test
    void anAccountWithoutPasswordOnAServerTakingPasswordsIsToFix() {
        Account olivier = new Account("olivier", 1002, "/home/olivier", "/bin/bash", false, false,
                Account.Password.EMPTY, List.of(), true, "");
        Account xana = new Account("xana", 1000, "/home/xana", "/bin/bash", true, false, Account.Password.SET,
                List.of(), true, "");
        UsersReport report = new UsersReport(Instant.now(), ZoneOffset.UTC, "xana", null, List.of(xana, olivier),
                SshdSettings.of(Map.of("passwordauthentication", "yes", "permitrootlogin", "yes"), true, ""),
                List.of(), List.of(), true, "sudo", List.of());
        List<Finding> found = HealthCheck.users(report);
        assertEquals(Finding.Severity.FIX, found.get(0).severity());
        assertTrue(found.get(0).detail().contains("anybody gets in"));
        assertEquals("olivier", found.get(0).focus(), "the line opens the users screen on it");
        assertTrue(found.stream().anyMatch(finding -> finding.title().equals("root can sign in with a password")));
    }

    @Test
    void aTaskThatDidNotRunIsToLookAtAndOpensOnIt() {
        Instant now = Instant.parse("2026-11-17T13:32:00Z");
        CronSource crontab = new CronSource(CronSource.Kind.USER, "xana", "30 3 * * * /opt/backup/run.sh\n");
        TasksReport report = new TasksReport(now, ZoneOffset.UTC, "xana", List.of(crontab),
                TaskCommands.parseSource(crontab), List.of(), List.of(new CronRun("xana", "/opt/backup/run.sh",
                Instant.parse("2026-11-15T03:30:01Z"))), Instant.parse("2026-11-12T00:00:00Z"), false, List.of(),
                List.of());
        List<Task> tasks = Task.of(report);
        List<Finding> found = HealthCheck.tasks(tasks);
        assertEquals(1, found.size());
        assertEquals(Finding.Severity.LOOK, found.get(0).severity());
        assertEquals(tasks.get(0).key(), found.get(0).focus());
        assertTrue(found.get(0).detail().contains("last seen sun 15 nov"), found.get(0).detail());
    }

    private static com.kubo.model.network.NetworkMap listening(com.kubo.model.network.Firewall firewall,
                                                               int... ports) {
        List<com.kubo.model.network.Endpoint> endpoints = new java.util.ArrayList<>();
        for (int port : ports) {
            com.kubo.model.network.ListeningSocket socket = new com.kubo.model.network.ListeningSocket(
                    new com.kubo.model.server.ListeningPort(com.kubo.model.server.ListeningPort.Protocol.TCP,
                            "0.0.0.0", port, ""), 100 + port);
            endpoints.add(new com.kubo.model.network.Endpoint(socket, null, List.of(),
                    com.kubo.model.network.Endpoint.reachOf(socket, firewall)));
        }
        List<com.kubo.model.network.Risk> risks = endpoints.stream().map(com.kubo.model.network.Risk::of)
                .flatMap(java.util.Optional::stream).toList();
        return new com.kubo.model.network.NetworkMap(firewall, List.of(), endpoints, List.of(), risks, List.of());
    }

    @Test
    void aFirewallOnlyRootCanReadNeverMakesAPortOpen() {
        com.kubo.model.network.Firewall closed = com.kubo.model.network.Firewall.of(
                com.kubo.model.network.Firewall.Kind.UFW, com.kubo.model.network.Firewall.State.UNREADABLE);
        List<Finding> found = HealthCheck.network(listening(closed, 22, 3080, 5355, 6379), Instant.now());
        assertEquals(1, found.size(), found.toString());
        Finding line = found.get(0);
        assertEquals(Finding.Severity.UNSEEN, line.severity());
        assertEquals("ports 3080, 5355, 6379 listen on every address", line.title());
        assertTrue(line.detail().startsWith("ufw is there, but only root can read"), line.detail());
        assertTrue(line.detail().contains("redis among them"), line.detail());
        assertTrue(found.stream().noneMatch(finding -> finding.title().contains("open to the internet")
                || finding.detail().contains("no firewall")));
    }

    @Test
    void withNoFirewallAtAllTheSamePortsAreOpen() {
        List<Finding> found = HealthCheck.network(listening(com.kubo.model.network.Firewall.absent(), 22, 3080),
                Instant.now());
        assertEquals(Finding.Severity.LOOK, found.get(0).severity());
        assertEquals("port 3080 open to the internet", found.get(0).title());
        assertEquals("no firewall is in front of them", found.get(0).detail());
    }

    @Test
    void passwordsOnlyRootCanReadAreNotSaidToBeSet() {
        Account xana = new Account("xana", 1000, "/home/xana", "/bin/bash", true, false, Account.Password.UNKNOWN,
                List.of(), true, "");
        UsersReport report = new UsersReport(Instant.now(), ZoneOffset.UTC, "xana", null, List.of(xana),
                SshdSettings.UNKNOWN, List.of(), List.of(), false, "sudo", List.of());
        List<Finding> found = HealthCheck.users(report);
        assertTrue(found.stream().noneMatch(finding -> finding.severity() == Finding.Severity.FINE), found.toString());
        assertTrue(found.stream().allMatch(finding -> finding.severity() == Finding.Severity.UNSEEN));
        assertEquals("whether an account has an empty password", found.get(0).title());
    }

    @Test
    void aClosedCronLogSaysTheRunsAreUnseen() {
        Instant now = Instant.parse("2026-11-17T13:32:00Z");
        CronSource crontab = new CronSource(CronSource.Kind.USER, "xana", "30 3 * * * /opt/backup/run.sh\n");
        TasksReport report = new TasksReport(now, ZoneOffset.UTC, "xana", List.of(crontab),
                TaskCommands.parseSource(crontab), List.of(), List.of(), null, true, List.of(), List.of());
        List<Finding> found = HealthCheck.tasks(Task.of(report), true);
        assertEquals(Finding.Severity.UNSEEN, found.get(0).severity());
        assertTrue(found.stream().noneMatch(finding -> finding.title().equals("nothing to check the tasks against")));
    }
}
