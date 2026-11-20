package com.kubo.ui;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.SshConnection;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * One window per screen and per session: opening a screen that is already open brings it to the front instead of
 * opening a second one, and leaving the server closes them all.
 */
public final class ScreenWindow {

    private static final Map<String, ScreenWindow> OPEN = new HashMap<>();

    private final Stage stage = new Stage();
    private final SshConnection connection;
    private final Region content;

    private ScreenWindow(String name, SshConnection connection, Region content, String attention, Runnable onHidden) {
        this.connection = connection;
        this.content = content;
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, content), Math.min(1400, screen.getWidth() - 32),
                Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        stage.setScene(scene);
        stage.setTitle("Kubo — " + name + " — " + connection.target());
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(640, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> {
            OPEN.remove(name);
            onHidden.run();
        });
        Attentive.bind(stage, attention);
    }

    /**
     * Shows the screen of this name, building it only when it is not open yet for this connection.
     *
     * @param build    makes the screen; called at most once per opening
     * @param onHidden called when the window closes, to stop what the screen runs
     * @return the screen shown, new or already open
     */
    @SuppressWarnings("unchecked")
    public static <T extends Region> T open(String name, SshConnection connection, String attention, Supplier<T> build,
                                            java.util.function.Consumer<T> onHidden) {
        ScreenWindow window = OPEN.get(name);
        if (window == null || !window.stage.isShowing() || window.connection != connection) {
            if (window != null) {
                window.stage.close();
            }
            T content = build.get();
            window = new ScreenWindow(name, connection, content, attention, () -> onHidden.accept(content));
            OPEN.put(name, window);
        }
        window.stage.show();
        window.stage.toFront();
        return (T) window.content;
    }

    /** Closes every screen opened this way: called when the server is left. */
    public static void closeAll() {
        for (ScreenWindow window : java.util.List.copyOf(OPEN.values())) {
            window.stage.close();
        }
        OPEN.clear();
    }
}
