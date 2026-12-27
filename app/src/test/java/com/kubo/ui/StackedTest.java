package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.ui.Stacked.Loose;
import com.kubo.ui.Stacked.Wish;
import org.junit.jupiter.api.Test;

import java.util.List;

class StackedTest {

    private static final Loose LOOSE = new Loose(30, 12, 20);

    @Test
    void linesFollowTheirHeadingAndGroupsAreApart() {
        Stacked<String> lines = Stacked.of(List.of(new Wish<>("open", 2), new Wish<>("closed", 1)), 5, LOOSE);
        assertEquals(15, lines.groups().get(0).head());
        assertArrayEquals(new double[]{40, 70}, lines.groups().get(0).rows());
        assertEquals("closed", lines.groups().get(1).kind());
        assertEquals(107, lines.groups().get(1).head(), "12 after where the line before it ends");
        assertArrayEquals(new double[]{132}, lines.groups().get(1).rows());
        assertEquals(147, lines.bottom());
        assertEquals(70, lines.groups().get(0).last());
    }

    @Test
    void aGroupWithNoLineEndsAtItsHeading() {
        Stacked<String> lines = Stacked.of(List.of(new Wish<>("open", 0)), 0, LOOSE);
        assertEquals(10, lines.groups().get(0).last());
        assertEquals(20, lines.bottom());
        assertEquals(3, Stacked.of(List.<Wish<String>>of(), 3, LOOSE).bottom());
    }

    @Test
    void allOfItMovesTogether() {
        Stacked<String> lines = Stacked.of(List.of(new Wish<>("open", 2)), 5, LOOSE);
        Stacked<String> moved = lines.moved(8);
        assertEquals(23, moved.groups().get(0).head());
        assertArrayEquals(new double[]{48, 78}, moved.groups().get(0).rows());
        assertEquals(lines.bottom() + 8, moved.bottom());
        assertArrayEquals(new double[]{40, 70}, lines.groups().get(0).rows(), "the first is not touched");
    }
}
