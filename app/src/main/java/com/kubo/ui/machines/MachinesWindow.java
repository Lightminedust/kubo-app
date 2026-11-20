package com.kubo.ui.machines;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.machines.VmService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenWindow;

/** The virtual machines screen in its own window, one per session. */
public final class MachinesWindow {

    private MachinesWindow() {
    }

    public static void open(SshConnection connection, CommandService commands, RootSession root) {
        ScreenWindow.open("machines", connection, MachinesScope.ATTENTION, () -> {
            RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.MACHINES);
            VmService service = new VmService(runner);
            MachinesScope scope = new MachinesScope(service, connection.target().toString());
            scope.setRootSession(root, RootButton.verifyWith(task -> {
                Thread thread = new Thread(task, "kubo-machines-root");
                thread.setDaemon(true);
                thread.start();
            }, runner::verify), scope::rootChanged);
            scope.openJournal(commands, CommandService.Origin.MACHINES, connection.target().username() + "@"
                    + connection.target().host(), "proxmox or libvirt, and the machines they run",
                    MachinesWindow::words);
            scope.start();
            return scope;
        }, MachinesScope::shutdown);
    }

    /** What one of the machines commands asks, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.machines.VmCommands.DETECT)) {
            return "proxmox or libvirt";
        }
        if (command.equals(com.kubo.machines.VmCommands.PROXMOX)) {
            return "the proxmox cluster and its machines";
        }
        if (command.contains("echo '@@stats'")) {
            return "the host and libvirt's machines";
        }
        return null;
    }
}
