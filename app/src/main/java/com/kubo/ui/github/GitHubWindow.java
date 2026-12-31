package com.kubo.ui.github;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.files.FileBrowser;
import com.kubo.github.GitHubService;
import com.kubo.github.GitService;
import com.kubo.model.files.DirectoryListing;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Attentive;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.PathPicker;
import com.kubo.ui.RootButton;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The github screen in its own window. One per session: every screen that opens it, from the files menu to an
 * app's folder, opens the same one at the folder it asks for.
 */
public final class GitHubWindow {

    /** One window per server, so every screen that opens it for that server opens the same one. */
    private static final java.util.Map<ServerConnection, GitHubWindow> SHARED = new java.util.IdentityHashMap<>();

    private final Stage stage = new Stage();
    private final ServerConnection connection;
    private final GitHubScope scope;
    private final ExecutorService lister = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-github-folders");
        thread.setDaemon(true);
        return thread;
    });

    /** Shows the github window of this server, opening it when it is not there yet. */
    public static GitHubWindow open(ServerConnection connection, CommandService commands, RootSession root) {
        GitHubWindow shared = SHARED.get(connection);
        if (shared == null || !shared.isShowing()) {
            if (shared != null) {
                shared.close();
            }
            shared = new GitHubWindow(connection, commands, root);
            SHARED.put(connection, shared);
        }
        shared.show();
        return shared;
    }

    /**
     * Shows one folder of the server as a repository.
     *
     * @param followUp what to offer once a pull has brought new code, or null
     */
    public static void openPath(ServerConnection connection, CommandService commands, RootSession root, String path,
                                GitHubScope.FollowUp followUp) {
        GitHubWindow window = open(connection, commands, root);
        if (followUp != null) {
            window.scope.setFollowUp(followUp);
        }
        window.scope.open(path);
    }

    /** Opens the clone card, set to clone inside this folder. */
    public static void cloneInto(ServerConnection connection, CommandService commands, RootSession root,
                                 String folder) {
        open(connection, commands, root).scope.cloneInto(folder);
    }

    /** Closes this server's github window, when the server is left. */
    public static void closeShared(ServerConnection connection) {
        GitHubWindow shared = SHARED.remove(connection);
        if (shared != null) {
            shared.close();
        }
    }

    /** Opens a page in the browser of this computer; where there is none, its address is copied. */
    public static void openLink(ExecutorService worker, String url) {
        worker.execute(() -> {
            try {
                com.kubo.platform.Host.openLink(url);
            } catch (java.io.IOException | RuntimeException unavailable) {
                Platform.runLater(() -> {
                    javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
                    content.putString(url);
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                });
            }
        });
    }

    /** What a github screen asks of the session around it, wherever it is shown. */
    public static GitHubScope.Hands hands(ServerConnection connection, CommandService commands, RootSession root, ExecutorService checks,
            Runnable again) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        return new GitHubScope.Hands() {
            @Override
            public void openFiles(String path, boolean folder) {
                com.kubo.ui.files.FilesWindow.reveal(connection, commands, root, path, folder);
            }

            @Override
            public void edit(String path, Runnable saved) {
                com.kubo.ui.files.FilesWindow.edit(connection, commands, root, path, its -> Platform.runLater(saved));
            }

            @Override
            public void software(Consumer<Region> show, Runnable hide) {
                com.kubo.ui.tools.ToolBoard.open(connection, commands, root, "github", show, hide, again);
            }

            @Override
            public PathPicker.Lister folders() {
                return (path, done) -> checks.execute(() -> {
                    DirectoryListing listing;
                    try {
                        listing = browser.list(path);
                    } catch (RuntimeException failed) {
                        listing = DirectoryListing.failed(path, failed.getMessage() == null ? "unreadable"
                                : failed.getMessage());
                    }
                    DirectoryListing read = listing;
                    Platform.runLater(() -> done.accept(read));
                });
            }

            @Override
            public void browse(String url) {
                if (!url.startsWith("https://github.com/") && !url.equals("https://cli.github.com")) {
                    return;
                }
                openLink(checks, url);
            }

            @Override
            public BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify() {
                return RootButton.verifyWith(checks, command -> connection.exec(command.command(), command.input(),
                        Duration.ofSeconds(20)));
            }
        };
    }

    /** The history of a repository as a graph. */
    public static void openGraph(ServerConnection connection, CommandService commands, RootSession root, String path) {
        open(connection, commands, root).scope.openGraph(path);
    }

    private GitHubWindow(ServerConnection connection, CommandService commands, RootSession root) {
        this.connection = connection;
        GitHubScope.Hands hands = hands(connection, commands, root, lister, () -> GitHubWindow.this.scope.start());
        scope = new GitHubScope(new GitService(connection, commands, root), new GitHubService(connection, commands),
                hands, connection.target().toString());
        scope.setRootSession(root);
        scope.setKeys(new com.kubo.secrets.SecretsService(new com.kubo.command.RemoteRunner(connection, commands, root,
                CommandService.Origin.KEYS)), new com.kubo.ui.secrets.KeysBoard.Hands() {
                    @Override
                    public void reveal(String path, boolean folder) {
                        com.kubo.ui.files.FilesWindow.reveal(connection, commands, root, path, folder);
                    }

                    @Override
                    public void read(String path) {
                        com.kubo.ui.files.FilesWindow.read(connection, commands, root, path);
                    }

                    @Override
                    public void repository(String path) {
                        // The screen opens it itself.
                    }
                }, () -> com.kubo.ui.secrets.KeysWindow.open(connection, commands, root));

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(scope)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — github — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "github");
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(640, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> {
            SHARED.remove(connection, this);
            scope.shutdown();
            lister.shutdownNow();
        });
        Attentive.bind(stage, GitHubScope.ATTENTION);
        scope.openJournal(commands, connection.target().username() + "@" + connection.target().host());
        scope.start();
    }

    public void show() {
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
