package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.kubo.ui.Flow.Strand;
import org.junit.jupiter.api.Test;

import java.util.List;

/** The check the plans of the drawings lean on, itself checked. */
class CrossingsTest {

    @Test
    void linesThatCrossAreFoundAndThoseThatOnlyMeetAreNot() {
        Strand down = Strand.line(0, 0, 100, 60);
        Strand up = Strand.line(20, 60, 120, 0);
        assertNotEquals("", Crossings.of(List.of(down, up)));
        assertNotEquals("", Crossings.of(List.of(Strand.fan(0, 0, 20, 100, 60), Strand.fan(0, 10, 20, 100, 30))));

        assertEquals("", Crossings.of(List.of(down, Strand.line(0, 5, 100, 90))), "side by side");
        assertEquals("", Crossings.of(List.of(down, Strand.line(0, 0, 100, 90))), "from the same place");
        assertEquals("", Crossings.of(List.of(down, Strand.line(0, 90, 100, 60))), "to the same place");
        assertEquals("", Crossings.of(List.of(down, Strand.line(101, 90, 200, 0))), "one after the other");
    }
}
