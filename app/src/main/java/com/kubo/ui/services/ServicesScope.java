package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.command.Attention;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.Pace;
import com.kubo.connection.ServerConnection;
import com.kubo.files.FileBrowser;
import com.kubo.i18n.Words;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.FileText;
import com.kubo.model.files.PathKind;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.services.Action;
import com.kubo.model.services.BootState;
import com.kubo.model.services.BootStory;
import com.kubo.model.services.Change;
import com.kubo.model.services.Door;
import com.kubo.model.services.Fault;
import com.kubo.model.services.Lifeline;
import com.kubo.model.services.Move;
import com.kubo.model.services.Removal;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Signal;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Trouble;
import com.kubo.model.services.UnitDraft;
import com.kubo.model.services.UnitFacts;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.services.ServiceCommands;
import com.kubo.services.ServiceControl;
import com.kubo.services.ServiceHistory;
import com.kubo.services.ServiceReader;
import com.kubo.services.ServiceReading.Look;
import com.kubo.services.ServiceSettings;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Attentive;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.CureBar;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.ItsScreen;
import com.kubo.ui.Journal;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Missed;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.RootButton;
import com.kubo.ui.RootWatch;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Steady;
import com.kubo.ui.Tile;
import com.kubo.ui.apps.AppsScope;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.Stop;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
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

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What systemd keeps running: all of it on the left, what needs something done first, and on the right the one that is
 * picked: who comes to it, what it takes or why it does not run, what happened to it, and under that what it writes.
 *
 * <p>Reading needs nothing special. Changing needs root. What cannot be undone asks for the name of the service; what
 * others feel asks once; the rest is done on the click. The two that would cut this very connection are refused; see
 * {@link Lifeline}.
 */
public final class ServicesScope extends StackPane {

    /** The name this screen answers to in {@link Attention}. */
    public static final String ATTENTION = "SERVICES";

    /** Looks at the code of a service, in its folder, with what restarts it once that was changed. */
    public interface Code {
        void look(ServicesScope screen, String folder, ServiceUnit unit);
    }

    /** A service that was left as it is, for what its program finds wrong in its settings. */
    private record Refused(String unit, Action action, String words) {
    }

    private static final System.Logger LOG = System.getLogger(ServicesScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** What the frame of a tile takes of its width. */
    private static final double FRAME = 42;
    private static final long FILES_AGE = 300_000_000_000L;
    private static final long ROAD_AGE = 120_000_000_000L;
    /** What just started takes a moment to listen, or to fall. */
    private static final Duration SOON = Duration.seconds(4);
    /** How busy the processors are takes two readings: the second one comes this long after the first. */
    private static final Duration SECOND = Duration.seconds(3);
    /** So many of the places it reads its settings from are beside what it runs. */
    private static final int PLACES = 2;

    private final ServiceReader reader;
    private final ServiceControl control;
    /** Only for walking the server's folders from the new service card, and for the two cures that change a file. */
    private final FileBrowser browser;
    private final RootSession root;
    private final ServerConnection connection;
    private final CommandService commands;
    private final ServerConsole console;
    private final ExecutorService worker = alone("kubo-services");
    private final ExecutorService looker = alone("kubo-services-look");
    private final ExecutorService roadWorker = alone("kubo-services-road");
    /** The state of the machine drifts slowly: a reading every half minute, held back while behind. */
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> tick()));
    private final Pace pace = Attentive.pace(this);

    private final ServicesList list = new ServicesList();
    private final ServicePicture picture = new ServicePicture();
    private final ServiceHistory history = new ServiceHistory();
    private final UnitLog log;
    /** The first reading, as the journal of what is being asked. */
    private final Journal journal = new Journal(ServicesScope::words);
    private Runnable stopJournal = () -> { };

    private final Label who = new Label();
    private final Label tally = new Label();
    private final TextField find = new TextField();
    private final Button logButton = action(t("commands"), event -> toggleConsole(false));
    private final Button shellButton = action(t("shell"), event -> toggleConsole(true));
    private final Label statusMode = new Label(t("services"));
    private final Label statusMessage = new Label("");
    private final Label readLabel = new Label("");
    private final Label clockLabel = new Label("");
    private final HBox line = new HBox(16);
    private final CureBar bar = new CureBar();
    private final Tiles tiles = new Tiles();
    private final StackPane body = new StackPane();
    private Tile listTile;
    private Tile serviceTile;
    private Tile logTile;
    private Tile consoleTile;

    private ServicesReport report = ServicesReport.EMPTY;
    private Map<String, List<Change>> changes = Map.of();
    /** When the files the services run on were last looked at, 0 when they are to be looked at now. */
    private long filesAt;
    private String chosen = "";
    private Look look;
    /** How it was when it was looked at. */
    private String looked = "";
    /** The one whose journal was read when it was picked. */
    private String opened = "";
    private String whoText = "you@server";
    /** A service to pick as soon as a reading has it. */
    private String preferred;
    private AppsScope.Roads roads;
    private Code code;
    private NetworkMap network;
    private Map<Integer, Color> ports = Map.of();
    private boolean roadReading;
    /** The last reading of the network gave nothing. */
    private boolean roadLost;
    /** Something changed while it was being read. */
    private boolean roadOld;
    private long roadAt = System.nanoTime();
    /** What is being done, null when nothing is. */
    private String doing;
    /** How the last thing done went, null once it was read. */
    private String told;
    private boolean toldWell;
    private Refused refused;
    private boolean everRead;
    /** Why the last reading failed, what is on screen being older; null once one succeeds. */
    private String lost;
    /** Only for the previews: drawn as for an account that may change things. */
    private boolean forcedForPreview;
    private boolean reading;
    /** Something changed while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    private boolean closed;
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public ServicesScope(ServiceReader reader, ServiceControl control, ServerConnection connection,
                         CommandService commands, RootSession root) {
        this.reader = reader;
        this.control = control;
        this.root = root;
        this.connection = connection;
        this.commands = commands;
        this.browser = connection == null ? null : new FileBrowser(connection, commands);
        if (browser != null) {
            browser.setRootSession(root);
        }
        this.console = new ServerConsole(connection, commands, root, "SERVICES", CommandService.Origin.SERVICES, Set.of());
        getStyleClass().add("scope-view");
        if (connection != null) {
            whoText = connection.target().username() + "@" + connection.target().host();
        }
        log = new UnitLog(this, reader, control, looker, logHands());
        keepMenu();

        list.setOnSelect(unit -> choose(unit.name()));
        list.setOnOpen(unit -> log.enlarge());
        list.setOnMenu(this::showMenu);
        list.setOnBoot(this::showBoot);
        stopJournal = journal.follow(commands, CommandService.Origin.SERVICES);

        BorderPane layout = new BorderPane(body);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        body.getChildren().setAll(buildBody(), journal);
        body.setMinHeight(0);
        tiles.setVisible(false);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    private static ExecutorService alone(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The menu goes away on any press, scroll or Escape in the screen, and when the window loses focus. */
    private void keepMenu() {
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
    }

    /** Where the way to each service is read; without it the screen says nothing of who comes to them. */
    public void setRoads(AppsScope.Roads roads) {
        this.roads = roads;
    }

    /** What looks at the code of the services that were written here. */
    public void setOnCode(Code code) {
        this.code = code;
    }

    public void start() {
        journal.start(t("reading"), whoText);
        RootWatch.attach(this, () -> {
            log.rootChanged();
            looked = "";
            readAgain();
        });
        refresh();
        poll.play();
        log.start();
    }

    /** The window is in front again: read now rather than at the next tick. */
    public void resume() {
        refresh();
    }

    /** Picks this service as soon as it is known, as if it had been clicked. */
    public void prefer(String unit) {
        preferred = unit == null || unit.isBlank() ? null : unit;
        if (everRead && takePreferred()) {
            draw();
        }
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        log.stop();
        stopJournal.run();
        hideMenu();
        console.shutdown();
        worker.shutdownNow();
        looker.shutdownNow();
        roadWorker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label window = new Label(t("services"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(keeper());
        RootButton rootButton = new RootButton(root, verification(), this::showOverlay, this::hideOverlay);
        HBox top = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("services"), window, who, rootButton);

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, action(t("re-read"), event -> readAgain()), action(t("new service"), event -> openBuilder()),
                action(t("apps"), event -> showApps()), action(t("tasks"), event -> showTasks()), logButton, shellButton, gap,
                tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(top, row);
    }

    private Region buildBody() {
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find a service"));
        find.textProperty().addListener((observable, before, now) -> list.find(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                list.requestFocus();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                list.requestFocus();
            }
        });
        list.setMinSize(0, 0);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox services = new VBox(12, find, list);
        services.setMinHeight(0);
        listTile = new Tile(t("services"), services).accent("tile-cyan");

        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(26);
        picture.setMinSize(0, 0);
        VBox.setVgrow(picture, Priority.ALWAYS);
        VBox.setMargin(picture, new Insets(12, 0, 0, 0));
        VBox column = new VBox(4, line, bar, picture);
        column.setMinSize(0, 0);
        serviceTile = new Tile(t("service"), column).accent("tile-violet");

        logTile = new Tile(t("journal"), log).accent("tile-green");
        // The log and the shell: there when asked for, in the place of the journal.
        console.setFramed();
        consoleTile = new Tile(t("commands"), console).accent("tile-green");
        consoleTile.setVisible(false);
        tiles.getStyleClass().add("tiles");
        return tiles;
    }

    /** The list has the whole height; the picture is over the journal beside it, or over the shell when that is open. */
    private final class Tiles extends Region {

        private static final double GAP = 18;

        @Override
        protected void layoutChildren() {
            if (getChildren().isEmpty()) {
                getChildren().setAll(listTile, serviceTile, logTile, consoleTile);
            }
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            double side = Math.round(Math.max(330, Math.min(420, w * 0.29)));
            double wide = w - side - GAP;
            picture.setPrefHeight(picture.needed(wide - FRAME));
            boolean typing = consoleTile.isVisible();
            // The journal is never without its last lines; all of it is one click away.
            double low = typing ? Math.max(230, (h - GAP) * 0.44) : Math.max(150, (h - GAP) * 0.25);
            double top = Math.round(Math.min(h - GAP - low, serviceTile.prefHeight(wide)));
            listTile.resizeRelocate(x, y, side, h);
            serviceTile.resizeRelocate(x + side + GAP, y, wide, top);
            (typing ? consoleTile : logTile).resizeRelocate(x + side + GAP, y + top + GAP, wide, h - top - GAP);
        }
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        readLabel.getStyleClass().add("status-fact");
        clockLabel.getStyleClass().add("status-fact");
        return new com.kubo.ui.FootBar(statusMode, statusMessage, clockLabel, readLabel);
    }

    /** Shows the log of the commands, or the shell; the same button again puts it away. */
    private void toggleConsole(boolean shell) {
        boolean away = consoleTile.isVisible() && console.showingShell() == shell;
        if (!away) {
            if (shell) {
                console.showShell();
            } else {
                console.showLogs();
            }
            consoleTile.setTitle(shell ? t("shell") : t("commands"));
        }
        consoleTile.setVisible(!away);
        logTile.setVisible(away && unit() != null);
        Parts.lit(logButton, !away && !shell);
        Parts.lit(shellButton, !away && shell);
        tiles.requestLayout();
    }

    // Reading

    private void tick() {
        if (Attention.holds(ATTENTION) && pace.rested()) {
            refresh();
            if (System.nanoTime() - roadAt > ROAD_AGE) {
                readRoads();
            }
        }
    }

    /** Everything from the start: what this account sees, or what runs, is not the same any more. */
    private void readAgain() {
        filesAt = 0;
        looked = "";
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
        if (reader == null || reading || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        pace.begins();
        boolean files = filesAt == 0 || System.nanoTime() - filesAt > FILES_AGE;
        worker.execute(() -> {
            ServicesReport read;
            Map<String, List<Change>> written = null;
            try {
                read = reader.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the services failed", e);
                Platform.runLater(() -> failed(reason(e)));
                return;
            }
            if (files && !read.absent()) {
                try {
                    written = reader.changes(read);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "Looking at the files of the services failed", e);
                }
            }
            Map<String, List<Change>> since = written;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (closed) {
                    return;
                }
                if (since != null) {
                    filesAt = System.nanoTime();
                }
                apply(read, since == null ? changes : since);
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
        if (!everRead && lost == null) {
            journal.finish(Words.context("journal", "read"), why);
        }
        lost = why;
        draw();
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(ServicesReport read, Map<String, List<Change>> written) {
        boolean first = !everRead;
        report = read;
        changes = written;
        lost = null;
        everRead = true;
        history.add(read);
        if (!takePreferred() && unit() == null) {
            pick(first(read, written));
        }
        draw();
        if (first) {
            journal.finish(Words.context("journal", "read"), null);
            if (reader != null && !read.absent()) {
                after(SECOND, this::refresh);
                readRoads();
            }
        }
        lookIfOther();
    }

    private ServiceUnit first(ServicesReport read, Map<String, List<Change>> written) {
        list.show(read, written, ports, history);
        return list.first();
    }

    private static void after(Duration time, Runnable what) {
        PauseTransition soon = new PauseTransition(time);
        soon.setOnFinished(event -> what.run());
        soon.play();
    }

    private boolean takePreferred() {
        if (preferred == null) {
            return false;
        }
        for (ServiceUnit unit : report.units()) {
            if (unit.name().equals(preferred) || unit.shortName().equals(preferred)) {
                preferred = null;
                pick(unit);
                lookIfOther();
                return true;
            }
        }
        return false;
    }

    /** Reads who comes to them and what they call, on its own: nothing else waits for it. */
    private void readRoads() {
        if (roads == null || roadReading || closed || roadWorker.isShutdown() || report.units().isEmpty()) {
            return;
        }
        roadReading = true;
        drawPicture();
        roadWorker.execute(() -> {
            NetworkMap read = null;
            try {
                read = roads.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the network for the services failed", e);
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

    // The service that is picked

    private ServiceUnit unit() {
        return report.unit(chosen);
    }

    private void pick(ServiceUnit unit) {
        if (unit == null || unit.name().equals(chosen)) {
            return;
        }
        chosen = unit.name();
        look = null;
        looked = "";
        told = null;
        list.choose(chosen);
    }

    private void choose(String name) {
        ServiceUnit unit = report.unit(name);
        if (unit == null) {
            return;
        }
        pick(unit);
        list.choose(name);
        drawChosen();
        drawStatus();
        lookIfOther();
    }

    /** All that says it is not as it was when it was looked at: it started, stopped, or its files changed. */
    private String now(ServiceUnit unit) {
        UnitFacts facts = report.facts(unit.name());
        return String.join(" ", unit.name(), unit.activeState(), unit.subState(), unit.boot().name(), String.valueOf(facts.since()),
                String.valueOf(facts.stopped()), String.valueOf(facts.restarts()), String.valueOf(facts.settled()),
                String.valueOf(facts.stale()), String.valueOf(facts.dropIns()));
    }

    /** Its life, its files, and why it failed: read when it is picked, and again when something happened to it. */
    private void lookIfOther() {
        ServiceUnit unit = unit();
        if (unit == null) {
            return;
        }
        String now = now(unit);
        if (now.equals(looked)) {
            return;
        }
        boolean same = opened.equals(unit.name());
        opened = unit.name();
        looked = now;
        if (reader == null || closed || looker.isShutdown()) {
            return;
        }
        ServicesReport known = report;
        looker.execute(() -> {
            Look read = null;
            try {
                read = reader.look(unit.name(), known);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Looking at one service failed", e);
            }
            Look answer = read;
            Platform.runLater(() -> {
                if (closed || !unit.name().equals(chosen)) {
                    return;
                }
                if (answer == null) {
                    // Asked again once the line is back.
                    Missed.in(picture, () -> {
                        looked = "";
                        lookIfOther();
                    });
                    return;
                }
                looked(answer);
            });
        });
        if (same) {
            log.readJournal();
        }
    }

    /** One service, as it was looked at. */
    void looked(Look answer) {
        Missed.over(picture);
        look = answer;
        log.file(answer.file());
        drawChosen();
    }

    private UnitLog.Hands logHands() {
        return new UnitLog.Hands() {
            @Override
            public boolean may() {
                return ServicesScope.this.may();
            }

            @Override
            public boolean rootOn() {
                return root != null && root.isElevated();
            }

            @Override
            public void withRoot(Runnable action) {
                ServicesScope.this.withRoot(action, null);
            }

            @Override
            public void say(boolean good, String words) {
                ServicesScope.this.say(good, words);
            }

            @Override
            public void show(Region card) {
                showOverlay(card);
            }

            @Override
            public void hide() {
                hideOverlay();
            }

            @Override
            public void read() {
                drawPicture();
            }
        };
    }

    // Drawing

    private void draw() {
        drawEmpty();
        drawHeader();
        drawStatus();
        drawList();
        drawChosen();
    }

    /** What there is instead of the tiles on a server without systemd, or that did not answer. */
    private void drawEmpty() {
        boolean unread = !everRead && lost != null;
        boolean none = everRead && report.units().isEmpty();
        tiles.setVisible(everRead && !none);
        while (body.getChildren().size() > 2) {
            body.getChildren().remove(1);
        }
        if (!unread && !none) {
            return;
        }
        boolean absent = report.absent();
        VBox why = unread ? Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, t("not read"), Parts.lower(lost), reading
                ? Pulse.waiting(t("reading")) : KuboCard.small(t("re-read"), () -> {
                    refreshNow();
                    drawEmpty();
                })) : Parts.empty(Glyph.Kind.PULSE, MapSigns.CYAN, absent ? t("no systemd") : t("no service"), absent
                || report.unreadable().isEmpty() ? null : t(report.unreadable().get(0)));
        why.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        body.getChildren().add(1, why);
    }

    private String keeper() {
        return connection == null ? "systemd" : connection.keeper();
    }

    private void drawHeader() {
        int all = report.units().size();
        int look = list.toLookAt().size();
        tally.setText(!everRead || all == 0 ? "" : (all == 1 ? t("1 service") : t("{0} services", all)) + (look == 0 ? ""
                : "  ·  " + t("{0} to look at", look)));
    }

    /** The worst there is to say, with the names of those it is about. */
    private void drawStatus() {
        List<ServiceUnit> look = list.toLookAt();
        String mode = t("services");
        String style = "status-mode-ok";
        String message = "";
        if (lost != null) {
            mode = t("not read");
            style = "status-mode-error";
            message = Parts.lower(lost);
        } else if (!everRead) {
            mode = t("reading");
            style = "status-mode-busy";
            message = keeper();
        } else if (report.units().isEmpty()) {
            mode = t("note");
            style = "status-mode-busy";
            message = report.absent() ? t("no systemd") : t("no service");
        } else if (!look.isEmpty()) {
            // The worst comes first, and those that are in the same trouble are named with it.
            ServiceUnit worst = look.get(0);
            mode = trouble(worst);
            style = worst.failed() || report.falling(worst) ? "status-mode-error" : "status-mode-busy";
            String same = mode;
            message = few(look.stream().filter(unit -> trouble(unit).equals(same)).map(ServiceUnit::shortName).toList());
        } else {
            message = t("everything up");
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", style);
        statusMessage.setText(message);
        if (lost == null) {
            readLabel.setText(everRead ? t("read at {0}", LocalTime.now().format(CLOCK)) : "");
        }
        // What happened to them is told in the time of the server, as in their journal.
        LocalDateTime there = !everRead || report.host().now() == null ? null : ServiceWords.clock(report);
        boolean other = there != null && Math.abs(ChronoUnit.MINUTES.between(there, LocalDateTime.now())) >= 2;
        clockLabel.setText(other ? t("server clock {0}", Figures.when(there, there)) : "");
        Parts.show(clockLabel, other);
    }

    private String trouble(ServiceUnit unit) {
        return switch (unit.standing()) {
            case FAILED -> Words.context("service", "failed");
            case NOT_RUNNING -> Words.context("service", "stopped");
            case WILL_NOT_RETURN, RUNNING, IDLE -> report.falling(unit) ? Words.context("service", "falling")
                    : unit.standing() == Standing.WILL_NOT_RETURN ? t("lost at reboot") : t("to restart");
        };
    }

    private static String few(List<String> names) {
        String few = String.join(", ", names.subList(0, Math.min(3, names.size())));
        return names.size() > 3 ? few + ", " + t("{0} more", names.size() - 3) : few;
    }

    private void drawList() {
        list.show(report, changes, ports, history);
    }

    private void drawChosen() {
        if (Steady.waits(this::drawChosen, line, bar)) {
            return;
        }
        ServiceUnit unit = unit();
        serviceTile.setVisible(unit != null);
        logTile.setVisible(unit != null && !consoleTile.isVisible());
        log.show(unit);
        if (unit == null) {
            return;
        }
        UnitFacts facts = report.facts(unit.name());
        serviceTile.setTitle(unit.shortName());
        serviceTile.setTag(unit.description().equals(unit.name()) || unit.description().equals(unit.shortName()) ? ""
                : unit.description());
        boolean mine = Removal.refusal(unit.name(), facts.file()) == null;
        log.setChanges(connection != null && mine ? () -> edit(facts.file(), 0) : null, may() && there(unit) ? () -> showSettings(
                unit) : null, look != null && !look.settings().isBlank());
        drawLine(unit, facts);
        drawBar(unit, facts);
        drawPicture();
        tiles.requestLayout();
    }

    private static boolean there(ServiceUnit unit) {
        return !unit.load().equals("not-found");
    }

    /** What it runs and what can be done to it; what is being done, or how it went, in their place. */
    private void drawLine(ServiceUnit unit, UnitFacts facts) {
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
            its(unit, facts);
        }
        line.getChildren().add(gap);
        if (doing != null) {
            line.getChildren().add(Pulse.waiting(doing));
        } else {
            line.getChildren().addAll(verbs(unit, facts));
        }
    }

    /** What it runs, where its settings are, and the screen that is about it. */
    private void its(ServiceUnit unit, UnitFacts facts) {
        Set<String> runs = ServiceSettings.code(facts);
        String program = runs.isEmpty() ? facts.program() : runs.iterator().next();
        if (!program.isEmpty()) {
            Label path = muted(program);
            path.setWrapText(false);
            path.setMinWidth(40);
            path.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
            line.getChildren().add(path);
        }
        String folder = !facts.folder().isEmpty() ? facts.folder() : runs.isEmpty() ? "" : program.substring(0, Math.max(0,
                program.lastIndexOf('/')));
        if (code != null && facts.written(unit.name()) && folder.length() > 1) {
            line.getChildren().add(action(t("its code"), event -> code.look(this, folder, unit)));
        }
        if (look != null) {
            look.reads().stream().limit(PLACES).forEach(place -> line.getChildren().add(action(place.path(), event -> {
                if (place.folder()) {
                    show(place.path(), true);
                } else {
                    edit(place.path(), 0);
                }
            })));
        }
        Server server = connection == null ? null : Servers.of(connection);
        Optional<ItsScreen> screen = ItsScreen.of(unit.name());
        if (server != null && screen.isPresent()) {
            line.getChildren().add(action(screen.get().verb(), event -> server.openScreen(screen.get().key())));
        }
        if (Lifeline.carriesTheConnection(unit.name())) {
            Label carries = muted(t("carries this connection"));
            carries.setMinWidth(Region.USE_PREF_SIZE);
            line.getChildren().add(carries);
        }
    }

    private List<Node> verbs(ServiceUnit unit, UnitFacts facts) {
        List<Node> verbs = new ArrayList<>();
        if (!there(unit) || unit.boot() == BootState.MASKED || unit.load().equals("masked")) {
            return verbs;
        }
        if (!may()) {
            if (control != null) {
                verbs.add(muted(t("needs root")));
            }
            return verbs;
        }
        for (Action action : offered(unit, facts)) {
            Button button = previewed(action, unit);
            if (action == Action.START && unit.standing().wrong()) {
                button.getStyleClass().add("apps-warn");
            }
            verbs.add(button);
        }
        if (Removal.refusal(unit.name(), facts.file()) == null) {
            Button delete = action(t("delete"), event -> askRemoval(unit, facts.file()));
            ActionPreview.on(delete, () -> removal(unit));
            delete.getStyleClass().add("port-danger");
            verbs.add(delete);
        }
        return verbs;
    }

    /** What it may be told now. Where it carries this connection, what could leave the server without a network is not there. */
    private static List<Action> offered(ServiceUnit unit, UnitFacts facts) {
        if (!unit.active()) {
            return List.of(Action.START);
        }
        List<Action> offered = new ArrayList<>();
        boolean stops = Lifeline.refusal(Action.STOP, unit.name()) == null;
        // One that ran and ended is still up for systemd: to start it would do nothing. One that is at work is left to it.
        if (!unit.oneShot() || stops && unit.activeState().equals("active")) {
            offered.add(Action.RESTART);
        }
        if (facts.reloads()) {
            offered.add(Action.RELOAD);
        }
        if (stops) {
            offered.add(Action.STOP);
        }
        return offered;
    }

    /** It does one thing and ends. One that others stop with only stands for them. */
    private boolean once(ServiceUnit unit) {
        return unit.oneShot() && held(unit).isEmpty();
    }

    /** What keeps what runs from being what is written, and what to do about it. */
    private void drawBar(ServiceUnit unit, UnitFacts facts) {
        List<Change> its = changes.getOrDefault(unit.name(), List.of());
        if (refused != null && refused.unit().equals(unit.name())) {
            Refused left = refused;
            ServiceSettings.Place place = ServiceSettings.place(left.words());
            bar.say(t("left as it is, its settings are wrong: {0}", left.words()), place == null || connection == null ? null
                    : t("open the file"), () -> edit(place.path(), place.line()));
            bar.also(switch (left.action()) {
                case START -> t("start anyway");
                case RELOAD -> t("reload anyway");
                default -> t("restart anyway");
            }, () -> act(left.action(), unit, false, null));
        } else if (unit.running() && !its.isEmpty()) {
            // Its environment is only given to it when it starts.
            boolean reads = facts.reloads() && its.stream().allMatch(change -> change.kind() == Change.Kind.SETTINGS
                    && !facts.environment().contains(change.path()));
            Action cure = reads ? Action.RELOAD : Action.RESTART;
            bar.say(ServiceWords.since(its, report), may() && doing == null ? verb(cure, unit) : null, () -> ask(cure, unit));
        } else {
            bar.clear();
        }
    }

    private void drawPicture() {
        ServiceUnit unit = unit();
        if (unit == null) {
            return;
        }
        Fault fault = Fault.of(unit, report, look == null ? Trouble.NONE : look.trouble(), log.written());
        Stop holder = fault != null && fault.kind() == Fault.Kind.PORT_TAKEN ? ServiceRoad.holder(network, report, unit,
                fault.code()) : null;
        AppRoad road = ServiceRoad.of(network, unit, report);
        boolean awaited = road == null && roads != null && (roadReading || network == null && !roadLost);
        double before = picture.needed(picture.getWidth());
        picture.show(report, unit, look, fault, holder, road, awaited, history, reader == null && !forcedForPreview ? null
                : hands(unit));
        if (before != picture.needed(picture.getWidth())) {
            tiles.requestLayout();
        }
    }

    private ServicePicture.Hands hands(ServiceUnit unit) {
        return new ServicePicture.Hands() {
            @Override
            public boolean may() {
                return ServicesScope.this.may() && doing == null;
            }

            @Override
            public void act(Action action) {
                ask(action, unit);
            }

            @Override
            public void start(String other) {
                ServiceUnit needed = report.unit(other);
                if (needed != null) {
                    ServicesScope.this.act(Action.START, needed, true, null);
                }
            }

            @Override
            public void pick(String other) {
                choose(other);
            }

            @Override
            public void app(String key) {
                if (connection != null) {
                    com.kubo.ui.apps.AppsWindow.open(connection, commands, root, key);
                }
            }

            @Override
            public void task(String timer) {
                if (connection != null) {
                    com.kubo.ui.tasks.TasksWindow.open(connection, commands, root, timer);
                }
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
            public void limits() {
                showLimits(unit);
            }

            @Override
            public void signals(double x, double y) {
                showSignals(unit, x, y);
            }

            @Override
            public void settings() {
                showSettings(unit);
            }

            @Override
            public void unitFile() {
                UnitFacts facts = report.facts(unit.name());
                if (Removal.refusal(unit.name(), facts.file()) == null) {
                    ServicesScope.this.edit(facts.file(), 0);
                } else {
                    log.showFile(true);
                }
            }

            @Override
            public void show(String path, boolean folder) {
                ServicesScope.this.show(path, folder);
            }

            @Override
            public void edit(String path, int line) {
                ServicesScope.this.edit(path, line);
            }

            @Override
            public void makeExecutable(String path) {
                ServicesScope.this.makeExecutable(path);
            }

            @Override
            public void toUnixLines(String path) {
                ServicesScope.this.toUnixLines(path);
            }

            @Override
            public Runnable root() {
                boolean more = control != null && control.available() && control.needsPassword();
                return more ? () -> withRoot(() -> { }, null) : null;
            }
        };
    }

    // The files of a service

    /** A folder in the files screen, or a file where it is. */
    private void show(String path, boolean folder) {
        if (connection != null) {
            com.kubo.ui.files.FilesWindow.reveal(connection, commands, root, path, folder);
        }
    }

    /** One of its files, to be changed: once saved, what runs may not be what is written any more. */
    private void edit(String path, int line) {
        if (connection != null) {
            com.kubo.ui.files.FilesWindow.edit(connection, commands, root, path, line, saved -> {
                filesAt = 0;
                looked = "";
                refreshNow();
            });
        }
    }

    private void makeExecutable(String path) {
        Trouble trouble = look == null ? Trouble.NONE : look.trouble();
        PermissionMode mode = PermissionMode.parseSymbolic(trouble.file(path).mode()).orElse(null);
        if (browser != null && mode != null) {
            send(null, () -> browser.changeMode(path, mode.runnable()), t("make it executable"), t("applied"));
        }
    }

    /** The same text with the line endings of this system, asked first: the file is written again. */
    private void toUnixLines(String path) {
        if (browser == null) {
            return;
        }
        showOverlay(new ConfirmCard(Glyph.Kind.LOG, t("convert the line endings of {0}?", ServiceWords.name(path)), path, null,
                t("convert"), false, done -> send(ConfirmCard.closing(done, this::hideOverlay), () -> {
                    FileText text = browser.read(path);
                    if (text.failed() || text.readOnly()) {
                        throw new IllegalStateException(text.failed() ? text.error() : text.readOnlyReason());
                    }
                    return browser.write(path, text.text(), false, Optional.of(text.version()));
                }, t("convert its line endings"), t("applied")), this::hideOverlay));
    }

    // Cards

    private void showLimits(ServiceUnit unit) {
        UnitFacts facts = report.facts(unit.name());
        showOverlay(new LimitCard(unit.shortName(), facts, (resource, value, done) -> send(done, () -> control.setLimit(resource,
                value, unit.name()), t("limiting {0}", unit.shortName()), null), this::hideOverlay));
    }

    private void showSettings(ServiceUnit unit) {
        UnitFacts facts = report.facts(unit.name());
        showOverlay(new SettingsCard(unit.shortName(), ServiceCommands.dropInFile(unit.name()), look == null ? "" : look.settings(),
                facts.policy(), facts.pause(), new SettingsCard.Hands() {
                    @Override
                    public void save(String content, Consumer<String> done) {
                        send(done, () -> {
                            CommandEntry written = control.saveOverride(unit.name(), content);
                            // No point telling systemd to re-read a file that was never written.
                            return written.success() ? control.reloadUnits() : written;
                        }, t("saving"), null);
                    }

                    @Override
                    public void remove(Consumer<String> done) {
                        send(done, () -> {
                            CommandEntry gone = control.removeOverride(unit.name());
                            return gone.success() ? control.reloadUnits() : gone;
                        }, t("removing"), null);
                    }
                }, this::hideOverlay));
    }

    /** What the last start of the server was made of, one thing after another. */
    private void showBoot() {
        KuboCard card = new KuboCard(Glyph.Kind.CLOCK, KuboCard.CYAN, t("last start of the server"), "", this::hideOverlay);
        card.setMark(t("start-up"));
        card.setPrefWidth(940);
        card.setMaxWidth(940);
        java.time.Instant now = report.host().now();
        if (now != null && report.host().up() > 0) {
            card.setSubtitle(Figures.when(ServiceWords.local(now.minusMillis(report.host().up()), report.host().zone()),
                    ServiceWords.clock(report)) + "  ·  " + Figures.took(report.boot().total()));
        }
        VBox inside = new VBox(Pulse.waiting(t("reading")));
        card.add(inside);
        showOverlay(card);
        if (reader == null || worker.isShutdown()) {
            return;
        }
        worker.execute(() -> {
            BootStory read = null;
            String trouble = null;
            try {
                read = reader.boot();
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            BootStory story = read;
            String why = trouble;
            Platform.runLater(() -> {
                if (why != null) {
                    inside.getChildren().setAll(Parts.muted(Parts.lower(why)));
                } else {
                    showBoot(inside, story);
                }
            });
        });
    }

    private void showBoot(VBox inside, BootStory story) {
        inside.getChildren().setAll(new BootMap(report, story == null ? new BootStory(List.of()) : story, name -> {
            hideOverlay();
            choose(name);
        }));
    }

    /** The signals, as a menu. The ones that end the service ask first. */
    private void showSignals(ServiceUnit unit, double x, double y) {
        List<MenuItem> items = new ArrayList<>();
        for (Signal signal : Signal.values()) {
            if (Lifeline.refusal(signal, unit.name()) != null) {
                continue;
            }
            String words = signalWords(signal);
            MenuItem item = item(signal.signalName().toLowerCase(Locale.ROOT) + (words.isEmpty() ? "" : "   " + words),
                    () -> askSignal(signal, unit));
            if (signal.rough()) {
                item.getStyleClass().add("redis-menu-danger");
            }
            items.add(item);
        }
        showMenu(items, x, y);
    }

    private static String signalWords(Signal signal) {
        return switch (signal) {
            case HUP -> t("reads its settings again");
            case USR1, USR2 -> "";
            case TERM -> t("stop");
            case KILL -> t("cut at once");
        };
    }

    private void askSignal(Signal signal, ServiceUnit unit) {
        String name = signal.signalName().toLowerCase(Locale.ROOT);
        String sending = t("sending {0}", name);
        String sent = t("{0} sent to {1}", name, unit.shortName());
        if (!signal.rough()) {
            send(null, () -> control.signal(signal, false, unit.name()), sending, sent);
            return;
        }
        // What systemd does when it ends this way, as far as its settings were read.
        String policy = report.facts(unit.name()).policy();
        boolean again = policy.equals("always") || signal == Signal.KILL && (policy.equals("on-failure")
                || policy.equals("on-abnormal") || policy.equals("on-abort"));
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("send {0} to {1}?", name, unit.shortName()), "", null,
                t("send {0}", name), true, done -> send(ConfirmCard.closing(done, this::hideOverlay), () -> control.signal(signal,
                signal == Signal.KILL, unit.name()), sending, sent), this::hideOverlay);
        ActionPreview.Scene scene = ActionPreview.Scene.of(again ? ActionPreview.Verb.RESTART : signal == Signal.KILL
                ? ActionPreview.Verb.FORCE_OFF : ActionPreview.Verb.STOP, unit.shortName(), ServiceWords.sign(unit))
                .running(unit.running()).called(name);
        card.picture(ActionPreview.picture(again ? scene.says(t("ends, then systemd starts it again"))
                : scene.back(returns(unit))));
        showOverlay(card);
    }

    // The menu

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private void showMenu(List<MenuItem> items, double x, double y) {
        hideMenu();
        ContextMenu shown = new ContextMenu(items.toArray(new MenuItem[0]));
        // A context menu is a window of its own, so Kubo's stylesheet does not reach it by itself.
        shown.getStyleClass().add("redis-context-menu");
        shown.setAutoHide(true);
        shown.setOnHidden(event -> {
            if (menu == shown) {
                menu = null;
            }
        });
        menu = shown;
        shown.show(this, x, y);
    }

    /** What can be done with the service that was right clicked, and the two things in one that are often wanted. */
    private void showMenu(ServiceUnit unit, double[] at) {
        if (doing != null) {
            return;
        }
        UnitFacts facts = report.facts(unit.name());
        List<MenuItem> items = new ArrayList<>();
        boolean masked = unit.boot() == BootState.MASKED || unit.load().equals("masked");
        if (may() && there(unit)) {
            if (masked) {
                items.add(item(t("allow it to start"), () -> ask(Action.UNMASK, unit)));
            } else {
                offered(unit, facts).forEach(action -> items.add(item(verb(action, unit), () -> ask(action, unit))));
                if (unit.boot() == BootState.DISABLED) {
                    items.add(item(t("turn on at boot"), () -> ask(Action.ENABLE, unit)));
                } else if (unit.boot() == BootState.ENABLED && Lifeline.refusal(Action.DISABLE, unit.name()) == null) {
                    items.add(item(t("turn off at boot"), () -> ask(Action.DISABLE, unit)));
                }
                for (Standing target : Move.targets(unit)) {
                    if (Move.stepsTo(target, unit).size() > 1) {
                        items.add(item(moveWords(target), () -> askMove(target, unit)));
                    }
                }
            }
            items.add(new SeparatorMenuItem());
        }
        items.add(item(t("journal"), log::enlarge));
        items.add(item(t("service file"), () -> log.showFile(true)));
        if (may() && there(unit)) {
            if (unit.active()) {
                items.add(item(t("limits"), () -> showLimits(unit)));
            }
            items.add(item(t("settings"), () -> showSettings(unit)));
            if (Removal.refusal(unit.name(), facts.file()) == null) {
                items.add(new SeparatorMenuItem());
                MenuItem delete = item(t("delete {0}", unit.shortName()), () -> askRemoval(unit, facts.file()));
                delete.getStyleClass().add("redis-menu-danger");
                items.add(delete);
            }
        }
        showMenu(items, at[0], at[1]);
    }

    /** Two verbs in one: what it does now and at boot once it is done. */
    private static String moveWords(Standing target) {
        return switch (target) {
            case RUNNING -> t("run, now and at boot");
            case WILL_NOT_RETURN -> t("run now, not at boot");
            case NOT_RUNNING -> t("stop, back at boot");
            case IDLE, FAILED -> t("stop, not at boot either");
        };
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

    // Acting

    private boolean may() {
        return forcedForPreview || control != null && control.available();
    }

    /** Done at once, unless somebody else feels it: then what it does is shown first. */
    private void ask(Action action, ServiceUnit unit) {
        String refusal = Lifeline.refusal(action, unit.name());
        if (refusal != null) {
            // The guard is in the service layer as well; this is the one the user reads.
            showOverlay(ConfirmCard.refusal(verb(action, unit) + " " + unit.shortName(), refusal, this::hideOverlay));
            return;
        }
        if (action != Action.STOP && (action != Action.RESTART || !felt(unit))) {
            act(action, unit, true, null);
            return;
        }
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, action == Action.STOP ? t("stop {0}?", unit.shortName())
                : t("restart {0}?", unit.shortName()), reach(unit), null, verb(action, unit), action == Action.STOP,
                done -> act(action, unit, true, ConfirmCard.closing(done, this::hideOverlay)), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(action, unit)));
        showOverlay(card);
    }

    /** The names of the services that stop when it does, of those that run. */
    private List<String> held(ServiceUnit unit) {
        return report.facts(unit.name()).holds().stream().map(report::unit).filter(other -> other != null && other.running())
                .map(ServiceUnit::shortName).toList();
    }

    /** The programs of the server that are connected to it now. */
    private List<String> callers(ServiceUnit unit) {
        AppRoad road = network == null ? null : ServiceRoad.of(network, unit, report);
        return road == null ? List.of() : road.ways().stream().filter(way -> way.from() == From.SERVER && way.count() > 0
                && !way.by().isEmpty()).map(way -> way.by().get(way.by().size() - 1).name()).filter(name -> !name.isEmpty())
                .distinct().toList();
    }

    /** The sites nobody reaches while it is not there: those sent to it, or all those it serves itself. */
    private List<String> sites(ServiceUnit unit) {
        if (network == null || !unit.active()) {
            return List.of();
        }
        AppRoad road = ServiceRoad.of(network, unit, report);
        Stream<String> sent = road == null ? Stream.empty() : road.ways().stream().flatMap(way -> way.sites().stream())
                .map(AppRoad.Site::host);
        Set<Integer> its = report.doors(unit.name()).stream().filter(door -> !door.udp()).map(Door::port).collect(Collectors.toSet());
        Stream<String> served = ServiceKind.of(unit.name()) != ServiceKind.WEB ? Stream.empty() : network.vhosts().stream()
                .filter(host -> host.listenPorts().stream().anyMatch(its::contains)).flatMap(host -> host.serverNames().stream())
                .filter(name -> name.contains("."));
        return Stream.concat(sent, served).distinct().toList();
    }

    /** Whether something else is cut while it is not there. */
    private boolean felt(ServiceUnit unit) {
        ServiceKind kind = ServiceKind.of(unit.name());
        return kind == ServiceKind.WAY_IN || kind == ServiceKind.DATA || kind == ServiceKind.CONTAINERS || !held(unit).isEmpty()
                || !callers(unit).isEmpty() || !sites(unit).isEmpty();
    }

    /** Who feels it. */
    private String reach(ServiceUnit unit) {
        List<String> said = new ArrayList<>();
        List<String> held = held(unit);
        if (!held.isEmpty()) {
            said.add(held.size() == 1 ? t("{0} stops with it", held.get(0)) : t("{0} stop with it", few(held)));
        }
        List<String> callers = callers(unit).stream().filter(name -> !held.contains(name)).toList();
        if (!callers.isEmpty()) {
            said.add(Words.context("service", "used by {0}", few(callers)));
        }
        List<String> sites = sites(unit);
        if (!sites.isEmpty()) {
            said.add(t("cuts {0}", few(sites)));
        }
        if (Lifeline.carriesTheConnection(unit.name())) {
            said.add(t("carries this connection"));
        } else if (ServiceKind.of(unit.name()) == ServiceKind.WAY_IN) {
            said.add(t("a way into this server"));
        }
        return String.join("  ·  ", said);
    }

    /** A button that shows what its action does to the service while the pointer rests on it. */
    private Button previewed(Action action, ServiceUnit unit) {
        Button button = action(verb(action, unit), event -> ask(action, unit));
        ActionPreview.on(button, () -> scene(action, unit));
        return button;
    }

    private ActionPreview.Scene scene(Action action, ServiceUnit unit) {
        ActionPreview.Verb verb = switch (action) {
            case START, UNMASK -> unit.oneShot() ? ActionPreview.Verb.RUN_ONCE : ActionPreview.Verb.START;
            case STOP -> ActionPreview.Verb.STOP;
            case RESTART -> once(unit) ? ActionPreview.Verb.RUN_ONCE : ActionPreview.Verb.RESTART;
            case RELOAD -> ActionPreview.Verb.RELOAD;
            case ENABLE -> ActionPreview.Verb.BOOT_ON;
            case DISABLE -> ActionPreview.Verb.BOOT_OFF;
        };
        return ActionPreview.Scene.of(verb, unit.shortName(), ServiceWords.sign(unit)).running(unit.running())
                .ports(report.doors(unit.name()).stream().map(Door::port).toList()).back(returns(unit));
    }

    /** Whether systemd starts it with the server; null when that is up to another unit. */
    private static Boolean returns(ServiceUnit unit) {
        return unit.boot() == BootState.ENABLED ? Boolean.TRUE : unit.boot() == BootState.DISABLED ? Boolean.FALSE : null;
    }

    /** Its file goes, and its settings with it; the program it ran stays where it is. */
    private static ActionPreview.Scene removal(ServiceUnit unit) {
        return ActionPreview.Scene.of(ActionPreview.Verb.REMOVE, unit.shortName(), ServiceWords.sign(unit))
                .running(unit.running()).deleting(List.of(t("its service file"), t("its settings")))
                .keeping(List.of(t("the program it runs")));
    }

    private String verb(Action action, ServiceUnit unit) {
        return switch (action) {
            case START -> once(unit) ? t("run now") : t("start");
            case STOP -> t("stop");
            case RESTART -> once(unit) ? t("run again") : t("restart");
            case RELOAD -> t("reload");
            case ENABLE -> t("turn on at boot");
            case DISABLE -> t("turn off at boot");
            case UNMASK -> t("allow it to start");
        };
    }

    private String doing(Action action, ServiceUnit unit) {
        return verb(action, unit) + "  ·  " + unit.shortName();
    }

    /**
     * @param sure     false to go without what its program thinks of its settings
     * @param finished called with null once done or with what went wrong, for a card waiting on it; may be null
     */
    private void act(Action action, ServiceUnit unit, boolean sure, Consumer<String> finished) {
        UnitFacts facts = report.facts(unit.name());
        run(doing(action, unit), () -> control.run(action, unit, facts, sure), outcome -> {
            if (outcome.wrong() != null) {
                refused = new Refused(unit.name(), action, outcome.wrong());
                hideOverlay();
                draw();
                return;
            }
            settle(outcome.trouble(), t("{0}: done", unit.shortName()), finished);
        }, finished);
    }

    /**
     * Runs one thing on the server for a card, asking for the sudo password first if it is not held yet.
     *
     * @param done what the card is told, null when no card waits
     * @param sent what is said once it worked, null to leave that to the card
     */
    private void send(Consumer<String> done, Supplier<CommandEntry> work, String saying, String sent) {
        run(saying, work, outcome -> settle(outcome.trouble(), sent, done), done);
    }

    /** @param wrong what its program found wrong in its settings, null when it was not asked or found nothing */
    private record Outcome(String trouble, String wrong) {
    }

    private void run(String what, Supplier<CommandEntry> work, Consumer<Outcome> then, Consumer<String> card) {
        if (control == null || closed) {
            return;
        }
        // One at a time: the same thing asked for twice is not done twice.
        String cannot = doing != null ? t("still busy: {0}", doing) : !may() ? t("needs root") : null;
        if (cannot != null) {
            if (card != null) {
                card.accept(cannot);
            } else {
                say(false, cannot);
            }
            return;
        }
        withRoot(() -> {
            doing = what;
            told = null;
            refused = null;
            drawChosen();
            worker.execute(() -> {
                Outcome outcome;
                try {
                    CommandEntry result = work.get();
                    outcome = result.success() ? new Outcome(null, null) : new Outcome(said(result), ServiceControl.wrong(result));
                } catch (IllegalArgumentException | IllegalStateException e) {
                    // A value Kubo would not send, or an action it will not run: its own words, not systemd's.
                    outcome = new Outcome(e.getMessage(), null);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.ERROR, "Changing a service failed", e);
                    outcome = new Outcome(reason(e), null);
                }
                Outcome result = outcome;
                Platform.runLater(() -> {
                    doing = null;
                    if (!closed) {
                        then.accept(result);
                        changed();
                    }
                });
            });
        }, card);
    }

    /** Says how it went: to the card that waits for it, or where what it runs was. */
    private void settle(String trouble, String good, Consumer<String> card) {
        if (card != null) {
            card.accept(trouble);
        }
        if (trouble == null && good != null) {
            say(true, good);
        } else if (trouble != null && card == null) {
            say(false, trouble);
        } else {
            drawChosen();
        }
    }

    /** Something was changed: it is read now, and again once what was started has had the time to listen, or to fall. */
    private void changed() {
        filesAt = 0;
        looked = "";
        refreshNow();
        after(SOON, () -> {
            if (!closed) {
                refreshNow();
                readRoads();
                // What it wrote as it started, or as it fell.
                log.readJournal();
            }
        });
    }

    /** What went well is only said for a moment. */
    private void say(boolean good, String text) {
        told = text;
        toldWell = good;
        drawChosen();
        if (good) {
            after(Duration.seconds(4), () -> {
                if (text.equals(told)) {
                    told = null;
                    drawChosen();
                }
            });
        }
    }

    /** Asks before a move that stops it, and refuses the one that would cut this very connection. */
    private void askMove(Standing target, ServiceUnit unit) {
        List<Action> steps = Move.stepsTo(target, unit);
        for (Action step : steps) {
            String refusal = Lifeline.refusal(step, unit.name());
            if (refusal != null) {
                showOverlay(ConfirmCard.refusal(unit.shortName(), refusal, this::hideOverlay));
                return;
            }
        }
        if (!steps.contains(Action.STOP)) {
            walk(steps, unit, target, null);
            return;
        }
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, unit.shortName() + "  ·  " + moveWords(target), reach(unit), null,
                t("go"), true, done -> walk(steps, unit, target, ConfirmCard.closing(done, this::hideOverlay)), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(Action.STOP, unit).back(steps.contains(Action.DISABLE) ? Boolean.FALSE
                : returns(unit))));
        showOverlay(card);
    }

    /** Runs the steps in order, and stops at the first one that fails: which one it was is said. */
    private void walk(List<Action> steps, ServiceUnit unit, Standing target, Consumer<String> finished) {
        send(finished, () -> {
            CommandEntry last = null;
            for (Action step : steps) {
                last = control.run(step, unit.name());
                if (!last.success()) {
                    throw new IllegalStateException(t("{0} failed: {1}", verb(step, unit), said(last)));
                }
            }
            return last;
        }, unit.shortName() + "  ·  " + moveWords(target), t("{0}: done", unit.shortName()));
    }

    /**
     * Asks before taking a service off the machine, saying which file goes. The path is the whole judgement:
     * a file in /etc/systemd/system was put there by hand, one anywhere else belongs to a package.
     */
    private void askRemoval(ServiceUnit unit, String filePath) {
        String refusal = Removal.refusal(unit.name(), filePath);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("delete {0}", unit.shortName()), refusal, this::hideOverlay));
            return;
        }
        String expected = unit.shortName();
        String reach = reach(unit);
        ConfirmCard card = new ConfirmCard(t("delete {0}?", expected), filePath + (reach.isEmpty() ? "" : "  ·  " + reach),
                expected, t("delete"), true, done -> erase(unit, filePath, ConfirmCard.closing(done, this::hideOverlay)),
                this::hideOverlay);
        card.picture(ActionPreview.picture(removal(unit)));
        showOverlay(card);
    }

    /**
     * Stops it, turns it off, deletes its file, takes its settings with it and tells systemd. The order is the
     * point: anything failing before the file goes stops the whole thing, so a half-deleted service is not a
     * state this can end in.
     */
    private void erase(ServiceUnit unit, String filePath, Consumer<String> finished) {
        send(finished, () -> {
            for (Action first : Removal.steps(unit)) {
                step(control.run(first, unit.name()), verb(first, unit));
            }
            step(control.removeUnit(unit.name(), filePath), t("deleting {0}", filePath));
            // Settings for a service that is gone are a file nothing will ever read again.
            step(control.removeOverride(unit.name()), t("removing its settings"));
            CommandEntry last = step(control.reloadUnits(), "daemon-reload");
            // Allowed to find nothing: it only clears a failed entry, and most services never failed.
            control.resetFailed(unit.name());
            return last;
        }, t("deleting {0}", unit.shortName()), t("{0} deleted", unit.name()));
    }

    /** One command of a sequence, named by what it was for so a failure says where it stopped. */
    private static CommandEntry step(CommandEntry result, String what) {
        if (!result.success()) {
            throw new IllegalStateException(t("{0} failed: {1}", what, said(result)));
        }
        return result;
    }

    // A new service

    /** The card for making something on this server into a service. */
    private void openBuilder() {
        String account = connection == null ? null : connection.target().username();
        showOverlay(new NewServiceCard(account, browser == null ? null : this::pick, this::hideOverlay, this::write));
    }

    /** Opens the server's folders over the card, to walk to a program or a folder rather than type it. */
    private void pick(PathKind kind, String start, Consumer<String> chosen) {
        PathPicker picker = new PathPicker(kind == PathKind.FOLDER ? t("its folder") : t("its program"), kind,
                (path, done) -> {
                    if (worker.isShutdown()) {
                        return;
                    }
                    worker.execute(() -> {
                        DirectoryListing listing;
                        try {
                            listing = browser.list(path);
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

    /** Writes a new service, tells systemd it is there, and does what was asked with it. */
    private void write(UnitDraft draft, String text, boolean startIt, Consumer<String> done) {
        String unit = draft.unitName();
        send(trouble -> {
            done.accept(trouble);
            if (trouble == null) {
                hideOverlay();
                find.clear();
                preferred = unit;
            }
        }, () -> {
            if (reader != null && reader.exists(unit)) {
                throw new IllegalStateException(t("{0} is already there", unit));
            }
            // The text the screen showed, not a second generation of it.
            step(control.createUnit(unit, text), t("writing {0}", unit));
            CommandEntry last = step(control.reloadUnits(), "daemon-reload");
            if (draft.atBoot()) {
                last = step(control.run(Action.ENABLE, unit), t("turn on at boot"));
            }
            return startIt ? step(control.run(Action.START, unit), t("start")) : last;
        }, t("writing {0}", unit), t("{0} created", unit));
    }

    // Small pieces

    /**
     * Asks for the sudo password once, when it is not already held for this session.
     *
     * @param cancelled told when the password card is closed without one, so a waiting card does not wait on
     */
    private void withRoot(Runnable action, Consumer<String> cancelled) {
        if (control != null && control.needsPassword() && root != null) {
            showOverlayOnTop(new SudoPrompt(root.privilege(), verification(), () -> {
                root.refresh();
                hideTopOverlay();
                action.run();
            }, () -> {
                hideTopOverlay();
                if (cancelled != null) {
                    cancelled.accept(t("cancelled"));
                }
            }));
        } else {
            action.run();
        }
    }

    /** Checks a sudo password against this server, for the root button and the prompts. */
    private BiConsumer<Privilege.Command, Consumer<CommandEntry>> verification() {
        if (control == null) {
            return RootButton.noVerification();
        }
        return (command, answer) -> {
            if (worker.isShutdown()) {
                answer.accept(null);
                return;
            }
            worker.execute(() -> {
                CommandEntry entry = control.verify(command);
                Platform.runLater(() -> answer.accept(entry));
            });
        };
    }

    /** What PM2 and supervisor run, as a card over the screen: they are services too, kept by someone else. */
    private void showApps() {
        if (connection != null) {
            showOverlay(com.kubo.ui.apps.AppsMini.open(connection, commands, root, null, null, this::hideOverlay));
        }
    }

    /** The cron lines and timers as a card over the screen: a timer is a service that starts on a schedule. */
    private void showTasks() {
        if (connection != null) {
            showOverlay(com.kubo.ui.tasks.TasksMini.open(connection, commands, root, null, this::hideOverlay));
        }
    }

    /** Restarts one of them, as its button does: what is offered once its code was changed. */
    public void restart(ServiceUnit unit) {
        if (!closed) {
            ask(Action.RESTART, unit);
        }
    }

    /** A card from outside the screen, such as a look at the code of a service, over it. */
    public void showCard(Region card) {
        showOverlay(card);
    }

    public void hideCard() {
        hideOverlay();
    }

    private void showOverlay(Region card) {
        hideOverlay();
        hideMenu();
        overlay = over(card);
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        log.reduced();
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

    static Button action(String text, EventHandler<ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (action != null) {
            button.setOnAction(action);
        }
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        return label;
    }

    /** The first line systemctl gave, the error when there is one. */
    private static String said(CommandEntry result) {
        String text = result.error().isBlank() ? result.output() : result.error();
        return text == null || text.isBlank() ? Words.context("service", "failed")
                : text.strip().lines().findFirst().orElse(Words.context("service", "failed"));
    }

    static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    /** What one of the services commands reads, in a few words. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        return command.contains("read every service") ? t("services") : command.contains("when the files") ? t("their files")
                : command.contains("critical-chain") ? t("start-up") : command.contains("journalctl") ? t("journal") : null;
    }

    // Previews

    /** Only for the previews: drawn as for an account that may change things. */
    void allowForPreview() {
        forcedForPreview = true;
        code = (screen, folder, unit) -> { };
        drawChosen();
    }

    void chooseForPreview(String name) {
        choose(name.endsWith(".service") ? name : name + ".service");
    }

    String chosenForPreview() {
        return chosen;
    }

    void findForPreview(String text) {
        find.setText(text);
    }

    /** Only for the previews: the network being read. */
    void readingForPreview() {
        roads = new AppsScope.Roads() {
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

    void doingForPreview(String what, String answer, boolean good) {
        doing = what;
        told = answer;
        toldWell = good;
        drawChosen();
    }

    void refusedForPreview(Action action, String words) {
        refused = new Refused(chosen, action, words);
        drawChosen();
    }

    ServicesList list() {
        return list;
    }

    UnitLog log() {
        return log;
    }

    void enlargeForPreview() {
        log.enlarge();
    }

    void bootForPreview(BootStory story) {
        showBoot();
        KuboCard card = (KuboCard) overlay.getChildren().get(1);
        VBox inside = new VBox();
        card.clearBody();
        card.add(inside);
        showBoot(inside, story);
    }

    void newServiceForPreview(String path, String folder) {
        NewServiceCard card = new NewServiceCard("alex", null, this::hideOverlay, (draft, text, now, done) -> { });
        card.fillForPreview(path, folder);
        showOverlay(card);
    }

    void limitsForPreview(String memory, String cpu) {
        showLimits(unit());
        if (memory != null && overlay.getChildren().get(1) instanceof LimitCard card) {
            card.chooseForPreview(memory, cpu);
        }
    }

    void settingsForPreview() {
        showSettings(unit());
    }

    void askForPreview(Action action) {
        ask(action, unit());
    }

    void removeForPreview() {
        askRemoval(unit(), report.facts(chosen).file());
    }

    /** Only for the previews: the log or the shell out. */
    void consoleForPreview(boolean shell, List<CommandService.Logged> sent) {
        if (sent != null) {
            console.showForPreview(sent);
        }
        toggleConsole(shell);
    }

    /** Only for the previews: the first reading, part way through. */
    void firstReadingForPreview() {
        java.time.Instant now = java.time.Instant.now();
        journal.showForPreview("reading", "alex@web-01", List.of(new CommandEntry(now, "# read every service with systemctl show"
                + " and ss", false, 0, "", "", java.time.Duration.ofMillis(512)), new CommandEntry(now,
                "# look at when the files of the services were written", false, 0, "", "", java.time.Duration.ofMillis(61))));
    }
}
