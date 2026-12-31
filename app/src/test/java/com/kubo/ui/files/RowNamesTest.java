package com.kubo.ui.files;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RowNamesTest {

    @Test
    void everyNameIsWrittenWhereEachHasTheRoom() {
        assertArrayEquals(new boolean[]{true, true, true}, RowNames.written(3, 1, i -> false, i -> false, i -> true));
    }

    @Test
    void whatIsOpenedIsAlwaysWrittenThenTheFoldersThenTheFiles() {
        // Rows 0 to 3 are folders, the second one is opened.
        assertArrayEquals(new boolean[]{false, true, false, true, false, true, false, true},
                RowNames.written(8, 2, i -> i == 1, i -> i < 4, i -> true));
        assertArrayEquals(new boolean[]{true, false, false, true, false, false, true},
                RowNames.written(7, 3, i -> i == 3, i -> i == 4 || i == 0, i -> true));
    }

    @Test
    void aNameTooLongLeavesItsPlaceToTheNext() {
        assertArrayEquals(new boolean[]{false, true, false, true}, RowNames.written(4, 2, i -> false, i -> i < 2, i -> i != 0));
    }

    @Test
    void noNameIsEverOverAnother() {
        for (int apart = 2; apart < 9; apart++) {
            boolean[] written = RowNames.written(200, apart, i -> i == 77, i -> i % 7 < 3, i -> i % 5 != 0);
            assertTrue(written[77]);
            int last = -100;
            for (int i = 0; i < written.length; i++) {
                if (written[i]) {
                    assertTrue(i - last >= apart, "rows " + last + " and " + i);
                    last = i;
                }
            }
        }
    }
}
