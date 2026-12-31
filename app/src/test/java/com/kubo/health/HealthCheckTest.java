package com.kubo.health;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareParser;
import com.kubo.hardware.HardwareParserTest;
import com.kubo.hardware.Smart;
import com.kubo.model.packages.AptCost;
import com.kubo.model.packages.Habits;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Plan;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.Support;
import com.kubo.model.packages.Uses;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Need;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tools.PackageManager;
import com.kubo.model.users.Account;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.tasks.Crontab;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    // Tasks

    private static final Instant NOON = Instant.parse("2026-11-17T13:32:00Z");

    private static TasksReport tasks(TasksReport.Daemon daemon, String crontab, Findings found) {
        CronSource source = new CronSource(CronSource.Kind.USER, "deploy", crontab);
        return new TasksReport(NOON, ZoneOffset.UTC, "deploy", new TasksReport.Host(daemon, true, true, false, "", Map.of()),
                List.of(source), Crontab.jobs(source), List.of(), List.of(), found, List.of());
    }

    private static Findings ran(List<Findings.On> on, Map<String, Findings.Sight> sights, CronRun... runs) {
        return new Findings(true, false, NOON, Instant.parse("2026-11-12T00:00:00Z"), List.of(runs), 60, Map.of(), on, List.of(),
                sights, Map.of(), Map.of());
    }

    private static CronRun backup(String at) {
        return new CronRun("deploy", "/opt/backup/run.sh", Instant.parse(at), null, 0);
    }

    @Test
    void theDayOfTheTasksCountsEachOnceAnHourOnTheClockOfTheServer() {
        TasksReport report = tasks(TasksReport.Daemon.RUNNING, "30 3 * * * /opt/a.sh\n*/5 3 * * * /opt/b.sh\n0 14 31 12 * /opt/c.sh\n"
                + "@reboot /opt/d.sh\n", ran(List.of(), Map.of()));
        HealthService.Aside day = HealthCheck.taskDay(report);
        assertEquals(4, day.tasks());
        assertEquals(24, day.day().size());
        assertEquals(2, day.day().get(3), "every five minutes of that hour is still one task");
        assertEquals(0, day.day().get(14), "the last day of the year is not in the coming day");
        assertEquals(2, day.day().stream().mapToInt(Integer::intValue).sum());
        assertEquals(ZoneOffset.UTC, day.zone());
        assertEquals(List.of("b.sh", "a.sh"), day.next().stream().map(HealthService.Start::task).map(one -> one.replaceFirst("^.*/", "")).toList(),
                "each once, by when it starts next");
        assertTrue(day.next().stream().allMatch(one -> one.at().isAfter(NOON) && one.at().isBefore(NOON.plus(Duration.ofDays(1)))));
        assertEquals(Set.copyOf(Task.of(report).stream().filter(one -> one.title().matches(".*[ab]\\.sh")).map(Task::key).toList()),
                Set.copyOf(day.next().stream().map(HealthService.Start::key).toList()), "known by the key of its screen");
    }

    @Test
    void aTaskThatDidNotRunIsToLookAtAndOpensOnIt() {
        TasksReport report = tasks(TasksReport.Daemon.RUNNING, "30 3 * * * /opt/backup/run.sh\n", ran(List.of(), Map.of(),
                backup("2026-11-15T03:30:01Z")));
        List<Finding> found = HealthCheck.tasks(report);
        assertEquals(1, found.size(), found.toString());
        assertEquals(Finding.Severity.LOOK, found.get(0).severity());
        assertEquals(Task.of(report).get(0).key(), found.get(0).focus());
        assertEquals("backup/run.sh did not run", found.get(0).title());
        assertEquals("03:30", found.get(0).detail(), "this morning, the one that is missing");
    }

    @Test
    void aServerThatWasOffIsNotAFaultOfTheTask() {
        List<Finding> found = HealthCheck.tasks(tasks(TasksReport.Daemon.RUNNING, "30 3 * * * /opt/backup/run.sh\n", ran(List.of(
                new Findings.On(Instant.parse("2026-11-12T00:00:00Z"), Instant.parse("2026-11-16T20:00:00Z")),
                new Findings.On(Instant.parse("2026-11-17T07:00:00Z"), NOON)), Map.of(), backup("2026-11-15T03:30:01Z"),
                backup("2026-11-16T03:30:01Z"))));
        assertEquals("backup/run.sh did not run", found.get(0).title());
        assertEquals("server off, 03:30", found.get(0).detail());
    }

    @Test
    void aTaskThatCannotRunIsToFixAndSaysWhy() {
        String need = new Need(Need.Sort.FILE, "/usr/bin:/bin", "/opt/backup/run.sh", true, 0).key();
        List<Finding> found = HealthCheck.tasks(tasks(TasksReport.Daemon.RUNNING, "30 3 * * * /opt/backup/run.sh\n", ran(List.of(),
                Map.of(need, new Findings.Sight(Findings.Sight.Found.NOT_EXECUTABLE, "")), backup("2026-11-17T03:30:01Z"))));
        assertEquals(Finding.Severity.FIX, found.get(0).severity(), found.toString());
        assertEquals("backup/run.sh cannot run", found.get(0).title(), "cron starts it every night, for nothing");
        assertEquals("run.sh is not executable", found.get(0).detail());
        List<Finding> never = HealthCheck.tasks(tasks(TasksReport.Daemon.RUNNING, "0 25 * * * /opt/backup/run.sh\n", ran(List.of(),
                Map.of())));
        assertEquals(Finding.Severity.FIX, never.get(0).severity(), never.toString());
        assertEquals("backup/run.sh never runs", never.get(0).title());
    }

    @Test
    void aStoppedCronIsSaidOnceHoweverManyLines() {
        TasksReport report = tasks(TasksReport.Daemon.STOPPED, "30 3 * * * /opt/a.sh\n40 3 * * * /opt/b.sh\n50 3 * * * /opt/c.sh\n",
                ran(List.of(), Map.of()));
        List<Finding> found = HealthCheck.tasks(report);
        assertEquals(1, found.stream().filter(finding -> finding.severity() == Finding.Severity.FIX).count(), found.toString());
        assertEquals("cron is stopped", found.get(0).title());
        assertEquals("none of its lines runs", found.get(0).detail());
        assertEquals(3, HealthCheck.taskGauge(report).marks().stream().filter(mark -> mark.tone() == Gauge.Tone.BAD).count(),
                "and none of the three will run");
    }

    @Test
    void whatIsPausedOrRanOnTimeIsNotAProblem() {
        List<Finding> found = HealthCheck.tasks(tasks(TasksReport.Daemon.RUNNING,
                "30 3 * * * /opt/backup/run.sh\n#kubo-off 0 1 * * * /opt/old.sh\n", ran(List.of(), Map.of(),
                        backup("2026-11-12T03:30:01Z"), backup("2026-11-13T03:30:01Z"), backup("2026-11-14T03:30:01Z"),
                        backup("2026-11-15T03:30:01Z"), backup("2026-11-16T03:30:01Z"), backup("2026-11-17T03:30:01Z"))));
        assertEquals(1, found.size(), found.toString());
        assertEquals(Finding.Severity.FINE, found.get(0).severity());
        assertEquals("1 task ran on time", found.get(0).title());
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
        assertTrue(line.detail().startsWith("ufw: rules need root"), line.detail());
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
        TasksReport report = tasks(TasksReport.Daemon.RUNNING, "30 3 * * * /opt/backup/run.sh\n", new Findings(true, true, NOON, null,
                List.of(), 60, Map.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of()));
        List<Finding> found = HealthCheck.tasks(report);
        assertEquals(Finding.Severity.UNSEEN, found.get(0).severity());
        assertEquals("cron log needs root", found.get(0).detail());
        assertTrue(found.stream().noneMatch(finding -> finding.title().equals("nothing to check the tasks against")));
    }

    @Test
    void theMachineSaysFirstWhatIsBrokenAndWhereItIs() {
        Hardware home = HardwareParser.parse(HardwareParserTest.HOME);
        Smart.Report asked = Smart.parse("""
                @@tool
                yes
                @@disk sda
                {"smartctl":{"exit_status":8},"device":{"type":"sat","protocol":"ATA"},"smart_status":{"passed":false}}
                @@disk sdb
                {"smartctl":{"exit_status":0},"device":{"type":"sat","protocol":"ATA"},"smart_status":{"passed":true}}
                @@errors
                @@end
                """);
        List<Finding> found = HealthCheck.hardware(home, asked);
        assertEquals("sda is failing", found.get(0).title());
        assertEquals(Finding.Severity.FIX, found.get(0).severity());
        assertEquals("disk:sda", found.get(0).focus());
        assertTrue(found.stream().anyMatch(one -> one.title().equals("md0 is rebuilding")
                && one.severity() == Finding.Severity.LOOK && one.focus().equals("pool:md0")), found.toString());
        assertTrue(found.stream().noneMatch(one -> one.severity() == Finding.Severity.FINE), found.toString());
    }

    @Test
    void aMachineWhoseDisksCouldNotBeAskedIsNotSaidToBeWell() {
        Hardware home = HardwareParser.parse(HardwareParserTest.HOME.replace("[2/1] [U_]", "[2/2] [UU]")
                .replaceAll("(?m)^.*recovery = .*\\R", "").replace("temp1||57000||", "temp1||38000||"));
        List<Finding> found = HealthCheck.hardware(home, null);
        assertEquals("the machine is well", found.get(0).title(), found.toString());
        assertEquals("52° at the hottest", found.get(0).detail());
        assertEquals(Finding.Severity.UNSEEN, found.get(1).severity());
        assertEquals("the health of the disks", found.get(1).title());
        assertTrue(HealthCheck.hardware(home, new Smart.Report(false, Map.of(), Map.of())).stream()
                .anyMatch(one -> one.title().equals("the health of the disks is not read")));
    }

    @Test
    void disksThatWereAskedAndDidNotAnswerAreNotSaidToBeWellNorWithoutSmartctl() {
        Hardware home = HardwareParser.parse(HardwareParserTest.HOME.replace("[2/1] [U_]", "[2/2] [UU]")
                .replaceAll("(?m)^.*recovery = .*\\R", "").replace("temp1||57000||", "temp1||38000||"));
        List<Finding> found = HealthCheck.hardware(home, Smart.Report.unanswered("the line is cut"));
        assertEquals(1, found.size(), found.toString());
        assertEquals(Finding.Severity.SILENT, found.get(0).severity());
        assertEquals("the health of the disks", found.get(0).title());
        assertEquals("the line is cut", found.get(0).detail());
    }

    @Test
    void whenTheMainsAreCutItSaysHowLongTheBatteryHolds() {
        Finding cut = cut(new Hardware.Power(true, "Ellipse", 64, 1_170, 14, -1, true, false));
        assertEquals("the mains are cut, 19 min left", cut.title());
        assertEquals("battery at 64 %", cut.detail());
        assertEquals(Finding.Severity.LOOK, cut.severity());

        Finding last = cut(new Hardware.Power(true, "Ellipse", 9, 20, 14, -1, true, true));
        assertEquals("the mains are cut, 1 min left", last.title());
        assertEquals(Finding.Severity.FIX, last.severity());

        // One that does not say how long, nor how full it is.
        Finding mute = cut(new Hardware.Power(true, "Ellipse", -1, -1, -1, -1, true, false));
        assertEquals("the mains are cut", mute.title());
        assertEquals("", mute.detail());
    }

    private static Finding cut(Hardware.Power power) {
        Hardware known = HardwareParser.parse(HardwareParserTest.HOME);
        Hardware home = new Hardware(known.board(), known.sensors(), known.fans(), known.supply(), List.of(power),
                known.disks(), known.pools(), known.mounts(), Map.of(), 0);
        return HealthCheck.hardware(home, null).stream().filter(one -> one.focus().equals(HealthCheck.MAINS))
                .findFirst().orElseThrow();
    }

    // Packages

    private static final Instant TODAY = Instant.parse("2026-12-25T10:00:00Z");

    @Test
    void whatCorrectsAFlawIsToFixUnlessItComesByItself() {
        List<Pack> packs = List.of(pack("openssl", "ii "), pack("curl", "ii "));
        List<Offer> offers = List.of(offer("openssl", true), offer("curl", false));
        List<Finding> found = HealthCheck.packages(packages(packs, offers, Habits.NONE, TODAY.minusSeconds(3600), null, null, "", Uses.UNREAD));
        assertEquals(List.of("1 security update waiting"), found.stream().map(Finding::title).toList(), "the other one is no trouble");
        assertEquals(Finding.Severity.FIX, found.get(0).severity());
        assertEquals("openssl", found.get(0).detail());
        assertEquals("updates", found.get(0).focus());

        Habits alone = new Habits(true, true, true, false, TODAY.plusSeconds(16 * 3600), null);
        Finding waits = HealthCheck.packages(packages(packs, offers, alone, TODAY.minusSeconds(3600), null, null, "", Uses.UNREAD)).get(0);
        assertEquals(Finding.Severity.LOOK, waits.severity());
        assertTrue(waits.detail().startsWith("openssl  ·  by itself on "), waits.detail());
    }

    @Test
    void aServerWithNothingToInstallIsFine() {
        List<Finding> found = HealthCheck.packages(packages(List.of(pack("curl", "ii ")), List.of(), Habits.NONE, TODAY.minusSeconds(3600), null,
                null, "", Uses.UNREAD));
        assertEquals(1, found.size());
        assertEquals(Finding.Severity.FINE, found.get(0).severity());
        assertEquals("everything up to date", found.get(0).detail());
        assertEquals("1 other update when convenient", HealthCheck.packages(packages(List.of(pack("curl", "ii ")), List.of(offer("curl", false)),
                Habits.NONE, TODAY.minusSeconds(3600), null, null, "", Uses.UNREAD)).get(0).detail());
    }

    @Test
    void sourcesThatWereNotAskedSayNothingOfWhatWaits() {
        Finding old = HealthCheck.packages(packages(List.of(pack("curl", "ii ")), List.of(), Habits.NONE, TODAY.minusSeconds(20 * 86400), null,
                null, "", Uses.UNREAD)).get(0);
        assertEquals(Finding.Severity.LOOK, old.severity(), "nothing waits, as far as they knew three weeks ago");
        assertTrue(old.title().startsWith("the sources were not asked since "), old.title());
        assertEquals("sources", old.focus());
        assertEquals("it is not known when the sources were asked", HealthCheck.packages(packages(List.of(), List.of(), Habits.NONE, null, null,
                null, "", Uses.UNREAD)).get(0).title());
    }

    @Test
    void whatStillRunsAFormerVersionIsNamed() {
        Uses uses = new Uses(Map.of("ssh.service", Set.of("openssl"), "cron.service", Set.of("cron")), Map.of("ssh.service", Set.of("openssl")),
                List.of(), true);
        List<Finding> found = HealthCheck.packages(packages(List.of(pack("openssl", "ii ")), List.of(), Habits.NONE, TODAY.minusSeconds(3600),
                List.of("linux-image-7.0.0-56-generic"), null, "", uses));
        assertEquals(List.of("the server waits for a restart", "1 service still runs a former version"), found.stream().map(Finding::title)
                .toList());
        assertEquals("linux-image-7.0.0-56-generic", found.get(0).detail());
        assertEquals("ssh", found.get(1).detail());
        assertTrue(found.stream().allMatch(one -> one.focus().equals("restart")));
    }

    @Test
    void anInstallationThatStoppedIsSaidOnceAndFirst() {
        List<Finding> found = HealthCheck.packages(packages(List.of(pack("mysql-server", "iF ")), List.of(offer("mysql-server", true)),
                Habits.NONE, TODAY.minusSeconds(3600), null, null, "Unmet dependencies", Uses.UNREAD));
        assertEquals("an installation stopped half way", found.get(0).title());
        assertEquals("mysql-server", found.get(0).detail());
        assertEquals("half", found.get(0).focus());
        assertTrue(found.stream().noneMatch(one -> one.title().equals("apt refuses")), "the same trouble is not said twice");
        assertEquals("apt refuses", HealthCheck.packages(packages(List.of(), List.of(), Habits.NONE, TODAY.minusSeconds(3600), null, null,
                "Unmet dependencies", Uses.UNREAD)).get(0).title());
    }

    @Test
    void aSystemNobodyCorrectsAnyMoreIsToFix() {
        Finding over = HealthCheck.packages(packages(List.of(), List.of(), Habits.NONE, TODAY.minusSeconds(3600), null,
                new Support(LocalDate.of(2024, 7, 11), null), "", Uses.UNREAD)).get(0);
        assertEquals(Finding.Severity.FIX, over.severity());
        assertEquals("Ubuntu 26.04.1 LTS, since July 2024", over.detail());
        Finding soon = HealthCheck.packages(packages(List.of(), List.of(), Habits.NONE, TODAY.minusSeconds(3600), null,
                new Support(LocalDate.of(2027, 2, 28), null), "", Uses.UNREAD)).get(0);
        assertEquals(Finding.Severity.LOOK, soon.severity());
        assertEquals("this system is corrected until February 2027", soon.title());
        assertEquals(Finding.Severity.FINE, HealthCheck.packages(packages(List.of(), List.of(), Habits.NONE, TODAY.minusSeconds(3600), null,
                new Support(LocalDate.of(2024, 7, 11), LocalDate.of(2031, 7, 11)), "", Uses.UNREAD)).get(0).severity(),
                "those who take what comes after it are corrected");
    }

    @Test
    void aServerWithoutAptSaysNothingOfItsPackages() {
        PackageBook other = new PackageBook(PackagesReport.none(PackageManager.DNF), Uses.UNREAD);
        assertEquals(List.of(), HealthCheck.packages(other));
        assertEquals(Gauge.NONE, HealthCheck.packageGauge(other));
    }

    @Test
    void eachProgramThatWaitsIsOneDot() {
        Gauge gauge = HealthCheck.packageGauge(packages(List.of(pack("openssl", "ii "), pack("curl", "ii ")), List.of(offer("openssl", true),
                offer("curl", false)), Habits.NONE, TODAY, null, null, "", Uses.UNREAD));
        assertEquals(List.of(new Gauge.Mark("openssl", Gauge.Tone.BAD), new Gauge.Mark("curl", Gauge.Tone.GOOD)), gauge.marks());
        assertEquals("2 updates", gauge.words());
    }

    private static Pack pack(String name, String status) {
        return new Pack(name, "1.0", 10, "web", "optional", false, status, name, List.of(), List.of(), List.of(), "", TODAY, true, false);
    }

    private static Offer offer(String name, boolean security) {
        return new Offer(name, "1.0", "1.1", name, List.of("stable"), security, "packages.example.com", 100);
    }

    private static PackageBook packages(List<Pack> packs, List<Offer> offers, Habits habits, Instant index, List<String> asked, Support support,
                                        String problem, Uses uses) {
        Machine machine = new Machine(TODAY, ZoneOffset.UTC, "Ubuntu 26.04.1 LTS", "ubuntu", "resolute", "amd64", "7.0.0-44-generic", "3", 100,
                TODAY.minusSeconds(90 * 86400), true, false);
        return new PackageBook(new PackagesReport(PackageManager.APT, machine, support, Room.UNKNOWN, packs, new Plan(offers, List.of(), List.of(),
                List.of(), List.of(), new AptCost(0, 0, 0), problem), Map.of(), Map.of(), 0, false, Map.of(), asked, List.of(), List.of(), index,
                habits, List.of(), List.of()), uses);
    }
}
