package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.Arrays;

/**
 * The cat of its look: black in a white line, like the panes, with a collar in the colour of the theme. It follows the pointer with its eyes,
 * dozes off when nobody comes, and likes to be stroked. Its own measure is 131 from its feet to its ears.
 */
final class Cat {

    private static final Color LINE = Color.web("#f7f6f3");
    private static final Color NIGHT = Color.web("#0b0b0c");
    private static final Color ROSE = Color.web("#ff9fb4");
    private static final LinearGradient FUR = new LinearGradient(0, -130, 0, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#2b2b31")),
            new Stop(0.55, Color.web("#1a1a1d")), new Stop(1, Color.web("#131315")));
    private static final Color TAIL = Color.web("#151517");
    /** How thick the line around it is; on a small one it stays as thick as that of a pane. */
    private static final double THICK = 2.6;
    static final double LEAST = 1.8;
    /** Half the outline of its head, from the chin to the middle of its top: the points of its curves. */
    private static final double[][] HEAD = {{0, -55}, {21, -55}, {41, -62}, {41, -81}, {41, -90}, {37, -95}, {36, -103}, {35.2, -110}, {36, -118}, {34.8, -125.4}, {34, -130.4},
            {30.6, -131.4}, {27.4, -128.6}, {21.6, -123.4}, {16.6, -117.6}, {13, -112}, {8.6, -113.2}, {4.4, -113.6}, {0, -113.6}};
    /** Which of these go with the tip of its ear. */
    private static final int TIP = 8;
    private static final int TIP_END = 13;
    /** How long it stays awake once the pointer rests, and happy once it was stroked. */
    private static final double AWAKE = 9;
    private static final double HAPPY = 1.6;

    private double toX;
    private double toY;
    private boolean moved;
    private double seen = -100;
    private double stroked = -100;
    private double open;
    private double headX;
    private double headY;
    private double before;
    private Saying.Mood said;
    private double thick = THICK;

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

    private boolean happy(double time) {
        return time - stroked < HAPPY;
    }

    private boolean awake(double time) {
        return said != null && said != Saying.Mood.CALM || time - seen < AWAKE;
    }

    /** Its middle is at {@code x}, and the middle of its eyes at {@code eyes} from there on in its own measure. */
    private void live(double x, double foot, double s, double eyes, double top, double time) {
        double itsX = (toX - x) / s;
        double itsY = (toY - foot) / s;
        if (moved) {
            moved = false;
            seen = time;
            if (Math.abs(itsX) < 44 && itsY > top && itsY < 6) {
                stroked = time;
            }
        }
        double passed = Math.max(0, Math.min(0.2, time - before));
        before = time;
        if (said != null && said != Saying.Mood.CALM && time - seen > AWAKE * 0.5) {
            // It looks at what it says.
            itsX = -6;
            itsY = eyes - 150;
        }
        // Where nothing moves it is awake or asleep at once.
        double fast = passed == 0 ? 1 : 1 - Math.exp(-passed * 7);
        boolean awake = awake(time);
        open += ((awake && !happy(time) ? 1 : 0) - open) * fast;
        double far = Math.max(1, Math.hypot(itsX, itsY - eyes));
        double much = awake ? Math.min(1, far / 90) / far : 0;
        headX += (itsX * much - headX) * fast;
        headY += ((itsY - eyes) * much - headY) * fast;
    }

    /**
     * Sitting there, its tail over the edge.
     *
     * @param x     its middle, {@code foot} what it sits on, and {@code s} how large it is
     * @param least how thick the line around it is at least, as it is seen
     */
    void sit(Brush gc, double x, double foot, double s, double least, Color ink, double time) {
        live(x, foot, s, -82, -134, time);
        gc.save();
        gc.translate(x, foot);
        gc.scale(s, s);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        thick = Math.max(THICK, least / s);
        double breath = Math.sin(time * 1.6);
        body(gc, breath, time);
        gc.save();
        // Its head hangs a little while it sleeps.
        gc.translate(headX * 1.6, headY * 1.2 - breath * 0.5 + 3.4 * (1 - open) * (happy(time) ? 0 : 1) + (happy(time) ? Math.sin(time * 9) * 0.7 : 0));
        gc.translate(0, -58);
        gc.rotate(headX * 3.2);
        gc.translate(0, 58);
        collar(gc, ink, time);
        head(gc, time);
        gc.restore();
        if (happy(time)) {
            hearts(gc, 0, -138, time);
        } else if (!awake(time) && said == null) {
            sleep(gc, time);
        }
        gc.restore();
    }

    /** Behind an edge, looking over it with its paws on it, and the end of its tail beside. */
    void peek(Brush gc, double x, double edge, double s, double time) {
        live(x, edge, s, -20, -72, time);
        gc.save();
        gc.translate(x, edge);
        gc.scale(s, s);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        thick = Math.max(THICK, LEAST / s);
        gc.save();
        gc.beginPath();
        gc.rect(-80, -120, 220, 120);
        gc.clip();
        // Up behind the edge, and its end turns over.
        double[][] tail = tail(84, 12, 76, time, (k, sway) -> -104 + 38 * Light.soft(k / 0.5) + 150 * Light.soft((k - 0.52) / 0.5) + (2 + 13 * k) * sway);
        line(gc, tail, 0, 10 + 2 * thick, LINE);
        line(gc, tail, 0, 10, TAIL);
        gc.translate(headX * 1.6, 61 + 9 * (1 - open) * (happy(time) ? 0 : 1) + headY - Math.sin(time * 1.6) * 0.6 + (happy(time) ? Math.sin(time * 9) * 0.8 : 0));
        gc.translate(0, -58);
        gc.rotate(headX * 3);
        gc.translate(0, 58);
        head(gc, time);
        gc.restore();
        for (int side = -1; side <= 1; side += 2) {
            paw(gc, side * 50);
        }
        if (happy(time)) {
            hearts(gc, 0, -76, time);
        }
        gc.restore();
    }

    private void paw(Brush gc, double x) {
        gc.beginPath();
        gc.moveTo(x - 8.5, -1);
        gc.bezierCurveTo(x - 9, -10, x + 9, -10, x + 8.5, -1);
        gc.lineTo(x + 8.5, 6);
        gc.bezierCurveTo(x + 8.5, 14.5, x - 8.5, 14.5, x - 8.5, 6);
        gc.closePath();
        gc.setStroke(LINE);
        gc.setLineWidth(2 * thick);
        gc.stroke();
        gc.setFill(TAIL);
        gc.fill();
    }

    private interface Bend {
        /** Which way it goes after this share of it, in degrees, 0 being to the right and 90 down; {@code sway} from -1 to 1. */
        double at(double k, double sway);
    }

    /** A tail that is swung: each piece of it follows the one before. */
    private double[][] tail(double x, double y, double length, double time, Bend bend) {
        int pieces = 36;
        double[] xs = new double[pieces + 1];
        double[] ys = new double[pieces + 1];
        xs[0] = x;
        ys[0] = y;
        double speed = happy(time) ? 4.2 : 1.1;
        for (int i = 1; i <= pieces; i++) {
            double k = i / (double) pieces;
            double angle = Math.toRadians(bend.at(k, Math.sin(time * speed - k * 2.6)));
            xs[i] = xs[i - 1] + length / pieces * Math.cos(angle);
            ys[i] = ys[i - 1] + length / pieces * Math.sin(angle);
        }
        return new double[][]{xs, ys};
    }

    private static void line(Brush gc, double[][] tail, int from, double wide, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(wide);
        double[] xs = Arrays.copyOfRange(tail[0], from, tail[0].length);
        gc.strokePolyline(xs, Arrays.copyOfRange(tail[1], from, tail[1].length), xs.length);
    }

    private void body(Brush gc, double breath, double time) {
        // Out of its back, over the edge and down; its end turns up.
        double[][] tail = tail(22, -9, 85, time, (k, sway) -> -8 + 98 * Light.soft(k / 0.42) + 26 * Math.sin(Math.PI * Math.max(0, Math.min(1, (k - 0.35) / 0.45)))
                - 122 * Light.soft((k - 0.66) / 0.42) + (4 + 15 * k) * sway);
        line(gc, tail, 0, 10.5 + 2 * thick, LINE);
        gc.save();
        gc.scale(1 + breath * 0.006, 1 + breath * 0.010);
        gc.beginPath();
        gc.moveTo(-17, -62);
        gc.bezierCurveTo(-22, -49, -32, -32, -32, -14);
        gc.bezierCurveTo(-32, -4, -27, 0, -19, 0);
        gc.lineTo(19, 0);
        gc.bezierCurveTo(27, 0, 32, -4, 32, -14);
        gc.bezierCurveTo(32, -32, 22, -49, 17, -62);
        gc.closePath();
        gc.setStroke(LINE);
        gc.setLineWidth(2 * thick);
        gc.stroke();
        gc.setFill(FUR);
        gc.fill();
        gc.restore();
        line(gc, tail, 0, 10.5, TAIL);
        // Its two front legs.
        gc.setStroke(LINE);
        gc.setLineWidth(1.8);
        gc.strokeLine(0, -22, 0, -1);
        for (int side = -1; side <= 1; side += 2) {
            gc.beginPath();
            gc.moveTo(side * 16.5, -1);
            gc.bezierCurveTo(side * 17.5, -8, side * 12, -10, side * 8, -9);
            gc.stroke();
        }
    }

    private static void collar(Brush gc, Color ink, double time) {
        gc.setStroke(ink.getSaturation() < 0.12 ? ROSE : ink);
        gc.setLineWidth(6.5);
        gc.beginPath();
        gc.moveTo(-17.5, -56);
        gc.bezierCurveTo(-8, -48.5, 8, -48.5, 17.5, -56);
        gc.stroke();
        gc.setFill(LINE);
        gc.fillRect(-3.4 + Math.sin(time * 1.6) * 0.3, -50.5, 6.8, 6.8);
    }

    /** The outline of its head; {@code left} and {@code right} are how far each ear is turned. */
    private static void outline(Brush gc, double left, double right) {
        gc.beginPath();
        gc.moveTo(HEAD[0][0], HEAD[0][1]);
        for (int i = 1; i < HEAD.length; i += 3) {
            gc.bezierCurveTo(x(i, right), HEAD[i][1], x(i + 1, right), HEAD[i + 1][1], x(i + 2, right), HEAD[i + 2][1]);
        }
        for (int i = HEAD.length - 1; i > 0; i -= 3) {
            gc.bezierCurveTo(-x(i - 1, left), HEAD[i - 1][1], -x(i - 2, left), HEAD[i - 2][1], -x(i - 3, left), HEAD[i - 3][1]);
        }
        gc.closePath();
    }

    private static double x(int point, double turned) {
        return HEAD[point][0] + (point >= TIP && point <= TIP_END ? turned : 0);
    }

    private void head(Brush gc, double time) {
        // Now and then one of its ears hears something.
        double beat = time % 13.4;
        double left = beat < 0.36 ? 3.4 * Math.sin(beat / 0.36 * Math.PI) : 0;
        double right = beat > 7.1 && beat < 7.5 ? 3.4 * Math.sin((beat - 7.1) / 0.4 * Math.PI) : 0;
        outline(gc, left, right);
        gc.setStroke(LINE);
        gc.setLineWidth(2 * thick);
        gc.stroke();
        gc.setFill(FUR);
        gc.fill();
        gc.setFill(ROSE);
        for (int side = -1; side <= 1; side += 2) {
            double tip = side < 0 ? left : right;
            gc.beginPath();
            gc.moveTo(side * 31.2, -105.6);
            gc.bezierCurveTo(side * 31, -112, side * (31.6 + tip), -118, side * (31 + tip), -123.4);
            gc.bezierCurveTo(side * (26 + tip), -118.8, side * 21.4, -113.8, side * 18.2, -108.8);
            gc.quadraticCurveTo(side * 25, -106, side * 31.2, -105.6);
            gc.fill();
        }
        face(gc, headX * 1.8, headY * 1.4, time);
    }

    private void face(Brush gc, double x, double y, double time) {
        gc.setStroke(LINE);
        gc.setLineWidth(1.5);
        for (int side = -1; side <= 1; side += 2) {
            gc.strokeLine(side * 35 + x * 0.5, -76.4, side * 51 + x * 0.5, -79.6);
            gc.strokeLine(side * 35.4 + x * 0.5, -70.8, side * 50 + x * 0.5, -69.2);
        }
        gc.setFill(ROSE.deriveColor(0, 1, 1, 0.75));
        gc.fillOval(-34 + x, -74 + y, 10.5, 5.6);
        gc.fillOval(23.5 + x, -74 + y, 10.5, 5.6);
        for (int side = -1; side <= 1; side += 2) {
            eye(gc, side * 18.5 + x, -82 + y, time);
        }
        gc.setFill(ROSE);
        gc.beginPath();
        gc.moveTo(-3.6 + x, -73.4 + y);
        gc.bezierCurveTo(-2 + x, -74.6 + y, 2 + x, -74.6 + y, 3.6 + x, -73.4 + y);
        gc.bezierCurveTo(3.2 + x, -71 + y, 1.4 + x, -69.6 + y, x, -69.3 + y);
        gc.bezierCurveTo(-1.4 + x, -69.6 + y, -3.2 + x, -71 + y, -3.6 + x, -73.4 + y);
        gc.fill();
        gc.setStroke(LINE);
        gc.setLineWidth(1.7);
        gc.beginPath();
        gc.moveTo(-6.8 + x, -66.8 + y);
        gc.bezierCurveTo(-5.4 + x, -64 + y, -1 + x, -64 + y, x, -67.6 + y);
        gc.bezierCurveTo(1 + x, -64 + y, 5.4 + x, -64 + y, 6.8 + x, -66.8 + y);
        gc.stroke();
    }

    private void eye(Brush gc, double x, double y, double time) {
        double much = open * (time % 4.6 < 0.13 ? 0.1 : 1);
        if (happy(time) || much < 0.2) {
            double way = happy(time) ? -1 : 1;
            gc.setStroke(LINE);
            gc.setLineWidth(2.8);
            gc.beginPath();
            gc.moveTo(x - 7.6, y + 1 - way * 2);
            gc.quadraticCurveTo(x, y + 1 + way * 8.6, x + 7.6, y + 1 - way * 2);
            gc.stroke();
            return;
        }
        gc.setFill(LINE);
        gc.fillOval(x - 9.6, y - 10.2 * much, 19.2, 20.4 * much);
        double px = x + headX * 1.9;
        double py = y + headY * 1.2;
        gc.setFill(NIGHT);
        gc.fillOval(px - 7, py - 8.4 * much, 14, 16.8 * much);
        if (much > 0.6) {
            gc.setFill(Color.WHITE);
            gc.fillOval(px - 5, py - 6.4, 6, 6.6);
            gc.fillOval(px + 1.5, py + 2.4, 3, 3);
        }
    }

    private static void sleep(Brush gc, double time) {
        for (int i = 0; i < 3; i++) {
            double at = (time * 0.22 + i / 3.0) % 1;
            double much = Light.soft(Math.min(at * 5, (1 - at) * 2.6));
            gc.setFill(Color.gray(1, 0.8 * much));
            gc.setFont(FineSigns.plain(12 + at * 13));
            gc.fillText("z", 40 + at * 26 + Math.sin(at * 7 + i) * 3, -122 - at * 52);
        }
    }

    private void hearts(Brush gc, double x, double y, double time) {
        double much = Light.soft(Math.min(1, (HAPPY - time + stroked) * 2));
        for (int i = 0; i < 4; i++) {
            double at = (time * 0.7 + i / 4.0) % 1;
            double itsX = x - 33 + i * 22 + Math.sin(at * 6 + i * 2) * 5;
            double itsY = y - at * 44;
            double r = 5 * Light.soft(Math.min(at * 6, 1));
            gc.setFill(ROSE.deriveColor(0, 1.1, 1, much * Light.soft((1 - at) * 2.4)));
            gc.beginPath();
            gc.moveTo(itsX, itsY + r * 1.5);
            gc.bezierCurveTo(itsX - r * 2.2, itsY, itsX - r * 1.1, itsY - r * 1.5, itsX, itsY - r * 0.4);
            gc.bezierCurveTo(itsX + r * 1.1, itsY - r * 1.5, itsX + r * 2.2, itsY, itsX, itsY + r * 1.5);
            gc.fill();
        }
    }
}
