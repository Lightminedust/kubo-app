package com.kubo.health;

import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.NoAnswer;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ServerConnection;
import com.kubo.docker.DockerService;
import com.kubo.files.ShellQuote;
import com.kubo.model.apps.App;
import com.kubo.model.apps.Lives;
import com.kubo.model.network.Firewall;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Uses;
import com.kubo.model.tasks.TasksReport;
import com.kubo.monitor.parse.DisksParser;
import com.kubo.network.NetworkService;
import com.kubo.packages.PackageService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.services.ServiceReader;
import com.kubo.tasks.TaskService;
import com.kubo.users.UserService;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.kubo.i18n.Words.t;

/**
 * Runs the health checks, one screen's reading at a time: the same reads the screens make, so the verdicts are
 * theirs. Read as root when root is on, as each screen does. Methods block: call them off the UI thread.
 */
public final class HealthService {

    /** What one check found, what it measured, what it read of the last days, and what no verdict needs. */
    public record Answer(List<Finding> findings, Gauge gauge, List<Moment> moments, Aside aside) {

        public Answer {
            findings = List.copyOf(findings);
            gauge = gauge == null ? Gauge.NONE : gauge;
            moments = List.copyOf(moments);
            aside = aside == null ? Aside.NOTHING : aside;
        }

        public Answer(List<Finding> findings, Gauge gauge, List<Moment> moments) {
            this(findings, gauge, moments, Aside.NOTHING);
        }

        public Answer(List<Finding> findings, Gauge gauge) {
            this(findings, gauge, List.of());
        }
    }

    /**
     * What was read on the way and says nothing of how the server is: its home is drawn with it.
     *
     * @param tasks how many tasks are switched on, negative when nobody read them
     * @param day   how many of them start at each hour of the coming day, on the clock of the server
     * @param next  when each of them starts in the coming day, the first one first
     * @param zone  that clock, null when it was not read
     * @param wall  what the firewall is called, empty when there is none or nobody read it
     * @param holds whether it holds, null when nobody could tell
     */
    public record Aside(int tasks, List<Integer> day, List<Start> next, ZoneId zone, String wall, Boolean holds) {

        public static final Aside NOTHING = new Aside(-1, List.of(), List.of(), null, "", null);

        public Aside {
            day = List.copyOf(day);
            next = List.copyOf(next);
        }

        static Aside tasks(int on, List<Integer> day, List<Start> next, ZoneId zone) {
            return new Aside(on, day, next, zone, "", null);
        }

        static Aside wall(Firewall firewall) {
            return new Aside(-1, List.of(), List.of(), null, firewall.kind() == Firewall.Kind.NONE ? "" : firewall.kind().title().toLowerCase(Locale.ROOT),
                    firewall.isKnown() ? firewall.isEnforcing() : null);
        }
    }

    /**
     * When a task starts next.
     *
     * @param key    what its screen knows it by
     * @param system whether the distribution brought it, to look after itself
     */
    public record Start(String task, Instant at, String key, boolean system) {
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
            new Check("machine", "the machine"),
            new Check("services", "the services"),
            new Check("apps", "the apps"),
            new Check("tasks", "the tasks"),
            new Check("users", "who can sign in"),
            new Check("network", "what is exposed"),
            new Check("packages", "the updates"));

    /** The machine under the server: a line of its own, only for a server that has a machine to look at. */
    public static final Check HARDWARE = new Check("hardware", "the hardware");

    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;
    private final Privilege privilege;

    public HealthService(ServerConnection connection, CommandService commands, RootSession root) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.root = root;
        this.privilege = root == null ? null : root.privilege();
    }

    /** What one check finds. A check that cannot read anything finds nothing, rather than a false alarm. */
    public List<Finding> run(String area) {
        return check(area).findings();
    }

    /**
     * What one check finds, with what it measured. What the server did not answer is said, and is not taken for what is
     * not there: each check listens to the commands it sends.
     */
    public Answer check(String area) {
        CommandService own = new CommandService();
        List<CommandEntry> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        own.addLoggedListener(one -> {
            commands.add(one.entry(), one.origin(), one.typed());
            sent.add(one.entry());
        });
        try {
            return told(area, read(area, own), sent);
        } catch (RuntimeException e) {
            if (sent.stream().allMatch(CommandEntry::ran)) {
                throw e;
            }
            return told(area, new Answer(List.of(), Gauge.NONE), sent);
        }
    }

    /** With what had no answer, and without calling fine what was not read whole. */
    static Answer told(String area, Answer read, List<CommandEntry> sent) {
        List<CommandEntry> silent = sent.stream().filter(one -> !one.ran()).toList();
        if (silent.isEmpty()) {
            return read;
        }
        List<Finding> found = new java.util.ArrayList<>(read.findings().stream()
                .filter(one -> one.severity() != Finding.Severity.FINE).toList());
        found.add(Finding.silent(area, silent.size() == sent.size() ? t("the server did not answer") : silent.size() == 1
                ? t("1 reading of {0} had no answer", sent.size())
                : t("{0} readings of {1} had no answer", silent.size(), sent.size()), silent.get(0).error()));
        return new Answer(found, silent.size() == sent.size() ? Gauge.NONE : read.gauge(), read.moments(), read.aside());
    }

    private Answer read(String area, CommandService commands) {
        return switch (area) {
            case "disk" -> {
                CommandEntry entry = connection.read(DisksParser.COMMAND);
                commands.add(entry, CommandService.Origin.MONITOR);
                if (!entry.ran()) {
                    yield new Answer(List.of(), Gauge.NONE);
                }
                var disks = DisksParser.parse(entry.output());
                yield new Answer(HealthCheck.disks(disks), HealthCheck.diskGauge(disks));
            }
            case "machine" -> {
                RemoteRunner runner = runner(commands);
                CommandEntry entry = runner.reading(MachineCheck.MARK, MachineCheck.SCRIPT, runner.elevated(), Duration.ofSeconds(20));
                if (!entry.ran()) {
                    yield new Answer(List.of(), Gauge.NONE);
                }
                MachineCheck.Machine machine = MachineCheck.parse(entry.output());
                yield new Answer(MachineCheck.findings(machine, Instant.now()), Gauge.NONE);
            }
            case "services" -> {
                var report = new ServiceReader(connection, commands).read();
                yield new Answer(HealthCheck.services(report), HealthCheck.serviceGauge(report));
            }
            case "apps" -> {
                AppService service = new AppService(connection, commands, privilege);
                var report = service.read();
                // One that falls and is started again each time runs whenever it is looked at: only the journal tells.
                Lives lives = report.apps().stream().anyMatch(App::restless) ? service.lives(report) : Lives.NONE;
                yield new Answer(HealthCheck.apps(report, lives, Instant.now()), HealthCheck.appGauge(report, lives, Instant.now()));
            }
            case "tasks" -> {
                TaskService service = new TaskService(connection, commands, privilege);
                TasksReport report = service.look(service.read());
                yield new Answer(HealthCheck.tasks(report), HealthCheck.taskGauge(report), List.of(), HealthCheck.taskDay(report));
            }
            case "users" -> {
                var report = new UserService(connection, commands, privilege).read();
                yield new Answer(HealthCheck.users(report), HealthCheck.userGauge(report), Moments.of(report));
            }
            case "network" -> {
                // Asked first who it answers: refused to this account, the containers are read as root.
                DockerService docker = new DockerService(connection, commands, privilege);
                docker.detect();
                var map = new NetworkService(connection, commands, privilege, docker).read();
                yield new Answer(HealthCheck.network(map, Instant.now()), HealthCheck.networkGauge(map), List.of(), Aside.wall(map.firewall()));
            }
            case "packages" -> {
                PackageService service = new PackageService(connection, commands, privilege);
                PackagesReport report = service.read();
                Uses uses;
                try {
                    uses = service.uses(report);
                } catch (NoAnswer e) {
                    // What waits was read: that nobody said what runs is told apart, as what had no answer.
                    uses = Uses.UNREAD;
                }
                PackageBook book = new PackageBook(report, uses);
                yield new Answer(HealthCheck.packages(book), HealthCheck.packageGauge(book), Moments.of(report));
            }
            default -> new Answer(List.of(), Gauge.NONE);
        };
    }

    /** Repairs what a finding is about, when it is of the kind that can be from here. */
    public CommandEntry repair(Finding finding) {
        String names = finding.items().stream().map(one -> ShellQuote.quote(one.name())).collect(Collectors.joining(" "));
        return switch (finding.fix()) {
            case PM2_SAVE -> new AppService(connection, commands, privilege).save();
            case PM2_AT_BOOT -> {
                AppService apps = new AppService(connection, commands, privilege);
                yield apps.boot(apps.read(), true);
            }
            case SERVICES_AT_BOOT -> runner(commands).asRoot("systemctl enable " + names, Duration.ofSeconds(60));
            case CONTAINERS_AT_BOOT -> docker("docker update --restart unless-stopped " + names, Duration.ofSeconds(60));
            case CLOCK -> runner(commands).asRoot("timedatectl set-ntp true", Duration.ofSeconds(30));
            case NONE -> throw new IllegalArgumentException("nothing repairs this from here: " + finding.title());
        };
    }

    /** What the disks could be rid of; null when the server did not say. */
    public List<Space.Room> room() {
        RemoteRunner runner = runner(commands);
        CommandEntry entry = runner.reading(Space.MARK, Space.SCRIPT, runner.elevated(), Duration.ofSeconds(90));
        return entry.ran() ? Space.parse(entry.output()) : null;
    }

    public CommandEntry free(Space.Room room) {
        Duration most = Duration.ofSeconds(Space.seconds(room));
        return Space.docker(room) ? docker(Space.command(room), most) : runner(commands).asRoot(Space.command(room), most);
    }

    /** Whether it can be done now, or root has to be on first. */
    public boolean elevated() {
        return runner(commands).elevated();
    }

    /** An account of Docker's group needs no root for it. */
    private CommandEntry docker(String command, Duration most) {
        RemoteRunner runner = runner(commands);
        return runner.elevated() ? runner.asRoot(command, most) : runner.run(command, most);
    }

    private RemoteRunner runner(CommandService commands) {
        return new RemoteRunner(connection, commands, root, CommandService.Origin.MONITOR);
    }
}
