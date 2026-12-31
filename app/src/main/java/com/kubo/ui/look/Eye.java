package com.kubo.ui.look;

import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/** An eye of the dark look, on a sign or by itself: open and looking somewhere, or shut. */
final class Eye {

    private static final Color WHITE = Color.web("#f4efe2");
    private static final Color LID = Color.web("#0b0c0c");

    private Eye() {
    }

    /**
     * @param half  half of how wide it is
     * @param open  from 0 to 1
     * @param lookX where it looks, from -1 to 1, and {@code lookY}
     * @param iris  the colour around its pupil
     */
    static void draw(Brush gc, double x, double y, double half, double open, double lookX, double lookY, Color iris, Color lid) {
        double tall = half * 0.74 * Math.max(0, Math.min(1, open));
        gc.save();
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        double line = Math.max(0.8, half * 0.17);
        if (open < 0.12) {
            // Shut: the lid hangs, and its lashes under it.
            gc.setStroke(lid);
            gc.setLineWidth(line);
            gc.beginPath();
            gc.moveTo(x - half, y);
            gc.quadraticCurveTo(x, y + half * 0.72, x + half, y);
            gc.stroke();
            if (half > 3.4) {
                gc.setLineWidth(line * 0.75);
                for (int i = -1; i <= 1; i++) {
                    double k = i * 0.52;
                    double foot = y + half * 0.36 * (1 - k * k);
                    gc.strokeLine(x + k * half, foot, x + k * half * 1.32, foot + half * 0.34);
                }
            }
            gc.restore();
            return;
        }
        almond(gc, x, y, half, tall);
        gc.setFill(WHITE);
        gc.fill();
        gc.save();
        almond(gc, x, y, half, tall);
        gc.clip();
        double r = half * 0.50;
        double px = x + lookX * half * 0.42;
        double py = y + lookY * tall * 0.34;
        gc.setFill(iris);
        gc.fillOval(px - r, py - r, 2 * r, 2 * r);
        gc.setFill(LID);
        gc.fillOval(px - r * 0.52, py - r * 0.52, r * 1.04, r * 1.04);
        if (half > 5) {
            gc.setFill(Color.gray(1, 0.9));
            gc.fillOval(px - r * 0.55, py - r * 0.62, r * 0.36, r * 0.36);
        }
        gc.restore();
        almond(gc, x, y, half, tall);
        gc.setStroke(lid);
        gc.setLineWidth(line);
        gc.stroke();
        gc.restore();
    }

    private static void almond(Brush gc, double x, double y, double half, double tall) {
        gc.beginPath();
        gc.moveTo(x - half, y);
        gc.quadraticCurveTo(x, y - tall * 2, x + half, y);
        gc.quadraticCurveTo(x, y + tall * 2, x - half, y);
        gc.closePath();
    }

    /** Light on something round, from the upper left. */
    static RadialGradient round(double x, double y, double r, Color light, Color dark) {
        return new RadialGradient(0, 0, x - r * 0.3, y - r * 0.35, r * 1.45, false, CycleMethod.NO_CYCLE, new Stop(0, light), new Stop(0.55, light.interpolate(dark, 0.16)), new Stop(1, dark));
    }
}
