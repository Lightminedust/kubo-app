package com.kubo.ui.files;

import java.util.function.IntPredicate;

/**
 * Which names of a column are written when its rows are closer to each other than its letters are tall: as many as can
 * be read, never one over another. What is opened or picked comes first, then the folders, then the files.
 */
final class RowNames {

    private RowNames() {
    }

    /**
     * @param apart how many rows a name takes; one when they all have the room
     * @param fits  whether a name has the width it needs: one that has not leaves its place to the next
     */
    static boolean[] written(int count, int apart, IntPredicate kept, IntPredicate folder, IntPredicate fits) {
        boolean[] written = new boolean[count];
        if (apart <= 1) {
            java.util.Arrays.fill(written, true);
            return written;
        }
        place(written, apart, kept);
        place(written, apart, folder.and(fits));
        place(written, apart, fits);
        return written;
    }

    private static void place(boolean[] written, int apart, IntPredicate wanted) {
        // The last one written above, and the next one below, from the passes before this one.
        int above = -apart;
        int below = next(written, 0);
        for (int i = 0; i < written.length; i++) {
            if (i == below) {
                above = i;
                below = next(written, i + 1);
            } else if (i - above >= apart && below - i >= apart && wanted.test(i)) {
                written[i] = true;
                above = i;
            }
        }
    }

    private static int next(boolean[] written, int from) {
        for (int i = from; i < written.length; i++) {
            if (written[i]) {
                return i;
            }
        }
        return Integer.MAX_VALUE;
    }
}
