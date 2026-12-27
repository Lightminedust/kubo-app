package com.kubo.ui.network;

import com.kubo.ui.Flow;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

/**
 * The whole of a network map that goes far past its tile, in small, with a frame around what is on screen. Pressed or
 * dragged anywhere, the map goes there; the wheel moves it as it does over the map itself.
 */
final class WholeMap extends Flow {

    /**
     * How the map is put in small, and where what is on screen is on it.
     *
     * @param scale how much smaller it is
     * @param left  where it starts, in the middle of the room there is
     */
    record Fit(double scale, double left, double x, double y, double wide, double tall) {

        /**
         * @param w      the room there is
         * @param across how wide the whole map is, and how tall
         * @param slide  how far it is scrolled, sideways and down
         * @param seenW  how much of it is on screen
         */
        static Fit of(double w, double h, double across, double content, double slide, double offset, double seenW,
                      double seenH) {
            double scale = Math.min(1, Math.min(w / Math.max(1, across), h / Math.max(1, content)));
            double left = Math.round((w - across * scale) / 2);
            return new Fit(scale, left, left + slide * scale, offset * scale, Math.min(seenW, across) * scale,
                    Math.min(seenH, content) * scale);
        }

        /**
         * Whether a map is worth a second picture: with most of it on screen, it would be the same one twice. One that
         * slides sideways always is.
         */
        static boolean vast(double across, double content, double seenW, double seenH) {
            return across > seenW + 1 || content > seenH * 1.5;
        }

        /** How far down the map is scrolled for this height of the small one to be in the middle of the screen. */
        double down(double y, double seen) {
            return y / scale - seen / 2;
        }

        double aside(double x, double seen) {
            return (x - left) / scale - seen / 2;
        }
    }

    /** What is on screen is a little lighter than the rest. */
    private static final Color SEEN = Color.rgb(255, 255, 255, 0.05);

    private final NetworkTree map;

    WholeMap(NetworkTree map) {
        super(0, false);
        this.map = map;
        getStyleClass().remove("kdiagram");
        setCursor(Cursor.HAND);
        setOnMousePressed(this::go);
        setOnMouseDragged(this::go);
        setOnScroll(event -> {
            map.moveBy(-event.getDeltaX(), -event.getDeltaY());
            event.consume();
        });
    }

    private void go(MouseEvent event) {
        Fit fit = map.fit(getWidth(), getHeight());
        map.moveTo(fit.aside(event.getX(), map.getWidth()), fit.down(event.getY(), map.getHeight()));
        event.consume();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (!map.vast()) {
            return;
        }
        Fit fit = map.fit(w, h);
        double x = Math.max(0, Math.round(fit.x()));
        double y = Math.max(0, Math.round(fit.y()));
        double wide = Math.min(w, Math.round(fit.x() + fit.wide())) - x;
        double tall = Math.min(h, Math.round(fit.y() + fit.tall())) - y;
        gc.setFill(SEEN);
        gc.fillRect(x, y, wide, tall);
        gc.save();
        gc.translate(fit.left(), 0);
        gc.scale(fit.scale(), fit.scale());
        map.whole(gc);
        gc.restore();
        gc.setStroke(MUTED);
        gc.setLineWidth(1);
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, tall - 1);
    }
}
