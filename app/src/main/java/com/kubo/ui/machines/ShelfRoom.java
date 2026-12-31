package com.kubo.ui.machines;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the machines of a host stand on its shelf: each as wide as the memory it was given, but never too narrow to be read, and on
 * several boards once there are too many for one. The rest of the room is shared between the larger ones and what is left to give.
 *
 * @param scale    how wide a byte is, for those that are as wide as they should
 * @param free     where what is left to give begins, on the last board
 * @param freeWide how wide it is, 0 when all was given
 * @param wallRow  the board on which the memory of the host ends, or -1 when no more was given than there is
 */
record ShelfRoom(List<Spot> spots, int rows, double scale, double free, double freeWide, int wallRow, double wall) {

    /** The least a tank is, with its name standing up. */
    static final double NARROW = 24;
    /** As wide as writing across takes: the least there is when there are few. */
    static final double READ = 74;

    record Spot(int row, double x, double size) {
    }

    /** @param given what each was given, in order; {@code has} the memory of the host; {@code length} that of a board */
    static ShelfRoom of(long[] given, long has, double length) {
        // Before a window is laid out, it has no length at all.
        double wide = Math.max(NARROW, length);
        long sum = 0;
        for (long one : given) {
            sum += one;
        }
        long left = Math.max(0, has - sum);
        int count = given.length;
        // Past seven tenths taken by the least of each, the larger ones would look like the others.
        int boards = Math.max(1, (int) Math.ceil(count * NARROW / (0.7 * wide)));
        ShelfRoom room = null;
        // What is lost at the end of a board may push the last ones out: a little less for each keeps them in.
        for (double all = boards * wide; room == null || room.rows() > boards && all > (boards - 0.5) * wide; all -= 0.05 * wide) {
            room = stand(given, left, has, wide, all);
        }
        return room;
    }

    private static ShelfRoom stand(long[] given, long left, long has, double wide, double all) {
        int count = given.length;
        double least = count == 0 ? 0 : Math.max(NARROW, Math.min(READ, 0.6 * all / count));
        double scale = scale(given, left, all, least);

        List<Spot> spots = new ArrayList<>();
        int row = 0;
        double x = 0;
        long before = 0;
        int wallRow = -1;
        double wall = 0;
        for (long one : given) {
            double size = Math.min(wide, Math.max(least, one * scale));
            if (x > 0 && x + size > wide + 0.5) {
                row++;
                x = 0;
            }
            spots.add(new Spot(row, x, size));
            if (has > 0 && wallRow < 0 && before + one > has) {
                wallRow = row;
                wall = x + size * (has - before) / one;
            }
            before += one;
            x += size;
        }
        double free = left * scale;
        if (row > 0 && wide - x < Math.min(free, READ)) {
            row++;
            x = 0;
        }
        return new ShelfRoom(spots, row + 1, scale, x, left == 0 ? 0 : Math.min(free, wide - x), wallRow, wall);
    }

    /** How wide a byte is once those that would be too narrow took the least there is. */
    private static double scale(long[] given, long left, double all, double least) {
        boolean[] narrow = new boolean[given.length];
        while (true) {
            double room = all;
            double rest = left;
            for (int i = 0; i < given.length; i++) {
                room -= narrow[i] ? least : 0;
                rest += narrow[i] ? 0 : given[i];
            }
            double scale = rest <= 0 ? 0 : Math.max(0, room / rest);
            boolean more = false;
            // One that is too narrow stays so, as the others only get less: this ends.
            for (int i = 0; i < given.length; i++) {
                if (!narrow[i] && given[i] * scale < least) {
                    narrow[i] = true;
                    more = true;
                }
            }
            if (!more) {
                return scale;
            }
        }
    }
}
