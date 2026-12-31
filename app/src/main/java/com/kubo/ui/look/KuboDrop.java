package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.geometry.Rectangle2D;
import javafx.scene.paint.Color;

/** The logo on the ground all windows of Kubo have, and nothing else: only its cursor moves. */
final class KuboDrop implements Backdrop {

    private static final double SHARE = 0.44;
    private static final Color GROUND = Color.web("#06060b");

    @Override
    public void still(Brush gc, Ground ground) {
        gc.setFill(GROUND);
        gc.fillRect(0, 0, ground.w(), ground.h());
        if (ground.small()) {
            around(gc, ground);
        }
        Mark.letter(gc, Mark.in(ground, SHARE), Color.web("#f4f3f8"));
    }

    /** What stands around it, for the small picture it is chosen by. */
    private static void around(Brush gc, Ground ground) {
        Color[] inks = {MapSigns.SAPPHIRE, MapSigns.CYAN, MapSigns.SAPPHIRE, MapSigns.CYAN, MapSigns.GREEN, FineSigns.VIOLET, MapSigns.AMBER, MapSigns.AMBER, MapSigns.GREEN};
        double side = ground.h() * 0.115;
        double apart = side * 1.6;
        double top = ground.h() * 0.17;
        for (int i = 0; i < inks.length; i++) {
            gc.setFill(inks[i]);
            gc.fillRect(ground.w() * 0.955 - side - (2 - i % 3) * apart, top + i / 3 * apart, side, side);
        }
        double wide = 2 * apart + side;
        gc.setStroke(Color.web("#4a4a60"));
        gc.setLineWidth(4);
        gc.strokeRect(ground.w() * 0.955 - wide, ground.h() * 0.64, wide, ground.h() * 0.20);
        gc.strokeRect(ground.w() * 0.045, ground.h() * 0.36, wide, ground.h() * 0.20);
        gc.strokeRect(ground.w() * 0.045, ground.h() * 0.64, wide, ground.h() * 0.20);
        gc.setFill(Color.web("#f4f3f8"));
        gc.fillRect(ground.w() * 0.045 + wide * 0.14, top, wide * 0.72, side);
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Mark.cursor(gc, Mark.in(ground, SHARE), ground.lit().deriveColor(0, 1, 1, 0.10 + 0.90 * Light.blink(time)));
    }

    /** Under the logo, from its foot. */
    @Override
    public Voice voice(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double y = at.foot() + Math.min(40, (ground.y() + ground.tall() - at.foot()) * 0.3);
        return Voice.of(Voice.Kind.TYPED, at.left() + 1, y, ground.x() + ground.wide() - at.left(), ground.y() + ground.tall() - y);
    }

    @Override
    public double pace() {
        return 15;
    }

    @Override
    public Rectangle2D where(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        return new Rectangle2D(at.x(Mark.CURSOR) - 2, at.y(-Mark.CURSOR_TALL) - 2, (Mark.WIDE - Mark.CURSOR) * at.k() + 4, Mark.CURSOR_TALL * at.k() + 4);
    }
}
