package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;

/**
 * Draws what every screen is made of the way the look has it: panes, gauges, marks. A screen that draws with these, and with the colours
 * and the letters of its {@link Style}, follows the look the user chose without knowing which one it is. The signs are in {@link Signs}.
 */
public final class Dress {

    /** The side of one dot, the same as in the pictures made of dots. */
    static final double DOT = 3;
    private static final Color ROSE = Color.web("#ff9fb4");
    private static final Color SNOW = Color.web("#f7faff");

    private Dress() {
    }

    // Panes

    /** The colour of the glass a window is made of, darker than on the home: it is there to be read through nothing. */
    static Color glass(Style style) {
        return style.pane().interpolate(style.ground(), style.frame() == Frame.GLASS ? 0.62 : style.frame() == Frame.ROUNDED ? 0.55 : 0.35);
    }

    /** How round the corners of a pane this large are, where they are at all. */
    static double round(double wide, double tall) {
        return Math.min(18, Math.min(wide, tall) * 0.26);
    }

    /** The same for what stands on a pane; what is thinner than a word has none. */
    static double corner(double wide, double tall) {
        double least = Math.min(wide, tall);
        return least < 11 ? 0 : Math.min(8, least * 0.24);
    }

    /** How high the piece is that is cut off a pane, at the foot of its right side. */
    private static double piece(double wide, double tall) {
        return Math.min(26, Math.min(wide, tall) * 0.34);
    }

    /** The outline of a pane without that piece, {@code in} further inside. */
    private static void cut(Brush gc, double x, double y, double wide, double tall, double in) {
        double piece = piece(wide, tall);
        gc.beginPath();
        gc.moveTo(x + in, y + in);
        gc.lineTo(x + wide - in, y + in);
        gc.lineTo(x + wide - in, y + tall - piece);
        gc.lineTo(x + wide - in - (piece - in) * SlashDrop.LEAN, y + tall - in);
        gc.lineTo(x + in, y + tall - in);
        gc.closePath();
    }

    /** A slash: its foot is on the left, its head as far to the right as that of the logo. */
    static void slash(Brush gc, double left, double top, double thick, double tall) {
        double lean = tall * SlashDrop.LEAN;
        gc.beginPath();
        gc.moveTo(left + lean, top);
        gc.lineTo(left + lean + thick, top);
        gc.lineTo(left + thick, top + tall);
        gc.lineTo(left, top + tall);
        gc.closePath();
        gc.fill();
    }

    /** Fills the shape of a pane with the paint that is set. */
    static void fill(Brush gc, Style style, double x, double y, double wide, double tall) {
        if (style.frame() == Frame.DOTS) {
            // Without the dot of each corner.
            gc.fillRect(x + DOT, y, wide - 2 * DOT, tall);
            gc.fillRect(x, y + DOT, DOT, tall - 2 * DOT);
            gc.fillRect(x + wide - DOT, y + DOT, DOT, tall - 2 * DOT);
        } else if (style.frame() == Frame.ROUNDED) {
            double r = 2 * round(wide, tall);
            gc.fillRoundRect(x, y, wide, tall, r, r);
        } else if (style.frame() == Frame.CUT) {
            cut(gc, x, y, wide, tall, 0);
            gc.fill();
        } else {
            gc.fillRect(x, y, wide, tall);
        }
    }

    /** What stands behind a line of a pane that is pointed at. */
    public static void behind(Brush gc, Style style, double x, double y, double wide, double tall, double much) {
        gc.setFill(style.text().deriveColor(0, 1, 1, 0.09 * much));
        if (style.frame() == Frame.ROUNDED) {
            double r = 2 * corner(wide, tall);
            gc.fillRoundRect(x, y, wide, tall, r, r);
        } else {
            gc.fillRect(x, y, wide, tall);
        }
    }

    /** A pane nothing is seen through, such as one that comes out of the frame of the window. */
    public static void pane(Brush gc, Style style, Color colour, double x, double y, double wide, double tall) {
        gc.setFill(colour);
        fill(gc, style, x, y, wide, tall);
        frame(gc, style, x, y, wide, tall);
    }

    /** What stands around a pane. */
    public static void frame(Brush gc, Style style, double x, double y, double wide, double tall) {
        switch (style.frame()) {
            case GLASS -> {
                line(gc, x, y, wide, tall, style.edge().deriveColor(0, 1, 1, 0.65), 1);
                gc.setStroke(style.edge().deriveColor(0, 1, 1, 0.77));
                gc.strokeLine(x + 0.5, y + 0.5, x + wide - 0.5, y + 0.5);
            }
            case STICKER -> line(gc, x, y, wide, tall, style.edge(), 2);
            case SNOW -> {
                line(gc, x, y, wide, tall, style.edge(), 1);
                snow(gc, x, x + wide, y);
            }
            case PANE, SHELL -> line(gc, x, y, wide, tall, style.edge(), 1);
            case LETTERS -> letters(gc, style, x, y, wide, tall, style.edge());
            case DOTS -> dots(gc, x, y, wide, tall, style.edge());
            case ROUNDED -> rounded(gc, x, y, wide, tall, style.edge());
            case CUT -> knife(gc, x, y, wide, tall, style.edge(), style.accent(), 0);
            case HAUNTED -> Scratched.frame(gc, x + 0.5, y + 0.5, wide - 1, tall - 1, style.edge(), 7);
        }
    }

    /** A thin line that catches the light at its top. */
    private static void rounded(Brush gc, double x, double y, double wide, double tall, Color colour) {
        double r = 2 * round(wide, tall) - 1;
        gc.setStroke(new LinearGradient(0, y, 0, y + Math.min(tall, 90), false, CycleMethod.NO_CYCLE, new Stop(0, colour.deriveColor(0, 1, 1, 1.7)), new Stop(1, colour.deriveColor(0, 1, 1, 0.72))));
        gc.setLineWidth(1);
        gc.strokeRoundRect(Math.round(x) + 0.5, Math.round(y) + 0.5, Math.round(x + wide) - Math.round(x) - 1, Math.round(y + tall) - Math.round(y) - 1, r, r);
    }

    /** @param away how far the piece that is cut off lies from where it was */
    static void knife(Brush gc, double x, double y, double wide, double tall, Color colour, Color piece, double away) {
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.setLineJoin(StrokeLineJoin.MITER);
        cut(gc, Math.round(x), Math.round(y), Math.round(wide), Math.round(tall), 0.5);
        gc.stroke();
        double high = piece(wide, tall);
        if (high < 9) {
            return;
        }
        double right = Math.round(x + wide) + away * 0.5;
        double foot = Math.round(y + tall) + away;
        double left = high - 7;
        gc.setFill(piece);
        gc.fillPolygon(new double[]{right, right, right - left * SlashDrop.LEAN}, new double[]{foot - left, foot, foot}, 3);
    }

    /** What a pane shows that is pointed at, from 0 to 1. */
    public static void lit(Brush gc, Style style, double x, double y, double wide, double tall, double much) {
        if (much <= 0) {
            return;
        }
        switch (style.frame()) {
            case GLASS -> {
                gc.setFill(Color.gray(1, 0.075 * much));
                gc.fillRect(x, y, wide, tall);
                line(gc, x, y, wide, tall, Color.gray(1, 0.62 * much), 1);
            }
            case STICKER -> {
                // It turns white, and pricks up its ears.
                ears(gc, x + wide * 0.13, x + wide - wide * 0.13, y + 1, Math.min(30, wide * 0.19), 13 * much, style.edge());
                gc.setFill(style.edge().deriveColor(0, 1, 1, much));
                gc.fillRect(x, y, wide, tall);
            }
            case SNOW -> {
                gc.setFill(Color.web("#cfe0ff", 0.13 * much));
                gc.fillRect(x, y, wide, tall);
                line(gc, x, y, wide, tall, Color.web("#eaf1ff", 0.8 * much), 1);
                snow(gc, x, x + wide, y);
            }
            case PANE, SHELL -> {
                gc.setFill(style.ink().deriveColor(0, 1, 1, 0.07 * much));
                gc.fillRect(x, y, wide, tall);
                line(gc, x, y, wide, tall, style.ink().deriveColor(0, 1, 1, much), 1);
            }
            case LETTERS -> {
                gc.setFill(style.ink().deriveColor(0, 1, 1, 0.08 * much));
                gc.fillRect(x, y, wide, tall);
                letters(gc, style, x, y, wide, tall, style.ink().interpolate(Color.WHITE, 0.35).deriveColor(0, 1, 1, much));
            }
            case DOTS -> {
                gc.setFill(style.ink().deriveColor(0, 1, 1, 0.16 * much));
                fill(gc, style, x, y, wide, tall);
                dots(gc, x, y, wide, tall, style.text().deriveColor(0, 1, 1, much));
            }
            case ROUNDED -> {
                gc.setFill(Color.gray(1, 0.10 * much));
                fill(gc, style, x, y, wide, tall);
                rounded(gc, x, y, wide, tall, Color.gray(1, 0.34 * much));
            }
            case CUT -> {
                gc.setFill(style.text().deriveColor(0, 1, 1, 0.045 * much));
                fill(gc, style, x, y, wide, tall);
                knife(gc, x, y, wide, tall, style.text().deriveColor(0, 1, 1, 0.75 * much), style.accent().deriveColor(0, 1, 1, much), 4 * much);
            }
            case HAUNTED -> {
                gc.setFill(style.text().deriveColor(0, 1, 1, 0.045 * much));
                gc.fillRect(x, y, wide, tall);
                Scratched.frame(gc, x + 0.5, y + 0.5, wide - 1, tall - 1, style.text().deriveColor(0, 1, 1, 0.7 * much), 9);
                fingers(gc, x, y, wide, Math.min(1, much * 1.8));
            }
        }
    }

    /** Somebody holds on to the upper edge of something. */
    private static void fingers(Brush gc, double x, double y, double wide, double much) {
        double k = Math.max(0.34, Math.min(0.62, wide / 480));
        for (int side = -1; side <= 1; side += 2) {
            gc.save();
            gc.translate(x + wide * (side < 0 ? 0.20 : 0.80), y);
            gc.scale(k, k);
            Watcher.hand(gc, 0, side, much, 1);
            gc.restore();
        }
    }

    /** What a pane shows that is pointed at and goes on being read, from 0 to 1. */
    public static void noticed(Brush gc, Style style, double x, double y, double wide, double tall, double much) {
        if (much <= 0) {
            return;
        }
        if (style.frame() == Frame.STICKER) {
            ears(gc, x + wide * 0.07, x + wide - wide * 0.07, y + 1, 27, 13 * much, style.edge());
        } else {
            lit(gc, style, x, y, wide, tall, much * 0.55);
        }
    }

    static void line(Brush gc, double x, double y, double wide, double tall, Color colour, double thick) {
        gc.setStroke(colour);
        gc.setLineWidth(thick);
        gc.setLineJoin(StrokeLineJoin.MITER);
        double half = thick / 2;
        double left = Math.round(x) + half;
        double top = Math.round(y) + half;
        gc.strokeRect(left, top, Math.round(x + wide) - half - left, Math.round(y + tall) - half - top);
    }

    private static void dots(Brush gc, double x, double y, double wide, double tall, Color colour) {
        double d = DOT;
        gc.setFill(colour);
        gc.fillRect(x + d, y, wide - 2 * d, d);
        gc.fillRect(x + d, y + tall - d, wide - 2 * d, d);
        gc.fillRect(x, y + d, d, tall - 2 * d);
        gc.fillRect(x + wide - d, y + d, d, tall - 2 * d);
        // The light comes from above.
        gc.setFill(Color.gray(1, 0.07 * colour.getOpacity()));
        gc.fillRect(x + d, y + d, wide - 2 * d, d);
        gc.setFill(Color.gray(0, 0.30 * colour.getOpacity()));
        gc.fillRect(x + d, y + tall - 2 * d, wide - 2 * d, d);
    }

    /** A line made of characters. */
    private static void letters(Brush gc, Style style, double x, double y, double wide, double tall, Color colour) {
        // As many as there is room for, each as wide as it takes to end on the corner.
        int columns = (int) Math.max(3, Math.round(wide / 6.3));
        Font font = FineSigns.plain(wide / columns / 0.55);
        int rows = (int) Math.max(3, Math.round(tall / (font.getSize() * 1.04)));
        double line = tall / rows;
        String across = "+" + "-".repeat(columns - 2) + "+";
        FineSigns.text(gc, across, x, y + line / 2, colour, font);
        FineSigns.text(gc, across, x, y + tall - line / 2, colour, font);
        for (int row = 1; row < rows - 1; row++) {
            FineSigns.text(gc, "|", x, y + (row + 0.5) * line, colour, font);
            FineSigns.text(gc, "|", x + wide - wide / columns, y + (row + 0.5) * line, colour, font);
        }
    }

    /** The snow that lies on something: thinner on what is narrow, its top swells a little, and it hangs over in drops of all sizes. */
    public static void snow(Brush gc, double from, double to, double y) {
        snow(gc, from, to, y, Math.min(1, (to - from) / 93));
    }

    /** @param much how thick it lies: 1 is as on a pane */
    static void snow(Brush gc, double from, double to, double y, double much) {
        double tall = 7.5 * much;
        double foot = y + 1.8 * much;
        double side = 14 * much;
        // What opens to the left keeps its drops where they are.
        int seed = (int) to;
        gc.beginPath();
        gc.moveTo(from - 1.5 * much, foot);
        gc.bezierCurveTo(from - 4 * much, y - tall * 0.5, from + 3 * much, y - tall * 0.9, from + side, y - tall * 0.92);
        double at = from + side;
        double high = 0.92;
        for (int i = 0; at < to - side; i++) {
            double next = Math.min(to - side, at + (34 + 40 * Light.any(i * 7 + 3 + seed)) * Math.max(1, much));
            double then = next >= to - side ? 0.92 : 0.80 + 0.26 * Light.any(i * 7 + 5 + seed);
            // Level where it bends, so that one swell goes into the next.
            double half = (at + next) / 2;
            gc.bezierCurveTo(half, y - tall * high, half, y - tall * then, next, y - tall * then);
            at = next;
            high = then;
        }
        gc.bezierCurveTo(to - 3 * much, y - tall * 0.9, to + 4 * much, y - tall * 0.5, to + 1.5 * much, foot);
        double right = to + 1.5 * much;
        double least = from - 1.5 * much;
        for (int i = 0; right > least; i++) {
            double wide = (7 + 12 * Light.any(i * 5 + 1 + seed)) * Math.max(0.6, much);
            double left = right - wide < from + 5 * much ? least : right - wide;
            // The largest ones do not hang from its ends.
            double near = Math.min(to - (right + left) / 2, (right + left) / 2 - from) / (22 * much);
            double deep = (0.8 + 5.6 * Math.pow(Light.any(i * 5 + 2 + seed), 1.6) * Math.max(0.3, Math.min(1, near))) * much * 1.34;
            double in = (right - left) * 0.12;
            gc.bezierCurveTo(right - in, foot + deep, left + in, foot + deep, left, foot);
            right = left;
        }
        gc.closePath();
        gc.setFill(SNOW);
        gc.fill();
    }

    /** The ears of a cat on the edge of something. */
    public static void ears(Brush gc, double left, double right, double y, double wide, double tall, Color colour) {
        Color rose = ROSE.deriveColor(0, 1, 1, Math.min(1, colour.getOpacity()));
        for (int side = -1; side <= 1; side += 2) {
            double from = side < 0 ? left : right;
            gc.setFill(colour);
            ear(gc, from, y + 1, -side * wide, tall + 1);
            gc.setFill(rose);
            ear(gc, from - side * wide * 0.17, y + 1, -side * wide * 0.56, tall * 0.70);
        }
    }

    /** One of them, from its outer foot: that side is steep, the other one comes down slowly, and its tip is round. */
    private static void ear(Brush gc, double x, double y, double wide, double tall) {
        gc.beginPath();
        gc.moveTo(x, y);
        gc.bezierCurveTo(x + wide * 0.01, y - tall * 0.36, x + wide * 0.02, y - tall * 0.66, x + wide * 0.07, y - tall * 0.86);
        gc.bezierCurveTo(x + wide * 0.11, y - tall * 1.03, x + wide * 0.24, y - tall * 1.05, x + wide * 0.35, y - tall * 0.93);
        gc.bezierCurveTo(x + wide * 0.60, y - tall * 0.66, x + wide * 0.82, y - tall * 0.33, x + wide, y);
        gc.closePath();
        gc.fill();
    }

    /**
     * What a look makes of something small that is picked or pointed at, such as a port. A sticker turns white and pricks up its ears.
     *
     * @return the colour to write on it in, or null where nothing was drawn
     */
    public static Color picked(Brush brush, double x, double y, double wide, double tall, boolean on, boolean hot) {
        Style style = brush.style();
        if (!brush.dressed() || style.frame() != Frame.STICKER || !on && !hot) {
            return null;
        }
        Brush gc = brush.plain();
        ears(gc, x + 3, x + wide - 3, y + 1, Math.min(13, wide * 0.3), Math.min(8, tall * 0.42), style.text());
        gc.setFill(style.text());
        gc.fillRect(x, y, wide, tall);
        return style.pane();
    }

    /** What lies on something small: snow, in a look that has it. What is written under it stays whole. */
    public static void lies(Brush brush, double x, double y, double wide) {
        if (!brush.dressed() || brush.style().frame() != Frame.SNOW || wide < 24) {
            return;
        }
        Brush gc = brush.plain();
        double to = x + wide;
        double foot = y + 1.6;
        gc.beginPath();
        gc.moveTo(x - 0.6, foot);
        gc.bezierCurveTo(x - 2, y - 2.2, x + 3, y - 2.6, x + 7, y - 2.5);
        gc.bezierCurveTo(x + wide * 0.35, y - 3.2, x + wide * 0.6, y - 1.9, to - 7, y - 2.5);
        gc.bezierCurveTo(to - 3, y - 2.6, to + 2, y - 2.2, to + 0.6, foot);
        // It hangs over in three places.
        gc.bezierCurveTo(to - wide * 0.03, y + 5, to - wide * 0.12, y + 4.6, to - wide * 0.16, foot);
        gc.lineTo(to - wide * 0.34, foot);
        gc.bezierCurveTo(to - wide * 0.40, y + 3.6, to - wide * 0.56, y + 3.2, to - wide * 0.66, foot);
        gc.bezierCurveTo(to - wide * 0.69, y + 5.2, to - wide * 0.82, y + 5.2, to - wide * 0.84, foot);
        gc.closePath();
        gc.setFill(SNOW);
        gc.fill();
    }

    /**
     * The same on a shield, on both slopes of its top.
     *
     * @param x its middle, and {@code top} where it is highest
     */
    public static void liesOnShield(Brush brush, double x, double top, double wide, double tall) {
        if (!brush.dressed() || brush.style().frame() != Frame.SNOW) {
            return;
        }
        Brush gc = brush.plain();
        double half = wide / 2;
        double low = top + tall * 0.12;
        gc.beginPath();
        gc.moveTo(x - half - 1, low + 1.6);
        gc.bezierCurveTo(x - half - 2.4, low - 2.6, x - half * 0.62, top + tall * 0.09 - 3, x, top - 3.4);
        gc.bezierCurveTo(x + half * 0.62, top + tall * 0.09 - 3, x + half + 2.4, low - 2.6, x + half + 1, low + 1.6);
        gc.bezierCurveTo(x + half * 0.86, low + tall * 0.13, x + half * 0.62, low + tall * 0.10, x + half * 0.55, low - 0.2);
        gc.bezierCurveTo(x + half * 0.36, low + tall * 0.03, x + half * 0.16, low + tall * 0.03, x + half * 0.04, top + 2.4);
        gc.bezierCurveTo(x - half * 0.10, low + tall * 0.12, x - half * 0.38, low + tall * 0.12, x - half * 0.46, low - 0.6);
        gc.bezierCurveTo(x - half * 0.60, low + tall * 0.05, x - half * 0.84, low + tall * 0.07, x - half - 1, low + 1.6);
        gc.closePath();
        gc.setFill(SNOW);
        gc.fill();
    }

    // Gauges

    /** @param y its middle, and {@code share} how full it is, from 0 to 1 */
    public static void bar(Brush gc, Style style, double x, double y, double wide, double share, Color colour) {
        double much = Math.max(0, Math.min(1, share));
        switch (style.frame()) {
            case PANE -> {
                // The ribs of a container.
                double left = Math.round(x);
                int count = (int) ((wide + 3) / 6);
                double full = much == 0 ? 0 : Math.max(1, Math.round(much * count));
                for (int i = 0; i < count; i++) {
                    gc.setFill(i < full ? colour : style.text().deriveColor(0, 1, 1, 0.12));
                    gc.fillRect(left + i * 6, Math.round(y - 4), 3, 8);
                }
            }
            case STICKER -> {
                double top = Math.round(y - 4);
                gc.setStroke(style.text());
                gc.setLineWidth(1.5);
                gc.strokeRect(x + 0.75, top + 0.75, wide - 1.5, 7.5);
                gc.setFill(colour);
                gc.fillRect(x + 3, top + 3, much == 0 ? 0 : Math.max(2, (wide - 6) * much), 3);
            }
            case SHELL -> {
                double left = Math.round(x);
                int count = (int) ((wide - 10) / 4);
                Font font = style.plain(11.5);
                FineSigns.text(gc, "[", left - 1, y, style.quiet(), font);
                FineSigns.text(gc, "]", left + 6 + count * 4, y, style.quiet(), font);
                for (int i = 0; i < count; i++) {
                    gc.setFill(i < Math.round(much * count) ? colour : style.text().deriveColor(0, 1, 1, 0.13));
                    gc.fillRect(left + 6 + i * 4, Math.round(y - 4), 2, 9);
                }
            }
            case LETTERS -> {
                Font font = style.bold(11);
                double cell = Flow.width("MMMMMMMMMM", font) / 10;
                int count = (int) (wide / cell) - 2;
                int full = (int) Math.round(much * count);
                FineSigns.text(gc, "[" + " ".repeat(count) + "]", x, y, style.quiet(), font);
                FineSigns.text(gc, "#".repeat(full), x + cell, y, colour, font);
                FineSigns.text(gc, ".".repeat(count - full), x + (1 + full) * cell, y, style.quiet(), font);
            }
            case DOTS -> {
                double top = Math.round(y - 4);
                int count = (int) ((wide + DOT) / (3 * DOT));
                double its = 2 * DOT + (wide + DOT - count * 3 * DOT) / count;
                for (int i = 0; i < count; i++) {
                    gc.setFill(i < Math.round(much * count) ? colour : style.text().deriveColor(0, 1, 1, 0.14));
                    double left = Math.round(x + i * (its + DOT));
                    gc.fillRect(left, top, Math.round(x + i * (its + DOT) + its) - left, 9);
                }
            }
            case ROUNDED -> {
                gc.setFill(style.text().deriveColor(0, 1, 1, 0.16));
                gc.fillRoundRect(x, Math.round(y - 3), wide, 6, 6, 6);
                if (much > 0) {
                    gc.setFill(colour);
                    gc.fillRoundRect(x, Math.round(y - 3), Math.max(6, wide * much), 6, 6, 6);
                }
            }
            case CUT -> {
                int count = (int) ((wide - 3) / 6);
                for (int i = 0; i < count; i++) {
                    gc.setFill(i < Math.round(much * count) || i == 0 && much > 0 ? colour : style.text().deriveColor(0, 1, 1, 0.13));
                    slash(gc, x + i * 6, Math.round(y - 4.5), 3, 9);
                }
            }
            case HAUNTED -> tally(gc, x, y, wide, much, colour, style.text().deriveColor(0, 1, 1, 0.16));
            default -> {
                gc.setFill(style.text().deriveColor(0, 1, 1, 0.14));
                gc.fillRect(x, Math.round(y - 2.5), wide, 5);
                if (much > 0) {
                    gc.setFill(colour);
                    gc.fillRect(x, Math.round(y - 2.5), Math.max(2, wide * much), 5);
                }
            }
        }
    }

    /** Counted on a wall: four strokes, and a fifth through them. */
    private static void tally(Brush gc, double x, double y, double wide, double much, Color full, Color empty) {
        int groups = Math.max(1, (int) ((wide + 5) / 25));
        double step = (wide + 5) / groups;
        int all = groups * 5;
        int on = much <= 0 ? 0 : (int) Math.max(1, Math.round(much * all));
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineWidth(1.5);
        for (int i = 0; i < all; i++) {
            double left = x + i / 5 * step;
            gc.setStroke(i < on ? full : empty);
            if (i % 5 < 4) {
                double at = left + 2 + i % 5 * 5;
                gc.strokeLine(at + 1.6 * (Light.any(i * 3 + 1) - 0.5), y - 5 + 1.6 * Light.any(i * 3 + 2), at + 1.6 * (Light.any(i * 3 + 4) - 0.5), y + 5 - 1.6 * Light.any(i * 3 + 3));
            } else if (i < on) {
                gc.strokeLine(left - 0.5, y + 3.4, left + 19.5, y - 3.4);
            }
        }
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    /**
     * How full something is, around its figure.
     *
     * @param share from 0 to 1, less than nothing while it is being read
     * @return where the middle of the figure goes
     */
    public static double ring(Brush gc, Style style, double x, double y, double share, Color colour, double time) {
        if (share < 0) {
            running(gc, style, x, y, 18.5, style.quiet(), time);
            return y;
        }
        switch (style.frame()) {
            case SHELL -> {
                bar(gc, style, x - 23, y + 12, 47, share, colour);
                return y - 5;
            }
            case LETTERS -> {
                around(gc, style, x, y, share, colour);
                return y;
            }
            case DOTS -> {
                double r = 6.5 * DOT;
                double left = Math.round(x - r);
                double top = Math.round(y - r);
                double inner = r - DOT;
                gc.setLineWidth(2 * DOT);
                gc.setStroke(style.text().deriveColor(0, 1, 1, 0.14));
                gc.strokeRect(left + DOT, top + DOT, 2 * inner, 2 * inner);
                // A whole number of dots.
                double steps = 8 * inner / DOT;
                gc.setStroke(colour);
                if (share > 0) {
                    around(gc, left + r, top + r, inner, 0, Math.max(1, Math.round(share * steps)) / steps);
                }
                gc.setFill(style.bar());
                for (int i = 0; i < 4; i++) {
                    gc.fillRect(left + (i % 2 == 0 ? 0 : 2 * r - DOT), top + (i < 2 ? 0 : 2 * r - DOT), DOT, DOT);
                }
                return y;
            }
            case ROUNDED -> {
                double r = 18.5;
                gc.setLineWidth(4.5);
                gc.setLineCap(StrokeLineCap.ROUND);
                gc.setStroke(style.text().deriveColor(0, 1, 1, 0.16));
                gc.strokeOval(x - r, y - r, 2 * r, 2 * r);
                gc.setStroke(colour);
                if (share > 0) {
                    gc.strokeArc(x - r, y - r, 2 * r, 2 * r, 90, -360 * Math.min(1, share), ArcType.OPEN);
                }
                gc.setLineCap(StrokeLineCap.SQUARE);
                return y;
            }
            case HAUNTED -> {
                double r = 18.5;
                gc.setLineCap(StrokeLineCap.ROUND);
                gc.setLineJoin(StrokeLineJoin.ROUND);
                gc.setLineWidth(1.1);
                gc.setStroke(style.text().deriveColor(0, 1, 1, 0.22));
                double[][] turn = Scratched.round(x, y, r, r, 0.03, 1.94, 1.1, 5);
                gc.strokePolyline(turn[0], turn[1], turn[0].length);
                gc.setStroke(colour);
                gc.setLineWidth(1.5);
                for (int i = 0; i < 3 && share > 0; i++) {
                    turn = Scratched.round(x, y, r + 1.4 * (i - 1), r + 1.4 * (i - 1), 0.012 * i, Math.min(1, share) - 0.008 * i, 1.3, 40 + i * 9);
                    gc.strokePolyline(turn[0], turn[1], turn[0].length);
                }
                gc.setLineCap(StrokeLineCap.SQUARE);
                return y;
            }
            default -> {
                double r = 18.5;
                if (style.frame() == Frame.STICKER) {
                    ears(gc, x - r - 2, x + r + 2, y - r - 1, 12, 7, style.text());
                }
                gc.setLineWidth(style.frame() == Frame.PANE ? 3 : 4);
                gc.setStroke(style.text().deriveColor(0, 1, 1, 0.14));
                gc.strokeRect(x - r, y - r, 2 * r, 2 * r);
                gc.setStroke(colour);
                if (share > 0) {
                    around(gc, x, y, r, 0, share);
                }
                return y;
            }
        }
    }

    /** The same in characters, from the middle of its top and clockwise. */
    private static void around(Brush gc, Style style, double x, double y, double share, Color colour) {
        Font font = style.bold(10.5);
        double cell = Flow.width("MMMMMMMMMM", font) / 10;
        double line = font.getSize() * 0.98;
        int across = 7;
        int down = 4;
        int count = 2 * (across + down) - 4;
        for (int i = 0; i < count; i++) {
            int at = (i + across / 2) % count;
            int column = at < across ? at : at < across + down - 1 ? across - 1 : at < 2 * across + down - 2 ? 2 * across + down - 3 - at : 0;
            int row = at < across ? 0 : at < across + down - 1 ? at - across + 1 : at < 2 * across + down - 2 ? down - 1 : count - at;
            boolean full = i < Math.round(share * count);
            FineSigns.text(gc, full ? "#" : ".", x + (column - across / 2.0) * cell, y + (row - (down - 1) / 2.0) * line, full ? colour : style.quiet(), font);
        }
    }

    /** Being read: something runs around it. */
    public static void running(Brush gc, Style style, double x, double y, double r, Color colour, double time) {
        switch (style.frame()) {
            case LETTERS -> {
                Font font = style.bold(Math.max(12, r * 0.95));
                String now = String.valueOf("|/-\\".charAt((int) (time * 7) % 4));
                FineSigns.text(gc, now, x - Flow.width(now, font) / 2, y, colour, font);
            }
            case SHELL -> {
                // Six dots in two columns, one of them always missing.
                double step = Math.max(3, Math.round(r * 0.42));
                double dot = Math.max(2, Math.round(r * 0.22));
                int gone = (int) (time * 9) % 6;
                int[] way = {0, 1, 3, 5, 4, 2};
                for (int i = 0; i < 6; i++) {
                    gc.setFill(colour.deriveColor(0, 1, 1, way[gone] == i ? 0.15 : 1));
                    gc.fillRect(Math.round(x + (i % 2 - 0.5) * step - dot / 2), Math.round(y + (i / 2 - 1) * step - dot / 2), dot, dot);
                }
            }
            case ROUNDED -> {
                // Eight strokes around it, the last ones still lit.
                gc.setLineCap(StrokeLineCap.ROUND);
                gc.setLineWidth(Math.max(1.4, r * 0.17));
                double at = Math.floor(time * 9);
                double large = Math.min(r, 13);
                for (int i = 0; i < 8; i++) {
                    double way = Math.toRadians(i * 45 - 90);
                    double since = ((at - i) % 8 + 8) % 8;
                    gc.setStroke(colour.deriveColor(0, 1, 1, Math.max(0.16, 1 - since * 0.13)));
                    gc.strokeLine(x + Math.cos(way) * large * 0.52, y + Math.sin(way) * large * 0.52, x + Math.cos(way) * large * 0.94, y + Math.sin(way) * large * 0.94);
                }
                gc.setLineCap(StrokeLineCap.SQUARE);
            }
            case CUT -> {
                // Slashes that come one after the other, and go the same way.
                double tall = Math.min(20, r * 1.5);
                double thick = Math.max(1.6, tall * 0.20);
                double step = thick * 2;
                double at = time * 1.5 % 2;
                for (int i = 0; i < 3; i++) {
                    double much = Light.soft(at * 3 - i) - Light.soft((at - 1) * 3 - i);
                    gc.setFill(style.text().deriveColor(0, 1, 1, 0.12));
                    double left = x - (2 * step + thick + tall * SlashDrop.LEAN) / 2 + i * step;
                    slash(gc, left, y - tall / 2, thick, tall);
                    gc.setFill(style.accent().deriveColor(0, 1, 1, Math.max(0, much)));
                    slash(gc, left, y - tall / 2, thick, tall);
                }
            }
            case HAUNTED -> {
                double way = time * 2.4;
                double shut = time % 3.7;
                Eye.draw(gc, x, y, Math.min(r, 13), shut < 0.22 ? Math.abs(1 - shut / 0.11) : 1, Math.cos(way), Math.sin(way), style.accent(), style.text());
            }
            default -> {
                boolean dots = style.frame() == Frame.DOTS;
                gc.setLineWidth(dots ? DOT : 2);
                gc.setStroke(style.text().deriveColor(0, 1, 1, 0.09));
                gc.strokeRect(x - r, y - r, 2 * r, 2 * r);
                gc.setStroke(colour);
                double at = time * 0.55 % 1;
                around(gc, x, y, r, dots ? Math.floor(at * 24) / 24 : at, 0.18);
            }
        }
    }

    /**
     * A part of the way around a square, from the middle of its top and clockwise.
     *
     * @param from where it begins, and {@code share} how much of the way it is, both from 0 to 1
     */
    private static void around(Brush gc, double x, double y, double r, double from, double share) {
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setLineJoin(StrokeLineJoin.MITER);
        gc.beginPath();
        double start = from * 8;
        double end = start + Math.min(1, share) * 8;
        double[] first = at(start);
        gc.moveTo(x + first[0] * r, y + first[1] * r);
        for (int round = 0; round < 2; round++) {
            for (int corner = 1; corner < 8; corner += 2) {
                double its = round * 8 + corner;
                if (its > start && its < end) {
                    double[] one = at(its);
                    gc.lineTo(x + one[0] * r, y + one[1] * r);
                }
            }
        }
        double[] last = at(end);
        gc.lineTo(x + last[0] * r, y + last[1] * r);
        gc.stroke();
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    /** Where one is after so many eighths of the way around a square of side 2. */
    private static double[] at(double way) {
        double s = way % 8;
        return s < 1 ? new double[]{s, -1} : s < 3 ? new double[]{1, s - 2} : s < 5 ? new double[]{4 - s, 1} : s < 7 ? new double[]{-1, 6 - s} : new double[]{s - 8, -1};
    }

    // Marks

    /** What says how something is, by its colour. */
    public static void mark(Brush gc, Style style, double x, double y, Color colour) {
        switch (style.frame()) {
            case LETTERS -> {
                Font font = style.bold(15);
                FineSigns.text(gc, "*", x - Flow.width("*", font) / 2, y + 2, colour, font);
            }
            case DOTS -> {
                double left = Math.round(x - 4.5);
                double top = Math.round(y - 4.5);
                gc.setFill(colour);
                gc.fillRect(left + DOT, top, DOT, 9);
                gc.fillRect(left, top + DOT, 9, DOT);
                gc.fillRect(left + 1, top + 1, 7, 7);
            }
            case ROUNDED -> {
                gc.setFill(colour);
                gc.fillOval(x - 4, y - 4, 8, 8);
            }
            case CUT -> {
                gc.setFill(colour);
                slash(gc, x - 4, y - 5, 4, 10);
            }
            case HAUNTED -> {
                // It ran down a little.
                gc.setFill(colour);
                gc.fillOval(x - 3.7, y - 4.2, 7.4, 7);
                gc.fillRoundRect(x - 2.6, y - 1, 2, 5.4, 2, 2);
                gc.fillRoundRect(x + 0.9, y - 1, 1.6, 7.6, 1.6, 1.6);
            }
            default -> {
                gc.setFill(colour);
                gc.fillRect(Math.round(x - 3.5), Math.round(y - 3.5), 7, 7);
            }
        }
    }

    /** The same at the corner of something else, set off from it. */
    public static void badge(Brush gc, Style style, double x, double y, Color colour) {
        switch (style.frame()) {
            case ROUNDED -> {
                gc.setFill(Color.gray(0, 0.34));
                gc.fillOval(x - 5.6, y - 5.6, 11.2, 11.2);
            }
            case CUT -> {
                gc.setFill(style.ground());
                slash(gc, x - 6.2, y - 6.5, 7.6, 13);
            }
            // It hangs on the corner and runs down.
            case HAUNTED -> { }
            default -> {
                gc.setFill(style.ground());
                gc.fillRect(Math.round(x - 6), Math.round(y - 6), 12, 12);
            }
        }
        mark(gc, style, x, y, colour);
    }

    /** What stands under a sign whose screen is open. */
    public static void open(Brush gc, Style style, double right, double bottom) {
        double wide = style.frame() == Frame.DOTS ? 5 * DOT : 14;
        if (style.frame() == Frame.ROUNDED) {
            gc.setFill(style.text());
            gc.fillOval(right - wide / 2 - 2.2, bottom - 3.6, 4.4, 4.4);
            return;
        }
        gc.setFill(style.accent());
        gc.fillRect(Math.round(right - wide), Math.round(bottom - 3), wide, 3);
    }

    /** From one colour at the top to another at the foot. */
    static LinearGradient ice(Color from, Color to) {
        return new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, from), new Stop(1, to));
    }
}
