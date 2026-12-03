package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.files.FileBrowser;
import com.kubo.ui.KuboWindow;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The file manager in its own window, sharing the session's connection and command history.
 */
public final class FilesWindow {

    /** The last files window opened, so another screen can show a path in it instead of opening a second one. */
    private static FilesWindow current;

    private final Stage stage = new Stage();
    private final FilesView view;
    private SshConnection connection;

    /**
     * Shows this path of the server in the files window: the folder opened, the file picked in it. Opens the
     * window when none is open for this connection.
     *
     * @param folder true when the path is a folder, false for a file
     */
    public static void reveal(SshConnection connection, CommandService commands, com.kubo.privilege.RootSession root,
                              String path, boolean folder) {
        if (current == null || !current.isShowing() || current.connection != connection) {
            current = new FilesWindow(connection, commands, () -> { }, root);
        }
        current.view.reveal(path, folder);
        current.show();
    }

    /**
     * Opens one file of the server in Kubo's editor, in its own window.
     *
     * @param onSaved told the path once it is saved, or null
     */
    public static void edit(SshConnection connection, CommandService commands, com.kubo.privilege.RootSession root,
                            String path, java.util.function.Consumer<String> onSaved) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        new EditorWindow(browser, path, onSaved == null ? saved -> { } : onSaved).show();
    }

    /**
     * @param openLogs opens the session history
     */
    public FilesWindow(SshConnection connection, CommandService commands, Runnable openLogs) {
        this(connection, commands, openLogs, null);
    }

    /**
     * @param root the session's root state, so the file manager can act as root when root mode is on
     */
    public FilesWindow(SshConnection connection, CommandService commands, Runnable openLogs,
                       com.kubo.privilege.RootSession root) {
        this.connection = connection;
        current = this;
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        view = new FilesView(browser);
        view.setOnLogs(openLogs);
        if (root != null) {
            view.setRootSession(root);
        }
        // A repository or a compose folder is looked at where it was found; their own screens are a click further.
        com.kubo.github.GitService git = new com.kubo.github.GitService(connection, commands, root);
        view.setGitHub(path -> view.showCard(new com.kubo.ui.github.RepoGlance(git, path,
                        () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, path, null), null,
                        view::hideCard)),
                folder -> com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, root, folder));
        com.kubo.privilege.Privilege privilege = root != null ? root.privilege()
                : new com.kubo.privilege.Privilege(com.kubo.privilege.RootAccess.NONE);
        view.setCompose(folder -> view.showCard(new com.kubo.ui.docker.ComposeGlance(
                new com.kubo.docker.DockerService(connection, commands, privilege), folder,
                new com.kubo.ui.docker.ComposeGlance.Hands() {
                    @Override
                    public void openDocker() {
                        com.kubo.ui.SoftwareCard.openScreen(com.kubo.model.tools.Software.Screen.DOCKER);
                    }

                    @Override
                    public Runnable code() {
                        return () -> view.showCard(new com.kubo.ui.github.RepoGlance(git, folder,
                                () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, folder, null),
                                null, view::hideCard));
                    }
                }, view::hideCard)));

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, view),
                Math.min(1440, screen.getWidth() - 32), Math.min(880, screen.getHeight() - 48), Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);

        stage.setTitle(t("Kubo — Files — ") + connection.target());
        stage.setMinWidth(Math.min(1000, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(640, screen.getHeight() - 48));
        stage.setScene(scene);
        com.kubo.ui.KuboWindow.maximize(stage);
        stage.setOnCloseRequest(event -> {
            // Editors close with this window: unsaved work is shown first instead of being lost.
            if (view.hasUnsavedEditors()) {
                event.consume();
                view.notice(t("unsaved changes"), true);
            } else if (view.hasActiveUploads()) {
                event.consume();
                view.notice(t("transfers running"), true);
            }
        });
        stage.setOnHidden(event -> view.shutdown());
    }

    public void show() {
        // While the operator is in this window, the screens behind it stop polling: one connection, one command
        // at a time.
        com.kubo.ui.Attentive.bind(stage, "FILES");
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
