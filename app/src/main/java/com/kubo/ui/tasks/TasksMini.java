package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskService;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LogList;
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
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The tasks screen as a card any other screen can put over itself: every task in the order of time, and the one that is
 * picked with what it does and how its runs went.
 *
 * <p>It is the short version on purpose. Writing a task, changing its hours, pausing one or reading what a run wrote are
 * in the full screen, which the card opens on the task that is picked.
 */
public final class TasksMini extends KuboCard {

    private static final System.Logger LOG = System.getLogger(TasksMini.class.getName());
    private static final double LIST = 300;
    /** Narrower than this, the list is over the picture and not beside it. */
    private static final double BESIDE = 800;
    /** The head of the card, its foot and what is left around it. */
    private static final double AROUND = 250;
    private static final double LINE = 30;
    /** The least a log is read in. */
    private static final double LINES = 70;
    private static final long AGE = 30_000_000_000L;
    /** While one of them runs, its end is looked for this often. */
    private static final long SOON = 4_000_000_000L;

    private final TaskService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-tasks-mini");
        thread.setDaemon(true);
        return thread;
    });
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline beat = new Timeline(new KeyFrame(Duration.millis(1_500), event -> beat()));
    private final Agenda agenda = new Agenda().brief();
    private final TaskPicture picture = new TaskPicture().brief();
    private final RunsStrip strip = new RunsStrip();
    private final HBox line = new HBox(16);
    /** What the run that is picked wrote, where there is room for it under the bars. */
    private final LogList log = new LogList(count -> { });
    private final VBox detail = new VBox(8, line, picture, strip, log);
    private final StackPane frame = new StackPane();
    private final ChangeListener<Number> fit = (observable, before, now) -> fit();
    private final Consumer<String> onOpenFull;

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private long readAt = System.nanoTime();
    private String chosen;
    /** Somebody picked the task on screen; until then it is the first there is to look at. */
    private boolean theirs;
    private Run picked;
    /** The run what is in {@link #log} is from. */
    private String logOf = "";
    /** The last reading of it got no answer: what was read before stays, and it is asked again at the next look. */
    private boolean logUnread;
    /** When the first reading got no answer: nothing is known yet, and it is asked again. */
    private long unreadAt;
    private boolean logReading;
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    /** Something was started while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    private boolean everRead;
    private boolean closed;
    /** What is being done, null when nothing is. */
    private String doing;
    private Boolean beside;

    /**
     * The card for this server, reading through its own connection.
     *
     * @param focus   the key or title of the task to open on, or null for the first there is to look at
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
        this.theirs = focus != null;
        this.onOpenFull = onOpenFull;
        setMark("cron");
        agenda.setOnSelect(task -> {
            theirs = true;
            chosen = task.key();
            picked = null;
            draw();
        });
        agenda.setMinSize(0, 0);
        picture.setMinSize(0, 0);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(LINE);
        detail.setMinSize(0, 0);
        HBox.setHgrow(detail, Priority.ALWAYS);
        frame.getChildren().setAll(service == null ? new Region() : Pulse.waiting(t("reading")));
        frame.setAlignment(Pos.TOP_LEFT);
        pin(frame);
        showBody(false);
        primary(t("full screen"), () -> onOpenFull.accept(chosenKey()));

        beat.setCycleCount(Timeline.INDEFINITE);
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
                beat.play();
            }
        });
    }

    /** The list beside the picture, or over it in a narrow window; as tall as what is in them, or as the window. */
    private void fit() {
        if (getScene() == null) {
            return;
        }
        double wide = Math.max(480, Math.min(980, getScene().getWidth() - 72));
        setPrefWidth(wide);
        setMaxWidth(wide);
        Task task = chosen();
        if (task == null) {
            double alone = everRead ? agenda.content(wide - 48) : 40;
            hold(frame, Math.min(alone, getScene().getHeight() - AROUND));
            return;
        }
        boolean side = wide >= BESIDE;
        double room = Math.max(200, getScene().getHeight() - AROUND);
        double inner = wide - 48;
        double drawn = picture.needed();
        double runs = RunsStrip.tall(task);
        double needed = LINE + 8 + drawn + 8 + runs;
        if (beside == null || beside != side) {
            beside = side;
            frame.getChildren().setAll(side ? new HBox(24, agenda, detail) : new VBox(12, agenda, detail));
        }
        double listed = agenda.content(LIST);
        // Over the picture, the list has at least four tasks in sight.
        double over = side ? 0 : Math.min(listed, Math.max(130, room - needed - 12));
        double tall = side ? Math.min(room, Math.max(needed, listed)) : Math.min(room, over + 12 + needed);
        agenda.setPrefWidth(side ? LIST : inner);
        agenda.setMinWidth(side ? LIST : 0);
        agenda.setPrefHeight(side ? tall : over);
        agenda.setMinHeight(side ? 0 : over);
        picture.setPrefHeight(drawn);
        hold(strip, runs);
        hold(frame, tall);
        double left = (side ? tall : tall - over - 12) - needed - 8;
        Parts.show(log, left >= LINES && log.size() > 0);
        VBox.setVgrow(log, Priority.ALWAYS);
        // The runs stay right under the picture: it only gives way when the window is too low for both.
        VBox.setVgrow(picture, left >= 0 ? Priority.NEVER : Priority.ALWAYS);
        picture.setMinHeight(left >= 0 ? drawn : 0);
    }

    private static void hold(Region region, double tall) {
        region.setMinHeight(tall);
        region.setPrefHeight(tall);
        region.setMaxHeight(tall);
    }

    private void shutdown() {
        closed = true;
        beat.stop();
        worker.shutdownNow();
    }

    private String chosenKey() {
        Task task = chosen();
        return task == null ? null : task.key();
    }

    private Task chosen() {
        for (Task task : tasks) {
            if (task.key().equals(chosen) || task.title().equals(chosen)) {
                return task;
            }
        }
        return null;
    }

    // Reading

    private Instant now() {
        return service == null ? report.now() : report.now().plusNanos(System.nanoTime() - readAt);
    }

    private void beat() {
        if (!com.kubo.ui.Attentive.inFront(this)) {
            return;
        }
        if (!everRead) {
            if (unreadAt != 0 && pace.rested() && System.nanoTime() - unreadAt > AGE) {
                refresh();
            }
            return;
        }
        agenda.tick();
        picture.tick();
        strip.tick();
        long age = System.nanoTime() - readAt;
        if (pace.rested() && (age > AGE || age > SOON && tasks.stream().anyMatch(task -> task.state() == Task.State.RUNNING))) {
            refresh();
        }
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
                Platform.runLater(() -> {
                    reading = false;
                    pace.ends();
                    unreadAt = System.nanoTime();
                    if (!closed) {
                        say(Tone.PROBLEM, TasksScope.reason(e));
                        com.kubo.ui.Missed.in(this, this::refresh);
                    }
                });
                return;
            }
            if (first) {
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
                    readingOld = false;
                    refresh();
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the card without a server. */
    void apply(TasksReport read) {
        boolean told = !report.found().read() && read.found().read();
        report = read;
        readAt = System.nanoTime();
        everRead = true;
        tasks = Task.of(read);
        Task task = chosen();
        if (task == null || told && !theirs) {
            task = Agenda.first(read, tasks);
        }
        chosen = task == null ? null : task.key();
        draw();
    }

    // Drawing

    private void draw() {
        agenda.show(report, tasks, this::now);
        Task task = chosen();
        if (task == null) {
            beside = null;
            frame.getChildren().setAll(agenda);
            fit();
            return;
        }
        agenda.choose(task.key());
        if (picked == null || task.runs().stream().noneMatch(run -> RunsStrip.same(run, picked))) {
            Run last = task.last();
            picked = last != null || task.runs().isEmpty() ? last : task.runs().get(task.runs().size() - 1);
        }
        picture.show(report, task, this::now, null);
        strip.show(report, task, this::now, picked, new RunsStrip.Hands() {
            @Override
            public void pick(Run run) {
                picked = run;
                draw();
            }

            @Override
            public Runnable enlarge() {
                return null;
            }

            @Override
            public Runnable root() {
                return null;
            }
        });
        drawLine(task);
        fit();
        readLog(task);
    }

    /** What the picked run wrote; again while it runs. */
    private void readLog(Task task) {
        Run run = picked;
        String of = run == null ? task.key() : task.key() + "|" + run.at() + "|" + run.result();
        boolean goes = run != null && run.result() == Run.Result.RUNNING;
        if (logReading || of.equals(logOf) && !goes && !logUnread) {
            return;
        }
        if (!of.equals(logOf)) {
            logOf = of;
            log.show("", List.of());
            fit();
        }
        if (service == null || closed || worker.isShutdown() || !TaskService.readable(task, run)) {
            return;
        }
        logReading = true;
        worker.execute(() -> {
            List<JournalEntry> read = null;
            try {
                read = service.written(task, run, 100).lines();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading what a task wrote failed", e);
            }
            List<JournalEntry> answer = read;
            Platform.runLater(() -> {
                logReading = false;
                if (closed) {
                    return;
                }
                logUnread = answer == null;
                if (of.equals(logOf) && !logUnread) {
                    log.show(TaskWords.writer(answer), answer);
                    fit();
                } else if (!of.equals(logOf) && chosen() != null) {
                    readLog(chosen());
                }
            });
        });
    }

    /** Only for the previews. */
    void writtenForPreview(String text) {
        List<JournalEntry> read = JournalEntry.lines(text);
        log.show(TaskWords.writer(read), read);
        fit();
    }

    /** When it runs, and beside it what can be done from here. */
    private void drawLine(Task task) {
        Label when = new Label(TaskWords.when(task, report) + (task.next() == null || task.off() || task.state() == Task.State.NEVER ? ""
                : "  ·  " + TaskWords.in(java.time.Duration.between(now(), task.next()))));
        when.getStyleClass().add("home-muted");
        when.setMinWidth(40);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        line.getChildren().setAll(when, gap);
        if (doing != null) {
            line.getChildren().add(Pulse.waiting(doing));
            return;
        }
        boolean runs = task.state() == Task.State.RUNNING;
        Button act = TasksScope.action(runs ? t("stop") : t("run now"), event -> act(task, runs));
        if (!runs) {
            act.getStyleClass().add("apps-lit");
        }
        act.setDisable(service == null || closed);
        ActionPreview.on(act, () -> TasksScope.scene(task, runs ? ActionPreview.Verb.STOP : ActionPreview.Verb.RUN_ONCE, now(),
                report));
        line.getChildren().add(act);
    }

    // Acting

    /** Starts it or stops it, and says how it went once the server answered. */
    private void act(Task task, boolean stop) {
        if (service == null || closed || doing != null) {
            return;
        }
        boolean own = task.kind() == Task.Kind.CRON && task.cron().source().kind() == CronSource.Kind.USER
                && task.cron().user().equals(report.login());
        if (!own && !service.rootOn()) {
            say(Tone.PROBLEM, t("needs root"));
            return;
        }
        doing = (stop ? t("stop") : t("run now")) + "  ·  " + task.title();
        say(Tone.NOTE, "");
        picked = null;
        draw();
        worker.execute(() -> {
            String trouble = null;
            try {
                if (stop) {
                    CommandEntry entry = service.stop(task, false);
                    trouble = entry == null || entry.success() ? null : entry.exitCode() == 3
                            ? t("{0} does not stop", task.title()) : TasksScope.problem(entry);
                } else if (task.kind() == Task.Kind.CRON && !report.host().keeps()) {
                    int code = service.runHere(task, report, said -> { }).code();
                    trouble = code == 0 ? null : TaskWords.ended("", code);
                } else {
                    service.start(task, report);
                }
            } catch (RuntimeException e) {
                trouble = TasksScope.reason(e);
            }
            String said = trouble;
            Platform.runLater(() -> {
                doing = null;
                if (closed) {
                    return;
                }
                if (said != null) {
                    say(Tone.PROBLEM, said);
                }
                draw();
                readingOld = reading;
                refresh();
            });
        });
    }
}
