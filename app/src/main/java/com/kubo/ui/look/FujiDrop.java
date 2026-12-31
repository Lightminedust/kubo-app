package com.kubo.ui.look;

import javafx.scene.paint.Color;

/** A mountain in front of the sun that sets, over the water, and the logo that stands in it. */
final class FujiDrop extends Dotted {

    private static final int PETALS = 34;
    private static final int CLOUDS = 9;
    /** Stands for the cursor of the logo, whatever its colour is now. */
    private static final int CURSOR = 1;

    private float[] base = new float[0];
    private int[] marked = new int[0];
    private int shore;
    private double sunX;
    private double sunY;
    private double sunR;
    private int petal;
    private int white;

    @Override
    Color[] colours(Color ink) {
        Color night = Color.web("#0b0a14").interpolate(ink, 0.05);
        return new Color[]{night, night.interpolate(ink, 0.26), night.interpolate(ink, 0.58), ink, ink.interpolate(Color.web("#fff4e6"), 0.62), Color.web("#fffaf2")};
    }

    @Override
    double pale() {
        return 0.12;
    }

    /** In a box over the water, as in the games of that time. */
    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.DIALOG, Math.round(ground.x() + 9), ground.y(), Math.round(ground.wide() - 18), ground.tall() + 6);
    }

    @Override
    void prepare(Ground ground) {
        base = new float[wide * tall];
        marked = new int[wide * tall];
        petal = argb(ground.ink().interpolate(Color.WHITE, 0.72));
        white = argb(Color.web("#fffaf2"));
        // While the window opens, what stands in it still goes on under its foot.
        shore = Math.clamp(Math.round(y + h * 0.80), 0, tall);
        sunX = cx() + w * 0.10;
        sunY = y + h * 0.36;
        sunR = Math.min(w * 0.27, h * 0.30);
        double peak = y + h * 0.27;
        double high = shore - peak;
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                double tone;
                if (j < shore) {
                    double down = j / (double) shore;
                    tone = 0.05 + 2.0 * Math.pow(down, 1.7);
                    double away = Math.hypot(i + 0.5 - sunX, j + 0.5 - sunY);
                    if (away < sunR && !far) {
                        tone = 4.15 - 1.1 * (j - sunY + sunR) / (2 * sunR);
                    } else {
                        tone += away < sunR ? 0.9 + 1.2 * (1 - away / sunR) : 0.9 * Math.exp(-(away - sunR) / (sunR * 0.55));
                    }
                    double mount = mountain(i, j, peak, high);
                    if (mount >= 0) {
                        tone = mount;
                    }
                    // Low hills on the other shore.
                    double hills = shore - high * (0.05 + 0.10 * Light.noise(i * 0.022 + 40, 1.5));
                    if (j > hills) {
                        tone = 0.22;
                    }
                } else {
                    tone = 0;
                }
                base[j * wide + i] = (float) tone;
            }
        }
        double size = Math.min(h * 0.27, w * 0.40 / (Mark.WIDE / Mark.TALL));
        double left = cx() - size * Mark.WIDE / Mark.TALL / 2;
        System.arraycopy(over, 0, marked, 0, over.length);
        mark(left, shore + 1, size, white, CURSOR);
        System.arraycopy(over, 0, marked, 0, over.length);
    }

    /** The tone of the mountain there; less than nothing beside it. */
    private double mountain(int i, int j, double peak, double high) {
        double away = i + 0.5 - (cx() - w * 0.02);
        double d = Math.max(0, Math.abs(away) - w * 0.030);
        // Steep near the top, flat at the foot, which it reaches far from there.
        double foot = slope(w * 0.95);
        double top = peak + high * (1 - (slope(d) - foot) / (1 - foot)) + 0.8 * Light.noise(i * 0.4, 2);
        if (j + 0.5 < top) {
            return -1;
        }
        double down = (j - peak) / high;
        // One side of it is lit, and the ridge between both wanders on the way down; snow runs down in tongues.
        boolean lit = away < w * 0.012 + 5 * (Light.noise(j * 0.13, 3) - 0.35) + down * w * 0.05;
        double tongues = 0.25 + 0.20 * Math.abs(((away / (w * 0.052)) % 1 + 1) % 1 - 0.5) * 2 + 0.07 * Light.noise(away * 0.35, 8);
        if (down < tongues) {
            return lit ? 5 : 3.5 - 1.1 * down;
        }
        return lit ? 1.28 - 0.25 * down : 0.62 - 0.2 * down;
    }

    private double slope(double away) {
        return 1 / (1 + Math.pow(away / (w * 0.30), 1.32));
    }

    @Override
    public double pace() {
        return 8;
    }

    @Override
    void paint(double time) {
        System.arraycopy(base, 0, tones, 0, base.length);
        for (int i = 0; i < marked.length; i++) {
            over[i] = marked[i] == CURSOR ? cursor : marked[i];
        }
        water(time);
        for (int i = 0; i < CLOUDS; i++) {
            cloud(i, time);
        }
        for (int i = 0; i < PETALS; i++) {
            double fast = 3 + 5 * Light.any(i * 9 + 1);
            double at = (Light.any(i * 9 + 2) + time * fast / tall) % 1;
            int px = (int) Math.round(((Light.any(i * 9 + 3) * wide - at * tall * 0.55 + 6 * Math.sin(time * 0.8 + i)) % wide + wide) % wide);
            int py = (int) Math.round(at * tall);
            boolean flat = Math.sin(time * 1.6 + i * 2) > 0;
            put(px, py, petal);
            put(flat ? px + 1 : px, flat ? py : py + 1, petal);
        }
    }

    private void water(double time) {
        for (int j = shore; j < tall; j++) {
            double down = (j - shore) / (double) Math.max(1, tall - shore);
            // What stands over the water, upside down and torn by the waves.
            int mirror = shore - 1 - (int) ((j - shore) * 1.25);
            double shift = 1.6 * Math.sin(j * 0.9 + time * 1.1) + 1.1 * Math.sin(j * 0.37 - time * 0.7);
            for (int i = 0; i < wide; i++) {
                int from = (int) Math.max(0, Math.min(wide - 1, i + Math.round(shift * (0.5 + 2 * down))));
                double seen = mirror >= 0 ? base[mirror * wide + from] : 0.05;
                double wave = Light.noise(i * 0.075 + time * 0.10, j * 0.85 - time * 0.45);
                double tone = seen * 0.42 * (1 - 0.5 * down) + 0.12;
                double glint = Math.exp(-Math.pow((i - sunX) / (sunR * (0.55 + 0.7 * down)), 2));
                if (wave > 0.80 - 0.34 * glint) {
                    tone += 0.5 + 2.6 * glint;
                }
                int at = j * wide + i;
                tones[at] = (float) tone;
                int one = mirror >= 0 ? marked[mirror * wide + from] : 0;
                if (one != 0) {
                    tones[at] = (float) (wave > 0.62 ? 1.0 : one == white ? 3.2 : 2.6);
                }
            }
        }
    }

    /** Flat under, in a few long strokes, as they are on old prints. */
    private void cloud(int which, double time) {
        double length = w * (0.18 + 0.26 * Light.any(which * 17 + 1));
        double span = wide + 2 * length;
        double at = (Light.any(which * 17 + 2) * span + time * (0.7 + 0.9 * Light.any(which * 17 + 3))) % span - length;
        int foot = (int) (y + h * (0.10 + 0.56 * (which + 0.5 * Light.any(which * 17 + 4)) / CLOUDS));
        for (int row = 0; row < 4; row++) {
            double from = at + length * (row == 0 ? 0 : 0.10 * row + 0.12 * Light.any(which * 17 + 5 + row));
            double to = at + length * (row == 0 ? 0.86 : 1 - 0.13 * row - 0.16 * Light.any(which * 17 + 9 + row));
            int thick = row == 1 ? 2 : 1;
            for (int k = 0; k < thick; k++) {
                int j = foot - row * 2 - k + (row > 1 ? -1 : 0);
                for (int i = (int) from; i < to; i++) {
                    if (i >= 0 && i < wide && j >= 0 && j < shore) {
                        tones[j * wide + i] = Math.max(tones[j * wide + i], row == 0 ? 2.6f : 3.6f);
                    }
                }
            }
        }
    }
}
