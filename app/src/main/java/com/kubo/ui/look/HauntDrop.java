package com.kubo.ui.look;

import javafx.scene.canvas.Canvas;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;

import java.lang.ref.SoftReference;

/** The logo in a dead wood, in the fog, and someone behind its cursor. There are others between the trees. */
final class HauntDrop implements Backdrop {

    /** The colour of the look: that of old bones. What stands out in the picture has another one, until the user picks theirs. */
    static final Color BONE = Color.web("#e6dfcf");
    static final Color BLOOD = Color.web("#a01622");
    private static final double SHARE = 0.68;
    static final Color[] FOG = {Color.web("#050607"), Color.web("#14191a"), Color.web("#3b4444"), Color.web("#79837f"), Color.web("#b4bbb2")};
    /** One dot of the fog stands for so many of the picture: it has no shapes. */
    private static final int COARSE = 4;
    /** Branches that are shorter are not drawn, on the home and behind the panes of a window. */
    private static final double TWIG = 22;
    private static final double FAR_TWIG = 40;

    /** The last wood that was painted for a window: they are as large as each other, and it takes longer than a window may to open. */
    private record Painted(double w, double h, WritableImage image) {
    }

    private static SoftReference<Painted> painted = new SoftReference<>(null);
    private static final int OTHERS = 9;

    private final Watcher watcher = new Watcher();
    private double toX = -1000;
    private double toY = -1000;
    /** When the pointer last went somewhere, and whether that is a moment ago. */
    private boolean moved;
    private double seen = -100;
    private boolean awake;
    private Saying.Mood said;
    /** What drifts, and what it was made for. */
    private WritableImage mist;
    private double mistFor;

    static Color accent(Color ink) {
        return ink.equals(BONE) ? BLOOD : ink;
    }

    private static Mark.At at(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        return new Mark.At(at.left(), Math.round(at.foot() + ground.tall() * 0.05), at.k());
    }

    /** The cursor is 150 long in the measure of who hides behind it. */
    private static double scale(Mark.At at) {
        return (Mark.WIDE - Mark.CURSOR) * at.k() / 150;
    }

    @Override
    public void still(Brush gc, Ground ground) {
        wood(gc, ground, TWIG);
        Mark.At at = at(ground);
        Mark.letter(gc, at, new LinearGradient(0, -Mark.TALL, 0, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#efe9db")), new Stop(0.55, Color.web("#cfc8b8")),
                new Stop(1, Color.web("#6f6f69"))));
        cursor(gc, at, accent(ground.ink()));
        Light.grain(gc, ground);
    }

    private static void cursor(Brush gc, Mark.At at, Color colour) {
        Mark.cursor(gc, at, new LinearGradient(0, at.y(-Mark.CURSOR_TALL), 0, at.foot(), false, CycleMethod.NO_CYCLE, new Stop(0, colour), new Stop(1, colour.interpolate(Color.web("#0b0c0c"), 0.42))));
    }

    // The wood

    @Override
    public void far(Brush gc, Ground ground) {
        Painted its = painted.get();
        // Trees may be a little wider than they were: nothing is painted again while a window is pulled larger.
        if (its == null || Math.abs(its.w() / ground.w() - 1) > 0.16 || Math.abs(its.h() / ground.h() - 1) > 0.16) {
            // Half as large is enough for what is seen between two panes.
            Canvas canvas = new Canvas(Math.ceil(ground.w() / 2), Math.ceil(ground.h() / 2));
            Brush brush = Brush.plain(canvas);
            brush.scale(0.5, 0.5);
            wood(brush, ground, FAR_TWIG);
            its = new Painted(ground.w(), ground.h(), canvas.snapshot(null, null));
            painted = new SoftReference<>(its);
        }
        gc.setImageSmoothing(true);
        gc.drawImage(its.image(), 0, 0, ground.w(), ground.h());
    }

    private static void wood(Brush gc, Ground ground, double twig) {
        double w = ground.w();
        double h = ground.h();
        Mark.At at = at(ground);
        double foot = at.foot();
        double unit = ground.tall();
        gc.setImageSmoothing(true);
        gc.drawImage(night(w, h, at.x(950), at.y(-430), foot), 0, 0, w, h);
        gc.setLineCap(StrokeLineCap.ROUND);
        // A whole row is a single shape: thousands of short lines would hold up every window that opens.
        gc.beginPath();
        for (int i = 0; i < 17; i++) {
            double x = (i + 0.9 * Light.any(i * 7 + 1)) / 17 * w;
            tree(gc, x, foot - 10 + 8 * Light.any(i * 7 + 2), unit * (0.62 + 0.42 * Light.any(i * 7 + 3)), unit * (0.010 + 0.010 * Light.any(i * 7 + 4)), i * 71 + 5, 3, twig);
        }
        gc.setFill(Color.web("#222929", 0.50));
        gc.fill();
        veil(gc, w, foot - unit * 0.42, unit * 0.60, 0.42);
        double[] places = {0.045, 0.165, 0.30, 0.385, 0.655, 0.735, 0.865, 0.965};
        gc.beginPath();
        for (int i = 0; i < places.length; i++) {
            tree(gc, places[i] * w, foot + 8, unit * (0.86 + 0.40 * Light.any(i * 11 + 3)), unit * (0.024 + 0.016 * Light.any(i * 11 + 4)), i * 131 + 17, 4, twig);
        }
        gc.setFill(Color.web("#101415", 0.86));
        gc.fill();
        veil(gc, w, foot - unit * 0.20, unit * 0.36, 0.34);
        floor(gc, w, h, foot);
    }

    /** The light behind the fog, which has no shape. */
    private static WritableImage night(double w, double h, double x, double y, double foot) {
        int wide = (int) Math.ceil(w / COARSE);
        int tall = (int) Math.ceil(h / COARSE);
        int[] dots = new int[wide * tall];
        double reach = h * 0.62;
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                double px = i * COARSE;
                double py = j * COARSE;
                double down = Math.min(1.3, py / foot);
                double away = Math.hypot((px - x) * 0.72, py - y) / reach;
                double clouds = Light.clouds(px * 0.0052 + 3, py * 0.0115 + 7);
                double tone = 0.20 + 1.25 * Math.pow(down, 1.8) * (down > 1 ? Math.max(0, 1 - (down - 1) * 2.6) : 1) + 2.35 * Math.exp(-away * away * 1.7);
                double side = Math.abs(px / w - 0.5) * 2;
                dots[j * wide + i] = Dotted.argb(shade(tone * (0.52 + 0.96 * clouds) * (1 - 0.55 * side * side)));
            }
        }
        WritableImage image = new WritableImage(wide, tall);
        image.getPixelWriter().setPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
        return image;
    }

    private static Color shade(double tone) {
        double its = Math.max(0, Math.min(FOG.length - 1.001, tone));
        int under = (int) its;
        return FOG[under].interpolate(FOG[under + 1], its - under);
    }

    /** Fog that lies between two rows of trees. */
    private static void veil(Brush gc, double w, double y, double tall, double much) {
        Color fog = FOG[3];
        gc.setFill(new LinearGradient(0, y, 0, y + tall, false, CycleMethod.NO_CYCLE, new Stop(0, fog.deriveColor(0, 1, 1, 0)), new Stop(0.55, fog.deriveColor(0, 1, 1, much)),
                new Stop(1, fog.deriveColor(0, 1, 1, much * 0.5))));
        gc.fillRect(0, y, w, tall);
    }

    /** What all of it stands on, and the dry grass on it. */
    private static void floor(Brush gc, double w, double h, double foot) {
        gc.beginPath();
        gc.moveTo(0, h);
        for (int i = 0; i <= 80; i++) {
            gc.lineTo(i / 80.0 * w, ground(i / 80.0, foot));
        }
        gc.lineTo(w, h);
        gc.closePath();
        gc.setFill(new LinearGradient(0, foot - 10, 0, h, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#161b1b")), new Stop(0.35, Color.web("#0b0e0e")), new Stop(1, Color.web("#050606"))));
        gc.fill();
        for (int i = 0; i < 260; i++) {
            double at = Light.any(i * 9 + 1);
            double x = at * w;
            double y = ground(at, foot) + 1;
            double tall = 3 + 13 * Math.pow(Light.any(i * 9 + 2), 2.2);
            double lean = (Light.any(i * 9 + 3) - 0.5) * tall * 1.1;
            gc.setStroke(Color.web("#0f1414"));
            gc.setLineWidth(1.1);
            gc.beginPath();
            gc.moveTo(x, y);
            gc.quadraticCurveTo(x + lean * 0.2, y - tall * 0.6, x + lean, y - tall);
            gc.stroke();
        }
    }

    private static double ground(double x, double foot) {
        return foot - 1 + 5 * Math.sin(x * 7 + 1) + 3 * Math.sin(x * 19) + 26 * Math.pow(Math.abs(x - 0.5) * 2, 3) * -0.6;
    }

    /** Goes on with the outline that was begun, with one that has been dead for long. */
    private static void tree(Brush gc, double x, double foot, double tall, double thick, int seed, int deepest, double twig) {
        for (int side = -1; side <= 1; side += 2) {
            double out = side * thick;
            double[] root = {x - out * 0.3, foot - thick * 2.4, x + out * 0.2, foot - thick * 0.7, x + out * 1.8, foot + thick * 0.1, x + out * 1.7, foot + thick * 0.7, x + out * 0.2, foot + thick * 0.4, x - out * 0.3, foot + thick * 0.3};
            // Every part goes round the same way, so that they are one where they lie on each other.
            for (int i = 0; i < 6; i++) {
                int at = 2 * (side > 0 ? i : 5 - i);
                if (i == 0) {
                    gc.moveTo(root[at], root[at + 1]);
                } else {
                    gc.lineTo(root[at], root[at + 1]);
                }
            }
            gc.closePath();
        }
        limb(gc, x, foot, -90 + (Light.any(seed + 1) - 0.5) * 12, tall, thick, seed, 0, deepest, twig);
    }

    /** Half as thick as it is there. */
    private static double half(double thick, int depth, double k) {
        return Math.max(0.28, thick * (depth == 0 ? 1 - 0.86 * Math.pow(k, 0.9) : 1 - 0.88 * k) / 2);
    }

    private static void limb(Brush gc, double x, double y, double angle, double length, double thick, int seed, int depth, int deepest, double twig) {
        int steps = (int) Math.max(4, length / (depth == 0 ? 11 : 7));
        double step = length / steps;
        double bend = (Light.any(seed * 3 + 2) - 0.5) * (depth == 0 ? 1.6 : 9);
        int side = Light.any(seed * 3 + 1) > 0.5 ? 1 : -1;
        double[][] left = new double[steps + 1][];
        double[][] right = new double[steps + 1][];
        for (int i = 0; i < steps; i++) {
            double k = i / (double) steps;
            double wide = thick * (depth == 0 ? 1 - 0.86 * Math.pow(k, 0.9) : 1 - 0.88 * k);
            angle += bend + (Light.any(seed * 31 + i) - 0.5) * (depth == 0 ? 15 : 34);
            if (depth == 0) {
                // It goes up all the same.
                angle += (-90 - angle) * 0.16;
            }
            double ux = Math.cos(Math.toRadians(angle));
            double uy = Math.sin(Math.toRadians(angle));
            if (i == 0) {
                double its = half(thick, depth, 0);
                left[0] = new double[]{x + uy * its, y - ux * its};
                right[0] = new double[]{x - uy * its, y + ux * its};
            }
            x += step * ux;
            y += step * uy;
            double its = half(thick, depth, (i + 1.0) / steps);
            left[i + 1] = new double[]{x + uy * its, y - ux * its};
            right[i + 1] = new double[]{x - uy * its, y + ux * its};
            if (depth < deepest && k > (depth == 0 ? 0.30 : 0.12) && Light.any(seed * 17 + i * 3) < (depth == 0 ? 0.52 : 0.40)) {
                side = -side;
                double next = length * (depth == 0 ? 0.20 + 0.26 * Light.any(seed * 19 + i) : 0.34 + 0.30 * Light.any(seed * 19 + i)) * (1 - 0.45 * k);
                if (next > twig) {
                    limb(gc, x, y, angle + side * (34 + 42 * Light.any(seed * 13 + i)), next, wide * 0.62, seed * 7 + i * 29 + 3, depth + 1, deepest, twig);
                }
            }
        }
        gc.moveTo(left[0][0], left[0][1]);
        for (int i = 1; i <= steps; i++) {
            gc.lineTo(left[i][0], left[i][1]);
        }
        for (int i = steps; i >= 0; i--) {
            gc.lineTo(right[i][0], right[i][1]);
        }
        gc.closePath();
    }

    // What moves

    /** When nobody moves, nothing here is fast. */
    @Override
    public double pace() {
        return awake ? 24 : 12;
    }

    @Override
    public void look(double x, double y) {
        toX = x;
        toY = y;
        moved = true;
        awake = true;
        watcher.look(x, y);
    }

    @Override
    public void says(Saying.Mood mood) {
        said = mood;
        watcher.says(mood);
    }

    /** Typed under the logo, from its foot. */
    @Override
    public Voice voice(Ground ground) {
        Mark.At at = at(ground);
        double y = at.foot() + Math.min(40, (ground.y() + ground.tall() - at.foot()) * 0.34);
        return Voice.of(Voice.Kind.TYPED, at.left() + 2, y, ground.x() + ground.wide() - at.left(), ground.y() + ground.tall() - y);
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        if (moved) {
            moved = false;
            seen = time;
        }
        awake = time - seen < 2.5;
        Mark.At at = at(ground);
        double s = scale(at);
        others(gc, ground, at, time);
        Color colour = ground.lit().equals(ground.ink()) ? accent(ground.ink()) : ground.lit();
        watcher.peek(gc, at.x((Mark.CURSOR + Mark.WIDE) / 2), at.y(-Mark.CURSOR_TALL), s * (ground.small() ? 1.12 : 1), FOG[4], ground.small() ? 5 : time, () -> cursor(gc, at, colour));
        drift(gc, ground, at, time);
    }

    /** Eyes that open between the trees, look, and are gone when one comes near. The more there is to repair, the more there are. */
    private void others(Brush gc, Ground ground, Mark.At at, double time) {
        for (int i = 0; i < OTHERS; i++) {
            double x = (0.03 + 0.94 * (i + 0.7 * Light.any(i * 23 + 1)) / OTHERS) * ground.w();
            double y = at.foot() - ground.tall() * (0.04 + 0.30 * Light.any(i * 23 + 2));
            double size = 0.75 + 0.6 * Light.any(i * 23 + 3);
            // Not on the letters.
            if (x > at.x(-60) && x < at.x(Mark.WIDE + 60)) {
                x = i % 2 == 0 ? at.x(-150 - 120 * Light.any(i)) : at.x(Mark.WIDE + 130 + 120 * Light.any(i));
            }
            double span = 9 + 9 * Light.any(i * 23 + 4);
            double hour = (time / span + Light.any(i * 23 + 5)) % 1;
            double open = said == Saying.Mood.FIX ? 1 : Light.soft(Math.min(hour * 16, (0.42 - hour) * 16));
            open *= Light.soft((Math.hypot(toX - x, toY - y) - 60) / 50);
            double blink = (time + i * 1.7) % 4.1;
            open *= blink < 0.14 ? 0.1 : 1;
            if (open < 0.06) {
                continue;
            }
            double far = Math.max(1, Math.hypot(toX - x, toY - y));
            for (int side = -1; side <= 1; side += 2) {
                double ex = x + side * 6.4 * size;
                gc.setFill(new RadialGradient(0, 0, ex, y, 7 * size, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#d9d3b8", 0.20 * open)), new Stop(1, Color.web("#d9d3b8", 0))));
                gc.fillOval(ex - 7 * size, y - 7 * size, 14 * size, 14 * size);
                gc.setFill(Color.web("#dcd6bf", 0.86));
                gc.fillOval(ex - 3.6 * size, y - 2.7 * size * open, 7.2 * size, 5.4 * size * open);
                gc.setFill(Color.web("#0a0b0b"));
                double px = ex + (toX - x) / far * 1.7 * size;
                double py = y + (toY - y) / far * 1.1 * size * open;
                gc.fillOval(px - 1.15 * size, py - 1.15 * size * open, 2.3 * size, 2.3 * size * open);
            }
        }
    }

    /** Fog goes by at the foot of it all, one bank before the other. */
    private void drift(Brush gc, Ground ground, Mark.At at, double time) {
        double wide = Math.max(600, ground.w());
        double tall = ground.tall() * 0.52;
        if (mist == null || mistFor != wide) {
            mist = mist((int) (wide / COARSE), 74);
            mistFor = wide;
        }
        gc.setImageSmoothing(true);
        for (int bank = 0; bank < 2; bank++) {
            double shift = (time * (bank == 0 ? 5.5 : -9) % wide + wide) % wide;
            double top = at.foot() - tall * (bank == 0 ? 0.62 : 0.42);
            double high = tall * (bank == 0 ? 1 : 0.86);
            gc.setGlobalAlpha(bank == 0 ? 0.55 : 0.72);
            gc.drawImage(mist, shift - wide, top, wide, high);
            gc.drawImage(mist, shift, top, wide, high);
        }
        gc.setGlobalAlpha(1);
    }

    /** A bank of fog whose ends meet. */
    private static WritableImage mist(int wide, int tall) {
        int[] dots = new int[wide * tall];
        Color fog = FOG[3];
        int rgb = Dotted.argb(fog) & 0xffffff;
        for (int j = 0; j < tall; j++) {
            double across = j / (double) (tall - 1);
            double rim = Math.pow(Math.sin(Math.PI * across), 1.5);
            for (int i = 0; i < wide; i++) {
                double much = round(i / (double) wide, across * 2.4, 5) * 0.6 + round(i / (double) wide, across * 5 + 9, 12) * 0.28 + round(i / (double) wide, across * 9 + 4, 27) * 0.12;
                double alpha = Math.max(0, Math.min(1, (much - 0.34) * 2.1)) * rim;
                dots[j * wide + i] = (int) (alpha * 190) << 24 | rgb;
            }
        }
        WritableImage image = new WritableImage(wide, tall);
        image.getPixelWriter().setPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
        return image;
    }

    /** Clouds that come again after so many of them. */
    private static double round(double x, double y, int many) {
        double at = x * many;
        int ix = (int) at;
        int iy = (int) Math.floor(y);
        double fx = Light.soft(at - ix);
        double fy = Light.soft(y - iy);
        double top = spot(ix % many, iy, many) * (1 - fx) + spot((ix + 1) % many, iy, many) * fx;
        double foot = spot(ix % many, iy + 1, many) * (1 - fx) + spot((ix + 1) % many, iy + 1, many) * fx;
        return top + (foot - top) * fy;
    }

    private static double spot(int x, int y, int many) {
        return Light.any(x * 7919 + y * 104729 + many * 31);
    }
}
