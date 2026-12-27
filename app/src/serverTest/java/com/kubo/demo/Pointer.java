package com.kubo.demo;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineJoin;

/**
 * The pointer seen in the films. It is drawn inside Kubo's windows, so whatever records the screen or one window
 * records it, and the mouse of whoever is filming is left alone. Its tip is the origin.
 */
final class Pointer extends Group {

    enum Shape { ARROW, HAND, TEXT }

    private final SVGPath arrow = shape("M0 0 L0 16.6 L3.9 13 L6.5 19.1 L9.2 17.9 L6.6 12 L11.9 11.7 Z");
    private final SVGPath hand = shape("M-1.4 0.6 C-1.4 -0.9 1.2 -0.9 1.2 0.6 L1.2 7 L2 5.9 C2.6 5.2 4.2 5.5 4.2 6.9 "
            + "L4.9 6.2 C5.6 5.6 7 6 7 7.4 L7.7 7 C8.5 6.6 9.7 7.1 9.7 8.4 L9.7 12.6 C9.7 15.8 8 18.4 4.6 18.4 "
            + "L3 18.4 C0.9 18.4 -0.5 17.4 -1.8 15.4 L-5 10.4 C-5.8 9 -4.2 7.7 -3 8.8 L-1.4 10.4 Z");
    private final SVGPath bar = shape("M-3 -8 L-0.7 -8 L-0.7 8 L-3 8 L-3 9 L3 9 L3 8 L0.7 8 L0.7 -8 L3 -8 L3 -9 L-3 -9 Z");
    private final Circle ring = new Circle(0, 0, 1, Color.TRANSPARENT);

    Pointer() {
        ring.setStroke(Color.WHITE);
        ring.setStrokeWidth(1.4);
        ring.setVisible(false);
        getChildren().addAll(ring, arrow, hand, bar);
        for (Node child : getChildren()) {
            child.setManaged(false);
        }
        setManaged(false);
        setMouseTransparent(true);
        setFocusTraversable(false);
        setViewOrder(-1e9);
        setCache(false);
        wear(Shape.ARROW);
    }

    private static SVGPath shape(String path) {
        SVGPath drawn = new SVGPath();
        drawn.setContent(path);
        drawn.setFill(Color.WHITE);
        drawn.setStroke(Color.web("#0a0a0f"));
        drawn.setStrokeWidth(1.1);
        drawn.setStrokeLineJoin(StrokeLineJoin.ROUND);
        return drawn;
    }

    void relocateTo(javafx.geometry.Point2D tip) {
        setTranslateX(tip.getX());
        setTranslateY(tip.getY());
    }

    void wear(Shape shape) {
        arrow.setVisible(shape == Shape.ARROW);
        hand.setVisible(shape == Shape.HAND);
        bar.setVisible(shape == Shape.TEXT);
    }

    /** @param share how far the ring of a click is, from 0 to 1; past that it is gone */
    void ring(double share) {
        ring.setVisible(share < 1);
        ring.setRadius(4 + 13 * share);
        ring.setOpacity(0.9 * (1 - share));
    }
}
