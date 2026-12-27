package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.apps.AppLife;
import com.kubo.model.services.BootState;
import com.kubo.model.services.BootStory;
import com.kubo.model.services.Change;
import com.kubo.model.services.Door;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServiceUnit.Spared;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Trouble;
import com.kubo.model.services.UnitFacts;
import com.kubo.services.ServiceReading.Kept;
import com.kubo.services.ServiceReading.Look;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** What the scripts print of the services of a server, read back. */
class ServiceReadingTest {

    private static final String START = """
            @@now
            1798146481 +0100
            afd5bb08-7d49-44da-825a-a326f5500726
            cores 4
            MemTotal 8000000
            MemAvailable 3000000
            up 86400000
            busy 5000
            all 20000
            @@boot
            Version=255.4
            FirmwareTimestampMonotonic=6100000
            LoaderTimestampMonotonic=1900000
            InitRDTimestampMonotonic=1200000
            UserspaceTimestampMonotonic=2050000
            FinishTimestampMonotonic=9177672
            @@services
            """;

    private static final String SERVICES = """
            Id=nginx.service
            Description=A high performance web server
            ActiveState=active
            SubState=running
            FragmentPath=/usr/lib/systemd/system/nginx.service
            UnitFileState=enabled
            CanReload=yes
            Type=forking
            Restart=no
            MainPID=812
            MemoryCurrent=12345678
            InactiveExitTimestampMonotonic=7423116
            ActiveEnterTimestampMonotonic=9074665
            ActiveEnterTimestamp=Thu 2026-12-24 21:02:59 UTC
            ExecStart={ path=/usr/sbin/nginx ; argv[]=/usr/sbin/nginx -g daemon on; master_process on;

            Id=ssh.service
            ActiveState=active
            SubState=running
            UnitFileState=disabled
            TriggeredBy=ssh.socket
            Restart=on-failure

            Id=cups.service
            ActiveState=inactive
            SubState=dead
            UnitFileState=enabled
            TriggeredBy=cups.socket

            Id=open-vm-tools.service
            ActiveState=inactive
            SubState=dead
            UnitFileState=enabled
            ConditionTimestamp=Thu 2026-12-24 21:02:50 UTC

            Id=docker.service
            ActiveState=active
            SubState=running
            UnitFileState=enabled

            Id=shop-sync.service
            ActiveState=active
            SubState=running
            UnitFileState=enabled-runtime
            FragmentPath=/etc/systemd/system/shop-sync.service

            Id=postgresql@17-main.service
            ActiveState=active
            SubState=running
            UnitFileState=enabled-runtime
            RequiredBy=shop-api.service

            Id=syslog.service
            LoadState=not-found
            ActiveState=inactive
            SubState=dead

            @@code 0
            @@forgotten
            shop-sync.service
            @@starters
            Id=ssh.socket
            ActiveState=active
            UnitFileState=enabled
            Triggers=ssh.service
            Listen=0.0.0.0:22 (Stream)
            Listen=[::]:22 (Stream)

            Id=cups.socket
            ActiveState=active
            UnitFileState=enabled
            Triggers=cups.service
            Listen=/run/cups/cups.sock (Stream)

            Id=shop-backup.timer
            ActiveState=active
            UnitFileState=enabled
            Triggers=shop-backup.service
            NextElapseUSecRealtime=Fri 2026-12-25 03:00:00 UTC
            LastTriggerUSec=Thu 2026-12-24 03:00:07 UTC

            """;

    private static final String NAMED = """
            @@ports
            tcp LISTEN 0 511 0.0.0.0:80 0.0.0.0:* ino:4080 sk:1 cgroup:/system.slice/nginx.service <->
            tcp LISTEN 0 511 [::]:80 [::]:* ino:4081 sk:2 cgroup:/system.slice/nginx.service v6only:1 <->
            tcp LISTEN 0 511 127.0.0.1:8081 0.0.0.0:* ino:4082 sk:3 cgroup:/system.slice/nginx.service <->
            udp UNCONN 0 0 0.0.0.0:443 0.0.0.0:* ino:4083 sk:4 cgroup:/system.slice/nginx.service <->
            tcp LISTEN 0 4096 0.0.0.0:22 0.0.0.0:* ino:4084 sk:5 cgroup:/system.slice/ssh.socket <->
            tcp LISTEN 0 4096 0.0.0.0:8080 0.0.0.0:* ino:4085 sk:6 cgroup:/system.slice/docker.service <->
            tcp LISTEN 0 4096 *:2375 *:* ino:4086 sk:7 cgroup:/system.slice/docker.service v6only:0 <->
            tcp LISTEN 0 200 127.0.0.1:5432 0.0.0.0:* uid:107 ino:4087 sk:8 cgroup:/system.slice/system-postgresql.slice/postgresql@17-main.service <->
            tcp LISTEN 0 511 127.0.0.1:3000 0.0.0.0:* uid:1000 ino:4088 sk:9 cgroup:/user.slice/user-1000.slice/session-4.scope <->
            @@groups
            @@end
            """;

    private static ServicesReport report() {
        return ServiceReading.report(START + SERVICES + NAMED);
    }

    @Test
    void everyServiceIsReadWithWhatSystemdSaysOfIt() {
        ServicesReport report = report();
        assertEquals(8, report.units().size());
        ServiceUnit nginx = report.unit("nginx.service");
        assertEquals("A high performance web server", nginx.description());
        assertEquals("loaded", nginx.load(), "what is as usual is left out by the server");
        assertEquals("not-found", report.unit("syslog.service").load());
        UnitFacts facts = report.facts("nginx.service");
        assertEquals("/usr/sbin/nginx", facts.program());
        assertEquals("/usr/sbin/nginx -g daemon on; master_process on;", facts.command(), "a command keeps its own semicolons");
        assertEquals(812, facts.pid());
        assertEquals(12345678, facts.memory());
        assertEquals("root", facts.account());
        assertEquals(Duration.ofNanos(1_651_549_000), nginx.startup());
        assertTrue(report.unreadable().isEmpty(), () -> report.unreadable().toString());
    }

    @Test
    void anotherNameOfAServiceIsNoOtherService() {
        String ssh = "Id=ssh.service\nActiveState=active\nSubState=running\nUnitFileState=enabled\nMainPID=71\n\n";
        String again = "Id=ssh.service\nActiveState=inactive\nSubState=dead\n\n";
        String asleep = "Id=shop-carts.service\nActiveState=inactive\nSubState=dead\nUnitFileState=disabled\n\n";
        ServicesReport report = ServiceReading.report(START + ssh + asleep + again + "@@code 0\n@@end\n");
        assertEquals(List.of("ssh.service", "shop-carts.service"), report.units().stream().map(ServiceUnit::name).toList());
        assertTrue(report.unit("ssh.service").running(), "the first answer is kept");
        assertEquals(BootState.DISABLED, report.unit("shop-carts.service").boot());
    }

    @Test
    void theMachineIsReadWithItsClock() {
        ServicesReport report = report();
        assertEquals(Instant.ofEpochSecond(1798146481), report.host().now());
        assertEquals(ZoneOffset.ofHours(1), report.host().zone());
        assertEquals(4, report.host().cores());
        assertEquals(5_000_000L * 1024, report.host().used());
        assertEquals(Duration.ofMillis(4200), report.boot().firmware(), "without what the loader took");
        assertEquals(Duration.ofMillis(1900), report.boot().loader());
        assertEquals(Duration.ofMillis(1200), report.boot().kernel());
        assertEquals(Duration.ofMillis(850), report.boot().initrd());
        assertEquals(Duration.ofNanos(7_127_672_000L), report.boot().services());
    }

    @Test
    void aStartThatIsNotOverHasNoTimes() {
        assertNull(ServiceReading.report("@@now\n1798146481 +0000\n@@boot\nUserspaceTimestampMonotonic=2050000\n@@services\n"
                + "Id=a.service\n").boot(), "nor a zero, which would read as fast");
    }

    @Test
    void aContainerSaysNothingOfTheStartOfTheServerItIsOn() {
        var times = ServiceReading.times(Map.of("container", "yes", "FirmwareTimestampMonotonic", "6100000",
                "UserspaceTimestampMonotonic", "900000000", "FinishTimestampMonotonic", "900700000"));
        assertEquals(Duration.ofMillis(700), times.total());
    }

    @Test
    void whatASocketStartsComesBackWithIt() {
        ServicesReport report = report();
        assertEquals(Standing.RUNNING, report.unit("ssh.service").standing(), "ssh is started by its socket at boot");
        assertEquals(BootState.INDIRECT, report.unit("ssh.service").boot());
        assertEquals(Spared.CALLED, report.unit("cups.service").spared());
        assertEquals(Standing.IDLE, report.unit("cups.service").standing(), "its socket waits in its place");
    }

    /** dmesg.service of Debian and Ubuntu: nothing in its file says that it ends, and it is over in four seconds. */
    private static final String ONCE = """
            Id=dmesg.service
            ActiveState=inactive
            SubState=dead
            FragmentPath=/usr/lib/systemd/system/dmesg.service
            UnitFileState=enabled
            ActiveEnterTimestamp=Wed 2026-12-23 21:08:06 UTC
            InactiveEnterTimestamp=Wed 2026-12-23 21:08:10 UTC
            Type=idle
            Restart=no
            ExecMainCode=1
            """;

    private static ServiceUnit once(String from, String to) {
        ServicesReport report = ServiceReading.report(START + ONCE.replace(from, to) + "@@end\n");
        return report.unit("dmesg.service");
    }

    @Test
    void whatEndsWellAsTheServerStartsIsDone() {
        assertEquals(Spared.DONE, once("", "").spared());
        assertEquals(Standing.IDLE, once("", "").standing());
        assertTrue(once("", "").oneShot());
        assertEquals(Standing.NOT_RUNNING, once("21:08:10", "23:41:00").standing(), "it ran for hours, then stopped");
        assertEquals(Standing.NOT_RUNNING, once("ExecMainCode=1", "ExecMainCode=1\nExecMainStatus=3").standing(), "it ended badly");
        assertEquals(Standing.NOT_RUNNING, once("ExecMainCode=1", "ExecMainCode=2\nExecMainStatus=15").standing(), "it was stopped");
        assertEquals(Standing.NOT_RUNNING, once("21:08", "22:40").standing(), "somebody started it since");
        assertEquals(Standing.NOT_RUNNING, once("Restart=no", "Restart=always").standing(), "it was to go on");
        assertEquals(Standing.NOT_RUNNING, once("/usr/lib/systemd", "/etc/systemd").standing(),
                "one that somebody wrote here and that ends at once is not expected to");
    }

    @Test
    void whatIsMeantForAnotherMachineIsNotMissing() {
        assertEquals(Spared.UNMET, report().unit("open-vm-tools.service").spared());
        assertEquals(Standing.IDLE, report().unit("open-vm-tools.service").standing());
    }

    @Test
    void whatIsTurnedOnForThisStartOnlyIsLost() {
        ServicesReport report = report();
        assertEquals(Standing.WILL_NOT_RETURN, report.unit("shop-sync.service").standing(), "its link goes when the server does");
        assertEquals(Standing.RUNNING, report.unit("postgresql@17-main.service").standing(), "that one is made at each start");
    }

    @Test
    void portsAreThoseOfTheServiceThatHoldsThem() {
        ServicesReport report = report();
        assertEquals(List.of(new Door(80, false, false), new Door(8081, false, true), new Door(443, true, false)),
                report.doors("nginx.service"), "what somebody calls first comes first, and a port of two addresses is there once");
        assertEquals(List.of(new Door(22, false, false)), report.doors("ssh.service"), "the socket holds it for the service");
        assertEquals(List.of(new Door(5432, false, true)), report.doors("postgresql@17-main.service"));
        assertEquals(List.of(new Door(2375, false, false)), report.doors("docker.service"), "8080 is one of a container");
        assertTrue(report.doors("cups.service").isEmpty(), "a file is no port");
        assertTrue(report.knowsPorts());
    }

    @Test
    void olderServersSayItByTheProcess() {
        ServicesReport report = ServiceReading.report(START + SERVICES + """
                @@ports
                tcp LISTEN 0 511 0.0.0.0:80 0.0.0.0:* users:(("nginx",pid=813,fd=6),("nginx",pid=812,fd=6)) ino:4080 sk:1 <->
                @@groups
                812 /system.slice/nginx.service
                813 /system.slice/nginx.service
                @@end
                """);
        assertEquals(List.of(new Door(80, false, false)), report.doors("nginx.service"));
        assertTrue(report.knowsPorts());
    }

    @Test
    void anAccountThatMayNotSeeThemIsNotToldThereAreNone() {
        ServicesReport report = ServiceReading.report(START + SERVICES + """
                @@ports
                tcp LISTEN 0 511 0.0.0.0:80 0.0.0.0:* ino:4080 sk:1 <->
                @@groups
                @@end
                """);
        assertTrue(report.doors("nginx.service").isEmpty());
        assertFalse(report.knowsPorts());
        assertEquals(List.of(new Door(22, false, false)), report.doors("ssh.service"), "its socket says it to anybody");
    }

    @Test
    void whatStartsAServiceIsReadWithItsHour() {
        var starters = report().starters("shop-backup.service");
        assertEquals(1, starters.size());
        assertEquals("shop-backup.timer", starters.get(0).unit());
        assertTrue(starters.get(0).armed());
        assertEquals(Instant.parse("2026-12-25T03:00:00Z"), starters.get(0).next());
        assertEquals(Instant.parse("2026-12-24T03:00:07Z"), starters.get(0).last());
    }

    @Test
    void aServerWithoutSystemdSaysSo() {
        ServicesReport report = ServiceReading.report("@@absent\n@@end\n");
        assertTrue(report.absent());
        assertTrue(report.units().isEmpty());
    }

    // One of them

    private static final String LIFE = """
            @@life
            1798140000000000 9000000 39f53479d3a045ac8e11786248231fbf afd5bb087d4944da825aa326f5500726 - - - -
            @@code 0
            @@settings
            [Service]
            Restart=always

            @@file
            # /etc/systemd/system/shop-api.service
            [Service]
            ExecStart=/srv/shop/api/run
            @@reads
            f\t/etc/shop/api.env
            d\t/etc/shop
            @@end
            """;

    @Test
    void oneServiceIsReadWithItsLifeAndItsFiles() {
        Look look = ServiceReading.look(LIFE, ZoneOffset.UTC, ServiceUnit.of("shop-api.service", "", "loaded", "active", "running"));
        assertTrue(look.read());
        assertFalse(look.closed());
        assertEquals(1, look.life().moments().size());
        assertEquals("[Service]\nRestart=always", look.settings());
        assertTrue(look.file().startsWith("# /etc/systemd/system/shop-api.service"));
        assertEquals(List.of(new Kept("/etc/shop/api.env", false), new Kept("/etc/shop", true)), look.reads());
        assertEquals(Trouble.NONE, look.trouble());
    }

    @Test
    void aJournalThatDidNotAnswerIsNotAnEmptyOne() {
        ServiceUnit unit = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running");
        assertFalse(ServiceReading.look("@@life\n@@code 124\n@@closed\n@@end", ZoneOffset.UTC, unit).read());
        Look nothing = ServiceReading.look("@@life\n@@code 1\n@@closed\n@@end", ZoneOffset.UTC, unit);
        assertTrue(nothing.read(), "some versions end so when there is nothing to read");
        assertTrue(nothing.closed());
        assertEquals(AppLife.NONE.moments(), nothing.life().moments());
    }

    @Test
    void whatAFailedOneNeedsIsAskedForAndReadBack() {
        UnitFacts facts = new UnitFacts(Map.of("ExecStart", "{ path=/srv/shop/mailer.sh ; argv[]=/srv/shop/mailer.sh",
                "WorkingDirectory", "/srv/shop"));
        String script = ServiceReading.look("shop-mailer.service", facts, true);
        assertTrue(script.startsWith("set -- 'shop-mailer.service' '/srv/shop/mailer.sh' '/srv/shop'"), script.substring(0, 90));
        assertTrue(ServiceReading.look("shop-mailer.service", facts, false).startsWith("set -- 'shop-mailer.service'\n"));

        Trouble trouble = ServiceReading.look("""
                @@life
                @@code 0
                @@step
                shop-mailer.service: Failed at step EXEC spawning /srv/shop/mailer.sh: Permission denied
                @@around
                ExecStartPre={ path=/srv/shop/check ; argv[]=/srv/shop/check --all ; ignore_errors=no ; start_time=[n/a] ; stop_time=[n/a] ; pid=0 ; code=exited ; status=2/INVALIDARGUMENT }
                @@needed
                /srv/shop/mailer.sh\t-rw-r--r--\t/bin/bash\t-rwxr-xr-x
                /srv/shop\tmissing\t\t
                /srv/keys\tclosed\t\t
                @@end
                """, ZoneOffset.UTC, ServiceUnit.of("shop-mailer.service", "", "loaded", "failed", "failed")).trouble();
        assertEquals("EXEC", trouble.step());
        assertEquals("/srv/shop/mailer.sh", trouble.path());
        assertEquals("Permission denied", trouble.answer());
        assertEquals(new Trouble.Around("/srv/shop/check --all", 2, false), trouble.around().get(0));
        assertEquals(Trouble.State.THERE, trouble.file("/srv/shop/mailer.sh").state());
        assertTrue(trouble.file("/srv/shop/mailer.sh").inert(), "nobody may run it");
        assertEquals("/bin/bash", trouble.file("/srv/shop/mailer.sh").runs());
        assertEquals(Trouble.State.MISSING, trouble.file("/srv/shop").state());
        assertEquals(Trouble.State.CLOSED, trouble.file("/srv/keys").state());
    }

    @Test
    void whatWasWrittenSinceItStartedComesNewestFirst() {
        Map<String, List<Change>> changes = ServiceReading.changes("""
                nginx.service\tsettings\t1798140000\t/etc/nginx/nginx.conf
                nginx.service\tprogram\t1798143000\t/usr/sbin/nginx
                shop-api.service\tcode\t1798144000\t/srv/shop/api/.git/logs/HEAD
                @@end
                """);
        assertEquals(List.of(Change.Kind.PROGRAM, Change.Kind.SETTINGS), changes.get("nginx.service").stream().map(Change::kind)
                .toList());
        assertEquals("/srv/shop/api", changes.get("shop-api.service").get(0).path(), "what git wrote is said of its folder");
        assertEquals(2, changes.size());
    }

    @Test
    void whatTheServerWaitedForIsOneChain() {
        BootStory story = ServiceReading.boot("""
                @@chain
                The time when unit became active or started is printed after the "@" character.
                The time the unit took to start is printed after the "+" character.

                graphical.target @22.560s
                └─multi-user.target @22.560s
                  └─docker.service @13.140s +9.419s
                    └─network-online.target @13.100s
                      └─systemd-networkd-wait-online.service @5.050s +8.040s
                        └─systemd-networkd.service @4.750s +281ms
                          ├─systemd-udevd.service @1.200s +4.300s
                          └─system.slice
                @@end
                """);
        assertEquals(List.of("systemd-udevd.service", "systemd-networkd.service", "systemd-networkd-wait-online.service",
                "network-online.target", "docker.service", "multi-user.target", "graphical.target"), story.steps().stream()
                .map(BootStory.Step::unit).toList());
        assertEquals(Duration.ofMillis(9419), story.steps().get(4).took());
        assertTrue(story.has("docker.service"));
        assertNull(ServiceReading.boot("@@chain\nBootup is not yet finished.\n@@end"));
    }

    @Test
    void theScriptsOnlyRead() {
        for (String script : List.of(ServiceReading.READ, ServiceReading.BOOT, ServiceReading.look("shop-api.service",
                UnitFacts.UNKNOWN, true), ServiceReading.changed(List.of("a.service\t1\tsettings\t/etc/a")))) {
            for (String changes : List.of(" start ", " stop ", " restart ", " reload", "enable", "disable", "rm ", "mv ", "chmod",
                    "tee ", "kill", "daemon-reload", "reset-failed")) {
                String code = script.lines().filter(line -> !line.strip().startsWith("#")).reduce("", (a, b) -> a + "\n" + b);
                assertFalse(code.contains(changes), () -> "it says \"" + changes + "\"");
            }
        }
    }
}
