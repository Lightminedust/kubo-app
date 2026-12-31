package com.kubo.tasks;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceTest {

    private static String row(String time, int pid, String words) {
        return "2026-12-24T" + time + "+0100 web cron-stock[" + pid + "]: " + words + "\n";
    }

    @Test
    void whatOneRunWroteIsShownWithoutTheWordsAroundIt() {
        Trace trace = Trace.of(row("09:30:01.000100", 812, "start") + row("09:30:03.500000", 812, "north: 1204 lines")
                + row("09:30:09.400100", 812, "exit 0"));
        assertTrue(trace.ended());
        assertEquals(0, trace.code());
        assertEquals(Duration.ofMillis(8_400), trace.took());
        assertEquals(1, trace.lines().size());
        assertEquals("north: 1204 lines", trace.lines().get(0).message());
    }

    @Test
    void oneThatGoesOnHasNotEnded() {
        Trace trace = Trace.of(row("09:30:01.000100", 812, "start") + row("09:30:03.500000", 812, "north: 1204 lines"));
        assertFalse(trace.ended());
        assertEquals(-1, trace.code());
        assertNull(trace.took());
        assertEquals(1, trace.lines().size());
        assertTrue(Trace.of("").lines().isEmpty());
        assertFalse(Trace.of(row("09:30:01", 812, "exit 12 of 40 done")).ended(), "words of the task that look like it");
    }

    /** Windows ends its programs with numbers of its own, as long as those of its errors. */
    @Test
    void aNumberOfWindowsIsReadToo() {
        assertEquals(0xC000013A, Trace.of(row("09:30:01", 812, "start") + row("09:30:03", 812, "exit 3221225786")).code());
    }

    /** Where nothing is kept, the same words are heard around it. */
    @Test
    void whatIsListenedToIsReadTheSameWay() {
        Trace heard = Trace.heard("start\nproducts 1000\nexit 12\nexit 3\n", 0, Duration.ofSeconds(2));
        assertEquals(3, heard.code());
        assertEquals(java.util.List.of("products 1000", "exit 12"), heard.lines().stream().map(line -> line.message()).toList());
        Trace stopped = Trace.heard("start\nproducts 1000\n\nSession terminated, killing shell... ...killed.\n", 143,
                Duration.ofSeconds(2));
        assertTrue(stopped.ended());
        assertEquals(143, stopped.code());
        assertEquals(1, stopped.lines().size());
        Trace said = Trace.heard("start\nproducts 1000\n\nSession terminated, killing shell...\nexit 143\n ...killed.\nTerminated\n", 143,
                Duration.ofSeconds(4));
        assertEquals(java.util.List.of("products 1000"), said.lines().stream().map(line -> line.message()).toList());
        assertEquals(java.util.List.of("half way"), Trace.of(row("09:30:01", 812, "start") + row("09:30:02", 813, "half way")
                + row("09:30:03", 812, "Terminated") + row("09:30:03", 812, "exit 143")).lines().stream().map(line -> line.message())
                .toList());
        assertEquals("sudo: a password is required", Trace.heard("sudo: a password is required\n", 1, Duration.ZERO).lines().get(0)
                .message());
    }

    /** What it starts writes under processes of their own. */
    @Test
    void whatItStartedIsItsToo() {
        Trace trace = Trace.of(row("19:01:07.590989", 873, "start") + row("19:01:07.591947", 874, "/bin/sh: 1: node: not found")
                + row("19:01:07.592183", 873, "exit 127"));
        assertTrue(trace.ended());
        assertEquals(127, trace.code());
        assertEquals("/bin/sh: 1: node: not found", trace.lines().get(0).message());
        assertEquals(Duration.ofNanos(1_194_000), trace.took());
    }

    @Test
    void aServerThatSaysNoThousandthsIsReadToo() {
        Trace trace = Trace.of("2026-12-24T09:30:01+0100 web cron-stock[812]: start\n2026-12-24T09:30:05+0100 web cron-stock[812]: exit 2\n");
        assertEquals(2, trace.code());
        assertEquals(Duration.ofSeconds(4), trace.took());
        assertTrue(trace.lines().isEmpty());
    }
}
