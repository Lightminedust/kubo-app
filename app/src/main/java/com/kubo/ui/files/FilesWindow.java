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
        view.setGitHub(path -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, path, null),
                folder -> com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, root, folder));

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
                view.notice(t("save or close the editors with unsaved changes first"), true);
            } else if (view.hasActiveUploads()) {
                event.consume();
                view.notice(t("transfers are still running: wait for them or cancel them first"), true);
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
