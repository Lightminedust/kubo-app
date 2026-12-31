package com.kubo.tools;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.model.tools.Tool;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/** Reads which probes the server has and runs them. Methods block: call them off the UI thread. */
public final class ToolService {

    private static final Duration READ_TIMEOUT = Duration.ofSeconds(20);
    /** Three pings, three rounds of mtr or a whois to the other side of the world all fit inside this. */
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(40);

    private final ServerConnection connection;
    private final CommandService commands;

    public ToolService(ServerConnection connection, CommandService commands) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
    }

    /**
     * Runs one probe and returns what the server printed, whether it worked or not.
     *
     * <p>None of them needs root and all of them are bounded by their own arguments, so a probe cannot outlive
     * the click that started it.
     */
    public CommandEntry probe(String command) {
        return OnlyReading.of(() -> probeNow(command));
    }

    private CommandEntry probeNow(String command) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, PROBE_TIMEOUT);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }

    /** What is already there. Reading needs nothing special. */
    public Set<Tool> present() {
        return OnlyReading.of(() -> presentNow());
    }

    private Set<Tool> presentNow() {
        return ToolCommands.parseTools(run(ToolCommands.DETECT).answered().output());
    }

    private CommandEntry run(String command) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, READ_TIMEOUT);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }

}
