package com.kubo.tasks;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.files.ListingParser;
import com.kubo.i18n.Words;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import com.kubo.model.tasks.Trouble;
import com.kubo.privilege.Privilege;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Reads and changes the scheduled tasks of the server: crontabs, the system cron files and systemd timers.
 *
 * <p>Reading needs nothing special and shows what this account can read. With root on, every user's crontab and cron's
 * own log come into view. Changing someone else's crontab, a system file or a timer needs root. Methods block: call them
 * off the UI thread.
 */
public final class TaskService {

    private static final Duration READ = Duration.ofSeconds(45);
    private static final Duration CHECK = Duration.ofSeconds(20);
    private static final Duration INSTALL = Duration.ofMinutes(4);
    /** On a server whose journal takes nothing, a run by hand lasts as long as Kubo listens to it. */
    private static final Duration RUN = Duration.ofMinutes(30);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    public TaskService(ServerConnection connection, CommandService commands, Privilege privilege) {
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

    /** What starts the timers there, by its own name. */
    public String keeper() {
        return connection.keeper();
    }

    /** True when commands run as root right now, without asking. */
    public boolean rootOn() {
        return privilege != null && privilege.available() && !privilege.needsPassword();
    }

    // Reading

    /** The tasks as they are written: what they need and how they went is for {@link #look}. */
    public TasksReport read() {
        return OnlyReading.of(() -> readNow());
    }

    private TasksReport readNow() {
        CommandEntry entry = send(TaskReading.READ, "read the scheduled tasks", null, rootOn(), READ);
        if (!entry.output().contains("@@now")) {
            throw failed(entry);
        }
        TasksReport report = TaskReading.report(entry.output(), List.of());
        return !notesItself() ? report : new TasksReport(report.now(), report.zone(), report.login(), report.host().kept(),
                report.sources(), report.cron(), report.timers(), report.folders(), report.found(), report.notes());
    }

    /** Windows has no journal to keep what a task writes: Kubo's own tasks note it, and {@code kubo-runs} reads it back. */
    private boolean notesItself() {
        return connection.keeper().equals("Windows");
    }

    /** Always as who opened Kubo: that is who its tasks run as, whoever was asked for since. */
    private CommandEntry runs(String words, String input) {
        return send("kubo-runs " + words, null, input, false, READ);
    }

    /** The tasks with the runs they noted. */
    private TasksReport noted(TasksReport report, java.util.Set<String> names) {
        if (names.isEmpty()) {
            return report.with(report.found().told(java.util.Map.of(), List.of()));
        }
        List<String> said = runs(String.join(" ", names), null).answered().output().lines().toList();
        return report.with(report.found().told(TaskReading.own(said), TaskReading.alive(said.stream()
                .filter(line -> line.startsWith("A\t")).map(line -> line.substring(2)).toList(), Instant.now())));
    }

    /** The same tasks with what the server says of them: what their lines need, what they wrote, how they went. */
    public TasksReport look(TasksReport report) {
        return OnlyReading.of(() -> look(report, true));
    }

    /** @param logs false to ask nothing of the logs, only what they told before */
    private TasksReport look(TasksReport report, boolean logs) {
        TaskHistory history = TaskHistory.of(connection, rootOn());
        TaskReading.Asked asked = TaskReading.ask(report, history, logs);
        CommandEntry entry = send(asked.command(), "look at how the tasks went", asked.input(), rootOn(), READ);
        java.util.Map<String, String> parts = TaskReading.sections(entry.output());
        if (!parts.containsKey("answers") && !history.told()) {
            throw failed(entry);
        }
        TasksReport found = TaskReading.found(report, asked, history.with(parts, logs ? asked.names() : List.of(),
                logs ? asked.units() : List.of()));
        if (!connection.keeper().equals("systemd")) {
            found = found.with(found.found().open());
        }
        if (notesItself()) {
            return noted(found, asked.names());
        }
        TaskReading.Asked more = TaskReading.askMore(found);
        if (more.questions().isEmpty()) {
            return found;
        }
        CommandEntry second = send(more.command(), "look at what the tasks use and write", more.input(), rootOn(), READ);
        return TaskReading.foundMore(found, more, second.output());
    }

    /**
     * What the server says of a line that is not written yet: what would keep it from running, and what it does.
     *
     * @param itself the line it would replace, null for a new one
     */
    public Task check(TasksReport report, Draft draft, CronJob itself) {
        return OnlyReading.of(() -> checkNow(report, draft, itself));
    }

    private Task checkNow(TasksReport report, Draft draft, CronJob itself) {
        return Task.of(look(alone(report, draft, itself), false)).get(0);
    }

    /** The task a line would be, without asking the server anything of it. */
    public static Task drafted(TasksReport report, Draft draft, CronJob itself) {
        return Task.of(alone(report, draft, itself)).get(0);
    }

    /** The same task as it is now: what runs of it, how it went. */
    public Task again(Task task, TasksReport report) {
        return OnlyReading.of(() -> againNow(task, report));
    }

    private Task againNow(Task task, TasksReport report) {
        return Task.of(look(new TasksReport(report.now(), report.zone(), report.login(), report.host(),
                task.cron() == null ? List.of() : List.of(task.cron().source()), task.cron() == null ? List.of()
                : List.of(task.cron()), task.timer() == null ? List.of() : List.of(task.timer()), report.folders(),
                Findings.NONE, List.of()))).get(0);
    }

    /** The server with this line and no other. */
    private static TasksReport alone(TasksReport report, Draft draft, CronJob itself) {
        CronSource there = itself != null ? itself.source() : report.source(CronSource.Kind.USER, draft.user());
        CronSource source = new CronSource(itself == null ? CronSource.Kind.USER : itself.source().kind(), itself == null
                ? draft.user() : itself.source().name(), "");
        CronJob job = new CronJob(source, 0, draft.user(), draft.schedule().expression(), draft.command(), draft.title(), false)
                .with(itself != null ? itself.env() : there == null ? java.util.Map.of() : Crontab.settings(there));
        return new TasksReport(report.now(), report.zone(), report.login(), report.host(), List.of(source), List.of(job),
                List.of(), report.folders(), Findings.NONE, List.of());
    }

    /** Whether something of what it wrote can be read: the journal kept it, or the task writes to a file. */
    public static boolean readable(Task task, Run run) {
        return run != null && run.ran() && (!run.log().isEmpty() || !task.doing().log().isEmpty());
    }

    /**
     * What a run wrote, as the journal kept it; otherwise the end of the file its task writes to.
     *
     * @throws IllegalStateException when that file cannot be read
     */
    public Trace written(Task task, Run run, int lines) {
        return OnlyReading.of(() -> writtenNow(task, run, lines));
    }

    private Trace writtenNow(Task task, Run run, int lines) {
        boolean timer = task.kind() == Task.Kind.TIMER;
        if (!timer && !run.log().isEmpty() && notesItself()) {
            CommandEntry kept = runs("--lines " + com.kubo.files.ShellQuote.quote(run.log()) + " " + lines, null);
            if (!kept.success()) {
                throw failed(kept);
            }
            return Trace.of(kept.output());
        }
        if (!run.log().isEmpty()) {
            String text = run(TaskCommands.output(run.log(), timer, lines, run.at().getEpochSecond(), run.end() == null
                    || run.result() == Run.Result.CUT ? 0 : run.end().getEpochSecond())).answered().output();
            return timer ? Trace.plain(JournalEntry.read(text).entries()) : Trace.of(text);
        }
        CommandEntry entry = run(TaskCommands.tail(task.doing().log(), lines));
        if (!entry.success()) {
            throw failed(entry);
        }
        return Trace.plain(JournalEntry.lines(entry.output()));
    }

    /** What was written under a name since then, for a run just started. */
    public String outputSince(String name, Instant since) {
        return OnlyReading.of(() -> outputSinceNow(name, since));
    }

    private String outputSinceNow(String name, Instant since) {
        CommandEntry entry = notesItself() ? runs("--since " + com.kubo.files.ShellQuote.quote(name) + " " + since.getEpochSecond(), null)
                : run(TaskCommands.outputSince(name, since.getEpochSecond()));
        return entry.answered().output();
    }

    /** Why nothing comes out of it: what the server says is wrong, or that it says nothing. */
    private static IllegalStateException failed(CommandEntry entry) {
        String why = entry.error().isBlank() ? Words.t("the server did not answer") : firstLine(entry.error());
        return entry.ran() ? new IllegalStateException(why) : new com.kubo.command.NoAnswer(why);
    }

    /** The beginning of a file to look at, read as root when root is on. See {@link TaskCommands#peek}. */
    public String peek(String path) {
        return OnlyReading.of(() -> peekNow(path));
    }

    private String peekNow(String path) {
        CommandEntry entry = run(TaskCommands.peek(path));
        if (!entry.ran()) {
            return "!" + (entry.error().isBlank() ? Words.t("the server did not answer") : entry.error().strip());
        }
        return entry.output();
    }

    /** One folder on the server, for choosing a program by walking to it. As root when root is on. */
    public DirectoryListing list(String path) {
        return OnlyReading.of(() -> listNow(path));
    }

    private DirectoryListing listNow(String path) {
        CommandEntry entry = run(ListingParser.command(path));
        return entry.ran() ? ListingParser.parse(path, entry.output(), entry.error())
                : DirectoryListing.unread(path, entry.error());
    }

    // Running

    /**
     * Starts a task now. It goes on by itself: what this gives back is the server's clock when it was started, from
     * which on its output is found.
     */
    public Instant start(Task task, TasksReport report) {
        CommandEntry entry = task.kind() == Task.Kind.TIMER ? run(TaskCommands.startUnit(task.timer().unit()))
                : notesItself() ? runs("--start " + com.kubo.files.ShellQuote.quote(task.journal()), TaskCommands.alone(task.cron()))
                : run(TaskCommands.runNow(task.cron(), task.journal(), report.host(), foreign(task.cron(), report)));
        if (!entry.success()) {
            throw failed(entry);
        }
        try {
            return Instant.ofEpochSecond(Long.parseLong(entry.output().strip().lines().findFirst().orElse("")));
        } catch (NumberFormatException e) {
            return report.now();
        }
    }

    /**
     * Runs a line and listens to it to its end, on a server whose journal takes nothing.
     *
     * @param line each line it writes, as it does
     */
    public Trace runHere(Task task, TasksReport report, Consumer<String> line) {
        long begun = System.nanoTime();
        String command = TaskCommands.runHere(task.cron(), task.journal(), report.host(), foreign(task.cron(), report));
        String sent = AdminPath.with(command);
        byte[] input = null;
        if (rootOn()) {
            Privilege.Command wrapped = privilege.asRoot(sent);
            sent = wrapped.command();
            input = wrapped.input();
        }
        CommandEntry raw = connection.execWatching(sent, input, said -> {
            if (Trace.itsOwn(said)) {
                line.accept(said);
            }
        }, RUN);
        noted(raw, command, rootOn(), raw.output());
        return Trace.heard(raw.output() + raw.error(), raw.exitCode(), Duration.ofNanos(System.nanoTime() - begun));
    }

    /** True when root is on and the line is somebody else's than root. */
    private boolean foreign(CronJob job, TasksReport report) {
        return !job.user().equals("root") && (rootOn() || !job.user().equals(report.login()));
    }

    /** Stops what is running of it. 3 when something of it is still there. */
    public CommandEntry stop(Task task, boolean force) {
        if (task.kind() == Task.Kind.TIMER) {
            return run(TaskCommands.stopUnit(task.timer().unit()));
        }
        CommandEntry last = null;
        for (Findings.Alive one : task.alive()) {
            last = notesItself() ? runs("--stop " + one.pid(), null) : run(TaskCommands.stop(one, force));
            if (!last.success()) {
                return last;
            }
        }
        return last;
    }

    // Changing

    public CommandEntry switchTimer(TimerTask timer, boolean on) {
        return run(TaskCommands.timerSwitch(timer.id(), on));
    }

    /** Other hours for a timer, or its own again when this is null. */
    public CommandEntry timerHours(TimerTask timer, String calendar) {
        return calendar == null ? run(TaskCommands.timerOwnHours(timer.id()))
                : send(TaskCommands.timerHours(timer.id()), null, TaskCommands.hours(calendar), rootOn(), READ);
    }

    /**
     * Writes a source with one change, after checking it is still what was read. Somebody editing the same crontab in a
     * terminal meanwhile is not overwritten: the change is refused and the screen reads again.
     */
    public CommandEntry write(CronSource source, String text, String login) {
        boolean user = source.kind() == CronSource.Kind.USER;
        boolean own = user && source.name().equals(login) && !rootOn();
        // No answer is not a change: it is said as it is.
        CommandEntry now = OnlyReading.of(() -> send(user ? TaskCommands.readCrontab(source.name(), own)
                : TaskCommands.readFile(source.name()), null, null, !own && rootOn(), READ)).answered();
        if (!plain(now.output()).equals(plain(source.text()))) {
            throw new IllegalStateException(Words.t("{0} has changed since it was read", user
                    ? Words.t("the crontab of {0}", source.name()) : source.name()));
        }
        return send(user ? TaskCommands.writeCrontab(source.name(), own) : TaskCommands.writeFile(source.name()), null,
                text.endsWith("\n") || text.isEmpty() ? text : text + "\n", !own && rootOn(), READ);
    }

    private static String plain(String text) {
        return text == null ? "" : text.replace("\r", "").replaceAll("\\s+$", "");
    }

    /** What sets this right on the server, null when it is not a command that does. */
    public CommandEntry cure(Trouble trouble) {
        return switch (trouble.kind()) {
            case CRON_STOPPED -> send(TaskCommands.startCron(trouble.where().equals(TasksReport.Daemon.ABSENT.name())), null,
                    null, rootOn(), INSTALL);
            case FILE_NAME -> run(TaskCommands.rename(trouble.what()));
            case FILE_RIGHTS -> run(TaskCommands.ownedByRoot(trouble.what()));
            case FILE_END -> run(TaskCommands.endLine(trouble.what()));
            case NOT_EXECUTABLE -> run(TaskCommands.executable(trouble.what()));
            case WINDOWS -> run(TaskCommands.withoutReturns(trouble.what()));
            case SCRIPTS -> run(TaskCommands.letIn(trouble.where(), List.of(trouble.what().split(", "))));
            case NOT_AT_BOOT -> run(TaskCommands.timerAtBoot(trouble.what()));
            default -> null;
        };
    }

    // Sending

    /** As root when root is on; as the account otherwise, which reads what it can and fails what it cannot. */
    private CommandEntry run(String command) {
        return send(command, null, null, rootOn(), READ);
    }

    /**
     * @param said  what the journal of commands shows of a long script, whose answer is nobody's to read either; null for
     *              a command that is shown as it is, with what it answered
     * @param input what goes on standard input, never in the command
     */
    private CommandEntry send(String command, String said, String input, boolean asRoot, Duration timeout) {
        byte[] data = input == null ? null : input.getBytes(StandardCharsets.UTF_8);
        String sent = AdminPath.with(command);
        if (asRoot) {
            Privilege.Command wrapped = data == null ? privilege.asRoot(sent) : privilege.asRootReadingInput(sent);
            sent = wrapped.command();
            data = join(wrapped.input(), data);
        }
        CommandEntry raw = connection.exec(sent, data, timeout);
        noted(raw, said == null ? command : "# " + said, asRoot, said == null ? raw.output() : "");
        return raw;
    }

    private CommandEntry noted(CommandEntry raw, String command, boolean asRoot, String output) {
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, asRoot, raw.exitCode(), output, raw.error(),
                raw.duration());
        commands.add(entry, CommandService.Origin.TASKS);
        return entry;
    }

    private static byte[] join(byte[] first, byte[] second) {
        if (first == null || second == null) {
            return first == null ? second : first;
        }
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    private static String firstLine(String text) {
        return text.strip().lines().findFirst().orElse("");
    }
}
