package com.kubo.ui.look;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The waves have the colours of the hour it is, and go from those of one to those of the next without a jump. */
class WavesDropTest {

    private static final int ROUND = 32;

    private static int at(int minute) {
        return new WavesDrop(() -> LocalTime.of(minute / 60, minute % 60)).face();
    }

    @Test
    void theColoursAreThoseOfTheHour() {
        assertEquals(0, at(30), "night");
        assertEquals(ROUND / 4, at(7 * 60 + 30), "morning");
        assertEquals(ROUND / 2, at(13 * 60), "day");
        assertEquals(3 * ROUND / 4, at(18 * 60 + 45), "evening");
        assertEquals(0, at(23 * 60), "night again");
    }

    @Test
    void theyTurnOneStepAtATime() {
        int before = at(0);
        int turned = 0;
        for (int minute = 1; minute <= 24 * 60; minute++) {
            int now = at(minute % (24 * 60));
            int step = Math.floorMod(now - before, ROUND);
            assertTrue(step <= 1, "from " + before + " to " + now + " at minute " + minute);
            turned += step;
            before = now;
        }
        assertEquals(ROUND, turned, "once round in a day");
    }
}
