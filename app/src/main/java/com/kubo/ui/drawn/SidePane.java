package com.kubo.ui.drawn;

import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/** What the panels beside a map have in common: headings, words that act. */
public abstract class SidePane extends ClickMap {

    /** From a heading to what is under it. */
    protected static final double TITLE = 34;

    protected SidePane() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** What is under it and how much of it there is. Gives back where the words end. */
    protected static double head(GraphicsContext gc, String title, Color colour, String many, double w, double y) {
        double end = write(gc, title, 0, y, colour, NAME);
        if (!many.isEmpty()) {
            end += 10 + write(gc, many, end + 10, y, QUIET, FineSigns.LINE);
        }
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        return end;
    }

    /** A word that acts, underlined; only a word when there is nothing to do. Gives back how wide it is. */
    protected final double word(GraphicsContext gc, String words, double x, double y, Color ink, Font font, Runnable act) {
        double wide = width(words, font);
        boolean hot = act != null && hit(x - 5, y - 10, wide + 10, 21, act);
        write(gc, words, x, y, hot ? ink == MUTED || ink == QUIET ? TEXT : Color.WHITE : ink, font);
        if (act != null) {
            line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : FineSigns.UNDER);
        }
        return wide;
    }

    /** The same, ending at a place. */
    protected final double wordTo(GraphicsContext gc, String words, double right, double y, Color ink, Runnable act) {
        double wide = width(words, FineSigns.SAID);
        return word(gc, words, right - wide, y, ink, FineSigns.SAID, act);
    }
}
