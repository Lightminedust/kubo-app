package com.kubo.ui.look;

import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;

/** The logo in the snow, and a small penguin on its cursor who watches the pointer and waves at it. */
final class SnowDrop implements Backdrop {

    private static final double SHARE = 0.68;
    private static final int FLAKES = 110;
    private static final Color BODY = Color.web("#12172a");
    private static final Color WING = Color.web("#1b2240");
    /** The light of the moon on its back. */
    private static final Color RIM = Color.web("#7c90cc", 0.75);
    private static final Color WHITE = Color.web("#f6f8ff");
    private static final Color ORANGE = Color.web("#ffac42");
    private static final Color ROSE = Color.web("#ff9fb4");

    private double toX;
    private double toY;
    private boolean moved;
    private double seen = -100;
    private double waved = -100;
    private double wave;
    private double headX;
    private double headY;
    private double before;
    private Saying.Mood said;

    private static Mark.At at(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        return new Mark.At(at.left(), Math.round(at.foot() + ground.tall() * 0.035), at.k());
    }

    @Override
    public void still(Brush gc, Ground ground) {
        far(gc, ground);
        double w = ground.w();
        double h = ground.h();
        Mark.At at = at(ground);
        double foot = at.foot();
        double r = ground.tall() * 0.065;
        double x = ground.x() + ground.wide() * 0.17;
        double y = ground.y() + ground.tall() * 0.11;
        Light.round(gc, x, y, r * 4.5, Color.web("#a9c0ff"), 0.30);
        gc.setFill(new RadialGradient(0, 0, x - r * 0.3, y - r * 0.3, r * 1.6, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#fffdf4")), new Stop(1, Color.web("#c9d6f7"))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setFill(Color.web("#b9c8ee", 0.45));
        gc.fillOval(x + r * 0.32, y - r * 0.62, r * 0.36, r * 0.32);
        gc.fillOval(x + r * 0.55, y - r * 0.05, r * 0.2, r * 0.18);
        gc.fillOval(x - r * 0.72, y - r * 0.32, r * 0.22, r * 0.2);
        Mark.letter(gc, at, new LinearGradient(0, -Mark.TALL, 0, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#f3f6ff")), new Stop(1, Color.web("#a7b8e6"))));
        gc.setFill(new LinearGradient(0, at.y(-Mark.CURSOR_TALL), 0, foot, false, CycleMethod.NO_CYCLE, new Stop(0, ground.ink()), new Stop(1, ground.ink().interpolate(Color.web("#22305a"), 0.35))));
        gc.fillRect(at.x(Mark.CURSOR), at.y(-Mark.CURSOR_TALL), (Mark.WIDE - Mark.CURSOR) * at.k(), Mark.CURSOR_TALL * at.k());
        Dress.snow(gc, at.x(0), at.x(145), at.y(-Mark.TALL), at.k() * 6);
        Dress.snow(gc, at.x(437), at.x(631), at.y(-Mark.TALL), at.k() * 6);
        Dress.snow(gc, at.x(Mark.CURSOR), at.x(Mark.WIDE), at.y(-Mark.CURSOR_TALL), at.k() * 6.6);
        snow(gc, w, h, foot);
        Light.grain(gc, ground);
    }

    private static void snow(Brush gc, double w, double h, double foot) {
        hill(gc, w, h, foot - 4, 20, 0.35, Color.web("#c3d0f0"), Color.web("#4a5a8c"));
        hill(gc, w, h, foot + (h - foot) * 0.42, 24, 0.1, Color.web("#8b9cca"), Color.web("#2b3862"));
    }

    /** Between panes a penguin would be cut into pieces: the night, the hills and their firs. */
    @Override
    public void far(Brush gc, Ground ground) {
        double w = ground.w();
        double h = ground.h();
        Mark.At at = at(ground);
        double foot = at.foot();
        gc.setFill(new LinearGradient(0, 0, 0, foot, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#0a1024")), new Stop(0.6, Color.web("#17213f")),
                new Stop(1, Color.web("#33446f"))));
        gc.fillRect(0, 0, w, h);
        for (int i = 0; i < 90; i++) {
            double r = 0.5 + 0.8 * Light.any(i * 7 + 5);
            gc.setFill(Color.gray(1, 0.15 + 0.5 * Light.any(i * 7 + 6)));
            gc.fillOval(Light.any(i * 7 + 1) * w, Light.any(i * 7 + 2) * foot * 0.8, 2 * r, 2 * r);
        }
        // Behind the penguin the sky is lighter: it stands out against it.
        Light.round(gc, at.x(950), at.y(-430), 900 * at.k(), Color.web("#a9c0ff"), 0.34);
        // Hills far away, with firs on them.
        hill(gc, w, h, foot - 44, 26, 0.9, Color.web("#25335a"), Color.web("#1d2949"));
        for (int i = 0; i < 26; i++) {
            double at0 = (i + 0.8 * Light.any(i * 11 + 3)) / 26;
            double tall = ground.tall() * (0.07 + 0.07 * Light.any(i * 11 + 4));
            fir(gc, at0 * w, crest(at0, foot - 44, 26, 0.9) + 6, tall);
        }
        snow(gc, w, h, foot);
    }

    private static double crest(double x, double y, double swell, double seed) {
        return y + swell * Math.sin(x * 5.2 + seed * 7) * 0.7 + swell * 0.4 * Math.sin(x * 11 + seed * 3);
    }

    private static void hill(Brush gc, double w, double h, double y, double swell, double seed, Color top, Color foot) {
        gc.beginPath();
        gc.moveTo(0, h);
        for (int i = 0; i <= 60; i++) {
            gc.lineTo(i / 60.0 * w, crest(i / 60.0, y, swell, seed));
        }
        gc.lineTo(w, h);
        gc.closePath();
        gc.setFill(new LinearGradient(0, y - swell, 0, h, false, CycleMethod.NO_CYCLE, new Stop(0, top), new Stop(1, foot)));
        gc.fill();
    }

    private static void fir(Brush gc, double x, double foot, double tall) {
        for (int i = 0; i < 3; i++) {
            double top = foot - tall + i * tall * 0.24;
            double wide = tall * (0.17 + i * 0.075);
            double under = top + tall * 0.42;
            gc.setFill(Color.web("#16203d"));
            gc.fillPolygon(new double[]{x, x + wide, x - wide}, new double[]{top, under, under}, 3);
            gc.setFill(Color.web("#8fa2d4", 0.55));
            gc.fillPolygon(new double[]{x, x + wide * 0.42, x, x - wide * 0.5}, new double[]{top, top + tall * 0.17, top + tall * 0.13, top + tall * 0.2}, 4);
        }
    }

    @Override
    public double pace() {
        return 24;
    }

    /** Over its head, beside the moon. */
    @Override
    public Voice voice(Ground ground) {
        Mark.At at = at(ground);
        double from = ground.x() + ground.wide() * 0.26;
        return new Voice(Voice.Kind.BUBBLE, from, ground.y(), ground.x() + ground.wide() - from, Math.max(40, at.y(-Mark.TALL) - 16 - ground.y()), at.x(950),
                at.y(-Mark.CURSOR_TALL) - 26 * at.k() - 130 * at.k() * 3.5);
    }

    /** It waves when there is something to say. */
    @Override
    public void says(Saying.Mood mood) {
        if (mood != null && mood != Saying.Mood.CALM && said != mood) {
            waved = before;
        }
        said = mood;
    }

    @Override
    public void look(double x, double y) {
        toX = x;
        toY = y;
        moved = true;
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Mark.At at = at(ground);
        alone(gc, at.x(950), at.y(-Mark.CURSOR_TALL) - 26 * at.k(), at.k() * 3.5, ground.lit(), time);
        for (int i = 0; i < FLAKES; i++) {
            double near = 0.35 + 0.65 * Light.any(i * 13 + 1);
            double r = (0.7 + 2.3 * near * near) * (ground.small() ? 2.4 : 1);
            double fall = (Light.any(i * 13 + 2) + time * (0.012 + 0.03 * near)) % 1;
            double drift = Math.sin(time * 0.5 * near + i) * 14 * near;
            gc.setFill(Color.gray(1, 0.25 + 0.55 * near));
            gc.fillOval(Light.any(i * 13 + 3) * ground.w() + drift - r, fall * (ground.h() + 20) - 10 - r, 2 * r, 2 * r);
        }
    }

    /** @param left its middle, {@code foot} what it stands on, and {@code s} how large it is: 123 tall at 1 */
    void alone(Brush gc, double left, double foot, double s, Color ink, double time) {
        double x = (toX - left) / s;
        double y = (toY - foot) / s;
        if (moved) {
            moved = false;
            seen = time;
            if (Math.abs(x) < 52 && y > -128 && y < 6) {
                waved = time;
            }
        }
        double passed = Math.max(0, Math.min(0.2, time - before));
        before = time;
        double fast = passed == 0 ? 1 : 1 - Math.exp(-passed * 7);
        boolean watches = time - seen < 6;
        double far = Math.max(1, Math.hypot(x, y + 88));
        headX += ((watches ? x / far * Math.min(1, far / 90) : 0) - headX) * fast;
        headY += ((watches ? (y + 88) / far * Math.min(1, far / 90) : 0) - headY) * fast;
        wave += ((time - waved < 1.8 ? 1 : 0) - wave) * fast;
        gc.save();
        gc.translate(left, foot);
        gc.scale(s, s);
        penguin(gc, ink, time);
        gc.restore();
    }

    private void penguin(Brush gc, Color ink, double time) {
        double breath = Math.sin(time * 1.7);
        gc.setFill(ORANGE);
        gc.fillOval(-28, -6, 25, 11);
        gc.fillOval(3, -6, 25, 11);
        gc.save();
        gc.scale(1 - breath * 0.006, 1 + breath * 0.010);
        gc.setFill(BODY);
        gc.beginPath();
        gc.moveTo(0, -123);
        gc.bezierCurveTo(29, -123, 38, -101, 39, -80);
        gc.bezierCurveTo(53, -52, 49, -5, 20, -2);
        gc.lineTo(-20, -2);
        gc.bezierCurveTo(-49, -5, -53, -52, -39, -80);
        gc.bezierCurveTo(-38, -101, -29, -123, 0, -123);
        gc.fill();
        gc.setStroke(RIM);
        gc.setLineWidth(1.3);
        gc.stroke();
        gc.setFill(WHITE);
        gc.fillOval(-31, -66, 62, 62);
        double x = headX * 5;
        double y = headY * 3.5;
        gc.fillOval(-29 + x, -106 + y, 31, 34);
        gc.fillOval(-2 + x, -106 + y, 31, 34);
        gc.fillOval(-25 + x, -92 + y, 50, 27);
        wing(gc, -1, 9 + breath * 2.5);
        wing(gc, 1, 9 + breath * 2.5 + wave * (112 + 22 * Math.sin(time * 11)));
        scarf(gc, ink, time);
        gc.setFill(ROSE.deriveColor(0, 1, 1, 0.8));
        gc.fillOval(-27 + x * 1.2, -83 + y, 10, 6);
        gc.fillOval(17 + x * 1.2, -83 + y, 10, 6);
        boolean happy = wave > 0.5;
        boolean shut = (time + 2) % 5.2 < 0.15;
        for (int side = -1; side <= 1; side += 2) {
            double at = side * 13 + x * 1.35;
            gc.setLineCap(StrokeLineCap.ROUND);
            gc.setStroke(BODY);
            gc.setLineWidth(2.4);
            if (happy) {
                gc.strokeArc(at - 5, -93 + y, 10, 9, 0, 180, ArcType.OPEN);
            } else if (shut) {
                gc.strokeLine(at - 4.4, -89 + y, at + 4.4, -89 + y);
            } else {
                gc.setFill(BODY);
                gc.fillOval(at - 4.6, -95 + y, 9.2, 12);
                gc.setFill(Color.WHITE);
                gc.fillOval(at - 2.6 + headX, -93 + y, 3.8, 4.2);
            }
        }
        gc.setFill(ORANGE);
        double bx = x * 1.6;
        double by = y * 1.2;
        gc.beginPath();
        gc.moveTo(-8 + bx, -83 + by);
        gc.quadraticCurveTo(bx, -89 + by, 8 + bx, -83 + by);
        gc.quadraticCurveTo(bx, -73 + by, -8 + bx, -83 + by);
        gc.fill();
        gc.restore();
    }

    private static void wing(Brush gc, int side, double angle) {
        gc.save();
        gc.translate(side * 39, -68);
        gc.rotate(-side * angle);
        gc.setFill(WING);
        gc.beginPath();
        gc.moveTo(-side * 5, -6);
        gc.bezierCurveTo(side * 5, -8, side * 10, 4, side * 9, 18);
        gc.bezierCurveTo(side * 8.4, 30, side * 5, 39, -side * 1, 42);
        gc.bezierCurveTo(-side * 6, 32, -side * 9, 12, -side * 5, -6);
        gc.closePath();
        gc.fill();
        gc.setStroke(RIM);
        gc.setLineWidth(1.3);
        gc.stroke();
        gc.restore();
    }

    /** Around its neck, as wide as that is, and one end of it in front. */
    private static void scarf(Brush gc, Color ink, double time) {
        Color dark = ink.interpolate(Color.web("#0f1630"), 0.30);
        double sway = Math.sin(time * 1.3) * 2.4;
        gc.setFill(dark);
        gc.beginPath();
        gc.moveTo(13, -60);
        gc.lineTo(25, -62);
        gc.quadraticCurveTo(30, -48, 29 + sway, -33);
        gc.lineTo(17 + sway, -31.5);
        gc.quadraticCurveTo(17, -46, 13, -60);
        gc.fill();
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setStroke(dark);
        gc.setLineWidth(1.8);
        for (int i = 0; i < 4; i++) {
            gc.strokeLine(18.4 + sway + i * 3.2, -32 - i * 0.3, 18.6 + sway * 1.3 + i * 3.3, -27.4 - i * 0.3);
        }
        gc.setFill(ink);
        gc.beginPath();
        gc.moveTo(-38.6, -78);
        gc.quadraticCurveTo(0, -61, 38.6, -78);
        gc.quadraticCurveTo(42.6, -72, 42.4, -66);
        gc.quadraticCurveTo(0, -46, -42.4, -66);
        gc.quadraticCurveTo(-42.6, -72, -38.6, -78);
        gc.fill();
        // The knot, and the fold that goes into it.
        gc.setStroke(dark);
        gc.setLineWidth(1.5);
        gc.beginPath();
        gc.moveTo(-26, -66.5);
        gc.quadraticCurveTo(-6, -59.5, 9, -60.5);
        gc.stroke();
        gc.setFill(ink);
        gc.beginPath();
        gc.moveTo(12, -68);
        gc.quadraticCurveTo(20, -71, 27, -69);
        gc.quadraticCurveTo(30, -62, 27.6, -55);
        gc.quadraticCurveTo(20, -52, 12.6, -53.6);
        gc.quadraticCurveTo(9.6, -61, 12, -68);
        gc.fill();
        gc.stroke();
    }
}
