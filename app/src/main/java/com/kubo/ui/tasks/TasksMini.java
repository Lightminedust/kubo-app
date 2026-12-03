package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskService;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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
 * The tasks screen as a card any other screen can put over itself: the day drawn, a lane per cron line and timer,
 * and under it the one picked, with what it runs and "run now".
 *
 * <p>It is the short version on purpose. Writing a new task, changing when one runs, turning one off or reading
 * its journal are in the full screen, which the card opens on the task that is picked.
 */
public final class TasksMini extends KuboCard {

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
    private final TasksDay day = new TasksDay();
    private final VBox detail = new VBox(10);
    private final ChangeListener<Number> fit = (observable, before, now) -> fit();
    private final Consumer<String> onOpenFull;

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private String chosen;
    private boolean reading;
    private boolean everRead;
    private boolean closed;
    /** True while something is being run: the line at the bottom says so until it answers. */
    private boolean busy;
    private boolean answered;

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
        super(Glyph.Kind.CLOCK, CYAN, t("tasks"), "", onClose);
        this.service = service;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        setMark("cron");
        setPrefWidth(860);
        day.setOnPick(key -> {
            chosen = key;
            draw();
        });
        pin(day);
        Parts.show(day, false);
        Pulse first = new Pulse();
        first.setText(t("reading"));
        first.setRunning(service != null);
        detail.getChildren().add(first);
        add(detail);
        primary(t("full screen"), () -> onOpenFull.accept(chosen()));

        poll.setCycleCount(Timeline.INDEFINITE);
        // It reads while it is on a screen, and stops the moment it is taken off.
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) {
                before.widthProperty().removeListener(fit);
                before.heightProperty().removeListener(fit);
            }
            if (now == null) {
                shutdown();
                return;
            }
            now.widthProperty().addListener(fit);
            now.heightProperty().addListener(fit);
            fit();
            if (service != null && !closed) {
                refresh();
                poll.play();
            }
        });
    }

    /** As much of the day as the window shows, the picked task under it. */
    private void fit() {
        if (getScene() == null) {
            return;
        }
        double wide = Math.max(480, Math.min(960, getScene().getWidth() - 72));
        setPrefWidth(wide);
        setMaxWidth(wide);
        double tall = Math.max(120, Math.min(day.content(), getScene().getHeight() - 400));
        day.setMinHeight(tall);
        day.setPrefHeight(tall);
        day.setMaxHeight(tall);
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
                        List.of(), null, false, List.of(), List.of(e.getMessage() == null ? t("the reading failed")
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
        draw();
        if (answered) {
            // The answer stays until the next reading.
            answered = false;
        } else if (!busy) {
            long failed = tasks.stream().filter(task -> task.state() == Task.State.FAILED).count();
            long missed = tasks.stream().filter(task -> task.state() == Task.State.MISSED).count();
            say(Tone.NOTE, (tasks.size() == 1 ? t("1 task") : t("{0} tasks", tasks.size()))
                    + (failed > 0 ? "  ·  " + (failed == 1 ? t("1 failed") : t("{0} failed", failed)) : "")
                    + (missed > 0 ? "  ·  " + (missed == 1 ? t("1 not seen running")
                    : t("{0} not seen running", missed)) : ""));
        }
    }

    /** Only for the previews. */
    void freezeForPreview() {
        day.freeze(2.4);
    }

    private void draw() {
        detail.getChildren().clear();
        Parts.show(day, !tasks.isEmpty());
        if (!everRead) {
            return;
        }
        if (tasks.isEmpty()) {
            detail.getChildren().add(line(!report.notes().isEmpty() ? report.notes().get(0) : t("nothing scheduled")));
            return;
        }
        day.show(report, tasks, chosen);
        fit();
        Task task = task();
        if (task == null) {
            return;
        }
        detail.getChildren().add(Parts.head(TasksBoard.colour(task.state()), task.title(),
                TaskWords.state(task.state())));
        if (!task.command().isEmpty()) {
            Label runs = new Label(task.command());
            runs.getStyleClass().add("journal-command");
            runs.setWrapText(true);
            runs.setMinWidth(0);
            runs.setMinHeight(Region.USE_PREF_SIZE);
            runs.setMnemonicParsing(false);
            detail.getChildren().add(runs);
        }
        detail.getChildren().add(actions(task));
    }

    private HBox actions(Task task) {
        HBox actions = new HBox(16);
        actions.setAlignment(Pos.CENTER_LEFT);
        boolean runs = task.state() != Task.State.OFF
                && (task.kind() == Task.Kind.TIMER || task.cron().parsedSchedule() != null);
        if (runs) {
            Button now = TasksScope.action(t("run now"), event -> runNow(task));
            now.getStyleClass().add("apps-lit");
            now.setDisable(busy);
            ActionPreview.on(now, () -> ActionPreview.Scene.of(ActionPreview.Verb.START, task.title(),
                    Glyph.Kind.CLOCK).running(false));
            actions.getChildren().add(now);
        }
        actions.getChildren().add(TasksScope.action(task.state() == Task.State.FAILED ? t("why it failed")
                : task.state() == Task.State.MISSED ? t("its runs") : t("detail"),
                event -> onOpenFull.accept(task.key())));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label as = new Label(t("as {0}", task.user().isEmpty() ? "root" : task.user()));
        as.getStyleClass().add("home-muted");
        as.setMinWidth(Region.USE_PREF_SIZE);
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
            say(Tone.PROBLEM, t("needs root"));
            return;
        }
        busy = true;
        draw();
        say(Tone.WORKING, t("running {0}", task.title()));
        worker.execute(() -> {
            String said;
            boolean good;
            try {
                CommandEntry entry = task.kind() == Task.Kind.TIMER ? service.runTimer(task.timer())
                        : service.runCron(task.cron(), report.login());
                good = entry.success();
                said = good ? t("{0} ran", task.title()) : t("{0} ended on code {1}", task.title(), entry.exitCode());
            } catch (RuntimeException e) {
                good = false;
                said = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            boolean outcome = good;
            String words = said;
            Platform.runLater(() -> {
                busy = false;
                draw();
                say(outcome ? Tone.DONE : Tone.PROBLEM, words);
                answered = true;
                refresh();
            });
        });
    }
}
