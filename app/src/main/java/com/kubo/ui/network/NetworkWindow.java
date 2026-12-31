package com.kubo.ui.network;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.docker.DockerService;
import com.kubo.network.NetworkService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The network screen in its own window. It works out what root access the account has, then opens the map.
 */
public final class NetworkWindow {

    private final Stage stage = new Stage();
    /** Closed while the server was still being asked: its screen is not made any more, nothing would ever stop it. */
    private boolean closed;
    private final StackPane root = new StackPane();
    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession rootSession;
    private NetworkScope scope;
    /** The editor is asked for before there is a screen to open it in, or a port. */
    private boolean editing;
    private int port;

    public NetworkWindow(ServerConnection connection, CommandService commands, RootSession rootSession) {
        this.connection = connection;
        this.commands = commands;
        this.rootSession = rootSession;
        root.getStyleClass().add("scope-view");
        // The same journal the screen shows once it is up, from the first instant, so the wait never changes
        // its look half way through.
        com.kubo.ui.Journal opening = new com.kubo.ui.Journal(command -> null);
        opening.waitingFor("sudo");
        opening.start(com.kubo.i18n.Words.t("reading"), connection.target().username() + "@" + connection.target().host());
        root.getChildren().add(opening);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(root)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — Network — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "network");
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(620, screen.getHeight() - 48));
        com.kubo.ui.KuboWindow.maximize(stage);
        stage.setOnHidden(event -> {
            closed = true;
            if (scope != null) {
                scope.shutdown();
            }
        });
        detect();
    }

    private void detect() {
        Thread thread = new Thread(() -> {
            RootSession session = rootSession != null ? rootSession
                    : new RootSession(RootAccess.parse(connection.read(RootAccess.DETECT).output()));
            DockerService docker = new DockerService(connection, commands, session.privilege());
            docker.detect();
            NetworkService network = new NetworkService(connection, commands, session.privilege(), docker);
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                scope = new NetworkScope(network, session, connection, commands);
                root.getChildren().setAll(scope);
                scope.start();
                if (editing) {
                    scope.showWiring();
                } else if (port > 0) {
                    scope.showPort(port);
                }
            });
        }, "kubo-network-detect");
        thread.setDaemon(true);
        thread.start();
    }

    private static VBox message(String title, String detail) {
        Label kicker = label("NETWORK.SCOPE", "series");
        Label heading = label(title, "host-key-host");
        heading.setWrapText(true);
        heading.setMaxWidth(560);
        Label note = label(detail, "lede");
        note.setWrapText(true);
        note.setMaxWidth(520);
        VBox box = new VBox(14, kicker, heading, note);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        box.setPadding(new Insets(40));
        return box;
    }

    public void show() {
        com.kubo.ui.Attentive.bind(stage, NetworkScope.ATTENTION, () -> {
            if (scope != null) {
                scope.resume();
            }
        });
        stage.show();
        stage.toFront();
    }

    /** Opens it on the editor of the networks. */
    public void showWiring() {
        show();
        editing = true;
        if (scope != null) {
            scope.showWiring();
        }
    }

    /** Opens it on what answers there. */
    public void showPort(int port) {
        show();
        this.port = port;
        if (scope != null) {
            scope.showPort(port);
        }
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

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }
}
