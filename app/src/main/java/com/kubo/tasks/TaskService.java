package com.kubo.tasks;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import com.kubo.privilege.Privilege;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads and changes the scheduled tasks of the server: crontabs, the system cron files and systemd timers.
 *
 * <p>Reading needs nothing special and shows what this account can read. With root on, every user's crontab
 * and cron's own log come into view. Changing someone else's crontab, a system file or a timer needs root.
 * Methods block: call them off the UI thread.
 */
public final class TaskService {

    private static final Duration READ = Duration.ofSeconds(30);
    /** A task run by hand may take a while; it is cut off rather than left to block the screen. */
    private static final Duration RUN = Duration.ofMinutes(3);
    private static final Duration CHECK = Duration.ofSeconds(20);

    private final SshConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    public TaskService(SshConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), CHECK);
    }

    public boolean needsPassword() {
        return privilege != null && privilege.available() && privilege.needsPassword();
    }

    public boolean rootPossible() {
        return privilege != null && privilege.available();
    }

    /** True when commands run as root right now, without asking. */
    public boolean rootOn() {
        return privilege != null && privilege.available() && !privilege.needsPassword();
    }

    public TasksReport read() {
        List<String> notes = new ArrayList<>();
        CommandEntry entry = runAsRoot(TaskCommands.READ, READ);
        String output = entry.output();
        if (output.isBlank()) {
            notes.add(entry.error().isBlank() ? "the server did not answer" : firstLine(entry.error()));
        }
        Instant now = TaskCommands.now(output);
        ZoneOffset offset = TaskCommands.offset(output);
        String login = TaskCommands.section(output, "login").strip();
        String me = TaskCommands.section(output, "me").strip();

        List<CronSource> sources = new ArrayList<>();
        Map<String, String> spool = TaskCommands.files(TaskCommands.section(output, "spool"));
        if (!spool.containsKey(me)) {
            String own = TaskCommands.ownCrontab(output);
            if (!own.isBlank() || me.equals(login)) {
                sources.add(new CronSource(CronSource.Kind.USER, me.isEmpty() ? login : me, own));
            }
        }
        spool.forEach((user, text) -> sources.add(new CronSource(CronSource.Kind.USER, user,
                TaskCommands.withoutHeader(text))));
        if (!spool.containsKey(login) && !login.equals(me) && !login.isEmpty()) {
            // Root is on, and the account's own crontab is empty or unreadable: still where a new task goes.
            sources.add(new CronSource(CronSource.Kind.USER, login, ""));
        }
        TaskCommands.files(TaskCommands.section(output, "system"))
                .forEach((path, text) -> sources.add(new CronSource(CronSource.Kind.FILE, path, text)));
        List<CronJob> cron = new ArrayList<>();
        for (CronSource source : sources) {
            cron.addAll(TaskCommands.parseSource(source));
        }
        List<String> periodic = TaskCommands.section(output, "periodic").lines()
                .map(String::strip).filter(line -> !line.isEmpty()).toList();

        List<TimerTask> timers = readTimers(TaskCommands.timerNames(output), offset);

        CommandEntry logEntry = runAsRoot(TaskCommands.CRON_LOG, READ);
        List<CronRun> runs = TaskCommands.parseRuns(logEntry.output(), now, offset);
        boolean closed = runs.isEmpty() && TaskCommands.logClosed(logEntry.output());
        Instant from = runs.stream().map(CronRun::at).min(Instant::compareTo).orElse(null);
        if (closed) {
            notes.add("cron's log is closed to this account: turn on root to see when each line last ran");
        } else if (from == null && !cron.isEmpty()) {
            notes.add("cron's runs were found in no log, so whether a line ran cannot be checked");
        }
        return new TasksReport(now, offset, login.isEmpty() ? me : login, sources, cron, timers, runs, from,
                closed, periodic, notes);
    }

    private List<TimerTask> readTimers(List<String> names, ZoneOffset offset) {
        if (names.isEmpty()) {
            return List.of();
        }
        Map<String, Map<String, String>> shown = TaskCommands.parseShow(run(TaskCommands.show(names), READ).output());
        List<String> services = new ArrayList<>();
        for (Map<String, String> timer : shown.values()) {
            String unit = timer.getOrDefault("Unit", "");
            if (!unit.isEmpty()) {
                try {
                    services.add(TaskCommands.checkedUnit(unit));
                } catch (IllegalArgumentException e) {
                    // A name Kubo does not send: that timer is shown without its service.
                }
            }
        }
        Map<String, Map<String, String>> units = services.isEmpty() ? Map.of()
                : TaskCommands.parseShow(run(TaskCommands.show(services), READ).output());
        List<TimerTask> timers = new ArrayList<>();
        for (String name : names) {
            Map<String, String> timer = shown.get(name);
            if (timer != null) {
                timers.add(TaskCommands.timer(timer, units.get(timer.getOrDefault("Unit", "")), offset));
            }
        }
        return timers;
    }

    // Acting

    public CommandEntry runTimer(TimerTask timer) {
        return runAsRoot(TaskCommands.runService(timer.unit()), RUN);
    }

    public CommandEntry switchTimer(TimerTask timer, boolean on) {
        return runAsRoot(TaskCommands.timerSwitch(timer.id(), on), READ);
    }

    public CommandEntry journal(String unit, int lines) {
        return runAsRoot(TaskCommands.journal(unit, lines), READ);
    }

    /** Runs a cron line now, as its user. Another user's line needs root. */
    public CommandEntry runCron(CronJob job, String login) {
        if (job.usesPercent()) {
            throw new IllegalStateException("this line uses %, which cron turns into a line break; run by hand it "
                    + "would not do what cron does");
        }
        boolean own = job.user().equals(login) && job.source().kind() == CronSource.Kind.USER;
        return own ? run(TaskCommands.runCron(job.user(), job.command(), false), RUN)
                : runAsRoot(TaskCommands.runCron(job.user(), job.command(), true), RUN);
    }

    /**
     * Writes a source with one change, after checking it is still what was read. Somebody editing the same
     * crontab in a terminal meanwhile is not overwritten: the change is refused and the screen reads again.
     */
    public CommandEntry write(CronSource source, String newText, String login) {
        boolean own = source.kind() == CronSource.Kind.USER && source.name().equals(login) && !rootOn();
        String check = source.kind() == CronSource.Kind.USER
                ? TaskCommands.readCrontab(source.name(), own) : TaskCommands.readFile(source.name());
        CommandEntry now = own ? run(check, READ) : runAsRoot(check, READ);
        if (!normal(now.output()).equals(normal(source.text()))) {
            throw new IllegalStateException(source.describe() + " changed since it was read. Read it again first.");
        }
        String command = source.kind() == CronSource.Kind.USER
                ? TaskCommands.writeCrontab(source.name(), own) : TaskCommands.writeFile(source.name());
        return writing(command, newText, !own);
    }

    private static String normal(String text) {
        return text == null ? "" : text.replace("\r", "").replaceAll("\\s+$", "");
    }

    /** One folder on the server, for choosing a program by walking to it. As root when root is on. */
    /**
     * Fills in what a task is made of: whether each of its paths is there, then what its script touches, and
     * whether those are there. Read as root when root is on, so a closed file is still seen.
     */
    public com.kubo.model.tasks.Anatomy anatomy(com.kubo.model.tasks.Task task) {
        com.kubo.model.tasks.Anatomy anatomy = com.kubo.model.tasks.Anatomy.plan(task);
        anatomy = anatomy.seen(inspect(anatomy.paths()));
        com.kubo.model.tasks.Anatomy.Part script = anatomy.script();
        if (script != null && script.seen() == com.kubo.model.tasks.Anatomy.Seen.FILE && script.text()
                && script.size() > 0 && script.size() < 2_000_000) {
            CommandEntry read = runAsRoot(TaskCommands.readScript(script.path()), READ);
            if (read.success()) {
                List<com.kubo.model.tasks.Anatomy.Part> touched = com.kubo.model.tasks.Anatomy.touches(read.output(),
                        script.path(), anatomy.workingDirectory());
                if (!touched.isEmpty()) {
                    com.kubo.model.tasks.Anatomy more = new com.kubo.model.tasks.Anatomy(touched);
                    anatomy = anatomy.with(more.seen(inspect(more.paths())).parts());
                }
            }
        }
        return anatomy;
    }

    private Map<String, com.kubo.model.tasks.Anatomy.Part> inspect(List<String> paths) {
        String input = TaskCommands.inspectInput(paths);
        if (input.isEmpty()) {
            return Map.of();
        }
        CommandEntry entry = writing(TaskCommands.INSPECT, input, rootOn());
        return TaskCommands.inspected(entry.output());
    }

    /** The beginning of a file to look at, read as root when root is on. See {@link TaskCommands#peek}. */
    public String peek(String path) {
        CommandEntry entry = runAsRoot(TaskCommands.peek(path), READ);
        if (!entry.ran()) {
            return "!" + (entry.error().isBlank() ? "the server did not answer" : entry.error().strip());
        }
        return entry.output();
    }

    public com.kubo.model.files.DirectoryListing list(String path) {
        CommandEntry entry = runAsRoot(com.kubo.files.ListingParser.command(path), READ);
        if (!entry.ran()) {
            return com.kubo.model.files.DirectoryListing.failed(path, entry.error());
        }
        return com.kubo.files.ListingParser.parse(path, entry.output(), entry.error());
    }

    // Running

    private CommandEntry run(String command, Duration timeout) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.TASKS);
        return entry;
    }

    /** As root when root is on; as the account otherwise, which reads what it can and fails what it cannot. */
    private CommandEntry runAsRoot(String command, Duration timeout) {
        if (!rootOn()) {
            return run(command, timeout);
        }
        Privilege.Command wrapped = privilege.asRoot(AdminPath.with(command));
        CommandEntry raw = connection.exec(wrapped.command(), wrapped.input(), timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.TASKS);
        return entry;
    }

    /** A file's content on standard input, never in the command. */
    private CommandEntry writing(String command, String content, boolean asRoot) {
        byte[] bytes = (content.endsWith("\n") || content.isEmpty() ? content : content + "\n")
                .getBytes(StandardCharsets.UTF_8);
        CommandEntry raw;
        if (asRoot && rootOn()) {
            Privilege.Command wrapped = privilege.asRootReadingInput(command);
            raw = connection.exec(wrapped.command(), join(wrapped.input(), bytes), READ);
        } else {
            raw = connection.exec(command, bytes, READ);
        }
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, asRoot && rootOn(), raw.exitCode(),
                raw.output(), raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.TASKS);
        return entry;
    }

    private static byte[] join(byte[] first, byte[] second) {
        if (first == null) {
            return second;
        }
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    private static String firstLine(String text) {
        String stripped = text.strip();
        int end = stripped.indexOf('\n');
        return end < 0 ? stripped : stripped.substring(0, end);
    }
}
