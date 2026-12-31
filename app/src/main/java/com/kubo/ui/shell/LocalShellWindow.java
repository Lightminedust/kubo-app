package com.kubo.ui.shell;

import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * Kubo's explicitly local, non-interactive console for this PC: PowerShell on Windows, /bin/sh elsewhere.
 */
public final class LocalShellWindow {

    private final Stage stage = new Stage();
    private final LocalConsole console = new LocalConsole();

    public LocalShellWindow() {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(console)),
                Math.min(1180, screen.getWidth() - 60), Math.min(760, screen.getHeight() - 60),
                Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — " + com.kubo.platform.LocalShell.title() + " — Local PC");
        stage.setMinWidth(Math.min(760, screen.getWidth()));
        stage.setMinHeight(Math.min(480, screen.getHeight()));
        com.kubo.ui.KuboWindow.maximize(stage);
        stage.setOnHidden(event -> console.shutdown());
    }

    /** Whoever opened it forgets it then, and its drawings leave the memory with it. */
    public void whenClosed(Runnable then) {
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, event -> then.run());
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void show() {
        // While the operator is in this window, the screens behind it stop polling: one connection, one command
        // at a time.
        com.kubo.ui.Attentive.bind(stage, "SHELL");
        stage.show();
        stage.toFront();
    }

    public void close() {
        stage.close();
    }
}
