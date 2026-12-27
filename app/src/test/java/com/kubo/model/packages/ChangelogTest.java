package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.List;

/** What those who keep a package wrote of its versions. */
class ChangelogTest {

    private static final String CURL = """
            curl (8.18.0-1ubuntu2.9) resolute-security; urgency=medium

              * SECURITY UPDATE: Double free in the handling of a proxy
                - debian/patches/CVE-2026-1001.patch: release it once, in
                  lib/proxy.c.
                - CVE-2026-1001
              * SECURITY UPDATE: A cookie that goes
                to another site
                - CVE-2026-1002

             -- Alex Martin <alex@example.org>  Tue, 08 Dec 2026 10:11:12 +0000

            curl (8.18.0-1ubuntu2.8) resolute; urgency=medium

              * Follow redirects again (LP: #123456)

             -- Sam Diaz <sam@example.org>  Mon, 02 Nov 2026 08:00:00 +0000

            curl (8.18.0-1ubuntu2.7) resolute; urgency=medium

              * SECURITY UPDATE: something older
                - CVE-2026-0900

             -- Alex Martin <alex@example.org>  Mon, 05 Oct 2026 08:00:00 +0000
            """;

    @Test
    void onlyWhatCameSinceIsKept() {
        Changelog log = Changelog.read(CURL, "8.18.0-1ubuntu2.7");

        assertEquals(List.of("8.18.0-1ubuntu2.9", "8.18.0-1ubuntu2.8"), log.entries().stream().map(Changelog.Entry::version).toList());
        assertEquals(List.of("CVE-2026-1001", "CVE-2026-1002"), log.flaws());
        Changelog.Entry last = log.entries().get(0);
        assertEquals("resolute-security", last.suite());
        assertEquals(List.of("SECURITY UPDATE: Double free in the handling of a proxy",
                "SECURITY UPDATE: A cookie that goes to another site"), last.points());
        assertEquals("Tue, 08 Dec 2026 10:11:12 +0000", last.signed());
        assertTrue(log.entries().get(1).flaws().isEmpty());
    }

    @Test
    void allOfItWhenNoneIsHere() {
        assertEquals(3, Changelog.read(CURL, "").entries().size());
    }

    @Test
    void nothingNewIsNothing() {
        assertTrue(Changelog.read(CURL, "8.18.0-1ubuntu2.9").entries().isEmpty());
        assertTrue(Changelog.read("Get:1 https://changelogs.example.com curl", "1").entries().isEmpty());
    }
}
