package com.kubo.health;

import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.docker.DockerService;
import com.kubo.model.tasks.Task;
import com.kubo.monitor.parse.DisksParser;
import com.kubo.network.NetworkService;
import com.kubo.packages.AptService;
import com.kubo.privilege.Privilege;
import com.kubo.services.ServiceReader;
import com.kubo.tasks.TaskService;
import com.kubo.users.UserService;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Runs the health checks, one screen's reading at a time: the same reads the screens make, so the verdicts are
 * theirs. Read as root when root is on, as each screen does. Methods block: call them off the UI thread.
 */
public final class HealthService {

    /** One check: the screen it reads, and what it looks at, in a few words. */
    public record Check(String area, String words) {

        /** What it reads, in the language spoken. */
        @Override
        public String words() {
            return com.kubo.i18n.Words.t(words);
        }
    }

    /** Every check, in the order they run: the quick ones first, so the screen fills while the slow ones read. */
    public static final List<Check> CHECKS = List.of(
            new Check("disk", "the disks"),
            new Check("services", "the services"),
            new Check("apps", "the apps"),
            new Check("tasks", "the tasks"),
            new Check("users", "who can sign in"),
            new Check("network", "what is exposed"),
            new Check("packages", "the updates"));

    private final SshConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    public HealthService(SshConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    /** What one check finds. A check that cannot read anything finds nothing, rather than a false alarm. */
    public List<Finding> run(String area) {
        return switch (area) {
            case "disk" -> {
                CommandEntry entry = connection.exec(DisksParser.COMMAND);
                commands.add(entry, CommandService.Origin.MONITOR);
                yield entry.ran() ? HealthCheck.disks(DisksParser.parse(entry.output())) : List.of();
            }
            case "services" -> HealthCheck.services(new ServiceReader(connection, commands).read());
            case "apps" -> HealthCheck.apps(new AppService(connection, commands, privilege).read());
            case "tasks" -> {
                com.kubo.model.tasks.TasksReport report = new TaskService(connection, commands, privilege).read();
                yield HealthCheck.tasks(Task.of(report), report.logClosed());
            }
            case "users" -> HealthCheck.users(new UserService(connection, commands, privilege).read());
            case "network" -> HealthCheck.network(new NetworkService(connection, commands, privilege,
                    new DockerService(connection, commands, privilege)).read(), Instant.now());
            case "packages" -> HealthCheck.packages(new AptService(connection, commands, privilege).read());
            default -> List.of();
        };
    }

    /** pm2 save, from the line that says apps are not saved. */
    public CommandEntry savePm2() {
        return new AppService(connection, commands, privilege).save();
    }
}
