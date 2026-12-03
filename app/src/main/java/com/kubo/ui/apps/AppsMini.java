package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Manager;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.RootSession;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The apps screen as a card any other screen can put over itself: every application drawn from who can reach it to
 * its processes, and under it the one picked, with its buttons and what it wrote.
 *
 * <p>It is the short version on purpose. Starting a new application, changing how many workers one has or
 * deleting one are in the full screen, which the card opens on the application that is picked.
 *
 * <p>Opened with {@link #open}: one line from the network screen, the services screen, or anything else that
 * has a connection.
 */
public final class AppsMini extends KuboCard {

    private static final System.Logger LOG = System.getLogger(AppsMini.class.getName());
    private static final int LOG_LINES = 200;

    private final AppService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-apps-mini");
        thread.setDaemon(true);
        return thread;
    });
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
        if (com.kubo.ui.Attentive.inFront(this)) {
            refresh();
        }
    }));
    private final AppsMap map = new AppsMap();
    private final AppWaves life = new AppWaves();
    private final VBox detail = new VBox(10);
    private final ChangeListener<Number> fit = (observable, before, now) -> fit();
    private Button save;
    private final Consumer<String> onOpenFull;

    private AppsReport report = AppsReport.EMPTY;
    private String chosen;
    private boolean reading;
    private boolean everRead;
    private boolean closed;
    /** The log under the drawing: the application it is of and which one, or null. */
    private String logOf;
    private boolean logErrors;
    private LogList logLines;
    private boolean busy;
    /** Set when an answer is on the bottom line: it stays until the reading after it. */
    private boolean answered;

    /**
     * The card for this server, reading through its own connection.
     *
     * @param focus   the name of the application to open on, or null for the first
     * @param onClose puts the card away
     */
    public static AppsMini open(SshConnection connection, CommandService commands, RootSession root, String focus,
                                Runnable onClose) {
        AppService service = new AppService(connection, commands, root == null ? null : root.privilege());
        return new AppsMini(service, connection.target().username(), focus, key -> {
            onClose.run();
            AppsWindow.open(connection, commands, root, key);
        }, onClose);
    }

    /**
     * @param service    reads and acts, or null for a card filled by hand
     * @param onOpenFull opens the full screen on the application with this key, which may be null
     */
    AppsMini(AppService service, String account, String focus, Consumer<String> onOpenFull, Runnable onClose) {
        super(Glyph.Kind.PULSE, CYAN, t("apps"), "", onClose);
        this.service = service;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        setMark("pm2");
        setPrefWidth(820);
        map.setOnPick(key -> {
            chosen = key;
            if (logOf != null && !key.equals(logOf)) {
                closeLog();
            }
            draw();
        });
        pin(map);
        Parts.show(map, false);
        Pulse first = new Pulse();
        first.setText(t("reading"));
        first.setRunning(service != null);
        detail.getChildren().add(first);
        add(detail);
        primary(t("full screen"), () -> onOpenFull.accept(chosenKey()));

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

    /** As many applications as the window shows, the picked one under them. */
    private void fit() {
        if (getScene() == null) {
            return;
        }
        double wide = Math.max(480, Math.min(900, getScene().getWidth() - 72));
        setPrefWidth(wide);
        setMaxWidth(wide);
        double room = getScene().getHeight() - 566;
        double tall = Math.max(98, Math.min(map.content(), room));
        map.setMinHeight(tall);
        map.setPrefHeight(tall);
        map.setMaxHeight(tall);
        if (logLines != null) {
            logLines.setPrefHeight(Math.max(120, Math.min(280, getScene().getHeight() - tall - 300)));
        }
    }

    private void shutdown() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
    }

    private String chosenKey() {
        App app = chosen();
        return app == null ? null : app.key();
    }

    private App chosen() {
        for (App app : report.apps()) {
            if (app.key().equals(chosen) || app.name().equals(chosen)) {
                return app;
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
            AppsReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the apps failed", e);
                read = new AppsReport(false, false, List.of(), 0, 0, 0, "", List.of(AppsScope.reason(e)));
            }
            AppsReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the card without a server. */
    void apply(AppsReport read) {
        report = read;
        life.reading(read);
        everRead = true;
        App picked = chosen();
        chosen = picked != null ? picked.key() : read.apps().isEmpty() ? null : read.apps().get(0).key();
        draw();
        drawFoot();
    }

    private void draw() {
        Parts.show(map, !report.apps().isEmpty());
        if (!everRead) {
            return;
        }
        if (report.apps().isEmpty()) {
            String words = !report.notes().isEmpty() ? report.notes().get(0)
                    : !report.pm2() && !report.supervisor() ? t("no pm2 or supervisor") : t("nothing running");
            detail.getChildren().setAll(line(words));
            return;
        }
        map.show(report.apps(), chosen);
        fit();
        App app = chosen();
        if (app == null) {
            detail.getChildren().clear();
            return;
        }
        HBox head = Parts.head(AppsBoard.stateColour(app.state()), app.name(), AppsBoard.stateWords(app));
        head.setPadding(javafx.geometry.Insets.EMPTY);
        detail.getChildren().setAll(head);
        if (logLines == null) {
            // The log takes the drawing's place while it is open.
            life.show(report, app, service == null ? null : hands(app));
            detail.getChildren().add(life);
        }
        detail.getChildren().add(actions(app));
        if (logLines != null) {
            detail.getChildren().add(logLines);
        }
    }

    /** What the drawing changes here; the number of processes and the code are in the full screen. */
    private AppWaves.Hands hands(App app) {
        return new AppWaves.Hands() {
            @Override
            public void saveList() {
                act(t("save the list"), null, () -> service.save());
            }

            @Override
            public void boot() {
                onOpenFull.accept(app.key());
            }

            @Override
            public void resetRestarts() {
                act(t("back to 0"), app, () -> service.reset(app.name()));
            }

            @Override
            public void workers() {
                onOpenFull.accept(app.key());
            }
        };
    }

    private HBox actions(App app) {
        boolean running = app.online() > 0;
        HBox actions = new HBox(16);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (app.manager() == Manager.PM2) {
            boolean named = AppCommands.validName(app.name());
            actions.getChildren().add(verb(t("restart"), app, ActionPreview.Verb.RESTART, () -> act(t("restart"), app,
                    () -> service.pm2(AppCommands.Pm2Verb.RESTART, app.name()))));
            if (app.cluster() && running) {
                actions.getChildren().add(verb(t("reload"), app, ActionPreview.Verb.ROLL, () -> act(t("reload"), app,
                        () -> service.pm2(AppCommands.Pm2Verb.RELOAD, app.name()))));
            }
            actions.getChildren().add(running
                    ? verb(t("stop"), app, ActionPreview.Verb.STOP, () -> act(t("stop"), app,
                            () -> service.pm2(AppCommands.Pm2Verb.STOP, app.name())))
                    : verb(t("start"), app, ActionPreview.Verb.START, () -> act(t("start"), app,
                            () -> service.pm2(AppCommands.Pm2Verb.START, app.name()))));
            if (!named) {
                actions.getChildren().forEach(node -> node.setDisable(true));
            }
        } else {
            actions.getChildren().add(verb(t("restart"), app, ActionPreview.Verb.RESTART,
                    () -> supervise(app, AppCommands.SupervisorVerb.RESTART, t("restart"))));
            actions.getChildren().add(running
                    ? verb(t("stop"), app, ActionPreview.Verb.STOP,
                            () -> supervise(app, AppCommands.SupervisorVerb.STOP, t("stop")))
                    : verb(t("start"), app, ActionPreview.Verb.START,
                            () -> supervise(app, AppCommands.SupervisorVerb.START, t("start"))));
        }
        actions.getChildren().addAll(log(app, false), log(app, true));
        return actions;
    }

    private Button verb(String words, App app, ActionPreview.Verb verb, Runnable action) {
        Button button = AppsScope.previewed(AppsScope.action(words, event -> action.run()), app, verb);
        button.setDisable(busy);
        return button;
    }

    private Button log(App app, boolean errors) {
        Button button = AppsScope.action(errors ? t("errors") : t("output"), event -> showLog(app, errors));
        if (app.key().equals(logOf) && logErrors == errors) {
            button.getStyleClass().add("tab-on");
        }
        return button;
    }

    private void drawFoot() {
        if (answered) {
            answered = false;
        } else if (!busy) {
            say(Tone.NOTE, !report.pm2() ? "" : report.startsAtBoot() ? t("pm2 at boot") : t("pm2 not at boot"));
        }
        boolean unsaved = report.unsaved() > 0;
        if (unsaved && save == null) {
            save = secondary("", () -> act(t("save the list"), null, () -> service.save()));
            save.getStyleClass().add("apps-warn");
        } else if (!unsaved && save != null) {
            removeAction(save);
            save = null;
        }
        if (save != null) {
            save.setText((report.unsaved() == 1 ? t("1 not saved") : t("{0} not saved", report.unsaved())) + "  ·  "
                    + t("save the list"));
            save.setDisable(busy);
        }
    }

    // Acting

    private void supervise(App app, AppCommands.SupervisorVerb verb, String words) {
        if (service != null && service.needsPassword()) {
            say(Tone.PROBLEM, t("needs root"));
            return;
        }
        act(words, app, () -> service.supervisor(verb, app.name()));
    }

    private void act(String words, App app, Supplier<CommandEntry> send) {
        if (service == null || closed || busy) {
            return;
        }
        String what = app == null ? words : words + "  ·  " + app.name();
        busy = true;
        draw();
        say(Tone.WORKING, what);
        worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = send.get();
                trouble = entry.success() ? null : AppsScope.problem(entry);
            } catch (RuntimeException e) {
                trouble = AppsScope.reason(e);
            }
            String result = trouble;
            Platform.runLater(() -> {
                busy = false;
                draw();
                say(result == null ? Tone.DONE : Tone.PROBLEM, result == null ? what : result);
                answered = true;
                refresh();
            });
        });
    }

    // The log

    /** What it wrote, under its buttons; the same button again puts it away. */
    private void showLog(App app, boolean errors) {
        if (app.key().equals(logOf) && logErrors == errors) {
            closeLog();
            draw();
            return;
        }
        logOf = app.key();
        logErrors = errors;
        logLines = new LogList(count -> say(Tone.DONE, count == 1 ? t("1 line copied")
                : t("{0} lines copied", count)));
        logLines.setMinHeight(100);
        draw();
        if (service == null) {
            return;
        }
        say(Tone.WORKING, t("reading"));
        LogList filling = logLines;
        worker.execute(() -> {
            String text;
            try {
                text = service.log(app, errors, LOG_LINES);
            } catch (RuntimeException e) {
                text = "!" + AppsScope.reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                if (filling == logLines) {
                    fill(filling, app, read, errors);
                }
            });
        });
    }

    private void closeLog() {
        logOf = null;
        logLines = null;
    }

    private void fill(LogList lines, App app, String text, boolean errors) {
        boolean trouble = text.startsWith("!");
        List<JournalEntry> entries = trouble ? List.of() : JournalEntry.lines(text);
        lines.show(app.name(), entries);
        say(trouble ? Tone.PROBLEM : Tone.NOTE, trouble ? text.substring(1) : !entries.isEmpty() ? "" : errors
                ? t("no error") : t("nothing written"));
    }

    /** Only for the previews: a log already read. */
    void logForPreview(String key, String text, boolean errors) {
        chosen = key;
        App app = chosen();
        if (app != null) {
            showLog(app, errors);
            fill(logLines, app, text, errors);
        }
    }

    /** Only for the previews. */
    AppWaves life() {
        return life;
    }

    /** Only for the previews. */
    void freezeForPreview() {
        map.freeze(2.4);
        life.freeze(2.4);
    }
}
