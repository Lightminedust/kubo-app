package com.kubo.health;

import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Severity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What no program says of the machine it is on, and what its disks could be rid of. */
class MachineCheckTest {

    private static final Instant NOW = Instant.ofEpochSecond(1_800_000_000L);

    private static String answer(String files, String closed, String open, String stopped, String victims, String clock, String docker) {
        return "@@files\n" + files + "\n@@closed\n" + closed + "\n@@open\n" + open + "\n@@stopped\n" + stopped + "\n@@victims\n" + victims
                + "\n@@clock\n" + clock + "\n@@up\n90000\n@@docker\n" + docker + "\n@@over\n";
    }

    private static List<Finding> found(String answer) {
        return MachineCheck.findings(MachineCheck.parse(answer), NOW);
    }

    private static final String ROOM = "/dev/sda1        1000000  100000  900000   10% /";
    private static final String SET = "CanNTP=yes\nNTP=yes\nNTPSynchronized=yes";

    @Test
    void aMachineWithNothingWrongIsSaidToBeWell() {
        List<Finding> found = found(answer(ROOM, "", "/", "0", "", SET, ""));
        assertEquals(1, found.size());
        assertEquals(Severity.FINE, found.get(0).severity());
        assertEquals("never short of memory  ·  on time", found.get(0).detail());
        assertNull(MachineCheck.parse(answer(ROOM, "", "/", "0", "", SET, "")).mortal());
    }

    @Test
    void aContainerThatDoesNotHoldIsSaid() {
        String answer = answer(ROOM, "", "/", "0", "", SET, "/shop-api\talways\n/shop-db\talways").replace("@@over", """
                @@boxes
                shop-api\tRestarting (1) 4 seconds ago
                shop-db\tUp 3 hours (healthy)
                shop-search\tUp 3 hours (unhealthy)
                @@over""");
        List<Finding> found = found(answer);
        assertEquals("shop-api is restarting", found.get(0).title());
        assertEquals("ended on code 1", found.get(0).detail());
        assertEquals(Severity.FIX, found.get(0).severity());
        assertEquals("shop-search does not answer", found.get(1).title());
        assertEquals(List.of("docker", "docker", "machine"), found.stream().map(Finding::area).toList());
        List<Finding> several = found(answer.replace("Up 3 hours (healthy)", "Restarting (137) 1 second ago"));
        assertEquals("2 containers are restarting", several.get(0).title());
        assertEquals("shop-api, shop-db", several.get(0).detail());
        assertEquals("ended on code 137", several.get(0).items().get(1).why());
    }

    @Test
    void whatIsNotKnownIsNotSaidToBeWell() {
        // A container counts the memory of its host, and has no clock of its own.
        assertEquals("", found(answer(ROOM, "", "", "", "", "", "")).get(0).detail());
    }

    @Test
    void aDiskThatTakesNoNewFileIsSaidWhateverTheRoomLeft() {
        List<Finding> found = found(answer("/dev/sda1 1000 990 10 99% /\n/dev/sdb1 1000 910 90 91% /srv/a b", "", "/", "0", "", SET, ""));
        assertEquals(List.of(Severity.FIX, Severity.LOOK), found.stream().map(Finding::severity).toList());
        assertEquals("/srv/a b", found.get(1).focus());
    }

    @Test
    void aDiskClosedByTheSystemIsWrongOnlyWhereItWasMeantToBeOpen() {
        assertEquals("nothing can be written on /srv", found(answer(ROOM, "/srv\n/sysroot", "/\n/srv", "0", "", SET, "")).get(0).title());
        assertEquals(Severity.FINE, found(answer(ROOM, "/sysroot", "/", "0", "", SET, "")).get(0).severity());
    }

    @Test
    void theProgramsStoppedForTheirMemoryAreNamed() {
        String victims = "1799990000.100 shop kernel: Out of memory: Killed process 812 (node) total-vm:1kB\n"
                + "1799995000.200 shop kernel: Memory cgroup out of memory: Killed process 900 (node) total-vm:1kB\n"
                + "1799991000.200 shop kernel: Out of memory: Killed process 77 (mysqld) total-vm:1kB";
        String read = answer(ROOM, "", "/", "3", victims, SET, "");
        Finding short3 = found(read).get(0);
        assertEquals("3 programs stopped for lack of memory", short3.title());
        assertEquals(List.of("node 2 times", "mysqld once"), short3.items().stream().map(one -> one.name() + " " + one.why()).toList());
        // Two weeks ago is no news any more.
        assertEquals(Severity.FINE, found(answer(ROOM, "", "/", "1", "1798700000.1 shop kernel: Out of memory: Killed process 8 (node) x",
                SET, "")).get(0).severity());
    }

    @Test
    void aClockNobodySetsCanBeGivenToATimeServer() {
        assertEquals(Fix.CLOCK, found(answer(ROOM, "", "/", "0", "", "CanNTP=yes\nNTP=no\nNTPSynchronized=no", "")).get(0).fix());
        assertEquals(Fix.NONE, found(answer(ROOM, "", "/", "0", "", "CanNTP=yes\nNTP=yes\nNTPSynchronized=no", "")).get(0).fix());
        assertEquals(Severity.FINE, found(answer(ROOM, "", "/", "0", "", "CanNTP=no\nNTP=no\nNTPSynchronized=no", "")).get(0).severity());
    }

    @Test
    void theContainersThatWouldStayOffAreNamed() {
        Finding lost = found(answer(ROOM, "", "/", "0", "", SET, "/shop-db\talways\n/shop-cache\tno\n/web.1.x\tswarm\n/k8s_a\tno\n/old\ton-failure\n"
                + "/mail\tunless-stopped")).get(0);
        assertEquals("docker", lost.area());
        assertEquals(List.of("shop-cache", "old"), lost.items().stream().map(Finding.Item::name).toList());
        assertTrue(lost.fix().lostAtRestart());
    }

    @Test
    void theContainersNobodyCanAskAboutAreNotSaidToComeBack() {
        List<Finding> found = found(answer(ROOM, "", "/", "0", "", SET, "\n@@unasked\ndocker"));
        assertEquals(List.of(Severity.UNSEEN, Severity.FINE), found.stream().map(Finding::severity).toList());
        assertEquals("docker", found.get(0).area());
    }

    @Test
    void whatIsCutShortIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> MachineCheck.parse("@@files\n" + ROOM));
        assertThrows(IllegalArgumentException.class, () -> Space.parse("@@space\n"));
    }

    // What the disks could be rid of

    @Test
    void whatCanGoIsListedWithTheLargestFirst() {
        List<Space.Room> rooms = Space.parse("""
                @@space
                PACKAGES\tapt\t419840\t/
                JOURNAL\tjournal\t921600\t/var
                APP_LOGS\t/home/nell/.pm2/logs\t2726297\t/
                APP_LOGS\t/home/nell/.pm2/logs\t2726297\t/
                OLD_LOGS\t/var/log\t12\t/var
                @@docker
                /var
                Images\t4.2GB (60%)
                Containers\t0B (0%)
                Local Volumes\t1.1GB (20%)
                Build Cache\t512.5MB
                @@over
                """);
        assertEquals(List.of(Space.Kind.IMAGES, Space.Kind.APP_LOGS, Space.Kind.JOURNAL, Space.Kind.BUILDS, Space.Kind.PACKAGES),
                rooms.stream().map(Space.Room::kind).toList());
        assertEquals("/var", rooms.get(0).mount());
        assertEquals(4_200_000_000L, rooms.get(0).bytes());
        // A hundred megabytes of the journal stay.
        assertEquals(800L << 20, rooms.get(2).bytes());
    }

    @Test
    void theSizesDockerWritesAreRead() {
        assertEquals(0, Space.bytes("0B"));
        assertEquals(1_500, Space.bytes("1.5kB (3%)"));
        assertEquals(0, Space.bytes("what"));
    }

    @Test
    void eachIsFreedByTheProgramThatKeepsIt() {
        assertEquals("apt-get clean", Space.command(new Space.Room(Space.Kind.PACKAGES, 1, "/", "apt")));
        assertEquals("dnf clean packages", Space.command(new Space.Room(Space.Kind.PACKAGES, 1, "/", "dnf")));
        assertEquals("truncate -s 0 '/home/a b/.pm2/logs'/*.log",
                Space.command(new Space.Room(Space.Kind.APP_LOGS, 1, "/", "/home/a b/.pm2/logs")));
        for (Space.Kind kind : Space.Kind.values()) {
            assertTrue(!Space.command(new Space.Room(kind, 1, "/", "x")).contains("rm -"), kind.name());
        }
    }
}
