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

    /** What one check found, and what it measured. */
    public record Answer(List<Finding> findings, Gauge gauge) {

        public Answer {
            findings = List.copyOf(findings);
            gauge = gauge == null ? Gauge.NONE : gauge;
        }
    }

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
        return check(area).findings();
    }

    /** What one check finds, with what it measured. */
    public Answer check(String area) {
        return switch (area) {
            case "disk" -> {
                CommandEntry entry = connection.exec(DisksParser.COMMAND);
                commands.add(entry, CommandService.Origin.MONITOR);
                if (!entry.ran()) {
                    yield new Answer(List.of(), Gauge.NONE);
                }
                var disks = DisksParser.parse(entry.output());
                yield new Answer(HealthCheck.disks(disks), HealthCheck.diskGauge(disks));
            }
            case "services" -> {
                var report = new ServiceReader(connection, commands).read();
                yield new Answer(HealthCheck.services(report), HealthCheck.serviceGauge(report));
            }
            case "apps" -> {
                var report = new AppService(connection, commands, privilege).read();
                yield new Answer(HealthCheck.apps(report), HealthCheck.appGauge(report));
            }
            case "tasks" -> {
                com.kubo.model.tasks.TasksReport report = new TaskService(connection, commands, privilege).read();
                List<Task> tasks = Task.of(report);
                yield new Answer(HealthCheck.tasks(tasks, report.logClosed()),
                        HealthCheck.taskGauge(tasks, report.logClosed()));
            }
            case "users" -> {
                var report = new UserService(connection, commands, privilege).read();
                yield new Answer(HealthCheck.users(report), HealthCheck.userGauge(report));
            }
            case "network" -> {
                var map = new NetworkService(connection, commands, privilege,
                        new DockerService(connection, commands, privilege)).read();
                yield new Answer(HealthCheck.network(map, Instant.now()), HealthCheck.networkGauge(map));
            }
            case "packages" -> {
                var inventory = new AptService(connection, commands, privilege).read();
                yield new Answer(HealthCheck.packages(inventory), HealthCheck.packageGauge(inventory));
            }
            default -> new Answer(List.of(), Gauge.NONE);
        };
    }

    /** pm2 save, from the line that says apps are not saved. */
    public CommandEntry savePm2() {
        return new AppService(connection, commands, privilege).save();
    }
}
