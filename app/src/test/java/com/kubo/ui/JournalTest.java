package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.command.CommandEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

@DisplayName("Journal")
class JournalTest {

    @Test
    @DisplayName("a program the server does not have is none, not a failure")
    void aMissingProgramIsNoFailure() {
        assertTrue(Journal.missing(entry(127, "bash: line 1: redis-cli: command not found")));
        assertTrue(Journal.missing(entry(1, "sudo: docker: command not found\n")));
        assertTrue(Journal.missing(entry(1, "/bin/sh: 1: docker: not found\n")));
        assertFalse(Journal.missing(entry(1, "Unit shop-api.service not found.")));
        assertFalse(Journal.missing(entry(1, "permission denied while trying to connect to the docker API")));
        assertFalse(Journal.missing(entry(0, "")));
        assertFalse(Journal.missing(entry(CommandEntry.NOT_RUN, "timed out")));
    }

    private static CommandEntry entry(int exitCode, String error) {
        return new CommandEntry(Instant.EPOCH, "redis-cli ping", false, exitCode, "", error, Duration.ZERO);
    }
}
