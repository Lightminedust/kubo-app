package com.kubo.ui.look;

import com.kubo.ui.LiveTimer;
import com.kubo.ui.look.Style.Frame;
import javafx.event.EventHandler;
import javafx.geometry.Point2D;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * Who lives in a look, at the edge of the largest pane of a window: the cat, who looks over it, the penguin, who stands on it, or who hides behind it in
 * the dark. All of them follow the pointer with their eyes.
 */
final class Guest extends Region {

    private static final double WIDE = 74;
    private static final double TALL = 62;
    /** How much of it is under the edge. */
    private static final double UNDER = 20;
    /** How large they are there. */
    private static final double CAT = 0.40;
    private static final double PENGUIN = 25 / 116.0;
    private static final double WATCHER = 0.42;

    private final Canvas canvas = new Canvas(WIDE, TALL);
    private final LiveTimer clock = new LiveTimer(this, 16, this::paint);
    private Frame frame;
    private Color ink = Color.WHITE;
    private final EventHandler<MouseEvent> moved = event -> near(sceneToLocal(event.getSceneX(), event.getSceneY()));
    private Cat cat;
    private SnowDrop penguin;
    private Watcher watcher;

    Guest() {
        setManaged(false);
        canvas.setManaged(false);
        getChildren().add(canvas);
        resize(WIDE, TALL);
        // What is behind it is clicked as before.
        setMouseTransparent(true);
        sceneProperty().addListener((observable, was, scene) -> {
            if (was != null) {
                was.removeEventFilter(MouseEvent.MOUSE_MOVED, moved);
            }
            if (scene != null) {
                scene.addEventFilter(MouseEvent.MOUSE_MOVED, moved);
            }
        });
        clock.start();
    }

    static boolean lives(Style style) {
        return style.frame() == Frame.STICKER || style.frame() == Frame.SNOW || style.frame() == Frame.HAUNTED;
    }

    /** How much of the edge it takes. */
    static double wide() {
        return 44;
    }

    /** @param right where on the edge it sits, and {@code edge} how high that is */
    void sit(Style style, double right, double edge) {
        ink = style.ink();
        if (style.frame() != frame) {
            frame = style.frame();
            cat = frame == Frame.STICKER ? new Cat() : null;
            penguin = frame == Frame.SNOW ? new SnowDrop() : null;
            watcher = frame == Frame.HAUNTED ? new Watcher() : null;
            paint(0);
        }
        relocate(Math.round(right - WIDE), Math.round(edge - TALL + UNDER));
        comeOut();
    }

    /** The bar at the top of a window is drawn after what is under it, and would cover the head of who sits just there. */
    private void comeOut() {
        for (Parent up = getParent(); up != null; up = up.getParent()) {
            if (up instanceof BorderPane page && page.getTop() != null) {
                page.getTop().setViewOrder(1);
            }
        }
    }

    /** The pointer is there, in this. */
    void near(Point2D at) {
        if (cat != null) {
            cat.look(at.getX(), at.getY());
        } else if (penguin != null) {
            penguin.look(at.getX(), at.getY());
        } else if (watcher != null) {
            watcher.look(at.getX(), at.getY());
        }
    }

    private void paint(double seconds) {
        Brush gc = Brush.plain(canvas);
        gc.clearRect(0, 0, WIDE, TALL);
        double edge = TALL - UNDER;
        if (cat != null) {
            cat.peek(gc, 26, edge, CAT, seconds);
        } else if (penguin != null) {
            penguin.alone(gc, WIDE / 2, edge - 3, PENGUIN, ink, seconds);
        } else if (watcher != null) {
            watcher.peek(gc, WIDE / 2, edge, WATCHER, HauntDrop.FOG[3], seconds, () -> { });
        }
    }
}
