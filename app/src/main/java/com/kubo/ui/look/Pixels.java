package com.kubo.ui.look;

import com.kubo.ui.Flow;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.Arrays;

/** In square dots, all on one grid. Those of a small sign are as fine as those of the letters. */
final class Pixels extends Hand {

    static final double DOT = 2;

    private int[] is = new int[256];
    private int[] js = new int[256];
    private int count;

    private static double dot(Ink ink) {
        return ink.fine ? 1 : DOT;
    }

    private void add(int i, int j) {
        if (count > 0 && is[count - 1] == i && js[count - 1] == j) {
            return;
        }
        // Two dots that touch by a corner need none between them.
        if (count > 1 && Math.abs(i - is[count - 2]) == 1 && Math.abs(j - js[count - 2]) == 1) {
            count--;
        }
        if (count == is.length) {
            is = Arrays.copyOf(is, count * 2);
            js = Arrays.copyOf(js, count * 2);
        }
        is[count] = i;
        js[count++] = j;
    }

    private void way(int i, int j) {
        if (count == 0) {
            add(i, j);
            return;
        }
        int a = is[count - 1];
        int b = js[count - 1];
        int wide = Math.abs(i - a);
        int tall = -Math.abs(j - b);
        int right = a < i ? 1 : -1;
        int down = b < j ? 1 : -1;
        int off = wide + tall;
        while (a != i || b != j) {
            int twice = 2 * off;
            if (twice >= tall) {
                off += tall;
                a += right;
            }
            if (twice <= wide) {
                off += wide;
                b += down;
            }
            add(a, b);
        }
    }

    @Override
    void line(Ink ink, double[] xs, double[] ys, int from, int to, boolean closed) {
        if (ink.glow() || to - from < 1) {
            return;
        }
        double d = dot(ink);
        count = 0;
        for (int i = from; i < to; i++) {
            way((int) Math.floor(xs[i] / d + 0.001), (int) Math.floor(ys[i] / d + 0.001));
        }
        if (closed) {
            way((int) Math.floor(xs[from] / d + 0.001), (int) Math.floor(ys[from] / d + 0.001));
        }
        runs(ink, d);
    }

    /** Dots that follow each other in a row or in a column are drawn at once. */
    private void runs(Ink ink, double d) {
        GraphicsContext gc = ink.gc;
        gc.setFill(ink.colour);
        double thick = ink.width > 2.6 && !ink.fine ? 2 * d : d;
        int at = 0;
        while (at < count) {
            if (ink.dashed && at / 2 % 2 == 1) {
                at++;
                continue;
            }
            int end = at;
            while (end + 1 < count && !(ink.dashed && (end + 1) / 2 % 2 == 1) && js[end + 1] == js[at] && (end == at || is[end + 1] - is[end] == is[end] - is[end - 1])) {
                end++;
            }
            if (end == at) {
                while (end + 1 < count && !(ink.dashed && (end + 1) / 2 % 2 == 1) && is[end + 1] == is[at]
                        && (end == at || js[end + 1] - js[end] == js[end] - js[end - 1])) {
                    end++;
                }
            }
            int left = Math.min(is[at], is[end]);
            int top = Math.min(js[at], js[end]);
            gc.fillRect(left * d, top * d, Math.abs(is[end] - is[at]) * d + thick, Math.abs(js[end] - js[at]) * d + thick);
            at = end + 1;
        }
    }

    /** The nearest line of the grid. */
    private static int near(double at, double d) {
        return (int) Math.floor(at / d + 0.45);
    }

    @Override
    void box(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        double d = dot(ink);
        double half = Math.min(ink.width, 1.2) / 2;
        int left = near(x - half, d);
        int top = near(y - half, d);
        int right = Math.max(left + 2, near(x + wide + half, d));
        int foot = Math.max(top + 2, near(y + tall + half, d));
        count = 0;
        GraphicsContext gc = ink.gc;
        gc.setFill(ink.colour);
        // A box to tick is as wide as it is high, and too small to lose its corners.
        if (!ink.dashed && Math.abs(wide - tall) < 0.01 && wide < 7 * d) {
            int side = right - left;
            gc.fillRect(left * d, top * d, side * d, d);
            gc.fillRect(left * d, (top + side - 1) * d, side * d, d);
            gc.fillRect(left * d, (top + 1) * d, d, (side - 2) * d);
            gc.fillRect((right - 1) * d, (top + 1) * d, d, (side - 2) * d);
            return;
        }
        // Without the dot of each corner.
        if (ink.dashed) {
            way(left, top);
            way(right - 1, top);
            way(right - 1, foot - 1);
            way(left, foot - 1);
            way(left, top);
            runs(ink, d);
            return;
        }
        gc.fillRect((left + 1) * d, top * d, (right - left - 2) * d, d);
        gc.fillRect((left + 1) * d, (foot - 1) * d, (right - left - 2) * d, d);
        gc.fillRect(left * d, (top + 1) * d, d, (foot - top - 2) * d);
        gc.fillRect((right - 1) * d, (top + 1) * d, d, (foot - top - 2) * d);
    }

    @Override
    void filled(Ink ink, double x, double y, double wide, double tall) {
        double d = dot(ink);
        int left = near(x, d);
        int top = near(y, d);
        int right = Math.max(left + 1, near(x + wide, d));
        int foot = Math.max(top + 1, near(y + tall, d));
        GraphicsContext gc = ink.gc;
        if (right - left < 4 || foot - top < 4) {
            gc.fillRect(left * d, top * d, (right - left) * d, (foot - top) * d);
            return;
        }
        gc.fillRect(left * d, (top + 1) * d, (right - left) * d, (foot - top - 2) * d);
        gc.fillRect((left + 1) * d, top * d, (right - left - 2) * d, d);
        gc.fillRect((left + 1) * d, (foot - 1) * d, (right - left - 2) * d, d);
    }

    private static boolean in(double i, double j, double wide, double tall) {
        double a = (i + 0.5 - wide / 2) / Math.max(0.5, wide / 2 - 0.15);
        double b = (j + 0.5 - tall / 2) / Math.max(0.5, tall / 2 - 0.15);
        return a * a + b * b <= 1;
    }

    private void round(Ink ink, double x, double y, double wide, double tall, boolean full) {
        double d = dot(ink);
        // Every other dot of a small ring says nothing: it is a whole one, fainter.
        boolean dashed = ink.dashed && wide >= 9 * d;
        if (ink.dashed && !dashed && !full) {
            ink.gc.setFill(ink.colour.deriveColor(0, 1, 1, 0.55));
        }
        int across = (int) Math.max(1, Math.round(wide / d));
        int down = (int) Math.max(1, Math.round(tall / d));
        int left = (int) Math.round((x + wide / 2) / d - across / 2.0);
        int top = (int) Math.round((y + tall / 2) / d - down / 2.0);
        GraphicsContext gc = ink.gc;
        for (int j = 0; j < down; j++) {
            int first = 0;
            while (first < across && !in(first, j, across, down)) {
                first++;
            }
            int last = across - 1 - first;
            if (last < first) {
                continue;
            }
            if (full) {
                gc.fillRect((left + first) * d, (top + j) * d, (last - first + 1) * d, d);
                continue;
            }
            // What has nothing above or under it is the edge.
            int from = -1;
            for (int i = first; i <= last + 1; i++) {
                boolean edge = i <= last && (i == first || i == last || !in(i, j - 1, across, down) || !in(i, j + 1, across, down) || j == 0 || j == down - 1)
                        && !(dashed && (i + j) / 2 % 2 == 1);
                if (edge && from < 0) {
                    from = i;
                } else if (!edge && from >= 0) {
                    gc.fillRect((left + from) * d, (top + j) * d, (i - from) * d, d);
                    from = -1;
                }
            }
        }
    }

    @Override
    void ring(Ink ink, double x, double y, double wide, double tall) {
        if (!ink.glow()) {
            ink.gc.setFill(ink.colour);
            round(ink, x, y, wide, tall, false);
        }
    }

    @Override
    void disc(Ink ink, double x, double y, double wide, double tall) {
        round(ink, x, y, wide, tall, true);
    }

    @Override
    void shape(Ink ink, Outline outline) {
        double d = dot(ink);
        // The head of an arrow: a dot, then two more in each column.
        if (!ink.fine && outline.points == 3 && outline.parts == 1) {
            for (int tip = 0; tip < 3; tip++) {
                int a = (tip + 1) % 3;
                int b = (tip + 2) % 3;
                double tall = Math.abs(outline.ys[a] - outline.ys[b]);
                double wide = Math.abs(outline.xs[a] - outline.xs[b]);
                boolean across = wide < 0.01;
                if ((across || tall < 0.01) && Math.max(wide, tall) < 14) {
                    int columns = (int) Math.max(2, Math.round(Math.max(wide, tall) / 2 / d) + 1);
                    int way = across ? outline.xs[a] < outline.xs[tip] ? -1 : 1 : outline.ys[a] < outline.ys[tip] ? -1 : 1;
                    int i = (int) Math.floor(outline.xs[tip] / d - (across && way < 0 ? 0.5 : 0));
                    int j = (int) Math.floor(outline.ys[tip] / d - (!across && way < 0 ? 0.5 : 0));
                    for (int column = 0; column < columns; column++) {
                        if (across) {
                            ink.gc.fillRect((i + way * column) * d, (j - column) * d, d, (2 * column + 1) * d);
                        } else {
                            ink.gc.fillRect((i - column) * d, (j + way * column) * d, (2 * column + 1) * d, d);
                        }
                    }
                    return;
                }
            }
        }
        outline.rows(d, (row, from, to) -> {
            int first = (int) Math.ceil(from / d - 0.5);
            int last = (int) Math.floor(to / d - 0.5);
            if (last >= first) {
                ink.gc.fillRect(first * d, row * d, (last - first + 1) * d, d);
            }
        });
    }

    @Override
    void pulse(Ink ink, Flow.Along line, double head, Color colour) {
        for (int i = 3; i >= 0; i--) {
            double way = head - i * 3 * DOT;
            if (way < 0 || way > line.length()) {
                continue;
            }
            double[] at = line.at(way);
            ink.gc.setFill(i == 0 ? colour.interpolate(Color.WHITE, 0.75) : colour.deriveColor(0, 1, 1, i == 1 ? 1 : i == 2 ? 0.7 : 0.4));
            double left = Math.floor(at[0] / DOT + 0.001) * DOT;
            double top = Math.floor(at[1] / DOT + 0.001) * DOT;
            if (i == 0) {
                ink.gc.fillRect(left - DOT, top - DOT, 3 * DOT, 3 * DOT);
            } else {
                ink.gc.fillRect(left, top, DOT, DOT);
            }
        }
    }
}
