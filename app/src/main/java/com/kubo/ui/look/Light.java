package com.kubo.ui.look;

import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.ImagePattern;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** What several backdrops are lit with. */
final class Light {

    private static ImagePattern grain;

    private Light() {
    }

    /** A light that fades softly, without a rim. */
    static void round(Brush gc, double x, double y, double r, Color ink, double much) {
        List<Stop> stops = new ArrayList<>();
        for (int i = 0; i <= 10; i++) {
            stops.add(new Stop(i / 10.0, ink.deriveColor(0, 1, 1, much * Math.pow(1 - i / 10.0, 2.2))));
        }
        gc.setFill(new RadialGradient(0, 0, x, y, r, false, CycleMethod.NO_CYCLE, stops));
        gc.fillRect(x - r, y - r, 2 * r, 2 * r);
    }

    /** What keeps the darkest shades from showing as steps. */
    static void grain(Brush gc, Ground ground) {
        if (grain == null) {
            int size = 160;
            WritableImage all = new WritableImage(size, size);
            Random any = new Random(4);
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    double at = any.nextGaussian() * 0.012;
                    all.getPixelWriter().setColor(x, y, Color.gray(at > 0 ? 1 : 0, Math.min(1, at > 0 ? at : -at * 1.6)));
                }
            }
            grain = new ImagePattern(all, 0, 0, size, size, false);
        }
        gc.setFill(grain);
        gc.fillRect(0, 0, ground.w(), ground.h());
    }

    /** From 0 to 1 and back, soft at both ends. */
    static double soft(double k) {
        double at = Math.max(0, Math.min(1, k));
        return at * at * (3 - 2 * at);
    }

    /** How lit a cursor that blinks is: it stays, goes, and comes back. */
    static double blink(double time) {
        double at = time % 1.9;
        return at < 1.05 ? 1 : at < 1.25 ? 1 - soft((at - 1.05) / 0.2) : at < 1.7 ? 0 : soft((at - 1.7) / 0.2);
    }

    /** Something between 0 and 1 that is always the same for the same number. */
    static double any(int seed) {
        int n = seed * 374761393 + 668265263;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0x7fffffff) / (double) 0x7fffffff;
    }

    private static double at(int x, int y) {
        return any(x * 7919 + y * 104729);
    }

    /** Clouds, from 0 to 1. */
    static double noise(double x, double y) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        double fx = soft(x - ix);
        double fy = soft(y - iy);
        double top = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * fx;
        double foot = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * fx;
        return top + (foot - top) * fy;
    }

    static double clouds(double x, double y) {
        return noise(x, y) * 0.55 + noise(x * 2.1 + 9, y * 2.1 + 4) * 0.29 + noise(x * 4.3 + 3, y * 4.3 + 8) * 0.16;
    }
}
