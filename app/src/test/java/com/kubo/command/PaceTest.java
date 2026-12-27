package com.kubo.command;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How long a screen leaves a server alone between two readings nobody asked for. */
class PaceTest {

    @Test
    void whatIsAskedAgainWhenTheLineIsBackDoesNotWaitForTheRest() throws InterruptedException {
        Pace pace = new Pace();
        pace.begins();
        Thread.sleep(30);
        pace.ends();
        assertFalse(pace.rested());
        pace.lineBack();
        assertTrue(pace.rested());
    }

    @Test
    void theTimeAReadingWaitedBehindOthersIsNotItsOwn() throws InterruptedException {
        Pace pace = new Pace();
        pace.begins();
        Thread.sleep(40);
        pace.ends(0);
        assertTrue(pace.rested());
    }

    @Test
    void theTimeALineWasAwayIsNotTheServers() throws InterruptedException {
        AtomicBoolean broke = new AtomicBoolean();
        AtomicReference<Instant> asked = new AtomicReference<>();
        Pace pace = new Pace(since -> {
            asked.set(since);
            return broke.get();
        });
        Instant before = Instant.now();
        pace.begins();
        Thread.sleep(30);
        pace.ends();
        assertFalse(pace.rested(), "the server took that long");
        assertFalse(asked.get().isBefore(before), "asked of the time of this reading only");

        broke.set(true);
        pace.begins();
        Thread.sleep(30);
        pace.ends();
        assertTrue(pace.rested(), "the line did");
    }

    @Test
    void aReadingIsFollowedByFourTimesWhatItTook() {
        assertEquals(Duration.ofMillis(800).toNanos(), Pace.rest(Duration.ofMillis(200).toNanos()));
        assertEquals(Duration.ofSeconds(32).toNanos(), Pace.rest(Duration.ofSeconds(8).toNanos()));
    }

    @Test
    void theRestIsNeverLongerThanAMinute() {
        assertEquals(Duration.ofMinutes(1).toNanos(), Pace.rest(Duration.ofSeconds(76).toNanos()));
        assertEquals(0, Pace.rest(-5));
    }

    @Test
    void aSlowAnswerHoldsTheNextReadingBack() throws InterruptedException {
        Pace pace = new Pace();
        assertTrue(pace.rested(), "nothing was read yet");

        pace.begins();
        Thread.sleep(120);
        pace.ends();

        assertFalse(pace.rested());
        assertTrue(pace.restMillis(10) > 200, "what is left: " + pace.restMillis(10));
        assertEquals(60_000, pace.restMillis(60_000), "a period longer than the rest is kept");
    }
}
