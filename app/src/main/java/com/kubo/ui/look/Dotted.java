package com.kubo.ui.look;

import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

/** A picture made of large square dots of a few colours, the ones between them mixed as the first screens did. */
abstract class Dotted implements Backdrop {

    private static final double DOT = 3;
    /** The order in which the dots of a square of eight light up as a tone rises. */
    private static final float[] ORDER = order();

    /** How many dots it has, and where the free part of it is, in dots. */
    protected int wide;
    protected int tall;
    protected double x;
    protected double y;
    protected double w;
    protected double h;
    /** The tone of each dot, from 0 to the last colour of {@link #colours}; and those that are of a colour of their own. */
    protected float[] tones = new float[0];
    protected int[] over = new int[0];
    private int[] dots = new int[0];
    private int[] ramp = new int[0];
    private WritableImage image;
    private Ground fitted;
    private double dot;
    /** The colour of the cursor of the logo now. */
    protected int cursor;
    /** Whether it is behind the panes of a screen. Cut by them, a letter would be a bar and a moon a stain: there are none then. */
    protected boolean far;

    private static float[] order() {
        float[] all = new float[64];
        for (int i = 0; i < 64; i++) {
            int a = i % 8;
            int b = i / 8;
            int c = a ^ b;
            int at = (c & 1) << 5 | (b & 1) << 4 | (c & 2) << 2 | (b & 2) << 1 | (c & 4) >> 1 | (b & 4) >> 2;
            all[i] = (at + 0.5f) / 64;
        }
        return all;
    }

    /** From the darkest to the lightest. */
    abstract Color[] colours(Color ink);

    /** How much lighter than the colour of the theme the cursor of the logo is. */
    abstract double pale();

    /** Works out what stays the same from one picture to the next. */
    abstract void prepare(Ground ground);

    /** Fills {@link #tones} and {@link #over}. */
    abstract void paint(double time);

    static int argb(Color colour) {
        return 0xff000000 | (int) Math.round(colour.getRed() * 255) << 16 | (int) Math.round(colour.getGreen() * 255) << 8 | (int) Math.round(colour.getBlue() * 255);
    }

    double cx() {
        return x + w / 2;
    }

    private void fit(Ground ground) {
        if (ground.equals(fitted)) {
            return;
        }
        fitted = ground;
        // A whole number of the dots of the screen, or some would be wider than others.
        double size = ground.w() > 2400 ? DOT + 1 : DOT;
        dot = ground.small() ? size : Math.max(1, Math.round(size * ground.scale())) / ground.scale();
        wide = (int) Math.ceil(ground.w() / dot);
        tall = (int) Math.ceil(ground.h() / dot);
        x = ground.x() / dot;
        y = ground.y() / dot;
        w = ground.wide() / dot;
        h = ground.tall() / dot;
        tones = new float[wide * tall];
        over = new int[wide * tall];
        dots = new int[wide * tall];
        image = new WritableImage(wide, tall);
        Color[] all = colours(ground.ink());
        ramp = new int[all.length + 1];
        for (int i = 0; i <= all.length; i++) {
            ramp[i] = argb(all[Math.min(i, all.length - 1)]);
        }
        prepare(ground);
    }

    @Override
    public void far(Brush gc, Ground ground) {
        far = true;
        live(gc, ground, Wallpaper.STILL);
    }

    @Override
    public void still(Brush gc, Ground ground) {
        gc.setFill(Color.BLACK);
        gc.fillRect(0, 0, ground.w(), ground.h());
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        fit(ground.lit(ground.ink()));
        cursor = argb(ground.lit().equals(ground.ink()) ? ground.ink().interpolate(Color.WHITE, pale()) : ground.lit());
        paint(time);
        float most = ramp.length - 2;
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                int at = j * wide + i;
                if (over[at] != 0) {
                    dots[at] = over[at];
                    continue;
                }
                float tone = Math.max(0, Math.min(most, tones[at]));
                int under = (int) tone;
                dots[at] = ramp[tone - under > ORDER[(j & 7) * 8 + (i & 7)] ? under + 1 : under];
            }
        }
        image.getPixelWriter().setPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
        gc.setImageSmoothing(ground.small());
        gc.drawImage(image, 0, 0, wide * dot, tall * dot);
        gc.setImageSmoothing(true);
    }

    // What is drawn on it

    void put(int i, int j, int colour) {
        if (i >= 0 && j >= 0 && i < wide && j < tall) {
            over[j * wide + i] = colour;
        }
    }

    void tone(int i, int j, double tone) {
        if (i >= 0 && j >= 0 && i < wide && j < tall) {
            tones[j * wide + i] = (float) tone;
        }
    }

    /** One dot of this colour all around the logo, which sets it apart from what is behind it. */
    void rim(double left, double foot, double high, int colour) {
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                if (i != 0 || j != 0) {
                    mark(left + i, foot + j, high, colour, colour);
                }
            }
        }
    }

    /** The logo in dots, its left foot there. */
    void mark(double left, double foot, double high, int letter, int cursor) {
        if (far) {
            return;
        }
        double k = Mark.TALL / high;
        for (int j = (int) Math.floor(foot - high); j <= foot; j++) {
            for (int i = (int) Math.floor(left); i <= left + Mark.WIDE / k; i++) {
                int part = Mark.inside((i + 0.5 - left) * k, (j + 0.5 - foot) * k);
                if (part > 0 && (part == 1 ? letter : cursor) != 0) {
                    put(i, j, part == 1 ? letter : cursor);
                }
            }
        }
    }
}
