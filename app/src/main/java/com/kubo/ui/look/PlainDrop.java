package com.kubo.ui.look;

import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;

/** Nothing but the colour of the theme, very dark. */
final class PlainDrop implements Backdrop {

    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.CENTRED, ground.x(), ground.y() + ground.tall() * 0.44, ground.wide(), ground.tall() * 0.2);
    }

    @Override
    public void still(Brush gc, Ground ground) {
        Color night = Color.web("#0b0b0f");
        gc.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE, new Stop(0, night.interpolate(ground.ink(), 0.20)),
                new Stop(0.55, night.interpolate(ground.ink(), 0.07)), new Stop(1, night)));
        gc.fillRect(0, 0, ground.w(), ground.h());
        Light.grain(gc, ground);
    }
}
