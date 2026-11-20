package com.kubo.ui.tasks;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskService;
import com.kubo.ui.Pulse;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The tasks screen as a card any other screen can put over itself: every cron line and timer, one line each,
 * how it has been going and when it runs next, with "run now" on the one picked.
 *
 * <p>It is the short version on purpose. Writing a new task, changing when one runs, turning one off or reading
 * its journal are in the full screen, which the card opens on the task that is picked.
 */
public final class TasksMini extends VBox {

    private static final System.Logger LOG = System.getLogger(TasksMini.class.getName());

    private final TaskService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-tasks-mini");
        thread.setDaemon(true);
        return thread;
    });
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
        if (com.kubo.ui.Attentive.inFront(this)) {
            refresh();
        }
    }));
    private final VBox rows = new VBox(0);
    private final Pulse working = new Pulse();
    private final Label status = new Label();
    private final Label facts = new Label();
    private final Consumer<String> onOpenFull;

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private String chosen;
    private boolean reading;
    private boolean everRead;
    private boolean closed;

    /**
     * The card for this server, reading through its own connection.
     *
     * @param focus   the key or title of the task to open on, or null for the worst one
     * @param onClose puts the card away
     */
    public static TasksMini open(SshConnection connection, CommandService commands, RootSession root, String focus,
                                 Runnable onClose) {
        TaskService service = new TaskService(connection, commands, root == null ? null : root.privilege());
        return new TasksMini(service, focus, key -> {
            onClose.run();
            TasksWindow.open(connection, commands, root, key);
        }, onClose);
    }

    /**
     * @param service    reads and acts, or null for a card filled by hand
     * @param onOpenFull opens the full screen on the task with this key, which may be null
     */
    TasksMini(TaskService service, String focus, Consumer<String> onOpenFull, Runnable onClose) {
        this.service = service;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        getStyleClass().addAll("float-card", "redis-help");
        setSpacing(12);
        setPadding(new Insets(20, 24, 16, 24));
        setPrefWidth(620);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        Label title = new Label("tasks");
        title.getStyleClass().add("fetch-host");
        Label who = new Label("cron and timers");
        who.getStyleClass().add("home-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button full = TasksScope.action("full screen", event -> onOpenFull.accept(chosen()));
        full.getStyleClass().add("apps-lit");
        Button close = TasksScope.action("close", event -> onClose.run());
        HBox top = new HBox(14, title, who, spacer, full, close);
        top.setAlignment(Pos.BASELINE_LEFT);

        Pulse first = new Pulse();
        first.setText("reading the crontabs and the timers");
        first.setRunning(service != null);
        rows.getChildren().add(first);
        ScrollPane body = new ScrollPane(rows);
        body.setFitToWidth(true);
        body.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        body.getStyleClass().add("track-scroll");
        body.setMinHeight(120);
        body.setPrefHeight(360);
        body.setMaxHeight(440);

        working.setRunning(false);
        hide(working);
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        hide(status);
        facts.getStyleClass().add("home-muted");
        facts.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox.setHgrow(status, Priority.ALWAYS);
        HBox foot = new HBox(14, working, status, gap, facts);
        foot.setAlignment(Pos.CENTER_LEFT);
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);

        setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });
        getChildren().addAll(top, body, rule, foot);

        poll.setCycleCount(Timeline.INDEFINITE);
        // It reads while it is on a screen, and stops the moment it is taken off.
        sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                shutdown();
            } else if (service != null && !closed) {
                refresh();
                poll.play();
            }
        });
    }

    private void shutdown() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
    }

    private String chosen() {
        Task task = task();
        return task == null ? null : task.key();
    }

    private Task task() {
        for (Task task : tasks) {
            if (task.key().equals(chosen) || task.title().equals(chosen)) {
                return task;
            }
        }
        return null;
    }

    // Reading

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        worker.execute(() -> {
            TasksReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the tasks failed", e);
                read = new TasksReport(Instant.now(), java.time.ZoneOffset.UTC, "", List.of(), List.of(), List.of(),
                        List.of(), null, false, List.of(), List.of(e.getMessage() == null ? "the reading failed"
                        : e.getMessage()));
            }
            TasksReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the card without a server. */
    void apply(TasksReport read) {
        report = read;
        everRead = true;
        // Worst first: what failed or did not run is what the card is opened for.
        tasks = Task.of(read).stream().sorted((a, b) -> Integer.compare(a.state().ordinal(), b.state().ordinal()))
                .toList();
        Task picked = task();
        chosen = picked != null ? picked.key() : tasks.isEmpty() ? null : tasks.get(0).key();
        drawRows();
        long failed = tasks.stream().filter(task -> task.state() == Task.State.FAILED).count();
        long missed = tasks.stream().filter(task -> task.state() == Task.State.MISSED).count();
        facts.setText(tasks.size() + (tasks.size() == 1 ? " task" : " tasks")
                + (failed > 0 ? "  ·  " + failed + " failed" : "") + (missed > 0 ? "  ·  " + missed + " not seen running" : ""));
        facts.getStyleClass().setAll("label", failed > 0 ? "port-alert" : missed > 0 ? "fetch-note" : "home-muted");
    }

    private void drawRows() {
        rows.getChildren().clear();
        if (!everRead) {
            return;
        }
        if (tasks.isEmpty()) {
            Label empty = new Label(!report.notes().isEmpty() ? report.notes().get(0)
                    : "nothing runs on a schedule here. the full screen writes a new task");
            empty.getStyleClass().add("home-muted");
            empty.setWrapText(true);
            empty.setPadding(new Insets(18, 0, 18, 0));
            rows.getChildren().add(empty);
            return;
        }
        for (Task task : tasks) {
            rows.getChildren().add(row(task));
        }
    }

    /** One task: how it has been going, its name, when it runs, when it ran, when it runs next. */
    private VBox row(Task task) {
        boolean picked = task.key().equals(chosen);
        Region dot = new Region();
        dot.setMinSize(8, 8);
        dot.setMaxSize(8, 8);
        dot.setStyle("-fx-background-color: " + hex(TasksBoard.colour(task.state())) + "; -fx-background-radius: 4;");
        Label name = new Label(task.title());
        name.getStyleClass().add(picked ? "apps-mini-name-on" : "apps-mini-name");
        name.setMinWidth(160);
        name.setPrefWidth(160);
        Label when = new Label(task.when());
        when.getStyleClass().add("home-muted");
        when.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label state = new Label(stateWords(task));
        state.setMinWidth(Region.USE_PREF_SIZE);
        state.getStyleClass().add(switch (task.state()) {
            case FAILED -> "port-alert";
            case MISSED -> "fetch-note";
            case OK, RUNNING -> "journal-ok";
            default -> "port-what";
        });
        Label next = new Label(task.state() == Task.State.OFF ? "off" : task.next() == null ? ""
                : "in " + TasksBoard.left(java.time.Duration.between(report.now(), task.next())));
        next.getStyleClass().add("fetch-value");
        next.setMinWidth(78);
        next.setPrefWidth(78);
        next.setAlignment(Pos.CENTER_RIGHT);
        HBox line = new HBox(10, dot, name, when, gap, state, next);
        line.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(8, line);
        box.getStyleClass().add(picked ? "apps-mini-row-on" : "apps-mini-row");
        box.setPadding(new Insets(9, 10, 9, 10));
        box.setOnMouseClicked(event -> {
            chosen = task.key();
            drawRows();
        });
        if (picked) {
            box.setStyle("-fx-border-color: transparent transparent transparent "
                    + hex(TasksBoard.colour(task.state())) + "; -fx-border-width: 0 0 0 2;");
            if (!task.command().isEmpty()) {
                Label runs = new Label(task.command());
                runs.getStyleClass().add("port-quiet");
                runs.setWrapText(true);
                runs.setMinHeight(Region.USE_PREF_SIZE);
                runs.setPadding(new Insets(0, 0, 0, 18));
                box.getChildren().add(runs);
            }
            box.getChildren().add(actions(task));
        }
        return box;
    }

    private String stateWords(Task task) {
        return switch (task.state()) {
            case MISSED -> task.missed().size() + " missed";
            case OK -> task.last() == null ? "ran" : "ran " + TasksBoard.left(java.time.Duration.between(task.last(),
                    report.now())) + " ago";
            default -> TasksBoard.word(task.state());
        };
    }

    private HBox actions(Task task) {
        HBox actions = new HBox(16);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(0, 0, 0, 18));
        if (task.state() != Task.State.OFF && (task.kind() == Task.Kind.TIMER || task.cron().parsedSchedule() != null)) {
            actions.getChildren().add(TasksScope.action("run now", event -> runNow(task)));
        }
        String detail = task.state() == Task.State.FAILED ? "why it failed" : "more";
        Button more = TasksScope.action(detail, event -> onOpenFull.accept(task.key()));
        actions.getChildren().add(more);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label as = new Label("as " + (task.user().isEmpty() ? "root" : task.user()));
        as.getStyleClass().add("home-muted");
        actions.getChildren().addAll(gap, as);
        return actions;
    }

    /** True when running this task needs root: a timer, or anybody else's cron line. */
    private boolean needsRoot(Task task) {
        if (task.kind() == Task.Kind.TIMER) {
            return true;
        }
        return task.cron().source().kind() == CronSource.Kind.FILE || !task.cron().user().equals(report.login());
    }

    private void runNow(Task task) {
        if (service == null || closed) {
            return;
        }
        if (needsRoot(task) && !service.rootOn()) {
            say(false, service.rootPossible() ? "this one runs as root: turn root on first"
                    : "this one runs as root, and this account cannot become root here");
            return;
        }
        working.setText("running " + task.title());
        working.setRunning(true);
        show(working);
        hide(status);
        worker.execute(() -> {
            String said;
            boolean good;
            try {
                CommandEntry entry = task.kind() == Task.Kind.TIMER ? service.runTimer(task.timer())
                        : service.runCron(task.cron(), report.login());
                good = entry.success();
                said = good ? task.title() + " ran" : task.title() + " ended with " + entry.exitCode();
            } catch (RuntimeException e) {
                good = false;
                said = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            boolean outcome = good;
            String words = said;
            Platform.runLater(() -> {
                working.setRunning(false);
                hide(working);
                say(outcome, words);
                refresh();
            });
        });
    }

    private void say(boolean good, String text) {
        status.getStyleClass().setAll("label", good ? "card-success" : "card-problem");
        status.setText(text);
        show(status);
    }

    private static void show(javafx.scene.Node node) {
        node.setVisible(true);
        node.setManaged(true);
    }

    private static void hide(javafx.scene.Node node) {
        node.setVisible(false);
        node.setManaged(false);
    }

    private static String hex(javafx.scene.paint.Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }
}
