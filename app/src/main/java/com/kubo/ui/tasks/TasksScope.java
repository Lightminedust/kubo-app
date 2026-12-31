package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Single;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TasksReport.Daemon;
import com.kubo.model.tasks.Trouble;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.Crontab;
import com.kubo.tasks.Draft;
import com.kubo.tasks.TaskService;
import com.kubo.tasks.TaskWords;
import com.kubo.tasks.Trace;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.CureBar;
import com.kubo.ui.Glyph;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPeek;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * What the server does by itself at given hours: all of it in the order of time on the left, and on the right the task
 * that is picked, with its clock and what it does, over its runs and what each of them wrote.
 *
 * <p>It reads again when something was due, while something runs, and every half a minute; what is on screen is only
 * replaced once the whole answer is there. Whatever it says is wrong has beside it what sets it right.
 */
public final class TasksScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "TASKS";

    private static final System.Logger LOG = System.getLogger(TasksScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int LINES = 200;
    /** From this many tasks on, one is found by typing. */
    private static final int MANY = 12;
    /** What the frame of a tile takes of its width. */
    private static final double FRAME = 42;
    private static final long SECOND = 1_000_000_000L;
    private static final long AGE = 30 * SECOND;
    /** While something runs, its end is looked for this often. */
    private static final long SOON = 6 * SECOND;
    /** What cron starts takes a moment to be in its log. */
    private static final java.time.Duration LOGGED = java.time.Duration.ofSeconds(3);

    private final TaskService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-tasks");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline beat = new Timeline(new KeyFrame(Duration.millis(1_500), event -> beat()));
    /** Root sees every crontab and what cron logs. */
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> refreshNow();

    private final Agenda agenda = new Agenda();
    private final TaskPicture picture = new TaskPicture();
    private final RunsStrip strip = new RunsStrip();
    private final TextField find = new TextField();
    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Label tally = new Label();
    private final Label statusMode = new Label(t("tasks"));
    private final Label statusMessage = new Label("");
    private final Label readLabel = new Label("");
    private final Button newButton = action(t("new task"), event -> newTask());

    private final HBox line = new HBox(16);
    private final Tiles tiles = new Tiles();
    private final Tile listTile;
    private final Tile taskTile;
    private final Tile runsTile;
    private final HBox note = new HBox(16);
    private final LogList log = new LogList(count -> say(true, count == 1 ? t("1 line copied")
            : t("{0} lines copied", count)));
    private final Label silence = muted("");
    private final Pulse pulse = new Pulse();
    private final VBox runs = new VBox(8);
    private final PathPeek peek;
    private LogCard large;

    /** A run listened to from here, on a server that keeps nothing, and what it wrote. */
    private record Heard(Run run, List<JournalEntry> lines) {
    }

    /** The last one of each task, by the name it would have in the journal, and those that still go on. */
    private final Map<String, Heard> heard = new HashMap<>();
    private final Map<String, Trial> trials = new HashMap<>();
    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private String chosen = "";
    /** Somebody picked the task on screen; until then it is the first there is to look at. */
    private boolean theirs;
    /** The run whose output is read, and whether the newest takes its place as it comes. */
    private Run picked;
    private boolean newest = true;
    /** When the clock of the server was read, on the clock of this computer. */
    private long readAt = System.nanoTime();
    /** What was written, and what it is from: a run, or the end of a file. */
    private List<JournalEntry> lines = List.of();
    private String linesOf = "";
    private boolean linesRead;
    /** Why the last reading of those lines failed; null when it did not. */
    private String linesLost;
    private final CureBar linesBar = new CureBar();
    private boolean linesReading;
    private final com.kubo.command.Pace linesPace = com.kubo.ui.Attentive.pace(this);
    private int wanted = LINES;

    private String doing;
    private String told;
    private boolean toldWell;
    /** Why the last reading gave nothing, null when it did. */
    private String lost;
    private RootSession rootSession;
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    /** Something changed while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    private boolean everRead;
    private boolean closed;
    /** Only for the previews: drawn as for an account that may change things. */
    private boolean forcedForPreview;
    private Consumer<String> onEdit;
    private String preferred;
    private Runnable onFirstRead = () -> { };
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public TasksScope(TaskService service) {
        this.service = service;
        getStyleClass().add("scope-view");
        // The menu goes away on any press, scroll or Escape in the screen, and when the window loses focus.
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hideMenu());
        addEventFilter(ScrollEvent.SCROLL, event -> hideMenu());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && menu != null && menu.isShowing()) {
                hideMenu();
                event.consume();
            }
        });
        sceneProperty().addListener((o, was, scene) -> {
            if (scene != null) {
                scene.windowProperty().addListener((w, old, window) -> {
                    if (window != null) {
                        window.focusedProperty().addListener((f, had, has) -> {
                            if (!has) {
                                hideMenu();
                            }
                        });
                    }
                });
            }
        });

        agenda.setOnSelect(task -> {
            theirs = true;
            choose(task.key());
        });
        agenda.setOnMenu(this::showMenu);
        agenda.setOnCron(this::startCron);
        agenda.setOnNew(this::newTask);
        peek = new PathPeek(source(), path -> {
            if (onEdit != null) {
                onEdit.accept(path);
            }
        });

        listTile = new Tile(t("tasks"), buildList()).accent("tile-cyan");
        taskTile = new Tile(t("task"), buildTask()).accent("tile-violet");
        runsTile = new Tile(t("its runs"), buildRuns()).accent("tile-green");
        tiles.getStyleClass().add("tiles");
        BorderPane layout = new BorderPane(tiles);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        beat.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    public void setRootSession(RootSession session) {
        rootSession = session;
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, verification(),
                this::showOverlay, this::hideOverlay));
        session.elevatedProperty().removeListener(rootWatch);
        session.elevatedProperty().addListener(rootWatch);
    }

    /** Told once, when the first reading is on screen. */
    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead == null ? () -> { } : onFirstRead;
    }

    /** What opens a file of the server in the editor. */
    public void setEditor(Consumer<String> edit) {
        onEdit = edit;
        drawTask();
    }

    public void start() {
        refresh();
        beat.play();
    }

    /** The window is in front again, or a file was saved: read now rather than in a while. */
    public void resume() {
        refreshNow();
    }

    /** Picks this task, by its key or by its title, as soon as it is known. */
    public void prefer(String key) {
        preferred = key;
        takePreferred();
    }

    public void shutdown() {
        closed = true;
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(rootWatch);
        }
        beat.stop();
        hideMenu();
        trials.values().forEach(Trial::leave);
        worker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label window = new Label(t("tasks"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("tasks"), window, who, rootSlot);

        Button reread = action(t("re-read"), event -> refreshNow());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, reread, newButton, gap, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private VBox buildList() {
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find a task"));
        find.textProperty().addListener((observable, before, now) -> agenda.find(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                event.consume();
            }
        });
        Parts.show(find, false);
        VBox.setVgrow(agenda, Priority.ALWAYS);
        VBox box = new VBox(12, find, agenda);
        box.setMinHeight(0);
        return box;
    }

    private VBox buildTask() {
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(26);
        VBox.setVgrow(picture, Priority.ALWAYS);
        VBox.setMargin(picture, new Insets(10, 0, 0, 0));
        VBox column = new VBox(4, line, picture);
        column.setMinSize(0, 0);
        return column;
    }

    private StackPane buildRuns() {
        note.setAlignment(Pos.CENTER_LEFT);
        pulse.setRunning(false);
        StackPane written = new StackPane(log, silence, pulse);
        StackPane.setAlignment(silence, Pos.TOP_LEFT);
        StackPane.setAlignment(pulse, Pos.TOP_LEFT);
        pulse.setMaxHeight(Region.USE_PREF_SIZE);
        written.setMinHeight(0);
        VBox.setVgrow(written, Priority.ALWAYS);
        runs.getChildren().setAll(strip, note, linesBar, written);
        runs.setMinHeight(0);

        peek.leaving(t("back to its runs"), () -> look(null, false));
        Parts.show(peek, false);
        StackPane both = new StackPane(runs, peek);
        both.setMinHeight(0);
        return both;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        readLabel.getStyleClass().add("status-fact");
        return new com.kubo.ui.FootBar(statusMode, statusMessage, readLabel);
    }

    /** The list on the left with the whole height; the task over its runs beside it. Alone while no task is picked. */
    private final class Tiles extends Region {

        private static final double GAP = 18;

        @Override
        protected void layoutChildren() {
            if (getChildren().isEmpty()) {
                getChildren().setAll(listTile, taskTile, runsTile);
            }
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            if (chosen() == null) {
                double only = Math.min(w, 460);
                listTile.resizeRelocate(Math.round(x + (w - only) / 2), y, only, Math.min(h, Math.max(120,
                        agenda.needs(only - FRAME) + 48)));
                return;
            }
            double side = Math.round(Math.max(330, Math.min(420, w * 0.29)));
            double wide = w - side - GAP;
            picture.setPrefHeight(picture.needed());
            // Its runs are never without a few lines of what they wrote; all of it is one click away.
            double top = Math.round(Math.min(h - GAP - Math.max(200, (h - GAP) * 0.34), taskTile.prefHeight(wide)));
            listTile.resizeRelocate(x, y, side, h);
            taskTile.resizeRelocate(x + side + GAP, y, wide, top);
            runsTile.resizeRelocate(x + side + GAP, y + top + GAP, wide, h - top - GAP);
        }
    }

    // Reading

    /** The clock of the server, now. */
    private Instant now() {
        return service == null ? report.now() : report.now().plusNanos(System.nanoTime() - readAt);
    }

    private void beat() {
        if (!com.kubo.command.Attention.holds(ATTENTION) || !everRead) {
            return;
        }
        agenda.tick();
        picture.tick();
        strip.tick();
        if (picked != null && picked.result() == Run.Result.RUNNING && !picked.log().isEmpty() && linesPace.rested()) {
            readLines();
        }
        long age = System.nanoTime() - readAt;
        boolean runs = tasks.stream().anyMatch(task -> task.state() == Task.State.RUNNING);
        Instant past = now().minus(LOGGED);
        boolean due = tasks.stream().anyMatch(task -> task.next() != null && !task.off() && task.next().isBefore(past));
        if (pace.rested() && (age > AGE || due || runs && age > SOON)) {
            refresh();
        }
    }

    /** A reading that starts from now on, even when one is under way. */
    private void refreshNow() {
        readingOld = reading;
        refresh();
    }

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        pace.begins();
        boolean first = !everRead;
        worker.execute(() -> {
            TasksReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the tasks failed", e);
                Platform.runLater(() -> failed(reason(e)));
                return;
            }
            if (first) {
                // The tasks are known before how they went is.
                Platform.runLater(() -> {
                    if (!closed) {
                        apply(read);
                    }
                });
            }
            TasksReport seen = read;
            try {
                seen = service.look(read);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Looking at how the tasks went failed", e);
            }
            TasksReport answer = seen;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (closed) {
                    return;
                }
                apply(answer);
                if (readingOld) {
                    refreshNow();
                }
            });
        });
    }

    /** What is on screen stays there, said to be old. */
    private void failed(String why) {
        reading = false;
        pace.ends();
        readingOld = false;
        if (closed) {
            return;
        }
        lost = why;
        boolean first = !everRead;
        everRead = true;
        readAt = System.nanoTime();
        draw();
        if (first) {
            onFirstRead.run();
        }
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(TasksReport read) {
        boolean first = !everRead;
        boolean told = !report.found().read() && read.found().read();
        readAt = System.nanoTime();
        lost = null;
        everRead = true;
        take(read);
        takePreferred();
        if (chosen() == null || told && !theirs) {
            // What is wrong with them is only known now: the first there is to look at may be another.
            Task best = Agenda.first(report, tasks);
            chosen = best == null ? "" : best.key();
            newest = true;
        }
        pickRun();
        draw();
        readIfOther();
        if (first) {
            onFirstRead.run();
        }
    }

    /** What was read, and the runs that were listened to from here, which the server knows nothing of. */
    private void take(TasksReport read) {
        report = heard.isEmpty() ? read : read.with(read.found().heard(heard.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey, one -> one.getValue().run()))));
        tasks = Task.of(report);
    }

    private void takePreferred() {
        if (preferred == null) {
            return;
        }
        for (Task task : tasks) {
            if (task.key().equals(preferred) || task.title().equals(preferred)) {
                preferred = null;
                theirs = true;
                choose(task.key());
                return;
            }
        }
    }

    // Drawing

    private void draw() {
        agenda.setOnRoot(more() ? () -> withRoot(this::refreshNow) : null);
        agenda.show(report, tasks, this::now);
        agenda.choose(chosen);
        Parts.show(find, tasks.stream().filter(task -> !task.system()).count() >= MANY || !find.getText().isEmpty());
        drawHeader();
        drawStatus();
        drawTask();
        tiles.requestLayout();
    }

    /** Whether reading as root would show more. */
    private boolean more() {
        return report.found().closed() && (service == null ? forcedForPreview : service.rootPossible() && !service.rootOn());
    }

    private void drawHeader() {
        String login = report.login();
        boolean root = service != null && service.rootOn();
        who.setText(login.isEmpty() ? "" : t("as {0}", root ? "root" : login));
        newButton.setDisable(doing != null || !everRead);
        long own = tasks.stream().filter(task -> !task.system()).count();
        int wrong = Agenda.wrong(tasks).size();
        tally.setText(!everRead || own == 0 ? "" : (own == 1 ? t("1 task") : t("{0} tasks", own)) + (wrong == 0 ? "" : "  ·  "
                + t("{0} to look at", wrong)));
    }

    private void drawStatus() {
        List<Task> wrong = Agenda.wrong(tasks);
        Daemon daemon = report.host().daemon();
        boolean off = (daemon == Daemon.STOPPED || daemon == Daemon.ABSENT) && !report.cron().isEmpty();
        String mode = t("tasks");
        String style = "status-mode-ok";
        String message = tasks.stream().allMatch(Task::system) ? t("no task yet") : report.found().read() ? report.found().closed()
                ? t("how they went: needs root") : t("all went well") : t("reading how they went");
        if (!everRead) {
            message = t("reading");
        } else if (lost != null) {
            mode = t("not read");
            style = "status-mode-error";
            message = lost;
        } else if (off) {
            mode = daemon == Daemon.ABSENT ? t("cron is not installed") : t("cron is stopped");
            style = "status-mode-error";
            message = t("none of its lines runs");
        } else if (!wrong.isEmpty()) {
            mode = t("to look at");
            style = wrong.get(0).trouble().weight() == Trouble.Weight.LATE ? "status-mode-busy" : "status-mode-error";
            message = few(wrong.stream().map(Task::title).toList());
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", style);
        statusMessage.setText(message);
        if (lost == null) {
            readLabel.setText(everRead ? t("read at {0}", LocalTime.now().format(CLOCK)) : "");
        }
    }

    static String few(List<String> names) {
        String few = String.join(", ", names.subList(0, Math.min(3, names.size())));
        return names.size() > 3 ? few + ", " + t("{0} more", names.size() - 3) : few;
    }

    // The task that is picked

    private Task chosen() {
        return tasks.stream().filter(task -> task.key().equals(chosen)).findFirst().orElse(null);
    }

    private void choose(String key) {
        boolean other = !key.equals(chosen);
        chosen = key;
        if (other) {
            clearAnswer();
            newest = true;
            wanted = LINES;
            look(null, false);
            pickRun();
        }
        draw();
        readIfOther();
    }

    /** The same run in what was just read; the newest one when that is the one looked at, or when it is gone. */
    private void pickRun() {
        Task task = chosen();
        if (task == null) {
            picked = null;
            return;
        }
        if (!newest && picked != null) {
            Run same = task.runs().stream().filter(run -> run.at().equals(picked.at())).findFirst().orElse(null);
            if (same != null) {
                picked = same;
                return;
            }
        }
        newest = true;
        picked = latest(task);
    }

    private static Run latest(Task task) {
        Run last = task.last();
        return last != null || task.runs().isEmpty() ? last : task.runs().get(task.runs().size() - 1);
    }

    private void drawTask() {
        if (com.kubo.ui.Steady.waits(this::drawTask, line, note)) {
            return;
        }
        Task task = chosen();
        taskTile.setVisible(task != null);
        runsTile.setVisible(task != null);
        if (task == null) {
            return;
        }
        List<String> kind = new ArrayList<>();
        kind.add(task.kind() == Task.Kind.TIMER ? service == null ? "systemd" : service.keeper() : task.cron().source().kind() == CronSource.Kind.USER
                ? t("crontab of {0}", task.cron().source().name()) : task.cron().source().name());
        taskTile.setTitle(task.title());
        taskTile.setTag(String.join("  ·  ", kind));
        drawLine(task);
        picture.show(report, task, this::now, hands(task));
        drawRuns(task);
        tiles.requestLayout();
    }

    /** What it runs and what can be done to it; what is being done, or how it went, in their place. */
    private void drawLine(Task task) {
        line.getChildren().clear();
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (told != null && doing == null) {
            Label answer = new Label(told);
            answer.getStyleClass().setAll("label", toldWell ? "card-success" : "card-problem");
            answer.setWrapText(true);
            answer.setMinHeight(Region.USE_PREF_SIZE);
            line.getChildren().add(answer);
        } else {
            Label command = muted(Single.bare(task.command()));
            command.setWrapText(false);
            command.setMinWidth(40);
            command.setMnemonicParsing(false);
            line.getChildren().add(command);
        }
        line.getChildren().add(gap);
        if (doing != null) {
            line.getChildren().add(Pulse.waiting(doing));
        } else {
            line.getChildren().addAll(verbs(task));
        }
    }

    private List<Node> verbs(Task task) {
        boolean usable = service != null || forcedForPreview;
        boolean cron = task.kind() == Task.Kind.CRON;
        List<Node> verbs = new ArrayList<>();
        if (task.state() == Task.State.RUNNING) {
            verbs.add(previewed(action(t("stop"), event -> stop(task)), task, ActionPreview.Verb.STOP));
        } else {
            Button now = previewed(action(t("run now"), event -> runNow(task)), task, ActionPreview.Verb.RUN_ONCE);
            now.getStyleClass().add("apps-lit");
            verbs.add(now);
        }
        verbs.add(task.off() ? previewed(action(t("resume"), event -> pause(task, false)), task, ActionPreview.Verb.RESUME)
                : previewed(action(t("pause"), event -> pause(task, true)), task, ActionPreview.Verb.PAUSE));
        verbs.add(action(cron ? t("change") : t("other hours"), event -> showCard(task)));
        if (cron) {
            Button delete = action(t("delete"), event -> confirmDelete(task));
            delete.getStyleClass().add("port-danger");
            verbs.add(delete);
        }
        verbs.forEach(verb -> verb.setDisable(!usable));
        return verbs;
    }

    private Button previewed(Button button, Task task, ActionPreview.Verb verb) {
        ActionPreview.on(button, () -> scene(task, verb, now(), report));
        return button;
    }

    /** What a button does to a task: its next hour is part of it. */
    static ActionPreview.Scene scene(Task task, ActionPreview.Verb verb, Instant now, TasksReport report) {
        Instant next = task.due(now, report);
        ActionPreview.Scene scene = ActionPreview.Scene.of(verb, task.title(), Glyph.Kind.CLOCK)
                .at(next == null ? "" : TaskWords.moment(next, now, report.zone()));
        if (verb == ActionPreview.Verb.STOP) {
            scene.at("").says(t("cut where it is, until its next hour"));
        }
        if (verb == ActionPreview.Verb.REMOVE) {
            List<String> stays = task.doing().script().isEmpty() ? List.of()
                    : List.of(task.doing().script().substring(task.doing().script().lastIndexOf('/') + 1));
            scene.at("").scheduled().running(!task.off()).deleting(List.of(t("its line"))).keeping(stays);
        }
        return scene;
    }

    private TaskPicture.Hands hands(Task task) {
        if (service == null && !forcedForPreview) {
            return null;
        }
        return new TaskPicture.Hands() {
            @Override
            public void look(String path, boolean folder) {
                TasksScope.this.look(path, folder);
            }

            @Override
            public List<TaskPicture.Cure> cures(Trouble trouble) {
                return doing != null ? List.of() : TasksScope.this.cures(task, trouble);
            }
        };
    }

    // Its runs

    private void drawRuns(Task task) {
        runsTile.setTag(peek.isVisible() ? "" : RunsStrip.many(task));
        double tall = RunsStrip.tall(task);
        strip.setMinHeight(tall);
        strip.setPrefHeight(tall);
        strip.setMaxHeight(tall);
        strip.show(report, task, this::now, picked, new RunsStrip.Hands() {
            @Override
            public void pick(Run run) {
                Task now = chosen();
                picked = run;
                newest = now != null && RunsStrip.same(run, latest(now));
                drawTask();
                readIfOther();
            }

            @Override
            public Runnable enlarge() {
                return lines.isEmpty() ? null : TasksScope.this::enlarge;
            }

            @Override
            public Runnable root() {
                return more() ? () -> withRoot(TasksScope.this::refreshNow) : null;
            }
        });
        drawNote(task);
        drawSilence(task);
    }

    /** Where the lines come from when that is not the run itself, and what would keep them. */
    private void drawNote(Task task) {
        note.getChildren().clear();
        boolean ran = picked != null && picked.ran();
        if (ran && picked.log().isEmpty() && !task.doing().log().isEmpty()) {
            Label from = muted(t("the end of {0}", task.doing().log()));
            from.setWrapText(false);
            from.setMinWidth(40);
            note.getChildren().add(from);
        } else if (ran && picked.log().isEmpty() && report.found().read() && heard(task, picked) == null) {
            note.getChildren().add(muted(t("nothing of what it writes is kept")));
        }
        // For what was started and wrote nobody knows what, and where the log of cron may not be read.
        if (report.found().read() && (ran && picked.log().isEmpty() || report.found().closed()) && keepable(task) && doing == null) {
            Button keep = action(t("keep its results"), event -> keep(task));
            keep.getStyleClass().add("apps-lit");
            note.getChildren().add(keep);
        }
        Parts.show(note, !note.getChildren().isEmpty());
    }

    private void drawSilence(Task task) {
        String said = "";
        if (linesRead && lines.isEmpty() && (TaskService.readable(task, picked) || heard(task, picked) != null)) {
            said = picked.result() == Run.Result.RUNNING ? t("nothing written yet") : t("nothing written");
        }
        silence.setText(said);
        Parts.show(silence, !said.isEmpty());
    }

    /** What is on screen is not of the run that is picked, or that run goes on: it is read. */
    private void readIfOther() {
        Task task = chosen();
        String of = task == null || picked == null ? "" : task.key() + "|" + picked.at() + "|" + picked.log() + "|" + picked.result();
        if (of.equals(linesOf)) {
            return;
        }
        boolean same = !linesOf.isEmpty() && of.substring(0, Math.max(0, of.lastIndexOf('|'))).equals(linesOf.substring(0,
                linesOf.lastIndexOf('|')));
        linesOf = of;
        if (!same) {
            // Another run: what was there goes before this one answers.
            lines = List.of();
            linesRead = false;
            linesLost = null;
            linesBar.clear();
            log.show("", List.of());
        }
        if (task != null) {
            drawRuns(task);
        }
        readLines();
    }

    /** What this run wrote when it was listened to from here, null when it was not. */
    private Heard heard(Task task, Run run) {
        Heard one = heard.get(task.journal());
        return one != null && RunsStrip.same(one.run(), run) ? one : null;
    }

    private void readLines() {
        Task task = chosen();
        Run run = picked;
        Heard here = task == null ? null : heard(task, run);
        if (here != null && (!here.lines().isEmpty() || !TaskService.readable(task, run))) {
            pulse.setRunning(false);
            written(here.lines());
            return;
        }
        if (task == null || !TaskService.readable(task, run) || service == null || linesReading || closed || worker.isShutdown()) {
            pulse.setRunning(false);
            return;
        }
        if (!linesRead) {
            pulse.setText(t("reading"));
            pulse.setRunning(true);
        }
        linesReading = true;
        linesPace.begins();
        String of = linesOf;
        int count = wanted;
        worker.execute(() -> {
            Trace read = null;
            String trouble = null;
            try {
                read = service.written(task, run, count);
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            List<JournalEntry> answer = read == null ? List.of() : read.lines();
            String why = trouble;
            boolean over = read != null && read.ended();
            Platform.runLater(() -> {
                linesReading = false;
                linesPace.ends();
                pulse.setRunning(false);
                if (closed) {
                    return;
                }
                if (!of.equals(linesOf)) {
                    readLines();
                    return;
                }
                if (why == null) {
                    written(answer);
                } else {
                    unread(why);
                }
                if (over && run.result() == Run.Result.RUNNING) {
                    // It has just ended: the bars and the list say how.
                    refreshNow();
                }
                if (count != wanted) {
                    readLines();
                }
            });
        });
    }

    /** What this run wrote had no answer: what was read before stays, said to be from before. */
    private void unread(String why) {
        linesLost = why;
        linesBar.unread(why, this::readLines);
        showLarge();
    }

    /** The newest line at the bottom, where a terminal puts it. */
    private void written(List<JournalEntry> read) {
        lines = read;
        linesRead = true;
        linesLost = null;
        linesBar.clear();
        log.show(TaskWords.writer(read), read);
        Task task = chosen();
        if (task != null) {
            drawRuns(task);
        }
        showLarge();
    }

    private void enlarge() {
        Task task = chosen();
        if (task == null) {
            return;
        }
        String when = picked == null ? "" : TaskWords.moment(picked.at(), now(), report.zone());
        LogCard card = new LogCard(this, when, task.title(), this::hideOverlay, new LogCard.Hands() {
            @Override
            public void follow(boolean on) {
                showLarge();
            }

            @Override
            public void readAsRoot() {
                withRoot(TasksScope.this::readLines);
            }

            @Override
            public void lines(int count) {
                wanted = count;
                readLines();
            }
        });
        showOverlay(card);
        large = card;
        showLarge();
    }

    private void showLarge() {
        if (large != null) {
            large.over(picked == null || picked.result() != Run.Result.RUNNING);
            large.show(TaskWords.writer(lines), lines, false, false, picked != null && picked.result() == Run.Result.RUNNING, wanted);
            if (linesLost != null) {
                large.unread(linesLost);
            }
        }
    }

    // A look at a file

    /** Its script or a file it writes, in the place of its runs; null to come back to them. */
    private void look(String path, boolean folder) {
        Parts.show(peek, path != null);
        Parts.show(runs, path == null);
        runsTile.setTitle(path == null ? t("its runs") : t("preview"));
        Task task = chosen();
        runsTile.setTag(path != null || task == null ? "" : RunsStrip.many(task));
        if (path != null) {
            peek.show(path, folder);
        }
    }

    private PathPeek.Source source() {
        return new PathPeek.Source() {
            @Override
            public void list(String path, Consumer<DirectoryListing> done) {
                TasksScope.this.list(path, done);
            }

            @Override
            public void read(String path, Consumer<String> done) {
                ask(() -> service.peek(path), e -> "!" + reason(e), done);
            }
        };
    }

    private void list(String path, Consumer<DirectoryListing> done) {
        ask(() -> service.list(path), e -> DirectoryListing.failed(path, reason(e)), done);
    }

    /** Asks the server off the UI thread, and answers on it. */
    private <T> void ask(Supplier<T> question, java.util.function.Function<RuntimeException, T> trouble, Consumer<T> done) {
        if (service == null || closed || worker.isShutdown()) {
            return;
        }
        worker.execute(() -> {
            T answer;
            try {
                answer = question.get();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Asking the server failed", e);
                answer = trouble.apply(e);
            }
            T read = answer;
            Platform.runLater(() -> {
                if (!closed) {
                    done.accept(read);
                }
            });
        });
    }

    // Setting right

    /** What sets this right, the first the most likely; none when it takes more than Kubo can do. */
    private List<TaskPicture.Cure> cures(Task task, Trouble trouble) {
        List<TaskPicture.Cure> cures = new ArrayList<>();
        switch (trouble.kind()) {
            case CRON_STOPPED -> cures.add(cure(trouble.where().equals(Daemon.ABSENT.name()) ? t("install it") : t("start it"),
                    this::startCron));
            case FILE_NAME -> cures.add(cure(t("rename it"), () -> cure(task, trouble, t("rename it"))));
            case FILE_RIGHTS -> cures.add(cure(t("make it root's"), () -> cure(task, trouble, t("make it root's"))));
            case FILE_END -> cures.add(cure(t("end its last line"), () -> cure(task, trouble, t("end its last line"))));
            case NOT_EXECUTABLE -> cures.add(cure(t("let it be run"), () -> cure(task, trouble, t("let it be run"))));
            case WINDOWS -> cures.add(cure(t("end its lines for linux"), () -> cure(task, trouble, t("end its lines for linux"))));
            case SCRIPTS -> cures.add(cure(t("let them run"), () -> cure(task, trouble, t("let them run"))));
            case NOT_AT_BOOT -> cures.add(cure(t("start it at boot"), () -> cure(task, trouble, t("start it at boot"))));
            case FILE_LINE -> {
                Task bad = tasks.stream().filter(one -> one.cron() != null && one.cron().source().name().equals(trouble.what())
                        && one.cron().line() == trouble.count() - 1).findFirst().orElse(null);
                if (bad != null) {
                    cures.add(cure(t("change that line"), () -> {
                        choose(bad.key());
                        showCard(bad);
                    }));
                }
            }
            case SCHEDULE, NO_USER, GONE -> cures.add(cure(t("change"), () -> showCard(task)));
            case NOT_FOUND, CALLS -> {
                if (!trouble.where().isEmpty()) {
                    cures.add(cure(t("show it the folder"), () -> showFolder(task, trouble)));
                } else {
                    cures.add(cure(t("change"), () -> showCard(task)));
                }
            }
            case NO_SERVICE -> cures.add(cure(t("pause it"), () -> pause(task, true)));
            case FAILED, CUT, EMPTY -> {
                if (task.state() != Task.State.RUNNING) {
                    cures.add(cure(t("run again"), () -> runNow(task)));
                }
            }
            case PILED -> {
                cures.add(cure(t("stop them"), () -> stop(task)));
                if (task.cron() != null && Single.read(task.command()) == null && locks()) {
                    cures.add(cure(t("never two at once"), () -> single(task)));
                }
            }
            case MISSED, ASLEEP -> {
                if (task.state() != Task.State.RUNNING) {
                    cures.add(cure(t("run now"), () -> runNow(task)));
                }
            }
        }
        return cures;
    }

    private static TaskPicture.Cure cure(String words, Runnable act) {
        return new TaskPicture.Cure(words, act);
    }

    private void cure(Task task, Trouble trouble, String words) {
        guarded(task, () -> act(words + "  ·  " + task.title(), () -> sent(service.cure(trouble)), t("{0}: done", task.title()),
                null));
    }

    private void startCron() {
        boolean absent = report.host().daemon() == Daemon.ABSENT;
        Trouble trouble = new Trouble(Trouble.Kind.CRON_STOPPED, "", report.host().daemon().name(), -1);
        withRoot(() -> act(absent ? t("installing {0}", "cron") : t("starting {0}", "cron"), () -> sent(service.cure(trouble)),
                absent ? t("cron is installed") : t("cron runs"), null));
    }

    /** Lets cron look in one folder more, for this line and those under it. */
    private void showFolder(Task task, Trouble trouble) {
        CronSource source = task.cron().source();
        String text = Crontab.withFolder(source.text(), task.cron().line(), trouble.where());
        String path = text.lines().filter(one -> one.startsWith("PATH=") && one.contains(trouble.where())).findFirst().orElse("");
        ConfirmCard card = new ConfirmCard(Glyph.Kind.FOLDER, t("let cron see {0}?", trouble.what()), "", null, t("add the folder"),
                false, done -> guarded(task, () -> act(t("writing"), () -> sent(service.write(source, text, report.login())),
                        t("{0}: done", task.title()), ConfirmCard.closing(done, this::hideOverlay))), this::hideOverlay);
        card.add(written(t("written in {0}", where(source)), path));
        showOverlay(card);
    }

    // Changing

    public void newTask() {
        if (!everRead || service == null) {
            return;
        }
        if (report.host().daemon() == Daemon.ABSENT) {
            confirm(Glyph.Kind.DOWNLOAD, t("cron is not installed"), t("install it"), this::startCron);
            return;
        }
        showCard(null);
    }

    /** @param task the one to change, null for a new one */
    private void showCard(Task task) {
        showOverlay(card(task));
    }

    private TaskCard card(Task task) {
        return new TaskCard(report, tasks, task, users(), this::now, service == null ? null : new TaskCard.Hands() {
            @Override
            public boolean locks() {
                return TasksScope.this.locks();
            }

            @Override
            public void browse(String start, Consumer<String> chosen) {
                PathPicker picker = new PathPicker(t("script"), PathKind.SCRIPT, TasksScope.this::list, start, found -> {
                    hideTopOverlay();
                    chosen.accept(found);
                }, TasksScope.this::hideTopOverlay);
                showOverlayOnTop(picker);
            }

            @Override
            public void check(Draft draft, Consumer<Task> found) {
                ask(() -> service.check(report, draft, task == null ? null : task.cron()), e -> null, found);
            }

            @Override
            public Trial attempt(Draft draft, Consumer<Trial.State> said) {
                return new Trial(service, report, TaskService.drafted(report, draft, task == null ? null : task.cron()), said)
                        .start();
            }

            @Override
            public void save(Draft draft, Consumer<String> done) {
                if (task != null && task.kind() == Task.Kind.TIMER) {
                    withRoot(() -> act(t("writing"), () -> sent(service.timerHours(task.timer(), draft.schedule().toCalendar())),
                            t("{0}: done", task.title()), ConfirmCard.closing(done, TasksScope.this::hideOverlay)), done);
                } else {
                    write(task, draft, ConfirmCard.closing(done, TasksScope.this::hideOverlay));
                }
            }

            @Override
            public void ownHours(Consumer<String> done) {
                withRoot(() -> act(t("writing"), () -> sent(service.timerHours(task.timer(), null)), t("{0}: done", task.title()),
                        ConfirmCard.closing(done, TasksScope.this::hideOverlay)), done);
            }
        }, this::hideOverlay);
    }

    /** The accounts a new task may run as: this one, and any other when root can be had. */
    private List<String> users() {
        Set<String> users = new LinkedHashSet<>();
        String login = report.login().isEmpty() ? "root" : report.login();
        users.add(login);
        if (service == null ? forcedForPreview : service.rootPossible()) {
            users.add("root");
            report.sources().stream().filter(source -> source.kind() == CronSource.Kind.USER).map(CronSource::name)
                    .forEach(users::add);
            report.host().homes().entrySet().stream().filter(entry -> entry.getValue().startsWith("/home/"))
                    .map(java.util.Map.Entry::getKey).sorted().forEach(users::add);
        }
        return List.copyOf(users);
    }

    /** Writes a line in its crontab, in the place of the one that is changed or at the end. */
    private void write(Task task, Draft draft, Consumer<String> done) {
        CronJob before = task == null ? null : task.cron();
        CronSource known = before != null ? before.source() : report.source(CronSource.Kind.USER, draft.user());
        CronSource source = known == null ? new CronSource(CronSource.Kind.USER, draft.user(), "") : known;
        String written = draft.line(draft.name(report, before), source.kind());
        String text = before == null ? Crontab.added(source.text(), draft.title(), written)
                : Crontab.replaced(source.text(), before.line(), draft.title(), before.off() ? CronJob.OFF + written : written);
        String key = new CronJob(source, 0, draft.user(), draft.schedule().expression(), draft.written(draft.name(report, before)),
                draft.title(), false).key();
        Runnable send = () -> act(t("writing"), () -> {
            sent(service.write(source, text, report.login()));
            Platform.runLater(() -> preferred = key);
        }, t("{0}: done", draft.title().isEmpty() ? t("task") : draft.title()), done);
        if (source.kind() == CronSource.Kind.FILE || !source.name().equals(report.login())) {
            withRoot(send, done);
        } else {
            send.run();
        }
    }

    private void pause(Task task, boolean off) {
        String what = off ? t("pause") : t("resume");
        guarded(task, () -> act(what + "  ·  " + task.title(), () -> sent(task.kind() == Task.Kind.TIMER
                ? service.switchTimer(task.timer(), !off) : service.write(task.cron().source(), Crontab.with(task.cron().source()
                        .text(), task.cron().line(), off ? Crontab.Change.OFF : Crontab.Change.ON), report.login())),
                t("{0}: done", task.title()), null));
    }

    private void confirmDelete(Task task) {
        ConfirmCard card = new ConfirmCard(Glyph.Kind.TRASH, t("delete {0}?", task.title()), "", null, t("delete"), true,
                done -> guarded(task, () -> act(t("delete") + "  ·  " + task.title(), () -> sent(service.write(task.cron().source(),
                        Crontab.with(task.cron().source().text(), task.cron().line(), Crontab.Change.DELETE), report.login())),
                        t("{0}: done", task.title()), ConfirmCard.closing(done, this::hideOverlay)), done), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(task, ActionPreview.Verb.REMOVE, now(), report)));
        showOverlay(card);
    }

    /** Windows never starts a task that still runs, and macOS has not the program that says so. */
    private boolean locks() {
        return service == null || service.keeper().equals("systemd");
    }

    private boolean keepable(Task task) {
        return task.kind() == Task.Kind.CRON && !task.cron().isKept() && !task.off() && !task.system() && report.host().keeps()
                && task.schedule() != null && report.folder(task.cron().shell()) == null
                && Draft.of(task.cron()).keeping(true).problem(Draft.of(task.cron()).name(report, task.cron())) == null;
    }

    /** From now on what it writes, and how it ends, go to the journal. */
    private void keep(Task task) {
        Draft draft = Draft.of(task.cron()).keeping(true);
        boolean mails = report.host().mails() && !task.cron().env().getOrDefault("MAILTO", "-").isEmpty();
        rewrite(task, draft, Glyph.Kind.LOG, t("keep the results of {0}?", task.title()), t("keep"), mails
                ? t("kept in the journal, no longer sent by mail") : "");
    }

    private void single(Task task) {
        rewrite(task, Draft.of(task.cron()).alone(true), Glyph.Kind.LOCK, t("never two {0} at once?", task.title()), t("apply"), "");
    }

    /** Asks before a line is written another way, with the line as it will be. */
    private void rewrite(Task task, Draft draft, Glyph.Kind sign, String question, String go, String consequence) {
        ConfirmCard card = new ConfirmCard(sign, question, consequence, null, go, false, done -> write(task, draft,
                ConfirmCard.closing(done, this::hideOverlay)), this::hideOverlay);
        card.setPrefWidth(640);
        CronSource source = task.cron().source();
        card.add(written(t("now"), source.lines().get(task.cron().line())));
        card.add(written(Words.context("action", "after"), draft.line(draft.name(report, task.cron()), source.kind())));
        showOverlay(card);
    }

    private String where(CronSource source) {
        return source.kind() == CronSource.Kind.USER ? t("the crontab of {0}", source.name()) : source.name();
    }

    /** A line as it is, or will be, in its file. */
    private static VBox written(String name, String text) {
        Label title = new Label(name);
        title.getStyleClass().add("kfield-label");
        Label line = new Label(text);
        line.getStyleClass().add("journal-command");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setMnemonicParsing(false);
        VBox box = new VBox(5, title, line);
        box.setPadding(new Insets(0, 0, 8, 0));
        return box;
    }

    // Running

    private void runNow(Task task) {
        if (doing != null || service == null) {
            return;
        }
        guarded(task, () -> {
            newest = true;
            look(null, false);
            if (task.kind() == Task.Kind.CRON && !report.host().keeps()) {
                listen(task);
                return;
            }
            act(t("run now") + "  ·  " + task.title(), () -> service.start(task, report), null, null);
        });
    }

    /** On a server whose journal takes nothing, it is listened to from here: at once one of its runs, up to its end. */
    private void listen(Task task) {
        String name = task.journal();
        if (trials.containsKey(name)) {
            return;
        }
        Run run = new Run(now(), null, Run.Result.RUNNING, -1, "", "", "");
        clearAnswer();
        hear(name, run, List.of());
        trials.put(name, new Trial(service, report, task, state -> {
            boolean over = state.ended() || !state.trouble().isEmpty();
            if (over) {
                trials.remove(name);
            }
            if (state.trouble().isEmpty()) {
                hear(name, state.ended() ? ended(run, state) : run, state.lines());
            } else {
                heard.remove(name);
                say(false, state.trouble());
            }
            if (over) {
                refreshNow();
            }
        }).start());
    }

    /** What is heard of a run: its bar changes with how it goes, and what it writes is shown while it is the one picked. */
    private void hear(String name, Run run, List<JournalEntry> lines) {
        Heard before = heard.put(name, new Heard(run, lines));
        Task task = chosen();
        if (before == null || !before.run().equals(run)) {
            take(report);
            pickRun();
            draw();
            readIfOther();
        } else if (task != null && task.journal().equals(name) && RunsStrip.same(picked, run)) {
            written(lines);
        }
    }

    private static Run ended(Run run, Trial.State state) {
        List<JournalEntry> lines = state.lines();
        Run.Result result = state.code() == 0 ? Run.Result.OK : state.code() == Kept.STOPPED ? Run.Result.STOPPED : Run.Result.FAILED;
        return new Run(run.at(), run.at().plus(state.took()), result, state.code(), "", result == Run.Result.FAILED
                && !lines.isEmpty() ? lines.get(lines.size() - 1).message() : "", "");
    }

    private void stop(Task task) {
        guarded(task, () -> stop(task, false));
    }

    private void stop(Task task, boolean force) {
        boolean[] stays = {false};
        act(t("stop") + "  ·  " + task.title(), () -> {
            // Started a moment ago, what runs of it is not known yet.
            CommandEntry entry = service.stop(task.kind() == Task.Kind.CRON && task.alive().isEmpty() ? service.again(task, report)
                    : task, force);
            stays[0] = entry != null && entry.exitCode() == 3;
            if (entry != null && !stays[0]) {
                sent(entry);
            }
        }, null, trouble -> {
            if (stays[0] && !force) {
                confirm(Glyph.Kind.POWER, t("{0} does not stop", task.title()), t("force it"), () -> stop(task, true));
            }
        });
    }

    // Acting

    private static void sent(CommandEntry entry) {
        if (entry != null && !entry.success()) {
            throw new IllegalStateException(problem(entry));
        }
    }

    private void begin(String what) {
        doing = what;
        clearAnswer();
        draw();
    }

    /**
     * Does one thing on the server, says it is on its way, then how it went, and reads everything again.
     *
     * @param done  what is said once it went well, null for nothing
     * @param after called with null once done or with what went wrong, for a card waiting on it; may be null
     */
    private void act(String what, Runnable send, String done, Consumer<String> after) {
        if (service == null || closed) {
            return;
        }
        if (doing != null) {
            if (after != null) {
                after.accept(t("still busy: {0}", doing));
            }
            return;
        }
        begin(what);
        worker.execute(() -> {
            String trouble = null;
            try {
                send.run();
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            String result = trouble;
            Platform.runLater(() -> {
                doing = null;
                if (closed) {
                    return;
                }
                if (result != null || done != null) {
                    say(result == null, result == null ? done : result);
                } else {
                    draw();
                }
                if (after != null) {
                    after.accept(result);
                }
                refreshNow();
            });
        });
    }

    /** Says how it went, where its command was: what went well is only said for a moment. */
    private void say(boolean good, String text) {
        told = text;
        toldWell = good;
        drawTask();
        if (good) {
            PauseTransition read = new PauseTransition(Duration.seconds(4));
            read.setOnFinished(event -> {
                if (text.equals(told)) {
                    clearAnswer();
                    drawTask();
                }
            });
            read.play();
        }
    }

    private void clearAnswer() {
        told = null;
    }

    /** Whether changing or starting it takes root: a timer, a file of the system, the crontab of somebody else. */
    private boolean needsRoot(Task task) {
        return task.kind() == Task.Kind.TIMER || task.cron().source().kind() == CronSource.Kind.FILE
                || !task.cron().user().equals(report.login());
    }

    private void guarded(Task task, Runnable action) {
        guarded(task, action, null);
    }

    private void guarded(Task task, Runnable action, Consumer<String> refused) {
        if (needsRoot(task)) {
            withRoot(action, refused);
        } else {
            action.run();
        }
    }

    private void withRoot(Runnable action) {
        withRoot(action, null);
    }

    /**
     * Runs something that needs root, asking for the sudo password first when it is not known yet.
     *
     * @param refused told why it is not done, for a card waiting on it; may be null
     */
    private void withRoot(Runnable action, Consumer<String> refused) {
        if (service == null) {
            return;
        }
        if (!service.rootPossible()) {
            if (refused != null) {
                refused.accept(t("needs root"));
            } else {
                say(false, t("needs root"));
            }
            return;
        }
        if (service.needsPassword() && rootSession != null) {
            showOverlayOnTop(new SudoPrompt(rootSession.privilege(), verification(), () -> {
                rootSession.refresh();
                hideTopOverlay();
                action.run();
            }, () -> {
                hideTopOverlay();
                if (refused != null) {
                    refused.accept(t("needs root"));
                }
            }));
            return;
        }
        action.run();
    }

    private BiConsumer<Privilege.Command, Consumer<CommandEntry>> verification() {
        return (command, done) -> {
            if (service == null || worker.isShutdown()) {
                done.accept(null);
                return;
            }
            worker.execute(() -> {
                CommandEntry entry = service.verify(command);
                Platform.runLater(() -> done.accept(entry));
            });
        };
    }

    // Menu and cards

    private void confirm(Glyph.Kind sign, String question, String go, Runnable action) {
        showOverlay(new ConfirmCard(sign, question, "", null, go, false, done -> {
            hideOverlay();
            action.run();
        }, this::hideOverlay));
    }

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private void showMenu(Task task, double[] at) {
        hideMenu();
        if (doing != null || service == null) {
            return;
        }
        List<MenuItem> items = new ArrayList<>();
        items.add(task.state() == Task.State.RUNNING ? item(t("stop"), () -> stop(task)) : item(t("run now"), () -> runNow(task)));
        items.add(task.off() ? item(t("resume"), () -> pause(task, false)) : item(t("pause"), () -> pause(task, true)));
        items.add(item(task.kind() == Task.Kind.CRON ? t("change") : t("other hours"), () -> showCard(task)));
        String script = task.doing().script();
        if (!script.isEmpty()) {
            items.add(new SeparatorMenuItem());
            items.add(item(t("look at {0}", script.substring(script.lastIndexOf('/') + 1)), () -> look(script, false)));
            if (onEdit != null) {
                items.add(item(t("edit {0}", script.substring(script.lastIndexOf('/') + 1)), () -> onEdit.accept(script)));
            }
        }
        if (task.kind() == Task.Kind.CRON) {
            items.add(new SeparatorMenuItem());
            if (keepable(task)) {
                items.add(item(t("keep its results"), () -> keep(task)));
            } else if (task.cron().isKept()) {
                items.add(item(t("no longer keep its results"), () -> rewrite(task, Draft.of(task.cron()).keeping(false),
                        Glyph.Kind.LOG, t("no longer keep the results of {0}?", task.title()), t("apply"), "")));
            }
            if (locks() && task.schedule() != null && Single.read(task.command()) == null && report.folder(task.cron().shell()) == null) {
                items.add(item(t("never two at once"), () -> single(task)));
            }
            items.add(new SeparatorMenuItem());
            MenuItem delete = item(t("delete {0}", task.title()), () -> confirmDelete(task));
            delete.getStyleClass().add("redis-menu-danger");
            items.add(delete);
        }
        ContextMenu shown = new ContextMenu(items.toArray(new MenuItem[0]));
        shown.getStyleClass().add("redis-context-menu");
        shown.setAutoHide(true);
        shown.setOnHidden(event -> {
            if (menu == shown) {
                menu = null;
            }
        });
        menu = shown;
        shown.show(this, at[0], at[1]);
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> {
            if (item.getParentPopup() != null) {
                item.getParentPopup().hide();
            }
            action.run();
        });
        return item;
    }

    private void showOverlay(Region card) {
        hideOverlay();
        hideMenu();
        overlay = over(card);
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        large = null;
        hideTopOverlay();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    /** A second card over the first, closed on its own without closing the one under it. */
    private void showOverlayOnTop(Region card) {
        hideTopOverlay();
        topOverlay = over(card);
        getChildren().add(topOverlay);
    }

    private void hideTopOverlay() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    private static StackPane over(Region card) {
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        StackPane over = new StackPane(scrim, card);
        over.setMinSize(0, 0);
        return over;
    }

    // Small pieces

    static Button action(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMnemonicParsing(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(action);
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static String problem(CommandEntry entry) {
        String said = (entry.error().isBlank() ? entry.output() : entry.error()).strip();
        int end = said.indexOf('\n');
        String first = end < 0 ? said : said.substring(0, end);
        return first.isBlank() ? t("failed") : first;
    }

    static String reason(RuntimeException e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }

    // Only for the previews

    /** Drawn as for somebody who may change things. */
    void handsForPreview() {
        forcedForPreview = true;
        onEdit = path -> { };
    }

    void chooseForPreview(String title) {
        prefer(title);
    }

    /** One of its runs picked, counted from the newest, and what it wrote. */
    void writtenForPreview(int back, String text) {
        Task task = chosen();
        if (task != null && back > 0) {
            picked = task.runs().get(task.runs().size() - 1 - back);
            newest = false;
            readIfOther();
        }
        written(JournalEntry.lines(text));
    }

    void unreadForPreview(String why) {
        unread(why);
    }

    void doingForPreview(String what, String answer, boolean good) {
        doing = what;
        told = answer;
        toldWell = good;
        draw();
    }

    TaskCard cardForPreview(String title) {
        Task task = title == null ? null : tasks.stream().filter(one -> one.title().equals(title)).findFirst().orElseThrow();
        TaskCard card = card(task);
        showOverlay(card);
        return card;
    }

    void keepForPreview() {
        keep(chosen());
    }

    void deleteForPreview() {
        confirmDelete(chosen());
    }

    void folderForPreview() {
        Task task = chosen();
        showFolder(task, task.trouble());
    }

    void lookForPreview(String path) {
        look(path, false);
    }

    void findForPreview(String words) {
        find.setText(words);
    }

    void enlargeForPreview() {
        enlarge();
    }

    /** Whether what the server is asked for is on its way, for a test that waits for it. */
    boolean busyForTest() {
        return doing != null || reading;
    }

    List<Findings.Alive> aliveForTest() {
        Task task = chosen();
        return task == null ? List.of() : task.alive();
    }
}
