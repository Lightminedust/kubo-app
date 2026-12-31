package com.kubo.ui.containers;

import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.kubernetes.KubeCommands;
import com.kubo.privilege.RootSession;
import com.kubo.ui.ScreenWindow;
import com.kubo.ui.docker.DockerRoom;
import com.kubo.ui.docker.DockerScope;
import com.kubo.ui.machines.MachinesScope;

/**
 * What a server runs in boxes of their own, in one window: its containers, the cluster it belongs to and its virtual
 * machines. One window per session, and a door in it for each of the three the server has.
 */
public final class ContainersWindow {

    /** What stands behind a door. */
    public static final String DOCKER = "docker";
    public static final String KUBERNETES = "kubernetes";
    public static final String MACHINES = "machines";

    private ContainersWindow() {
    }

    /** @param wanted the door to open, empty for the first one the server has */
    public static void open(ServerConnection connection, CommandService commands, RootSession root, String wanted) {
        show(connection, commands, root, wanted);
    }

    /** Opens docker's page on the stack of a folder. */
    public static void openStack(ServerConnection connection, CommandService commands, RootSession root, String folder) {
        show(connection, commands, root, DOCKER).wantStack(folder);
    }

    /** Opens docker's page on one container. */
    public static void openBox(ServerConnection connection, CommandService commands, RootSession root, String name) {
        show(connection, commands, root, DOCKER).wantStack(DockerScope.BOX + name);
    }

    private static ContainersView show(ServerConnection connection, CommandService commands, RootSession root,
                                       String wanted) {
        boolean[] made = {false};
        ContainersView shown = ScreenWindow.open("containers", connection, DockerScope.ATTENTION, () -> {
            made[0] = true;
            return new ContainersView(connection, commands, root, wanted);
        }, ContainersView::shutdown, ContainersView::resume);
        if (!made[0]) {
            shown.want(wanted);
        }
        return shown;
    }

    /** What one of this window's commands asks, in a few words, or null for one not worth a line. */
    public static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(ContainersView.LOOK)) {
            return "docker, kubernetes, kvm";
        }
        if (command.contains("echo '@@nodes'")) {
            return com.kubo.i18n.Words.t("cluster");
        }
        if (command.contains(KubeCommands.MARK)) {
            return command.contains(" logs ") ? com.kubo.i18n.Words.t("logs") : null;
        }
        String machines = MachinesScope.asked(command);
        return machines != null ? machines : DockerRoom.words(command);
    }
}
