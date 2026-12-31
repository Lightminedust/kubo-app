package com.kubo.ui;

import com.kubo.ui.look.Worn;

import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * A card floating over a pane that can be moved by its head and made larger by its corner, and always stays inside
 * the pane: it never hides what it was opened over for good.
 */
public final class Movable {

    private static final double GRIP = 14;
    private static final double EDGE = 8;

    private Movable() {
    }

    /**
     * Lets the card be dragged by this head; buttons and fields in the head keep their own clicks.
     *
     * @param card a child of a pane that lays it out, moved by its translation
     */
    public static void by(Node head, Region card) {
        double[] from = new double[4];
        head.setCursor(Cursor.MOVE);
        head.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || onControl(event)) {
                from[0] = Double.NaN;
                return;
            }
            from[0] = event.getSceneX();
            from[1] = event.getSceneY();
            from[2] = card.getTranslateX();
            from[3] = card.getTranslateY();
            card.toFront();
        });
        head.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            if (Double.isNaN(from[0])) {
                return;
            }
            card.setTranslateX(from[2] + event.getSceneX() - from[0]);
            card.setTranslateY(from[3] + event.getSceneY() - from[1]);
            keepInside(card);
            event.consume();
        });
        card.parentProperty().addListener((observable, before, now) -> {
            if (now instanceof Region pane) {
                pane.widthProperty().addListener((o, b, n) -> keepInside(card));
                pane.heightProperty().addListener((o, b, n) -> keepInside(card));
            }
        });
    }

    /**
     * A corner the card is made larger or smaller by. The card is laid out from its bottom: growing it moves its top
     * up, so the corner is kept under the cursor by moving the card down as much.
     */
    public static void grip(Region card, double minWidth, double minHeight) {
        Canvas corner = Worn.still(new Canvas(GRIP, GRIP), gc -> {
            gc.setStroke(Color.web("#6b6b80"));
            gc.setLineWidth(1);
            gc.fine();
            for (int i = 0; i < 3; i++) {
                double at = 4 + i * 4;
                gc.strokeLine(GRIP - 1.5, at - 0.5, at - 0.5, GRIP - 1.5);
            }
        });
        corner.setManaged(false);
        corner.setCursor(Cursor.SE_RESIZE);
        if (card instanceof javafx.scene.layout.Pane pane) {
            pane.getChildren().add(corner);
        }
        Runnable place = () -> corner.relocate(card.getWidth() - GRIP - 3, card.getHeight() - GRIP - 3);
        card.widthProperty().addListener((observable, before, now) -> place.run());
        card.heightProperty().addListener((observable, before, now) -> place.run());
        double[] from = new double[5];
        corner.setOnMousePressed(event -> {
            from[0] = event.getSceneX();
            from[1] = event.getSceneY();
            from[2] = card.getWidth();
            from[3] = card.getHeight();
            from[4] = card.getTranslateY();
            card.maxHeightProperty().unbind();
            card.toFront();
            event.consume();
        });
        corner.setOnMouseDragged(event -> {
            if (!(card.getParent() instanceof Region pane)) {
                return;
            }
            double left = card.getLayoutX() + card.getTranslateX();
            double width = Math.max(minWidth, Math.min(pane.getWidth() - left - EDGE,
                    from[2] + event.getSceneX() - from[0]));
            double height = Math.max(minHeight, Math.min(pane.getHeight() - 2 * EDGE,
                    from[3] + event.getSceneY() - from[1]));
            card.setPrefWidth(width);
            card.setMaxWidth(width);
            card.setPrefHeight(height);
            card.setMaxHeight(height);
            card.setMinHeight(height);
            card.setTranslateY(from[4] + height - from[3]);
            keepInside(card);
            event.consume();
        });
    }

    /** Brings the card back inside its pane, after a move or after the pane got smaller. */
    public static void keepInside(Region card) {
        if (!(card.getParent() instanceof Region pane) || pane.getWidth() <= 0) {
            return;
        }
        double x = card.getLayoutX() + card.getTranslateX();
        double y = card.getLayoutY() + card.getTranslateY();
        double fixedX = Math.max(EDGE, Math.min(pane.getWidth() - card.getWidth() - EDGE, x));
        double fixedY = Math.max(EDGE, Math.min(pane.getHeight() - card.getHeight() - EDGE, y));
        card.setTranslateX(card.getTranslateX() + fixedX - x);
        card.setTranslateY(card.getTranslateY() + fixedY - y);
    }

    private static boolean onControl(MouseEvent event) {
        for (Object target = event.getTarget(); target instanceof Node node; target = node.getParent()) {
            if (node instanceof ButtonBase || node instanceof TextInputControl) {
                return true;
            }
        }
        return false;
    }
}
