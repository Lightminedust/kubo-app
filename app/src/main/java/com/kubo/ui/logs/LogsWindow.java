package com.kubo.ui.logs;

import com.kubo.command.CommandService;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Attentive;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import com.kubo.vault.Vault;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.function.Supplier;

import static com.kubo.i18n.Words.t;

/**
 * The history of every session of a server in its own window.
 */
public final class LogsWindow {

    private final Stage stage = new Stage();
    private final LogsView view;

    /**
     * @param vault    the server's vault, which alone opens its logs; gives null while it is not open
     * @param unsealed why there is no vault, when there is none
     * @param current  the running session's log, or null
     * @param commands the running session's commands, or null
     */
    public LogsWindow(Supplier<Vault> vault, Supplier<String> unsealed, Supplier<Path> current, CommandService commands) {
        view = new LogsView(vault, unsealed, current, commands);
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(view)), Math.min(1280, screen.getWidth() - 60), Math.min(820, screen.getHeight() - 60),
                Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo \u2014 " + t("logs"));
        stage.setMinWidth(Math.min(1080, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(480, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> view.shutdown());
        view.start();
    }

    /**
     * Ties the window to the server whose history it shows.
     *
     * @param who its account and its address
     */
    public LogsWindow bindTo(Server server, String who) {
        Servers.bind(stage, server, "logs");
        view.setServer(server, who);
        return this;
    }

    public void show() {
        // While the operator is in this window, the screens behind it stop polling: one connection, one command
        // at a time.
        Attentive.bind(stage, "LOGS");
        stage.show();
        stage.toFront();
    }

    /** Whoever opened it forgets it then, and its drawings leave the memory with it. */
    public void whenClosed(Runnable then) {
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, event -> then.run());
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.close();
    }
}
