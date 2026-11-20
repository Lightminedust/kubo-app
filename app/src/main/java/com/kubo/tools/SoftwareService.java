package com.kubo.tools;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.tools.PackageManager;
import com.kubo.model.tools.Software;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which of {@link Software} a server has, and installing one when the operator asks.
 *
 * <p>The install sentence is one of {@link PackageManager}'s fixed shapes and the package names are constants of
 * {@link Software}: nothing typed ever reaches it. It always runs as root, which is what writing to /usr takes.
 * Methods block: call them off the UI thread.
 */
public final class SoftwareService {

    private static final Duration READ = Duration.ofSeconds(20);
    /** Docker pulls in a hundred megabytes; a slow mirror needs the time. */
    private static final Duration INSTALL = Duration.ofMinutes(8);

    /** Which software is there and which package manager drives this machine, in one round trip. */
    public static final String DETECT = detect();

    private final SshConnection connection;
    private final CommandService commands;
    private final RootSession root;

    public SoftwareService(SshConnection connection, CommandService commands, RootSession root) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.root = root;
    }

    /** What is there, and what could install the rest. */
    public record Reading(Set<Software> present, PackageManager manager) {
    }

    public Reading read() {
        CommandEntry raw = connection.exec(AdminPath.with(DETECT), null, READ);
        CommandEntry entry = new CommandEntry(raw.executedAt(), DETECT, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.NETWORK);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return new Reading(parse(entry.output()), ToolCommands.parseManager(entry.output()));
    }

    /** True when an install could run now, which needs root. */
    public boolean canInstall() {
        return root != null && root.isElevated();
    }

    /** Why it cannot, in a line, or empty when it can. */
    public String whyNot() {
        if (root == null || !root.isPossible()) {
            return "this account cannot become root, and installing writes to the system";
        }
        return root.isElevated() ? "" : "turn root on first: installing writes to the system";
    }

    /**
     * Installs one, handing over every line the package manager prints.
     *
     * @param onLine called on a reader thread
     */
    public CommandEntry install(Software software, PackageManager manager, Consumer<String> onLine) {
        if (!canInstall()) {
            throw new IllegalStateException(whyNot());
        }
        String command = command(software, manager);
        Privilege.Command wrapped = root.privilege().asRoot(AdminPath.with(command));
        CommandEntry raw = connection.execWatching(wrapped.command(), wrapped.input(), onLine, INSTALL);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.NETWORK);
        return entry;
    }

    /**
     * The command that installs one.
     *
     * @throws IllegalArgumentException when Kubo knows no package for it with this manager
     */
    public static String command(Software software, PackageManager manager) {
        String packages = software.packageFor(manager);
        if (packages.isEmpty()) {
            throw new IllegalArgumentException("kubo does not know which package carries " + software.title()
                    + " here");
        }
        return manager.install(packages);
    }

    static Set<Software> parse(String output) {
        Set<Software> found = EnumSet.noneOf(Software.class);
        String block = com.kubo.network.LinkCommands.section(output, "software");
        for (String line : block.split("\\R")) {
            for (Software software : Software.values()) {
                if (software.binary().equals(line.strip())) {
                    found.add(software);
                }
            }
        }
        return found;
    }

    private static String detect() {
        StringBuilder command = new StringBuilder("echo '@@software'; ");
        for (Software software : Software.values()) {
            command.append("command -v ").append(software.binary())
                    .append(" >/dev/null 2>&1 && printf '%s\\n' ").append(software.binary()).append("; ");
        }
        command.append("echo '@@manager'; ");
        for (PackageManager manager : PackageManager.values()) {
            if (manager.known()) {
                command.append("command -v ").append(manager.binary())
                        .append(" >/dev/null 2>&1 && printf '%s\\n' ").append(manager.binary()).append("; ");
            }
        }
        return command.append("true").toString();
    }
}
