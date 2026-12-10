package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Manager;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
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
 * What PM2 and supervisor keep running: the board in the middle, the chosen application on the right with what
 * can be done to it, and under it what it has been writing.
 *
 * <p>It reads every five seconds while it is the window in front, without saying so: the figures moving is
 * the point of the screen, and a loader every five seconds would say something is happening when nothing is.
 *
 * <p>Whatever the screen reports about an application, it also lets the reader change, on the same line: an
 * application that is not saved has its save beside it, and a PM2 that does not start at boot has the switch.
 */
public final class AppsScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "APPS";

    private static final System.Logger LOG = System.getLogger(AppsScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int LOG_LINES = 200;

    private final AppService service;
    private final String account;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-apps");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION)) {
            refresh();
        }
    }));
    /** Supervisor is read as root: turning root on or off changes what can be seen. */
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> refresh();

    private final AppsBoard board = new AppsBoard();
    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Label tally = new Label();
    private final Label statusMode = new Label(t("apps"));
    private final Label statusMessage = new Label("");
    private final Label bootLabel = new Label("");
    private final Label readLabel = new Label("");
    private final Button saveButton = action(t("save the list"), event -> saveList());
    private final Button newButton = action(t("new app"), event -> showNewApp());
    private final Button bootButton = action(t("at boot"), event -> toggleBoot());

    private final VBox facts = new VBox(6);
    private final AppWaves life = new AppWaves();
    private final FlowPane actions = new FlowPane(16, 8);
    private final Pulse working = new Pulse();
    private final Label status = new Label();
    private Tile appTile;
    private Tile logTile;

    private final LogList logList = new LogList(count -> say(true, count == 1 ? t("1 line copied")
            : t("{0} lines copied", count)));
    private final Label logEmpty = muted("");
    private final Pulse logPulse = new Pulse();
    private final Button outTab = action(t("output"), event -> showLog(false));
    private final Button errTab = action(t("errors"), event -> showLog(true));
    private final Button followButton = action(t("follow"), event -> toggleFollow());
    private final Button flushButton = action(Words.context("log", "empty"), event -> confirmFlush());
    private final Button largeButton = action(t("enlarge"), event -> enlarge());
    private LogCard large;
    /** What the log said last, false while it has not answered for this application. */
    private List<JournalEntry> logEntries = List.of();
    private boolean logRead;
    private int wantedLines = LOG_LINES;
    private boolean errors;
    private boolean following;
    private boolean logReading;

    private AppsReport report = AppsReport.EMPTY;
    private RootSession rootSession;
    private boolean reading;
    private boolean everRead;
    /** Only for the previews: drawn as for an account that may change things. */
    private boolean forcedForPreview;
    private boolean closed;
    private java.util.function.BiConsumer<String, App> onCode;
    private String preferred;
    private Runnable onFirstRead = () -> { };
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public AppsScope(AppService service, String account) {
        this.service = service;
        this.account = account == null ? "" : account;
        getStyleClass().add("scope-view");
        // The menu goes away on any press, scroll or Escape in the screen, and when the window loses focus,
        // without counting on the popup noticing it by itself.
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

        board.setOnSelect(app -> {
            drawChosen();
            newLog();
        });
        board.setOnOpen(app -> {
            showLog(false);
            enlarge();
        });
        board.setOnMenu(this::showMenu);
        board.setEmpty(t("reading"), "");

        BorderPane layout = new BorderPane(buildBody());
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        paintTabs();
        drawHeader();
        drawChosen();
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

    public void start() {
        refresh();
        poll.play();
    }

    /** The window is in front again: read now rather than at the next tick. */
    public void resume() {
        refresh();
    }

    /** Picks this application as soon as it is known, as if it had been clicked. */
    /**
     * What "its code" opens: the folder an app runs from, in the github screen.
     */
    public void setOnCode(java.util.function.BiConsumer<String, App> onCode) {
        this.onCode = onCode;
        drawChosen();
    }

    /** Restarts one app, as its restart button does: what the github screen offers after a pull. */
    public void restart(String key) {
        if (closed || report == null) {
            return;
        }
        for (App app : report.apps()) {
            if (app.key().equals(key)) {
                if (app.manager() == Manager.PM2) {
                    pm2(app, AppCommands.Pm2Verb.RESTART);
                } else {
                    supervise(app, AppCommands.SupervisorVerb.RESTART);
                }
                return;
            }
        }
    }

    public void prefer(String key) {
        preferred = key;
        takePreferred();
    }

    public void shutdown() {
        closed = true;
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(rootWatch);
        }
        poll.stop();
        board.stop();
        if (menu != null) {
            menu.hide();
        }
        worker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label(t("apps"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(account.isEmpty() ? "" : t("pm2 of {0}", account));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");

        Button reread = action(t("re-read"), event -> refresh());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, reread, newButton, saveButton, bootButton, gap, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private HBox buildBody() {
        ScrollPane boardScroll = scroll(board);
        boardScroll.setFitToHeight(true);
        boardScroll.setMinHeight(0);
        Tile boardTile = new Tile(t("apps"), boardScroll).accent("tile-cyan");
        boardTile.setMinWidth(480);
        boardTile.setMinHeight(0);
        HBox.setHgrow(boardTile, Priority.ALWAYS);

        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        hide(status);
        hide(working);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(6, 0, 0, 0));
        VBox column = new VBox(8, facts, life, actions, working, status);
        column.setMinWidth(0);
        // Short windows scroll the application rather than push its log off the screen.
        ScrollPane columnScroll = new ScrollPane(column) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                return Math.ceil(column.prefHeight(inner > 0 ? inner : -1)) + 4;
            }
        };
        columnScroll.setFitToWidth(true);
        columnScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        columnScroll.getStyleClass().add("track-scroll");
        columnScroll.setMinHeight(0);
        appTile = new Tile(t("app"), columnScroll).accent("tile-violet");
        column.heightProperty().addListener((observable, before, now) -> columnScroll.requestLayout());

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tabs = new HBox(16, outTab, errTab, gap, flushButton, followButton, largeButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        StackPane lines = new StackPane(logList, logEmpty);
        StackPane.setAlignment(logEmpty, Pos.TOP_LEFT);
        lines.setMinHeight(0);
        VBox.setVgrow(lines, Priority.ALWAYS);
        hide(logEmpty);
        logPulse.setRunning(false);
        hide(logPulse);
        VBox logBox = new VBox(8, tabs, logPulse, lines);
        logBox.setMinHeight(0);
        logTile = new Tile(t("logs"), logBox).accent("tile-green");
        logTile.setMinHeight(0);
        logTile.setPrefHeight(120);
        VBox.setVgrow(logTile, Priority.ALWAYS);

        // The application takes what it needs, its log everything else, and never less than half a dozen lines.
        VBox right = new VBox(18, appTile, logTile) {
            @Override
            protected void layoutChildren() {
                double room = getHeight() - getSpacing();
                double wanted = Math.min(Math.max(120, room - Math.max(150, room * 0.32)), appTile.prefHeight(getWidth()));
                appTile.setMinHeight(wanted);
                appTile.setMaxHeight(wanted);
                super.layoutChildren();
            }
        };
        right.setMinHeight(0);
        right.setMinWidth(420);
        right.setPrefWidth(540);
        right.setMaxWidth(600);

        HBox body = new HBox(18, boardTile, right);
        body.widthProperty().addListener((observable, before, now) ->
                right.setPrefWidth(Math.max(420, Math.min(560, now.doubleValue() * 0.385))));
        body.getStyleClass().add("tiles");
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        bootLabel.getStyleClass().add("status-fact");
        readLabel.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, bootLabel, readLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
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
                read = new AppsReport(false, false, List.of(), 0, 0, 0, "", List.of(reason(e)));
            }
            AppsReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                if (closed) {
                    return;
                }
                apply(answer);
                if (following) {
                    readLog();
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(AppsReport read) {
        boolean first = !everRead;
        report = read;
        life.reading(read);
        board.show(read);
        if (!read.pm2() && !read.supervisor()) {
            board.setEmpty(t("no pm2 or supervisor"), "npm install -g pm2");
        } else if (read.apps().isEmpty()) {
            board.setEmpty(t("nothing running"), "");
        }
        takePreferred();
        drawHeader();
        drawStatus();
        drawChosen();
        if (first) {
            everRead = true;
            onFirstRead.run();
            newLog();
            if (service != null) {
                // How busy a core is takes two readings: the second one soon, rather than five seconds on.
                PauseTransition soon = new PauseTransition(Duration.seconds(1.2));
                soon.setOnFinished(event -> refresh());
                soon.play();
            }
        }
    }

    private void takePreferred() {
        if (preferred == null) {
            return;
        }
        for (App app : report.apps()) {
            if (app.key().equals(preferred) || app.name().equals(preferred)) {
                preferred = null;
                board.choose(app.key());
                drawChosen();
                newLog();
                return;
            }
        }
    }

    /** The actions over the board, lit when something they would fix is wrong. */
    private void drawHeader() {
        boolean hasPm2 = report.apps().stream().anyMatch(app -> app.manager() == Manager.PM2);
        newButton.setDisable(!report.pm2());
        saveButton.setDisable(!report.pm2() || !hasPm2);
        warn(saveButton, report.unsaved() > 0);
        bootButton.setVisible(report.pm2());
        bootButton.setManaged(report.pm2());
        bootButton.setText(report.startsAtBoot() ? t("pm2 at boot") : t("pm2 not at boot"));
        warn(bootButton, !report.startsAtBoot());

        List<String> parts = new ArrayList<>();
        int apps = report.apps().size();
        parts.add(apps == 1 ? t("1 app") : t("{0} apps", apps));
        long processes = report.processes();
        parts.add(processes == 1 ? t("1 process") : t("{0} processes", processes));
        long failed = report.count(App.State.FAILED) + report.count(App.State.PARTLY);
        if (failed > 0) {
            parts.add(t("{0} in trouble", failed));
        }
        tally.setText(String.join("  ·  ", parts));
    }

    private void drawStatus() {
        long failed = report.count(App.State.FAILED);
        long partly = report.count(App.State.PARTLY);
        long exposed = report.apps().stream().filter(App::exposed).count();
        long unsaved = report.unsaved();
        String mode;
        String style = "status-mode-busy";
        String message;
        if (!report.notes().isEmpty() && report.apps().isEmpty()) {
            mode = t("note");
            message = t(report.notes().get(0));
        } else if (failed + partly > 0) {
            mode = Words.context("app", "crashed");
            style = "status-mode-error";
            message = failed + partly == 1 ? t("1 app is not all up") : t("{0} apps are not all up", failed + partly);
        } else if (exposed > 0) {
            mode = t("port");
            style = "status-mode-error";
            message = exposed == 1 ? t("1 app on every address") : t("{0} apps on every address", exposed);
        } else if (unsaved > 0) {
            mode = t("not saved");
            message = unsaved == 1 ? t("1 not saved") : t("{0} not saved", unsaved);
        } else if (report.pm2() && !report.startsAtBoot() && !report.apps().isEmpty()) {
            mode = t("at boot");
            message = t("pm2 not at boot");
        } else {
            mode = t("apps");
            style = "status-mode-ok";
            message = report.apps().isEmpty() ? t("nothing running") : t("everything up");
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", style);
        statusMessage.setText(message);
        bootLabel.setText(!report.pm2() ? "" : report.startsAtBoot() ? t("pm2 at boot") : t("pm2 not at boot"));
        bootLabel.getStyleClass().setAll("label", report.startsAtBoot() || !report.pm2()
                ? "status-fact" : "status-fact-warn");
        readLabel.setText(t("read at {0}", LocalTime.now().format(CLOCK)));
    }

    // The chosen application

    private App chosen() {
        String key = board.chosen();
        for (App app : report.apps()) {
            if (app.key().equals(key)) {
                return app;
            }
        }
        return report.apps().isEmpty() ? null : report.apps().get(0);
    }

    private void drawChosen() {
        facts.getChildren().clear();
        actions.getChildren().clear();
        App app = chosen();
        boolean none = app == null;
        Parts.show(actions, !none);
        Parts.show(life, !none);
        flushButton.setDisable(none || app.manager() != Manager.PM2);
        followButton.setDisable(none);
        largeButton.setDisable(none);
        if (none) {
            appTile.setTag("");
            return;
        }
        appTile.setTag(app.manager().word() + (app.first() == null || app.first().version().isEmpty() ? ""
                : "  ·  " + t("version {0}", app.first().version())));
        HBox head = Parts.head(AppsBoard.stateColour(app.state()), app.name(), AppsBoard.stateWords(app));
        head.setPadding(Insets.EMPTY);
        facts.getChildren().add(head);
        List<String> under = new ArrayList<>();
        java.time.Duration up = AppsBoard.upSince(app, java.time.Instant.now());
        if (up != null) {
            under.add(t("up for {0}", AppsBoard.duration(up)));
        }
        AppProcess first = app.first();
        if (first != null && first.pid() > 0 && app.processes().size() == 1) {
            under.add("pid " + first.pid());
        }
        under.add(0, AppsBoard.how(app));
        Label line = muted(String.join("  ·  ", under));
        line.setWrapText(false);
        line.setMinWidth(0);
        HBox second = new HBox(14, line);
        second.setAlignment(Pos.CENTER_LEFT);
        if (first != null && !first.script().isEmpty()) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Label script = muted(first.script());
            script.setWrapText(false);
            script.setMinWidth(0);
            script.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
            line.setMinWidth(Region.USE_PREF_SIZE);
            second.getChildren().addAll(gap, script);
            if (onCode != null && !first.cwd().isEmpty()) {
                Button code = action(t("its code"), event -> onCode.accept(first.cwd(), app));
                code.getStyleClass().add("apps-inline");
                second.getChildren().add(code);
            }
        }
        facts.getChildren().add(second);
        life.show(report, app, service == null && !forcedForPreview ? null : lifeHands(app));
        boolean named = app.manager() != Manager.PM2 || AppCommands.validName(app.name());
        drawActions(app, named);
    }

    private AppWaves.Hands lifeHands(App app) {
        return new AppWaves.Hands() {
            @Override
            public void saveList() {
                AppsScope.this.saveList();
            }

            @Override
            public void boot() {
                toggleBoot();
            }

            @Override
            public void resetRestarts() {
                act(t("back to 0"), () -> service.reset(app.name()), t("{0}: done", app.name()));
            }

            @Override
            public void workers() {
                showWorkers(app);
            }
        };
    }

    /** How many processes a cluster runs, chosen on a card that draws them on the cores. */
    private void showWorkers(App app) {
        showOverlay(new ScaleCard(report, app, (count, done) -> act(t("processes"),
                () -> service.scale(app.name(), count), t("{0}: done", app.name()), trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                    }
                }), this::hideOverlay));
    }

    private void drawActions(App app, boolean named) {
        boolean running = app.online() > 0;
        if (app.manager() == Manager.PM2) {
            actions.getChildren().add(previewed(action(t("restart"), event -> pm2(app, AppCommands.Pm2Verb.RESTART)),
                    app, ActionPreview.Verb.RESTART));
            if (app.cluster() && running) {
                actions.getChildren().add(previewed(action(t("reload"), event -> pm2(app,
                        AppCommands.Pm2Verb.RELOAD)), app, ActionPreview.Verb.ROLL));
            }
            actions.getChildren().add(running
                    ? previewed(action(t("stop"), event -> pm2(app, AppCommands.Pm2Verb.STOP)), app,
                            ActionPreview.Verb.STOP)
                    : previewed(action(t("start"), event -> pm2(app, AppCommands.Pm2Verb.START)), app,
                            ActionPreview.Verb.START));
            Button delete = previewed(action(t("delete"), event -> confirmDelete(app)), app, ActionPreview.Verb.REMOVE);
            delete.getStyleClass().add("port-danger");
            actions.getChildren().add(delete);
        } else {
            actions.getChildren().add(previewed(action(t("restart"), event -> supervise(app,
                    AppCommands.SupervisorVerb.RESTART)), app, ActionPreview.Verb.RESTART));
            actions.getChildren().add(running
                    ? previewed(action(t("stop"), event -> supervise(app, AppCommands.SupervisorVerb.STOP)), app,
                            ActionPreview.Verb.STOP)
                    : previewed(action(t("start"), event -> supervise(app, AppCommands.SupervisorVerb.START)), app,
                            ActionPreview.Verb.START));
        }
        if (!named) {
            actions.getChildren().forEach(node -> node.setDisable(true));
            actions.getChildren().add(muted(t("unsafe name")));
        }
    }

    // Acting

    private void pm2(App app, AppCommands.Pm2Verb verb) {
        String word = switch (verb) {
            case START -> t("start");
            case STOP -> t("stop");
            case RESTART -> t("restart");
            case RELOAD -> t("reload");
            case DELETE -> t("delete");
        };
        act(word + "  ·  " + app.name(), () -> service.pm2(verb, app.name()), t("{0}: done", app.name()));
    }

    private void supervise(App app, AppCommands.SupervisorVerb verb) {
        String word = switch (verb) {
            case START -> t("start");
            case STOP -> t("stop");
            case RESTART -> t("restart");
        };
        withRoot(() -> act(word + "  ·  " + app.name(), () -> service.supervisor(verb, app.name()),
                t("{0}: done", app.name())));
    }

    private void saveList() {
        act(t("save the list"), service::save, t("applied"));
    }

    /** Turns PM2 at boot on, or asks before turning it off. */
    private void toggleBoot() {
        if (service == null) {
            return;
        }
        if (!report.host().known()) {
            say(false, t("pm2 not found"));
            return;
        }
        if (!report.startsAtBoot()) {
            boot(true);
            return;
        }
        confirm(Glyph.Kind.POWER, t("turn off {0} at boot?", "pm2"), "", t("turn off"), () -> boot(false), null);
    }

    private void boot(boolean on) {
        AppsReport.Host host = report.host();
        withRoot(() -> act(on ? t("turn on at boot") : t("turn off at boot"), () -> service.boot(host, on),
                on ? t("pm2 at boot") : t("pm2 not at boot")));
    }

    /** Sends one command, says it is waiting, then says how it went and reads everything again. */
    private void act(String what, Supplier<CommandEntry> send, String done) {
        act(what, send, done, null);
    }

    /** @param told called with null once done or with what went wrong, for a card waiting on it; may be null */
    private void act(String what, Supplier<CommandEntry> send, String done, Consumer<String> told) {
        if (service == null || closed) {
            return;
        }
        working.setText(what);
        working.setRunning(true);
        show(working);
        hide(status);
        worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = send.get();
                trouble = entry.success() ? null : problem(entry);
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            String result = trouble;
            Platform.runLater(() -> {
                working.setRunning(false);
                hide(working);
                say(result == null, result == null ? done : result);
                if (told != null) {
                    told.accept(result);
                }
                refresh();
            });
        });
    }

    private void say(boolean good, String text) {
        status.getStyleClass().setAll("label", good ? "card-success" : "card-problem");
        status.setText(text);
        show(status);
    }

    /**
     * Runs something that needs root, asking for the sudo password first when it is not known yet.
     */
    private void withRoot(Runnable action) {
        if (service == null) {
            return;
        }
        if (!service.rootPossible()) {
            say(false, t("needs root"));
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

    private BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verification() {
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

    private void confirmDelete(App app) {
        confirm(Glyph.Kind.TRASH, t("delete {0}?", app.name()), "", t("delete"),
                () -> pm2(app, AppCommands.Pm2Verb.DELETE),
                ActionPreview.picture(scene(app, ActionPreview.Verb.REMOVE)));
    }

    /** A button that plays what its action does to the app's processes while the pointer rests on it. */
    static Button previewed(Button button, App app, ActionPreview.Verb verb) {
        ActionPreview.on(button, () -> scene(app, verb));
        return button;
    }

    /**
     * What an action does to an app: every process restarted at once, or replaced one by one on a reload. A
     * deleted app leaves PM2's list; its files stay.
     */
    static ActionPreview.Scene scene(App app, ActionPreview.Verb verb) {
        return ActionPreview.Scene.of(verb, app.name(), Glyph.Kind.TERMINAL)
                .units(Math.max(1, app.processes().size()))
                .serving(!app.ports().isEmpty())
                .running(app.online() > 0)
                .keeping(verb == ActionPreview.Verb.REMOVE ? java.util.List.of(t("files")) : java.util.List.of());
    }

    private void confirmFlush() {
        App app = chosen();
        if (app == null || app.manager() != Manager.PM2) {
            return;
        }
        confirm(Glyph.Kind.LOG, t("empty the logs of {0}?", app.name()), "", Words.context("log", "empty"), () -> {
            act(Words.context("log", "empty"), () -> service.flush(app.name()), t("{0}: done", app.name()));
            logEntries = List.of();
            logList.show(app.name(), List.of());
            drawEmpty();
        }, null);
    }

    /** A card asking before something that cannot be taken back. */
    private void confirm(Glyph.Kind sign, String question, String consequence, String go, Runnable action,
                         javafx.scene.Node picture) {
        ConfirmCard card = new ConfirmCard(sign, question, consequence, null, go, true, done -> {
            hideOverlay();
            action.run();
        }, this::hideOverlay);
        if (picture != null) {
            card.picture(picture);
        }
        showOverlay(card);
    }

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private void showMenu(App app, double[] at) {
        hideMenu();
        List<MenuItem> items = new ArrayList<>();
        boolean running = app.online() > 0;
        boolean isPm2 = app.manager() == Manager.PM2;
        if (isPm2) {
            items.add(item(t("restart"), () -> pm2(app, AppCommands.Pm2Verb.RESTART)));
            if (app.cluster() && running) {
                items.add(item(t("reload"), () -> pm2(app, AppCommands.Pm2Verb.RELOAD)));
            }
            items.add(running ? item(t("stop"), () -> pm2(app, AppCommands.Pm2Verb.STOP))
                    : item(t("start"), () -> pm2(app, AppCommands.Pm2Verb.START)));
        } else {
            items.add(item(t("restart"), () -> supervise(app, AppCommands.SupervisorVerb.RESTART)));
            items.add(running ? item(t("stop"), () -> supervise(app, AppCommands.SupervisorVerb.STOP))
                    : item(t("start"), () -> supervise(app, AppCommands.SupervisorVerb.START)));
        }
        items.add(new SeparatorMenuItem());
        items.add(item(t("output"), () -> showLog(false)));
        items.add(item(t("errors"), () -> showLog(true)));
        if (isPm2) {
            items.add(item(t("empty its logs"), this::confirmFlush));
            items.add(new SeparatorMenuItem());
            if (app.cluster()) {
                items.add(item(t("processes"), () -> showWorkers(app)));
            }
            items.add(item(t("save the list"), this::saveList));
            if (app.restarts() > 0) {
                items.add(item(t("restarts back to 0"), () -> lifeHands(app).resetRestarts()));
            }
            items.add(new SeparatorMenuItem());
            MenuItem delete = item(t("delete {0}", app.name()), () -> confirmDelete(app));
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

    private void showNewApp() {
        showOverlay(new NewAppCard(report.cores(), report.host().home(), service == null ? null : this::pick,
                this::hideOverlay, app -> {
            hideOverlay();
            act(t("start") + "  ·  " + app.name(), () -> service.start(app), t("{0}: done", app.name()));
        }));
    }

    /** Opens the server's folders over the form, to walk to a script or a folder rather than type it. */
    private void pick(PathKind kind, String start, Consumer<String> chosen) {
        PathPicker picker = new PathPicker(kind == PathKind.FOLDER ? t("folder")
                : t("script"), kind, (path, done) -> {
            if (worker.isShutdown()) {
                return;
            }
            worker.execute(() -> {
                DirectoryListing listing;
                try {
                    listing = service.list(path);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.ERROR, "Listing a folder failed", e);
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

    // The log

    private void showLog(boolean wantErrors) {
        errors = wantErrors;
        paintTabs();
        newLog();
    }

    private void toggleFollow() {
        following = !following;
        paintTabs();
        if (following) {
            readLog();
        }
    }

    private void paintTabs() {
        Parts.lit(outTab, !errors);
        Parts.lit(errTab, errors);
        Parts.lit(followButton, following);
        followButton.setText(following ? t("following") : t("follow"));
    }

    /** Another application, or the other of its logs: what was there goes before the next one answers. */
    private void newLog() {
        logEntries = List.of();
        logRead = false;
        wantedLines = LOG_LINES;
        App app = chosen();
        logList.show(app == null ? "" : app.name(), List.of());
        drawEmpty();
        readLog();
    }

    private void drawEmpty() {
        logEmpty.setText(errors ? t("no error") : t("nothing written"));
        Parts.show(logEmpty, logRead && logEntries.isEmpty());
    }

    /** The log over the whole screen. */
    private void enlarge() {
        App app = chosen();
        if (app == null) {
            return;
        }
        LogCard card = new LogCard(this, errors ? t("errors") : t("output"), app.name(), this::hideOverlay,
                new LogCard.Hands() {
                    @Override
                    public void follow(boolean on) {
                        if (following != on) {
                            toggleFollow();
                            showLarge();
                        }
                    }

                    @Override
                    public void readAsRoot() {
                        readLog();
                    }

                    @Override
                    public void lines(int count) {
                        wantedLines = count;
                        readLog();
                    }
                });
        showOverlay(card);
        large = card;
        if (logRead) {
            showLarge();
        } else {
            card.reading();
        }
    }

    private void showLarge() {
        App app = chosen();
        if (large != null && app != null) {
            large.show(app.name(), logEntries, false, false, following, wantedLines);
        }
    }

    private void readLog() {
        App app = chosen();
        if (app == null || service == null || logReading || closed) {
            return;
        }
        if (!(logRead && following)) {
            logPulse.setText(t("reading"));
            logPulse.setRunning(true);
            show(logPulse);
        }
        logReading = true;
        boolean wantErrors = errors;
        String key = app.key();
        int count = wantedLines;
        worker.execute(() -> {
            String text;
            try {
                text = service.log(app, wantErrors, count);
            } catch (RuntimeException e) {
                text = "!" + reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                logReading = false;
                logPulse.setRunning(false);
                hide(logPulse);
                App current = chosen();
                if (current != null && key.equals(current.key()) && wantErrors == errors) {
                    fillLog(current, read);
                    if (count != wantedLines) {
                        // Asked for more lines while these were on their way.
                        readLog();
                    }
                } else if (current != null) {
                    readLog();
                }
            });
        });
    }

    /** Only for the previews: a log already read. */
    void logForPreview(String text, boolean wantErrors) {
        errors = wantErrors;
        paintTabs();
        App app = chosen();
        if (app != null) {
            fillLog(app, text);
        }
    }

    /** The newest line at the bottom, where a terminal puts it. */
    private void fillLog(App app, String text) {
        logRead = true;
        if (text.startsWith("!")) {
            logEntries = List.of();
            say(false, text.substring(1));
        } else {
            logEntries = JournalEntry.lines(text);
        }
        logList.show(app.name(), logEntries);
        drawEmpty();
        showLarge();
    }

    // Small pieces

    /** A card from outside the screen, such as a look at an app's code, over it. */
    public void showCard(Region card) {
        showOverlay(card);
    }

    public void hideCard() {
        hideOverlay();
    }

    private void showOverlay(Region card) {
        hideOverlay();
        if (menu != null) {
            menu.hide();
        }
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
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

    static Button action(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(action);
        return button;
    }

    private static void warn(Button button, boolean on) {
        button.getStyleClass().remove("apps-warn");
        if (on) {
            button.getStyleClass().add("apps-warn");
        }
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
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

    static String hex(Color colour) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(colour.getRed() * 255),
                Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255));
    }

    static String problem(CommandEntry entry) {
        String said = entry.error().isBlank() ? entry.output() : entry.error();
        said = said.strip();
        int end = said.indexOf('\n');
        String line = (end < 0 ? said : said.substring(0, end)).replaceAll("\\u001B\\[[;\\d]*m", "");
        return line.isBlank() ? t("failed") : line;
    }

    static String reason(RuntimeException e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** Only for the previews: one application picked, as if it had been clicked. */
    void chooseForPreview(String key) {
        board.choose(key);
        forcedForPreview = true;
        onCode = onCode == null ? (path, app) -> { } : onCode;
        drawChosen();
    }

    /** Only for the previews. */
    AppWaves life() {
        return life;
    }

    void workersForPreview() {
        showWorkers(chosen());
    }

    void enlargeForPreview() {
        enlarge();
    }

    void deleteForPreview() {
        confirmDelete(chosen());
    }

    /** Only for the previews: the new app form, filled. */
    void newAppForPreview(String script, String port, int workers) {
        NewAppCard card = new NewAppCard(report.cores(), report.host().home(), (kind, start, chosen) -> { },
                this::hideOverlay, app -> { });
        card.fillForPreview(script, port, workers);
        showOverlay(card);
    }

    /** Only for the previews: the board, to hand it a history. */
    AppsBoard board() {
        return board;
    }
}
