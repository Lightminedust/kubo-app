package com.kubo.ui.look;

import javafx.scene.paint.Paint;
import javafx.scene.shape.FillRule;

/** The logo of Kubo, a K and its cursor: drawn, or asked what is inside of it. Its own measure is 716 for the height of the letter. */
final class Mark {

    static final double TALL = 716;
    static final double CURSOR = 690;
    static final double WIDE = 1210;
    static final double CURSOR_TALL = 180;
    /** The outline of the letter from its left foot, up being negative. */
    static final double[][] LETTER = {{0, 0}, {0, -716}, {145, -716}, {145, -398}, {437, -716}, {631, -716}, {362, -438}, {646, 0}, {459, 0}, {262, -334}, {145, -215}, {145, 0}};

    /** Where one stands: its left foot, and how large it is. */
    record At(double left, double foot, double k) {

        double x(double units) {
            return left + units * k;
        }

        double y(double units) {
            return foot + units * k;
        }

        double wide() {
            return WIDE * k;
        }

        double tall() {
            return TALL * k;
        }
    }

    private Mark() {
    }

    /** In the middle of the free part, taking this share of its width. */
    static At in(Ground ground, double share) {
        double k = Math.min(ground.wide() * share / WIDE, ground.tall() * 0.62 / TALL);
        return new At(Math.round(ground.cx() - WIDE * k / 2), Math.round(ground.cy() + TALL * k / 2), k);
    }

    static void letter(Brush gc, At at, Paint paint) {
        gc.save();
        gc.translate(at.left(), at.foot());
        gc.scale(at.k(), at.k());
        gc.setFillRule(FillRule.NON_ZERO);
        gc.setFill(paint);
        gc.beginPath();
        for (int i = 0; i < LETTER.length; i++) {
            if (i == 0) {
                gc.moveTo(LETTER[i][0], LETTER[i][1]);
            } else {
                gc.lineTo(LETTER[i][0], LETTER[i][1]);
            }
        }
        gc.closePath();
        gc.fill();
        gc.restore();
    }

    /** Both of them with their corners round; one that has no colour is left out. */
    static void rounded(Brush gc, At at, double r, Paint letter, Paint cursor) {
        gc.save();
        gc.translate(at.left(), at.foot());
        gc.scale(at.k(), at.k());
        gc.setFillRule(FillRule.NON_ZERO);
        if (letter != null) {
            gc.setFill(letter);
            gc.beginPath();
            gc.moveTo(LETTER[0][0], (LETTER[0][1] + LETTER[1][1]) / 2);
            for (int i = 1; i <= LETTER.length; i++) {
                double[] its = LETTER[i % LETTER.length];
                double[] next = LETTER[(i + 1) % LETTER.length];
                gc.arcTo(its[0], its[1], next[0], next[1], r);
            }
            gc.closePath();
            gc.fill();
        }
        if (cursor != null) {
            gc.setFill(cursor);
            gc.beginPath();
            gc.moveTo(CURSOR, -CURSOR_TALL / 2);
            gc.arcTo(CURSOR, -CURSOR_TALL, WIDE, -CURSOR_TALL, r);
            gc.arcTo(WIDE, -CURSOR_TALL, WIDE, 0, r);
            gc.arcTo(WIDE, 0, CURSOR, 0, r);
            gc.arcTo(CURSOR, 0, CURSOR, -CURSOR_TALL, r);
            gc.closePath();
            gc.fill();
        }
        gc.restore();
    }

    static void cursor(Brush gc, At at, Paint paint) {
        gc.setFill(paint);
        gc.fillRect(at.x(CURSOR), at.y(-CURSOR_TALL), (WIDE - CURSOR) * at.k(), CURSOR_TALL * at.k());
    }

    /** What is there, in its own measure: 1 the letter, 2 the cursor, 0 nothing. */
    static int inside(double x, double y) {
        if (y > 0 || y < -TALL || x < 0 || x > WIDE) {
            return 0;
        }
        if (x >= CURSOR) {
            return y >= -CURSOR_TALL ? 2 : 0;
        }
        boolean in = false;
        for (int i = 0, j = LETTER.length - 1; i < LETTER.length; j = i++) {
            double[] a = LETTER[i];
            double[] b = LETTER[j];
            if (a[1] > y != b[1] > y && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) {
                in = !in;
            }
        }
        return in ? 1 : 0;
    }
}
