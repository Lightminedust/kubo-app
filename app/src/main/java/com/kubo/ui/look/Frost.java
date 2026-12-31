package com.kubo.ui.look;

import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.util.function.Consumer;

/**
 * What is seen of a backdrop through frosted glass: its light, without its shapes. Worked out on a very small picture that is then
 * stretched, once for each size.
 */
final class Frost {

    /** One dot of it stands for that many of the backdrop. */
    private static final double STEP = 10;
    private static final int REACH = 4;

    private final WritableImage image;
    private final int[] dots;
    private final int wide;
    private final int tall;
    private final double w;
    private final double h;

    Frost(Backdrop drop, Ground ground, double time) {
        this(ground, gc -> {
            drop.still(gc, ground);
            drop.live(gc, ground, time);
        });
    }

    Frost(Ground ground, Consumer<Brush> picture) {
        w = ground.w();
        h = ground.h();
        wide = (int) Math.max(4, Math.ceil(w / STEP));
        tall = (int) Math.max(4, Math.ceil(h / STEP));
        Canvas small = new Canvas(wide, tall);
        Brush gc = Brush.plain(small);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.scale(wide / w, tall / h);
        picture.accept(gc);
        SnapshotParameters how = new SnapshotParameters();
        how.setFill(Color.BLACK);
        image = small.snapshot(how, new WritableImage(wide, tall));
        dots = new int[wide * tall];
        image.getPixelReader().getPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
        int[] other = new int[dots.length];
        for (int i = 0; i < 3; i++) {
            spread(dots, other, wide, tall, 1, wide);
            spread(other, dots, tall, wide, wide, 1);
        }
        image.getPixelWriter().setPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
    }

    /** Each dot becomes the middle of its neighbours along one direction. */
    private static void spread(int[] from, int[] to, int length, int lines, int step, int next) {
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < length; i++) {
                int r = 0;
                int g = 0;
                int b = 0;
                for (int k = -REACH; k <= REACH; k++) {
                    int one = from[line * next + Math.max(0, Math.min(length - 1, i + k)) * step];
                    r += one >> 16 & 0xff;
                    g += one >> 8 & 0xff;
                    b += one & 0xff;
                }
                int many = 2 * REACH + 1;
                to[line * next + i * step] = 0xff000000 | r / many << 16 | g / many << 8 | b / many;
            }
        }
    }

    WritableImage image() {
        return image;
    }

    /** How light it is there, from 0 to 1. */
    double light(double x, double y, double itsWide, double itsTall) {
        double sum = 0;
        int count = 0;
        for (int j = (int) Math.max(0, y / h * tall); j < Math.min(tall, (y + itsTall) / h * tall); j++) {
            for (int i = (int) Math.max(0, x / w * wide); i < Math.min(wide, (x + itsWide) / w * wide); i++) {
                int one = dots[j * wide + i];
                sum += (0.2126 * (one >> 16 & 0xff) + 0.7152 * (one >> 8 & 0xff) + 0.0722 * (one & 0xff)) / 255;
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }
}
