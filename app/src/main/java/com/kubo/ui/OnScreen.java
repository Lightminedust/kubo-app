package com.kubo.ui;

import javafx.animation.Animation;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Window;

/**
 * Stops the clocks of a window that is closed.
 *
 * <p>JavaFX holds every animation that runs, and what it draws with it: a spinner still turning when its window is closed keeps the whole window,
 * with the graphics memory of its drawings. Enough of them, and the next window opens black.
 */
public final class OnScreen {

    private OnScreen() {
    }

    /** This animation waits while the window of the node is closed, and goes on if it opens again. */
    public static void only(Node node, Animation line) {
        boolean[] waits = {false};
        ObservableValue<Boolean> closed = closed(node);
        closed.addListener((observable, before, now) -> {
            if (now && line.getStatus() == Animation.Status.RUNNING) {
                waits[0] = true;
                line.pause();
            } else if (!now && waits[0]) {
                waits[0] = false;
                if (line.getStatus() == Animation.Status.PAUSED) {
                    line.play();
                }
            }
        });
        // An answer that comes after the window was closed would start it again.
        line.statusProperty().addListener((observable, before, now) -> {
            if (now == Animation.Status.RUNNING && closed.getValue()) {
                waits[0] = true;
                line.pause();
            }
        });
    }

    /** Run when the window of the node closes. */
    public static void closing(Node node, Runnable then) {
        closed(node).addListener((observable, before, now) -> {
            if (now) {
                then.run();
            }
        });
    }

    /** True once it is in a window that is not on screen; a node that is in none yet is not closed. */
    private static ObservableValue<Boolean> closed(Node node) {
        return node.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).map(showing -> !showing).orElse(false);
    }
}
