package com.kubo.ui;

import com.kubo.ui.look.Brush;

import javafx.scene.paint.Color;

/**
 * A folder, drawn in one hairline as everybody knows it: its tab, its body, its flap once open, a zip down its front
 * when it is an archive that opens like one. It is the only sign the lists of files have: what does not open is a
 * name at the end of its line, and its ending says what it is.
 */
public final class FolderSign {

    public enum State { CLOSED, OPEN, PACKED }

    /** Its size at the usual scale. */
    public static final double WIDE = 15;
    public static final double TALL = 11;

    private FolderSign() {
    }

    /**
     * @param left   where its left side stands
     * @param middle the line it is centred on
     * @param ground what it is drawn over, so that the lines behind it stop at its side
     */
    public static void draw(Brush gc, double left, double middle, double scale, Color colour, Color ground,
                            State state, double alpha) {
        if (alpha <= 0.01 || scale <= 0.05) {
            return;
        }
        double wide = Math.round(WIDE * scale);
        double tall = Math.round(TALL * scale);
        gc.setGlobalAlpha(alpha);
        gc.setLineDashes();
        gc.setLineWidth(1);
        gc.setStroke(colour);
        double x = Math.floor(left) + 0.5;
        if (wide < 6) {
            // Too far away for a shape: the end of the line, a little brighter.
            gc.strokeLine(x, Math.floor(middle) + 0.5, x + Math.max(2, wide), Math.floor(middle) + 0.5);
            return;
        }
        gc.save();
        // Written with characters, one as small as this falls to pieces.
        gc.fine();
        double y = Math.floor(middle - tall / 2) + 0.5;
        double tab = Math.round(wide * 0.4);
        double step = Math.max(1, Math.round(tall * 0.18));
        double right = x + wide;
        double foot = y + tall;
        double[] xs = {x, x + tab, x + tab + step, right, right, x};
        double[] ys = {y, y, y + step, y + step, foot, foot};
        gc.setFill(ground);
        gc.fillPolygon(xs, ys, 6);
        gc.strokePolygon(xs, ys, 6);
        if (state == State.OPEN) {
            double flap = y + Math.round(tall * 0.42);
            double lean = Math.max(2, Math.round(wide * 0.2));
            double[] fx = {x, x + lean, right + lean, right};
            double[] fy = {foot, flap, flap, foot};
            gc.setFill(ground);
            gc.fillPolygon(fx, fy, 4);
            gc.setGlobalAlpha(alpha * 0.45);
            gc.setFill(colour);
            gc.fillPolygon(fx, fy, 4);
            gc.setGlobalAlpha(alpha);
            gc.strokePolygon(fx, fy, 4);
        } else if (state == State.PACKED) {
            double zip = x + Math.round(wide * 0.62);
            for (double at = y + step + 2; at < foot - 0.5; at += 2) {
                boolean even = Math.round((at - y) / 2) % 2 == 0;
                gc.strokeLine(even ? zip : zip + 1.5, at, even ? zip + 0.5 : zip + 2, at);
            }
        }
        gc.restore();
    }
}
