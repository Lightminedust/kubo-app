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
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One window per screen and per server: opening a screen that is already open for that server brings it to the
 * front instead of opening a second one, and leaving the server closes them all. Two servers may each have theirs.
 */
public final class ScreenWindow {

    private static final Map<SshConnection, Map<String, ScreenWindow>> OPEN = new java.util.IdentityHashMap<>();

    private final Stage stage = new Stage();
    private final SshConnection connection;
    private final Region content;

    private ScreenWindow(String name, SshConnection connection, Region content, String attention, Runnable onHidden,
                         Runnable onResume) {
        this.connection = connection;
        this.content = content;
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, content), Math.min(1400, screen.getWidth() - 32),
                Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        stage.setScene(scene);
        stage.setTitle("Kubo — " + com.kubo.i18n.Words.context("screen", name) + " — " + connection.target());
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(640, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), name);
        stage.setOnHidden(event -> {
            Map<String, ScreenWindow> windows = OPEN.get(connection);
            if (windows != null && windows.get(name) == this) {
                windows.remove(name);
            }
            onHidden.run();
        });
        Attentive.bind(stage, attention, onResume);
    }

    /**
     * Shows the screen of this name, building it only when it is not open yet for this connection.
     *
     * @param build    makes the screen; called at most once per opening
     * @param onHidden called when the window closes, to stop what the screen runs
     * @return the screen shown, new or already open
     */
    public static <T extends Region> T open(String name, SshConnection connection, String attention, Supplier<T> build,
                                            Consumer<T> onHidden) {
        return open(name, connection, attention, build, onHidden, screen -> { });
    }

    /** @param onResume called when the window comes back to the front, to catch up on what it did not read */
    @SuppressWarnings("unchecked")
    public static <T extends Region> T open(String name, SshConnection connection, String attention, Supplier<T> build,
                                            Consumer<T> onHidden, Consumer<T> onResume) {
        Map<String, ScreenWindow> windows = OPEN.computeIfAbsent(connection, key -> new HashMap<>());
        ScreenWindow window = windows.get(name);
        if (window == null || !window.stage.isShowing()) {
            if (window != null) {
                window.stage.close();
            }
            T content = build.get();
            window = new ScreenWindow(name, connection, content, attention, () -> onHidden.accept(content),
                    () -> onResume.accept(content));
            windows.put(name, window);
        }
        window.stage.show();
        window.stage.toFront();
        return (T) window.content;
    }

    /** Closes every screen opened this way for one server: called when that server is left. */
    public static void closeAll(SshConnection connection) {
        Map<String, ScreenWindow> windows = OPEN.remove(connection);
        if (windows == null) {
            return;
        }
        for (ScreenWindow window : java.util.List.copyOf(windows.values())) {
            window.stage.close();
        }
    }
}
