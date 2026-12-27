package com.kubo.command;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is said to only read, for as long as it is being read and no longer. */
class OnlyReadingTest {

    @Test
    void itHoldsForTheWorkAndNotAfter() {
        assertFalse(OnlyReading.here());
        assertEquals("read", OnlyReading.of(() -> {
            assertTrue(OnlyReading.here());
            assertTrue(OnlyReading.of(OnlyReading::here));
            assertTrue(OnlyReading.here(), "the reading inside another does not end it");
            return "read";
        }));
        assertFalse(OnlyReading.here());
    }

    @Test
    void aReadingThatFailsIsOverToo() {
        assertThrows(IllegalStateException.class, () -> OnlyReading.of(() -> {
            throw new IllegalStateException("no answer");
        }));
        assertFalse(OnlyReading.here());
    }

    @Test
    void anotherThreadMayBeChangingSomething() throws InterruptedException {
        AtomicBoolean there = new AtomicBoolean(true);
        OnlyReading.of(() -> {
            Thread other = new Thread(() -> there.set(OnlyReading.here()));
            other.start();
            try {
                other.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
        assertFalse(there.get());
    }

    @Test
    void theServerIsGivenOneSecondMoreThanWhatIsWaitedHere() {
        String command = "timeout -k 2 " + OnlyReading.SECONDS + " sh";
        assertEquals("timeout -k 2 16 sh", OnlyReading.within(command, Duration.ofSeconds(15)));
        assertEquals("timeout -k 2 2 sh", OnlyReading.within(command, Duration.ofMillis(500)));
        assertEquals("uptime", OnlyReading.within("uptime", Duration.ofSeconds(15)));
    }
}
