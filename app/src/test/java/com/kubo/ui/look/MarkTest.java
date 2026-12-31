package com.kubo.ui.look;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The logo asked what is inside of it, which is how it is drawn in dots and in characters. */
class MarkTest {

    @Test
    void theLetterItsCursorAndWhatIsBetween() {
        assertEquals(1, Mark.inside(70, -400), "the stem");
        assertEquals(1, Mark.inside(520, -690), "the end of the arm");
        assertEquals(1, Mark.inside(545, -20), "the foot of the leg");
        assertEquals(0, Mark.inside(300, -700), "between the stem and the arm");
        assertEquals(0, Mark.inside(300, -40), "between the stem and the leg");
        assertEquals(2, Mark.inside(950, -90), "the cursor");
        assertEquals(0, Mark.inside(950, -300), "over the cursor");
        assertEquals(0, Mark.inside(667, -90), "between both");
        assertEquals(0, Mark.inside(-5, -90));
        assertEquals(0, Mark.inside(1300, -90));
        assertEquals(0, Mark.inside(70, 10));
    }

    @Test
    void itHoldsInWhatIsFreeWhateverItsShape() {
        for (double[] size : new double[][]{{240, 430}, {529, 484}, {900, 660}, {900, 200}}) {
            Ground ground = new Ground(1365, 663, 418, 62, size[0], size[1], Color.WHITE, 1, false);
            Mark.At at = Mark.in(ground, 0.72);
            assertTrue(at.left() >= ground.x() && at.left() + at.wide() <= ground.x() + ground.wide(), size[0] + " wide");
            assertTrue(at.foot() <= ground.y() + ground.tall() && at.foot() - at.tall() >= ground.y(), size[1] + " tall");
            assertEquals(ground.cx(), at.left() + at.wide() / 2, 1);
        }
    }
}
