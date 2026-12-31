package com.kubo.ui.look;

import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/** A town at night, whose windows go on and off, under the logo on the roof of its tallest house. */
final class CityDrop extends Dotted {

    private static final int WARM = argb(Color.web("#ffcf7d"));
    private static final int DIM = argb(Color.web("#b98a4e"));
    private static final int RED = argb(Color.web("#ff5a5a"));

    /** One window: where it is, and how large. */
    private record Pane(int x, int y, int wide, int tall, int seed, boolean near) {
    }

    private float[] base = new float[0];
    private final List<Pane> panes = new ArrayList<>();
    private final List<int[]> masts = new ArrayList<>();
    private double size;
    private double left;
    private int roof;
    private int white;

    @Override
    Color[] colours(Color ink) {
        Color night = Color.web("#080913").interpolate(ink, 0.03);
        return new Color[]{night, night.interpolate(ink, 0.24), night.interpolate(ink, 0.50), ink.interpolate(Color.WHITE, 0.05), ink.interpolate(Color.WHITE, 0.72)};
    }

    @Override
    double pale() {
        return 0.22;
    }

    /** On the front of the house the logo stands on. */
    @Override
    public Voice voice(Ground ground) {
        double wide = Math.max(Math.min(ground.wide() * 0.62, ground.tall() * 0.60) + 6, Math.min(ground.wide() - 12, 246));
        return Voice.of(Voice.Kind.PANEL, Math.round(ground.cx() - wide / 2), Math.round(ground.y() + ground.tall() * 0.60 + 15), Math.round(wide), ground.tall() * 0.36);
    }

    @Override
    void prepare(Ground ground) {
        base = new float[wide * tall];
        panes.clear();
        masts.clear();
        white = argb(Color.web("#f7f8ff"));
        double moonX = cx() - w * 0.27;
        double moonY = y + h * 0.17;
        double moonR = Math.min(w, h) * 0.085;
        int foot = tall;
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                double tone = 0.04 + 2.0 * Math.pow(j / (double) tall, 1.5) + 0.35 * (Light.clouds(i * 0.02, j * 0.07 + 5) - 0.5) * (j / (double) tall);
                double away = Math.hypot(i + 0.5 - moonX, j + 0.5 - moonY);
                tone += 1.1 * Math.exp(-away / (moonR * 1.5));
                if (away < moonR && !far) {
                    tone = Math.hypot(i + 0.5 - moonX - moonR * 0.45, j + 0.5 - moonY + moonR * 0.25) < moonR * 0.92 ? 1.2 : 4;
                }
                base[j * wide + i] = (float) tone;
            }
        }
        double unit = h / 160;
        row(foot, 1.25, 9 * unit, 20 * unit, 0.42 * h, 0.72 * h, 3, 0);
        row(foot, 0.62, 14 * unit, 30 * unit, 0.24 * h, 0.52 * h, 5, 1);
        // The house the logo stands on.
        double houseWide = Math.min(w * 0.62, h * 0.60);
        roof = (int) Math.round(y + h * 0.60);
        house((int) (cx() - houseWide / 2), roof, (int) houseWide, foot, 0.10, 77, 2);
        row(foot, 0.0, 24 * unit, 46 * unit, 0.10 * h, 0.26 * h, 9, 2);
        size = houseWide * 0.80 / (Mark.WIDE / Mark.TALL);
        left = Math.round(cx() - size * Mark.WIDE / Mark.TALL / 2);
        for (double at : new double[]{0.08, 0.36, 0.66, 0.93}) {
            int px = (int) (left + at * size * Mark.WIDE / Mark.TALL);
            for (int j = roof - 5; j < roof; j++) {
                set(px, j, 0.1);
            }
        }
        for (int i = (int) left - 2; i < left + size * Mark.WIDE / Mark.TALL + 2; i++) {
            set(i, roof - 5, 0.1);
        }
    }

    private void set(int i, int j, double tone) {
        if (i >= 0 && j >= 0 && i < wide && j < tall) {
            base[j * wide + i] = (float) tone;
        }
    }

    private void row(int foot, double tone, double thin, double large, double low, double high, int seed, int depth) {
        double at = -Light.any(seed) * large;
        for (int i = 0; at < wide; i++) {
            double its = thin + (large - thin) * Light.any(seed * 100 + i * 3);
            double tallIts = low + (high - low) * Math.pow(Light.any(seed * 100 + i * 3 + 1), 1.4);
            // Lower in the middle, where the logo is seen against the sky.
            double away = Math.abs(at + its / 2 - cx()) / (w * 0.5);
            tallIts *= depth == 2 ? 1 : 0.62 + 0.38 * Math.min(1, away);
            house((int) at, (int) (foot - (tall - y - h) * 0.55 - tallIts), (int) its, foot, tone, seed * 1000 + i, depth);
            at += its + (depth == 0 ? 0 : 1);
        }
    }

    private void house(int from, int top, int its, int foot, double tone, int seed, int depth) {
        // Those that were behind it are hidden.
        panes.removeIf(one -> one.x() + one.wide() > from && one.x() < from + its && one.y() + one.tall() > top);
        masts.removeIf(one -> one[0] >= from && one[0] < from + its && one[1] > top);
        for (int j = Math.max(0, top); j < foot; j++) {
            for (int i = Math.max(0, from); i < Math.min(wide, from + its); i++) {
                double edge = depth > 0 && (j == top || i == from) ? 0.5 : 0;
                base[j * wide + i] = (float) (tone + edge);
            }
        }
        if (Light.any(seed * 3 + 1) > 0.6 && its > 8 && seed != 77) {
            int mast = from + (int) (its * (0.25 + 0.5 * Light.any(seed * 3 + 2)));
            int high = 4 + (int) (Light.any(seed * 3 + 5) * 9);
            for (int j = top - high; j < top; j++) {
                set(mast, j, tone);
            }
            masts.add(new int[]{mast, top - high, seed});
        }
        int wideIts = depth == 0 ? 1 : 2;
        int stepX = depth == 0 ? 3 : 5;
        int stepY = depth == 0 ? 4 : depth == 1 ? 5 : 6;
        int tallPane = depth == 0 ? 1 : depth == 1 ? 2 : 3;
        int margin = (its - 2) % stepX / 2 + 2;
        for (int j = top + 4; j < foot - 2; j += stepY) {
            for (int i = from + margin; i + wideIts <= from + its - 1; i += stepX) {
                panes.add(new Pane(i, j, wideIts, tallPane, seed * 131 + i * 17 + j * 29, depth > 0));
            }
        }
    }

    @Override
    public double pace() {
        return 6;
    }

    @Override
    void paint(double time) {
        System.arraycopy(base, 0, tones, 0, base.length);
        java.util.Arrays.fill(over, 0);
        for (int i = 0; i < 110; i++) {
            int sx = (int) (Light.any(i * 7 + 1) * wide);
            int sy = (int) (Light.any(i * 7 + 2) * tall * 0.55);
            if (base[sy * wide + sx] < 1.0 && base[sy * wide + sx] > 0) {
                tone(sx, sy, Math.max(tones[sy * wide + sx], 1 + Math.round(2.6 * Light.any(i * 7 + 3) * (i % 4 == 0 ? 0.6 + 0.4 * Math.sin(time * 1.1 + i) : 1))));
            }
        }
        for (Pane one : panes) {
            // Each has its own hours, some of them long.
            double span = 14 + 50 * Light.any(one.seed() + 3);
            int hour = (int) (time / span + Light.any(one.seed() + 5));
            double lit = Light.any(one.seed() * 7 + hour * 911);
            if (lit > 0.42) {
                continue;
            }
            int colour = one.near() ? lit < 0.30 ? WARM : DIM : DIM;
            for (int j = 0; j < one.tall(); j++) {
                for (int i = 0; i < one.wide(); i++) {
                    put(one.x() + i, one.y() + j, colour);
                }
            }
        }
        for (int[] mast : masts) {
            if ((time * 0.6 + Light.any(mast[2])) % 1 < 0.45) {
                put(mast[0], mast[1], RED);
            }
        }
        mark(left, roof - 6, size, white, Light.blink(time) > 0.5 ? cursor : 0);
    }
}
