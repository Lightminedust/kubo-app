package com.kubo.ui;

import javafx.stage.Stage;

/** Brings a window to the front for a test, whether or not the desktop gives it the focus while somebody works on it. */
public final class Front {

    private Front() {
    }

    /** On the JavaFX thread. */
    public static void give(Stage stage) {
        stage.toFront();
        Attentive.front(stage);
    }
}
