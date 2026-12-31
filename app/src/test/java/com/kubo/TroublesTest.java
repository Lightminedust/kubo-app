package com.kubo;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.command.NoAnswer;
import org.junit.jupiter.api.Test;

import java.util.logging.Level;
import java.util.logging.LogRecord;

/** A reading that Kubo stopped itself is not written as something that went wrong; everything else is. */
class TroublesTest {

    private static LogRecord told(Throwable why) {
        LogRecord record = new LogRecord(Level.WARNING, "Reading the containers failed");
        record.setThrown(why);
        return record;
    }

    @Test
    void aReadingItStoppedItselfIsNoTrouble() {
        Thread.currentThread().interrupt();
        NoAnswer stopped = new NoAnswer("Interrupted");
        assertTrue(Thread.interrupted(), "it only looks, whoever reads next still has to know");
        assertFalse(Troubles.wrong(told(stopped)));
        assertFalse(Troubles.wrong(told(new IllegalStateException("The page could not be read", stopped))));
    }

    @Test
    void everythingElseIsWritten() {
        assertTrue(Troubles.wrong(told(new NoAnswer("no complete answer within 40 s"))));
        assertTrue(Troubles.wrong(told(new IllegalStateException("Cannot connect to the Docker daemon"))));
        assertTrue(Troubles.wrong(told(null)));
    }
}
