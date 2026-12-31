package com.kubo.links;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * An administrator's connection to another server, made through this one: what makes, changes or removes the
 * account a link signs in with over there. Going through this server is the point: the other server sees this one's
 * address, the one the link's key is then limited to, and it may let nobody else in. Closed once the work is done.
 * Methods block: call them off the UI thread.
 */
public final class AdminReach implements AutoCloseable {

    private final ServerConnection connection;
    private final RootSession root;
    private final CommandService commands = new CommandService();
    private final RemoteRunner runner;
    private final Runnable stopForwarding;

    private AdminReach(ServerConnection connection, RootAccess access, Consumer<CommandEntry> journal) {
        this.connection = connection;
        this.root = new RootSession(access);
        this.runner = new RemoteRunner(connection, commands, root, CommandService.Origin.LINKS);
        String where = connection.target().username() + "@" + connection.target().host();
        // What is run over there goes into this server's journal too, marked with where it ran.
        stopForwarding = commands.addListener((entry, origin) -> journal.accept(new CommandEntry(entry.executedAt(),
                "[" + where + "]  " + entry.command(), entry.asRoot(), entry.exitCode(), entry.output(),
                entry.error(), entry.duration())));
    }

    /**
     * Signs in to the other server through {@code via}, then finds out how the account becomes root there.
     *
     * @param prompt asked about the other server's host key the first time Kubo meets it
     * @param journal told every command run over there
     */
    public static AdminReach open(ServerConnection via, SshTarget target, SshCredentials credentials,
                                  SshConnection.HostKeyPrompt prompt, Consumer<CommandEntry> journal)
            throws SshConnectionException {
        Objects.requireNonNull(via, "via");
        ServerConnection opened = SshConnection.openThrough(via, target, credentials, prompt, List.of());
        CommandEntry detected = opened.exec(RootAccess.DETECT);
        RootAccess access = detected.ran() ? RootAccess.parse(detected.output()) : RootAccess.UNKNOWN;
        AdminReach reach = new AdminReach(opened, access, journal == null ? entry -> { } : journal);
        reach.commands.add(detected, CommandService.Origin.LINKS);
        return reach;
    }

    /** How the account becomes root over there. */
    public RootAccess access() {
        return root.access();
    }

    /** True once root commands can run over there without asking anything more. */
    public boolean elevated() {
        return root.isElevated();
    }

    /** True while sudo still wants the account's password. */
    public boolean needsPassword() {
        return root.needsPassword();
    }

    /**
     * Gives sudo the account's password, checked at once.
     *
     * @return true once sudo took it
     * @throws com.kubo.command.NoAnswer when the server did not answer: the password is then neither right nor wrong
     */
    public boolean sudo(char[] password) {
        root.privilege().setPassword(password);
        CommandEntry checked = runner.verify(root.privilege().verifyPassword());
        if (checked != null && checked.success()) {
            root.refresh();
            return true;
        }
        root.privilege().wipe();
        if (checked != null) {
            checked.answered();
        }
        return false;
    }

    /** Runs commands over there, as root once {@link #elevated()}. */
    public RemoteRunner runner() {
        return runner;
    }

    public ServerConnection connection() {
        return connection;
    }

    public SshTarget target() {
        return connection.target();
    }

    @Override
    public void close() {
        stopForwarding.run();
        root.close();
        connection.close();
    }
}
