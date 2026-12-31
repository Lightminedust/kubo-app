package com.kubo.ui.secrets;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ServerConnection;
import com.kubo.privilege.RootSession;
import com.kubo.secrets.SecretsService;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenWindow;

/** The keys and secrets screen in its own window, one per session. */
public final class KeysWindow {

    private KeysWindow() {
    }

    public static void open(ServerConnection connection, CommandService commands, RootSession root) {
        open(connection, commands, root, "");
    }

    /** @param wanted the file of a secret to show first, empty for none */
    public static void open(ServerConnection connection, CommandService commands, RootSession root, String wanted) {
        KeysScope shown = ScreenWindow.open("keys", connection, KeysScope.ATTENTION, () -> {
            RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.KEYS);
            SecretsService service = new SecretsService(runner);
            KeysScope scope = new KeysScope(service, connection.target().toString(), new KeysBoard.Hands() {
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
                    com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, path, null);
                }
            });
            scope.setRootSession(root, RootButton.verifyWith(task -> {
                Thread thread = new Thread(task, "kubo-keys-root");
                thread.setDaemon(true);
                thread.start();
            }, runner::verify), scope::rootChanged);
            scope.openJournal(commands, CommandService.Origin.KEYS, connection.target().username() + "@"
                    + connection.target().host(), command -> command != null && command.equals(SecretsService.SCAN)
                    ? com.kubo.i18n.Words.t("keys, tokens, certificates") : null);
            scope.start();
            return scope;
        }, KeysScope::shutdown);
        if (!wanted.isEmpty()) {
            shown.want(wanted);
        }
    }
}
