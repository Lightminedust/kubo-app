package com.kubo.ui;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * A live drawing above a card's choices: what the choice means, redrawn on every change.
 *
 * <p>One language for every drawing of this kind, first made for the port card: things that get through travel
 * along their line as small lit dots, a cross stops a line where something is refused, a wall stands where a
 * decision is taken, and a rounded box is the thing reached. A line drawn dashed is one that does not exist yet:
 * what the change on screen would add.
 *
 * <p>Subclasses only paint. The clock runs at the ambient rate while the card is in front, and stops behind,
 * like every other moving picture in Kubo.
 */
public abstract class Flow extends Pane {

    public static final Font SMALL = Font.font("Consolas", 10.5);
    public static final Font LABEL = Font.font("Consolas", FontWeight.NORMAL, 12.5);
    public static final Color MUTED = Color.web("#8a8ca0");
    public static final Color QUIET = Color.web("#6b6b80");
    public static final Color TEXT = Color.web("#f0f0f5");
    public static final Color WELL = Color.web("#08080d");

    private final Canvas canvas = new Canvas();
    private double frozen = -1;

    protected Flow(double height) {
        this(height, true);
    }

    /** @param moves false for a picture that stays still: it is painted when something changes, and keeps no clock */
    protected Flow(double height, boolean moves) {
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinHeight(height);
        setPrefHeight(height);
        getStyleClass().add("kdiagram");
        if (moves) {
            new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint()).start();
        }
    }

    /** Only for the previews: the travellers stopped where they are at this many seconds. */
    public void freeze(double seconds) {
        frozen = seconds;
        paint();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        paint();
    }

    /** Draws again now, after the state behind the picture changed. */
    public final void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);
        // Not laid out yet. Narrow is fine: the machine on the network screen is drawn in a column.
        if (w < 120 || h < 20) {
            return;
        }
        gc.setLineDashes();
        gc.setTextBaseline(VPos.CENTER);
        gc.setTextAlign(TextAlignment.LEFT);
        paint(gc, w, h, frozen >= 0 ? frozen : System.nanoTime() / 1e9);
    }

    /** @param t seconds, for the travellers */
    protected abstract void paint(GraphicsContext gc, double w, double h, double t);

    // The pieces

    /** A line, with travellers on it when something goes through. */
    public static void path(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour,
                            boolean flowing, double t, double offset) {
        gc.setStroke(colour.deriveColor(0, 1, 1, flowing ? 0.45 : 0.25));
        gc.setLineWidth(1);
        double cx = (x1 + x2) / 2;
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(cx, y1, cx, y2, x2, y2);
        gc.stroke();
        if (!flowing) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            double k = ((t * 0.35 + offset + i / 3.0) % 1 + 1) % 1;
            double u = 1 - k;
            double x = u * u * u * x1 + 3 * u * u * k * cx + 3 * u * k * k * cx + k * k * k * x2;
            double y = u * u * u * y1 + 3 * u * u * k * y1 + 3 * u * k * k * y2 + k * k * k * y2;
            traveller(gc, x, y, colour);
        }
    }

    /**
     * A line that goes over something rather than through it, such as traffic Docker sends around a firewall: a
     * curve raised to {@code over}, with travellers when something goes through.
     */
    public static void arc(GraphicsContext gc, double x1, double y1, double x2, double y2, double over,
                           Color colour, boolean flowing, double t, double offset) {
        double cx = (x1 + x2) / 2;
        gc.setStroke(colour.deriveColor(0, 1, 1, flowing ? 0.45 : 0.25));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.quadraticCurveTo(cx, over, x2, y2);
        gc.stroke();
        if (!flowing) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            double k = ((t * 0.35 + offset + i / 3.0) % 1 + 1) % 1;
            double u = 1 - k;
            double x = u * u * x1 + 2 * u * k * cx + k * k * x2;
            double y = u * u * y1 + 2 * u * k * over + k * k * y2;
            traveller(gc, x, y, colour);
        }
    }

    /** A line that the change on screen would make: dashed, with no traveller until it exists. */
    public static void proposed(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.7));
        gc.setLineWidth(1);
        gc.setLineDashes(3, 4);
        double cx = (x1 + x2) / 2;
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(cx, y1, cx, y2, x2, y2);
        gc.stroke();
        gc.setLineDashes();
    }

    /** Something going through: a small lit dot in a faint halo. */
    public static void traveller(GraphicsContext gc, double x, double y, Color colour) {
        gc.setFill(colour.deriveColor(0, 1, 1, 0.2));
        gc.fillOval(x - 3.5, y - 3.5, 7, 7);
        gc.setFill(colour);
        gc.fillOval(x - 1.6, y - 1.6, 3.2, 3.2);
    }

    /** Where a line is stopped: a cross. */
    public static void stop(GraphicsContext gc, double x, double y, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeLine(x - 4, y - 4, x + 4, y + 4);
        gc.strokeLine(x - 4, y + 4, x + 4, y - 4);
    }

    /** A sign, in the hairline every drawing uses. */
    public static void sign(GraphicsContext gc, Glyph.Kind kind, double x, double y, double size, Color colour) {
        Glyph.drawThin(gc, kind, x, y, size, colour);
    }

    /** Where a decision is taken: an upright bar, a sign on top. */
    public static void wall(GraphicsContext gc, double x, double top, double bottom, Color colour, Glyph.Kind sign,
                            boolean dashed) {
        gc.setFill(colour.deriveColor(0, 1, 1, dashed ? 0.04 : 0.1));
        gc.fillRoundRect(x - 3, top, 6, bottom - top, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(3, 4);
        }
        gc.strokeRoundRect(x - 3, top, 6, bottom - top, 6, 6);
        gc.setLineDashes();
        if (sign != null) {
            sign(gc, sign, x - 8, top - 18, 16, colour);
        }
    }

    /** The thing reached: a rounded box, its name, a quiet line under it. */
    public static void box(GraphicsContext gc, double x, double y, double width, double height, Color colour,
                           String name, String under) {
        gc.setFill(WELL);
        gc.fillRoundRect(x, y, width, height, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 8, 8);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        boolean two = under != null && !under.isEmpty();
        gc.setFont(LABEL);
        gc.setFill(TEXT);
        gc.fillText(fit(name, LABEL, width - 10), x + width / 2, y + height / 2 - (two ? 7 : 0));
        if (two) {
            gc.setFont(SMALL);
            gc.setFill(MUTED);
            gc.fillText(fit(under, SMALL, width - 10), x + width / 2, y + height / 2 + 9);
        }
        gc.setTextAlign(TextAlignment.LEFT);
    }

    /** A word beside a sign, the way the left of every drawing names where things come from. */
    public static void source(GraphicsContext gc, Glyph.Kind sign, double x, double y, Color colour, String words) {
        sign(gc, sign, x + 2, y - 9, 18, colour);
        text(gc, words, x + 30, y, MUTED);
    }

    /** A dot and a word: one of several things on a side. */
    public static void dot(GraphicsContext gc, double x, double y, Color colour, String words) {
        gc.setFill(colour);
        gc.fillOval(x - 2.5, y - 2.5, 5, 5);
        text(gc, words, x + 10, y, colour);
    }

    public static void text(GraphicsContext gc, String words, double x, double y, Color colour) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
    }

    /** A small rounded tag, such as a timer over a box. */
    public static void tag(GraphicsContext gc, double x, double y, Color colour, Glyph.Kind sign, String words) {
        double width = 22 + words.length() * 6.4;
        gc.setFill(colour.deriveColor(0, 1, 1, 0.18));
        gc.fillRoundRect(x - 4, y - 9, width, 18, 9, 9);
        if (sign != null) {
            sign(gc, sign, x, y - 6, 12, colour);
        }
        text(gc, words, x + (sign == null ? 2 : 16), y, colour);
    }

    private static final javafx.scene.text.Text RULER = new javafx.scene.text.Text();

    /** How wide these words are drawn in this type, measured rather than estimated. */
    public static double width(String words, Font font) {
        RULER.setFont(font);
        RULER.setText(words == null ? "" : words);
        return RULER.getLayoutBounds().getWidth();
    }

    /** Text cut to a width, measured in its type: whole whenever it fits. */
    public static String fit(String words, Font font, double room) {
        if (words == null) {
            return "";
        }
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return kept + "…";
    }

    /** Text cut to a width, by an average character width, with an ellipsis. */
    public static String fit(String words, double width, double perChar) {
        if (words == null) {
            return "";
        }
        int most = (int) Math.max(3, width / perChar);
        return words.length() <= most ? words : words.substring(0, most - 1) + "…";
    }
}
