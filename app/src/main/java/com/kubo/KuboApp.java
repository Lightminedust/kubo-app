package com.kubo;

import com.kubo.connection.ServerConnection;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.connection.ConnectionView;
import com.kubo.ui.scope.ScopeView;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Application;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.Objects;

public final class KuboApp extends Application {

    public static final String STYLESHEET =
            Objects.requireNonNull(KuboApp.class.getResource("/com/kubo/ui/kubo.css")).toExternalForm();

    public static final int WIDTH = 1280;
    public static final int HEIGHT = 800;

    private Scene scene;
    /** What the window shows: the connection page, or the servers. */
    private final javafx.scene.layout.StackPane content = new javafx.scene.layout.StackPane();
    private com.kubo.ui.UpdateController updates;
    private Runnable closeCurrentView = () -> {
    };
    /** The servers of the session, each with its screen, or null on the connection screen. */
    private ServerDeck deck;
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        // Fit small laptop screens, where 800 px plus the title bar would overflow.
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double width = Math.min(WIDTH, screen.getWidth() - 32);
        double height = Math.min(HEIGHT, screen.getHeight() - 48);

        KuboWindow window = KuboWindow.install(stage, com.kubo.ui.look.Scenery.behind(content));
        scene = new Scene(window, width, height, Color.web("#0a0a0f"));
        com.kubo.ui.look.Looks.shared().follow(scene);

        stage.setTitle("Kubo");
        stage.setMinWidth(Math.min(1100, width));
        stage.setMinHeight(Math.min(680, height));
        stage.setScene(scene);
        com.kubo.ui.KuboWindow.maximize(stage);
        stage.setOnHidden(event -> closeCurrentView.run());
        com.kubo.ui.Attentive.bind(stage, ScopeView.ATTENTION, () -> {
            if (deck != null) {
                deck.resume();
            }
        });
        updates = new com.kubo.ui.UpdateController(stage);
        ConnectionView first = showConnection();
        stage.show();
        // Once per start, on its first screen: the thank-you message the first time, the news after an update.
        first.greet();
        updates.start();
    }

    private ConnectionView showConnection() {
        closeCurrentView.run();
        ConnectionView view = new ConnectionView();
        view.setOnCheckUpdates(updates::checkManually);
        view.update(updates.found());
        updates.setOnFound(view::update);
        view.setOnLanguage(this::showConnection);
        view.setOnConnected(this::showScope);
        closeCurrentView = view::shutdown;
        content.getChildren().setAll(view);
        return view;
    }

    private void showScope(ServerConnection connection) {
        closeCurrentView.run();
        ServerDeck servers = new ServerDeck(stage, () -> {
            deck = null;
            showConnection();
        });
        deck = servers;
        closeCurrentView = servers::shutdown;
        content.getChildren().setAll(servers);
        servers.start(connection);
    }

    /**
     * Called by JavaFX as the application shuts down, and it waits for this to return before the JVM exits. That is
     * the one place a disconnect can be finished cleanly: the daemon thread shutdown() starts would otherwise be
     * killed with the process before the server is told the session is over.
     */
    @Override
    public void stop() {
        if (updates != null) updates.close();
        closeCurrentView.run();
        if (deck != null) {
            deck.awaitDisconnect(3000);
            deck = null;
        }
    }
}
