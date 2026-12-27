package com.kubo.monitor;

import com.kubo.monitor.Usage.Share;
import com.kubo.monitor.Usage.What;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who uses the processor and the memory, from what the system counts. */
class UsageTest {

    private static final String ID = "3f2a9c0d1e4b5a6978c0d1e2f3a4b5c6d7e8f90123456789abcdef0123456789";

    private static String answer(String cpu, String... lines) {
        return "@@here\n203.0.113.5\n@@use\n" + cpu + "\nMemTotal:       1000000 kB\nMemAvailable:    400000 kB\n" + String.join("\n", lines)
                + "\n@@over\n";
    }

    private static String group(String path, long worked, long bytes, String first) {
        return "group\t" + worked + "\t" + bytes + "\t2\t" + first + "\t" + path;
    }

    private static String one(int pid, int parent, long worked, long bytes, String called) {
        return "one\t" + pid + "\t" + parent + "\t" + worked + "\t" + bytes + "\t" + called;
    }

    private static Share share(List<Share> all, String name) {
        return all.stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void theMachineIsCountedWhole() {
        Usage first = Usage.parse(answer("cpu  100 0 50 800 50 0 0 0 0 0"));
        Usage then = Usage.parse(answer("cpu  160 0 70 1050 70 0 0 0 0 0"));
        assertEquals(1000, first.ticks());
        assertEquals(850, first.idle());
        assertEquals("203.0.113.5", first.here());
        assertEquals(600_000L * 1024, first.used());
        // 350 more were counted, 270 of them with nothing to do or waiting for a disk.
        assertEquals(80 / 350.0, then.busySince(first), 1e-9);
        assertTrue(first.busySince(null) < 0);
        assertTrue(first.busySince(then) < 0);
    }

    @Test
    void whatIsCutShortIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Usage.parse("@@use\ncpu 1 2 3"));
        assertThrows(IllegalArgumentException.class, () -> Usage.parse(null));
    }

    @Test
    void eachProgramHasItsPartOfAllTheProcessors() {
        Usage first = Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0", group("/system.slice/nginx.service", 5_000_000, 100, "nginx")));
        Usage then = Usage.parse(answer("cpu 500 0 0 1500 0 0 0 0", group("/system.slice/nginx.service", 7_500_000, 200, "nginx")));
        Share nginx = then.since(first, Map.of()).get(0);
        // 2.5 seconds out of the 10 there were.
        assertEquals(0.25, nginx.cpu(), 1e-9);
        assertEquals(200, nginx.bytes());
        assertEquals(What.SERVICE, nginx.what());
        assertEquals("nginx", nginx.key());
        assertEquals(0, then.since(null, Map.of()).get(0).cpu());
    }

    @Test
    void oneThatStartedAgainCountsFromZero() {
        Usage first = Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0", group("/system.slice/a.service", 9_000_000, 1, "a")));
        Usage then = Usage.parse(answer("cpu 0 0 0 2000 0 0 0 0", group("/system.slice/a.service", 1_000_000, 1, "a"),
                group("/system.slice/b.service", 2_000_000, 1, "b")));
        List<Share> all = then.since(first, Map.of());
        assertEquals(0.1, share(all, "a").cpu(), 1e-9);
        assertEquals(0.2, share(all, "b").cpu(), 1e-9);
    }

    @Test
    void aProcessSeenForTheFirstTimeIsNotSaidToHaveWorkedItsWholeLifeJustNow() {
        Usage first = Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0"));
        Usage then = Usage.parse(answer("cpu 0 0 0 2000 0 0 0 0", one(40, 1, 5_000_000, 9_000_000, "vim")));
        assertEquals(0, then.since(first, Map.of()).get(0).cpu());
    }

    @Test
    void theAppsOfPm2AreToldApartWithWhatTheyStart() {
        Usage read = Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0", "app\t210\t/home/nell/.pm2/pids/shop-api-0.pid",
                "app\t220\t/home/nell/.pm2/pids/shop-api-1.pid", "app\t230\t/home/nell/.pm2/pids/shop-worker-2.pid",
                one(200, 1, 2_000_000, 60, "PM2 v6.0.8: God"), one(210, 200, 2_000_000, 100, "node"), one(220, 200, 2_000_000, 100, "node"),
                one(230, 200, 2_000_000, 50, "node"), one(231, 230, 2_000_000, 25, "ffmpeg"), one(300, 1, 2_000_000, 7, "bash")));
        List<Share> all = read.since(null, Map.of());
        assertEquals(200, share(all, "shop-api").bytes());
        assertEquals(75, share(all, "shop-worker").bytes());
        assertEquals(What.APP, share(all, "shop-worker").what());
        assertEquals("shop-worker", share(all, "shop-worker").key());
        assertEquals(60, share(all, "pm2").bytes());
        assertEquals("", share(all, "bash").key());
    }

    @Test
    void theWayInIsTheServiceItIsWithItsSessions() {
        String listener = one(76, 1, 90_000, 1_700_000, "sshd") + "\t/system.slice/ssh.service";
        String session = one(812, 76, 1_200_000, 9_000_000, "sshd-session") + "\t/user.slice/user-1000.slice/session-4.scope";
        String shell = one(830, 812, 2_000_000, 9_000_000, "bash") + "\t/user.slice/user-1000.slice/session-4.scope";
        List<Share> all = Usage.parse(answer("cpu  0 0 0 0 0 0 0 0", listener, session, shell)).since(null, Map.of());
        assertEquals(2, all.size());
        assertEquals(new Share("ssh", What.SERVICE, "ssh", 0, 10_700_000), share(all, "ssh"));
        assertEquals(What.PROGRAM, share(all, "bash").what());

        List<Share> byHand = Usage.parse(answer("cpu  0 0 0 0 0 0 0 0", one(9, 1, 0, 1_700_000, "sshd") + "\t/")).since(null, Map.of());
        assertEquals(new Share("sshd", What.PROGRAM, "", 0, 1_700_000), share(byHand, "sshd"), "no service started it");
    }

    @Test
    void whatIsInABoxIsCalledByTheNameOfTheBox() {
        Usage read = Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0",
                group("/system.slice/docker-" + ID + ".scope", 1, 10, "postgres"),
                group("/kubepods.slice/kubepods-pod1.slice/cri-containerd-" + "ab".repeat(32) + ".scope", 1, 11, "etcd"),
                group("/lxc/101/ns/system.slice/nginx.service", 1, 12, "nginx"), group("/lxc/101/ns/system.slice/cron.service", 1, 3, "cron"),
                group("/machine.slice/machine-qemu\\x2d1\\x2dshop\\x2ddb.scope", 1, 13, "qemu-system-x86"),
                group("/qemu.slice/104.scope", 1, 14, "kvm"),
                group("/system.slice/system-postgresql.slice/postgresql@16-main.service", 1, 15, "postgres"),
                group("/user.slice/user-1000.slice/user@1000.service/app.slice/shop-sync.service", 1, 16, "node")));
        List<Share> all = read.since(null, Map.of(ID, "shop-db"));
        assertEquals(new Share("shop-db", What.CONTAINER, "shop-db", 0, 10), all.get(0));
        assertEquals(new Share("etcd", What.CONTAINER, "", 0, 11), all.get(1));
        assertEquals(new Share("101", What.CONTAINER, "", 0, 15), all.get(2));
        assertEquals(new Share("shop-db", What.MACHINE, "shop-db", 0, 13), all.get(3));
        assertEquals(new Share("104", What.MACHINE, "104", 0, 14), all.get(4));
        assertEquals(new Share("postgresql", What.SERVICE, "postgresql@16-main", 0, 15), all.get(5));
        assertEquals(new Share("shop-sync", What.PROGRAM, "", 0, 16), all.get(6));
        assertTrue(read.strangers(Map.of(ID, "shop-db")));
        assertFalse(read.strangers(Map.of(ID, "shop-db", "ab".repeat(32), "etcd")));
    }

    @Test
    void theOneThatUsesTheMostIsFirstAndTheOrderHoldsStill() {
        UseWatch watch = new UseWatch();
        watch.read(Usage.parse(answer("cpu 0 0 0 1000 0 0 0 0", group("/system.slice/a.service", 0, 100_000_000, "a"),
                group("/system.slice/b.service", 0, 200_000_000, "b"))), Map.of());
        assertTrue(watch.busy() < 0);
        assertEquals(List.of("b", "a"), watch.shares().stream().map(Share::name).toList());
        // Half of the processors for one that holds little: it goes first, at the first reading that can tell.
        watch.read(Usage.parse(answer("cpu 500 0 0 1500 0 0 0 0", group("/system.slice/a.service", 5_000_000, 100_000_000, "a"),
                group("/system.slice/b.service", 0, 200_000_000, "b"))), Map.of());
        assertEquals(0.5, watch.busy(), 1e-9);
        assertEquals(List.of("a", "b"), watch.shares().stream().map(Share::name).toList());
        assertEquals(1_024_000_000L, watch.memory());
        // The server started again: nothing to compare with, and nothing made up.
        watch.read(Usage.parse(answer("cpu 1 0 0 9 0 0 0 0", group("/system.slice/a.service", 10, 1, "a"))), Map.of());
        assertTrue(watch.busy() < 0);
        assertEquals(0, watch.shares().get(0).cpu());
    }

    @Test
    void twoThatUseAsMuchDoNotTakeEachOthersPlaceForNothing() {
        Share a = new Share("a", What.SERVICE, "a", 0, 0);
        Share b = new Share("b", What.SERVICE, "b", 0, 0);
        Map<Share, Double> close = Map.of(a, 0.10, b, 0.115);
        assertEquals(List.of(a, b), UseWatch.ranked(List.of(b, a), List.of("SERVICE:a", "SERVICE:b"), close::get));
        assertEquals(List.of(b, a), UseWatch.ranked(List.of(b, a), List.of(), close::get));
        Map<Share, Double> far = Map.of(a, 0.10, b, 0.2);
        assertEquals(List.of(b, a), UseWatch.ranked(List.of(b, a), List.of("SERVICE:a", "SERVICE:b"), far::get));
    }
}
