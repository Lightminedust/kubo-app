package com.kubo.ui.scope;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.logs.SessionLog;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.ServerMonitor;
import com.kubo.monitor.parse.MetricsParser;
import com.kubo.ui.files.FilesWindow;
import com.kubo.ui.logs.LogsWindow;
import com.kubo.ui.shell.LocalShellWindow;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static com.kubo.i18n.Words.t;

/**
 * A quiet terminal-style overview: measured resources and one compact session journal.
 */
public final class ScopeView extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "SCOPE";

    private static final Color LIVE = Color.web("#35e0a1");
    private static final Color ALERT = Color.web("#ff2d55");
    private static final Color IDLE = Color.web("#6e6e7d");
    private static final Color AMBER = Color.web("#ffb347");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    /** Set while a journal update is waiting for the FX thread: a burst of commands is drawn once. */
    private final java.util.concurrent.atomic.AtomicBoolean logQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private final Label sampleTime = label(t("waiting for data"), "home-muted");
    private final Label connectionState = label(t("connecting"), "home-muted");
    private final Button terminalButton = new Button("terminal");
    private com.kubo.ui.Tile shellTile;
    private boolean terminalVisible;
    /** Whether the shell was asked for from the tiles, where closing it leads back. */
    private boolean shellOverTiles;
    private Runnable stopLogListener = () -> {};
    private final CommandService commands = new CommandService();

    private final Circle stateDot = new Circle(3.5, IDLE);
    private final Label targetLabel = label("", "series");
    /** The time the line takes, and the time the server takes: two things, and only one of them is the network. */
    private final Label lineFact = label(t("line {0}", "—"), "status-fact");
    private final Label answerFact = label(t("answer {0}", "—"), "status-fact");
    private static final long LINE_SLOW_MS = 400;
    private static final long ANSWER_SLOW_MS = 2_000;
    // A polling step failing while monitoring goes on: shown until a step succeeds again.
    private final Label problemLabel = label("", "monitor-problem");
    private final Button disconnectButton = new Button("DISCONNECT");
    private final Button logsButton = new Button("LOGS");
    private LogsWindow logsWindow;
    private com.kubo.ui.network.NetworkWindow networkWindow;
    private com.kubo.ui.services.ServicesWindow servicesWindow;
    /** One root state for the whole session, so the sudo password is asked for once, not per window. */
    private volatile com.kubo.privilege.RootSession rootSession;
    /** Screens asked for before the root state was known, opened the moment it is. */
    private final java.util.List<Runnable> waitingForRoot = new java.util.ArrayList<>();
    /** Holds the root button once the server has said whether root is possible at all. */
    private final HBox rootSlot = new HBox();
    private StackPane rootOverlay;
    private volatile Thread disconnect;
    private final Button localShellButton = new Button(com.kubo.platform.LocalShell.name());
    private LocalShellWindow localShellWindow;
    private final Button homeTab = new Button(t("desktop"));
    private final Button serverTab = new Button("SERVER");
    private final Button packagesTab = new Button("PACKAGES");
    /** There only for a server that is a real machine, or keeps real disks or an array. */
    private final Button hardwareTab = new Button(t("hardware"));
    private final Button lookButton = new Button(com.kubo.i18n.Words.context("dock", "look"));
    private com.kubo.ui.hardware.HardwareWatch hardware;
    private com.kubo.ui.hardware.HardwareView hardwareView;
    private final javafx.beans.value.ChangeListener<Boolean> hardwareRoot = (observable, before, now) -> {
        if (hardware != null) {
            hardware.rootChanged();
        }
    };
    /** The server at a glance: how it is, who uses it, its last minutes; the shell opens in it. */
    private final com.kubo.ui.server.ServerPage page = new com.kubo.ui.server.ServerPage(
            new com.kubo.ui.server.ServerPage.Hands() {
                @Override
                public void open(String area, String focus) {
                    openFor(area, focus);
                }

                @Override
                public void openProgram(com.kubo.monitor.Usage.What what, String key) {
                    switch (what) {
                        case SERVICE -> openServices(key);
                        case APP -> openFor("apps", com.kubo.model.apps.Manager.PM2.word() + ":" + key);
                        case CONTAINER -> openContainer(whole(key));
                        case MACHINE -> openContainers("machines");
                        case PROGRAM -> { }
                    }
                }

                @Override
                public void askRoot() {
                    ScopeView.this.askRoot();
                }

                @Override
                public void readNow() {
                    if (monitor != null) {
                        monitor.readNow();
                    }
                }

                @Override
                public boolean hardware() {
                    return hardware != null && hardware.worthShowing();
                }
            });
    /** The first page of the window: every screen of the server as a tile. The page of the server is one step behind it. */
    private final com.kubo.ui.home.HomePage home = new com.kubo.ui.home.HomePage(page, this::openByKey);
    private final com.kubo.ui.Dock dock = new com.kubo.ui.Dock(homeTab, serverTab, hardwareTab, packagesTab);
    private final javafx.beans.value.ChangeListener<Boolean> pageRoot = (observable, before, now) -> {
        page.rootChanged();
        home.rootChanged();
    };
    private BorderPane layout;
    /** The home with the first reading's journal over it, which is what the window shows. */
    private StackPane serverStack;
    /** The first reading of a session, as Kubo's journal: who the machine is, its disks, what it is doing. */
    private final com.kubo.ui.Journal bootJournal = new com.kubo.ui.Journal(ScopeView::words);
    private Runnable stopBootJournal = () -> { };
    private com.kubo.ui.ServerConsole console;
    private com.kubo.ui.packages.PackagesScope packagesView;

    /** Recording failures stay visible even when the journal is hidden. */
    private final Label logTrouble = label("", "card-problem");


    /** What the screen turns into when the session ends without anybody leaving it. */
    private final LostView lostView = new LostView(this::leave, this::openAgain);
    /** A line cut for less than that is most often back before anybody has read that it was. */
    private final javafx.animation.PauseTransition cutFor =
            new javafx.animation.PauseTransition(javafx.util.Duration.seconds(8));
    private final javafx.beans.value.ChangeListener<com.kubo.connection.ssh.LineState> lineWatch =
            (observable, before, now) -> lineChanged(now);
    /** When the line was seen to be cut; null while it holds. */
    private java.time.Instant cutAt;
    private long uptimeBefore = -1;
    /** When the server started, once it did so under this session; null otherwise. */
    private java.time.Instant restartedAt;
    /** The health board was read before the server restarted: it is read again once what starts with it has started. */
    private boolean boardOutdated;
    private static final long SETTLED_SECONDS = 60;
    /** When the server last answered a command: where the time line of a lost session starts. */
    private volatile java.time.Instant lastAnswer;


    private ServerConnection connection;
    /** The server of the session this screen shows. */
    private com.kubo.session.Server server;
    /** False while the main window shows another server: the figures then wait. */
    private volatile boolean shown = true;
    /** Set while the links are being read; another reading asked meanwhile runs after it. */
    private final java.util.concurrent.atomic.AtomicBoolean linksReading =
            new java.util.concurrent.atomic.AtomicBoolean();
    private boolean linksAgain;
    /** Told once the reading in flight is over; then the ones that asked while it ran, after the next. */
    private final java.util.List<java.util.function.Consumer<String>> linksWaiting = new java.util.ArrayList<>();
    private final java.util.List<java.util.function.Consumer<String>> linksNext = new java.util.ArrayList<>();
    /** Root changing shows other accounts' links and the ones coming in: read again. */
    private final javafx.beans.value.ChangeListener<Boolean> linksRoot = (observable, before, now) -> readLinks(null);
    /** Where this server is reached through a link: through which server, with which rights. */
    private final Label viaLabel = label("", "scope-via");
    private final Label accessLabel = label("", "access-pill");
    /** Gives the sign of the tools the colour of the look. */
    private javafx.beans.InvalidationListener inked;
    private ServerMonitor monitor;
    /** Every command of the session, written to its sealed log once the server's vault is open. */
    private final com.kubo.logs.SessionRecorder recorder = new com.kubo.logs.SessionRecorder();
    /** The key that seals this server's history on this computer, held only while connected. */
    private volatile com.kubo.vault.Vault vault;
    /** Why there is no vault yet, or none at all; empty once it is open. */
    private volatile String vaultState = t("opening");
    private Runnable onClosed = () -> {
    };
    private volatile boolean closed;
    /** Its pages are closed already: leaving asks for it, then the closing of the server does. */
    private boolean pagesClosed;

    public ScopeView() {
        getStyleClass().add("scope-view");

        serverStack = new StackPane(home, bootJournal);
        home.setOnTurn(this::turned);
        home.setDock(dock.bar());
        home.setOnLook(on -> com.kubo.ui.Dock.shown(lookButton, on));
        layout = new BorderPane(serverStack);
        layout.setTop(buildHeader());
        VBox foot = new VBox(dock, buildStatus());
        foot.getStyleClass().add("dressed");
        com.kubo.ui.look.Worn.itself(foot);
        foot.setPickOnBounds(false);
        // The picture of the home goes on behind the dock, also when it comes back after another page.
        foot.setViewOrder(-1);
        layout.setBottom(foot);
        turned();
        getChildren().addAll(layout, lostView);
    }

    /**
     * Starts monitoring a server over its open connection. The view owns the connection from now on and closes it
     * when the user leaves; {@code onClosed} is then called on the JavaFX thread.
     */
    public void attach(com.kubo.session.Server server, Runnable onClosed) {
        this.server = Objects.requireNonNull(server, "server");
        this.connection = Objects.requireNonNull(server.connection(), "connection");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        ServerConnection connection = this.connection;
        server.hold(commands, null, this::openByKey);
        server.setLinkReader(this::readLinks);
        showVia(server);
        detectRootAccess(connection);
        console = new com.kubo.ui.ServerConsole(connection, commands, null, "SERVER",
                CommandService.Origin.MONITOR, java.util.Set.of(CommandService.Origin.PACKAGES));
        if (connection.here()) {
            serverTab.setText(t("computer"));
        }
        targetLabel.setText(connection.here() ? connection.target().username() + "@" + connection.target().host() : connection.target().toString());
        stateDot.setFill(AMBER);
        // Until the first answer, the journal of what is being asked rather than a screen of dashes.
        bootJournal.start(t("reading"), connection.target().username() + "@" + connection.target().host());
        stopBootJournal = bootJournal.follow(commands, CommandService.Origin.MONITOR);
        com.kubo.monitor.SleepWatch.start();
        stopLogListener = commands.addListener((entry, origin) -> {
            if (entry.ran()) {
                lastAnswer = java.time.Instant.now();
            }
            if (logQueued.compareAndSet(false, true)) {
                Platform.runLater(() -> {
                    logQueued.set(false);
                    if (!closed) updateAnswer(commands.getHistory());
                });
            }
        });
        // Every command from the first one; they reach the log once the vault is open. Where the log is lives in the
        // LOGS window, which is the screen for it.
        commands.addLoggedListener(recorder::append);
        openVault(connection);
        monitor = new ServerMonitor(connection, commands,
                read -> Platform.runLater(() -> apply(read, commands.getHistory())),
                message -> Platform.runLater(() -> showLost(message, null)));
        // The scope reads every two seconds. It does that only while its window is the one in front: otherwise
        // it takes the single connection from whichever screen the operator opened on top of it.
        monitor.setAwake(() -> shown && com.kubo.command.Attention.holds(ATTENTION));
        monitor.setOnProblem(message -> Platform.runLater(() -> {
            problemLabel.setText(message.isEmpty() ? "" : t("DEGRADED  ·  {0}", message));
            problemLabel.setVisible(!message.isEmpty());
            problemLabel.setManaged(!message.isEmpty());
        }));
        monitor.start();
        cutFor.setOnFinished(event -> {
            if (server != null && server.line() != null && server.line().stage() == com.kubo.connection.ssh.LineState.Stage.CUT) {
                showLost("", server.line());
            }
        });
        server.lineProperty().addListener(lineWatch);
        lineChanged(server.line());
    }

    /** Follows the line: what the bottom of the screen says of it, and the screen it is cut behind. */
    private void lineChanged(com.kubo.connection.ssh.LineState now) {
        if (closed || now == null) {
            return;
        }
        // What the line and the server took to answer was true while they did.
        lineFact.setVisible(now.up());
        answerFact.setVisible(now.up());
        switch (now.stage()) {
            case UP, QUIET -> {
                cutFor.stop();
                cutAt = null;
                if (now.up()) {
                    state(uptimeBefore < 0 ? t("reading") : t("connected"), "status-mode-live", LIVE);
                    if (lostView.isVisible()) {
                        lostView.setVisible(false);
                        toldHere(false);
                        disconnectButton.setText(t("disconnect"));
                    }
                    resume();
                    page.lineBack();
                    if (hardware != null) {
                        hardware.lineBack();
                    }
                } else {
                    state(com.kubo.i18n.Words.context("link", "no answer"), "status-mode-busy", AMBER);
                }
            }
            case CUT -> {
                state(com.kubo.i18n.Words.context("link", "connection cut"), "status-mode-error", ALERT);
                if (cutAt == null) {
                    cutAt = java.time.Instant.now();
                    cutFor.playFromStart();
                }
                lostView.follow(now);
            }
            case LOST -> {
                cutFor.stop();
                showLost("", now);
            }
        }
    }

    private void state(String words, String style, Color dot) {
        connectionState.setText(words);
        connectionState.getStyleClass().removeAll("status-mode-live", "status-mode-busy", "status-mode-error");
        connectionState.getStyleClass().add(style);
        stateDot.setFill(dot);
    }

    /** While the lost screen covers this one, it is what says where the line stands, not the bar of the window. */
    private void toldHere(boolean told) {
        if (getScene() == null || getScene().getWindow() == null) {
            return;
        }
        if (told && shown) {
            getScene().getWindow().getProperties().put(com.kubo.ui.LineMark.TOLD, true);
        } else {
            getScene().getWindow().getProperties().remove(com.kubo.ui.LineMark.TOLD);
        }
    }

    /** Has the line opened again now, instead of at its next try. */
    private void openAgain() {
        if (connection != null) {
            connection.reconnect();
        }
    }

    /** Says whether the main window shows this server; shown again, its figures are read at once. */
    public void setShown(boolean value) {
        shown = value;
        if (value) {
            toldHere(lostView.isVisible());
            resume();
        }
    }

    /** The server this screen shows, or null before it is attached. */
    public com.kubo.session.Server server() {
        return server;
    }

    /** Under the address, for a server reached through a link: through which one, and what the link may do. */
    private void showVia(com.kubo.session.Server server) {
        boolean linked = server.via() != null;
        viaLabel.setVisible(linked);
        viaLabel.setManaged(linked);
        accessLabel.setVisible(linked && server.access() != null);
        accessLabel.setManaged(linked && server.access() != null);
        if (!linked) {
            return;
        }
        viaLabel.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> t("via {0}", server.via().name()), server.via().nameProperty()));
        showAccess(server);
        // Its rights changed on the other server while it was open: said here at once.
        server.linkProperty().addListener(new javafx.beans.value.WeakChangeListener<>(accessWatch));
        accessShown = server;
    }

    private com.kubo.session.Server accessShown;
    private final javafx.beans.value.ChangeListener<com.kubo.links.Link> accessWatch = (observable, before, now) -> {
        if (accessShown != null) {
            showAccess(accessShown);
            rootAgain();
        }
    };

    /** The link's rights changed: sudo may have been given or taken back, so the way to root is found again. */
    private void rootAgain() {
        ServerConnection reached = connection;
        com.kubo.privilege.RootSession root = rootSession;
        if (reached == null || root == null || closed) {
            return;
        }
        Thread thread = new Thread(() -> {
            com.kubo.privilege.RootAccess now = rootAccess(reached);
            Platform.runLater(() -> {
                // Without an answer it stays what it was: root is not lost because a question was.
                if (now != null && !closed && rootSession == root) {
                    root.reaccess(now);
                }
            });
        }, "kubo-root-detect");
        thread.setDaemon(true);
        thread.start();
    }

    private void showAccess(com.kubo.session.Server server) {
        accessLabel.getStyleClass().removeIf(style -> style.startsWith("access-"));
        if (server.access() != null) {
            accessLabel.setText("[ " + com.kubo.i18n.Words.context("access", server.access().word()) + " ]");
            accessLabel.getStyleClass().add("access-" + server.access().word());
        }
    }

    /**
     * Called when the main window comes back to the front: the figures stopped moving while it was behind.
     */
    public void resume() {
        if (monitor != null) {
            monitor.readNow();
        }
        if (rootSession != null && !closed) {
            home.back();
        }
    }

    /**
     * Reads the server's machine id and opens the vault that seals this session's log, in the background: one round
     * trip, while the first readings go out. Logs this server had in clear are then sealed in turn.
     *
     * <p>A server without a machine id gets no log at all on this computer, rather than one in clear.
     */
    private void openVault(ServerConnection reached) {
        String target = reached.target().toString();
        Thread opening = new Thread(() -> {
            java.util.Optional<com.kubo.vault.Vault.Opened> opened =
                    com.kubo.vault.Vault.open(reached, commands, reached.target().username());
            if (opened.isEmpty()) {
                recorder.refuse();
                notRecording(t("no machine id"));
                return;
            }
            com.kubo.vault.Vault open = opened.get().vault();
            com.kubo.vault.Vault older = opened.get().older();
            if (closed) {
                open.close();
                if (older != null) {
                    older.close();
                }
                return;
            }
            try {
                recorder.open(SessionLog.start(open, target));
            } catch (IOException | RuntimeException e) {
                recorder.refuse();
                open.close();
                if (older != null) {
                    older.close();
                }
                notRecording(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                return;
            }
            vault = open;
            vaultState = "";
            if (closed) {
                // Left while the key was being read: wipe it now rather than hold it for nobody.
                vault = null;
                open.close();
                if (older != null) {
                    older.close();
                }
                return;
            }
            com.kubo.logs.LegacyLogs.moveInto(open, target, SessionLog.LEGACY_DIRECTORY);
            if (older != null) {
                // Sealed before the key that signs in was part of the formula: moved in, then that key is wiped.
                com.kubo.logs.LegacyLogs.moveVault(older, open);
                older.close();
            }
        }, "kubo-vault");
        opening.setDaemon(true);
        opening.start();
    }

    private void notRecording(String why) {
        vaultState = t("not recorded: {0}", why);
        Platform.runLater(() -> {
            if (closed) {
                return;
            }
            logTrouble.setText(t("NOT RECORDING: {0}", why));
            logTrouble.setVisible(true);
            logTrouble.setManaged(true);
        });
    }

    /** Stops monitoring and closes the connection in the background. Safe to call more than once. */
    public void shutdown() {
        closed = true;
        if (pagesClosed) {
            return;
        }
        pagesClosed = true;
        try {
            closePages();
        } finally {
            hangUp();
        }
    }

    private void closePages() {
        cutFor.stop();
        if (server != null) {
            server.lineProperty().removeListener(lineWatch);
        }
        waitingForRoot.clear();
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(pageRoot);
            rootSession.elevatedProperty().removeListener(linksRoot);
            rootSession.elevatedProperty().removeListener(hardwareRoot);
        }
        if (hardware != null) {
            hardware.close();
        }
        page.shutdown();
        home.close();
        stopLogListener.run();
        // The files window is the session's: only this server's files leave it.
        FilesWindow.drop(connection);
        if (logsWindow != null) {
            logsWindow.close();
            logsWindow = null;
        }
        com.kubo.ui.github.GitHubWindow.closeShared(connection);
        com.kubo.ui.ScreenWindow.closeAll(connection);
        if (servicesWindow != null) {
            servicesWindow.close();
            servicesWindow = null;
        }
        com.kubo.ui.apps.AppsWindow.closeShared(connection);
        com.kubo.ui.tasks.TasksWindow.closeShared(connection);
        com.kubo.ui.users.UsersWindow.closeShared(connection);
        if (networkWindow != null) {
            networkWindow.close();
            networkWindow = null;
        }
        if (packagesView != null) {
            packagesView.shutdown();
            packagesView = null;
        }
        if (console != null) {
            console.shutdown();
            console = null;
        }
        if (rootSession != null) {
            // Leaving the server forgets the sudo password and takes every window out of root mode.
            rootSession.close();
            rootSession = null;
        }
        if (localShellWindow != null) {
            localShellWindow.close();
            localShellWindow = null;
        }
        if (monitor != null) {
            monitor.close();
        }
        recorder.close();
        com.kubo.vault.Vault open = vault;
        vault = null;
        if (open != null) {
            // The key is wiped: nothing sealed for this server opens again until it is reached again.
            open.close();
        }
    }

    private void hangUp() {
        if (connection != null) {
            ServerConnection closing = connection;
            connection = null;
            // A daemon thread, so navigating away never waits on a dead socket. On app exit the JVM would kill it
            // before the disconnect goes out, so the thread is kept for awaitDisconnect() to join briefly.
            disconnect = new Thread(closing::close, "kubo-disconnect");
            disconnect.setDaemon(true);
            disconnect.start();
        }
    }

    /**
     * Waits, up to {@code millis}, for the SSH disconnect started by {@link #shutdown()} to finish, so the server
     * actually sees the session close when Kubo exits rather than losing it to a killed thread.
     */
    public void awaitDisconnect(long millis) {
        Thread thread = disconnect;
        if (thread == null) {
            return;
        }
        try {
            thread.join(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Only for the previews: the lost screen for one way of losing the session. */
    void lostForPreview(String target, com.kubo.connection.ssh.LinkLoss loss) {
        lostForPreview(target, loss, null);
    }

    /** Only for the previews: the same, with where the line stands. */
    void lostForPreview(String target, com.kubo.connection.ssh.LinkLoss loss, com.kubo.connection.ssh.LineState line) {
        lostView.show(target, loss, line);
        toldHere(true);
        lostView.freeze(2.2);
    }

    /**
     * Shows sample data without a server, to render previews.
     */
    void showPreview(Server server, List<ServerMetrics> history, List<CommandEntry> log, String target,
                     boolean lost, boolean showTerminal) {
        rootSession = new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD);
        installRootButton();
        console = new com.kubo.ui.ServerConsole(null, commands, null, "SERVER",
                CommandService.Origin.MONITOR, java.util.Set.of(CommandService.Origin.PACKAGES));
        console.showForPreview(log.stream()
                .map(entry -> new CommandService.Logged(entry, CommandService.Origin.MONITOR, false)).toList());
        targetLabel.setText(target);
        history.forEach(page::past);
        apply(server, log);
        if (showTerminal) toggleTerminal();
        if (lost) {
            showLost("Connection lost: Broken pipe", null);
            updateAnswer(log);
            lostView.freeze(2.2);
        }
        applyCss();
        layout();
    }

    private void apply(Server server, List<CommandEntry> log) {
        if (closed) {
            return;
        }
        if (bootJournal.active()) {
            stopBootJournal.run();
            bootJournal.finish(t("read"), null);
        }
        page.heat(processorHeat());
        page.figures(server);
        if (server.metrics().isPresent()) {
            ServerMetrics metrics = server.metrics().get();
            if (metrics.uptimeSeconds() < uptimeBefore) {
                restartedAt = metrics.timestamp().minusSeconds(metrics.uptimeSeconds());
                boardOutdated = true;
            }
            uptimeBefore = metrics.uptimeSeconds();
            if (boardOutdated && uptimeBefore >= SETTLED_SECONDS) {
                boardOutdated = false;
                page.check();
            }
            sampleTime.setText(t("updated {0}", CLOCK.format(metrics.timestamp())) + (restartedAt == null ? ""
                    : "   " + t("the machine restarted at {0}", CLOCK.format(restartedAt))));
            if (answers()) {
                connectionState.setText(t("connected"));
            }
        } else {
            if (answers()) {
                connectionState.setText(t("reading"));
            }
        }
        updateAnswer(log);
        if (answers()) {
            stateDot.setFill(LIVE);
        }
        updateLine();
    }

    /** False while the line has something to say of itself, which the last figures do not cover. */
    private boolean answers() {
        return server == null || server.line() == null || server.line().up();
    }

    private void updateLine() {
        java.time.Duration trip = connection == null ? null : connection.state().trip();
        fact(lineFact, t("line {0}", trip == null ? "—" : took(trip)), trip != null && trip.toMillis() >= LINE_SLOW_MS);
    }

    private static void fact(Label label, String words, boolean slow) {
        label.setText(words);
        label.getStyleClass().setAll("label", slow ? "status-fact-warn" : "status-fact");
    }

    private static String took(java.time.Duration time) {
        long millis = Math.max(1, time.toMillis());
        return millis < 1_000 ? millis + " ms" : String.format(Locale.ROOT, "%.1f s", millis / 1_000.0);
    }

    /** How hot the processor runs, or null when the server does not say: a rented one steals time instead. */
    private com.kubo.hardware.Hardware.Sensor processorHeat() {
        return hardware == null || hardware.machine() == null ? null : hardware.machine().sensors().stream()
                .filter(one -> one.part() == com.kubo.hardware.Hardware.Part.PROCESSOR)
                .max(java.util.Comparator.comparingDouble(com.kubo.hardware.Hardware.Sensor::celsius)).orElse(null);
    }

    /** How long the server took to give its last figures. */
    private void updateAnswer(List<CommandEntry> log) {
        for (int i = log.size() - 1; i >= 0; i--) {
            CommandEntry entry = log.get(i);
            if (entry.ran() && entry.command().equals(MetricsParser.COMMAND)) {
                fact(answerFact, t("answer {0}", took(entry.duration())), entry.duration().toMillis() >= ANSWER_SLOW_MS);
                break;
            }
        }
    }

    /**
     * @param message what was met, when nothing is known of the line
     * @param line    where the line stands; null when it is not what is wrong
     */
    private void showLost(String message, com.kubo.connection.ssh.LineState line) {
        if (closed) {
            return;
        }
        boolean over = line == null || line.stage() == com.kubo.connection.ssh.LineState.Stage.LOST;
        if (bootJournal.active()) {
            stopBootJournal.run();
            bootJournal.finish(t("read"), t("disconnected"));
        }
        // The block that was green goes red: the one place on the screen that says the link is gone.
        state(over ? t("disconnected") : com.kubo.i18n.Words.context("link", "connection cut"), "status-mode-error", ALERT);
        if (over) {
            sampleTime.setText(t("disconnected"));
        }
        java.time.Instant last = line == null ? lastAnswer : line.since();
        ServerConnection reached = connection;
        String said = reached == null || reached.dropMessage().isBlank() ? message : reached.dropMessage();
        com.kubo.connection.ssh.LinkLoss loss = new com.kubo.connection.ssh.LinkLoss(
                reached == null ? com.kubo.connection.ssh.LinkLoss.classify(null, message) : reached.dropCause(message),
                said, last, cutAt == null ? java.time.Instant.now() : cutAt, com.kubo.monitor.SleepWatch.since(last));
        lostView.show(reached == null ? targetLabel.getText() : reached.target().toString(), loss, line);
        toldHere(true);
        if (!over) {
            // It is being opened again: no window comes forward for that, the bar of each says it.
            return;
        }
        // Seen from whichever Kubo window is in front: the others only hold what the connection gave them.
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage stage
                && javafx.stage.Window.getWindows().stream().anyMatch(javafx.stage.Window::isFocused)) {
            stage.toFront();
        }
        disconnectButton.setText(t("BACK"));
        updateAnswer(commands.getHistory());
    }

    /**
     * Opens the file manager window, or brings it forward when already open.
     */
    private void openFiles() {
        if (waitForRoot(this::openFiles)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        FilesWindow.open(connection, commands, this::openLogs, rootSession).show();
    }

    /**
     * Opens the containers of this server, its cluster or its virtual machines: one window for the three.
     *
     * @param wanted which of them to show, empty for the first one the server has
     */
    private void openContainers(String wanted) {
        if (waitForRoot(() -> openContainers(wanted))) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.containers.ContainersWindow.open(connection, commands, rootSession, wanted);
        }
    }

    /** What the page of the server reads by itself starts once it is known how far this session may read. */
    private void startPage() {
        page.attach(new com.kubo.health.HealthService(connection, commands, rootSession), new com.kubo.command.RemoteRunner(connection,
                        commands, rootSession, CommandService.Origin.MONITOR),
                () -> shown && com.kubo.command.Attention.holds(ATTENTION) && layout.getCenter() == serverStack,
                new com.kubo.command.Pace(connection::brokeSince), com.kubo.connection.Visits.standard(),
                connection.target().host() + ":" + connection.target().port());
        home.attach(server, new com.kubo.github.GitService(connection, commands, rootSession), new com.kubo.secrets.SecretsService(
                new com.kubo.command.RemoteRunner(connection, commands, rootSession, CommandService.Origin.MONITOR)));
        commands.addLoggedListener(home::did);
        rootSession.elevatedProperty().addListener(pageRoot);
        page.setOnRecheck(() -> {
            if (hardware != null) {
                hardware.read();
            }
        });
    }

    /** The page of the main window shown now. */
    private void light(Button tab) {
        for (Button one : List.of(homeTab, serverTab, hardwareTab, packagesTab)) {
            com.kubo.ui.Dock.shown(one, one == tab);
        }
    }

    /** The first page went from the tiles to the page of the server, or back. */
    private void turned() {
        if (layout.getCenter() == serverStack) {
            light(home.detailed() ? serverTab : homeTab);
        }
        dock.onGlass(!home.detailed());
        // The picture behind the tiles goes on under the dock; a page ends above it.
        BorderPane.setMargin(serverStack, new javafx.geometry.Insets(0, 0, home.detailed() ? 0 : -com.kubo.ui.Dock.TALL, 0));
        shellSaid();
    }

    /**
     * Reads the machine under the server once root is known. Its page, its line in the health and the heat of its
     * processor come with the first answer, and only when there is a machine to speak of.
     */
    private void readHardware() {
        hardware = new com.kubo.ui.hardware.HardwareWatch(new com.kubo.hardware.HardwareService(
                new com.kubo.command.RemoteRunner(connection, commands, rootSession, CommandService.Origin.HARDWARE)),
                () -> shown && com.kubo.command.Attention.holds(ATTENTION) && layout.getCenter() != packagesView,
                new com.kubo.command.Pace(connection::brokeSince));
        hardware.listen(() -> {
            boolean worth = hardware.worthShowing();
            hardwareTab.setVisible(worth);
            hardwareTab.setManaged(worth);
            if (hardware.machine() != null) {
                home.setShape(hardware.machine().board().shape());
            } else if (!hardware.reading()) {
                // It did not say what it is: drawn as what most servers are.
                home.setShape(com.kubo.hardware.Hardware.Shape.RACK);
            }
            tellHealthOfHardware();
        });
        rootSession.elevatedProperty().addListener(hardwareRoot);
        hardware.read();
    }

    private void tellHealthOfHardware() {
        if (hardware != null && hardware.worthShowing()
                && (hardware.health() != null || !hardware.reading())) {
            page.tell("hardware", com.kubo.health.HealthCheck.hardware(hardware.machine(), hardware.health()),
                    com.kubo.health.HealthCheck.hardwareGauge(hardware.machine(), hardware.health()));
        }
    }

    /** The machine opened up, on one of its pieces when the key names one: disk:sda, folder:/srv. */
    private void showHardware(String key) {
        if (connection == null || closed || hardware == null || !hardware.worthShowing()) {
            return;
        }
        if (hardwareView == null) {
            hardwareView = new com.kubo.ui.hardware.HardwareView(hardware, new com.kubo.ui.hardware.HardwareView.Hands() {
                @Override
                public void openFolder(String path) {
                    FilesWindow.reveal(connection, commands, rootSession, path, true);
                }

                @Override
                public void openContainers() {
                    ScopeView.this.openContainers("docker");
                }

                @Override
                public void openMachines() {
                    ScopeView.this.openContainers("machines");
                }

                @Override
                public void openService(String name) {
                    ScopeView.this.openServices(name);
                }

                @Override
                public void askRoot() {
                    ScopeView.this.askRoot();
                }

                @Override
                public CommandEntry installSmart(java.util.function.Consumer<String> onLine) {
                    com.kubo.tools.HelperService software = new com.kubo.tools.HelperService(connection, commands, rootSession);
                    return software.install(List.of(com.kubo.model.tools.Helper.SMART), software.read(), onLine);
                }

                @Override
                public void show(Region card) {
                    showRootOverlay(card);
                }

                @Override
                public void hide() {
                    hideRootOverlay();
                }
            });
        }
        light(hardwareTab);
        home.look(false);
        layout.setCenter(hardwareView);
        dock.onGlass(false);
        hardwareView.focus(key);
    }

    /** Presses the header's own root button, for what only root can tell. */
    private void askRoot() {
        rootSlot.getChildren().stream().filter(node -> node instanceof com.kubo.ui.RootButton).findFirst()
                .ifPresent(node -> ((com.kubo.ui.RootButton) node).fire());
    }

    /** Opens the screen a health line is about, on the thing it is about. */
    private void openFor(String area, String focus) {
        if (waitForRoot(() -> openFor(area, focus))) {
            return;
        }
        String picked = focus == null || focus.isEmpty() ? null : focus;
        switch (area) {
            case "disk" -> {
                if (hardware != null && hardware.worthShowing()) {
                    showHardware(picked == null ? "" : "folder:" + picked);
                } else {
                    revealFolder(focus);
                }
            }
            case "machine" -> revealFolder(focus);
            case "docker" -> openContainer(focus == null ? "" : focus);
            case "hardware" -> showHardware(focus);
            case "packages" -> openPackages(focus);
            case "services" -> openServices(focus);
            case "network" -> openNetwork();
            case "apps" -> com.kubo.ui.apps.AppsWindow.open(connection, commands, rootSession, picked);
            case "tasks" -> com.kubo.ui.tasks.TasksWindow.open(connection, commands, rootSession, picked);
            case "users" -> com.kubo.ui.users.UsersWindow.open(connection, commands, rootSession, picked, false);
            default -> { }
        }
    }

    private void revealFolder(String path) {
        FilesWindow.reveal(connection, commands, rootSession, path == null || path.isEmpty() ? "/" : path, true);
    }

    private void showPackages(boolean packages) {
        if (packages && packagesView == null && waitForRoot(() -> showPackages(true))) {
            dock.comes(packagesTab);
            return;
        }
        dock.comes(null);
        light(packages ? packagesTab : homeTab);
        if (!packages) {
            layout.setCenter(serverStack);
            home.tiles();
            dock.onGlass(true);
            return;
        }
        dock.onGlass(false);
        home.look(false);
        if (packagesView == null) {
            if (connection == null) {
                return;
            }
            packagesView = new com.kubo.ui.packages.PackagesScope(new com.kubo.packages.PackageService(connection, commands,
                    rootSession == null ? null : rootSession.privilege()), connection, commands, rootSession);
            packagesView.start();
        } else {
            packagesView.resume();
        }
        layout.setCenter(packagesView);
    }

    /** @param what what of them to show: "updates", "restart", "package:nginx"; empty for the worst of it */
    private void openPackages(String what) {
        if (packagesView == null && waitForRoot(() -> openPackages(what))) {
            dock.comes(packagesTab);
            return;
        }
        showPackages(true);
        if (packagesView != null && what != null && !what.isEmpty()) {
            packagesView.go(what);
        }
    }

    /**
     * Works out how this account can become root, once, so every screen shares the same root state.
     */
    /**
     * What the server runs its things in: containers, a cluster, virtual machines. They share one window, and its
     * tile is named after what is there.
     */
    private boolean detectPlatforms(ServerConnection connection) {
        String command = "command -v docker >/dev/null 2>&1 && echo docker; "
                + "{ command -v kubectl || command -v k3s || command -v microk8s; } >/dev/null 2>&1 && echo kubernetes; "
                + "{ command -v pvesh || command -v virsh; } >/dev/null 2>&1 && echo machines; true";
        CommandEntry entry;
        try {
            entry = connection.read(command);
        } catch (RuntimeException e) {
            return false;
        }
        commands.add(entry, CommandService.Origin.MONITOR);
        if (!entry.ran()) {
            return false;
        }
        String found = entry.output();
        Platform.runLater(() -> home.setPlatforms(found.lines().map(String::strip).filter(name -> !name.isEmpty()).toList()));
        return true;
    }

    private void detectRootAccess(ServerConnection connection) {
        Thread thread = new Thread(() -> {
            com.kubo.privilege.RootAccess way = rootAccess(connection);
            com.kubo.privilege.RootSession root = new com.kubo.privilege.RootSession(way == null
                    ? com.kubo.privilege.RootAccess.UNKNOWN : way);
            rootSession = root;
            boolean platforms = detectPlatforms(connection);
            Platform.runLater(() -> {
                installRootButton();
                if (!closed && server != null) {
                    // Root known: every window of this server finds it, and the links are read as far as it goes.
                    server.hold(commands, rootSession, this::openByKey);
                    rootSession.elevatedProperty().addListener(linksRoot);
                    readLinks(null);
                    readHardware();
                }
                if (!closed && ScopeView.this.connection != null) {
                    startPage();
                }
                java.util.List<Runnable> waiting = java.util.List.copyOf(waitingForRoot);
                waitingForRoot.clear();
                if (!closed) {
                    waiting.forEach(Runnable::run);
                }
            });
            askUntilTold(connection, root, way != null, platforms);
        }, "kubo-root-detect");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Asks again, now and then, what the server did not answer when the session opened. Left at that, a server that was
     * slow for a moment would be one without root for as long as the session lasts.
     */
    private void askUntilTold(ServerConnection connection, com.kubo.privilege.RootSession root, boolean rootKnown,
                              boolean platformsKnown) {
        boolean known = rootKnown;
        boolean platforms = platformsKnown;
        while (!(known && platforms) && !closed) {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException stopped) {
                return;
            }
            if (closed) {
                return;
            }
            if (!known) {
                com.kubo.privilege.RootAccess now = rootAccess(connection);
                known = now != null;
                if (known) {
                    Platform.runLater(() -> {
                        if (!closed && rootSession == root) {
                            root.reaccess(now);
                        }
                    });
                }
            }
            platforms = platforms || detectPlatforms(connection);
        }
    }

    /**
     * How this account becomes root, or null when the server did not say. Asked a second time when the first answer
     * does not come back: a session marked "no root" for the rest of its life because one command timed out is what
     * made screens say "needs root" to an account that is root.
     */
    private com.kubo.privilege.RootAccess rootAccess(ServerConnection connection) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                CommandEntry entry = connection.read(com.kubo.privilege.RootAccess.DETECT);
                commands.add(entry, CommandService.Origin.MONITOR);
                if (entry.ran()) {
                    return com.kubo.privilege.RootAccess.parse(entry.output());
                }
            } catch (RuntimeException e) {
                // Asked again below, then later: see askUntilTold.
            }
        }
        return null;
    }

    /**
     * Runs {@code open} now when the root state is known, or as soon as it is. Every screen is handed this
     * session's root state: one opened before it was known used to make a root state of its own, which never saw
     * the password typed afterwards and went on saying "needs root" under a Kubo_root wordmark.
     *
     * @return true when {@code open} was put off
     */
    private boolean waitForRoot(Runnable open) {
        if (rootSession != null || closed) {
            return false;
        }
        waitingForRoot.add(open);
        return true;
    }

    /** Runs {@code open} once the root state is known: now, or the moment it is. */
    private void afterRoot(Runnable open) {
        if (!waitForRoot(open)) {
            open.run();
        }
    }

    /**
     * Puts the root button in the header. It is the only way root is ever switched on, and from here it holds for
     * every screen of the session: the wordmark then reads Kubo_root in each window.
     */
    private void installRootButton() {
        if (rootSession == null || closed) {
            return;
        }
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(rootSession,
                (command, done) -> {
                    Thread thread = new Thread(() -> {
                        com.kubo.command.CommandEntry answer;
                        try {
                            answer = connection.exec(command.command(), command.input(),
                                    java.time.Duration.ofSeconds(20));
                        } catch (RuntimeException e) {
                            answer = null;
                        }
                        com.kubo.command.CommandEntry result = answer;
                        Platform.runLater(() -> done.accept(result));
                    }, "kubo-root-verify");
                    thread.setDaemon(true);
                    thread.start();
                },
                this::showRootOverlay, this::hideRootOverlay));
    }

    private void showRootOverlay(Region card) {
        hideRootOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        rootOverlay = new StackPane(scrim, card);
        rootOverlay.setMinSize(0, 0);
        getChildren().add(rootOverlay);
    }

    private void hideRootOverlay() {
        if (rootOverlay != null) {
            getChildren().remove(rootOverlay);
            rootOverlay = null;
        }
    }

    /**
     * Opens the network screen: the firewall, the web routing and what listens behind them.
     */
    private void openNetwork() {
        openNetwork("");
    }

    /** @param wanted "editor" to draw the networks again, a port to show it on the map, empty for the map */
    private void openNetwork(String wanted) {
        if (waitForRoot(() -> openNetwork(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (networkWindow == null || !networkWindow.isShowing()) {
            networkWindow = new com.kubo.ui.network.NetworkWindow(connection, commands, rootSession);
            com.kubo.ui.network.NetworkWindow its = networkWindow;
            its.whenClosed(() -> networkWindow = networkWindow == its ? null : networkWindow);
        }
        if (wanted.equals("editor")) {
            networkWindow.showWiring();
        } else if (wanted.matches("\\d{1,5}")) {
            networkWindow.showPort(Integer.parseInt(wanted));
        } else {
            networkWindow.show();
        }
    }

    /**
     * Opens the services screen: what systemd is running, and what it would still be running after a reboot.
     */
    private void openServices() {
        openServices("");
    }

    /** @param wanted the service to show first, empty for the one that needs it most */
    private void openServices(String wanted) {
        if (waitForRoot(() -> openServices(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (servicesWindow == null || !servicesWindow.isShowing()) {
            servicesWindow = new com.kubo.ui.services.ServicesWindow(connection, commands, rootSession);
            com.kubo.ui.services.ServicesWindow its = servicesWindow;
            its.whenClosed(() -> servicesWindow = servicesWindow == its ? null : servicesWindow);
        }
        servicesWindow.prefer(wanted);
        servicesWindow.show();
    }

    /**
     * Opens the apps screen: what PM2 and supervisor keep running, and the cores and ports they use.
     */
    private void openApps() {
        openApps("");
    }

    /** @param wanted the app to show first, empty for the one that needs it most */
    private void openApps(String wanted) {
        if (waitForRoot(() -> openApps(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.apps.AppsWindow.open(connection, commands, rootSession, wanted.isEmpty() ? null : wanted);
    }

    /**
     * Opens the scheduled tasks: every crontab, the system cron files and the systemd timers, and whether each
     * ran when it should.
     */
    private void openTasks() {
        openTasks("");
    }

    /** @param wanted the task to show first, empty for the one that needs it most */
    private void openTasks(String wanted) {
        if (waitForRoot(() -> openTasks(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.tasks.TasksWindow.open(connection, commands, rootSession, wanted.isEmpty() ? null : wanted);
    }

    /**
     * Opens the accounts: who can sign in, with which keys, who has sudo, what the SSH server accepts, and who
     * signed in or tried.
     */
    private void openUsers() {
        openUsers("");
    }

    /** @param wanted the account to show first, empty for none */
    private void openUsers(String wanted) {
        if (waitForRoot(() -> openUsers(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.users.UsersWindow.open(connection, commands, rootSession, wanted.isEmpty() ? null : wanted, false);
    }

    /**
     * Opens the server repository and its GitHub activity.
     */
    private void openGitHub() {
        openGitHub("");
    }

    /** @param wanted the folder of a repository to show first, empty for all of them */
    private void openGitHub(String wanted) {
        if (waitForRoot(() -> openGitHub(wanted))) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (wanted.isEmpty()) {
            com.kubo.ui.github.GitHubWindow.open(connection, commands, rootSession);
        } else {
            com.kubo.ui.github.GitHubWindow.openPath(connection, commands, rootSession, wanted, null);
        }
    }

    private void openDatabases() {
        openDatabases("");
    }

    /** @param wanted a container or an engine to show first, empty for the first database found */
    private void openDatabases(String wanted) {
        if (waitForRoot(() -> openDatabases(wanted))) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.databases.DatabasesWindow.open(connection, commands, rootSession, wanted);
        }
    }

    private void openKeys() {
        openKeys("");
    }

    /** @param wanted the file of a secret to show first, empty for all of them */
    private void openKeys(String wanted) {
        if (waitForRoot(() -> openKeys(wanted))) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.secrets.KeysWindow.open(connection, commands, rootSession, wanted);
        }
    }

    /** Opens one of this server's screens by name, from any window: the chips, the software page, a link. */
    private void openByKey(String screen) {
        if (connection == null || closed) {
            return;
        }
        // "databases:shop-db" goes straight to that one.
        int mark = screen.indexOf(':');
        String wanted = mark < 0 ? "" : screen.substring(mark + 1);
        switch (mark < 0 ? screen : screen.substring(0, mark)) {
            case "files" -> {
                if (wanted.isEmpty()) {
                    openFiles();
                } else {
                    openFor("machine", wanted);
                }
            }
            case "containers" -> openContainers("");
            case "docker" -> openContainer(wanted);
            case "kubernetes", "machines" -> openContainers(screen);
            case "redis" -> openDatabases("redis");
            case "github" -> openGitHub(wanted);
            case "databases" -> openDatabases(wanted);
            case "keys" -> openKeys(wanted);
            case "network" -> openNetwork(wanted);
            case "services" -> openServices(wanted);
            case "apps" -> openApps(wanted);
            case "tasks" -> openTasks(wanted);
            case "users" -> openUsers(wanted);
            case "logs" -> openLogs();
            case "servers" -> openServers();
            case "hardware" -> showHardware(wanted);
            case "packages" -> openPackages(wanted);
            case "link" -> openServers(wanted);
            case "bridge" -> openBridge();
            case "server", "shell" -> {
                showPackages(false);
                windowToFront();
            }
            case "health" -> {
                showHealth();
                windowToFront();
            }
            default -> { }
        }
    }

    private void windowToFront() {
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage stage) {
            stage.toFront();
        }
    }

    /** The page that tells the server in full, behind the tiles. */
    private void showHealth() {
        showPackages(false);
        home.detail(null);
    }

    /** What its own screen calls the container that goes by this name on the page of the server. */
    private String whole(String container) {
        com.kubo.monitor.Serving.Kept its = page.known().kept().get(container);
        return its == null ? container : its.whole();
    }

    /** @param name the container to show, empty for all of them */
    private void openContainer(String name) {
        if (name.isEmpty()) {
            openContainers("docker");
        } else if (!waitForRoot(() -> openContainer(name)) && connection != null && !closed) {
            com.kubo.ui.containers.ContainersWindow.openBox(connection, commands, rootSession, name);
        }
    }

    /** The servers this one reaches and the ones that reach it. */
    private void openServers() {
        openServers(null);
    }

    private void openBridge() {
        if (waitForRoot(this::openBridge)) {
            return;
        }
        if (connection != null && !closed && server != null) {
            com.kubo.ui.servers.ServersWindow.openBridge(server, commands, rootSession);
        }
    }

    /** @param linking the address of a server to link, empty for none yet, null to only see the servers */
    private void openServers(String linking) {
        if (waitForRoot(() -> openServers(linking))) {
            return;
        }
        if (connection == null || closed || server == null) {
            return;
        }
        com.kubo.ui.servers.ServersWindow.open(server, commands, rootSession, linking);
    }

    /**
     * Reads the links going out of this server and the accounts coming in, in the background: the servers found
     * become known to the session, ready to open. Read again when root changes, since root shows more.
     */
    /**
     * Reads the links of this server off the UI thread; one reading at a time, another asked meanwhile runs once
     * this one is over.
     *
     * @param done told on the UI thread when the reading it asked for is over: null, or why it failed; may be null
     */
    private void readLinks(java.util.function.Consumer<String> done) {
        ServerConnection reached = connection;
        com.kubo.session.Server holder = server;
        if (reached == null || holder == null || closed) {
            if (done != null) {
                done.accept(t("the server did not answer"));
            }
            return;
        }
        if (!linksReading.compareAndSet(false, true)) {
            linksAgain = true;
            if (done != null) {
                linksNext.add(done);
            }
            return;
        }
        if (done != null) {
            linksWaiting.add(done);
        }
        com.kubo.privilege.RootSession root = rootSession;
        Thread thread = new Thread(() -> {
            com.kubo.links.Links read = null;
            String trouble = null;
            try {
                read = new com.kubo.links.LinkService(new com.kubo.command.RemoteRunner(reached, commands, root,
                        CommandService.Origin.LINKS), reached).read();
            } catch (RuntimeException unreadable) {
                trouble = unreadable.getMessage() == null || unreadable.getMessage().isBlank()
                        ? t("the server did not answer") : unreadable.getMessage();
            }
            com.kubo.links.Links found = read;
            String problem = trouble;
            Platform.runLater(() -> {
                linksReading.set(false);
                java.util.List<java.util.function.Consumer<String>> told = java.util.List.copyOf(linksWaiting);
                linksWaiting.clear();
                if (closed) {
                    told.forEach(one -> one.accept(t("the server did not answer")));
                    linksNext.forEach(one -> one.accept(t("the server did not answer")));
                    linksNext.clear();
                    return;
                }
                if (found != null) {
                    // The server connected to from this computer goes by its own name, as its links know it.
                    holder.named(found.hostname());
                    holder.setLinks(found);
                    found.out().forEach(link -> com.kubo.session.Servers.known(holder, link));
                    com.kubo.session.Servers.keepOnly(holder, found.out());
                } else if (holder.links() == null) {
                    home.linksUnread();
                }
                told.forEach(one -> one.accept(problem));
                if (linksAgain) {
                    linksAgain = false;
                    java.util.List<java.util.function.Consumer<String>> next = java.util.List.copyOf(linksNext);
                    linksNext.clear();
                    if (next.isEmpty()) {
                        readLinks(null);
                    } else {
                        // The first one starts the reading, the others wait for that same one.
                        readLinks(next.get(0));
                        linksWaiting.addAll(next.subList(1, next.size()));
                    }
                }
            });
        }, "kubo-links");
        thread.setDaemon(true);
        thread.start();
    }

    /** The programs Kubo works with: which are here, and which would be of use. */
    private void openSoftware() {
        if (waitForRoot(this::openSoftware)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.tools.ToolBoard.open(connection, commands, rootSession, "server", this::showRootOverlay, this::hideRootOverlay,
                () -> { });
    }

    private void openLocalShell() {
        if (closed) {
            return;
        }
        if (localShellWindow == null || !localShellWindow.isShowing()) {
            localShellWindow = new LocalShellWindow();
            LocalShellWindow its = localShellWindow;
            its.whenClosed(() -> localShellWindow = localShellWindow == its ? null : localShellWindow);
        }
        localShellWindow.show();
    }

    /**
     * Opens the history of every session, following this one live.
     */
    private void openLogs() {
        if (logsWindow == null || !logsWindow.isShowing()) {
            logsWindow = new LogsWindow(() -> vault, () -> vaultState, recorder::path, commands)
                    .bindTo(server, connection == null ? "" : connection.target().toString());
            LogsWindow its = logsWindow;
            its.whenClosed(() -> logsWindow = logsWindow == its ? null : logsWindow);
        }
        logsWindow.show();
    }

    /** Every screen and the actions worth a shortcut, for Ctrl+K. */
    public java.util.List<com.kubo.ui.Palette.Entry> paletteEntries() {
        if (connection == null || closed) {
            return java.util.List.of();
        }
        java.util.List<com.kubo.ui.Palette.Entry> all = new java.util.ArrayList<>();
        all.add(screen(com.kubo.i18n.Words.context("home", "health"), "", this::showHealth));
        all.add(screen(t("files"), "", this::openFiles));
        all.add(screen(t("services"), "", this::openServices));
        all.add(screen(t("apps"), "", this::openApps));
        all.add(screen(t("tasks"), "", this::openTasks));
        all.add(screen(t("users"), "", this::openUsers));
        all.add(screen(t("network"), "", this::openNetwork));
        all.add(screen("docker", "", () -> openContainers("docker")));
        all.add(screen("redis", "", () -> openDatabases("redis")));
        all.add(screen("github", "", this::openGitHub));
        all.add(action(t("clone from github"), "", () -> afterRoot(() ->
                com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, rootSession, null))));
        all.add(action(t("add software"), "", this::openSoftware));
        all.add(screen(t("databases"), "", this::openDatabases));
        all.add(screen("kubernetes", "", () -> openContainers("kubernetes")));
        all.add(screen(t("machines"), "", () -> openContainers("machines")));
        all.add(screen(com.kubo.i18n.Words.context("screen", "keys"), "", this::openKeys));
        all.add(screen(t("servers"), "", this::openServers));
        all.add(action(t("link a server"), "", () -> openServers("")));
        all.add(screen(t("packages"), "", () -> showPackages(true)));
        all.add(screen(t("server"), "", () -> showPackages(false)));
        if (hardware != null && hardware.worthShowing()) {
            all.add(screen(t("hardware"), "", () -> showHardware("")));
        }
        all.add(screen("terminal", "", this::toggleTerminal));
        all.add(screen(t("local shell"), "", this::openLocalShell));
        all.add(screen("logs", "", this::openLogs));
        all.add(action(t("new task"), "", () -> afterRoot(() ->
                com.kubo.ui.tasks.TasksWindow.openNewTask(connection, commands, rootSession))));
        all.add(action(t("new account"), "", () -> afterRoot(() ->
                com.kubo.ui.users.UsersWindow.openNewAccount(connection, commands, rootSession))));
        all.add(action(t("add a key"), "", () -> afterRoot(() ->
                com.kubo.ui.users.UsersWindow.open(connection, commands, rootSession, connection.target().username(),
                        true))));
        all.add(action(t("disconnect"), "", this::leave));
        return all;
    }

    private static com.kubo.ui.Palette.Entry screen(String name, String hint, Runnable run) {
        return new com.kubo.ui.Palette.Entry(name, hint, t("screen"), run);
    }

    private static com.kubo.ui.Palette.Entry action(String name, String hint, Runnable run) {
        return new com.kubo.ui.Palette.Entry(name, hint, t("action"), run);
    }

    private void leave() {
        if (closed) {
            return;
        }
        try {
            shutdown();
        } finally {
            // Whatever a page did while closing, the server is left.
            onClosed.run();
        }
    }

    /** Only for the previews: the tiles, on a server that was read. */
    void homeForPreview(String said) {
        com.kubo.ui.home.HomePreview.fill(home, said);
    }

    private VBox buildHeader() {
        disconnectButton.getStyleClass().add("head-button");
        disconnectButton.setOnAction(event -> leave());
        logsButton.setOnAction(event -> openLogs());
        lookButton.setOnAction(event -> toggleLook());
        homeTab.setOnAction(event -> showPackages(false));
        serverTab.setOnAction(event -> showHealth());
        packagesTab.setOnAction(event -> showPackages(true));
        localShellButton.setOnAction(event -> openLocalShell());

        problemLabel.setVisible(false);
        problemLabel.setManaged(false);
        problemLabel.setMaxWidth(420);
        hardwareTab.setOnAction(event -> showHardware(""));
        hardwareTab.setVisible(false);
        hardwareTab.setManaged(false);
        rootSlot.setAlignment(Pos.CENTER_LEFT);

        // The bar tmux keeps: the session in a block, then where you are.
        targetLabel.getStyleClass().setAll("label", "term-window");
        Button software = new Button(t("tools"));
        inked = observable -> software.setGraphic(com.kubo.ui.Glyph.of(com.kubo.ui.Glyph.Kind.DOWNLOAD, 13, com.kubo.ui.look.Looks.shared().ink()));
        com.kubo.ui.look.Looks.shared().nowProperty().addListener(new javafx.beans.WeakInvalidationListener(inked));
        inked.invalidated(null);
        software.getStyleClass().add("head-button");
        software.setFocusTraversable(false);
        Tooltip.install(software, new Tooltip(t("software")));
        software.setOnAction(event -> openSoftware());
        viaLabel.setVisible(false);
        viaLabel.setManaged(false);
        accessLabel.setVisible(false);
        accessLabel.setManaged(false);
        HBox also = new HBox(12, viaLabel, accessLabel);
        also.setAlignment(Pos.CENTER_LEFT);
        HBox header = new com.kubo.ui.HeadBar(null, also, targetLabel, software, rootSlot, disconnectButton).dressed();
        terminalButton.setOnAction(event -> toggleTerminal());
        // Lower case and nothing else. The current one is the lit block.
        serverTab.setText(t("server"));
        packagesTab.setText(t("packages"));
        logsButton.setText("logs");
        disconnectButton.setText(t("disconnect"));
        localShellButton.setText(t("local shell"));
        terminalButton.setText("shell");
        com.kubo.ui.Dock.page(homeTab, "desktop");
        com.kubo.ui.Dock.page(serverTab, "server");
        com.kubo.ui.Dock.page(hardwareTab, "hardware");
        com.kubo.ui.Dock.page(packagesTab, "packages");
        dock.tool(terminalButton, "shell").tool(localShellButton, "local").tool(logsButton, "logs").also(lookButton, "look");
        VBox head = new VBox(header, problemLabel);
        head.getStyleClass().add("dressed");
        com.kubo.ui.look.Worn.itself(head);
        return head;
    }

    private HBox buildStatus() {
        connectionState.getStyleClass().setAll("label", "status-mode", "status-mode-live");
        sampleTime.getStyleClass().setAll("label", "status-message");
        return new com.kubo.ui.FootBar(connectionState, sampleTime, lineFact, answerFact,
                label(t("poll {0}s", ServerMonitor.METRICS_INTERVAL.toSeconds()), "status-fact")).dressed();
    }

    /** Whether the shell is in front of the person, and not behind another page of the window. */
    private boolean shellShown() {
        return terminalVisible && layout.getCenter() == serverStack && home.detailed();
    }

    private void shellSaid() {
        dock.lit(terminalButton, terminalVisible);
    }

    /** Where the look is chosen stands over the tiles: they come first. */
    private void toggleLook() {
        boolean on = !home.looking();
        if (on) {
            showPackages(false);
        }
        home.look(on);
    }

    private void toggleTerminal() {
        if (console == null) return;
        if (terminalVisible && !shellShown()) {
            // It is open behind another page: it comes back as it was left.
            showHealth();
            shellSaid();
            return;
        }
        terminalVisible = !terminalVisible;
        if (terminalVisible) {
            shellOverTiles = !home.detailed();
            showHealth();
        }
        if (terminalVisible) {
            console.setCollapsed(false);
            console.showShell();
            // The shell gets a frame of its own, in the place of what is under the picture of the server.
            if (shellTile == null) {
                // Its way out is on it: in the dock the words would push the others aside.
                shellTile = new com.kubo.ui.Tile("shell", console).accent("tile-green").corner(com.kubo.ui.Tile.way(t("close shell"), this::toggleTerminal));
            }
            console.setBare(true);
        }
        page.setShell(terminalVisible ? shellTile : null);
        if (!terminalVisible && shellOverTiles) {
            home.tiles();
        }
        shellSaid();
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static String web(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }

    /** What one of the monitor's commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.monitor.parse.IdentityParser.COMMAND)) {
            return t("who the machine is");
        }
        if (command.equals(com.kubo.monitor.parse.DisksParser.COMMAND)) {
            return t("disks");
        }
        if (command.equals(com.kubo.monitor.parse.MetricsParser.COMMAND)) {
            return t("processor, memory, network");
        }
        if (command.equals(com.kubo.monitor.parse.PortsParser.COMMAND)) {
            return t("listening ports");
        }
        if (command.contains("sudo")) {
            return "sudo";
        }
        return null;
    }

    /** Only for the previews: the first reading of a session, part way through. */
    void firstReadingForPreview() {
        java.time.Instant now = java.time.Instant.now();
        bootJournal.showForPreview("reading", "alex@web-01",
                List.of(new CommandEntry(now, com.kubo.monitor.parse.IdentityParser.COMMAND, false, 0, "", "",
                                java.time.Duration.ofMillis(84)),
                        new CommandEntry(now, com.kubo.monitor.parse.DisksParser.COMMAND, false, 0, "", "",
                                java.time.Duration.ofMillis(31))));
    }
}
