package com.kubo.apps;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.privilege.Privilege;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads and drives what PM2 and supervisor keep running on the server.
 *
 * <p>PM2 is read as the connected account, because PM2 is per account: root's PM2 is another list. Supervisor
 * is read as root when root is on, because its socket is usually root's alone.
 *
 * <p>The history keeps the plain command, never the PATH prepended to find PM2 and never the sudo wrapper.
 * Methods block: call them off the UI thread.
 */
public final class AppService {

    private static final Duration READ = Duration.ofSeconds(25);
    /** A reload waits for every worker of a cluster to come back, one after the other. */
    private static final Duration ACT = Duration.ofMinutes(2);
    private static final Duration CHECK = Duration.ofSeconds(20);
    private static final Duration INSTALL = Duration.ofMinutes(5);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;
    /** The cores' counters at the reading before, to tell how busy each was since. */
    private long[][] ticks;
    /** What was read of PM2's journal, as far as its first {@code told} bytes. */
    private final List<LifeCommands.Event> journal = new ArrayList<>();
    private long told;
    private Lives lives = Lives.NONE;
    /** What the applications looked like when the journals were last read: they are read again when that changes. */
    private String looked = "";
    /** Supervisor answered the account itself: its socket is not root's alone here. */
    private volatile boolean supervisorOpen;

    public AppService(ServerConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    /** Checks a sudo password with a harmless command, without recording it. */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), CHECK);
    }

    /** True when root is possible here but the sudo password has not been given yet. */
    public boolean needsPassword() {
        return privilege != null && privilege.available() && privilege.needsPassword();
    }

    /** True when this account can become root at all. */
    public boolean rootPossible() {
        return privilege != null && privilege.available();
    }

    /** True when supervisor does what it is asked for as things stand, without a password to ask for first. */
    public boolean reachesSupervisor() {
        return supervisorOpen || rootPossible() && !privilege.needsPassword();
    }

    public AppsReport read() {
        return OnlyReading.of(() -> readNow());
    }

    private AppsReport readNow() {
        List<String> notes = new ArrayList<>();
        CommandEntry entry = run(AppCommands.READ, READ).answered();
        String output = entry.output();
        if (output.isBlank()) {
            notes.add(entry.error().isBlank() ? "no answer" : firstLine(entry.error()));
        }
        int cores = AppCommands.cores(output);
        long[] memory = AppCommands.memory(output);
        String pm2Section = AppCommands.section(output, "pm2");
        boolean pm2 = !pm2Section.isBlank() && !pm2Section.strip().equals("ABSENT");
        List<AppProcess> processes = new ArrayList<>(pm2 ? AppCommands.parsePm2(pm2Section) : List.of());
        if (pm2 && processes.isEmpty() && !pm2Section.contains("[")) {
            notes.add("pm2 lists nothing");
        }
        Map<String, Integer> saved = AppCommands.saved(AppCommands.section(output, "dump"));
        // Without an answer from PM2 there is no telling what it has.
        List<String> dropped = pm2 && pm2Section.contains("[") ? AppCommands.dropped(saved, processes) : List.of();
        String boot = AppCommands.section(output, "boot").strip();
        Map<Integer, List<App.Listening>> sockets = AppCommands.parseSockets(AppCommands.section(output, "sockets"));
        boolean supervisor = AppCommands.section(output, "supervisor").strip().equals("PRESENT");

        if (supervisor) {
            CommandEntry status = runAsRoot(AppCommands.SUPERVISOR_STATUS, READ);
            List<AppProcess> programs = AppCommands.parseSupervisor(status.output(), Instant.now());
            supervisorOpen = !programs.isEmpty() && !status.asRoot();
            if (programs.isEmpty() && !status.success()) {
                String said = status.error().isBlank() ? status.output() : status.error();
                notes.add(said.toLowerCase(java.util.Locale.ROOT).contains("permission")
                        ? "supervisor: needs root"
                        : "supervisor: no answer");
            }
            processes.addAll(withStats(programs));
        }
        List<App> apps = AppCommands.group(processes, sockets, saved);
        long[][] counters = AppCommands.coreTicks(output);
        List<Double> loads = AppCommands.coreLoads(ticks, counters);
        if (counters.length > 0) {
            ticks = counters;
        }
        return new AppsReport(pm2, supervisor, apps, cores, memory[0], memory[1], boot, notes,
                AppCommands.host(output), loads, AppCommands.load(output), dropped);
    }

    /**
     * What happened to the applications of a reading, by the journals of their managers. The server is asked only when
     * something happened since the last time: a process that changed, or one more restart.
     */
    public Lives lives(AppsReport report) {
        return OnlyReading.of(() -> livesNow(report));
    }

    private Lives livesNow(AppsReport report) {
        String look = report.apps().stream().flatMap(app -> app.processes().stream().map(one -> app.key() + one.id() + " "
                + one.pid() + " " + one.status() + " " + one.restarts())).collect(Collectors.joining("|"));
        if (look.equals(looked)) {
            return lives;
        }
        boolean pm2 = report.apps().stream().anyMatch(app -> app.manager() == Manager.PM2);
        boolean supervisor = report.apps().stream().anyMatch(app -> app.manager() == Manager.SUPERVISOR);
        String own = pm2 ? run(LifeCommands.pm2(told), READ).answered().output() : "";
        String root = supervisor ? runAsRoot(LifeCommands.SUPERVISOR, READ).answered().output() : "";
        long size = LifeCommands.size(own);
        if (size < told) {
            journal.clear();
        }
        told = size;
        journal.addAll(LifeCommands.parsePm2(AppCommands.section(own, "life")));
        List<LifeCommands.Event> programs = LifeCommands.parseSupervisor(AppCommands.section(root, "life"));
        String said = own.isBlank() ? root : own;
        LocalDateTime booted = LifeCommands.booted(said);
        Map<String, AppLife> found = new HashMap<>();
        for (App app : report.apps()) {
            found.put(app.key(), app.manager() == Manager.PM2 ? LifeCommands.life(Set.of(app.name()), journal, booted)
                    // Supervisor's journal names a program without its group.
                    : LifeCommands.life(app.processes().stream().map(one -> one.app().substring(one.app().lastIndexOf(':') + 1))
                            .collect(Collectors.toSet()), programs, booted));
        }
        lives = new Lives(found, LifeCommands.clock(said), Instant.now(), booted,
                LifeCommands.parseAutostart(AppCommands.section(root, "auto")), AppCommands.section(root, "boot").strip());
        looked = look;
        return lives;
    }

    /** Supervisor's programs with the CPU and memory ps gives for their pids. */
    private List<AppProcess> withStats(List<AppProcess> programs) {
        String command = AppCommands.stats(programs.stream().map(AppProcess::pid).toList());
        if (command.isEmpty()) {
            return programs;
        }
        Map<Integer, double[]> stats = AppCommands.parseStats(run(command, READ).answered().output());
        List<AppProcess> filled = new ArrayList<>();
        for (AppProcess p : programs) {
            double[] figures = stats.get(p.pid());
            filled.add(figures == null ? p : new AppProcess(p.manager(), p.app(), p.id(), p.instance(), p.status(),
                    p.pid(), figures[0], (long) figures[1], p.since(), p.restarts(), p.mode(), p.script(), p.cwd(),
                    p.interpreter(), p.outLog(), p.errLog(), p.envPort(), p.version()));
        }
        return filled;
    }

    public CommandEntry pm2(AppCommands.Pm2Verb verb, String app) {
        return run(AppCommands.pm2(verb, app), ACT);
    }

    /** @param save also writes PM2's list down, for as many to come back with the server */
    public CommandEntry scale(String app, int workers, boolean save) {
        return run(AppCommands.pm2Scale(app, workers) + (save ? " && " + AppCommands.PM2_SAVE : ""), ACT);
    }

    public CommandEntry save() {
        return run(AppCommands.PM2_SAVE, ACT);
    }

    /** Starts the applications of the saved list that PM2 does not have. */
    public CommandEntry resurrect() {
        return run(AppCommands.PM2_RESURRECT, ACT);
    }

    /** Takes those applications out of the saved list. */
    public CommandEntry forget(AppsReport report) {
        return run(report.apps().stream().anyMatch(app -> app.manager() == Manager.PM2) ? AppCommands.PM2_SAVE
                : AppCommands.PM2_CLEAR, ACT);
    }

    public CommandEntry reset(String app) {
        return run(AppCommands.pm2Reset(app), ACT);
    }

    public CommandEntry flush(String app) {
        return run(AppCommands.pm2Flush(app), ACT);
    }

    /**
     * Makes PM2 start at boot, or not. As root, because it writes a systemd unit. Turning it on also saves
     * the list: a PM2 that comes back with nothing to bring back is the trap this is here to avoid. Not when the list
     * has applications that PM2 does not have now: writing it again would lose them.
     */
    public CommandEntry boot(AppsReport report, boolean on) {
        CommandEntry entry = runAsRoot(AppCommands.pm2Boot(report.host(), on), ACT);
        return entry.success() && on && report.dropped().isEmpty() ? save() : entry;
    }

    /** One folder on the server, for choosing a script by walking to it. As root when root is on. */
    public com.kubo.model.files.DirectoryListing list(String path) {
        return OnlyReading.of(() -> listNow(path));
    }

    private com.kubo.model.files.DirectoryListing listNow(String path) {
        CommandEntry entry = runAsRoot(com.kubo.files.ListingParser.command(path), READ);
        if (!entry.ran()) {
            return com.kubo.model.files.DirectoryListing.unread(path, entry.error());
        }
        return com.kubo.files.ListingParser.parse(path, entry.output(), entry.error());
    }

    /** Whether installing PM2 takes root, or an npm first. */
    public AppCommands.Place placeOfPm2() {
        return OnlyReading.of(() -> placeOfPm2Now());
    }

    private AppCommands.Place placeOfPm2Now() {
        String said = run(AppCommands.PM2_PLACE, READ).answered().output().strip();
        return said.equals("OWN") ? AppCommands.Place.OWN : said.equals("ROOT") ? AppCommands.Place.ROOT
                : AppCommands.Place.NONE;
    }

    public CommandEntry installPm2(boolean root) {
        return root ? runAsRoot(AppCommands.PM2_INSTALL, INSTALL) : run(AppCommands.PM2_INSTALL, INSTALL);
    }

    /** What PM2 would run there, looked at as the account that would run it. */
    public Launch look(String path, boolean npm) {
        return OnlyReading.of(() -> lookNow(path, npm));
    }

    private Launch lookNow(String path, boolean npm) {
        if (!npm) {
            return LaunchCommands.parseScript(path, run(LaunchCommands.script(path), READ).output());
        }
        String folder = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        Launch asked = LaunchCommands.parsePackage(folder, run(LaunchCommands.npm(folder), READ).output());
        return asked.shares() ? LaunchCommands.found(asked, run(LaunchCommands.file(asked.script()), READ).output()) : asked;
    }

    public CommandEntry start(AppCommands.NewApp app) {
        return run(AppCommands.pm2Start(app), ACT);
    }

    public CommandEntry supervisor(AppCommands.SupervisorVerb verb, String program) {
        return runAsRoot(AppCommands.supervisor(verb, program), ACT);
    }

    /**
     * The end of what one process of an application wrote: its output, or its errors.
     *
     * @return the lines, or what went wrong prefixed with "!" so the screen can say it in red
     */
    public String log(AppProcess process, boolean errors, int lines) {
        return OnlyReading.of(() -> logNow(process, errors, lines));
    }

    private String logNow(AppProcess process, boolean errors, int lines) {
        CommandEntry entry;
        if (process.manager() == Manager.SUPERVISOR) {
            entry = runAsRoot(AppCommands.supervisorTail(process.app(), errors), READ);
        } else {
            String file = errors ? process.errLog() : process.outLog();
            if (file.isEmpty() || file.equals("/dev/null")) {
                return "!pm2 sends these lines nowhere";
            }
            if (!AppCommands.validPath(file)) {
                return "!the log file's name has characters Kubo does not send to a server";
            }
            entry = run(AppCommands.tail(file, lines), READ);
        }
        if (!entry.success() && entry.output().isBlank()) {
            return "!" + (entry.error().isBlank() ? "the log could not be read" : firstLine(entry.error()));
        }
        return entry.output();
    }

    private CommandEntry run(String command, Duration timeout) {
        CommandEntry raw = connection.exec(AppCommands.PATHS + AdminPath.with(command), null, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.APPS);
        return entry;
    }

    /**
     * As root when root is on; as the account otherwise, which fails with the server's own reason, and that
     * reason is what the screen reports.
     */
    private CommandEntry runAsRoot(String command, Duration timeout) {
        if (privilege == null || !privilege.available() || privilege.needsPassword()) {
            return run(command, timeout);
        }
        Privilege.Command wrapped = privilege.asRoot(AdminPath.with(command));
        CommandEntry raw = connection.exec(wrapped.command(), wrapped.input(), timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.APPS);
        return entry;
    }

    private static String firstLine(String text) {
        String stripped = text.strip();
        int end = stripped.indexOf('\n');
        return end < 0 ? stripped : stripped.substring(0, end);
    }
}
