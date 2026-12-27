package com.kubo.ui;

import com.kubo.ui.Flow.Strand;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

/**
 * The thin signs and the words of the screens that are one map: a chip, a node, the cables from one thing to the next, a few bars.
 * What a screen has of its own, somebody in a frame or a container, is drawn next to it with these.
 */
public final class FineSigns {

    public static final Font SMALLEST = plain(11);
    public static final Font SAID = plain(11.5);
    public static final Font LINE = plain(12);
    public static final Font PLAIN = plain(12.5);
    public static final Font STRONG = bold(12);
    public static final Font TIGHT = bold(11);
    public static final Font HEAD = bold(13);
    public static final Font WHO = bold(13.5);
    public static final Font TITLE = bold(17);
    public static final Font MANY = bold(20);
    public static final Color VIOLET = Color.web("#b58cff");
    /** The red of a word that is read: the red of Kubo is for its frame. */
    public static final Color FAULT = Color.web("#ff5a78");
    public static final Color BLUE = Color.web("#5c8dff");
    public static final Color HAIR = Color.web("#1a1a24");
    /** The line the server starts at. */
    public static final Color WALL = Color.web("#1f5560");
    public static final Color DEAD = Color.web("#55556a");
    public static final Color UNDER = Color.web("#33333f");
    public static final Color START = Color.web("#ffffff");
    /** The turn of a line that bends. */
    public static final double ROUND = 9;

    private FineSigns() {
    }

    private static Font plain(double size) {
        return Font.font(Flow.MAP_FONT, size);
    }

    private static Font bold(double size) {
        return Font.font(Flow.MAP_FONT, FontWeight.BOLD, size);
    }

    public static void box(GraphicsContext gc, double x, double y, double wide, double tall, Color colour, double fill, Color edge, double line) {
        gc.setFill(MapSigns.faded(colour, fill));
        gc.fillRoundRect(x, y, wide, tall, 7, 7);
        gc.setStroke(edge);
        gc.setLineWidth(line);
        gc.strokeRoundRect(x + 0.5, y + 0.5, wide - 1, tall - 1, 7, 7);
    }

    /** How wide the chip of these words is. */
    public static double chip(String words) {
        return Math.max(54, Math.ceil(Flow.width(words, LINE)) + 22);
    }

    /** @param y the middle of it */
    public static void chip(GraphicsContext gc, double x, double y, double wide, double tall, String words, Color colour, boolean lit) {
        double top = Math.round(y - tall / 2);
        box(gc, x, top, wide, tall, colour, lit ? 0.38 : 0.13, colour, 1.2);
        if (!words.isEmpty()) {
            text(gc, words, x + (wide - Flow.width(words, lit ? STRONG : LINE)) / 2, y, lit ? Color.WHITE : colour, lit ? STRONG : LINE);
        }
    }

    /** A sign in a frame: a key, a password. */
    public static void sign(GraphicsContext gc, double x, double y, double wide, double tall, Glyph.Kind kind, Color colour, boolean live) {
        double top = Math.round(y - tall / 2);
        box(gc, x, top, wide, tall, colour, live ? 0.13 : 0.06, MapSigns.faded(colour, live ? 1 : 0.6), 1.2);
        Glyph.drawThin(gc, kind, Math.round(x + (wide - 14) / 2), Math.round(y - 7), 14, MapSigns.faded(colour, live ? 1 : 0.7));
    }

    public static void folder(GraphicsContext gc, double x, double y, Color colour) {
        Glyph.drawThin(gc, Glyph.Kind.FOLDER, Math.round(x), Math.round(y - 7), 14, colour);
    }

    /** Where several of the same kind leave from. */
    public static void node(GraphicsContext gc, double x, double y, Color colour, boolean open) {
        gc.setFill(Flow.WELL);
        gc.fillOval(x - 5.5, y - 5.5, 11, 11);
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        if (!open) {
            gc.setLineDashes(2, 2);
        }
        gc.strokeOval(x - 5.5, y - 5.5, 11, 11);
        gc.setLineDashes();
        if (open) {
            dot(gc, x, y, colour, 2.2);
        }
    }

    public static void dot(GraphicsContext gc, double x, double y, Color colour, double r) {
        gc.setFill(colour);
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
    }

    public static void plus(GraphicsContext gc, double x, double y, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeLine(x - 5.5, y, x + 5.5, y);
        gc.strokeLine(x, y - 5.5, x, y + 5.5);
    }

    public static void cable(GraphicsContext gc, Strand strand, Color colour, double wide) {
        gc.setStroke(colour);
        gc.setLineWidth(wide);
        gc.setLineCap(StrokeLineCap.BUTT);
        strand.stroke(gc);
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    public static void dashed(GraphicsContext gc, Strand strand, Color colour, double wide) {
        gc.setLineDashes(3, 4);
        cable(gc, strand, colour, wide);
        gc.setLineDashes();
    }

    /** Down, then along, with a turn between: how somebody hangs from what they are of. */
    public static void hook(GraphicsContext gc, double x, double from, double y, double to, Color colour, double wide) {
        double round = Math.min(ROUND, Math.max(1, y - from));
        gc.setStroke(colour);
        gc.setLineWidth(wide);
        gc.beginPath();
        gc.moveTo(x, from);
        gc.lineTo(x, y - round);
        gc.quadraticCurveTo(x, y, x + round, y);
        gc.lineTo(to, y);
        gc.stroke();
    }

    /** Along, up or down, and along again to where all of them end. */
    public static Strand bend(double x1, double y1, double turn, double x2, double y2) {
        return Math.abs(y1 - y2) < 1 ? Strand.line(x1, y1, x2, y1) : Strand.bent(Math.min(ROUND, Math.abs(y2 - y1) / 2), x1, y1, turn, y1, turn,
                y2, x2, y2);
    }

    /**
     * How often something came, one bar for each day or hour; the last one is now.
     *
     * @param bottom where they stand
     * @param from   the first of them that was read: those before are not drawn at all
     */
    public static void bars(GraphicsContext gc, double x, double bottom, int[] values, int from, Color colour, double wide, double gap,
                     double tall) {
        int most = 4;
        for (int value : values) {
            most = Math.max(most, value);
        }
        for (int i = Math.max(0, from); i < values.length; i++) {
            double left = x + i * (wide + gap);
            gc.setFill(MapSigns.faded(colour, 0.22));
            gc.fillRect(left, bottom - 1.5, wide, 1.5);
            if (values[i] > 0) {
                double high = Math.max(3, tall * values[i] / most);
                gc.setFill(MapSigns.faded(colour, i == values.length - 1 ? 1 : 0.72));
                gc.fillRect(left, bottom - high, wide, high);
            }
        }
    }

    public static double text(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
        return Flow.width(words, font);
    }

    /** A circle that nothing fills: the look of something that is not there. */
    public static void ring(GraphicsContext gc, double x, double y, double r, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.setLineDashes(2, 3);
        gc.strokeArc(x - r, y - r, 2 * r, 2 * r, 0, 360, ArcType.OPEN);
        gc.setLineDashes();
    }
}
