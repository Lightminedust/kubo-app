package com.kubo.ui.servers;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.SessionStore;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenWindow;

/** The servers screen in its own window, one per server. */
public final class ServersWindow {

    private ServersWindow() {
    }

    /**
     * @param linking the address to link a server at, empty to open the card without one, null for no card
     */
    public static void open(Server server, CommandService commands, RootSession root, String linking) {
        ServersScope scope = scope(server, commands, root);
        if (scope != null && linking != null) {
            scope.link(linking);
        }
    }

    /** The same, with the card that builds a bridge from it. */
    public static void openBridge(Server server, CommandService commands, RootSession root) {
        ServersScope scope = scope(server, commands, root);
        if (scope != null) {
            scope.newBridge();
        }
    }

    private static ServersScope scope(Server server, CommandService commands, RootSession root) {
        if (server == null || server.connection() == null) {
            return null;
        }
        return ScreenWindow.open("servers", server.connection(), ServersScope.ATTENTION, () -> {
            RemoteRunner runner = new RemoteRunner(server.connection(), commands, root, CommandService.Origin.LINKS);
            ServersScope made = new ServersScope(server, commands, runner, SessionStore.standard());
            made.setRootSession(root, RootButton.verifyWith(task -> {
                Thread thread = new Thread(task, "kubo-servers-root");
                thread.setDaemon(true);
                thread.start();
            }, runner::verify), made::rootChanged);
            made.openJournal(commands, CommandService.Origin.LINKS, server.connection().target().username() + "@"
                    + server.connection().target().host(), command -> command == null ? null
                    : command.startsWith("sh -s  # kubo links: ") ? command.substring("sh -s  # kubo links: ".length())
                    : command.equals(com.kubo.trust.TrustService.MARK) ? "trust" : null);
            made.start();
            return made;
        }, ServersScope::shutdown);
    }
}
