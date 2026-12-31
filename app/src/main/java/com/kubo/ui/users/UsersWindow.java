package com.kubo.ui.users;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import com.kubo.users.UserCommands;
import com.kubo.users.UserService;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The accounts and keys in their own window, with the journal saying what is asked until the first reading lands.
 */
public final class UsersWindow {

    /** One window per server, so every screen that opens it for that server opens the same one. */
    private static final java.util.Map<ServerConnection, UsersWindow> SHARED = new java.util.IdentityHashMap<>();

    private final Stage stage = new Stage();
    /** Closed while the server was still being asked: its screen is not made any more, nothing would ever stop it. */
    private boolean closed;
    private final ServerConnection connection;
    private String wanted;
    private boolean wantedAddKey;
    private boolean read;
    private final java.util.List<java.util.function.Consumer<UsersScope>> waiting = new java.util.ArrayList<>();
    private final StackPane root = new StackPane();
    private final StackPane content = new StackPane();
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(UsersWindow::words);
    private final Runnable stopJournal;
    private UsersScope scope;

    /**
     * Shows the users window of this server, opening it when it is not there yet.
     *
     * @param account the account to pick in it, or null to leave the choice alone
     * @param addKey  also opens the card that adds a key to that account
     */
    public static void open(ServerConnection connection, CommandService commands, RootSession rootSession,
                            String account, boolean addKey) {
        UsersWindow shared = SHARED.get(connection);
        if (shared == null || !shared.isShowing()) {
            if (shared != null) {
                shared.close();
            }
            shared = new UsersWindow(connection, commands, rootSession);
            SHARED.put(connection, shared);
        }
        shared.prefer(account, addKey);
        shared.show();
    }

    /** Shows the users window with the card for a new account open on it. */
    public static void openNewAccount(ServerConnection connection, CommandService commands, RootSession rootSession) {
        open(connection, commands, rootSession, null, false);
        SHARED.get(connection).whenRead(UsersScope::newAccount);
    }

    private void whenRead(java.util.function.Consumer<UsersScope> action) {
        if (scope != null && read) {
            action.accept(scope);
        } else {
            waiting.add(action);
        }
    }

    /** Closes this server's users window, when the server is left. */
    public static void closeShared(ServerConnection connection) {
        UsersWindow shared = SHARED.remove(connection);
        if (shared != null) {
            shared.close();
        }
    }

    private void prefer(String account, boolean addKey) {
        if (account == null) {
            return;
        }
        wanted = account;
        wantedAddKey = addKey;
        if (scope != null) {
            scope.prefer(account, addKey);
        }
    }

    public UsersWindow(ServerConnection connection, CommandService commands, RootSession rootSession) {
        this.connection = connection;
        root.getStyleClass().add("scope-view");
        root.getChildren().addAll(content, journal);
        String who = connection.target().username() + "@" + connection.target().host();
        journal.start(com.kubo.i18n.Words.t("reading"), who);
        stopJournal = journal.follow(commands, CommandService.Origin.USERS);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(root)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — " + com.kubo.i18n.Words.t("users") + " — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "users");
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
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
            UserService service = new UserService(connection, commands, session.privilege());
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                scope = new UsersScope(service);
                scope.setRootSession(session);
                scope.setConsole(new com.kubo.ui.ServerConsole(connection, commands, session, "USERS", CommandService.Origin.USERS, java.util.Set
                        .of()));
                scope.setKeys(com.kubo.keys.KeyRing.standard(), com.kubo.connection.SessionStore.standard(),
                        connection.target().username(), connection.target().host(), connection.target().port());
                scope.setBrowser(path -> com.kubo.ui.files.FilesWindow.reveal(connection, commands, session, path, true));
                UsersScope created = scope;
                scope.setOnFirstRead(() -> {
                    journal.finish(com.kubo.i18n.Words.context("journal", "read"), null);
                    read = true;
                    waiting.forEach(action -> action.accept(created));
                    waiting.clear();
                });
                if (wanted != null) {
                    scope.prefer(wanted, wantedAddKey);
                }
                content.getChildren().setAll(scope);
                scope.start();
            });
        }, "kubo-users-open");
        thread.setDaemon(true);
        thread.start();
    }

    /** What one of the users commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(UserCommands.READ)) {
            return com.kubo.i18n.Words.t("accounts and keys");
        }
        return null;
    }

    public void show() {
        com.kubo.ui.Attentive.bind(stage, UsersScope.ATTENTION, () -> {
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
