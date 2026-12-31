package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A live drawing above a card's choices: what the choice means, redrawn on every change.
 *
 * <p>One language for every drawing of this kind, first made for the port card: a line is a strand of fibre, and
 * what gets through runs along it as pulses of light; a cross stops a line where something is refused, a wall stands
 * where a decision is taken, and a rounded box is the thing reached. A line drawn dashed is one that does not exist
 * yet: what the change on screen would add.
 *
 * <p>Subclasses only paint. The clock runs at the ambient rate while the card is in front, and stops behind,
 * like every other moving picture in Kubo.
 */
public abstract class Flow extends Pane {

    // The map labels use fixed-width columns even on desktops without Consolas.
    private static final String MAP_FONT = Font.getFamilies().contains("Consolas") ? "Consolas" : "Monospaced";
    static Font mapFont(FontWeight weight, double size) {
        Font font = Font.font(MAP_FONT, weight, size);
        if (MAP_FONT.equals("Consolas")) {
            return font;
        }
        // Consolas advances about 0.55 em per cell. Wider fallbacks would clip labels on small maps.
        javafx.scene.text.Text cell = new javafx.scene.text.Text("0");
        cell.setFont(font);
        double advance = cell.getLayoutBounds().getWidth();
        double target = size * 0.55;
        return advance > target ? Font.font(MAP_FONT, weight, size * target / advance) : font;
    }

    public static final Font SMALL = mapFont(FontWeight.NORMAL, 10.5);
    public static final Font LABEL = mapFont(FontWeight.NORMAL, 12.5);
    public static final Color MUTED = Color.web("#8a8ca0");
    public static final Color QUIET = Color.web("#6b6b80");
    public static final Color TEXT = Color.web("#f0f0f5");
    public static final Color WELL = Color.web("#08080d");

    private final Canvas canvas = new Canvas();
    /** Null for a picture that stays still. */
    private final LiveTimer clock;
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
        clock = moves ? new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint()) : null;
        if (moves) {
            clock.start();
        } else {
            // Painted while it was in no window, it had no look: again once it is in one, even at the same size.
            sceneProperty().addListener((observable, before, now) -> {
                if (now != null) {
                    paint();
                }
            });
        }
    }

    /** Only for the previews: the light stopped where it is at this many seconds. */
    public void freeze(double seconds) {
        frozen = seconds;
        paint();
    }

    /** How far beyond its sides it may draw, for what frames its words without moving them. */
    protected double beyond() {
        return 0;
    }

    @Override
    protected void layoutChildren() {
        canvas.setLayoutX(-beyond());
        canvas.setWidth(getWidth() + 2 * beyond());
        canvas.setHeight(getHeight());
        paint();
    }

    /** Draws again now, after the state behind the picture changed. */
    public final void paint() {
        if (clock != null) {
            clock.changed();
        }
        double w = canvas.getWidth() - 2 * beyond();
        double h = canvas.getHeight();
        Worn.as(this, () -> paint(Brush.of(canvas), w, h));
    }

    private void paint(Brush gc, double w, double h) {
        gc.clearRect(0, 0, canvas.getWidth(), h);
        // Not laid out yet. Narrow is fine: the machine on the network screen is drawn in a column.
        if (w < 120 || h < 20) {
            return;
        }
        gc.setLineDashes();
        gc.setTextBaseline(VPos.CENTER);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.save();
        gc.translate(beyond(), 0);
        paint(gc, w, h, frozen >= 0 ? frozen : System.nanoTime() / 1e9);
        gc.restore();
    }

    /** @param t seconds, for the light running along the lines */
    protected abstract void paint(Brush gc, double w, double h, double t);

    // The pieces

    /** How fast light runs along every line, in pixels a second, whatever the line's length. */
    public static final double LIGHT_SPEED = 110;

    /** A line that goes through: a strand of fibre, with light running along it when something goes through. */
    public static void path(Brush gc, double x1, double y1, double x2, double y2, Color colour,
                            boolean flowing, double t, double offset) {
        double cx = (x1 + x2) / 2;
        fibre(gc, Strand.cubic(x1, y1, cx, y1, cx, y2, x2, y2), colour, flowing, t, offset);
    }

    /**
     * A line that goes over something rather than through it, such as traffic Docker sends around a firewall: a
     * curve raised to {@code over}, with light running along it when something goes through.
     */
    public static void arc(Brush gc, double x1, double y1, double x2, double y2, double over,
                           Color colour, boolean flowing, double t, double offset) {
        fibre(gc, Strand.quad(x1, y1, (x1 + x2) / 2, over, x2, y2), colour, flowing, t, offset);
    }

    /** A line that the change on screen would make: dashed, with no light until it exists. */
    public static void proposed(Brush gc, double x1, double y1, double x2, double y2, Color colour) {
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

    /**
     * A strand of fibre: a faint sheath, a thin core, and when something goes through, pulses of light running along
     * the core. The longer the strand, the more pulses on it at once.
     */
    public static void fibre(Brush gc, Strand strand, Color colour, boolean flowing, double t,
                             double offset) {
        gc.setLineDashes();
        gc.setStroke(colour.deriveColor(0, 1, 1, flowing ? 0.09 : 0.05));
        gc.setLineWidth(3.4);
        strand.stroke(gc);
        gc.setStroke(colour.deriveColor(0, 1, 1, flowing ? 0.5 : 0.25));
        gc.setLineWidth(1);
        strand.stroke(gc);
        if (flowing) {
            light(gc, strand, colour, (int) Math.max(1, Math.min(3, Math.round(strand.length() / 180))), t, offset);
        }
    }

    /** Pulses of light running along a line at one speed, spread evenly; offset moves them along, 0 to 1. */
    public static void light(Brush gc, Along line, Color colour, int count, double t, double offset) {
        double length = line.length();
        if (length < 4) {
            return;
        }
        double tail = tail(length);
        double cycle = length + tail;
        int shown = Math.max(1, count);
        for (int i = 0; i < shown; i++) {
            double head = ((t * LIGHT_SPEED + offset * cycle + i * cycle / shown) % cycle + cycle) % cycle;
            pulse(gc, line, head, tail, colour);
        }
    }

    /** How long a pulse is on a line of this length. */
    public static double tail(double length) {
        return Math.max(8, Math.min(52, length * 0.3));
    }

    /**
     * One pulse of light, its head this far along the line: a little brighter than the line's colour at the head,
     * fading to nothing along its tail. It is one stroke with its light in a gradient, so no seam shows where the
     * pieces of a curve meet. What is outside the line is not drawn, so a pulse comes in and goes out at the ends.
     */
    public static void pulse(Brush gc, Along line, double head, double tail, Color colour) {
        double from = Math.max(0, head - tail);
        double to = Math.min(line.length(), head);
        if (to - from < 0.5 || gc.pulse(line, head, colour)) {
            return;
        }
        double[] start = line.at(from);
        double[] end = line.at(to);
        int pieces = Math.max(2, (int) Math.ceil((to - from) / 3));
        gc.beginPath();
        gc.moveTo(start[0], start[1]);
        for (int p = 1; p <= pieces; p++) {
            double[] next = line.at(from + (to - from) * p / pieces);
            gc.lineTo(next[0], next[1]);
        }
        List<Stop> stops = new ArrayList<>();
        for (int s = 0; s <= 6; s++) {
            double d = from + (to - from) * s / 6;
            double k = Math.max(0, Math.min(1, (d - (head - tail)) / tail));
            stops.add(new Stop(s / 6.0, colour.interpolate(Color.WHITE, 0.45 * k * k * k).deriveColor(0, 1, 1,
                    k * k)));
        }
        boolean apart = Math.hypot(end[0] - start[0], end[1] - start[1]) > 0.5;
        gc.setStroke(apart ? new LinearGradient(start[0], start[1], end[0], end[1], false, CycleMethod.NO_CYCLE,
                stops) : stops.get(stops.size() - 1).getColor());
        gc.setLineDashes();
        gc.setLineWidth(1.5);
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.stroke();
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    /** A short straight pulse that ends at x, y coming from fromX, fromY: light on a line the caller draws. */
    public static void spark(Brush gc, double fromX, double fromY, double x, double y, Color colour) {
        Strand line = Strand.line(fromX, fromY, x, y);
        pulse(gc, line, line.length(), line.length(), colour);
    }

    /** Something light runs along: its length, and the point this far along it. */
    public interface Along {
        double length();

        double[] at(double distance);
    }

    /** A line sampled into short straight pieces, so light runs along it at one speed whatever its shape. */
    public static final class Strand implements Along {

        private final double[] xs;
        private final double[] ys;
        private final double[] lengths;

        private Strand(double[] xs, double[] ys) {
            this.xs = xs;
            this.ys = ys;
            this.lengths = new double[xs.length];
            for (int i = 1; i < xs.length; i++) {
                lengths[i] = lengths[i - 1] + Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            }
        }

        public static Strand of(double[] xs, double[] ys) {
            return new Strand(xs.clone(), ys.clone());
        }

        /** Several, each beginning where the one before ends. */
        public static Strand join(Strand... parts) {
            double[] xs = java.util.Arrays.stream(parts).flatMapToDouble(part -> java.util.Arrays.stream(part.xs))
                    .toArray();
            double[] ys = java.util.Arrays.stream(parts).flatMapToDouble(part -> java.util.Arrays.stream(part.ys))
                    .toArray();
            return new Strand(xs, ys);
        }

        public static Strand line(double x1, double y1, double x2, double y2) {
            return new Strand(new double[]{x1, x2}, new double[]{y1, y2});
        }

        public static Strand cubic(double x1, double y1, double ax, double ay, double bx, double by, double x2,
                                   double y2) {
            if (Worn.square() && ay == y1 && by == y2) {
                double turn = Math.round((ax + bx) / 2);
                return bent(0, x1, y1, turn, y1, turn, y2, x2, y2);
            }
            if (Worn.square() && ax == x1 && bx == x2) {
                double turn = Math.round((ay + by) / 2);
                return bent(0, x1, y1, x1, turn, x2, turn, x2, y2);
            }
            int steps = 26;
            double[] xs = new double[steps + 1];
            double[] ys = new double[steps + 1];
            for (int i = 0; i <= steps; i++) {
                double k = i / (double) steps;
                double u = 1 - k;
                xs[i] = u * u * u * x1 + 3 * u * u * k * ax + 3 * u * k * k * bx + k * k * k * x2;
                ys[i] = u * u * u * y1 + 3 * u * u * k * ay + 3 * u * k * k * by + k * k * k * y2;
            }
            return new Strand(xs, ys);
        }

        public static Strand quad(double x1, double y1, double cx, double cy, double x2, double y2) {
            if (Worn.square() && (cx == x1 && cy == y2 || cx == x2 && cy == y1)) {
                return of(new double[]{x1, cx, x2}, new double[]{y1, cy, y2});
            }
            int steps = 22;
            double[] xs = new double[steps + 1];
            double[] ys = new double[steps + 1];
            for (int i = 0; i <= steps; i++) {
                double k = i / (double) steps;
                double u = 1 - k;
                xs[i] = u * u * x1 + 2 * u * k * cx + k * k * x2;
                ys[i] = u * u * y1 + 2 * u * k * cy + k * k * y2;
            }
            return new Strand(xs, ys);
        }

        /**
         * Straight from each point to the next, x, y, x, y and so on, its corners rounded. What has no room for the
         * whole corner has a smaller one.
         */
        public static Strand bent(double round, double... points) {
            int last = points.length / 2 - 1;
            if (Worn.square()) {
                double[] xs = new double[last + 1];
                double[] ys = new double[last + 1];
                for (int i = 0; i <= last; i++) {
                    xs[i] = points[2 * i];
                    ys[i] = points[2 * i + 1];
                }
                return new Strand(xs, ys);
            }
            List<Strand> parts = new ArrayList<>();
            double x = points[0];
            double y = points[1];
            for (int i = 1; i < last; i++) {
                double cx = points[2 * i];
                double cy = points[2 * i + 1];
                double before = Math.hypot(cx - points[2 * i - 2], cy - points[2 * i - 1]);
                double after = Math.hypot(points[2 * i + 2] - cx, points[2 * i + 3] - cy);
                double r = Math.min(round, Math.min(i == 1 ? before : before / 2, i == last - 1 ? after : after / 2));
                if (before < 0.01 || after < 0.01) {
                    continue;
                }
                double ax = cx - (cx - points[2 * i - 2]) * r / before;
                double ay = cy - (cy - points[2 * i - 1]) * r / before;
                double bx = cx + (points[2 * i + 2] - cx) * r / after;
                double by = cy + (points[2 * i + 3] - cy) * r / after;
                parts.add(line(x, y, ax, ay));
                parts.add(quad(ax, ay, cx, cy, bx, by));
                x = bx;
                y = by;
            }
            parts.add(line(x, y, points[2 * last], points[2 * last + 1]));
            return join(parts.toArray(Strand[]::new));
        }

        /** One of several that leave together and part from one another at the stem, each flat where it arrives. */
        public static Strand fan(double x1, double y1, double stem, double x2, double y2) {
            if (Worn.square()) {
                double turn = Math.round((stem + x2) / 2);
                return bent(0, x1, y1, turn, y1, turn, y2, x2, y2);
            }
            int steps = 26;
            double[] xs = new double[steps + 2];
            double[] ys = new double[steps + 2];
            xs[0] = x1;
            ys[0] = y1;
            for (int i = 0; i <= steps; i++) {
                double k = i / (double) steps;
                xs[i + 1] = stem + (x2 - stem) * (1.5 * k * (1 - k) + k * k * k);
                ys[i + 1] = y1 + (y2 - y1) * k * k * (3 - 2 * k);
            }
            return new Strand(xs, ys);
        }

        @Override
        public double length() {
            return lengths[lengths.length - 1];
        }

        @Override
        public double[] at(double distance) {
            if (distance <= 0) {
                return new double[]{xs[0], ys[0]};
            }
            int last = xs.length - 1;
            if (distance >= lengths[last]) {
                return new double[]{xs[last], ys[last]};
            }
            int low = 0;
            int high = last;
            while (high - low > 1) {
                int middle = (low + high) >>> 1;
                if (lengths[middle] < distance) {
                    low = middle;
                } else {
                    high = middle;
                }
            }
            double piece = lengths[high] - lengths[low];
            double k = piece <= 0 ? 0 : (distance - lengths[low]) / piece;
            return new double[]{xs[low] + (xs[high] - xs[low]) * k, ys[low] + (ys[high] - ys[low]) * k};
        }

        /** The same line moved sideways by this much at every point, for a second core beside the first. */
        public Strand offset(double by) {
            int last = xs.length - 1;
            double[] ox = new double[xs.length];
            double[] oy = new double[ys.length];
            for (int i = 0; i <= last; i++) {
                double dx = xs[Math.min(last, i + 1)] - xs[Math.max(0, i - 1)];
                double dy = ys[Math.min(last, i + 1)] - ys[Math.max(0, i - 1)];
                double length = Math.hypot(dx, dy);
                ox[i] = xs[i] + (length == 0 ? 0 : -dy / length * by);
                oy[i] = ys[i] + (length == 0 ? 0 : dx / length * by);
            }
            return new Strand(ox, oy);
        }

        /** The same line run from its other end. */
        public Strand reversed() {
            double[] rx = new double[xs.length];
            double[] ry = new double[ys.length];
            for (int i = 0; i < xs.length; i++) {
                rx[i] = xs[xs.length - 1 - i];
                ry[i] = ys[ys.length - 1 - i];
            }
            return new Strand(rx, ry);
        }

        /** Its beginning, as far as this share of the way: a line on its way. */
        public Strand upTo(double share) {
            return between(0, share);
        }

        /** Only from this share of the way to that one, for a line that starts after what stands on it. */
        public Strand between(double from, double to) {
            double start = length() * from;
            double end = Math.max(start, length() * to);
            int steps = Math.max(1, (int) Math.ceil((end - start) / 6));
            double[] sx = new double[steps + 1];
            double[] sy = new double[steps + 1];
            for (int i = 0; i <= steps; i++) {
                double[] point = at(start + (end - start) * i / steps);
                sx[i] = point[0];
                sy[i] = point[1];
            }
            return new Strand(sx, sy);
        }

        /** The point halfway along. */
        public double[] middle() {
            return at(length() / 2);
        }

        /** Draws the whole line in the stroke set. */
        public void stroke(Brush gc) {
            gc.strokePolyline(xs, ys, xs.length);
        }

        /** The nearest the line comes to a point, for picking it with the pointer. */
        public double distanceTo(double x, double y) {
            double best = Double.MAX_VALUE;
            for (int i = 1; i < xs.length; i++) {
                double dx = xs[i] - xs[i - 1];
                double dy = ys[i] - ys[i - 1];
                double square = dx * dx + dy * dy;
                double k = square == 0 ? 0 : Math.max(0, Math.min(1, ((x - xs[i - 1]) * dx + (y - ys[i - 1]) * dy)
                        / square));
                best = Math.min(best, Math.hypot(x - xs[i - 1] - dx * k, y - ys[i - 1] - dy * k));
            }
            return best;
        }
    }

    /** Where a line is stopped: a cross. */
    public static void stop(Brush gc, double x, double y, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeLine(x - 4, y - 4, x + 4, y + 4);
        gc.strokeLine(x - 4, y + 4, x + 4, y - 4);
    }

    /** A sign, in the hairline every drawing uses. */
    public static void sign(Brush gc, Glyph.Kind kind, double x, double y, double size, Color colour) {
        Glyph.drawThin(gc, kind, x, y, size, colour);
    }

    /** Where a decision is taken: an upright bar, a sign on top. */
    public static void wall(Brush gc, double x, double top, double bottom, Color colour, Glyph.Kind sign,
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
    public static void box(Brush gc, double x, double y, double width, double height, Color colour,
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
    public static void source(Brush gc, Glyph.Kind sign, double x, double y, Color colour, String words) {
        sign(gc, sign, x + 2, y - 9, 18, colour);
        text(gc, words, x + 30, y, MUTED);
    }

    /** A dot and a word: one of several things on a side. */
    public static void dot(Brush gc, double x, double y, Color colour, String words) {
        gc.setFill(colour);
        gc.fillOval(x - 2.5, y - 2.5, 5, 5);
        text(gc, words, x + 10, y, colour);
    }

    public static void text(Brush gc, String words, double x, double y, Color colour) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
    }

    /** How much room small words take: so much for each letter in those of Kubo, as measured in the others. */
    protected static double room(String words, double letter) {
        return Worn.plain() ? words.length() * letter : width(words, SMALL);
    }

    /** Small words cut to the room there is, counted the same way. */
    protected static String cut(String words, double room, double letter) {
        return Worn.plain() ? fit(words, room, letter) : fit(words, SMALL, room);
    }

    /** How wide a tag with these words is. */
    public static double tagWidth(String words) {
        return Worn.plain() ? 22 + words.length() * 6.4 : 26 + width(words, SMALL);
    }

    /** A small rounded tag, such as a timer over a box. */
    public static void tag(Brush gc, double x, double y, Color colour, Glyph.Kind sign, String words) {
        double width = tagWidth(words);
        gc.setFill(colour.deriveColor(0, 1, 1, 0.18));
        gc.fillRoundRect(x - 4, y - 9, width, 18, 9, 9);
        if (sign != null) {
            sign(gc, sign, x, y - 6, 12, colour);
        }
        text(gc, words, x + (sign == null ? 2 : 16), y, colour);
    }

    private static final javafx.scene.text.Text RULER = new javafx.scene.text.Text();
    /** What was measured already: a drawing asks for the same words at every frame. */
    private static final Map<Font, Map<String, Double>> WIDTHS = new HashMap<>();
    private static final int KEPT = 4000;

    /** How wide these words are drawn in this type, measured rather than estimated. */
    public static double width(String words, Font font) {
        if (words == null || words.isEmpty()) {
            return 0;
        }
        Font its = Worn.letters(font);
        Map<String, Double> known = WIDTHS.computeIfAbsent(its, key -> new HashMap<>());
        Double wide = known.get(words);
        if (wide == null) {
            RULER.setFont(its);
            RULER.setText(words);
            wide = RULER.getLayoutBounds().getWidth();
            if (known.size() >= KEPT) {
                known.clear();
            }
            known.put(words, wide);
        }
        return wide;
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

    /**
     * A list as long as there is room for, then how many more there are; of a single thing the end of its path, or as many of its words
     * as fit. Never half a word when it can be helped.
     */
    public static String whole(String said, Font font, double room) {
        if (said == null || width(said, font) <= room) {
            return said == null ? "" : said;
        }
        String[] all = said.split(", ");
        for (int many = all.length - 1; many > 0; many--) {
            String its = String.join(", ", java.util.Arrays.copyOf(all, many)) + "  +" + (all.length - many);
            if (width(its, font) <= room) {
                return its;
            }
        }
        String more = all.length > 1 ? "  +" + (all.length - 1) : "";
        double left = room - width(more, font);
        String one = all[0];
        if (one.matches("[.~…]{0,2}/\\S+")) {
            while (one.indexOf('/', 1) > 0 && width("…" + one, font) > left) {
                one = one.substring(one.indexOf('/', 1));
            }
            return fit("…" + one, font, left) + more;
        }
        int end = one.lastIndexOf(' ');
        while (end > 0 && width(one.substring(0, end) + " …", font) > left) {
            end = one.lastIndexOf(' ', end - 1);
        }
        return (end > 0 ? one.substring(0, end) + " …" : fit(one, font, left)) + more;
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
