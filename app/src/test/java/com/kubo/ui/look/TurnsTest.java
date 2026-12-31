package com.kubo.ui.look;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

/** Lines that turn at right angles are told apart. */
class TurnsTest {

    @Test
    void thoseThatShareAnEndTurnTogether() {
        assertArrayEquals(new int[]{0, 0, 0}, Turns.of(new double[]{100, 100, 100}, new double[]{20, 80, 200}), "one goes to three");
        assertArrayEquals(new int[]{0, 0}, Turns.of(new double[]{10, 90}, new double[]{50, 50}), "two go to one");
    }

    @Test
    void thoseThatWouldRunOverOneAnotherDoNot() {
        int[] its = Turns.of(new double[]{0, 40}, new double[]{60, 100});
        assertEquals(0, its[0]);
        assertNotEquals(its[0], its[1]);
        its = Turns.of(new double[]{0, 100, 30}, new double[]{100, 0, 60});
        assertEquals(3, java.util.stream.IntStream.of(its).distinct().count(), "each has its own");
    }

    @Test
    void thoseThatAreFarFromOneAnotherNeedNoOther() {
        assertArrayEquals(new int[]{0, 0}, Turns.of(new double[]{0, 200}, new double[]{60, 300}));
        assertArrayEquals(new int[0], Turns.of(new double[0], new double[0]));
    }
}
