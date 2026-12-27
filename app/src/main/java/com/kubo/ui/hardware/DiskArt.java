package com.kubo.ui.hardware;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.Smart;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

/**
 * What a disk has inside, at the left of its box as if the lid was off: a platter and the arm that reads it, or
 * chips behind the contacts it is plugged by. The box around is its case, and the words in it its label.
 *
 * <p>As in the machine, the platter turns for as long as the disk is on, and stands still, its arm beside it, only
 * when the disk sleeps. The arm goes from track to track and the chips light up while it works. What the disk has lost
 * is red where it is lost.
 */
final class DiskArt {

    /** Every drawing is made for a box this tall, and shrinks with it. */
    private static final double TALL = 62;
    private static final double WORDS = 61;
    private static final Color BAD = KuboCard.terminal(KuboCard.RED);
    private static final Color DOUBT = KuboCard.terminal(KuboCard.AMBER);

    // The platter, and the corner its arm turns around.
    private static final double X = 31;
    private static final double Y = 31;
    private static final double R = 22.5;
    private static final double HUB = 7;
    private static final double PIVOT_X = 10;
    private static final double PIVOT_Y = 52;
    private static final double ARM = 27;
    /** Degrees a second: slow enough to see it turn. */
    private static final double SPEED = 70;

    /**
     * How a disk is.
     *
     * @param works  it reads or writes now
     * @param asleep its platter is stopped
     * @param lost   how many pieces of it cannot be used any more
     * @param cable  errors come from the way to it, not from it
     */
    record Life(boolean works, boolean asleep, long lost, boolean cable) {

        /** From how many errors on its cable on it is more than a start gone wrong. */
        static final int CABLE = 100;

        /** @param smart what the disk says of itself, or null while it is not read */
        static Life of(Hardware.Pace pace, Smart smart) {
            if (smart == null) {
                return new Life(pace.moving(), false, 0, false);
            }
            long lost = 0;
            boolean cable = false;
            for (Smart.Sign sign : smart.signs()) {
                switch (sign.clue()) {
                    case UNREADABLE, REPLACED, UNREPAIRED -> lost += sign.count();
                    case CABLE -> cable = sign.count() >= CABLE;
                    default -> { }
                }
            }
            // It said it slept when it was asked: one that works since was woken.
            return new Life(pace.moving(), smart.verdict() == Smart.Verdict.ASLEEP && !pace.moving(),
                    smart.verdict() == Smart.Verdict.FAILING ? Math.max(1, lost) : lost, cable);
        }

        /** Enough marks to see how bad it is, never so many that the platter is gone. */
        int marks() {
            return lost <= 0 ? 0 : (int) Math.min(14, Math.round(2 + 3.2 * Math.log10(lost)));
        }
    }

    private final GraphicsContext gc;
    private final Color colour;
    private final Life life;
    private final double t;
    private final double line;

    private DiskArt(GraphicsContext gc, Color colour, Life life, double t, double line) {
        this.gc = gc;
        this.colour = colour;
        this.life = life;
        this.t = t;
        this.line = line;
    }

    /** Where the words of a box this tall start, from its left. */
    static double wide(double tall) {
        return WORDS * tall / TALL;
    }

    /**
     * @param x    the left of the box
     * @param tall how tall the box is
     * @param t    seconds, for what moves in it
     */
    static void draw(GraphicsContext gc, Hardware.Kind kind, double x, double y, double tall, Color colour, Life life,
                     double t) {
        double scale = tall / TALL;
        gc.save();
        // On whole pixels: the lines are one pixel wide, and stay sharp.
        gc.translate(Math.round(x), Math.round(y));
        gc.scale(scale, scale);
        DiskArt art = new DiskArt(gc, colour, life, t, 1 / scale);
        switch (kind) {
            case HDD -> {
                art.plug(12);
                art.platter();
            }
            case SSD -> {
                art.plug(12);
                art.chips();
            }
            case NVME -> art.stick();
            case CARD -> art.card();
            case USB -> art.key();
            case VIRTUAL -> art.ghost();
        }
        gc.restore();
    }

    private static Color faded(Color colour, double opacity) {
        return colour.deriveColor(0, 1, 1, opacity);
    }

    private void pen(double opacity, double width) {
        gc.setStroke(faded(colour, opacity));
        gc.setLineWidth(width * line);
    }

    private void ring(double x, double y, double r) {
        gc.strokeOval(x - r, y - r, 2 * r, 2 * r);
    }

    private void disc(double x, double y, double r, Color fill) {
        gc.setFill(fill);
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
    }

    /** What it is plugged in, on the edge the line of the machine comes to. */
    private void plug(double tall) {
        gc.setFill(life.cable() ? DOUBT : colour);
        gc.fillRoundRect(-2.5 * line, Y - tall / 2, 4 * line, tall, 2 * line, 2 * line);
    }

    // A platter

    private void platter() {
        double turn = life.asleep() ? 28 : t * SPEED % 360;
        disc(X, Y, R, faded(colour, 0.12));
        if (!life.asleep()) {
            // It is a mirror: light crosses it, wide and soft, then narrow and bright.
            for (double wide : new double[]{58, 36, 16}) {
                gc.setFill(faded(colour, 0.12));
                for (int side = 0; side < 2; side++) {
                    gc.fillArc(X - R, Y - R, 2 * R, 2 * R, turn - wide / 2 + side * 180, wide, ArcType.ROUND);
                }
            }
        }
        pen(1, 1.1);
        ring(X, Y, R);
        pen(0.3, 0.7);
        ring(X, Y, R - 3);
        gc.setFill(BAD);
        for (int i = 0; i < life.marks(); i++) {
            double angle = Math.toRadians(turn) - noise(i * 3 + 1) * 2 * Math.PI;
            double far = HUB + 3 + noise(i * 3 + 2) * (R - HUB - 6);
            double size = 2.4 * Math.sqrt(line);
            gc.fillRect(X + Math.cos(angle) * far - size / 2, Y - Math.sin(angle) * far - size / 2, size, size);
        }
        disc(X, Y, HUB, Flow.WELL);
        pen(1, 1.1);
        ring(X, Y, HUB);
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(turn + i * 60);
            disc(X + Math.cos(angle) * 4.2, Y - Math.sin(angle) * 4.2, 0.8, faded(colour, 0.8));
        }
        arm();
    }

    /** From its corner to the track it reads; beside the platter while the disk sleeps. */
    private void arm() {
        double centre = Math.atan2(Y - PIVOT_Y, X - PIVOT_X);
        double from = Math.toRadians(17);
        double to = Math.toRadians(36);
        double angle = centre + (life.asleep() ? Math.toRadians(54) : life.works() ? from + (to - from) * track(t)
                : Math.toRadians(25));
        double dx = Math.cos(angle);
        double dy = Math.sin(angle);
        double end = ARM * 0.86;
        double[] xs = {PIVOT_X - dy * 5, PIVOT_X + dx * end - dy, PIVOT_X + dx * end + dy, PIVOT_X + dy * 5};
        double[] ys = {PIVOT_Y + dx * 5, PIVOT_Y + dy * end + dx, PIVOT_Y + dy * end - dx, PIVOT_Y - dx * 5};
        gc.setFill(Flow.WELL);
        gc.fillPolygon(xs, ys, 4);
        gc.setFill(faded(colour, 0.35));
        gc.fillPolygon(xs, ys, 4);
        pen(1, 1);
        gc.strokePolygon(xs, ys, 4);
        disc(PIVOT_X + dx * ARM, PIVOT_Y + dy * ARM, (life.works() ? 1.9 : 1.5) * Math.sqrt(line),
                life.works() ? colour.interpolate(Color.WHITE, 0.7) : colour);
        disc(PIVOT_X, PIVOT_Y, 5, Flow.WELL);
        ring(PIVOT_X, PIVOT_Y, 5);
        disc(PIVOT_X, PIVOT_Y, 1.8, colour);
    }

    /** Which track the arm is on, 0 to 1: it goes to one, stays there a moment, goes to another. */
    private static double track(double t) {
        double turn = Math.floor(t / 0.9);
        double way = Math.min(1, (t / 0.9 - turn) * 3);
        return noise(turn) + (noise(turn + 1) - noise(turn)) * way * way * (3 - 2 * way);
    }

    /** The same number every time for the same one, anywhere between 0 and 1. */
    private static double noise(double of) {
        double wave = Math.sin(of * 12.9898 + 4.1414) * 43758.5453;
        return wave - Math.floor(wave);
    }

    /** The disk of a virtual machine: the same thing, that nobody can hold. */
    private void ghost() {
        pen(0.8, 1);
        gc.setLineDashes(3, 3.6);
        ring(X, Y, R);
        ring(X, Y, HUB);
        gc.setLineDashes();
        disc(X, Y, 1.4, colour);
    }

    // Chips

    private void chips() {
        for (int i = 0; i < 4; i++) {
            chip(12.5 + i % 2 * 22, 13.5 + i / 2 * 19, 18, 15, i);
        }
    }

    private void stick() {
        plug(46);
        gc.setFill(faded(colour, 0.7));
        for (int i = 0; i < 15; i++) {
            if (i < 10 || i > 11) {
                gc.fillRect(3, 9 + i * 3, 4, 1);
            }
        }
        chip(12.5, 24.5, 13, 13, 0);
        chip(33.5, 12.5, 20, 15, 1);
        chip(33.5, 34.5, 20, 15, 2);
        pen(0.5, 0.8);
        for (int way = -1; way <= 1; way += 2) {
            gc.strokePolyline(new double[]{25.5, 29.5, 29.5, 33.5}, new double[]{31 + way * 3, 31 + way * 3,
                    31 + way * 11, 31 + way * 11}, 4);
        }
    }

    private void card() {
        plug(34);
        gc.setFill(faded(colour, 0.7));
        for (int i = 0; i < 7; i++) {
            gc.fillRect(5, 15 + i * 5, 12, 3);
        }
        chip(24.5, 14.5, 28, 33, 0);
    }

    private void key() {
        gc.setFill(Flow.WELL);
        gc.fillRect(-6.5, 20.5, 20, 21);
        gc.setFill(faded(colour, 0.12));
        gc.fillRect(-6.5, 20.5, 20, 21);
        pen(1, 1);
        gc.strokeRect(-6.5, 20.5, 20, 21);
        gc.setFill(faded(colour, 0.8));
        gc.fillRect(1, 24, 5, 5);
        gc.fillRect(1, 33, 5, 5);
        chip(24.5, 14.5, 28, 33, 0);
    }

    /** One chip; the first one carries what the disk has lost. */
    private void chip(double x, double y, double wide, double tall, int which) {
        Color own = which == 0 && life.lost() > 0 ? BAD : colour;
        double light = life.works() ? Math.pow(Math.max(0, Math.sin(t * 4 - which * 1.3)), 3) : 0;
        gc.setFill(faded(own, (own == colour ? 0.13 : 0.3) + 0.45 * light));
        gc.fillRect(x, y, wide, tall);
        gc.setStroke(own);
        gc.setLineWidth(line);
        gc.strokeRect(x, y, wide, tall);
        gc.setFill(faded(own, 0.75));
        gc.fillOval(x + 2.6, y + 2.6, 2 * Math.sqrt(line), 2 * Math.sqrt(line));
        gc.setFill(faded(own, 0.4));
        gc.fillRect(x + 3, y + tall - 4, wide - 9, line);
        if (tall > 14) {
            gc.fillRect(x + 3, y + tall - 7, wide - 6, line);
        }
    }
}
