package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.RootSession;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.network.AppRoad;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The apps screen as a card any other screen can put over itself: every application in one line each, and the one that
 * is picked, drawn as it is there, with its buttons and what it wrote.
 *
 * <p>It is the short version on purpose. Starting a new application, changing how many processes one has or
 * deleting one are in the full screen, which the card opens on the application that is picked.
 *
 * <p>Opened with {@link #open}: one line from the network screen, the services screen, or anything else that
 * has a connection.
 */
public final class AppsMini extends KuboCard {

    private static final System.Logger LOG = System.getLogger(AppsMini.class.getName());
    private static final int LOG_LINES = 200;
    /** Narrower than this, the list is over the picture and not beside it. */
    private static final double BESIDE = 780;
    private static final double LIST = 280;
    /** What a log needs under the picture; where there is less, it takes its place. */
    private static final double LINES = 170;
    /** The head of the card, its foot and what is left around it. */
    private static final double AROUND = 250;

    private final AppService service;
    private final AppsScope.Roads roads;
    private final ExecutorService worker = alone("kubo-apps-mini");
    private final ExecutorService roadWorker = alone("kubo-apps-mini-road");
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
        if (com.kubo.ui.Attentive.inFront(this) && this.pace.rested()) {
            refresh();
        }
    }));
    private final AppsList list = new AppsList().brief();
    private final AppPicture picture = new AppPicture();
    private final ProcessHistory history = new ProcessHistory();
    private final HBox line = new HBox(16);
    private final VBox stage = new VBox(12);
    private final VBox detail = new VBox(8, line, stage);
    private final StackPane frame = new StackPane();
    private final ChangeListener<Number> fit = (observable, before, now) -> fit();
    private Button save;
    private final Consumer<String> onOpenFull;

    private AppsReport report = AppsReport.EMPTY;
    private Lives lives = Lives.NONE;
    private NetworkMap network;
    private Map<Integer, Color> ports = Map.of();
    private String chosen;
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    /** Something was done while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    private boolean roadReading;
    /** How many times in a row the way to the application was read in vain. */
    private int sought;
    private boolean everRead;
    private boolean closed;
    /** The log that is open: the application it is of and which one, or null. */
    private String logOf;
    private boolean logErrors;
    private LogList logLines;
    /** What is being done, null when nothing is. */
    private String doing;
    /** Set when an answer is on the bottom line: it stays until the reading after it. */
    private boolean answered;
    private Boolean beside;

    /**
     * The card for this server, reading through its own connection.
     *
     * @param focus   the name of the application to open on, or null for the first
     * @param network the network as the screen under the card has read it, or null to read it for the card
     * @param onClose puts the card away
     */
    public static AppsMini open(SshConnection connection, CommandService commands, RootSession root, String focus,
                                Supplier<NetworkMap> network, Runnable onClose) {
        AppService service = new AppService(connection, commands, root == null ? null : root.privilege());
        AppsScope.Roads roads = network != null ? new AppsScope.Roads() {
            @Override
            public NetworkMap read() {
                return network.get();
            }

            @Override
            public void forget() {
            }
        } : root == null ? null : AppsWindow.roads(connection, commands, root);
        return new AppsMini(service, roads, focus, key -> {
            onClose.run();
            AppsWindow.open(connection, commands, root, key);
        }, onClose);
    }

    /**
     * @param service    reads and acts, or null for a card filled by hand
     * @param roads      reads the network, or null to say nothing of who comes to them
     * @param onOpenFull opens the full screen on the application with this key, which may be null
     */
    AppsMini(AppService service, AppsScope.Roads roads, String focus, Consumer<String> onOpenFull, Runnable onClose) {
        super(Glyph.Kind.PULSE, CYAN, t("apps"), "", onClose);
        this.service = service;
        this.roads = roads;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        list.setOnSelect(app -> choose(app.key()));
        list.setOnOpen(app -> onOpenFull.accept(app.key()));
        list.setOnBoot(this::startAtBoot);
        list.setMinSize(0, 0);
        picture.setMinSize(0, 0);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(24);
        VBox.setVgrow(stage, Priority.ALWAYS);
        stage.setMinSize(0, 0);
        detail.setMinSize(0, 0);
        HBox.setHgrow(detail, Priority.ALWAYS);
        frame.getChildren().setAll(service == null ? new Region() : Pulse.waiting(t("reading")));
        frame.setAlignment(Pos.TOP_LEFT);
        pin(frame);
        showBody(false);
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

    private static ExecutorService alone(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The list beside the picture, or over it in a narrow window; as tall as what is in them, or as the window. */
    private void fit() {
        if (getScene() == null) {
            return;
        }
        double wide = Math.max(480, Math.min(960, getScene().getWidth() - 72));
        setPrefWidth(wide);
        setMaxWidth(wide);
        boolean side = wide >= BESIDE;
        double room = Math.max(180, getScene().getHeight() - AROUND);
        double inner = wide - 48;
        double drawn = picture.needed(side ? inner - LIST - 24 : inner) + 34;
        list.bare(!side);
        double listed = list.content(LIST);
        boolean both = side && logLines != null && room >= drawn + LINES;
        if (!report.apps().isEmpty() && (beside == null || beside != side)) {
            beside = side;
            frame.getChildren().setAll(side ? new HBox(24, list, detail) : new VBox(12, list, detail));
            VBox.setVgrow(detail, Priority.ALWAYS);
        }
        // Over the picture, the list has at least four applications in sight.
        double over = side ? 0 : Math.min(listed, Math.max(126, room * 0.36));
        double tall = side ? Math.min(room, Math.max(drawn + (both ? LINES : 0), listed)) : Math.min(room, over + 12 + drawn);
        stand(both, drawn - 34);
        list.setPrefWidth(side ? LIST : inner);
        list.setMinWidth(side ? LIST : 0);
        list.setPrefHeight(side ? tall : over);
        list.setMinHeight(side ? 0 : over);
        frame.setMinHeight(report.apps().isEmpty() ? 40 : tall);
        frame.setPrefHeight(report.apps().isEmpty() ? 40 : tall);
        frame.setMaxHeight(report.apps().isEmpty() ? 40 : tall);
    }

    /** The picture, the log, or one over the other when there is room for both. */
    private void stand(boolean both, double drawn) {
        List<Node> wanted = logLines == null ? List.of(picture) : both ? List.of(picture, logLines) : List.of(logLines);
        if (!stage.getChildren().equals(wanted)) {
            stage.getChildren().setAll(wanted);
        }
        picture.setMinHeight(both ? drawn : 0);
        picture.setPrefHeight(drawn);
        VBox.setVgrow(picture, both ? Priority.NEVER : Priority.ALWAYS);
    }

    private void shutdown() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
        roadWorker.shutdownNow();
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
        return report.apps().isEmpty() ? null : AppsList.inOrder(report.apps(), lives, Instant.now()).get(0);
    }

    private void choose(String key) {
        chosen = key;
        sought = 0;
        list.choose(key);
        App app = chosen();
        if (logOf != null && app != null && !app.key().equals(logOf)) {
            // The log that is open is the one of what is picked.
            showLog(app, logErrors);
        } else {
            draw();
        }
    }

    // Reading

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        pace.begins();
        worker.execute(() -> {
            AppsReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the apps failed", e);
                Platform.runLater(() -> failed(AppsScope.reason(e)));
                return;
            }
            AppsReport answer = read;
            Platform.runLater(() -> {
                if (!closed) {
                    apply(answer);
                    readRoads();
                }
            });
            Lives heard = null;
            try {
                heard = service.lives(answer);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading what happened to the apps failed", e);
            }
            Lives now = heard;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (!closed && now != null && now != lives) {
                    hear(now);
                }
                if (readingOld) {
                    readingOld = false;
                    refresh();
                }
            });
        });
    }

    /** What was read stays in the card, and the line at its bottom says why there is nothing newer. */
    private void failed(String why) {
        reading = false;
        pace.ends();
        readingOld = false;
        if (closed) {
            return;
        }
        if (!everRead) {
            frame.getChildren().setAll(line(t("not read")));
        }
        say(Tone.PROBLEM, why);
        com.kubo.ui.Missed.in(this, this::refresh);
    }

    /** Once: who comes to an application does not change while a card is open, but for one that just started. */
    private void readRoads() {
        App app = chosen();
        if (roads == null || roadReading || app == null || road(app) != null || sought >= AppsScope.SOUGHT || closed
                || roadWorker.isShutdown()) {
            return;
        }
        sought++;
        roadReading = true;
        roadWorker.execute(() -> {
            NetworkMap read = null;
            try {
                read = roads.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the network for the apps failed", e);
            }
            NetworkMap answer = read;
            Platform.runLater(() -> {
                roadReading = false;
                if (!closed) {
                    walk(answer == null ? network : answer);
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the card without a server. */
    void apply(AppsReport read) {
        report = read;
        history.add(read, Instant.now());
        everRead = true;
        App picked = chosen();
        if (picked != null) {
            chosen = picked.key();
            list.choose(chosen);
        }
        draw();
        drawFoot();
    }

    /** What the journals of PM2 and supervisor say of them. */
    void hear(Lives heard) {
        lives = heard;
        draw();
    }

    /** The network, as it was read. */
    void walk(NetworkMap read) {
        network = read;
        ports = read == null ? Map.of() : AppRoad.colours(read);
        draw();
    }

    private void draw() {
        if (!everRead) {
            return;
        }
        App app = chosen();
        if (app == null) {
            beside = null;
            frame.getChildren().setAll(line(t(!report.notes().isEmpty() ? report.notes().get(0) : !report.pm2()
                    && !report.supervisor() ? "no pm2 or supervisor" : "nothing running")));
            fit();
            return;
        }
        list.show(report, lives, ports, history);
        AppRoad road = road(app);
        picture.show(report, app, lives, road, road == null && roads != null && (roadReading || sought < AppsScope.SOUGHT),
                history, -1, service == null && !forced ? null : hands());
        fit();
        drawLine(app);
    }

    /** The way to it, or null when the network was not read since it listens. */
    private AppRoad road(App app) {
        AppRoad road = network == null ? null : AppRoad.of(network, app);
        return road != null && road.knows(app) ? road : null;
    }

    /** The application and what can be done to it, or what is being done. */
    private void drawLine(App app) {
        if (com.kubo.ui.Steady.waits(() -> drawLine(chosen()), line)) {
            return;
        }
        line.getChildren().clear();
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (doing != null) {
            line.getChildren().addAll(gap, Pulse.waiting(doing));
            return;
        }
        if (!stage.getChildren().contains(picture)) {
            Label name = new Label(app.name());
            name.getStyleClass().add("kpanel-name");
            line.getChildren().add(name);
        }
        line.getChildren().addAll(gap);
        line.getChildren().addAll(verbs(app));
        line.getChildren().addAll(log(app, false), log(app, true));
    }

    /** What the picture changes here; the number of processes is in the full screen. */
    private AppPicture.Hands hands() {
        return new AppPicture.Hands() {
            @Override
            public void saveList() {
                AppsMini.this.saveList();
            }

            @Override
            public void boot() {
                startAtBoot();
            }

            @Override
            public void workers() {
                onOpenFull.accept(chosenKey());
            }

            @Override
            public void open(String url) {
                try {
                    com.kubo.platform.Host.openLink(url);
                } catch (java.io.IOException | RuntimeException e) {
                    say(Tone.PROBLEM, t("no browser opened {0}", url));
                }
            }

            @Override
            public void pick(String key) {
                choose(key);
            }

            @Override
            public void process(int number) {
            }

            @Override
            public Runnable root() {
                return service != null && service.needsPassword() ? () -> onOpenFull.accept(chosenKey()) : null;
            }
        };
    }

    private List<Button> verbs(App app) {
        boolean running = app.online() > 0;
        if (app.manager() == Manager.SUPERVISOR) {
            return !running ? List.of(verb(t("start"), app, ActionPreview.Verb.START,
                            () -> supervise(app, AppCommands.SupervisorVerb.START, t("start"))))
                    : List.of(verb(t("restart"), app, ActionPreview.Verb.RESTART,
                            () -> supervise(app, AppCommands.SupervisorVerb.RESTART, t("restart"))),
                    verb(t("stop"), app, ActionPreview.Verb.STOP,
                            () -> supervise(app, AppCommands.SupervisorVerb.STOP, t("stop"))));
        }
        List<Button> verbs = new ArrayList<>();
        if (!running) {
            verbs.add(verb(t("start"), app, ActionPreview.Verb.START, () -> act(t("start"), app,
                    () -> service.pm2(AppCommands.Pm2Verb.START, app.name()))));
        } else {
            verbs.add(verb(t("restart"), app, ActionPreview.Verb.RESTART, () -> act(t("restart"), app,
                    () -> service.pm2(AppCommands.Pm2Verb.RESTART, app.name()))));
            if (app.cluster()) {
                verbs.add(verb(t("reload"), app, ActionPreview.Verb.ROLL, () -> act(t("reload"), app,
                        () -> service.pm2(AppCommands.Pm2Verb.RELOAD, app.name()))));
            }
            verbs.add(verb(t("stop"), app, ActionPreview.Verb.STOP, () -> act(t("stop"), app,
                    () -> service.pm2(AppCommands.Pm2Verb.STOP, app.name()))));
        }
        if (!AppCommands.validName(app.name())) {
            verbs.forEach(button -> button.setDisable(true));
        }
        return verbs;
    }

    private Button verb(String words, App app, ActionPreview.Verb verb, Runnable action) {
        Button button = AppsScope.action(words, event -> action.run());
        ActionPreview.on(button, () -> AppsScope.scene(app, verb, report, lives));
        return button;
    }

    private Button log(App app, boolean errors) {
        Button button = AppsScope.action(errors ? t("errors") : t("output"), event -> showLog(app, errors));
        Parts.lit(button, app.key().equals(logOf) && logErrors == errors);
        return button;
    }

    private void drawFoot() {
        if (answered) {
            answered = false;
        } else if (doing == null) {
            say(Tone.NOTE, "");
        }
        int changed = report.changed().size();
        boolean unsaved = report.pm2() && !report.stopsAtBoot() && changed > 0;
        if (unsaved && save == null) {
            save = secondary("", this::saveList);
            save.getStyleClass().add("apps-warn");
        } else if (!unsaved && save != null) {
            removeAction(save);
            save = null;
        }
        if (save != null) {
            save.setText((changed == 1 ? t("1 not saved") : t("{0} not saved", changed)) + "  ·  "
                    + t("save the list"));
            save.setDisable(doing != null);
        }
    }

    // Acting

    private void supervise(App app, AppCommands.SupervisorVerb verb, String words) {
        if (service == null || service.reachesSupervisor()) {
            act(words, app, () -> service.supervisor(verb, app.address()));
        } else if (service.rootPossible()) {
            onOpenFull.accept(app.key());
        } else {
            say(Tone.PROBLEM, t("needs root"));
        }
    }

    /** Here when root is at hand, in the full screen when its password has to be asked for. */
    private void startAtBoot() {
        if (service == null || !service.rootPossible() || !report.host().known()) {
            say(Tone.PROBLEM, report.host().known() ? t("needs root") : t("pm2 not found"));
        } else if (service.needsPassword()) {
            onOpenFull.accept(chosenKey());
        } else {
            AppsReport seen = report;
            act(t("turn on at boot"), null, () -> service.boot(seen, true));
        }
    }

    /** Writes down what runs; in the full screen, which asks first, when that would lose something. */
    private void saveList() {
        if (!report.dropped().isEmpty()) {
            onOpenFull.accept(chosenKey());
        } else {
            act(t("save the list"), null, service::save);
        }
    }

    private void act(String words, App app, Supplier<CommandEntry> send) {
        if (service == null || closed || doing != null) {
            return;
        }
        String what = app == null ? words : words + "  ·  " + app.name();
        doing = what;
        draw();
        drawFoot();
        say(Tone.NOTE, "");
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
                doing = null;
                draw();
                say(result == null ? Tone.DONE : Tone.PROBLEM, result == null ? what : result);
                answered = true;
                readingOld = reading;
                refresh();
            });
        });
    }

    // The log

    /** What it wrote, under its picture or in its place; the same button again closes it. */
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
                text = service.log(app.processes().stream().filter(one -> one.failed()).findFirst().orElse(app.first()), errors,
                        LOG_LINES);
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

    /** Only for the previews: drawn as for an account that may change things. */
    private boolean forced;

    /** Only for the previews: what they used until now. */
    ProcessHistory history() {
        forced = true;
        return history;
    }

    /** Only for the previews: a log already read. */
    void logForPreview(String text, boolean errors) {
        App app = chosen();
        if (app != null) {
            showLog(app, errors);
            fill(logLines, app, text, errors);
        }
    }
}
