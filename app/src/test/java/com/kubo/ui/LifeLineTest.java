package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.LifeLine.Mark;
import com.kubo.ui.LifeLine.Sign;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Where the moments of a life are: no word is cut, and they are as even as their words let them be. */
class LifeLineTest {

    private static Mark mark(String said) {
        return new Mark(Sign.RING, MapSigns.DIM, said, "3 Dec 04:12", "", true);
    }

    @Test
    void oneMomentIsWhereItStarts() {
        assertArrayEquals(new double[]{5}, LifeLine.places(List.of(mark("restarted")), 5, 400, 100));
        assertArrayEquals(new double[0], LifeLine.places(List.of(), 5, 400, 100));
    }

    @Test
    void shortWordsAreEvenlyApart() {
        double[] at = LifeLine.places(Collections.nCopies(4, mark("restarted")), 0, 620, 120);
        assertNotNull(at);
        assertEquals(at[1] - at[0], at[2] - at[1], 0.01);
        assertEquals(at[2] - at[1], at[3] - at[2], 0.01);
        assertTrue(at[3] <= 500, "what is after the last one is kept for how it has been since");
    }

    @Test
    void longWordsHaveTheirRoomAndTheOthersShareTheRest() {
        List<Mark> marks = List.of(mark("restarted"), mark("server restarted then restarted 14 times"), mark("fell"), mark("fell"));
        double[] at = LifeLine.places(marks, 0, 760, 120);
        assertNotNull(at);
        for (int i = 0; i < marks.size() - 1; i++) {
            assertTrue(at[i + 1] - at[i] >= Flow.width(marks.get(i).said(), ClickMap.HEADING) + 10, Arrays.toString(at));
        }
        assertEquals(at[1] - at[0], at[3] - at[2], 0.01);
    }

    @Test
    void thereAreNeverMoreThanThereIsRoomFor() {
        List<Mark> six = Collections.nCopies(6, mark("restarted"));
        assertNull(LifeLine.places(six, 0, 400, 120));
        assertNotNull(LifeLine.places(six.subList(0, 3), 0, 400, 120));
        assertNull(LifeLine.places(List.of(mark("a very long thing that happened to it, told whole"), mark("fell")), 0, 300, 120));
    }
}
