package com.kubo.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * Keeps what is under the finger in its place. A panel read again every few seconds is built again each time, and a
 * button taken away between the press and the release loses its click: the drawing waits until the mouse is let go and
 * the click was heard.
 */
public final class Steady {

    /** Pressed for longer than this, it is no click any more: the panel has waited enough. */
    private static final Duration MOST = Duration.seconds(1.5);
    private static final String LATER = "kubo-steady";
    private static boolean enough;

    private Steady() {
    }

    /**
     * True while the mouse is pressed on one of these panels: nothing is to be drawn now, and {@code draw} is called
     * once it is let go, the last one given when there were several.
     */
    public static boolean waits(Runnable draw, Node... panels) {
        if (enough) {
            return false;
        }
        for (Node panel : panels) {
            if (panel.isPressed()) {
                if (panel.getProperties().put(LATER, draw) == null) {
                    onceReleased(panel);
                }
                return true;
            }
        }
        return false;
    }

    private static void onceReleased(Node panel) {
        PauseTransition most = new PauseTransition(MOST);
        ChangeListener<Boolean> released = new ChangeListener<>() {
            @Override
            public void changed(ObservableValue<? extends Boolean> pressed, Boolean before, Boolean now) {
                panel.pressedProperty().removeListener(this);
                most.stop();
                // The button hears its click after this: the panel changes once it did.
                Platform.runLater(() -> draw(panel, false));
            }
        };
        most.setOnFinished(event -> {
            panel.pressedProperty().removeListener(released);
            draw(panel, true);
        });
        panel.pressedProperty().addListener(released);
        most.play();
    }

    private static void draw(Node panel, boolean stillPressed) {
        Object last = panel.getProperties().remove(LATER);
        if (last instanceof Runnable drawing) {
            enough = stillPressed;
            try {
                drawing.run();
            } finally {
                enough = false;
            }
        }
    }
}
