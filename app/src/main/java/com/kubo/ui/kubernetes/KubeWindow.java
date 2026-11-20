package com.kubo.ui.kubernetes;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.kubernetes.KubeService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenWindow;
import com.kubo.ui.SoftwareCard;

/** The Kubernetes screen in its own window, one per session. */
public final class KubeWindow {

    private KubeWindow() {
    }

    public static void open(SshConnection connection, CommandService commands, RootSession root) {
        ScreenWindow.open("kubernetes", connection, KubeScope.ATTENTION, () -> {
            RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.KUBERNETES);
            KubeService service = new KubeService(runner);
            KubeScope[] scope = new KubeScope[1];
            scope[0] = new KubeScope(service, () -> SoftwareCard.open(connection, commands, root,
                    scope[0]::showOverlay, scope[0]::hideOverlay), connection.target().toString());
            scope[0].setRootSession(root, RootButton.verifyWith(task -> {
                Thread thread = new Thread(task, "kubo-kubernetes-root");
                thread.setDaemon(true);
                thread.start();
            }, runner::verify), scope[0]::rootChanged);
            scope[0].openJournal(commands, CommandService.Origin.KUBERNETES, connection.target().username() + "@"
                    + connection.target().host(), "the cluster: its nodes, workloads, pods and services",
                    KubeWindow::words);
            scope[0].start();
            return scope[0];
        }, KubeScope::shutdown);
    }

    /** What one of the kubernetes commands asks, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.kubernetes.KubeCommands.DETECT)) {
            return "kubectl, k3s or microk8s";
        }
        if (command.contains("echo '@@nodes'")) {
            return "nodes, workloads, pods, services, what they use";
        }
        if (command.contains(" logs ")) {
            return "a pod's logs";
        }
        return null;
    }
}
