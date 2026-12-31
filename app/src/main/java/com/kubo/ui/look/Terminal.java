package com.kubo.ui.look;

import com.kubo.ui.Flow;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/** As a terminal draws: thin sharp lines, square corners, square marks. */
final class Terminal extends Hand {

    /** On the middle of a dot of the screen, where a thin line is sharp. */
    private static double sharp(double at) {
        return Math.floor(at + 0.001) + 0.5;
    }

    private static void set(Ink ink, double width) {
        GraphicsContext gc = ink.gc;
        gc.setStroke(ink.colour);
        gc.setLineWidth(width);
        gc.setLineJoin(StrokeLineJoin.MITER);
        gc.setLineCap(StrokeLineCap.SQUARE);
        if (ink.dashed) {
            gc.setLineDashes(2, 4);
        } else {
            gc.setLineDashes();
        }
    }

    @Override
    void line(Ink ink, double[] xs, double[] ys, int from, int to, boolean closed) {
        if (ink.glow() || to - from < 2) {
            return;
        }
        int many = to - from + (closed ? 1 : 0);
        double[] ax = new double[many];
        double[] ay = new double[many];
        for (int i = 0; i < many; i++) {
            int at = from + i % (to - from);
            ax[i] = xs[at];
            ay[i] = ys[at];
        }
        if (!ink.fine) {
            // Only what is straight across or straight down: a curve stays where it is.
            boolean[] flat = new boolean[many];
            boolean[] steep = new boolean[many];
            for (int i = 1; i < many; i++) {
                if (Math.abs(ay[i] - ay[i - 1]) < 0.01) {
                    flat[i] = flat[i - 1] = true;
                }
                if (Math.abs(ax[i] - ax[i - 1]) < 0.01) {
                    steep[i] = steep[i - 1] = true;
                }
            }
            for (int i = 0; i < many; i++) {
                ay[i] = flat[i] ? sharp(ay[i]) : ay[i];
                ax[i] = steep[i] ? sharp(ax[i]) : ax[i];
            }
        }
        set(ink, ink.fine ? ink.width : ink.width > 2.6 ? 2 : 1);
        ink.gc.strokePolyline(ax, ay, many);
    }

    @Override
    void box(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        set(ink, ink.width >= 1.5 && !ink.fine ? 2 : ink.fine ? ink.width : 1);
        double left = ink.fine ? x : sharp(x);
        double top = ink.fine ? y : sharp(y);
        ink.gc.strokeRect(left, top, ink.fine ? wide : Math.round(x + wide - left), ink.fine ? tall : Math.round(y + tall - top));
    }

    @Override
    void ring(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        if (ink.fine || Math.max(wide, tall) > 16) {
            set(ink, ink.width);
            ink.gc.strokeOval(x, y, wide, tall);
            return;
        }
        // A square takes as much room as the round it stands for.
        double side = Math.max(4, Math.round(wide * 0.86));
        set(ink, 1);
        ink.gc.strokeRect(sharp(x + (wide - side) / 2 + 0.3), sharp(y + (tall - side) / 2 + 0.3), side, side);
    }

    @Override
    void disc(Ink ink, double x, double y, double wide, double tall) {
        if (ink.fine || Math.max(wide, tall) > 16) {
            ink.gc.fillOval(x, y, wide, tall);
            return;
        }
        double side = Math.max(2, Math.round(wide * 0.86));
        ink.gc.fillRect(Math.round(x + (wide - side) / 2), Math.round(y + (tall - side) / 2), side, side);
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

    @Override
    void pulse(Ink ink, Flow.Along line, double head, Color colour) {
        double from = Math.max(0, head - 10);
        double to = Math.min(line.length(), head);
        if (to - from < 1) {
            return;
        }
        ink.colour = colour.interpolate(Color.WHITE, 0.35);
        ink.dashed = false;
        int pieces = Math.max(1, (int) ((to - from) / 3));
        double[] xs = new double[pieces + 1];
        double[] ys = new double[pieces + 1];
        for (int i = 0; i <= pieces; i++) {
            double[] at = line.at(from + (to - from) * i / pieces);
            xs[i] = sharp(at[0]);
            ys[i] = sharp(at[1]);
        }
        // As much on either side of the line it runs along.
        set(ink, 3);
        ink.gc.setLineCap(StrokeLineCap.BUTT);
        ink.gc.strokePolyline(xs, ys, xs.length);
    }
}
