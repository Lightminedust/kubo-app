package com.kubo.ui.tasks;

import com.kubo.command.CommandEntry;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.model.tasks.Anatomy;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskCommands;
import com.kubo.tasks.TaskService;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.PathPeek;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the server runs on a schedule: every crontab, the system cron files and the systemd timers, on one
 * stretch of time, with the picked one on the right and what it last did under it.
 *
 * <p>The point is the task that stopped running without anybody noticing: the backup whose line is still in the
 * crontab and has not run for three weeks. The log says when each line ran; a run the schedule called for and
 * the log does not show is drawn as a red ring, in the column of the nights it did run.
 */
public final class TasksScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "TASKS";

    private static final System.Logger LOG = System.getLogger(TasksScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH);

    private final TaskService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-tasks");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION)) {
            refresh();
        }
    }));
    /** Root brings other users' crontabs and cron's log into view: turning it on or off reads again. */
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> {
        this.anatomies.clear();
        refresh();
    };

    private final TasksBoard board = new TasksBoard();
    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Label tally = new Label();
    private final Pulse readingPulse = new Pulse();
    private final Button dayButton = action("24 h", event -> span(TasksBoard.Span.DAY));
    private final Button weekButton = action("7 days", event -> span(TasksBoard.Span.WEEK));
    private final Button newButton = action("new task", event -> showNewTask(null));
    private final Button timelineButton = action("timeline", event -> showTimeline(!this.timelineShown));
    private final TasksTimeline timeline = new TasksTimeline();
    private boolean timelineShown;
    private ScrollPane boardScroll;
    private VBox right;
    private Tile boardTile;
    private final Label statusMode = new Label("tasks");
    private final Label statusMessage = new Label("");
    private final Label clockLabel = new Label("");
    private final Label readLabel = new Label("");

    private final VBox facts = new VBox(10);
    private final AnatomyChain chain = new AnatomyChain();
    /** What each task was found to be made of, by key, until something changes. */
    private final java.util.Map<String, Anatomy> anatomies = new java.util.HashMap<>();
    private String anatomyLoading;
    private Consumer<String> onEdit;
    /** Only for the previews: what a file shows in the preview tab. */
    private String previewText;
    private final FlowPane actions = new FlowPane(16, 8);
    private final Region actionsRule = new Region();
    private final Pulse working = new Pulse();
    private final Label status = new Label();
    private Tile taskTile;

    private final VBox lines = new VBox(1);
    private ScrollPane linesScroll;
    private final Pulse linesPulse = new Pulse();
    private final Label linesSource = new Label();
    private final Button historyTab = action("runs", event -> showOutput(false));
    private final Button outputTab = action("output", event -> showOutput(true));
    private final Button previewTab = action("preview", event -> showPreview());
    private boolean showingPreview;
    private PathPeek peek;
    private boolean showingOutput;
    /** What the last run by hand printed, and which task it was, so it stays until another one replaces it. */
    private String lastOutput;
    private String lastOutputKey;

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private RootSession rootSession;
    private boolean reading;
    private String preferred;
    private boolean everRead;
    private boolean closed;
    private Runnable onFirstRead = () -> { };
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public TasksScope(TaskService service) {
        this.service = service;
        getStyleClass().add("scope-view");
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hideMenu());
        addEventFilter(ScrollEvent.SCROLL, event -> hideMenu());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && menu != null && menu.isShowing()) {
                hideMenu();
                event.consume();
            }
        });

        board.setOnSelect(task -> {
            hide(status);
            drawChosen();
            showOutput(lastOutputKey != null && lastOutputKey.equals(task.key()));
        });
        board.setOnOpen(task -> showOutput(false));
        timeline.setOnSelect(task -> {
            board.choose(task.key());
            hide(status);
            drawChosen();
            showOutput(lastOutputKey != null && lastOutputKey.equals(task.key()));
        });
        board.setOnMenu(this::showMenu);

        BorderPane layout = new BorderPane(buildBody());
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        paintSpan();
        paintTabs();
        drawChosen();
    }

    public void setRootSession(RootSession session) {
        rootSession = session;
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, verification(), this::showOverlay,
                this::hideOverlay));
        RootSession.elevatedProperty().removeListener(rootWatch);
        RootSession.elevatedProperty().addListener(rootWatch);
    }

    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead == null ? () -> { } : onFirstRead;
    }

    public void start() {
        refresh();
        poll.play();
    }

    public void resume() {
        refresh();
    }

    public void shutdown() {
        closed = true;
        RootSession.elevatedProperty().removeListener(rootWatch);
        poll.stop();
        board.stop();
        hideMenu();
        worker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label("tasks");
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText("cron and timers");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");

        Button reread = action("re-read", event -> {
            anatomies.clear();
            refresh();
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        Label show = new Label("show");
        show.getStyleClass().add("home-muted");
        readingPulse.setRunning(false);
        hide(readingPulse);
        HBox row = new HBox(18, reread, newButton, timelineButton, show, dayButton, weekButton, gap, readingPulse,
                tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private HBox buildBody() {
        boardScroll = scroll(board);
        boardScroll.setFitToHeight(true);
        boardTile = new Tile("schedule", boardScroll).accent("tile-cyan");
        boardTile.setMinWidth(600);
        HBox.setHgrow(boardTile, Priority.ALWAYS);

        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        hide(status);
        hide(working);
        actions.setAlignment(Pos.CENTER_LEFT);
        actionsRule.getStyleClass().add("fetch-rule");
        actionsRule.setMinHeight(1);
        actionsRule.setMaxHeight(1);
        VBox column = new VBox(14, facts, actionsRule, actions, working, status);
        column.setMinWidth(0);
        ScrollPane columnScroll = new ScrollPane(column) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                if (inner <= 0) {
                    return super.computePrefHeight(width);
                }
                return Math.ceil(column.prefHeight(inner)) + snappedTopInset() + snappedBottomInset() + 2;
            }
        };
        columnScroll.setFitToWidth(true);
        columnScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        columnScroll.getStyleClass().add("track-scroll");
        taskTile = new Tile("task", columnScroll).accent("tile-violet");
        taskTile.setMinHeight(240);

        linesSource.getStyleClass().add("home-muted");
        linesSource.setMinWidth(0);
        linesSource.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        HBox tabs = new HBox(16, historyTab, outputTab, previewTab);
        tabs.setAlignment(Pos.CENTER_LEFT);
        // A glance at a piece of the task, here, instead of a window of its own.
        peek = new PathPeek(new PathPeek.Source() {
            @Override
            public void list(String path, Consumer<DirectoryListing> done) {
                if (service == null || worker.isShutdown()) {
                    done.accept(DirectoryListing.failed(path, "the folder is read from the server"));
                    return;
                }
                worker.execute(() -> {
                    DirectoryListing listing;
                    try {
                        listing = service.list(path);
                    } catch (RuntimeException e) {
                        listing = DirectoryListing.failed(path, reason(e));
                    }
                    DirectoryListing read = listing;
                    Platform.runLater(() -> done.accept(read));
                });
            }

            @Override
            public void read(String path, Consumer<String> done) {
                if (service == null || worker.isShutdown()) {
                    done.accept(previewText == null ? "!the file is read from the server" : previewText);
                    return;
                }
                worker.execute(() -> {
                    String text;
                    try {
                        text = service.peek(path);
                    } catch (RuntimeException e) {
                        text = "!" + reason(e);
                    }
                    String read = text;
                    Platform.runLater(() -> done.accept(read));
                });
            }
        }, path -> {
            if (onEdit != null) {
                onEdit.accept(path);
            }
        });
        peek.setPrefHeight(320);
        VBox.setVgrow(peek, Priority.ALWAYS);
        hide(peek);
        linesScroll = scroll(lines);
        linesScroll.setPrefViewportHeight(110);
        VBox.setVgrow(linesScroll, Priority.ALWAYS);
        linesPulse.setRunning(false);
        hide(linesPulse);
        VBox linesBox = new VBox(8, tabs, linesSource, linesPulse, linesScroll, peek);
        Tile linesTile = new Tile("output", linesBox).accent("tile-green");
        linesTile.setMinHeight(170);
        VBox.setVgrow(linesTile, Priority.ALWAYS);

        right = new VBox(18, taskTile, linesTile);
        right.setMinWidth(340);
        right.setPrefWidth(420);
        right.setMaxWidth(460);

        HBox body = new HBox(18, boardTile, right);
        body.getStyleClass().add("tiles");
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        clockLabel.getStyleClass().add("status-fact");
        readLabel.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, clockLabel, readLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
    }

    private void span(TasksBoard.Span span) {
        board.setSpan(span);
        paintSpan();
        if (timelineShown) {
            showTimeline(true);
        }
    }

    private void paintSpan() {
        dayButton.getStyleClass().remove("tab-on");
        weekButton.getStyleClass().remove("tab-on");
        (board.span() == TasksBoard.Span.DAY ? dayButton : weekButton).getStyleClass().add("tab-on");
    }

    // Reading

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        readingPulse.setText(rootOn() ? "reading as root" : "reading");
        readingPulse.setRunning(true);
        show(readingPulse);
        worker.execute(() -> {
            TasksReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the tasks failed", e);
                read = new TasksReport(Instant.now(), java.time.ZoneOffset.UTC, "", List.of(), List.of(), List.of(),
                        List.of(), null, false, List.of(), List.of(reason(e)));
            }
            TasksReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                readingPulse.setRunning(false);
                hide(readingPulse);
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(TasksReport read) {
        boolean first = !everRead;
        everRead = true;
        report = read;
        tasks = Task.of(read);
        board.show(read, tasks);
        if (timelineShown) {
            Task picked = board.chosen();
            timeline.show(read, tasks, board.span(), picked == null ? null : picked.key());
        }
        if (tasks.isEmpty()) {
            board.setEmpty(read.notes().isEmpty() ? "nothing runs on a schedule here" : read.notes().get(0),
                    "new task writes a line in your crontab");
        }
        who.setText("cron and timers" + (read.login().isEmpty() ? "" : " of " + read.login()));
        drawHeader();
        drawStatus();
        drawChosen();
        if (first) {
            onFirstRead.run();
            showOutput(false);
        }
        takePreferred();
    }

    /** The card for a new task, as the button opens it. */
    public void newTask() {
        showNewTask(null);
    }

    /** Picks this task as soon as it is known, by key or by title, as if it had been clicked. */
    public void prefer(String key) {
        preferred = key;
        takePreferred();
    }

    private void takePreferred() {
        if (preferred == null || !everRead) {
            return;
        }
        for (Task task : tasks) {
            if (task.key().equals(preferred) || task.title().equals(preferred)) {
                board.choose(task.key());
                drawChosen();
                showOutput(false);
                break;
            }
        }
        preferred = null;
    }

    private void drawHeader() {
        List<String> parts = new ArrayList<>();
        parts.add(tasks.size() + (tasks.size() == 1 ? " task" : " tasks"));
        long failed = tasks.stream().filter(task -> task.state() == Task.State.FAILED).count();
        long missed = tasks.stream().filter(task -> task.state() == Task.State.MISSED).count();
        if (failed > 0) {
            parts.add(failed + " failed");
        }
        if (missed > 0) {
            parts.add(missed + " not seen running");
        }
        tally.setText(String.join("  ·  ", parts));
    }

    private void drawStatus() {
        long failed = tasks.stream().filter(task -> task.state() == Task.State.FAILED).count();
        long missed = tasks.stream().filter(task -> task.state() == Task.State.MISSED).count();
        String mode;
        String message;
        if (failed > 0) {
            mode = "failed";
            message = failed + (failed == 1 ? " task" : " tasks") + " ended badly the last time";
        } else if (missed > 0) {
            mode = "missed";
            message = missed + (missed == 1 ? " cron line" : " cron lines")
                    + " should have run and the log does not show it";
        } else if (!report.notes().isEmpty()) {
            mode = "note";
            message = report.notes().get(0);
        } else {
            mode = "tasks";
            message = tasks.isEmpty() ? "nothing scheduled" : "everything ran when it should";
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", mode.equals("tasks") ? "status-mode-ok"
                : mode.equals("failed") ? "status-mode-error" : "status-mode-busy");
        statusMessage.setText(message);
        clockLabel.setText(report.now().equals(Instant.EPOCH) ? "" : "server "
                + LocalDateTime.ofInstant(report.now(), report.offset()).format(DateTimeFormatter.ofPattern("HH:mm")));
        readLabel.setText(everRead ? "read " + LocalTime.now().format(CLOCK) : "");
    }

    // The chosen task

    private boolean rootOn() {
        return service != null && service.rootOn();
    }

    /** True when acting on this task needs root: a timer, or anybody else's cron line. */
    private boolean needsRoot(Task task) {
        if (task.kind() == Task.Kind.TIMER) {
            return true;
        }
        CronJob job = task.cron();
        return job.source().kind() == CronSource.Kind.FILE || !job.user().equals(report.login());
    }

    private boolean canAct(Task task) {
        return service != null && (!needsRoot(task) || service.rootPossible());
    }

    private void drawChosen() {
        facts.getChildren().clear();
        actions.getChildren().clear();
        Task task = board.chosen();
        boolean none = task == null;
        actionsRule.setVisible(!none);
        actionsRule.setManaged(!none);
        actions.setVisible(!none);
        actions.setManaged(!none);
        if (none) {
            taskTile.setTag("");
            chain.clear();
            facts.getChildren().add(muted(everRead ? "pick a task on the schedule" : "reading"));
            return;
        }
        taskTile.setTag(task.kind() == Task.Kind.TIMER ? "systemd timer" : "cron");

        Region dot = new Region();
        dot.setMinSize(9, 9);
        dot.setMaxSize(9, 9);
        dot.setStyle("-fx-background-color: " + hex(TasksBoard.colour(task.state())) + "; -fx-background-radius: 5;");
        Label name = new Label(task.title());
        name.getStyleClass().add("fetch-host");
        name.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label state = new Label("● " + TasksBoard.word(task.state()));
        state.setMinWidth(Region.USE_PREF_SIZE);
        state.getStyleClass().add(switch (task.state()) {
            case FAILED -> "port-alert";
            case MISSED -> "fetch-note";
            case OK, RUNNING -> "journal-ok";
            default -> "port-what";
        });
        HBox head = new HBox(10, dot, name, gap, state);
        head.setAlignment(Pos.CENTER_LEFT);
        Label as = new Label("runs as " + (task.user().isEmpty() ? "root" : task.user()));
        as.getStyleClass().add("home-muted");
        as.setPadding(new Insets(0, 0, 0, 19));
        facts.getChildren().add(new VBox(2, head, as));

        boolean act = canAct(task);
        facts.getChildren().add(moments(task));
        if (task.kind() == Task.Kind.CRON && report.logClosed() && service != null && service.rootPossible()
                && !rootOn()) {
            Button read = action("read cron's log as root", event -> withRoot(this::refresh));
            read.getStyleClass().add("apps-warn");
            facts.getChildren().add(read);
        }
        // The line itself, as cron or systemd has it.
        String written = task.kind() == Task.Kind.CRON ? task.schedule() + "  " + task.command() : task.command();
        if (!written.isBlank()) {
            Label line = new Label(written);
            line.getStyleClass().add("task-line");
            line.setWrapText(true);
            line.setMinHeight(Region.USE_PREF_SIZE);
            line.setMaxWidth(Double.MAX_VALUE);
            facts.getChildren().add(line);
        }
        Label made = new Label("made of");
        made.getStyleClass().add("anatomy-heading");
        facts.getChildren().addAll(made, chain);
        drawChain(task);
        String period = periodOf(task);
        if (period != null) {
            List<String> scripts = report.scripts(period);
            facts.getChildren().add(fact("scripts", scripts.isEmpty() ? "none in /etc/cron." + period
                    : String.join("  ·  ", scripts), "port-quiet"));
        }
        drawActions(task, act);
    }

    /** When it runs, when next, how it went last: three small cards side by side. */
    private HBox moments(Task task) {
        // When.
        boolean unreadable = task.cron() != null && task.cron().parsedSchedule() == null;
        // A calendar on the minute reads shorter without its seconds: *-*-* 04:00.
        String schedule = task.schedule().matches(".* \\d\\d?:\\d\\d:00") ? task.schedule()
                .substring(0, task.schedule().length() - 3) : task.schedule();
        VBox when = moment("when", schedule.isEmpty() ? task.when() : schedule,
                unreadable ? "task-moment-value-bad" : null, unreadable ? "cron cannot read this schedule"
                        : task.when());
        // Next.
        VBox next;
        if (task.state() == Task.State.OFF) {
            next = moment("next", "off", "task-moment-value-quiet", task.kind() == Task.Kind.TIMER
                    ? "the timer is stopped" : "the line is kept");
        } else if (task.cron() != null && task.cron().parsedSchedule() != null
                && task.cron().parsedSchedule().atReboot()) {
            next = moment("next", "at boot", null, "the next time the server starts");
        } else if (task.next() == null) {
            next = moment("next", "—", "task-moment-value-quiet", "not planned");
        } else {
            boolean soon = java.time.Duration.between(report.now(), task.next()).toMinutes() < 60;
            next = moment("next", TasksBoard.left(java.time.Duration.between(report.now(), task.next())),
                    soon ? "task-moment-value-ok" : null, stamp(task.next()));
        }
        // Last.
        VBox last;
        if (task.kind() == Task.Kind.TIMER) {
            TimerTask timer = task.timer();
            if (timer.last() == null) {
                last = moment("last", "never", "task-moment-value-quiet", "not since the timer was set");
            } else if (timer.failed()) {
                last = moment("last", "failed", "task-moment-value-bad", stamp(timer.last()) + "  ·  "
                        + timer.result() + (timer.exitStatus() != 0 ? " " + timer.exitStatus() : ""));
            } else {
                last = moment("last", "ran", "task-moment-value-ok", stamp(timer.last()));
            }
        } else if (report.logClosed()) {
            last = moment("last", "?", "task-moment-value-quiet", "cron's log is closed to this account");
        } else if (report.logFrom() == null) {
            last = moment("last", "?", "task-moment-value-quiet", "no log of cron's runs");
        } else if (!task.missed().isEmpty()) {
            last = moment("last", task.missed().size() + " missed", "task-moment-value-warn",
                    task.last() == null ? "not seen since " + stamp(report.logFrom())
                            : "last seen " + stamp(task.last()));
        } else if (task.last() != null) {
            last = moment("last", "ran", "task-moment-value-ok", stamp(task.last()));
        } else {
            last = moment("last", "—", "task-moment-value-quiet", "not due since the log began");
        }
        HBox row = new HBox(8, when, next, last);
        for (Node card : row.getChildren()) {
            HBox.setHgrow(card, Priority.ALWAYS);
        }
        return row;
    }

    private static VBox moment(String key, String value, String tone, String detail) {
        Label name = new Label(key);
        name.getStyleClass().add("task-moment-key");
        Label shown = new Label(value);
        shown.getStyleClass().add("task-moment-value");
        if (tone != null) {
            shown.getStyleClass().add(tone);
        }
        shown.setWrapText(true);
        shown.setMinHeight(Region.USE_PREF_SIZE);
        shown.setMinWidth(0);
        Label under = new Label(detail);
        under.getStyleClass().add("task-moment-detail");
        under.setWrapText(true);
        under.setMinHeight(Region.USE_PREF_SIZE);
        under.setMinWidth(0);
        VBox card = new VBox(3, name, shown, under);
        card.getStyleClass().add("task-moment");
        card.setMinWidth(0);
        card.setPrefWidth(10);
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    // What it is made of

    /** Fills the chain from what is known, and reads it when nothing is yet. */
    private void drawChain(Task task) {
        Anatomy known = anatomies.get(task.key());
        if (known != null) {
            chain.show(task, known, chainActions(task));
            return;
        }
        if (service == null) {
            chain.show(task, Anatomy.plan(task), chainActions(task));
            return;
        }
        chain.reading();
        if (task.key().equals(anatomyLoading) || worker.isShutdown()) {
            return;
        }
        anatomyLoading = task.key();
        worker.execute(() -> {
            Anatomy read;
            try {
                read = service.anatomy(task);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading what a task is made of failed", e);
                read = Anatomy.plan(task);
            }
            Anatomy answer = read;
            Platform.runLater(() -> {
                anatomyLoading = null;
                anatomies.put(task.key(), answer);
                Task now = board.chosen();
                if (!closed && now != null && now.key().equals(task.key())) {
                    chain.show(now, answer, chainActions(now));
                }
            });
        });
    }

    private AnatomyChain.Actions chainActions(Task task) {
        boolean act = canAct(task);
        boolean cronLine = task.kind() == Task.Kind.CRON && act && !task.cron().off();
        return new AnatomyChain.Actions(onEdit, this::preview, cronLine ? () -> showNewTask(task) : null,
                cronLine ? part -> repath(task, part) : null,
                service != null && service.rootPossible() && !rootOn() ? () -> withRoot(() -> {
                    forgetAnatomies();
                    refresh();
                }) : null);
    }

    /**
     * Sets how a file opens in Kubo's editor. Without it, as in a preview, the edit buttons are not there.
     */
    public void setEditor(Consumer<String> edit) {
        onEdit = edit;
        drawChosen();
    }

    /** Forgets what each task was found to be made of, after a change that may have moved it. */
    public void forgetAnatomies() {
        anatomies.clear();
        drawChosen();
    }

    /** The script of a line is not where the line says: pick where it is now, and see the line before saving. */
    private void repath(Task task, Anatomy.Part missing) {
        String path = missing.path();
        String start = path.contains("/") && path.lastIndexOf('/') > 0 ? path.substring(0, path.lastIndexOf('/')) : "/";
        pick(PathKind.PROGRAM, start, picked -> {
            String command = task.command().contains(path) ? task.command().replace(path, picked) : task.command();
            showNewTask(task, command);
        });
    }

    private void drawActions(Task task, boolean act) {
        if (!act) {
            actions.getChildren().add(muted(service == null ? "nothing to change in a preview"
                    : "this needs root, and this account cannot become root here"));
            return;
        }
        boolean off = task.state() == Task.State.OFF;
        if (!off) {
            Button run = action("run now", event -> confirmRun(task));
            run.getStyleClass().add("apps-lit");
            run.setDisable(task.cron() != null && task.cron().usesPercent());
            actions.getChildren().add(run);
        }
        actions.getChildren().add(action(off ? "turn on" : "turn off", event -> turn(task, off)));
        if (task.kind() == Task.Kind.CRON) {
            if (!off) {
                actions.getChildren().add(action("change", event -> showNewTask(task)));
            }
            Button delete = action("delete", event -> confirmDelete(task));
            delete.getStyleClass().add("port-danger");
            actions.getChildren().add(delete);
        } else {
            actions.getChildren().add(action("journal", event -> showOutput(false)));
        }
        if (task.cron() != null && task.cron().usesPercent()) {
            actions.getChildren().add(muted("it uses %, which cron turns into a line break: run by hand it "
                    + "would not do the same"));
        }
    }

    /** The period a run-parts line of /etc/crontab runs, or null for anything else. */
    private static String periodOf(Task task) {
        if (task.cron() == null || !task.command().contains("run-parts")) {
            return null;
        }
        for (String period : new String[]{"hourly", "daily", "weekly", "monthly"}) {
            if (task.command().contains("/etc/cron." + period)) {
                return period;
            }
        }
        return null;
    }

    // Output

    private void showOutput(boolean output) {
        showingOutput = output;
        showingPreview = false;
        paintTabs();
        hide(peek);
        show(linesSource);
        show(linesScroll);
        linesScroll.setPrefViewportHeight(110);
        taskTile.maxHeightProperty().unbind();
        taskTile.setMaxHeight(Region.USE_COMPUTED_SIZE);
        fillOutput();
    }

    /** The preview tab, on what was last looked at. */
    private void showPreview() {
        showingPreview = true;
        paintTabs();
        hide(linesSource);
        hide(linesPulse);
        hide(linesScroll);
        show(peek);
        // A look needs room: the task gives up half of the column while it is shown.
        taskTile.maxHeightProperty().bind(right.heightProperty().multiply(0.45));
    }

    /** Looks at one piece of the task in the preview tab. */
    private void preview(String path, boolean folder) {
        showPreview();
        peek.show(path, folder);
    }

    private void paintTabs() {
        historyTab.getStyleClass().remove("tab-on");
        outputTab.getStyleClass().remove("tab-on");
        previewTab.getStyleClass().remove("tab-on");
        (showingPreview ? previewTab : showingOutput ? outputTab : historyTab).getStyleClass().add("tab-on");
    }

    // The timeline

    /** The lanes, or every run on one line in the order they happen. */
    private void showTimeline(boolean shown) {
        timelineShown = shown;
        timelineButton.getStyleClass().remove("tab-on");
        if (shown) {
            timelineButton.getStyleClass().add("tab-on");
            Task picked = board.chosen();
            timeline.show(report, tasks, board.span(), picked == null ? null : picked.key());
            boardScroll.setContent(timeline);
            boardTile.setTag("in the order they happen");
            Platform.runLater(() -> {
                double room = timeline.getHeight() - boardScroll.getViewportBounds().getHeight();
                if (room > 0) {
                    boardScroll.setVvalue(Math.max(0, Math.min(1, (timeline.nowY() - 160) / room)));
                }
            });
        } else {
            boardScroll.setContent(board);
            boardTile.setTag("");
        }
    }

    private void fillOutput() {
        lines.getChildren().clear();
        Task task = board.chosen();
        if (task == null) {
            linesSource.setText("");
            lines.getChildren().add(muted("no task picked"));
            return;
        }
        if (showingOutput) {
            linesSource.setText("what the last run by hand printed");
            if (lastOutput == null || !task.key().equals(lastOutputKey)) {
                lines.getChildren().add(muted("run now shows here what it printed"));
                return;
            }
            fillText(lastOutput);
            return;
        }
        if (task.kind() == Task.Kind.TIMER) {
            readJournal(task.timer());
            return;
        }
        linesSource.setText(report.logFrom() == null ? "cron's log" : "cron's log since " + stamp(report.logFrom()));
        List<Instant> all = new ArrayList<>(task.ran());
        all.addAll(task.missed());
        all.sort(null);
        if (all.isEmpty()) {
            lines.getChildren().add(muted(report.logClosed() ? "the log is closed to this account"
                    : report.logFrom() == null ? "no log of cron's runs on this server" : "no run in the log"));
            return;
        }
        for (Instant at : all) {
            boolean missed = task.missed().contains(at);
            lines.getChildren().add(line(stamp(at) + "   " + (missed ? "should have run, not in the log" : "ran"),
                    missed ? "journal-error" : "journal-command"));
        }
        Platform.runLater(() -> linesScroll.setVvalue(1));
    }

    private void readJournal(TimerTask timer) {
        if (service == null || worker.isShutdown() || timer.unit().isEmpty()) {
            linesSource.setText(timer.unit());
            lines.getChildren().add(muted(service == null ? "the journal is read from the server" : "no service"));
            return;
        }
        linesSource.setText("journalctl -u " + timer.unit());
        linesPulse.setText("reading its journal");
        linesPulse.setRunning(true);
        show(linesPulse);
        String key = timer.key();
        worker.execute(() -> {
            String text;
            try {
                text = service.journal(timer.unit(), 200).output();
            } catch (RuntimeException e) {
                text = "!" + reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                linesPulse.setRunning(false);
                hide(linesPulse);
                Task now = board.chosen();
                if (now != null && now.key().equals(key) && !showingOutput) {
                    fillText(read);
                }
            });
        });
    }

    /** Only for the previews. */
    void journalForPreview(String text) {
        Task task = board.chosen();
        linesSource.setText(task == null || task.timer() == null ? "" : "journalctl -u " + task.timer().unit());
        fillText(text);
    }

    private void fillText(String text) {
        lines.getChildren().clear();
        if (text.startsWith("!")) {
            lines.getChildren().add(line(text.substring(1), "journal-error"));
            return;
        }
        if (text.isBlank() || text.strip().equals("-- No entries --")) {
            lines.getChildren().add(muted("nothing written"));
            return;
        }
        boolean closedLog = text.contains("not seeing messages from other users");
        for (String row : text.split("\\R")) {
            String trimmed = row.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("Hint:") || row.startsWith("      ")
                    || trimmed.equals("-- No entries --")) {
                continue;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            lines.getChildren().add(line(row, lower.contains("error") || lower.contains("fail")
                    ? "journal-error" : lower.contains("warn") ? "journal-warning" : "journal-command"));
        }
        if (closedLog) {
            lines.getChildren().add(0, line("the journal of system services is closed to this account: turn on root",
                    "fetch-note"));
        }
        Platform.runLater(() -> linesScroll.setVvalue(1));
    }

    // Acting

    private void confirmRun(Task task) {
        String as = task.user().isEmpty() ? "root" : task.user();
        showOverlay(new ConfirmCard("run " + task.title() + " now?", "it runs once, as " + as
                + ", outside its schedule. what it prints shows under output.", null, "run it", false, done -> {
                    done.accept(null);
                    hideOverlay();
                    runNow(task);
                }, this::hideOverlay));
    }

    private void runNow(Task task) {
        act("running " + task.title(), () -> task.kind() == Task.Kind.TIMER ? service.runTimer(task.timer())
                : service.runCron(task.cron(), report.login()), needsRoot(task), entry -> {
            String printed = (entry.output() + (entry.error().isBlank() ? "" : "\n" + entry.error())).strip();
            lastOutput = printed.isEmpty() ? (entry.success() ? "it printed nothing and ended well"
                    : "it printed nothing, and ended with " + entry.exitCode()) : printed;
            lastOutputKey = task.key();
            showOutput(true);
            return entry.success() ? task.title() + " ran" : task.title() + " ended with " + entry.exitCode();
        });
    }

    private void turn(Task task, boolean on) {
        if (task.kind() == Task.Kind.TIMER) {
            act((on ? "turning on " : "turning off ") + task.title(), () -> service.switchTimer(task.timer(), on),
                    true, entry -> task.title() + (on ? " is on, now and after a reboot" : " is off, now and after a reboot"));
            return;
        }
        CronJob job = task.cron();
        String text = TaskCommands.withLine(job.source().text(), job.line(),
                on ? TaskCommands.Change.ON : TaskCommands.Change.OFF);
        act((on ? "turning on " : "turning off ") + task.title(), () -> service.write(job.source(), text,
                report.login()), needsRoot(task), entry -> task.title() + (on ? " runs again" : " is off: the line is kept"));
    }

    private void confirmDelete(Task task) {
        CronJob job = task.cron();
        String expected = task.title().replaceAll("\\s+", "-");
        showOverlay(new ConfirmCard("delete " + task.title() + "?", "its line goes from "
                + job.source().describe() + ". turn off keeps it instead, if it may be wanted again.", expected,
                "delete it", true, done -> {
                    String text = TaskCommands.withLine(job.source().text(), job.line(), TaskCommands.Change.DELETE);
                    act("deleting " + task.title(), () -> service.write(job.source(), text, report.login()),
                            needsRoot(task), entry -> task.title() + " deleted");
                    done.accept(null);
                    hideOverlay();
                }, this::hideOverlay));
    }

    /** The card for a new line, or for changing the one picked. */
    private void showNewTask(Task editing) {
        showNewTask(editing, null);
    }

    /**
     * @param command the command to show in place of the task's own, or null
     */
    private void showNewTask(Task editing, String command) {
        List<String> users = new ArrayList<>();
        users.add(report.login().isEmpty() ? "you" : report.login());
        if (service != null && service.rootPossible() && !report.login().equals("root")) {
            users.add("root");
        }
        NewTaskCard.Draft draft = editing == null ? null : new NewTaskCard.Draft(editing.title(), editing.schedule(),
                command == null ? editing.command() : command, editing.user());
        NewTaskCard[] card = new NewTaskCard[1];
        card[0] = new NewTaskCard(draft, users, report.now(), report.offset(),
                service == null ? null : this::pick, this::hideOverlay, made -> save(editing, made, card[0]));
        showOverlay(card[0]);
    }

    private void save(Task editing, NewTaskCard.Draft made, NewTaskCard card) {
        String line = TaskCommands.line(made.schedule(), made.command());
        CronSource source;
        String text;
        if (editing != null) {
            CronJob job = editing.cron();
            source = job.source();
            String written = source.kind() == CronSource.Kind.FILE
                    ? made.schedule() + " " + job.user() + " " + made.command() : line;
            text = TaskCommands.withReplaced(source.text(), job.line(), made.title(), written);
        } else {
            source = report.source(CronSource.Kind.USER, made.user());
            if (source == null) {
                source = new CronSource(CronSource.Kind.USER, made.user(), "");
            }
            text = TaskCommands.withAdded(source.text(), made.title(), line);
        }
        CronSource target = source;
        boolean root = !made.user().equals(report.login()) || editing != null && needsRoot(editing);
        if (root && service != null && service.needsPassword() && rootSession != null) {
            withRoot(() -> save(editing, made, card));
            return;
        }
        String name = made.title().isEmpty() ? Task.nameOf(made.command()) : made.title();
        working(editing == null ? "writing " + name : "changing " + name);
        worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = service.write(target, text, report.login());
                trouble = entry.success() ? null : problem(entry);
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                resting();
                if (outcome != null) {
                    card.failed(outcome);
                    return;
                }
                hideOverlay();
                say(true, name + (editing == null ? " added to the crontab of " + made.user() : " changed"));
                refresh();
            });
        });
    }

    /** Opens the server's folders over the card, to walk to a program rather than type it. */
    private void pick(PathKind kind, String start, Consumer<String> chosen) {
        PathPicker picker = new PathPicker("what it runs", kind, (path, done) -> {
            if (worker.isShutdown()) {
                return;
            }
            worker.execute(() -> {
                DirectoryListing listing;
                try {
                    listing = service.list(path);
                } catch (RuntimeException e) {
                    listing = DirectoryListing.failed(path, reason(e));
                }
                DirectoryListing read = listing;
                Platform.runLater(() -> done.accept(read));
            });
        }, start, picked -> {
            hideTopOverlay();
            chosen.accept(picked);
        }, this::hideTopOverlay);
        showOverlayOnTop(picker);
    }

    /**
     * Sends one change, asking for the sudo password first when it needs root and root is not on yet. The
     * answer is said in a line, and the screen reads again.
     */
    private void act(String what, Supplier<CommandEntry> send, boolean root,
                     java.util.function.Function<CommandEntry, String> done) {
        if (service == null || closed) {
            return;
        }
        Runnable go = () -> {
            working(what);
            worker.execute(() -> {
                CommandEntry entry = null;
                String trouble;
                try {
                    entry = send.get();
                    trouble = null;
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                CommandEntry result = entry;
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    if (outcome != null) {
                        say(false, outcome);
                    } else {
                        // A run by hand that ended badly says so in its own words; any other change that failed
                        // says what the server answered.
                        String said = done.apply(result);
                        boolean run = what.startsWith("running");
                        say(result.success(), result.success() || run ? said : problem(result));
                    }
                    anatomies.clear();
                    refresh();
                });
            });
        };
        if (root) {
            withRoot(go);
        } else {
            go.run();
        }
    }

    private void withRoot(Runnable action) {
        if (service == null) {
            return;
        }
        if (!service.rootPossible()) {
            say(false, "this needs root, and this account cannot become root on this server");
            return;
        }
        if (service.needsPassword() && rootSession != null) {
            showOverlayOnTop(new SudoPrompt(rootSession.privilege(), verification(), () -> {
                rootSession.refresh();
                hideTopOverlay();
                action.run();
            }, this::hideTopOverlay));
            return;
        }
        action.run();
    }

    private BiConsumer<Privilege.Command, Consumer<Boolean>> verification() {
        return (command, done) -> {
            if (service == null || worker.isShutdown()) {
                done.accept(false);
                return;
            }
            worker.execute(() -> {
                CommandEntry entry = service.verify(command);
                Platform.runLater(() -> done.accept(entry.success()));
            });
        };
    }

    // The menu

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private void showMenu(Task task, double[] at) {
        hideMenu();
        List<MenuItem> items = new ArrayList<>();
        boolean act = canAct(task);
        boolean off = task.state() == Task.State.OFF;
        if (act && !off) {
            MenuItem run = item("run now…", () -> confirmRun(task));
            run.setDisable(task.cron() != null && task.cron().usesPercent());
            items.add(run);
        }
        if (act) {
            items.add(item(off ? "turn on" : "turn off", () -> turn(task, off)));
        }
        items.add(new SeparatorMenuItem());
        items.add(item(task.kind() == Task.Kind.TIMER ? "its journal" : "its runs", () -> showOutput(false)));
        if (task.kind() == Task.Kind.CRON && act) {
            if (!off) {
                items.add(item("change…", () -> showNewTask(task)));
            }
            items.add(new SeparatorMenuItem());
            MenuItem delete = item("delete…", () -> confirmDelete(task));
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
        item.setOnAction(event -> {
            if (item.getParentPopup() != null) {
                item.getParentPopup().hide();
            }
            action.run();
        });
        return item;
    }

    // Small pieces

    private void working(String what) {
        working.setText(what);
        working.setRunning(true);
        show(working);
        hide(status);
    }

    private void resting() {
        working.setRunning(false);
        hide(working);
    }

    private void say(boolean good, String text) {
        status.getStyleClass().setAll("label", good ? "card-success" : "card-problem");
        status.setText(text);
        show(status);
    }

    private String stamp(Instant at) {
        return LocalDateTime.ofInstant(at, report.offset()).format(WHEN).toLowerCase(Locale.ROOT);
    }

    private void showOverlay(Region card) {
        hideOverlay();
        hideMenu();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        hideTopOverlay();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    private void showOverlayOnTop(Region card) {
        hideTopOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        topOverlay = new StackPane(scrim, card);
        topOverlay.setMinSize(0, 0);
        getChildren().add(topOverlay);
    }

    private void hideTopOverlay() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    private static Label key(String text) {
        Label name = new Label(text);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(62);
        return name;
    }

    private static HBox fact(String key, String value, String style) {
        return fact(key, value, style, null);
    }

    private static HBox fact(String key, String value, String style, Node trailing) {
        Label text = new Label(value);
        text.getStyleClass().add(style);
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, key(key), text);
        row.setAlignment(Pos.TOP_LEFT);
        if (trailing != null) {
            trailing.getStyleClass().add("apps-inline");
            row.getChildren().add(trailing);
        }
        return row;
    }

    static Button action(String text, EventHandler<ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (handler != null) {
            button.setOnAction(handler);
        }
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private static Label line(String text, String style) {
        Label row = new Label(text);
        row.getStyleClass().add(style);
        row.setMinWidth(0);
        row.setWrapText(true);
        row.setMinHeight(Region.USE_PREF_SIZE);
        return row;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        return scroll;
    }

    private static void show(Node node) {
        node.setVisible(true);
        node.setManaged(true);
    }

    private static void hide(Node node) {
        node.setVisible(false);
        node.setManaged(false);
    }

    private static String hex(Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }

    private static String problem(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text == null || text.isBlank() ? "it failed without saying why"
                : text.strip().lines().findFirst().orElse("it failed");
    }

    private static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    // Previews

    /** Only for the previews: a task picked as if clicked. */
    void pickForPreview(String key) {
        board.choose(key);
        drawChosen();
        showOutput(false);
    }

    TasksBoard board() {
        return board;
    }

    /** Only for the previews: what a task was found to be made of, as if read. */
    void anatomyForPreview(String key, Anatomy anatomy) {
        anatomies.put(key, anatomy);
        onEdit = path -> { };
        drawChosen();
    }

    void previewForPreview(String path, String text) {
        previewText = text;
        preview(path, false);
    }

    void timelineForPreview() {
        showTimeline(true);
    }

    TasksTimeline timeline() {
        return timeline;
    }

    void newTaskForPreview(String name, String path) {
        List<String> users = List.of(report.login(), "root");
        NewTaskCard card = new NewTaskCard(null, users, report.now(), report.offset(), null, this::hideOverlay,
                made -> { });
        card.fillForPreview(name, path);
        showOverlay(card);
    }

    void spanForPreview(TasksBoard.Span span) {
        span(span);
    }

    void outputForPreview(String key, String text) {
        lastOutput = text;
        lastOutputKey = key;
        showOutput(true);
    }
}
