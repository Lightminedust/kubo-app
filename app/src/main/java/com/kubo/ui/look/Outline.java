package com.kubo.ui.look;

import java.util.Arrays;

/** A line of many pieces as points, its curves cut into short straight ones, in the units of the canvas. */
final class Outline {

    double[] xs = new double[128];
    double[] ys = new double[128];
    /** How many points there are, and where each of its parts begins. */
    int points;
    int[] starts = new int[8];
    boolean[] closed = new boolean[8];
    int parts;

    void clear() {
        points = 0;
        parts = 0;
    }

    void move(double x, double y) {
        if (parts == starts.length) {
            starts = Arrays.copyOf(starts, parts * 2);
            closed = Arrays.copyOf(closed, parts * 2);
        }
        starts[parts] = points;
        closed[parts++] = false;
        add(x, y);
    }

    void line(double x, double y) {
        if (parts == 0) {
            move(x, y);
        } else {
            add(x, y);
        }
    }

    private void add(double x, double y) {
        if (points == xs.length) {
            xs = Arrays.copyOf(xs, points * 2);
            ys = Arrays.copyOf(ys, points * 2);
        }
        xs[points] = x;
        ys[points++] = y;
    }

    void quad(double cx, double cy, double x, double y) {
        double fromX = xs[points - 1];
        double fromY = ys[points - 1];
        for (int i = 1; i <= 8; i++) {
            double k = i / 8.0;
            double u = 1 - k;
            add(u * u * fromX + 2 * u * k * cx + k * k * x, u * u * fromY + 2 * u * k * cy + k * k * y);
        }
    }

    void cubic(double ax, double ay, double bx, double by, double x, double y) {
        double fromX = xs[points - 1];
        double fromY = ys[points - 1];
        for (int i = 1; i <= 14; i++) {
            double k = i / 14.0;
            double u = 1 - k;
            add(u * u * u * fromX + 3 * u * u * k * ax + 3 * u * k * k * bx + k * k * k * x, u * u * u * fromY + 3 * u * u * k * ay + 3 * u * k * k * by + k * k * k * y);
        }
    }

    void close() {
        if (parts > 0) {
            closed[parts - 1] = true;
        }
    }

    int end(int part) {
        return part + 1 < parts ? starts[part + 1] : points;
    }

    /** The points of a round, as far around it as that, in degrees and against the clock. */
    static double[][] round(double x, double y, double rx, double ry, double start, double length) {
        int steps = Math.max(4, (int) Math.ceil(Math.abs(length) / 360 * Math.max(16, Math.min(72, (rx + ry) * 1.6))));
        double[][] all = new double[2][steps + 1];
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(start + length * i / steps);
            all[0][i] = x + rx * Math.cos(angle);
            all[1][i] = y - ry * Math.sin(angle);
        }
        return all;
    }

    interface Row {
        /** What is inside at this row, from one place to the other. */
        void at(int row, double from, double to);
    }

    /** What is inside of it, row after row, each as tall as that. */
    void rows(double tall, Row taker) {
        double top = Double.MAX_VALUE;
        double foot = -Double.MAX_VALUE;
        for (int i = 0; i < points; i++) {
            top = Math.min(top, ys[i]);
            foot = Math.max(foot, ys[i]);
        }
        double[] cuts = new double[16];
        int[] ways = new int[16];
        for (int row = (int) Math.floor(top / tall); row * tall < foot; row++) {
            double y = (row + 0.5) * tall;
            int many = 0;
            for (int part = 0; part < parts; part++) {
                int end = end(part);
                for (int i = starts[part]; i < end; i++) {
                    int next = i + 1 < end ? i + 1 : starts[part];
                    double a = ys[i];
                    double b = ys[next];
                    if (a <= y == b <= y) {
                        continue;
                    }
                    if (many == cuts.length) {
                        cuts = Arrays.copyOf(cuts, many * 2);
                        ways = Arrays.copyOf(ways, many * 2);
                    }
                    double x = xs[i] + (xs[next] - xs[i]) * (y - a) / (b - a);
                    int at = many++;
                    while (at > 0 && cuts[at - 1] > x) {
                        cuts[at] = cuts[at - 1];
                        ways[at] = ways[at - 1];
                        at--;
                    }
                    cuts[at] = x;
                    ways[at] = a < b ? 1 : -1;
                }
            }
            int in = 0;
            for (int i = 0; i + 1 < many; i++) {
                in += ways[i];
                if (in != 0) {
                    taker.at(row, cuts[i], cuts[i + 1]);
                }
            }
        }
    }
}
