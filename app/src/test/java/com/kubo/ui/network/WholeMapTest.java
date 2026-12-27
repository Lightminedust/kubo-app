package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.network.WholeMap.Fit;
import org.junit.jupiter.api.Test;

/** The small picture of a map larger than its tile, and where a press on it leads. */
class WholeMapTest {

    /** A map of 646 by 1400 in a tile of 646 by 570, shown in small in 258 by 460. */
    private static Fit at(double offset) {
        return Fit.of(258, 460, 646, 1400, 0, offset, 646, 570);
    }

    @Test
    void allOfItIsThereAsLargeAsTheRoomAllows() {
        Fit tall = at(0);
        assertEquals(460, 1400 * tall.scale(), 0.01);
        assertEquals(258 - 646 * tall.scale(), 2 * tall.left(), 1, "in the middle");
        Fit wide = Fit.of(258, 460, 2000, 900, 0, 0, 646, 570);
        assertEquals(258, 2000 * wide.scale(), 0.01);
        assertEquals(1, Fit.of(258, 460, 100, 100, 0, 0, 646, 570).scale(), "never larger than it is");
    }

    @Test
    void aMapThatIsMostlyOnScreenIsNotDrawnTwice() {
        assertFalse(Fit.vast(646, 500, 646, 570), "all of it is there");
        assertFalse(Fit.vast(646, 700, 646, 570), "a turn of the wheel shows the rest");
        assertTrue(Fit.vast(646, 1400, 646, 570));
        assertTrue(Fit.vast(700, 500, 646, 570), "nobody looks for what is on the side");
    }

    @Test
    void theFrameIsOnWhatIsOnScreen() {
        assertEquals(0, at(0).y());
        assertEquals(460, at(830).y() + at(830).tall(), 0.01, "at the end of the map, at the end of the small one");
        assertEquals(646 * at(0).scale(), at(0).wide(), 0.01);
        assertEquals(at(0).left(), at(300).x(), "it is not slid");
        Fit slid = Fit.of(258, 460, 1292, 1400, 646, 0, 646, 570);
        assertEquals(slid.left() + 1292 * slid.scale(), slid.x() + slid.wide(), 0.01);
    }

    @Test
    void aPressPutsWhatIsUnderItInTheMiddleOfTheScreen() {
        Fit fit = at(300);
        assertEquals(300, fit.down(fit.y() + fit.tall() / 2, 570), 0.01, "in the middle of the frame nothing moves");
        assertEquals(0, fit.aside(fit.x() + fit.wide() / 2, 646), 0.01);
        assertTrue(fit.down(460, 570) >= 1400 - 570, "at its end, the end of the map");
        assertTrue(fit.down(0, 570) <= 0, "at its start, the start of the map");
    }
}
