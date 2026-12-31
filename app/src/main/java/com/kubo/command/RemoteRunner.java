package com.kubo.command;

import com.kubo.connection.ServerConnection;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * Sends commands for one screen: as the signed in account or as root, every one of them in the journal.
 *
 * <p>The journal records the command as the screen wrote it, never the sudo wrapping around it, and never what is
 * sent on standard input: a script of SQL goes there, and so would anything that should not sit in a log.
 * Methods block: call them off the UI thread.
 */
public final class RemoteRunner {

    /** How a command reaches the server, so tests can stand in for it. */
    public interface Wire {
        CommandEntry run(String command, byte[] input, Duration timeout);
    }

    private final Wire wire;
    /** Null when the wire is a test's. */
    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;
    private final CommandService.Origin origin;

    public RemoteRunner(ServerConnection connection, CommandService commands, RootSession root,
                        CommandService.Origin origin) {
        this(connection::exec, connection, commands, root, origin);
    }

    public RemoteRunner(Wire wire, CommandService commands, RootSession root, CommandService.Origin origin) {
        this(wire, null, commands, root, origin);
    }

    private RemoteRunner(Wire wire, ServerConnection connection, CommandService commands, RootSession root,
                         CommandService.Origin origin) {
        this.connection = connection;
        this.wire = Objects.requireNonNull(wire, "wire");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.root = root;
        this.origin = Objects.requireNonNull(origin, "origin");
    }

    /** True when root is on, so a root command can run now without asking anything. */
    public boolean elevated() {
        return root != null && root.isElevated();
    }

    /** True when this account can become root at all. */
    public boolean rootPossible() {
        return root != null && root.isPossible();
    }

    /** Runs a command as the signed in account. */
    public CommandEntry run(String command, Duration timeout) {
        return send(command, null, false, timeout);
    }

    /**
     * Runs a command as root.
     *
     * @throws IllegalStateException when root is not on
     */
    public CommandEntry asRoot(String command, Duration timeout) {
        return send(command, null, true, timeout);
    }

    /**
     * Runs a command that reads a script on its standard input, as root or not.
     *
     * @param script sent on standard input and never written to the journal
     */
    public CommandEntry reading(String command, String script, boolean asRoot, Duration timeout) {
        return send(command, script, asRoot, timeout);
    }

    /**
     * A command wrapped to run as root, without sending it: for the rare read whose output must never reach the
     * journal.
     *
     * @param readingInput true when the command reads its own data on standard input after the password
     * @throws IllegalStateException when root is not on
     */
    public Privilege.Command rootCommand(String command, boolean readingInput) {
        if (!elevated()) {
            throw new IllegalStateException(com.kubo.i18n.Words.t("this needs root: turn root on"));
        }
        String sent = AdminPath.with(command);
        return readingInput ? root.privilege().asRootReadingInput(sent) : root.privilege().asRoot(sent);
    }

    /**
     * The same as {@link #reading}, for an answer that is nobody's log, such as the rows of a table: the journal
     * keeps the command and how it ended, not what came back.
     */
    public CommandEntry unrecorded(String command, String script, boolean asRoot, Duration timeout) {
        CommandEntry entry = exchange(command, script, asRoot, timeout);
        commands.add(new CommandEntry(entry.executedAt(), command, asRoot, entry.exitCode(), "", entry.error(),
                entry.duration()), origin);
        return entry;
    }

    /**
     * Runs a command whose output goes straight into a stream on this computer, such as a backup.
     *
     * @throws IllegalStateException when the runner has no connection of its own, as in tests
     */
    public CommandEntry into(String command, boolean asRoot, OutputStream sink, LongConsumer received,
                             BooleanSupplier cancelled, Duration timeout) {
        if (connection == null) {
            throw new IllegalStateException("no connection to stream from");
        }
        String sent = AdminPath.with(command);
        byte[] input = null;
        if (asRoot) {
            Privilege.Command wrapped = rootCommand(command, false);
            sent = wrapped.command();
            input = wrapped.input();
        }
        CommandEntry raw = connection.execInto(sent, input, sink, received, cancelled, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, asRoot, raw.exitCode(), "", raw.error(),
                raw.duration());
        commands.add(entry, origin);
        return entry;
    }

    /** Writes an entry into the journal as this runner's screen, for a command sent some other way. */
    public void note(CommandEntry entry) {
        commands.add(entry, origin);
    }

    /** Checks a root command for the root button. */
    public CommandEntry verify(Privilege.Command command) {
        return wire.run(command.command(), command.input(), Duration.ofSeconds(20));
    }

    private CommandEntry send(String command, String script, boolean asRoot, Duration timeout) {
        CommandEntry entry = exchange(command, script, asRoot, timeout);
        commands.add(entry, origin);
        return entry;
    }

    private CommandEntry exchange(String command, String script, boolean asRoot, Duration timeout) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("cancelled");
        }
        byte[] data = script == null ? null : script.getBytes(StandardCharsets.UTF_8);
        String sent = AdminPath.with(command);
        byte[] input = data;
        if (asRoot) {
            if (!elevated()) {
                throw new IllegalStateException(com.kubo.i18n.Words.t("this needs root: turn root on"));
            }
            Privilege privilege = root.privilege();
            Privilege.Command wrapped = data == null ? privilege.asRoot(sent) : privilege.asRootReadingInput(sent);
            sent = wrapped.command();
            input = join(wrapped.input(), data);
        }
        CommandEntry raw = wire.run(sent, input, timeout);
        return new CommandEntry(raw.executedAt(), command, asRoot, raw.exitCode(), raw.output(), raw.error(),
                raw.duration());
    }

    private static byte[] join(byte[] first, byte[] second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }
}
