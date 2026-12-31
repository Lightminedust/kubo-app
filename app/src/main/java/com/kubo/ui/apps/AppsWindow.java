package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ServerConnection;
import com.kubo.apps.AppService;
import com.kubo.command.CommandService;
import com.kubo.docker.DockerService;
import com.kubo.model.network.NetworkMap;
import com.kubo.network.NetworkService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The apps screen in its own window: what PM2 and supervisor keep running, with the journal saying what is
 * asked until the first reading is on screen.
 */
public final class AppsWindow {

    /** One window per server, so every screen that opens it for that server opens the same one. */
    private static final java.util.Map<ServerConnection, AppsWindow> SHARED = new java.util.IdentityHashMap<>();

    private final Stage stage = new Stage();
    /** Closed while the server was still being asked: its screen is not made any more, nothing would ever stop it. */
    private boolean closed;
    private final ServerConnection connection;
    private String wanted;
    private final StackPane root = new StackPane();
    private final StackPane content = new StackPane();
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(AppsWindow::words);
    private final Runnable stopJournal;
    private AppsScope scope;

    /**
     * Shows the apps window of this server, opening it when it is not there yet.
     *
     * @param app the application to pick in it, by key or by name, or null to leave the choice alone
     */
    public static void open(ServerConnection connection, CommandService commands, RootSession rootSession,
                            String app) {
        AppsWindow shared = SHARED.get(connection);
        if (shared == null || !shared.isShowing()) {
            if (shared != null) {
                shared.close();
            }
            shared = new AppsWindow(connection, commands, rootSession);
            SHARED.put(connection, shared);
        }
        shared.prefer(app);
        shared.show();
    }

    /** Closes this server's apps window, when the server is left. */
    public static void closeShared(ServerConnection connection) {
        AppsWindow shared = SHARED.remove(connection);
        if (shared != null) {
            shared.close();
        }
    }

    public AppsWindow(ServerConnection connection, CommandService commands, RootSession rootSession) {
        this.connection = connection;
        root.getStyleClass().add("scope-view");
        root.getChildren().addAll(content, journal);
        String who = connection.target().username() + "@" + connection.target().host();
        journal.start(t("reading"), who);
        stopJournal = journal.follow(commands, CommandService.Origin.APPS);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(root)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — " + com.kubo.i18n.Words.t("apps") + " — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "apps");
        stage.setMinWidth(Math.min(1000, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(620, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> {
            closed = true;
            SHARED.remove(connection, this);
            stopJournal.run();
            if (scope != null) {
                scope.shutdown();
            }
        });

        Thread thread = new Thread(() -> {
            RootSession session = rootSession != null ? rootSession
                    : new RootSession(RootAccess.parse(connection.read(RootAccess.DETECT).output()));
            AppService service = new AppService(connection, commands, session.privilege());
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                scope = new AppsScope(service, connection.target().username());
                scope.setRootSession(session);
                AppsScope opened = scope;
                // An app's folder is looked at in place; the github screen is a click further, and both offer to
                // restart the app once a pull is in.
                com.kubo.github.GitService git = new com.kubo.github.GitService(connection, commands, session);
                scope.setOnCode((path, app) -> {
                    com.kubo.ui.github.GitHubScope.FollowUp followUp = new com.kubo.ui.github.GitHubScope.FollowUp(
                            path, t("restart") + " " + app.name(), () -> opened.restart(app.key()));
                    opened.showCard(new com.kubo.ui.github.RepoGlance(git, path, new com.kubo.ui.github.RepoGlance.Hands() {
                        @Override
                        public void openFull() {
                            com.kubo.ui.github.GitHubWindow.openPath(connection, commands, session, path, followUp);
                        }

                        @Override
                        public Runnable cloneHere() {
                            return () -> {
                                opened.hideCard();
                                com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, session, path);
                            };
                        }
                    }, followUp, opened::hideCard));
                });
                scope.setOnSoftware(() -> com.kubo.ui.tools.ToolBoard.open(connection, commands, session, "apps",
                        opened::showCard, opened::hideCard, () -> { }));
                scope.setRoads(roads(connection, commands, session));
                scope.setOnFirstRead(() -> journal.finish(com.kubo.i18n.Words.context("journal", "read"), null));
                if (wanted != null) {
                    scope.prefer(wanted);
                }
                content.getChildren().setAll(scope);
                scope.start();
            });
        }, "kubo-apps-open");
        thread.setDaemon(true);
        thread.start();
    }

    /** The network of this server, the way its own screen reads it; nothing is asked before the first reading. */
    public static AppsScope.Roads roads(ServerConnection connection, CommandService commands, RootSession session) {
        return new AppsScope.Roads() {
            private NetworkService network;

            @Override
            public NetworkMap read() {
                if (network == null) {
                    DockerService docker = new DockerService(connection, commands, session.privilege());
                    docker.detect();
                    network = new NetworkService(connection, commands, session.privilege(), docker);
                }
                return network.read();
            }

            @Override
            public void forget() {
                if (network != null) {
                    network.forget();
                }
            }
        };
    }

    /** What one of the apps commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.contains("@@pm2")) {
            return "pm2";
        }
        if (command.startsWith("supervisorctl status")) {
            return "supervisor";
        }
        if (command.startsWith("ps -o")) {
            return t("processor") + ", " + t("memory");
        }
        return null;
    }

    /** Picks this application, now or as soon as the first reading is in. */
    public void prefer(String app) {
        if (app == null) {
            return;
        }
        wanted = app;
        if (scope != null) {
            scope.prefer(app);
        }
    }

    public void show() {
        com.kubo.ui.Attentive.bind(stage, AppsScope.ATTENTION, () -> {
            if (scope != null) {
                scope.resume();
            }
        });
        stage.show();
        stage.toFront();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.close();
    }
}
