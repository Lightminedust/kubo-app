package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;

/** The kernels of a server, by the names of their packages. */
class KernelsTest {

    @ParameterizedTest
    @CsvSource({
            "linux-image-7.0.0-56-generic, 7.0.0-56-generic, generic",
            "linux-image-unsigned-6.8.0-45-lowlatency, 6.8.0-45-lowlatency, lowlatency",
            "linux-image-6.1.0-18-cloud-amd64, 6.1.0-18-cloud-amd64, cloud-amd64",
            "linux-image-6.12.38+deb13-amd64, 6.12.38+deb13-amd64, amd64",
            "linux-image-6.12.34+rpt-rpi-v8, 6.12.34+rpt-rpi-v8, rpi-v8",
    })
    void theOneAPackageHolds(String name, String release, String flavour) {
        assertEquals(release, Kernels.release(name));
        assertEquals(flavour, Kernels.flavour(release));
    }

    @Test
    void whatOnlyNamesTheLatestHoldsNone() {
        assertNull(Kernels.release("linux-image-generic"));
        assertNull(Kernels.release("linux-headers-7.0.0-56-generic"));
        assertNull(Kernels.release("nginx"));
    }

    @Test
    void whatGoesWithAKernel() {
        assertTrue(Kernels.partOf("linux-headers-generic", "linux-meta"));
        assertTrue(Kernels.partOf("bpftool", "linux"));
        assertTrue(Kernels.partOf("linux-modules-7.0.0-56-generic", "linux"));
        assertFalse(Kernels.partOf("util-linux", "util-linux"));
        assertFalse(Kernels.partOf("linux-base", "linux-base"));
    }

    @Test
    void theNewestOfItsKindWaits() {
        List<Pack> packs = packs("linux-image-7.0.0-44-generic", "linux-image-7.0.0-56-generic", "linux-image-7.0.0-9-generic",
                "linux-image-7.0.0-99-lowlatency");
        assertEquals("7.0.0-56-generic", Kernels.waiting(packs, "7.0.0-44-generic"));
        assertNull(Kernels.waiting(packs, "7.0.0-56-generic"));
    }

    @Test
    void aKernelThatCameFromElsewhereSaysNothing() {
        assertNull(Kernels.waiting(packs("linux-image-7.0.0-56-generic"), "6.6.87.2-microsoft-standard-WSL2"));
        assertNull(Kernels.waiting(List.of(), "7.0.0-44-generic"));
    }

    private static List<Pack> packs(String... names) {
        return Arrays.stream(names).map(name -> new Pack(name, "1", 1, "kernel", "optional", false, "ii", "linux", List.of(),
                List.of(), List.of(), "", null, false, false)).toList();
    }
}
