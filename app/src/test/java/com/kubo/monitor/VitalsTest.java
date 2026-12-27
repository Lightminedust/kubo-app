package com.kubo.monitor;

import com.kubo.monitor.Vitals.Trouble;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VitalsTest {

    private static String answer(String failed, String reboot, String updates, String disks) {
        return String.join("\n", "@@cpu", "cpu  100 0 100 800 0 0 0 0 0 0", "@@host", "web-01", "@@os",
                "Ubuntu 24.04.1 LTS", "@@cores", "4", "@@load", "9.20 1.00 0.50 2/300 4242", "@@memory",
                "MemTotal:        8000000 kB", "MemFree:          100000 kB", "MemAvailable:     400000 kB", "@@disks",
                "Filesystem 1-blocks Used Available Capacity Mounted on", disks, "@@uptime", "86400.12 1000.00",
                "@@failed", failed, "@@reboot", reboot, "@@updates", updates, "@@again",
                "cpu  130 0 120 850 0 0 0 0 0 0", "");
    }

    @Test
    void readsEveryFigureOfOneAnswer() {
        Vitals read = Vitals.parse(answer("nginx.service loaded failed failed A web server", "yes",
                "12 updates can be applied immediately.\n3 of these updates are standard security updates.",
                "/dev/sda1 1000 700 300 70% /\n/dev/sdb1 1000 940 60 94% /var"));

        assertEquals("web-01", read.hostname());
        assertEquals("Ubuntu 24.04.1 LTS", read.os());
        assertEquals(0.5, read.cpu(), 0.001);
        assertEquals(4, read.cores());
        assertEquals(9.2, read.load());
        assertEquals(0.95, read.memoryUsed(), 0.001);
        assertEquals("/var", read.disk().mountPoint());
        assertEquals(0.94, read.diskUsed(), 0.001);
        assertEquals(List.of("nginx.service"), read.failed());
        assertEquals(12, read.updates());
        assertEquals(86400, read.uptime());
        // What breaks something first, then what can wait.
        assertEquals(List.of(Trouble.SERVICES, Trouble.DISK, Trouble.MEMORY, Trouble.LOAD, Trouble.REBOOT),
                read.concerns().stream().map(Vitals.Concern::trouble).toList());
        assertTrue(read.concern(Trouble.DISK).grave());
        assertFalse(read.concern(Trouble.MEMORY).grave());
    }

    @Test
    void whatTheServerDoesNotSayStaysUnknown() {
        Vitals read = Vitals.parse("@@cpu\n@@host\n@@os\n@@cores\n@@load\n@@memory\n@@disks\n@@uptime\n@@failed\n!\n"
                + "@@reboot\n@@updates\n@@again\n");

        assertEquals(-1, read.cpu());
        assertEquals(-1, read.memoryUsed());
        assertEquals(-1, read.diskUsed());
        assertEquals(-1, read.updates());
        assertEquals(-1, read.uptime());
        assertNull(read.disk());
        assertNull(read.failed(), "a server without systemd did not say that nothing failed");
        assertTrue(read.concerns().isEmpty());
    }

    @Test
    void aQuietServerHasNothingToLookAt() {
        Vitals read = Vitals.parse(answer("", "", "", "/dev/sda1 1000 700 300 70% /")
                .replace("9.20", "0.20").replace("MemAvailable:     400000", "MemAvailable:    4000000"));

        assertEquals(List.of(), read.failed());
        assertTrue(read.concerns().isEmpty());
    }

    @Test
    void whatAMachineAtHomeSaysOfItself() {
        String home = answer("", "", "", "/dev/sda1 1000 700 300 70% /").replace("9.20", "0.20")
                .replace("MemAvailable:     400000", "MemAvailable:    4000000").replace("@@again", String.join("\n",
                "@@kernel", "runs 6.1.0-28-amd64", "btime 1797960164", "1797962000 /boot/vmlinuz-6.1.0-31-amd64",
                "@@heat", "nct6775||temp3|AUXTIN1|117000||", "coretemp||temp1|Package id 0|61000|80000|100000",
                "nvme|nvme0n1|temp1|Composite|44850|84850|89850",
                "@@arrays", "Personalities : [raid1]", "md0 : active raid1 sdc[2](F) sdb[0]",
                "      224256 blocks super 1.2 [2/1] [U_]", "unused devices: <none>", "zfs tank\tONLINE",
                "zfs cold\tDEGRADED", "@@again"));
        Vitals read = Vitals.parse(home);

        // The board's sensor that nothing is wired to does not count.
        assertEquals(61, read.heat().celsius(), 0.01);
        assertEquals(List.of("md0", "cold"), read.broken());
        assertEquals("6.1.0-31-amd64", read.kernel());
        assertTrue(read.reboot());
        assertEquals(List.of(Trouble.ARRAY, Trouble.REBOOT),
                read.concerns().stream().map(Vitals.Concern::trouble).toList());

        // A disk near its limit is worth more than a processor that is fine.
        Vitals hot = Vitals.parse(home.replace("44850", "86850"));
        assertEquals("nvme0n1", hot.heat().disk());
        assertTrue(hot.concern(Trouble.HEAT).grave());
    }

    @Test
    void anotherAnswerIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Vitals.parse("This account is currently not available."));
        assertThrows(IllegalArgumentException.class, () -> Vitals.parse(""));
    }
}
