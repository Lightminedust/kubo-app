package com.kubo.ui.look;

import javafx.geometry.Rectangle2D;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;

/** The logo at night, lit by its own cursor, which blinks. */
final class NightDrop implements Backdrop {

    private static final double SHARE = 0.72;

    @Override
    public void still(Brush gc, Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double w = ground.w();
        gc.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#0b0a11")), new Stop(1, Color.web("#08070b"))));
        gc.fillRect(0, 0, w, ground.h());
        double x = at.x(Mark.CURSOR + 260);
        double y = at.y(-90);
        Light.round(gc, x, y, w * 0.62, ground.ink(), 0.30);
        Light.round(gc, at.left(), at.y(-Mark.TALL), w * 0.5, ground.ink().deriveColor(-26, 0.9, 1, 1), 0.10);
        Light.round(gc, x, y, at.tall() * 1.25, ground.ink(), 0.16);
        // The same again, far behind and out of focus.
        double k = at.k() * 2.9;
        Mark.At far = new Mark.At(ground.cx() - Mark.WIDE * k * 0.52, ground.cy() + Mark.TALL * k * 0.47, k);
        gc.save();
        gc.setGlobalAlpha(0.065);
        gc.setEffect(new GaussianBlur(60));
        Mark.letter(gc, far, ground.ink().interpolate(Color.WHITE, 0.45));
        Mark.cursor(gc, far, ground.ink());
        gc.restore();
        // The letter takes the light of the cursor.
        Mark.letter(gc, at, new RadialGradient(0, 0, Mark.CURSOR + 260, -90, 1250, false, CycleMethod.NO_CYCLE, new Stop(0, Color.WHITE),
                new Stop(0.55, Color.web("#efedf4")), new Stop(1, Color.web("#b7b3c4"))));
        Light.grain(gc, ground);
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Mark.At at = Mark.in(ground, SHARE);
        double lit = Light.blink(time);
        Light.round(gc, at.x(Mark.CURSOR + 260), at.y(-90), at.tall() * 1.2, ground.lit(), 0.30 * lit);
        Mark.cursor(gc, at, ground.lit().deriveColor(0, 1, 1, 0.16 + 0.84 * lit));
    }

    /** Under the logo, from its foot. */
    @Override
    public Voice voice(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double y = at.foot() + Math.min(52, (ground.y() + ground.tall() - at.foot()) * 0.36);
        return Voice.of(Voice.Kind.TYPED, at.left() + 2, y, ground.x() + ground.wide() - at.left(), ground.y() + ground.tall() - y);
    }

    /** A stroke of a letter this large is a bar. */
    @Override
    public boolean blurred() {
        return true;
    }

    @Override
    public double pace() {
        return 15;
    }

    @Override
    public Rectangle2D where(Ground ground) {
        Mark.At at = Mark.in(ground, SHARE);
        double r = at.tall() * 1.2;
        return new Rectangle2D(at.x(Mark.CURSOR + 260) - r, at.y(-90) - r, 2 * r, 2 * r);
    }
}
