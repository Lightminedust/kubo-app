package com.kubo.ui.look;

import com.kubo.ui.Flow;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * Draws lines and shapes its own way, for the looks that do not have the smooth lines of Kubo: in dots, in characters, as a terminal does.
 * Everything is given in the units of the canvas, wherever the drawing was moved to.
 */
abstract class Hand {

    private static final Hand PIXELS = new Pixels();
    private static final Hand CHARACTERS = new Characters();
    private static final Hand TERMINAL = new Terminal();
    private static final Hand SCRATCHED = new Scratched();

    /** The one of a look, null for those that draw a line as a line. */
    static Hand of(Style style) {
        return switch (style.frame()) {
            case DOTS -> PIXELS;
            case LETTERS -> CHARACTERS;
            case SHELL -> TERMINAL;
            case HAUNTED -> SCRATCHED;
            default -> null;
        };
    }

    /** Whether the lines of a look only turn at right angles. */
    static boolean square(Style style) {
        return style.frame() == Frame.DOTS || style.frame() == Frame.LETTERS || style.frame() == Frame.SHELL;
    }

    /** With what it draws: where to, in which colour, how wide a line is, whether it is broken, and whether it is part of a small sign. */
    static final class Ink {
        GraphicsContext gc;
        Color colour = Color.WHITE;
        double width = 1;
        boolean dashed;
        boolean fine;

        /** What only makes a line glow in the look of Kubo. */
        boolean glow() {
            return width > 2.2 && colour.getOpacity() < 0.16;
        }
    }

    /** A line through these points. */
    abstract void line(Ink ink, double[] xs, double[] ys, int from, int to, boolean closed);

    /** The outline of a box. */
    abstract void box(Ink ink, double x, double y, double wide, double tall);

    /** A box that is filled. */
    void filled(Ink ink, double x, double y, double wide, double tall) {
        ink.gc.fillRect(x, y, wide, tall);
    }

    /** The outline of a round. */
    abstract void ring(Ink ink, double x, double y, double wide, double tall);

    /** A round that is filled. */
    abstract void disc(Ink ink, double x, double y, double wide, double tall);

    /** Anything else that is filled. */
    abstract void shape(Ink ink, Outline outline);

    /** Something that runs along a line: its head this far along it. */
    abstract void pulse(Ink ink, Flow.Along line, double head, Color colour);
}
