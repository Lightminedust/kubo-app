package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.apps.AppService;
import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.CureBar;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.ui.network.AppRoad;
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
import javafx.scene.control.OverrunStyle;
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
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What PM2 and supervisor keep running: all of it on the left, and on the right the one that is picked, drawn with who
 * comes to it, what it calls and what happened to it, over what it writes.
 *
 * <p>It reads every five seconds while it is the window in front, without saying so: the figures moving is
 * the point of the screen, and a loader every five seconds would say something is happening when nothing is.
 *
 * <p>Whatever the screen reports about an application, it also lets the reader change, on the same line: an
 * application that does not come back with the server has beside it what would make it.
 */
public final class AppsScope extends StackPane {

    /** Reads the network of the server, for the way to each application: it takes longer than the applications. */
    public interface Roads {

        NetworkMap read();

        /** What was kept from the readings before is not to be trusted any more. */
        void forget();
    }

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "APPS";

    private static final System.Logger LOG = System.getLogger(AppsScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int LOG_LINES = 200;
    /** From this many applications on, one is found by typing. */
    private static final int MANY = 12;
    /** More processes than this are picked in the picture only. */
    private static final int CHIPS = 8;
    /** What the frame of a tile takes of its width and of its height. */
    private static final double FRAME = 42;
    private static final double FRAME_TALL = 44;
    /** A list no taller than this does not need a column of its own. */
    private static final double LOW = 300;
    private static final long ROAD_AGE = 60_000_000_000L;
    /** What just started takes a moment to listen. */
    private static final long ROAD_SOON = 4_000_000_000L;
    /** A port that is still not in the network after this many readings is not looked for any more. */
    static final int SOUGHT = 3;

    private final AppService service;
    private final String account;
    private final ExecutorService worker = alone("kubo-apps");
    private final ExecutorService roadWorker = alone("kubo-apps-road");
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(5), event -> tick()));
    /** Supervisor is read as root: turning root on or off changes what can be seen. */
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> readAgain();

    private final AppsList list = new AppsList();
    private final AppPicture picture = new AppPicture();
    private final ProcessHistory history = new ProcessHistory();
    private final TextField find = new TextField();
    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Label tally = new Label();
    private final Label statusMode = new Label(t("apps"));
    private final Label statusMessage = new Label("");
    private final Label readLabel = new Label("");
    private final Label clockLabel = new Label("");
    private final Button saveButton = action(t("save the list"), event -> saveList());
    private final Button newButton = action(t("new app"), event -> showNewApp());

    private final HBox line = new HBox(16);
    private final Label rules = muted("");
    private final StackPane body = new StackPane();
    private final Tiles tiles = new Tiles();
    private Tile listTile;
    private Tile appTile;
    private Tile logTile;

    private final LogList logList = new LogList(count -> say(true, count == 1 ? t("1 line copied")
            : t("{0} lines copied", count)));
    private final Label logEmpty = muted("");
    private final Pulse logPulse = new Pulse();
    private final Button outTab = action(t("output"), event -> showLog(false));
    private final Button errTab = action(t("errors"), event -> showLog(true));
    private final HBox logChips = new HBox(12);
    private final Button followButton = action(t("follow"), event -> toggleFollow());
    private final Button flushButton = action(Words.context("log", "empty"), event -> confirmFlush());
    private final Button largeButton = action(t("enlarge"), event -> enlarge());
    private LogCard large;
    /** What the log said last, false while it has not answered for this application. */
    private List<JournalEntry> logEntries = List.of();
    private boolean logRead;
    /** Why the last reading of the log failed; null when it did not. */
    private String logLost;
    private final CureBar logBar = new CureBar();
    private int wantedLines = LOG_LINES;
    private boolean errors;
    private boolean following;
    private boolean logReading;
    /** The process whose log was asked for, -1 to leave it to the screen. */
    private int process = -1;

    private AppsReport report = AppsReport.EMPTY;
    private Lives lives = Lives.NONE;
    /** The application shown because it came first, not because somebody picked it. */
    private String unasked;
    private String chosen = "";
    private Roads roads;
    private NetworkMap network;
    private Map<Integer, Color> ports = Map.of();
    private boolean roadReading;
    /** The last reading of the network gave nothing. */
    private boolean roadLost;
    /** How many times in a row the port of the application was looked for in vain. */
    private int sought;
    private long roadAt = System.nanoTime();
    /** What is being done, null when nothing is. */
    private String doing;
    /** How the last thing done went, null once it was read. */
    private String told;
    private boolean toldWell;
    private RootSession rootSession;
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    /** Something changed while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    private boolean roadOld;
    private boolean everRead;
    /** Why the last reading failed, what is on screen being older; null once one succeeds. */
    private String lost;
    /** Only for the previews: drawn as for an account that may change things. */
    private boolean forcedForPreview;
    private boolean closed;
    private BiConsumer<String, App> onCode;
    private Runnable onSoftware;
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

        list.setOnSelect(app -> choose(app.key()));
        list.setOnOpen(app -> enlarge());
        list.setOnMenu(this::showMenu);
        list.setOnRoot(() -> withRoot(this::refreshNow));
        list.setOnBoot(this::toggleBoot);
        list.setOnNew(this::showNewApp);
        list.setOnSaved(this::startSaved, this::forgetSaved);
        saveButton.getStyleClass().add("apps-warn");

        BorderPane layout = new BorderPane(body);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        body.getChildren().setAll(buildBody());
        poll.setCycleCount(Timeline.INDEFINITE);
        paintTabs();
        drawHeader();
        drawChosen();
    }

    private static ExecutorService alone(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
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

    /** Where the way to each application is read; without it the screen says nothing of who comes to them. */
    public void setRoads(Roads roads) {
        this.roads = roads;
    }

    /** What offers the software a server without PM2 nor supervisor could have. */
    public void setOnSoftware(Runnable onSoftware) {
        this.onSoftware = onSoftware;
        drawEmpty();
    }

    /**
     * What "its code" opens: the folder an app runs from, in the github screen.
     */
    public void setOnCode(BiConsumer<String, App> onCode) {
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

    /** Picks this application as soon as it is known, as if it had been clicked. */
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
        if (menu != null) {
            menu.hide();
        }
        worker.shutdownNow();
        roadWorker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label window = new Label(t("apps"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(account.isEmpty() ? "" : t("pm2 of {0}", account));
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("apps"), window, who, rootSlot);

        Button reread = action(t("re-read"), event -> readAgain());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, reread, newButton, saveButton, gap, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private Region buildBody() {
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find an app"));
        find.textProperty().addListener((observable, before, now) -> list.find(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                event.consume();
            }
        });
        Parts.show(find, false);
        list.setMinSize(0, 0);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox apps = new VBox(12, find, list);
        apps.setMinHeight(0);
        listTile = new Tile(t("apps"), apps).accent("tile-cyan");

        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(26);
        picture.setMinSize(0, 0);
        VBox.setVgrow(picture, Priority.ALWAYS);
        VBox.setMargin(picture, new Insets(12, 0, 0, 0));
        VBox column = new VBox(4, line, rules, picture);
        column.setMinSize(0, 0);
        appTile = new Tile(t("app"), column).accent("tile-violet");

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        logChips.setAlignment(Pos.CENTER_LEFT);
        HBox tabs = new HBox(16, outTab, errTab, logChips, gap, flushButton, followButton, largeButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        StackPane lines = new StackPane(logList, logEmpty);
        StackPane.setAlignment(logEmpty, Pos.TOP_LEFT);
        lines.setMinHeight(0);
        VBox.setVgrow(lines, Priority.ALWAYS);
        Parts.show(logEmpty, false);
        logPulse.setRunning(false);
        VBox logBox = new VBox(8, tabs, logBar, logPulse, lines);
        logBox.setMinHeight(0);
        logTile = new Tile(t("logs"), logBox).accent("tile-green");
        tiles.getStyleClass().add("tiles");
        return tiles;
    }

    /**
     * The three tiles. The list has the whole height, and the picture is over the log beside it; a list that is no
     * taller than the picture stands beside it only, and the log has the whole width under both.
     */
    private final class Tiles extends Region {

        private static final double GAP = 18;

        @Override
        protected void layoutChildren() {
            if (getChildren().isEmpty()) {
                getChildren().setAll(listTile, appTile, logTile);
            }
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            if (report.apps().isEmpty()) {
                // Nothing to be beside of: what the managers say stands in the middle.
                double only = Math.min(w, 460);
                listTile.resizeRelocate(Math.round(x + (w - only) / 2), y, only, Math.min(h, list.content(only - FRAME)
                        + FRAME_TALL));
                return;
            }
            double side = Math.round(Math.max(330, Math.min(420, w * 0.29)));
            double wide = w - side - GAP;
            picture.setPrefHeight(picture.needed(wide - FRAME));
            // The log is never without its last lines; all of it is one click away.
            double most = h - GAP - Math.max(150, (h - GAP) * 0.25);
            double drawn = appTile.prefHeight(wide);
            double listed = list.content(side - FRAME) + FRAME_TALL;
            boolean low = !find.isVisible() && listed <= Math.min(most, Math.max(drawn, LOW));
            double top = Math.round(Math.min(most, low ? Math.max(drawn, listed) : drawn));
            appTile.resizeRelocate(x + side + GAP, y, wide, top);
            listTile.resizeRelocate(x, y, side, low ? top : h);
            logTile.resizeRelocate(low ? x : x + side + GAP, y + top + GAP, low ? w : wide, h - top - GAP);
        }
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        readLabel.getStyleClass().add("status-fact");
        clockLabel.getStyleClass().add("status-fact");
        HBox bar = new com.kubo.ui.FootBar(statusMode, statusMessage, clockLabel, readLabel);
        return bar;
    }

    // Reading

    private void tick() {
        if (com.kubo.command.Attention.holds(ATTENTION) && pace.rested()) {
            refresh();
            if (System.nanoTime() - roadAt > ROAD_AGE) {
                readRoads();
            }
        }
    }

    /** Everything from the start, the network too: what this account sees, or what runs, is not the same any more. */
    private void readAgain() {
        refreshNow();
        if (roads != null && !closed && !roadWorker.isShutdown()) {
            roadWorker.execute(roads::forget);
            roadOld = roadReading;
            readRoads();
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
        worker.execute(() -> {
            AppsReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the apps failed", e);
                Platform.runLater(() -> failed(reason(e)));
                return;
            }
            AppsReport answer = read;
            Platform.runLater(() -> {
                if (!closed) {
                    apply(answer);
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
                if (closed) {
                    return;
                }
                if (now != null && now != lives) {
                    hear(now);
                }
                if (following) {
                    readLog();
                }
                if (readingOld) {
                    refreshNow();
                }
            });
        });
    }

    /** What was read stays on screen, said to be old. */
    void failed(String why) {
        reading = false;
        pace.ends();
        readingOld = false;
        if (closed) {
            return;
        }
        lost = why;
        draw();
        if (!everRead) {
            onFirstRead.run();
            onFirstRead = () -> { };
        }
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(AppsReport read) {
        boolean first = !everRead;
        report = read;
        lost = null;
        history.add(read, Instant.now());
        everRead = true;
        takePreferred();
        App app = chosen();
        if (app != null && !app.key().equals(chosen)) {
            choose(app.key());
            unasked = app.key();
        } else {
            draw();
        }
        if (first) {
            onFirstRead.run();
            if (service != null) {
                // How busy a core is takes two readings: the second one soon, rather than five seconds on.
                PauseTransition soon = new PauseTransition(Duration.seconds(1.2));
                soon.setOnFinished(event -> refresh());
                soon.play();
                readRoads();
            }
        }
    }

    /** What the journals of PM2 and supervisor say of them. */
    void hear(Lives heard) {
        boolean first = lives == Lives.NONE;
        lives = heard;
        if (first && chosen != null && chosen.equals(unasked)) {
            // Nobody picked it: the one that falls again and again is only known now, and comes before it.
            App worst = AppsList.inOrder(report.apps(), lives, Instant.now()).get(0);
            if (lives.falling(worst, Instant.now())) {
                choose(worst.key());
            }
        }
        drawList();
        drawPicture();
        drawStatus();
    }

    /** Reads who comes to them and what they call, on its own: the figures do not wait for it. */
    private void readRoads() {
        if (roads == null || roadReading || closed || roadWorker.isShutdown() || report.apps().isEmpty()) {
            return;
        }
        roadReading = true;
        drawPicture();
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
                roadLost = answer == null;
                roadAt = System.nanoTime();
                if (!closed) {
                    walk(answer == null ? network : answer);
                    if (roadOld) {
                        roadOld = false;
                        readRoads();
                    }
                }
            });
        });
    }

    /** The network, as it was read. */
    void walk(NetworkMap read) {
        network = read;
        ports = read == null ? Map.of() : AppRoad.colours(read);
        drawList();
        drawPicture();
    }

    private void takePreferred() {
        if (preferred == null) {
            return;
        }
        for (App app : report.apps()) {
            if (app.key().equals(preferred) || app.name().equals(preferred)) {
                preferred = null;
                choose(app.key());
                return;
            }
        }
    }

    // Drawing

    private void draw() {
        drawEmpty();
        drawHeader();
        drawStatus();
        drawList();
        drawChosen();
    }

    /** What there is instead of the tiles on a server that has neither manager, or that did not say. */
    private void drawEmpty() {
        boolean unread = !everRead && lost != null;
        boolean none = everRead && !report.pm2() && !report.supervisor();
        body.getChildren().get(0).setVisible(!none && !unread);
        while (body.getChildren().size() > 1) {
            body.getChildren().remove(1);
        }
        if (unread) {
            VBox why = Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, t("not read"), Parts.lower(lost),
                    reading ? Pulse.waiting(t("reading")) : KuboCard.small(t("re-read"), () -> {
                        refreshNow();
                        drawEmpty();
                    }));
            why.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            body.getChildren().add(why);
            return;
        }
        if (!none) {
            return;
        }
        List<Node> actions = new ArrayList<>();
        if (doing != null) {
            actions.add(Pulse.waiting(doing));
        } else if (report.notes().isEmpty()) {
            actions.add(action(t("install {0}", "pm2"), event -> installPm2()));
            if (onSoftware != null) {
                actions.add(action(t("other software"), event -> onSoftware.run()));
            }
        }
        VBox empty = Parts.empty(Glyph.Kind.PULSE, com.kubo.ui.MapSigns.CYAN, report.notes().isEmpty()
                ? t("no pm2 or supervisor") : t(report.notes().get(0)), told, actions.toArray(Node[]::new));
        empty.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        body.getChildren().add(empty);
    }

    /** The actions over the tiles, lit when something they would fix is wrong. */
    private void drawHeader() {
        newButton.setDisable(!report.pm2() || doing != null);
        // A PM2 that does not start with the server has something else to be changed first.
        Parts.show(saveButton, report.pm2() && !report.stopsAtBoot() && !report.changed().isEmpty());
        saveButton.setDisable(doing != null);

        List<String> parts = new ArrayList<>();
        int apps = report.apps().size();
        parts.add(apps == 1 ? t("1 app") : t("{0} apps", apps));
        parts.add(AppWords.processes((int) report.processes()));
        tally.setText(everRead ? String.join("  ·  ", parts) : "");
    }

    /** The worst there is to say, with the names of those it is about. */
    private void drawStatus() {
        Instant now = Instant.now();
        List<App> down = AppsList.inOrder(report.apps(), lives, now).stream().filter(app -> app.state() == App.State.FAILED
                || app.state() == App.State.PARTLY || lives.falling(app, now)).toList();
        List<App> unsaved = report.changed().stream().filter(app -> app.online() > 0).toList();
        boolean mine = report.apps().stream().anyMatch(app -> app.manager() == Manager.PM2);
        String mode = t("apps");
        String style = "status-mode-ok";
        String message = report.apps().isEmpty() ? t("nothing running") : t("everything up");
        if (lost != null) {
            mode = t("not read");
            style = "status-mode-error";
            message = Parts.lower(lost);
        } else if (!report.notes().isEmpty() && report.apps().isEmpty()) {
            mode = t("note");
            style = "status-mode-busy";
            message = t(report.notes().get(0));
        } else if (!down.isEmpty()) {
            // The worst comes first: when it still has processes up, so has every other.
            boolean falling = lives.falling(down.get(0), now);
            boolean partly = !falling && down.get(0).state() == App.State.PARTLY;
            mode = falling ? t("falls again and again") : partly ? AppWords.state(down.get(0)) : Words.context("app", "crashed");
            style = partly ? "status-mode-busy" : "status-mode-error";
            message = names(down);
        } else if (!report.dropped().isEmpty()) {
            style = "status-mode-busy";
            message = t("saved, not running") + "  ·  " + few(report.dropped());
        } else if (mine && report.stopsAtBoot()) {
            mode = t("at boot");
            style = "status-mode-busy";
            message = t("pm2 not at boot");
        } else if (!unsaved.isEmpty()) {
            mode = t("not saved");
            style = "status-mode-busy";
            message = names(unsaved);
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", style);
        statusMessage.setText(message);
        if (lost == null) {
            readLabel.setText(everRead ? t("read at {0}", LocalTime.now().format(CLOCK)) : "");
        }
        // What happened to them is told in the time of the server, as in their logs.
        LocalDateTime there = report.apps().isEmpty() ? null : lives.otherClock(Instant.now());
        clockLabel.setText(there == null ? "" : t("server clock {0}", Figures.when(there, there)));
        Parts.show(clockLabel, there != null);
    }

    private static String names(List<App> apps) {
        return few(apps.stream().map(App::name).toList());
    }

    static String few(List<String> names) {
        String few = String.join(", ", names.subList(0, Math.min(3, names.size())));
        return names.size() > 3 ? few + ", " + t("{0} more", names.size() - 3) : few;
    }

    private void drawList() {
        double before = list.content(0);
        Parts.show(find, report.apps().size() >= MANY);
        list.show(report, lives, ports, history);
        if (before != list.content(0)) {
            tiles.requestLayout();
        }
    }

    // The chosen application

    private App chosen() {
        for (App app : report.apps()) {
            if (app.key().equals(chosen)) {
                return app;
            }
        }
        // What is in trouble first, the way the list has them.
        return report.apps().isEmpty() ? null : AppsList.inOrder(report.apps(), lives, Instant.now()).get(0);
    }

    private void choose(String key) {
        boolean other = !key.equals(chosen);
        chosen = key;
        list.choose(key);
        if (other) {
            process = -1;
            sought = 0;
            clearAnswer();
            App app = chosen();
            errors = app != null && (app.state() == App.State.FAILED || app.state() == App.State.PARTLY
                    || lives.falling(app, Instant.now()));
            paintTabs();
        }
        draw();
        if (other) {
            newLog();
        }
    }

    private void drawChosen() {
        if (com.kubo.ui.Steady.waits(this::drawChosen, line, logChips)) {
            return;
        }
        App app = chosen();
        appTile.setVisible(app != null);
        logTile.setVisible(app != null);
        if (app == null) {
            return;
        }
        AppProcess first = app.first();
        List<String> kind = new ArrayList<>(List.of(app.manager().word()));
        if (app.manager() == Manager.PM2 && first != null && !first.mode().isEmpty()) {
            kind.add(app.cluster() ? t("cluster") : t("fork"));
        }
        if (first != null && !first.version().isEmpty()) {
            kind.add(t("version {0}", first.version()));
        }
        appTile.setTitle(app.name());
        appTile.setTag(String.join("  ·  ", kind));
        drawLine(app);
        drawChips(app);
        flushButton.setDisable(app.manager() != Manager.PM2 || doing != null);
        drawPicture();
    }

    /** What it runs and what can be done to it; what is being done, or how it went, in their place. */
    private void drawLine(App app) {
        line.getChildren().clear();
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        AppProcess first = app.first();
        if (told != null && doing == null) {
            Label answer = new Label(told);
            answer.getStyleClass().setAll("label", toldWell ? "card-success" : "card-problem");
            answer.setWrapText(true);
            answer.setMinHeight(Region.USE_PREF_SIZE);
            line.getChildren().add(answer);
        } else if (first != null) {
            if (!first.script().isEmpty()) {
                Label script = muted(first.script());
                script.setWrapText(false);
                script.setMinWidth(40);
                script.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
                line.getChildren().add(script);
                if (onCode != null && !first.cwd().isEmpty()) {
                    line.getChildren().add(action(t("its code"), event -> onCode.accept(first.cwd(), app)));
                }
            }
            if (app.manager() == Manager.PM2 && app.restarts() > 0) {
                Label restarts = muted(app.restarts() == 1 ? t("1 restart") : t("{0} restarts", app.restarts()));
                restarts.setMinWidth(Region.USE_PREF_SIZE);
                line.getChildren().addAll(restarts, action(t("back to 0"), event -> resetRestarts(app)));
            }
        }
        line.getChildren().add(gap);
        if (doing != null) {
            line.getChildren().add(Pulse.waiting(doing));
        } else {
            line.getChildren().addAll(verbs(app));
        }
        String said = first == null ? "" : String.join("  ·  ", rules(first.rules()));
        rules.setText(said);
        Parts.show(rules, !said.isEmpty());
        tiles.requestLayout();
    }

    /** What makes its manager restart it, besides a fall. */
    private static List<String> rules(AppProcess.Rules rules) {
        List<String> said = new ArrayList<>();
        if (!rules.cron().isEmpty()) {
            said.add(CronSchedule.valid(rules.cron()) ? t("restarts {0}", TaskWords.when(CronSchedule.parse(rules.cron())))
                    : t("restarts {0}", rules.cron()));
        }
        if (rules.watch()) {
            said.add(t("restarts when a file changes"));
        }
        if (rules.stays()) {
            said.add(t("not started again when it falls"));
        }
        return said;
    }

    private void drawPicture() {
        App app = chosen();
        if (app == null) {
            return;
        }
        AppRoad road = network == null ? null : AppRoad.of(network, app);
        if (road == null || road.knows(app)) {
            sought = 0;
            show(app, road);
            return;
        }
        // It listens since the network was read: that reading says nothing of it.
        if (!roadReading && sought < SOUGHT && System.nanoTime() - roadAt > ROAD_SOON) {
            sought++;
            readRoads();
        }
        show(app, null);
    }

    /** Whether the way to the application is being read, or about to be. */
    private boolean awaited() {
        return roads != null && (roadReading || (network == null ? !roadLost : sought < SOUGHT));
    }

    private void show(App app, AppRoad road) {
        double before = picture.needed(picture.getWidth());
        picture.show(report, app, lives, road, road == null && awaited(), history, apart(app) ? written(app).number() : -1,
                service == null && !forcedForPreview ? null : hands(app));
        if (before != picture.needed(picture.getWidth())) {
            tiles.requestLayout();
        }
    }

    private AppPicture.Hands hands(App app) {
        return new AppPicture.Hands() {
            @Override
            public void saveList() {
                AppsScope.this.saveList();
            }

            @Override
            public void boot() {
                toggleBoot();
            }

            @Override
            public void workers() {
                showWorkers(app);
            }

            @Override
            public void open(String url) {
                try {
                    com.kubo.platform.Host.openLink(url);
                } catch (java.io.IOException | RuntimeException e) {
                    say(false, t("no browser opened {0}", url));
                }
            }

            @Override
            public void pick(String key) {
                choose(key);
            }

            @Override
            public void process(int number) {
                process = number;
                drawChosen();
                newLog();
            }

            @Override
            public Runnable root() {
                boolean more = service != null ? service.needsPassword()
                        : report.notes().stream().anyMatch(note -> note.endsWith("needs root"));
                return more ? () -> withRoot(() -> { }) : null;
            }
        };
    }

    /** How many processes a cluster runs, chosen on a card that draws what it changes. */
    private void showWorkers(App app) {
        Color reach = app.ports().isEmpty() ? com.kubo.ui.MapSigns.DIM : ports.getOrDefault(app.ports().get(0).port(),
                com.kubo.ui.MapSigns.DIM);
        boolean save = report.listed();
        showOverlay(new ScaleCard(report, app, reach, (count, done) -> act(t("processes") + "  ·  " + app.name(),
                () -> service.scale(app.name(), count, save), t("{0}: done", app.name()), trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                    }
                }), this::hideOverlay));
    }

    private List<Node> verbs(App app) {
        boolean running = app.online() > 0;
        List<Node> verbs = new ArrayList<>();
        if (app.manager() == Manager.PM2) {
            if (running) {
                verbs.add(previewed(action(t("restart"), event -> pm2(app, AppCommands.Pm2Verb.RESTART)), app,
                        ActionPreview.Verb.RESTART));
            }
            if (app.cluster() && running) {
                verbs.add(previewed(action(t("reload"), event -> pm2(app, AppCommands.Pm2Verb.RELOAD)), app,
                        ActionPreview.Verb.ROLL));
            }
            verbs.add(running
                    ? previewed(action(t("stop"), event -> pm2(app, AppCommands.Pm2Verb.STOP)), app, ActionPreview.Verb.STOP)
                    : previewed(action(t("start"), event -> pm2(app, AppCommands.Pm2Verb.START)), app, ActionPreview.Verb.START));
            Button delete = previewed(action(t("delete"), event -> confirmDelete(app)), app, ActionPreview.Verb.REMOVE);
            delete.getStyleClass().add("port-danger");
            verbs.add(delete);
        } else {
            if (running) {
                verbs.add(previewed(action(t("restart"), event -> supervise(app, AppCommands.SupervisorVerb.RESTART)), app,
                        ActionPreview.Verb.RESTART));
            }
            verbs.add(running
                    ? previewed(action(t("stop"), event -> supervise(app, AppCommands.SupervisorVerb.STOP)), app,
                            ActionPreview.Verb.STOP)
                    : previewed(action(t("start"), event -> supervise(app, AppCommands.SupervisorVerb.START)), app,
                            ActionPreview.Verb.START));
        }
        if (app.manager() == Manager.PM2 && !AppCommands.validName(app.name())) {
            verbs.forEach(node -> node.setDisable(true));
            verbs.add(0, muted(t("unsafe name")));
        }
        return verbs;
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
        Runnable send = () -> act(word + "  ·  " + app.name(), () -> service.supervisor(verb, app.address()),
                t("{0}: done", app.name()));
        if (service != null && service.reachesSupervisor()) {
            send.run();
        } else {
            withRoot(send);
        }
    }

    /** Writes down what runs, asking first when the list has something that does not: it would be lost. */
    private void saveList() {
        if (report.dropped().isEmpty()) {
            act(t("save the list"), service::save, t("applied"));
            return;
        }
        confirm(Glyph.Kind.LOG, t("save the list without {0}?", few(report.dropped())), "", t("save the list"),
                () -> act(t("save the list"), service::save, t("applied")), null);
    }

    private void startSaved() {
        act(t("start") + "  ·  " + few(report.dropped()), service::resurrect, t("applied"));
    }

    private void forgetSaved() {
        AppsReport seen = report;
        confirm(Glyph.Kind.TRASH, t("forget {0}?", few(seen.dropped())), "", t("forget"),
                () -> act(t("forget") + "  ·  " + few(seen.dropped()), () -> service.forget(seen), t("applied")), null);
    }

    private void resetRestarts(App app) {
        act(t("back to 0") + "  ·  " + app.name(), () -> service.reset(app.name()), t("{0}: done", app.name()));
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
        AppsReport seen = report;
        withRoot(() -> act(on ? t("turn on at boot") : t("turn off at boot"), () -> service.boot(seen, on),
                on ? t("pm2 at boot") : t("pm2 not at boot")));
    }

    /** With npm, as the account when npm keeps its programs at home, as root when it does not. */
    private void installPm2() {
        if (service == null || closed || doing != null) {
            return;
        }
        String what = t("installing {0}", "pm2");
        begin(what);
        worker.execute(() -> {
            AppCommands.Place place;
            try {
                place = service.placeOfPm2();
            } catch (RuntimeException e) {
                Platform.runLater(() -> {
                    doing = null;
                    say(false, reason(e));
                    draw();
                });
                return;
            }
            Platform.runLater(() -> {
                doing = null;
                switch (place) {
                    case OWN -> act(what, () -> service.installPm2(false), null);
                    case ROOT -> withRoot(() -> act(what, () -> service.installPm2(true), null));
                    case NONE -> say(false, t("npm is missing"));
                }
                draw();
            });
        });
    }

    private void begin(String what) {
        doing = what;
        clearAnswer();
        draw();
    }

    /** Sends one command, says it is waiting, then says how it went and reads everything again. */
    private void act(String what, Supplier<CommandEntry> send, String done) {
        act(what, send, done, null);
    }

    /** @param after called with null once done or with what went wrong, for a card waiting on it; may be null */
    private void act(String what, Supplier<CommandEntry> send, String done, Consumer<String> after) {
        if (service == null || closed) {
            return;
        }
        // One at a time: the same thing asked for twice is not done twice.
        if (doing != null) {
            if (after != null) {
                after.accept(t("still busy: {0}", doing));
            }
            return;
        }
        begin(what);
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
                doing = null;
                if (result != null || done != null) {
                    say(result == null, result == null ? done : result);
                }
                draw();
                if (after != null) {
                    after.accept(result);
                }
                // What it listens on may have changed with it.
                sought = 0;
                roadAt = System.nanoTime() - ROAD_AGE + ROAD_SOON;
                refreshNow();
            });
        });
    }

    /** Says how it went, where what it runs was: what went well is only said for a moment. */
    private void say(boolean good, String text) {
        told = text;
        toldWell = good;
        draw();
        if (good) {
            PauseTransition read = new PauseTransition(Duration.seconds(4));
            read.setOnFinished(event -> {
                if (text.equals(told)) {
                    clearAnswer();
                    draw();
                }
            });
            read.play();
        }
    }

    private void clearAnswer() {
        told = null;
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
                ActionPreview.picture(scene(app, ActionPreview.Verb.REMOVE, report, lives)));
    }

    /** A button that shows what its action does to the app while the pointer rests on it. */
    private Button previewed(Button button, App app, ActionPreview.Verb verb) {
        ActionPreview.on(button, () -> scene(app, verb, report, lives));
        return button;
    }

    /**
     * What an action does to an app. A restart takes all its processes down until they are ready again; a reload has a
     * new one ready before the old one goes, two at a time from three processes on. What PM2 stops or deletes comes back
     * with the server while it is in its saved list: only the files and what they wrote stay for good.
     */
    static ActionPreview.Scene scene(App app, ActionPreview.Verb verb, AppsReport report, Lives lives) {
        int processes = Math.max(1, app.processes().size());
        com.kubo.model.apps.AfterRestart.Fate then = com.kubo.model.apps.AfterRestart.of(app, report, lives).fate();
        boolean removed = verb == ActionPreview.Verb.REMOVE;
        return ActionPreview.Scene.of(verb, app.name(), Glyph.Kind.TERMINAL)
                .units(processes, AppWords::processes)
                .named(app.processes().stream().map(process -> "#" + process.number()).toList())
                .pace(processes > 2 ? 2 : 1)
                .ports(app.ports().stream().map(App.Listening::port).toList())
                .running(app.online() > 0)
                .back(then == com.kubo.model.apps.AfterRestart.Fate.UNKNOWN ? null
                        : then == com.kubo.model.apps.AfterRestart.Fate.RUNS)
                .deleting(removed ? List.of(t("its place in pm2")) : List.of())
                .keeping(removed ? List.of(t("files"), t("logs")) : List.of());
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
            drawSilence();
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
        if (doing != null) {
            return;
        }
        List<MenuItem> items = new ArrayList<>();
        boolean running = app.online() > 0;
        boolean isPm2 = app.manager() == Manager.PM2;
        if (isPm2) {
            if (running) {
                items.add(item(t("restart"), () -> pm2(app, AppCommands.Pm2Verb.RESTART)));
            }
            if (app.cluster() && running) {
                items.add(item(t("reload"), () -> pm2(app, AppCommands.Pm2Verb.RELOAD)));
            }
            items.add(running ? item(t("stop"), () -> pm2(app, AppCommands.Pm2Verb.STOP))
                    : item(t("start"), () -> pm2(app, AppCommands.Pm2Verb.START)));
        } else {
            if (running) {
                items.add(item(t("restart"), () -> supervise(app, AppCommands.SupervisorVerb.RESTART)));
            }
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
            if (report.stopsAtBoot()) {
                items.add(item(t("start pm2 at boot"), this::toggleBoot));
            }
            if (app.restarts() > 0) {
                items.add(item(t("restarts back to 0"), () -> resetRestarts(app)));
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
        showOverlay(new NewAppCard(report, this::holder, service == null ? null : this::pick, service == null ? null
                : this::look, this::hideOverlay, (app, done) -> act(t("start") + "  ·  " + app.name(),
                () -> service.start(app), t("{0}: done", app.name()), ConfirmCard.closing(done, this::hideOverlay))));
    }

    /** What PM2 would run there, as the server says it. */
    private void look(String path, boolean npm, Consumer<Launch> found) {
        if (worker.isShutdown()) {
            return;
        }
        worker.execute(() -> {
            Launch launch;
            try {
                launch = service.look(path, npm);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Looking at what would run failed", e);
                launch = Launch.UNKNOWN;
            }
            Launch read = launch;
            Platform.runLater(() -> found.accept(read));
        });
    }

    /** Who is on this port already: null when nobody is, as far as was read. */
    private String holder(int port) {
        return report.apps().stream().filter(app -> app.ports().stream().anyMatch(one -> one.port() == port)).map(App::name)
                .findFirst().orElseGet(() -> network == null ? null : AppRoad.holder(network, port));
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

    /** Whether each of its processes writes a log of its own. */
    private static boolean apart(App app) {
        return app.processes().size() > 1 && (app.manager() == Manager.SUPERVISOR
                || app.processes().stream().map(AppProcess::outLog).distinct().count() > 1);
    }

    /** The process whose log is read: the one that was picked, or the first that fell, or the first. */
    private AppProcess written(App app) {
        return app.processes().stream().filter(one -> one.number() == process).findFirst().orElseGet(() -> app.processes()
                .stream().filter(AppProcess::failed).findFirst().orElse(app.first()));
    }

    /** One for each process that writes a log of its own; only the one that is read when they are many. */
    private void drawChips(App app) {
        logChips.getChildren().clear();
        if (!apart(app)) {
            return;
        }
        AppProcess read = written(app);
        Label whose = muted(t("process"));
        whose.setMinWidth(Region.USE_PREF_SIZE);
        logChips.getChildren().add(whose);
        for (AppProcess one : app.processes()) {
            if (app.processes().size() <= CHIPS || one == read) {
                Button chip = action("#" + one.number(), event -> hands(app).process(one.number()));
                Parts.lit(chip, one == read);
                logChips.getChildren().add(chip);
            }
        }
    }

    /** Another application, or the other of its logs: what was there goes before the next one answers. */
    private void newLog() {
        logEntries = List.of();
        logRead = false;
        logLost = null;
        logBar.clear();
        wantedLines = LOG_LINES;
        App app = chosen();
        logList.show(app == null ? "" : app.name(), List.of());
        drawSilence();
        readLog();
    }

    private void drawSilence() {
        logEmpty.setText(errors ? t("no error") : t("nothing written"));
        Parts.show(logEmpty, logRead && logEntries.isEmpty());
    }

    /** The log over the whole screen. */
    private void enlarge() {
        App app = chosen();
        if (app == null) {
            return;
        }
        LogCard card = new LogCard(this, errors ? t("errors") : t("output"), app.name() + (apart(app) ? "  #"
                + written(app).number() : ""), this::hideOverlay,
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
        if (logRead || logLost != null) {
            showLarge();
        } else {
            card.reading();
        }
    }

    private void showLarge() {
        App app = chosen();
        if (large != null && app != null && logRead) {
            large.show(app.name(), logEntries, false, false, following, wantedLines);
        }
        if (large != null && logLost != null) {
            large.unread(logLost);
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
        }
        logReading = true;
        boolean wantErrors = errors;
        String key = app.key();
        int count = wantedLines;
        AppProcess its = written(app);
        worker.execute(() -> {
            String text;
            try {
                text = service.log(its, wantErrors, count);
            } catch (RuntimeException e) {
                text = "!" + reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                logReading = false;
                logPulse.setRunning(false);
                App current = chosen();
                if (current != null && key.equals(current.key()) && wantErrors == errors
                        && written(current).number() == its.number()) {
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

    /** The newest line at the bottom, where a terminal puts it. "!" and why, when it was not read: what was there stays. */
    private void fillLog(App app, String text) {
        if (text.startsWith("!")) {
            logLost = text.substring(1);
            logBar.unread(logLost, this::readLog);
        } else {
            logLost = null;
            logBar.clear();
            logRead = true;
            logEntries = JournalEntry.lines(text);
            logList.show(app.name(), logEntries);
        }
        drawSilence();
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

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static String hex(Color colour) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(colour.getRed() * 255),
                Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255));
    }

    static String problem(CommandEntry entry) {
        String said = entry.error().isBlank() ? entry.output() : entry.error();
        said = said.strip();
        int end = said.indexOf('\n');
        // PM2 puts its name and how bad it is before what it says, in colours.
        String line = (end < 0 ? said : said.substring(0, end)).replaceAll("\\u001B\\[[;\\d]*m", "")
                .replaceFirst("^\\[PM2](?:\\[[A-Z]+])*\\s*", "");
        return line.isBlank() ? t("failed") : line;
    }

    static String reason(RuntimeException e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** Only for the previews: drawn as for somebody who may change things. */
    void handsForPreview() {
        forcedForPreview = true;
        onCode = onCode == null ? (path, app) -> { } : onCode;
        onSoftware = onSoftware == null ? () -> { } : onSoftware;
    }

    /** Only for the previews: one application picked, as if it had been clicked. */
    void chooseForPreview(String key) {
        choose(key);
    }

    /** Only for the previews: the network being read. */
    void readingForPreview() {
        roads = new Roads() {
            @Override
            public NetworkMap read() {
                return null;
            }

            @Override
            public void forget() {
            }
        };
        drawPicture();
    }

    /** Only for the previews: what is being done, or how it went. */
    void doingForPreview(String what, String answer, boolean good) {
        doing = what;
        told = answer;
        toldWell = good;
        draw();
    }

    /** Only for the previews: what they used until now. */
    ProcessHistory history() {
        return history;
    }

    void workersForPreview(int wanted) {
        showWorkers(chosen());
        if (overlay.getChildren().get(1) instanceof ScaleCard card) {
            card.want(wanted);
        }
    }

    void enlargeForPreview() {
        enlarge();
    }

    void deleteForPreview() {
        confirmDelete(chosen());
    }

    /** Only for the previews: the new app form, filled. */
    void newAppForPreview(boolean npm, String where, String port, int workers, Launch found) {
        NewAppCard card = new NewAppCard(report, this::holder, (kind, start, chosen) -> { }, null, this::hideOverlay,
                (app, done) -> { });
        card.fillForPreview(npm, where, port, workers, found);
        showOverlay(card);
    }

    /** Only for the previews: the list, scrolled or searched. */
    void findForPreview(String words) {
        find.setText(words);
    }
}
