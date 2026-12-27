package com.kubo.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which files of a journal are opened: those written when it matters, and not a year of them. */
class JournalFilesTest {

    @Test
    void theFilesOfARunAreThoseWrittenAroundIt() {
        String files = JournalFiles.between(1_000_000, 1_000_600);
        assertTrue(files.contains("-v s=999880 -v e=1000720"), files);
        assertTrue(files.contains("tail -n 4"), files);
    }

    @Test
    void aRunThatGoesOnReadsUpToNow() {
        assertTrue(JournalFiles.between(60, 0).contains("-v s=0 -v e=9999999999"));
    }

    @Test
    void theNewestAreCountedInDaysAndInFiles() {
        String files = JournalFiles.newest(7, 6);
        assertTrue(files.contains("- 604800"), files);
        assertTrue(files.contains("-v n=6"), files);
        assertTrue(files.startsWith("j=$(") && files.endsWith(")"), files);
    }

    @Test
    void aDamagedFileIsLeftOutRatherThanHaveThemAllRefused() {
        for (String files : new String[] {JournalFiles.newest(7, 6), JournalFiles.between(1_000_000, 0), JournalFiles.sinceStart(8)}) {
            assertTrue(files.contains("journalctl -q -n 0 $j >/dev/null 2>&1 || j=$(for f in $j; do"), files);
        }
    }

    @Test
    void whatWasLeftOutSinceTheStartIsKnown() {
        assertTrue(JournalFiles.sinceStart(8).contains("sed -n 9p"));
    }
}
