package com.kubo.monitor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import java.util.List;

/** A server says it waits for a reboot only when one would really bring it another kernel. */
class KernelsTest {

    private static final String STARTED = "btime 1797960164";

    @Test
    void theNewestOneInstalledSinceItStarted() {
        assertEquals("6.1.0-31-amd64", Kernels.waiting(List.of("runs 6.1.0-28-amd64", STARTED,
                "1797092899 /boot/vmlinuz-6.1.0-28-amd64", "1797961000 /boot/vmlinuz-6.1.0-30-amd64",
                "1797962000 /boot/vmlinuz-6.1.0-31-amd64")));
        assertEquals("6.12.0-55.9.1.el10_0.x86_64", Kernels.waiting(List.of("runs 6.12.0-9.1.1.el10_0.x86_64", STARTED,
                "1797962000 /boot/vmlinuz-6.12.0-55.9.1.el10_0.x86_64")));
        assertEquals("6.12.62+rpt-rpi-v8", Kernels.waiting(List.of("runs 6.12.47+rpt-rpi-v8", STARTED,
                "1797962000 /boot/vmlinuz-6.12.62+rpt-rpi-2712", "1797962000 /boot/vmlinuz-6.12.62+rpt-rpi-v8")));
    }

    @Test
    void theOnesThatChangeNothing() {
        // There before it started: it was passed over, and would be again.
        assertEquals("", Kernels.waiting(List.of("runs 6.1.0-28-amd64", STARTED,
                "1797092899 /boot/vmlinuz-6.1.0-31-amd64")));
        // Put back, or older than the one that runs.
        assertEquals("", Kernels.waiting(List.of("runs 6.1.0-28-amd64", STARTED,
                "1797962000 /boot/vmlinuz-6.1.0-27-amd64", "1797962000 /boot/vmlinuz-6.1.0-28-amd64")));
        // Another kind of kernel, which this server does not start on.
        assertEquals("", Kernels.waiting(List.of("runs 6.8.0-49-generic", STARTED,
                "1797962000 /boot/vmlinuz-6.8.0-51-lowlatency")));
    }

    @Test
    void theModulesOfTheOneThatRunsAreGone() {
        assertEquals("6.12.4-arch1-1", Kernels.waiting(List.of("runs 6.12.1-arch1-1", STARTED,
                "gone 6.12.4-arch1-1")));
    }

    @Test
    void aContainerSaysNothing() {
        assertEquals("", Kernels.waiting(List.of()));
    }
}
