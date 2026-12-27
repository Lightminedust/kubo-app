package com.kubo.ui.packages;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.Random;

/** Where the things on a side go when each wants to be beside what it is tied to. */
class ColumnsTest {

    private static final double[] SAME = {20, 20, 20};

    @Test
    void eachWhereItWantsWhenThereIsRoom() {
        assertArrayEquals(new double[]{10, 100, 200}, Columns.spread(new double[]{10, 100, 200}, SAME, 10, 0, 400), 0.01);
    }

    @Test
    void thoseThatWantTheSamePlaceStandAroundIt() {
        assertArrayEquals(new double[]{70, 100, 130}, Columns.spread(new double[]{100, 100, 100}, SAME, 10, 0, 400), 0.01);
    }

    @Test
    void noneOutside() {
        assertArrayEquals(new double[]{0, 30, 60}, Columns.spread(new double[]{-50, -40, -30}, SAME, 10, 0, 400), 0.01);
        assertArrayEquals(new double[]{320, 350, 380}, Columns.spread(new double[]{390, 395, 500}, SAME, 10, 0, 400), 0.01);
    }

    @Test
    void nothingAndOne() {
        assertEquals(0, Columns.spread(new double[0], new double[0], 10, 0, 400).length);
        assertArrayEquals(new double[]{40}, Columns.spread(new double[]{40}, new double[]{20}, 10, 0, 400), 0.01);
    }

    @Test
    void noneOverAnotherWhateverTheyWant() {
        Random random = new Random(3);
        for (int round = 0; round < 500; round++) {
            int count = 1 + random.nextInt(9);
            double[] wanted = random.doubles(count, -40, 500).toArray();
            double[] tall = random.doubles(count, 12, 60).toArray();
            double[] at = Columns.spread(wanted, tall, 8, 0, 900);
            for (int i = 0; i < count; i++) {
                assertTrue(at[i] > -0.01 && at[i] + tall[i] < 900.01, "outside");
                assertTrue(i == 0 || at[i] >= at[i - 1] + tall[i - 1] + 8 - 0.01, "one over another");
            }
        }
    }
}
