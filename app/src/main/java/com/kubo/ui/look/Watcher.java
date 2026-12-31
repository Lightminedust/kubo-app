package com.kubo.ui.look;

import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Who hides behind an edge in the dark look: long black hair, a pale face, and eyes that never leave the pointer. It ducks when one comes near,
 * and comes up a little more each moment nobody moves. In its own measure the edge is at 0 and it is 80 wide; its hands reach 72 to each side.
 */
final class Watcher {

    private static final Color BONE = Color.web("#d8d0be");
    private static final Color SHADE = Color.web("#8f897b");
    private static final Color HAIR = Color.web("#070808");
    private static final Color EYE = Color.web("#f1ecdf");
    /** How far up it is: hidden, looking over the edge, and with its whole face. */
    private static final double HIDDEN = 0;
    private static final double PEEKS = 0.86;
    private static final double WHOLE = 1.24;
    /** How long nobody has to move before it comes further up, and how long that takes. */
    private static final double WAITS = 7;
    private static final double CLIMBS = 14;
    /** How long its fingers are, from the first one. */
    private static final double[] FINGERS = {17, 22, 23, 18};

    private double toX;
    private double toY;
    private boolean moved;
    private double seen = -100;
    private double scared = -100;
    private double rise = Double.NaN;
    private double grip;
    private double lookX;
    private double lookY;
    private double before;
    private Saying.Mood said;

    /** The pointer went there. */
    void look(double x, double y) {
        toX = x;
        toY = y;
        moved = true;
    }

    /** Something is said, and how; null once it is not. */
    void says(Saying.Mood mood) {
        said = mood;
    }

    private void live(double x, double edge, double s, double time) {
        double itsX = (toX - x) / s;
        double itsY = (toY - edge) / s;
        if (moved) {
            moved = false;
            seen = time;
            if (Math.abs(itsX) < 78 && itsY > -74 && itsY < 48) {
                scared = time;
            }
        }
        double passed = Math.max(0, Math.min(0.2, time - before));
        before = time;
        boolean ducks = time - scared < 1.6;
        double waited = time - seen - WAITS;
        double up = ducks ? HIDDEN : said != null && said.presses() ? 1.06 : PEEKS + (WHOLE - PEEKS) * Light.soft(waited / CLIMBS);
        if (Double.isNaN(rise) || passed == 0) {
            // Where nothing moves it is there at once.
            rise = ducks ? HIDDEN : PEEKS + 0.06;
            grip = ducks ? 0 : 1;
        } else {
            // It goes down much faster than it comes up.
            rise += (up - rise) * (1 - Math.exp(-passed * (up < rise ? 11 : 1.5)));
            // Its fingers go last and come first.
            double holds = ducks && time - scared > 0.32 ? 0 : 1;
            grip += (holds - grip) * (1 - Math.exp(-passed * (holds < grip ? 13 : 5)));
        }
        double far = Math.max(1, Math.hypot(itsX, itsY));
        boolean stares = time - seen > WAITS && waited > 0;
        double fast = passed == 0 ? 1 : 1 - Math.exp(-passed * 9);
        lookX += ((stares ? 0 : itsX / far * Math.min(1, far / 80)) - lookX) * fast;
        lookY += ((stares ? 0.15 : itsY / far * Math.min(1, far / 80)) - lookY) * fast;
    }

    /**
     * @param x    its middle, {@code edge} what it hides behind, and {@code s} how large it is
     * @param hide draws what it hides behind again, over it
     */
    void peek(Brush gc, double x, double edge, double s, Color fog, double time, Runnable hide) {
        live(x, edge, s, time);
        gc.save();
        gc.translate(x, edge);
        gc.scale(s, s);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        if (rise > 0.02) {
            gc.save();
            gc.beginPath();
            gc.rect(-110, -140, 220, 140);
            gc.clip();
            gc.translate(lookX * 2.2, 54 - rise * 78 + Math.sin(time * 1.1) * 0.7);
            gc.rotate(lookX * 3.5 + 7 * Math.max(0, rise - PEEKS) / (WHOLE - PEEKS));
            head(gc, fog, time);
            gc.restore();
        }
        gc.restore();
        hide.run();
        gc.save();
        gc.translate(x, edge);
        gc.scale(s, s);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        strands(gc, Light.soft((rise - 0.35) / 0.5), time);
        for (int side = -1; side <= 1; side += 2) {
            hand(gc, side * 55, side, grip, time);
        }
        gc.restore();
    }

    private void head(Brush gc, Color fog, double time) {
        gc.beginPath();
        gc.moveTo(-33, 96);
        gc.bezierCurveTo(-41, 48, -42, 12, -37, -12);
        gc.bezierCurveTo(-32, -38, -17, -49, 0, -49);
        gc.bezierCurveTo(17, -49, 32, -38, 37, -12);
        gc.bezierCurveTo(42, 12, 41, 48, 33, 96);
        gc.closePath();
        gc.setFill(HAIR);
        gc.fill();
        // What light there is lies on its hair.
        gc.setStroke(new LinearGradient(0, -50, 0, 30, false, CycleMethod.NO_CYCLE, new Stop(0, fog.deriveColor(0, 1, 1, 0.75)), new Stop(1, fog.deriveColor(0, 1, 1, 0))));
        gc.setLineWidth(1.3);
        gc.stroke();
        gc.setLineWidth(0.7);
        gc.setStroke(new LinearGradient(0, -48, 0, 6, false, CycleMethod.NO_CYCLE, new Stop(0, fog.deriveColor(0, 1, 1, 0.42)), new Stop(1, fog.deriveColor(0, 1, 1, 0))));
        gc.beginPath();
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 4; i++) {
                gc.moveTo(side * (1.5 + i * 1.2), -47.5 + i * 0.5);
                gc.bezierCurveTo(side * (13 + i * 4.5), -42 + i * 1.5, side * (23 + i * 3.6), -24 + i * 2, side * (25 + i * 3.4), 6);
            }
        }
        gc.stroke();
        // The face, between two curtains of it.
        gc.beginPath();
        gc.moveTo(0, -31);
        gc.bezierCurveTo(-7, -24, -22, -16, -23, 3);
        gc.bezierCurveTo(-23.5, 22, -14, 42, 0, 46);
        gc.bezierCurveTo(14, 42, 23.5, 22, 23, 3);
        gc.bezierCurveTo(22, -16, 7, -24, 0, -31);
        gc.closePath();
        gc.setFill(new LinearGradient(0, -31, 0, 46, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#4b483f")), new Stop(0.36, BONE.interpolate(SHADE, 0.25)), new Stop(0.62, BONE),
                new Stop(1, SHADE)));
        gc.fill();
        for (int side = -1; side <= 1; side += 2) {
            socket(gc, side * 10.6, 0.5);
        }
        for (int side = -1; side <= 1; side += 2) {
            eye(gc, side * 10.6, 0, side, time);
        }
        gc.setFill(Color.web("#3a352d"));
        gc.fillOval(-3.1, 16.4, 1.7, 2.3);
        gc.fillOval(1.4, 16.4, 1.7, 2.3);
        mouth(gc);
        // A few strands fall over it.
        gc.setStroke(HAIR);
        for (int side = -1; side <= 1; side += 2) {
            gc.setLineWidth(2.2);
            gc.beginPath();
            gc.moveTo(0, -33);
            gc.bezierCurveTo(side * 6, -24, side * 19, -18, side * 20.5, 8);
            gc.bezierCurveTo(side * 21, 26, side * 17, 40, side * 18, 60);
            gc.stroke();
        }
        gc.setLineWidth(1.1);
        gc.beginPath();
        gc.moveTo(1, -32);
        gc.bezierCurveTo(3, -20, 5, -8, 3.4, 9);
        gc.bezierCurveTo(2.4, 22, 6, 34, 4.6, 52);
        gc.stroke();
    }

    private static void socket(Brush gc, double x, double y) {
        gc.setFill(new RadialGradient(0, 0, x, y, 13, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#15110f", 0.95)), new Stop(0.62, Color.web("#2a211e", 0.80)),
                new Stop(1, Color.web("#5b5247", 0))));
        gc.fillOval(x - 13, y - 13, 26, 26);
    }

    private void eye(Brush gc, double x, double y, int side, double time) {
        // It hardly ever shuts them, and slowly.
        double at = (time + 3) % 11.7;
        double open = at < 0.5 ? 1 - Math.sin(at / 0.5 * Math.PI) : 1;
        double wide = 8.6;
        double tall = 8.2 * open;
        if (open > 0.12) {
            gc.setFill(EYE);
            gc.fillOval(x - wide, y - tall, 2 * wide, 2 * tall);
            // Its pupils are small, and never quite still.
            double px = x + lookX * 4.6 + 0.22 * Math.sin(time * 23 + side);
            double py = y + lookY * 3.8 + 0.22 * Math.cos(time * 19);
            gc.setFill(Color.web("#0a0908"));
            gc.fillOval(px - 2.5, py - 2.5 * Math.min(1, open * 1.4), 5, 5 * Math.min(1, open * 1.4));
        }
        // The shadow of the lid.
        gc.setStroke(Color.web("#120e0c"));
        gc.setLineWidth(1.7);
        gc.beginPath();
        gc.moveTo(x - wide - 0.8, y - tall * 0.20);
        gc.bezierCurveTo(x - wide * 0.7, y - tall * 1.32, x + wide * 0.7, y - tall * 1.32, x + wide + 0.8, y - tall * 0.20);
        gc.stroke();
    }

    /** Shut until it is all there; then it is too wide. */
    private void mouth(Brush gc) {
        double much = Light.soft((rise - 1.04) / 0.16);
        double half = 7 + 9.5 * much;
        double y = 28.5 - 2.4 * much;
        if (much < 0.04) {
            gc.setStroke(Color.web("#2b2320"));
            gc.setLineWidth(1.2);
            gc.beginPath();
            gc.moveTo(-half, y);
            gc.quadraticCurveTo(0, y - 1.2, half, y);
            gc.stroke();
            return;
        }
        double deep = 9.5 * much;
        gc.beginPath();
        gc.moveTo(-half, y - 3 * much);
        gc.quadraticCurveTo(0, y + 3.5 * much, half, y - 3 * much);
        gc.quadraticCurveTo(half * 0.55, y + deep, 0, y + deep + 0.6);
        gc.quadraticCurveTo(-half * 0.55, y + deep, -half, y - 3 * much);
        gc.closePath();
        gc.setFill(Color.web("#e6dfcd"));
        gc.fill();
        gc.setStroke(Color.web("#1a1311"));
        gc.setLineWidth(1.1);
        gc.stroke();
        gc.setLineWidth(0.65);
        gc.beginPath();
        for (int i = -5; i <= 5; i++) {
            double x = i * half / 6.2;
            double k = Math.abs(i) / 6.2;
            gc.moveTo(x, y + 0.2 * much - 3 * k * k * much + 1.2);
            gc.lineTo(x * 0.97, y + deep * (1 - 1.02 * k * k) + 0.4);
        }
        gc.moveTo(-half * 0.93, y - 0.8 * much);
        gc.quadraticCurveTo(0, y + 7.4 * much, half * 0.93, y - 0.8 * much);
        gc.stroke();
    }

    /** Its hair falls over the edge at each side of its face. */
    private static void strands(Brush gc, double much, double time) {
        if (much < 0.05) {
            return;
        }
        gc.setFill(HAIR);
        gc.setFillRule(FillRule.NON_ZERO);
        gc.beginPath();
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 5; i++) {
                int its = i * 7 + (side < 0 ? 3 : 61);
                double x = side * (21.5 + i * 3.7);
                double wide = 2.3 + 1.1 * Light.any(its);
                double length = (9 + 27 * Light.any(its + 1)) * much;
                double sway = side * (1.5 + 2.5 * Light.any(its + 2)) + 1.3 * Math.sin(time * 0.9 + i + side);
                // The one next to its face comes out of the others.
                double from = x + (i == 0 ? side * 5 : 0);
                gc.moveTo(from - wide, -7);
                gc.bezierCurveTo(x - wide, length * 0.25, x - wide * 0.7 + sway * 0.2, length * 0.7, x + sway, length);
                gc.bezierCurveTo(x + wide * 0.9 + sway * 0.4, length * 0.7, x + wide, length * 0.25, from + wide, -7);
                gc.closePath();
            }
        }
        gc.fill();
    }

    /**
     * Four long fingers over an edge.
     *
     * @param x    the middle of the hand, and {@code side} -1 for the left one
     * @param much how much of them is over it, from 0 to 1
     */
    static void hand(Brush gc, double x, int side, double much, double time) {
        if (much < 0.04) {
            return;
        }
        // Their shadows are one shape: each one more is to be worked out again in every frame.
        gc.beginPath();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 4; i++) {
                int which = side < 0 ? 3 - i : i;
                // One of them taps now and then.
                double beat = (time + which * 0.13) % 6.3;
                double lift = beat < 0.22 ? Math.sin(beat / 0.22 * Math.PI) * 3.4 : 0;
                double length = FINGERS[which] * much - lift;
                gc.save();
                gc.translate(x + (i - 1.5) * 8, -1.2 - lift * 0.4);
                gc.rotate(-(i - 1.5) * 3.4 - side * 2);
                if (pass == 0) {
                    gc.translate(1.6, 1.8);
                    finger(gc, length);
                } else {
                    gc.setFill(new LinearGradient(0, -7, 0, length, false, CycleMethod.NO_CYCLE, new Stop(0, SHADE), new Stop(0.26, BONE), new Stop(1, BONE.interpolate(SHADE, 0.55))));
                    gc.beginPath();
                    finger(gc, length);
                    gc.fill();
                    gc.setStroke(Color.web("#191512", 0.85));
                    gc.setLineWidth(0.9);
                    gc.stroke();
                    if (length > 9) {
                        gc.setLineWidth(0.7);
                        gc.beginPath();
                        gc.moveTo(-1.7, length * 0.34);
                        gc.lineTo(1.7, length * 0.34 + 0.4);
                        gc.moveTo(-1.4, length * 0.62);
                        gc.lineTo(1.4, length * 0.62 + 0.3);
                        gc.stroke();
                        gc.setFill(Color.web("#33251f"));
                        gc.fillOval(-1.55, length - 5.4, 3.1, 4.9);
                    }
                }
                gc.restore();
            }
            if (pass == 0) {
                gc.setFill(Color.gray(0, 0.38));
                gc.fill();
            }
        }
    }

    private static void finger(Brush gc, double length) {
        gc.moveTo(-3.1, 0);
        gc.bezierCurveTo(-3.4, -6.6, 3.4, -6.6, 3.1, 0);
        // It is thinner between its joints.
        gc.bezierCurveTo(2.7, length * 0.20, 3.3, length * 0.32, 2.6, length * 0.48);
        gc.bezierCurveTo(2.9, length * 0.62, 2.4, length * 0.80, 1.9, length * 0.94);
        gc.bezierCurveTo(1.4, length * 1.05, -1.4, length * 1.05, -1.9, length * 0.94);
        gc.bezierCurveTo(-2.4, length * 0.80, -2.9, length * 0.62, -2.6, length * 0.48);
        gc.bezierCurveTo(-3.3, length * 0.32, -2.7, length * 0.20, -3.1, 0);
        gc.closePath();
    }
}
