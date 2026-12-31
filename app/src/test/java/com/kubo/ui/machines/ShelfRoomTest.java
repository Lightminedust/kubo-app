package com.kubo.ui.machines;

import com.kubo.ui.machines.ShelfRoom.Spot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How wide the machines of a host are drawn. */
class ShelfRoomTest {

    private static final long GB = 1L << 30;

    private static long[] many(int count, long each, long... first) {
        long[] all = Arrays.copyOf(first, first.length + count);
        Arrays.fill(all, first.length, all.length, each);
        return all;
    }

    @Test
    void asWideAsTheirMemoryWhenAllCanBeRead() {
        ShelfRoom room = ShelfRoom.of(new long[] {32 * GB, 16 * GB}, 64 * GB, 800);
        assertEquals(400, room.spots().get(0).size(), 0.01);
        assertEquals(200, room.spots().get(1).size(), 0.01);
        assertEquals(600, room.free(), 0.01);
        assertEquals(200, room.freeWide(), 0.01);
        assertEquals(-1, room.wallRow());
    }

    @Test
    void aSmallOneBesideALargeOneIsStillRead() {
        ShelfRoom room = ShelfRoom.of(many(5, GB / 4, 48 * GB), 64 * GB, 900);
        assertTrue(room.spots().stream().allMatch(one -> one.size() >= ShelfRoom.READ - 0.01), room.toString());
        assertEquals(1, room.rows());
        assertEquals(900, room.free() + room.freeWide(), 0.01, "and nothing runs out of the shelf");
        assertEquals(48.0 / 14.75, room.spots().get(0).size() / room.freeWide(), 0.01, "the others keep their share");
    }

    @Test
    void tooManyForOneBoardTakeSeveral() {
        for (int count : new int[] {10, 25, 40, 60, 120}) {
            for (double wide : new double[] {420, 640, 900}) {
                ShelfRoom room = ShelfRoom.of(many(count, GB / 2, 24 * GB, 16 * GB), 128 * GB, wide);
                double end = 0;
                int row = 0;
                for (Spot one : room.spots()) {
                    assertTrue(one.size() >= ShelfRoom.NARROW - 0.01 && one.x() + one.size() <= wide + 0.6, count + " on " + wide + ": " + one);
                    assertTrue(one.row() > row ? one.x() == 0 : Math.abs(one.x() - end) < 0.01, "side by side");
                    row = one.row();
                    end = one.x() + one.size();
                }
                assertTrue(room.free() + room.freeWide() <= wide + 0.01 && room.freeWide() > 0);
                assertTrue(room.spots().get(0).size() > 1.4 * room.spots().get(count + 1).size(), "a large one looks larger: " + room);
            }
        }
    }

    @Test
    void whereTheMemoryOfTheHostEndsIsInTheMachineThatGoesPastIt() {
        ShelfRoom room = ShelfRoom.of(many(4, GB, 8 * GB, 8 * GB), 12 * GB, 600);
        assertEquals(0, room.wallRow());
        Spot second = room.spots().get(1);
        assertEquals(second.x() + second.size() / 2, room.wall(), 0.01);
        assertEquals(0, room.freeWide());
    }

    @Test
    void aWindowThatIsNotLaidOutYet() {
        for (double wide : new double[] {-16, 0, 1, 30}) {
            assertEquals(12, org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> ShelfRoom.of(many(11,
                    GB / 2, 24 * GB), 64 * GB, wide)).spots().size());
        }
    }

    @Test
    void aHostWithNothingOnIt() {
        ShelfRoom room = ShelfRoom.of(new long[0], 16 * GB, 500);
        assertEquals(500, room.freeWide(), 0.01);
        assertEquals(1, room.rows());
        assertEquals(1, ShelfRoom.of(new long[0], 0, 500).rows());
    }
}
