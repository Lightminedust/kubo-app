package com.kubo.ui.look;

import javafx.geometry.VPos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.Consumer;

/** Something that takes long to draw and does not change by itself: it is drawn once, then laid down as it is in every frame. */
final class Once {

    private Object drawnFor;
    private WritableImage image;

    /**
     * @param of      what it depends on: it is drawn again when that is another
     * @param scale   how many dots of the screen one of its points has
     * @param picture draws it, from its left top
     */
    WritableImage of(Object of, double wide, double tall, double scale, Consumer<Brush> picture) {
        if (!of.equals(drawnFor)) {
            Canvas canvas = new Canvas(Math.max(1, Math.ceil(wide * scale)), Math.max(1, Math.ceil(tall * scale)));
            Brush brush = Brush.plain(canvas);
            brush.setTextBaseline(VPos.CENTER);
            brush.scale(scale, scale);
            picture.accept(brush);
            SnapshotParameters how = new SnapshotParameters();
            how.setFill(Color.TRANSPARENT);
            image = canvas.snapshot(how, null);
            drawnFor = of;
        }
        return image;
    }

    /** The logo or a part of it, with some room for its shadow, laid down where it stands. */
    void logo(Brush gc, Ground ground, Mark.At at, double room, double aside, double down, Consumer<Brush> picture) {
        double left = at.left() - room;
        double top = Math.floor(at.foot() - at.tall()) - room;
        double wide = Math.ceil(at.wide()) + 2 * room;
        double tall = Math.ceil(at.tall()) + 2 * room + 1;
        WritableImage its = of(List.of(at, ground.scale()), wide, tall, ground.scale(), brush -> {
            brush.translate(-left, -top);
            picture.accept(brush);
        });
        gc.setImageSmoothing(true);
        gc.drawImage(its, left + aside, top + down, its.getWidth() / ground.scale(), its.getHeight() / ground.scale());
    }
}
