package com.kubo.monitor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The updates as each package manager lists them. */
class WaitingTest {

    @Test
    void aptWithWhatMendsASecurityHole() {
        Waiting read = Waiting.parse("""
                @@apt
                Inst dpkg [1.23.7ubuntu1] (1.23.7ubuntu1.1 Ubuntu:26.04/resolute-updates, Ubuntu:26.04/resolute-security [amd64])
                Inst curl [8.14.1-2] (8.14.1-2+deb13u2 Debian-Security:13/stable-security [amd64])
                Inst vim [2:9.1.0-1] (2:9.1.0-2 Ubuntu:26.04/resolute-updates [amd64]) []
                @@listed
                1797960297
                """);
        assertEquals(new Waiting(3, 2, 1797960297), read);
        assertEquals(12, read.age(1797960297 + 12 * 86_400 + 60));
    }

    @Test
    void nothingWaitingIsNotTheSameAsNotKnowing() {
        assertEquals(0, Waiting.parse("@@apt\n@@listed\n1797960297\n").updates());
        assertEquals(0, Waiting.parse("@@dnf\nexit 0\n").updates());
        // No list was ever fetched, or the cache is missing.
        assertEquals(-1, Waiting.parse("").updates());
        assertEquals(-1, Waiting.parse("@@dnf\nError: Cache-only enabled but no cache for 'baseos'\nexit 1\n").updates());
    }

    @Test
    void theOthers() {
        assertEquals(2, Waiting.parse("""
                @@dnf

                kernel.x86_64                  6.12.0-55.9.1.el10_0        baseos
                openssl-libs.x86_64            1:3.2.2-16.el10_0.4         baseos
                Obsoleting Packages
                grub2-tools.x86_64             1:2.12-15.el10_0            baseos
                    grub2-tools.x86_64         1:2.12-9.el10               @System
                exit 100
                """).updates());
        assertEquals(1, Waiting.parse("@@pacman\nlinux 6.12.1.arch1-1 -> 6.12.4.arch1-1\n"
                + "nvidia 565-1 -> 570-1 [ignored]\n@@listed\n1797960297\n").updates());
        assertEquals(2, Waiting.parse("@@apk\nInstalled:                Available:\n"
                + "busybox-1.36.1-r28       < 1.36.1-r29\nmusl-1.2.5-r0            < 1.2.5-r1\n@@listed\n1\n").updates());
    }
}
