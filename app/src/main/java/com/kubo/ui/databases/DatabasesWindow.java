package com.kubo.ui.databases;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.databases.DbService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenWindow;
import com.kubo.ui.SoftwareCard;

import java.util.concurrent.Executor;

/** The databases screen in its own window, one per session. */
public final class DatabasesWindow {

    private DatabasesWindow() {
    }

    public static void open(SshConnection connection, CommandService commands, RootSession root) {
        open(connection, commands, root, "");
    }

    /** @param container the container whose database to show first, empty for the first one found */
    public static void open(SshConnection connection, CommandService commands, RootSession root, String container) {
        DatabaseScope shown = ScreenWindow.open("databases", connection, DatabaseScope.ATTENTION, () -> {
            RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.DATABASES);
            DbService service = new DbService(runner);
            DatabaseScope[] scope = new DatabaseScope[1];
            scope[0] = new DatabaseScope(service, () -> SoftwareCard.open(connection, commands, root,
                    scope[0]::showOverlay, scope[0]::hideOverlay), connection.target().toString());
            Executor checks = task -> {
                Thread thread = new Thread(task, "kubo-databases-root");
                thread.setDaemon(true);
                thread.start();
            };
            scope[0].setRootSession(root, RootButton.verifyWith(checks, runner::verify), scope[0]::rootChanged);
            scope[0].openJournal(commands, CommandService.Origin.DATABASES, connection.target().username() + "@"
                    + connection.target().host(), DatabasesWindow::words);
            scope[0].start();
            return scope[0];
        }, DatabaseScope::shutdown);
        if (!container.isEmpty()) {
            shown.prefer(container);
        }
    }

    private static final java.util.regex.Pattern IN_CONTAINER =
            java.util.regex.Pattern.compile("^docker exec -i '?([A-Za-z0-9][A-Za-z0-9_.-]*)'? ");

    /** What one of the databases commands asks, in a few words, or null for one not worth a line. */
    public static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.databases.DbCommands.DETECT)) {
            return "postgres and mysql";
        }
        if (command.equals(com.kubo.databases.DbCommands.dockerPs())) {
            return "containers";
        }
        java.util.regex.Matcher container = IN_CONTAINER.matcher(command);
        if (container.find()) {
            return container.group(1);
        }
        if (command.contains("runuser -u postgres -- psql")) {
            return "postgres";
        }
        if (command.contains("command -v mariadb || command -v mysql")) {
            return "mysql";
        }
        return null;
    }
}
