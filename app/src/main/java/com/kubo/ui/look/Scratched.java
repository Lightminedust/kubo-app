package com.kubo.ui.look;

import com.kubo.ui.Flow;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * As someone draws who scratches into a wall: never quite straight, a little longer than it had to be, and twice where it matters. What is
 * drawn again is scratched the same way, wherever it stands.
 */
final class Scratched extends Hand {

    /** From one bend of a line to the next. */
    private static final double BEND = 26;
    private static final double STEP = 6;
    /** Of what runs along a line. */
    private static final int PIECES = 7;
    private static final double PIECE = 3.2;

    /**
     * The points of a line from one place to the other.
     *
     * @param much how far it leaves its way at most
     * @param over how far it goes on beyond its two ends at most
     */
    static double[][] line(double x1, double y1, double x2, double y2, double much, double over, int seed) {
        double length = Math.hypot(x2 - x1, y2 - y1);
        double ux = length < 0.01 ? 1 : (x2 - x1) / length;
        double uy = length < 0.01 ? 0 : (y2 - y1) / length;
        double before = over * (0.35 + 0.65 * Light.any(seed + 1));
        double after = over * (0.35 + 0.65 * Light.any(seed + 2));
        double all = length + before + after;
        int many = Math.max(2, (int) Math.ceil(all / STEP) + 1);
        double[][] points = new double[2][many];
        double small = Math.min(1, length / 60);
        for (int i = 0; i < many; i++) {
            double at = all * i / (many - 1) - before;
            double aside = much * small * 2 * (wave(at / BEND, seed + 11) - 0.5);
            points[0][i] = x1 + ux * at - uy * aside;
            points[1][i] = y1 + uy * at + ux * aside;
        }
        return points;
    }

    /** Something between 0 and 1 that goes softly from one value to the next. */
    static double wave(double at, int seed) {
        int from = (int) Math.floor(at);
        double k = Light.soft(at - from);
        return Light.any(seed + from * 13) * (1 - k) + Light.any(seed + (from + 1) * 13) * k;
    }

    /** The frame of a pane: its four lines cross at the corners, and a second one runs along a part of each. */
    static void frame(Brush gc, double x, double y, double wide, double tall, Color colour, double over) {
        int seed = (int) Math.round(wide) * 31 + (int) Math.round(tall) * 17;
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        double[][] ends = {{x, y, x + wide, y}, {x + wide, y, x + wide, y + tall}, {x + wide, y + tall, x, y + tall}, {x, y + tall, x, y}};
        for (int i = 0; i < 4; i++) {
            double[] one = ends[i];
            double[][] its = line(one[0], one[1], one[2], one[3], 0.9, over, seed + i * 101);
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokePolyline(its[0], its[1], its[0].length);
            double from = 0.05 + 0.30 * Light.any(seed + i * 101 + 5);
            double to = 0.55 + 0.40 * Light.any(seed + i * 101 + 6);
            double dx = one[2] - one[0];
            double dy = one[3] - one[1];
            double aside = 1.8 / Math.max(1, Math.hypot(dx, dy));
            its = line(one[0] + dx * from + dy * aside, one[1] + dy * from - dx * aside, one[0] + dx * to - dy * aside * 0.4, one[1] + dy * to + dx * aside * 0.4, 1.1, 2, seed + i * 101 + 50);
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.45));
            gc.setLineWidth(0.8);
            gc.strokePolyline(its[0], its[1], its[0].length);
        }
        gc.setLineCap(StrokeLineCap.SQUARE);
        gc.setLineJoin(StrokeLineJoin.MITER);
    }

    /**
     * Several turns that do not close.
     *
     * @param from where it begins, and {@code turns} how far it goes, 1 being once around; from its top and clockwise
     */
    static double[][] round(double x, double y, double rx, double ry, double from, double turns, double much, int seed) {
        double length = Math.PI * (rx + ry) * Math.abs(turns);
        int many = Math.max(6, (int) Math.ceil(length / 3));
        double[][] points = new double[2][many + 1];
        for (int i = 0; i <= many; i++) {
            double at = from + turns * i / many;
            double its = 1 + much / Math.max(2, Math.min(rx, ry)) * 2 * (wave(at * 7, seed) - 0.5);
            points[0][i] = x + rx * its * Math.sin(at * 2 * Math.PI);
            points[1][i] = y - ry * its * Math.cos(at * 2 * Math.PI);
        }
        return points;
    }

    // In a window

    private static void set(Ink ink, double width) {
        GraphicsContext gc = ink.gc;
        gc.setStroke(ink.colour);
        gc.setLineWidth(width);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        if (ink.dashed) {
            gc.setLineDashes(3, 5);
        } else {
            gc.setLineDashes();
        }
    }

    private static void stroke(Ink ink, double[][] points) {
        ink.gc.strokePolyline(points[0], points[1], points[0].length);
    }

    /** What it is called stays the same when it moves: only how long it is counts. */
    private static int seed(double dx, double dy) {
        return (int) Math.round(Math.abs(dx) / 3) * 7 + (int) Math.round(Math.abs(dy) / 3) * 13;
    }

    @Override
    void line(Ink ink, double[] xs, double[] ys, int from, int to, boolean closed) {
        if (ink.glow() || to - from < 2) {
            return;
        }
        set(ink, ink.width);
        int many = to - from + (closed ? 1 : 0);
        double longest = 0;
        for (int i = 1; i < many; i++) {
            int a = from + i - 1;
            int b = from + i % (to - from);
            longest = Math.max(longest, Math.hypot(xs[b] - xs[a], ys[b] - ys[a]));
        }
        if (ink.fine || longest < 14) {
            // A small sign, or a curve made of many pieces: it is drawn as it is.
            double[] ax = new double[many];
            double[] ay = new double[many];
            for (int i = 0; i < many; i++) {
                ax[i] = xs[from + i % (to - from)];
                ay[i] = ys[from + i % (to - from)];
            }
            ink.gc.strokePolyline(ax, ay, many);
            return;
        }
        for (int i = 1; i < many; i++) {
            int a = from + i - 1;
            int b = from + i % (to - from);
            stroke(ink, line(xs[a], ys[a], xs[b], ys[b], 0.8, many == 2 ? 0 : 1.5, seed(xs[b] - xs[a], ys[b] - ys[a])));
        }
    }

    @Override
    void box(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        set(ink, ink.width);
        if (ink.fine || Math.min(wide, tall) < 9) {
            ink.gc.strokeRect(x, y, wide, tall);
            return;
        }
        int seed = seed(wide, tall);
        double over = Math.min(4.5, Math.min(wide, tall) * 0.14);
        stroke(ink, line(x, y, x + wide, y, 0.8, over, seed));
        stroke(ink, line(x + wide, y, x + wide, y + tall, 0.8, over, seed + 101));
        stroke(ink, line(x + wide, y + tall, x, y + tall, 0.8, over, seed + 202));
        stroke(ink, line(x, y + tall, x, y, 0.8, over, seed + 303));
    }

    @Override
    void ring(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        set(ink, ink.width);
        if (ink.fine || Math.min(wide, tall) < 9) {
            ink.gc.strokeOval(x, y, wide, tall);
            return;
        }
        int seed = seed(wide, tall);
        stroke(ink, round(x + wide / 2, y + tall / 2, wide / 2, tall / 2, Light.any(seed), 1.08, 1, seed));
    }

    @Override
    void disc(Ink ink, double x, double y, double wide, double tall) {
        ink.gc.fillOval(x, y, wide, tall);
    }

    @Override
    void shape(Ink ink, Outline outline) {
        GraphicsContext gc = ink.gc;
        gc.beginPath();
        for (int part = 0; part < outline.parts; part++) {
            gc.moveTo(outline.xs[outline.starts[part]], outline.ys[outline.starts[part]]);
            for (int i = outline.starts[part] + 1; i < outline.end(part); i++) {
                gc.lineTo(outline.xs[i], outline.ys[i]);
            }
            gc.closePath();
        }
        gc.fill();
    }

    /** Something runs down it, thick at its head. */
    @Override
    void pulse(Ink ink, Flow.Along line, double head, Color colour) {
        GraphicsContext gc = ink.gc;
        gc.setLineDashes();
        gc.setLineCap(StrokeLineCap.ROUND);
        double[] before = null;
        for (int i = 0; i <= PIECES; i++) {
            double at = head - i * PIECE;
            double[] now = at < 0 || at > line.length() ? null : line.at(at);
            if (before != null && now != null) {
                double much = 1 - (i - 0.5) / PIECES;
                gc.setStroke(colour.deriveColor(0, 1, 1, 0.15 + 0.85 * much));
                gc.setLineWidth(0.8 + 2 * much * much);
                gc.strokeLine(before[0], before[1], now[0], now[1]);
            }
            before = now;
        }
    }
}
