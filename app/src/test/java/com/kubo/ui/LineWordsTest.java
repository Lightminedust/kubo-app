package com.kubo.ui;

import com.kubo.connection.ssh.LineState;
import com.kubo.connection.ssh.LineState.Stage;
import com.kubo.connection.ssh.LinkLoss;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The few words said of the line to a server. */
class LineWordsTest {

    private static final Instant NOW = Instant.parse("2026-12-24T15:00:00Z");

    private static LineState line(Stage stage, int secondsAgo, Integer nextIn) {
        return new LineState(stage, stage == Stage.UP ? null : LinkLoss.Cause.CUT, "", NOW.minusSeconds(secondsAgo), 2,
                nextIn == null ? null : NOW.plusMillis(nextIn), null);
    }

    @Test
    void nothingIsSaidWhileItAnswers() {
        assertEquals("", LineWords.of(line(Stage.UP, 4, null), NOW));
        assertEquals("", LineWords.of(null, NOW));
        assertEquals("", LineWords.next(line(Stage.QUIET, 4, null), NOW));
    }

    @Test
    void howLongItHasBeenSo() {
        assertEquals("no answer for 12 s", LineWords.of(line(Stage.QUIET, 12, null), NOW));
        assertEquals("line cut for 2 min", LineWords.of(line(Stage.CUT, 130, null), NOW));
        assertEquals("connection lost", LineWords.of(line(Stage.LOST, 130, null), NOW));
        assertEquals("1 h 05", LineWords.length(Duration.ofSeconds(3_905)));
    }

    @Test
    void whatIsDoneAboutIt() {
        assertEquals("opening it again", LineWords.next(line(Stage.CUT, 3, null), NOW));
        assertEquals("next try in 5 s", LineWords.next(line(Stage.CUT, 3, 4_200), NOW));
        assertEquals("next try in 1 s", LineWords.next(line(Stage.CUT, 3, -300), NOW));
        assertEquals("", LineWords.next(line(Stage.LOST, 3, null), NOW));
    }
}
