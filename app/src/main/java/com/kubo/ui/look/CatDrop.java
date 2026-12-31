package com.kubo.ui.look;

import javafx.geometry.Rectangle2D;
import javafx.scene.paint.Color;

/** The logo in black and white, and a black cat sitting on its cursor with its tail over the edge. */
final class CatDrop implements Backdrop {

    private static final double SHARE = 0.68;
    private static final Color NIGHT = Color.web("#0b0b0c");
    private static final Color WHITE = Color.web("#f7f6f3");

    private final Cat cat = new Cat();

    @Override
    public void still(Brush gc, Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        sky(gc, ground);
        Mark.letter(gc, at, WHITE);
        Mark.cursor(gc, at, ground.ink());
        Light.grain(gc, ground);
    }

    private static void sky(Brush gc, Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        gc.setFill(NIGHT);
        gc.fillRect(0, 0, ground.w(), ground.h());
        Light.round(gc, at.x(950), at.y(-300), ground.w() * 0.5, Color.WHITE, 0.10);
        // Small crosses.
        for (int i = 0; i < 46; i++) {
            cross(gc, Light.any(i * 3 + 1) * ground.w(), Light.any(i * 3 + 2) * ground.h(), 1.6 + 2.4 * Light.any(i * 3 + 3), 0.10 + 0.22 * Light.any(i * 5));
        }
    }

    /** Between panes a cat would be cut into pieces. */
    @Override
    public void far(Brush gc, Ground ground) {
        sky(gc, ground);
    }

    private static void cross(Brush gc, double x, double y, double r, double much) {
        gc.setStroke(Color.gray(1, much));
        gc.setLineWidth(1);
        double cx = Math.round(x) + 0.5;
        double cy = Math.round(y) + 0.5;
        gc.strokeLine(cx - r, cy, cx + r, cy);
        gc.strokeLine(cx, cy - r, cx, cy + r);
    }

    /** The cursor is 150 long in the measure of the cat. */
    private static double scale(Mark.At at) {
        return (Mark.WIDE - Mark.CURSOR) * at.k() / 150;
    }

    /** Its middle: its tail needs the room beside it. */
    private static double middle(Mark.At at) {
        return at.x(Mark.CURSOR) + 67 * scale(at);
    }

    @Override
    public Rectangle2D where(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double s = scale(at);
        return new Rectangle2D(at.x(Mark.CURSOR) - 6 * s, at.y(-Mark.CURSOR_TALL) - 204 * s, 164 * s, 270 * s);
    }

    @Override
    public double pace() {
        return 24;
    }

    /** Over its head, and over the logo. */
    @Override
    public Voice voice(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double foot = at.y(-Mark.TALL) - 14;
        return new Voice(Voice.Kind.BUBBLE, ground.x() + 8, ground.y(), ground.wide() - 16, Math.max(40, foot - ground.y()), middle(at), at.y(-Mark.CURSOR_TALL) - 137 * scale(at));
    }

    @Override
    public void says(Saying.Mood mood) {
        cat.says(mood);
    }

    @Override
    public void look(double x, double y) {
        cat.look(x, y);
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Mark.At at = Mark.in(ground, SHARE);
        if (!ground.lit().equals(ground.ink())) {
            // What it sits on takes the colour of what is said.
            Mark.cursor(gc, at, ground.lit());
        }
        // In the small picture it is chosen by, a thin line would be lost.
        cat.sit(gc, middle(at), at.y(-Mark.CURSOR_TALL), scale(at), ground.small() ? 4.4 : Cat.LEAST, ground.ink(), time);
    }
}
