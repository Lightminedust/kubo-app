package com.kubo.ui.scope;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.logs.SessionLog;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerIdentity;
import com.kubo.model.server.ServerIdentity.UserIdentity;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.ServerMonitor;
import com.kubo.monitor.parse.MetricsParser;
import com.kubo.ui.files.FilesWindow;
import com.kubo.ui.logs.LogsWindow;
import com.kubo.ui.shell.LocalShellWindow;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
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
    private final ScopeHistory scopeHistory = new ScopeHistory();
    private final ResourceGauge cpuGauge = new ResourceGauge("cpu", "#35e8ff");
    private final ResourceGauge memoryGauge = new ResourceGauge("ram", "#b58cff");
    private final ResourceGauge diskGauge = new ResourceGauge("disk", "#ffb347");
    private final com.kubo.ui.Tile cpuTile = new com.kubo.ui.Tile("cpu", cpuGauge).accent("tile-cyan");
    private final com.kubo.ui.Tile memoryTile = new com.kubo.ui.Tile("ram", memoryGauge).accent("tile-violet");
    private final com.kubo.ui.Tile diskTile = new com.kubo.ui.Tile(t("disk"), diskGauge).accent("tile-amber");
    private final com.kubo.ui.Tile historyTile = new com.kubo.ui.Tile(t("history"), scopeHistory).accent("tile-green");
    private final VBox logBox = new VBox(10);
    /** How many commands the journal shows; the LOGS window has the rest. */
    private static final int JOURNAL_ROWS = 40;
    private static final java.util.regex.Pattern SECTION_MARK = java.util.regex.Pattern.compile("echo @@\\w+; ");
    private static final java.util.regex.Pattern SPACES = java.util.regex.Pattern.compile("\\s+");
    /** The commands the journal's rows show, newest first, in the order of {@link #logBox}'s children. */
    private final java.util.ArrayDeque<CommandEntry> shownEntries = new java.util.ArrayDeque<>();
    /** Set while a journal update is waiting for the FX thread: a burst of commands is drawn once. */
    private final java.util.concurrent.atomic.AtomicBoolean logQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** The account the badges were drawn for, so they are only built again when it changes. */
    private UserIdentity badgesFor;
    private final Label logOk = label("0 OK", "journal-ok");
    private final Label logFailed = label("0 FAILED", "journal-error");
    private final Label logNotRun = label("0 NOT RUN", "journal-warning");
    private final Label transferValue = label("—", "metric-value");
    private final Label sampleTime = label(t("waiting for data"), "home-muted");
    private final Label connectionState = label(t("connecting"), "home-muted");
    private final Button terminalButton = new Button("terminal");
    private com.kubo.ui.Tile shellTile;
    private Node machineArea;
    private Node journal;
    private boolean terminalVisible;
    private Runnable stopLogListener = () -> {};
    private final CommandService commands = new CommandService();

    private final Circle stateDot = new Circle(3.5, IDLE);
    private final Label targetLabel = label("", "series");
    private final Label latencyLabel = label(t("latency —"), "header-note");
    // A polling step failing while monitoring goes on: shown until a step succeeds again.
    private final Label problemLabel = label("", "monitor-problem");
    private final Button filesButton = new Button("FILES");
    private final Button disconnectButton = new Button("DISCONNECT");
    private FilesWindow filesWindow;
    private final Button logsButton = new Button("LOGS");
    private LogsWindow logsWindow;
    private final Button dockerButton = new Button("DOCKER");
    private com.kubo.ui.docker.DockerWindow dockerWindow;
    private final Button redisButton = new Button("REDIS");
    private final Button githubButton = new Button("github");
    private final Button databasesButton = new Button(t("databases"));
    private final Button kubernetesButton = new Button("kubernetes");
    private final Button machinesButton = new Button(t("machines"));
    private final Button keysButton = new Button(com.kubo.i18n.Words.context("screen", "keys"));
    private final Button serversButton = new Button(t("servers"));
    private com.kubo.ui.redis.RedisWindow redisWindow;
    private final Button networkButton = new Button("NETWORK");
    private final Button servicesButton = new Button("SERVICES");
    private final Button appsButton = new Button(t("apps"));
    private final Button tasksButton = new Button(t("tasks"));
    private final Button usersButton = new Button(t("users"));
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
    private final Button serverTab = new Button("SERVER");
    private final Button packagesTab = new Button("PACKAGES");
    private final Button healthTab = new Button(t("health"));
    private com.kubo.ui.health.HealthView healthView;
    private final javafx.beans.value.ChangeListener<Boolean> healthRoot = (observable, before, now) -> {
        if (healthView != null) {
            healthView.setRootOn(now, this.connection == null ? "" : this.connection.target().username());
            healthView.check();
        }
    };
    private BorderPane layout;
    private BorderPane serverBody;
    /** The server body with the first reading's journal over it, which is what the window shows. */
    private StackPane serverStack;
    /** The first reading of a session, as Kubo's journal: who the machine is, its disks, what it is doing. */
    private final com.kubo.ui.Journal bootJournal = new com.kubo.ui.Journal(ScopeView::words);
    private Runnable stopBootJournal = () -> { };
    private com.kubo.ui.ServerConsole console;
    private com.kubo.ui.packages.PackagesView packagesView;

    private final Label titleLabel = label("READING", "scope-title");
    /** Recording failures stay visible even when the journal is hidden. */
    private final Label logTrouble = label("", "card-problem");
    private final HBox badges = new HBox(8);
    private final Label loadValue = label("—", "metric-value");
    private final Label osValue = label("—", "fetch-value");
    private final Label kernelValue = label("—", "fetch-value");
    private final Label cpuFact = label("—", "fetch-value");
    private final Label memoryFact = label("—", "fetch-value");
    private final Label processesValue = label("—", "metric-value");
    private final Label uptimeValue = label("—", "metric-value");


    /** What the screen turns into when the session ends without anybody leaving it. */
    private final LostView lostView = new LostView(this::leave);
    /** When the server last answered a command: where the time line of a lost session starts. */
    private volatile java.time.Instant lastAnswer;


    private SshConnection connection;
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

    public ScopeView() {
        getStyleClass().add("scope-view");

        // A short row of three dials, and under it one panel with all of the history. The dials say
        // where things are; the history says where they have been. Kept apart, the row stays short and
        // even, and the history gets the height instead of three half-empty boxes sharing it.
        GridPane resources = new GridPane();
        resources.setHgap(18);
        com.kubo.ui.Tile[] tiles = {cpuTile, memoryTile, diskTile};
        for (int i = 0; i < tiles.length; i++) {
            javafx.scene.layout.ColumnConstraints column = new javafx.scene.layout.ColumnConstraints();
            column.setPercentWidth(100.0 / tiles.length);
            resources.getColumnConstraints().add(column);
            tiles[i].setMinHeight(Region.USE_PREF_SIZE);
            resources.add(tiles[i], i, 0);
        }
        resources.setMinHeight(Region.USE_PREF_SIZE);
        historyTile.setTag(t("last 3 min"));
        historyTile.setMinHeight(0);
        com.kubo.ui.Tile machine = new com.kubo.ui.Tile("machine", buildMachine());
        machine.setMinHeight(Region.USE_PREF_SIZE);
        VBox left = new VBox(20, machine, resources, historyTile);
        VBox.setVgrow(historyTile, Priority.ALWAYS);
        left.setMinWidth(0);
        left.setPadding(new Insets(10, 0, 0, 0));
        ScrollPane machineScroll = scroll(left);
        machineScroll.setMinSize(0, 0);
        machineScroll.setFitToHeight(true);
        journal = buildJournal();
        machineArea = machineScroll;
        serverBody = new BorderPane(machineScroll);
        serverBody.getStyleClass().addAll("home-body", "tiles");
        serverBody.setRight(journal);
        BorderPane.setMargin(journal, new Insets(10, 0, 0, 18));
        serverBody.setMinSize(0, 0);
        serverBody.heightProperty().addListener((observable, before, height) -> {
            boolean compact = terminalVisible || height.doubleValue() < 480;
            serverBody.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("compact"), compact);
            // With the shell open, or in a short window, the history goes and the dials stay.
            historyTile.setVisible(!compact);
            historyTile.setManaged(!compact);
        });
        serverStack = new StackPane(serverBody, bootJournal);
        layout = new BorderPane(serverStack);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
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
        SshConnection connection = this.connection;
        server.hold(commands, null, this::openByKey);
        server.setLinkReader(this::readLinks);
        showVia(server);
        detectRootAccess(connection);
        console = new com.kubo.ui.ServerConsole(connection, commands, null, "SERVER",
                CommandService.Origin.MONITOR, java.util.Set.of(CommandService.Origin.PACKAGES));
        targetLabel.setText(connection.target().toString());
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
                    if (!closed) updateLog(commands.getHistory());
                });
            }
        });
        // Every command from the first one; they reach the log once the vault is open. Where the log is lives in the
        // LOGS window, which is the screen for it.
        commands.addLoggedListener(recorder::append);
        openVault(connection);
        monitor = new ServerMonitor(connection, commands,
                read -> Platform.runLater(() -> apply(read, commands.getHistory())),
                message -> Platform.runLater(() -> showLost(message)));
        // The scope reads every two seconds. It does that only while its window is the one in front: otherwise
        // it takes the single connection from whichever screen the operator opened on top of it.
        monitor.setAwake(() -> shown && com.kubo.command.Attention.holds(ATTENTION));
        monitor.setOnProblem(message -> Platform.runLater(() -> {
            problemLabel.setText(message.isEmpty() ? "" : t("DEGRADED  ·  {0}", message));
            problemLabel.setVisible(!message.isEmpty());
            problemLabel.setManaged(!message.isEmpty());
        }));
        monitor.start();
    }

    /** Says whether the main window shows this server; shown again, its figures are read at once. */
    public void setShown(boolean value) {
        shown = value;
        if (value) {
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
        SshConnection reached = connection;
        com.kubo.privilege.RootSession root = rootSession;
        if (reached == null || root == null || closed) {
            return;
        }
        Thread thread = new Thread(() -> {
            com.kubo.privilege.RootAccess now = rootAccess(reached);
            Platform.runLater(() -> {
                if (!closed && rootSession == root) {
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
    }

    /**
     * Reads the server's machine id and opens the vault that seals this session's log, in the background: one round
     * trip, while the first readings go out. Logs this server had in clear are then sealed in turn.
     *
     * <p>A server without a machine id gets no log at all on this computer, rather than one in clear.
     */
    private void openVault(SshConnection reached) {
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
        waitingForRoot.clear();
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(healthRoot);
            rootSession.elevatedProperty().removeListener(linksRoot);
        }
        if (healthView != null) {
            healthView.shutdown();
            healthView = null;
        }
        stopLogListener.run();
        if (filesWindow != null) {
            // The files window is the session's: only this server's files leave it.
            FilesWindow.drop(connection);
            filesWindow = null;
        }
        if (logsWindow != null) {
            logsWindow.close();
            logsWindow = null;
        }
        if (dockerWindow != null) {
            dockerWindow.close();
            dockerWindow = null;
        }
        if (redisWindow != null) {
            redisWindow.close();
            redisWindow = null;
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
        if (connection != null) {
            SshConnection closing = connection;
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
        lostView.show(target, loss);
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
        history.forEach(scopeHistory::push);
        apply(server, log);
        if (showTerminal) toggleTerminal();
        if (lost) {
            showLost("Connection lost: Broken pipe");
            updateLog(log);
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
        ServerIdentity identity = server.identity();
        titleLabel.setText(identity.user().username() + "@" + identity.hostname());
        osValue.setText(identity.osRelease());
        kernelValue.setText(identity.kernelVersion());
        cpuFact.setText(identity.cores() + " × " + identity.cpuModel());
        if (cpuFact.getTooltip() == null || !cpuFact.getTooltip().getText().equals(identity.cpuModel())) {
            cpuFact.setTooltip(new Tooltip(identity.cpuModel()));
        }
        memoryFact.setText(Format.bytes(identity.totalMemoryBytes()));
        updateBadges(identity.user());
        if (server.metrics().isPresent()) {
            ServerMetrics metrics = server.metrics().get();
            scopeHistory.push(metrics);
            updateFigures(metrics, identity.cores());
            ServerMetrics.MemoryMetrics memory = metrics.memory();
            cpuGauge.update(metrics.cpuPercent());
            cpuGauge.facts(t("steal"), Format.percent(metrics.stealPercent()).replace(" ", ""),
                    t("load/core"), String.format(Locale.ROOT, "%.2f",
                            metrics.loadAverage().oneMin() / Math.max(1, identity.cores())),
                    "procs", String.valueOf(metrics.processCount()));
            cpuTile.setTag(identity.cores() == 1 ? t("1 core") : t("{0} cores", identity.cores()));
            memoryGauge.update(memory.usagePercentage());
            memoryGauge.facts(t("used"), Format.bytes(memory.usedBytes()),
                    t("free"), Format.bytes(memory.availableBytes()),
                    "swap", memory.totalSwapBytes() == 0 ? t("none") : Format.bytes(memory.usedSwapBytes()));
            memoryTile.setTag(Format.bytes(memory.totalBytes()));
            transferValue.setText("↓ " + Format.rate(metrics.network().rxBytesPerSec())
                    + "   ↑ " + Format.rate(metrics.network().txBytesPerSec()));
            sampleTime.setText(t("updated {0}", CLOCK.format(metrics.timestamp())));
            connectionState.setText(t("connected"));
        } else {
            cpuGauge.update(Double.NaN);
            memoryGauge.update(Double.NaN);
            connectionState.setText(t("reading"));
        }
        updateDisks(server.disks());
        updateLog(log);
        stateDot.setFill(LIVE);
    }

    private void updateBadges(UserIdentity user) {
        // Every two seconds the same account: the badges are built once, and again only if it changes.
        if (user.equals(badgesFor)) {
            return;
        }
        badgesFor = user;
        badges.getChildren().setAll(badge(user.username(), "badge"));
        if (user.isRoot()) {
            badges.getChildren().add(badge("root", "badge-alert"));
        }
        if (user.inSudoGroup()) {
            badges.getChildren().add(badge("sudo", "badge"));
        }
        if (user.inDockerGroup()) {
            badges.getChildren().add(badge("docker", "badge-accent"));
        }
    }

    private void updateFigures(ServerMetrics metrics, int cores) {
        ServerMetrics.LoadAverage load = metrics.loadAverage();
        loadValue.setText(String.format(Locale.ROOT, "%.2f  %.2f  %.2f", load.oneMin(), load.fiveMin(), load.fifteenMin()));
        loadValue.setStyle(load.oneMin() >= cores ? "-fx-text-fill: " + web(ALERT) + ";" : "");

        processesValue.setText(String.valueOf(metrics.processCount()));
        uptimeValue.setText(Format.uptime(metrics.uptimeSeconds()));
    }

    /**
     * The dial is the fullest filesystem, since that is the one that stops the machine. Beside it, the
     * fullest three by name and share; the sizes are in each line's tooltip.
     */
    private void updateDisks(List<DiskPartition> disks) {
        if (disks.isEmpty()) {
            diskGauge.update(Double.NaN);
            diskGauge.facts(t("disk"), t("none found"));
            diskTile.setTag("");
            return;
        }
        List<DiskPartition> fullest = disks.stream()
                .sorted(java.util.Comparator.comparingDouble(DiskPartition::usedPercentage).reversed())
                .toList();
        diskGauge.update(fullest.getFirst().usedPercentage());
        List<String[]> rows = new java.util.ArrayList<>();
        for (DiskPartition disk : fullest.subList(0, Math.min(3, fullest.size()))) {
            // The share fits beside the dial; the sizes do not, so they are on the line's tooltip.
            rows.add(new String[]{disk.mountPoint(), String.format(Locale.ROOT, "%.0f%%", disk.usedPercentage()),
                    t("{0}  {1} of {2}, {3} free", disk.mountPoint(), Format.bytes(disk.usedBytes()),
                            Format.bytes(disk.totalBytes()), Format.bytes(disk.availableBytes()))});
        }
        diskGauge.rows(rows.toArray(String[][]::new));
        diskTile.setTag(disks.size() == 1 ? t("1 filesystem") : t("{0} filesystems", disks.size()));
    }

    /**
     * Brings the journal up to date with the history.
     *
     * <p>Only the commands that arrived since the last call get a row: the rows already on screen stay. Building
     * the forty rows again cost about 34 ms of the one thread every Kubo window draws on, and this runs for every
     * command any screen sends, so a reading of twenty commands in another window froze them all for most of a
     * second.
     */
    private void updateLog(List<CommandEntry> log) {
        int ok = 0;
        int failed = 0;
        for (CommandEntry entry : log) {
            if (entry.success()) {
                ok++;
            } else if (entry.ran()) {
                failed++;
            }
        }
        logOk.setText(t("{0} ok", ok));
        logFailed.setText(t("{0} failed", failed));
        int skipped = log.size() - ok - failed;
        logNotRun.setText(skipped == 1 ? t("1 skipped") : t("{0} skipped", skipped));

        // Where the newest row on screen sits in the history. Entries are compared as the very same objects: the
        // history hands back the ones it holds.
        CommandEntry newestShown = shownEntries.peekFirst();
        int from = -1;
        if (newestShown != null) {
            for (int i = log.size() - 1; i >= 0; i--) {
                if (log.get(i) == newestShown) {
                    from = i + 1;
                    break;
                }
            }
        }
        if (from < 0) {
            // Nothing shown yet, or everything shown has left the history: start again.
            shownEntries.clear();
            logBox.getChildren().clear();
            if (log.isEmpty()) {
                logBox.getChildren().add(label(t("waiting for commands…"), "home-muted"));
            }
            from = 0;
        }
        // Bound the visible journal; the LOGS window keeps the complete session.
        for (int i = Math.max(from, log.size() - JOURNAL_ROWS); i < log.size(); i++) {
            CommandEntry entry = log.get(i);
            if (shownEntries.isEmpty()) {
                logBox.getChildren().clear();
            }
            shownEntries.addFirst(entry);
            logBox.getChildren().add(0, journalRow(entry));
        }
        while (shownEntries.size() > JOURNAL_ROWS) {
            shownEntries.removeLast();
            logBox.getChildren().removeLast();
        }
        for (int i = log.size() - 1; i >= 0; i--) {
            CommandEntry entry = log.get(i);
            if (entry.ran() && entry.command().equals(MetricsParser.COMMAND)) {
                latencyLabel.setText(t("latency {0} ms", entry.duration().toMillis()));
                break;
            }
        }
    }

    /**
     * One line of the journal. The way systemd reports a boot: the verdict in brackets at the start of the line,
     * green, red or amber, and everything else after it. Anybody who has watched a Linux machine start reads this
     * column without being told what it is.
     */
    private static VBox journalRow(CommandEntry entry) {
        String result = entry.success() ? "[  OK  ]" : entry.ran() ? "[FAILED]" : "[ SKIP ]";
        Label state = label(result, entry.success() ? "journal-ok" : entry.ran() ? "journal-error" : "journal-warning");
        state.setMinWidth(Region.USE_PREF_SIZE);
        Label time = label(CLOCK.format(entry.executedAt()), "home-muted");
        time.setMinWidth(Region.USE_PREF_SIZE);
        Label took = label(entry.duration().toMillis() + "ms", "home-muted");
        took.setMinWidth(Region.USE_PREF_SIZE);
        String commandText = SPACES.matcher(SECTION_MARK.matcher(entry.command()).replaceAll(""))
                .replaceAll(" ").strip();
        Label command = label(commandText, "journal-command");
        command.setMinWidth(0);
        command.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(command, Priority.ALWAYS);
        HBox meta = new HBox(10, state, time, command, took);
        meta.setAlignment(Pos.CENTER_LEFT);
        VBox row = new VBox(2, meta);
        row.setMinHeight(Region.USE_PREF_SIZE);
        if (!entry.success() && !entry.error().isBlank()) {
            Label error = label(SPACES.matcher(entry.error()).replaceAll(" ").strip(), "journal-detail");
            error.setMinWidth(0);
            error.setMaxWidth(Double.MAX_VALUE);
            row.getChildren().add(error);
        }
        row.getStyleClass().add("journal-row");
        com.kubo.ui.Tips.later(row, entry.command() + "\nexit " + entry.exitCode()
                + (entry.error().isBlank() ? "" : "\n" + entry.error().strip()));
        return row;
    }

    private void showLost(String message) {
        if (closed) {
            return;
        }
        if (bootJournal.active()) {
            stopBootJournal.run();
            bootJournal.finish(t("read"), t("disconnected"));
        }
        connectionState.setText(t("disconnected"));
        // The block that was green goes red: the one place on the screen that says the link is gone.
        connectionState.getStyleClass().remove("status-mode-live");
        connectionState.getStyleClass().add("status-mode-error");
        sampleTime.setText(t("disconnected"));
        stateDot.setFill(ALERT);
        java.time.Instant last = lastAnswer;
        SshConnection reached = connection;
        String said = reached == null || reached.dropMessage().isBlank() ? message : reached.dropMessage();
        com.kubo.connection.ssh.LinkLoss loss = new com.kubo.connection.ssh.LinkLoss(
                reached == null ? com.kubo.connection.ssh.LinkLoss.classify(null, message) : reached.dropCause(message),
                said, last, java.time.Instant.now(), com.kubo.monitor.SleepWatch.since(last));
        lostView.show(reached == null ? targetLabel.getText() : reached.target().toString(), loss);
        // Seen from whichever Kubo window is in front: the others only hold what the connection gave them.
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage stage
                && javafx.stage.Window.getWindows().stream().anyMatch(javafx.stage.Window::isFocused)) {
            stage.toFront();
        }
        disconnectButton.setText(t("BACK"));
        filesButton.setDisable(true);
        updateLog(commands.getHistory());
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
        filesWindow = FilesWindow.open(connection, commands, this::openLogs, rootSession);
        filesWindow.show();
    }

    /**
     * Opens the Docker screen, finding out first whether Docker is usable and how to reach it.
     */
    private void openDocker() {
        if (waitForRoot(this::openDocker)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (dockerWindow == null || !dockerWindow.isShowing()) {
            dockerWindow = new com.kubo.ui.docker.DockerWindow(connection, commands, this::openLogs, rootSession);
        }
        dockerWindow.show();
    }

    /**
     * Shows either the server itself or what is installed on it, keeping the header and the shell in place.
     */
    /**
     * The health of the server, gathered from every screen: the first thing shown once connected. Made once root
     * is known, so its checks read as far as this session can.
     */
    private void showHealth() {
        if (connection == null || closed) {
            return;
        }
        if (waitForRoot(this::showHealth)) {
            return;
        }
        serverTab.getStyleClass().remove("scope-tab-active");
        packagesTab.getStyleClass().remove("scope-tab-active");
        healthTab.getStyleClass().remove("scope-tab-active");
        healthTab.getStyleClass().add("scope-tab-active");
        if (healthView == null) {
            healthView = new com.kubo.ui.health.HealthView(new com.kubo.health.HealthService(connection, commands,
                    rootSession == null ? null : rootSession.privilege()), this::openFor);
            healthView.setRootOn(rootSession != null && rootSession.rootOn(),
                    connection.target().username());
            // What only root can tell asks for root the way the header does.
            healthView.setRoot(() -> rootSlot.getChildren().stream()
                    .filter(node -> node instanceof com.kubo.ui.RootButton).findFirst()
                    .ifPresent(node -> ((com.kubo.ui.RootButton) node).fire()));
            if (rootSession != null) {
                rootSession.elevatedProperty().addListener(healthRoot);
            }
            healthView.check();
        }
        layout.setCenter(healthView);
    }

    /** Opens the screen a health line is about, on the thing it is about. */
    private void openFor(String area, String focus) {
        if (waitForRoot(() -> openFor(area, focus))) {
            return;
        }
        String picked = focus == null || focus.isEmpty() ? null : focus;
        switch (area) {
            case "disk" -> showPackages(false);
            case "packages" -> showPackages(true);
            case "services" -> openServices();
            case "network" -> openNetwork();
            case "apps" -> com.kubo.ui.apps.AppsWindow.open(connection, commands, rootSession, picked);
            case "tasks" -> com.kubo.ui.tasks.TasksWindow.open(connection, commands, rootSession, picked);
            case "users" -> com.kubo.ui.users.UsersWindow.open(connection, commands, rootSession, picked, false);
            default -> { }
        }
    }

    private void showPackages(boolean packages) {
        if (packages && packagesView == null && waitForRoot(() -> showPackages(true))) {
            return;
        }
        serverTab.getStyleClass().remove("scope-tab-active");
        packagesTab.getStyleClass().remove("scope-tab-active");
        healthTab.getStyleClass().remove("scope-tab-active");
        (packages ? packagesTab : serverTab).getStyleClass().add("scope-tab-active");
        if (!packages) {
            layout.setCenter(serverStack);
            return;
        }
        if (packagesView == null) {
            if (connection == null) {
                return;
            }
            packagesView = new com.kubo.ui.packages.PackagesView(
                    new com.kubo.packages.AptService(connection, commands,
                            rootSession == null ? null : rootSession.privilege()),
                    rootSession,
                    // Only so the packages screen can restart what an upgrade left running on old libraries.
                    new com.kubo.services.ServiceControl(connection, commands,
                            rootSession == null ? null : rootSession.privilege()));
            packagesView.watch(commands, connection.target().username() + "@" + connection.target().host());
            packagesView.start();
        }
        layout.setCenter(packagesView);
    }

    /**
     * Works out how this account can become root, once, so every screen shares the same root state.
     */
    /**
     * Whether the server runs Kubernetes or virtual machines: their screens are only offered where they exist,
     * so the row of destinations stays short on the servers that have neither.
     */
    private void detectPlatforms(SshConnection connection) {
        String command = "command -v kubectl k3s microk8s >/dev/null 2>&1 && echo kubernetes; "
                + "{ command -v pvesh || command -v virsh; } >/dev/null 2>&1 && echo machines; true";
        CommandEntry entry;
        try {
            entry = connection.exec(command);
        } catch (RuntimeException e) {
            return;
        }
        commands.add(entry, CommandService.Origin.MONITOR);
        String found = entry.output();
        Platform.runLater(() -> {
            kubernetesButton.setVisible(found.contains("kubernetes"));
            kubernetesButton.setManaged(found.contains("kubernetes"));
            machinesButton.setVisible(found.contains("machines"));
            machinesButton.setManaged(found.contains("machines"));
        });
    }

    private void detectRootAccess(SshConnection connection) {
        Thread thread = new Thread(() -> {
            rootSession = new com.kubo.privilege.RootSession(rootAccess(connection));
            detectPlatforms(connection);
            Platform.runLater(() -> {
                installRootButton();
                if (!closed && server != null) {
                    // Root known: every window of this server finds it, and the links are read as far as it goes.
                    server.hold(commands, rootSession, this::openByKey);
                    rootSession.elevatedProperty().addListener(linksRoot);
                    readLinks(null);
                }
                // Root known: the health of the server is what the session opens on, unless the shell was
                // opened meanwhile.
                if (!terminalVisible) {
                    showHealth();
                }
                java.util.List<Runnable> waiting = java.util.List.copyOf(waitingForRoot);
                waitingForRoot.clear();
                if (!closed) {
                    waiting.forEach(Runnable::run);
                }
            });
        }, "kubo-root-detect");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * How this account becomes root. Asked a second time when the first answer does not come back: a session
     * marked "no root" for the rest of its life because one command timed out is what made screens say "needs
     * root" to an account that is root.
     */
    private com.kubo.privilege.RootAccess rootAccess(SshConnection connection) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                CommandEntry entry = connection.exec(com.kubo.privilege.RootAccess.DETECT);
                commands.add(entry, CommandService.Origin.MONITOR);
                if (entry.ran()) {
                    return com.kubo.privilege.RootAccess.parse(entry.output());
                }
            } catch (RuntimeException e) {
                // Asked again below, then taken as no root.
            }
        }
        return com.kubo.privilege.RootAccess.NONE;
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
        if (waitForRoot(this::openNetwork)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (networkWindow == null || !networkWindow.isShowing()) {
            networkWindow = new com.kubo.ui.network.NetworkWindow(connection, commands, rootSession);
        }
        networkWindow.show();
    }

    /**
     * Opens the services screen: what systemd is running, and what it would still be running after a reboot.
     */
    private void openServices() {
        if (waitForRoot(this::openServices)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (servicesWindow == null || !servicesWindow.isShowing()) {
            servicesWindow = new com.kubo.ui.services.ServicesWindow(connection, commands, rootSession);
        }
        servicesWindow.show();
    }

    /**
     * Opens the apps screen: what PM2 and supervisor keep running, and the cores and ports they use.
     */
    private void openApps() {
        if (waitForRoot(this::openApps)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.apps.AppsWindow.open(connection, commands, rootSession, null);
    }

    /**
     * Opens the scheduled tasks: every crontab, the system cron files and the systemd timers, and whether each
     * ran when it should.
     */
    private void openTasks() {
        if (waitForRoot(this::openTasks)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.tasks.TasksWindow.open(connection, commands, rootSession, null);
    }

    /**
     * Opens the accounts: who can sign in, with which keys, who has sudo, what the SSH server accepts, and who
     * signed in or tried.
     */
    private void openUsers() {
        if (waitForRoot(this::openUsers)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.users.UsersWindow.open(connection, commands, rootSession, null, false);
    }

    /**
     * Opens the server repository and its GitHub activity.
     */
    private void openGitHub() {
        if (waitForRoot(this::openGitHub)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.github.GitHubWindow.open(connection, commands, rootSession);
    }

    private void openDatabases() {
        if (waitForRoot(this::openDatabases)) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.databases.DatabasesWindow.open(connection, commands, rootSession);
        }
    }

    private void openKubernetes() {
        if (waitForRoot(this::openKubernetes)) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.kubernetes.KubeWindow.open(connection, commands, rootSession);
        }
    }

    private void openMachines() {
        if (waitForRoot(this::openMachines)) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.machines.MachinesWindow.open(connection, commands, rootSession);
        }
    }

    private void openKeys() {
        if (waitForRoot(this::openKeys)) {
            return;
        }
        if (connection != null && !closed) {
            com.kubo.ui.secrets.KeysWindow.open(connection, commands, rootSession);
        }
    }

    /** Opens one of this server's screens by name, from any window: the chips, the software page, a link. */
    private void openByKey(String screen) {
        if (connection == null || closed) {
            return;
        }
        switch (screen) {
            case "files" -> openFiles();
            case "docker" -> openDocker();
            case "redis" -> openRedis();
            case "github" -> openGitHub();
            case "databases" -> openDatabases();
            case "kubernetes" -> openKubernetes();
            case "machines" -> openMachines();
            case "keys" -> openKeys();
            case "network" -> openNetwork();
            case "services" -> openServices();
            case "apps" -> openApps();
            case "tasks" -> openTasks();
            case "users" -> openUsers();
            case "logs" -> openLogs();
            case "servers" -> openServers();
            case "link" -> openServers(true);
            default -> { }
        }
    }

    /** The servers this one reaches and the ones that reach it. */
    private void openServers() {
        openServers(false);
    }

    private void openServers(boolean linking) {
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
        SshConnection reached = connection;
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

    /** The download page: software this server can have, one click each. */
    private void openSoftware() {
        if (waitForRoot(this::openSoftware)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        com.kubo.ui.SoftwareCard.open(connection, commands, rootSession, this::showRootOverlay,
                this::hideRootOverlay);
    }

    /** Opens Redis on the host or in a container. */
    private void openRedis() {
        if (waitForRoot(this::openRedis)) {
            return;
        }
        if (connection == null || closed) {
            return;
        }
        if (redisWindow == null || !redisWindow.isShowing()) {
            redisWindow = new com.kubo.ui.redis.RedisWindow(connection, commands, rootSession);
        }
        redisWindow.show();
    }

    private void openLocalShell() {
        if (closed) {
            return;
        }
        if (localShellWindow == null || !localShellWindow.isShowing()) {
            localShellWindow = new LocalShellWindow(commands);
        }
        localShellWindow.show();
    }

    /**
     * Opens the history of every session, following this one live.
     */
    private void openLogs() {
        if (logsWindow == null || !logsWindow.isShowing()) {
            logsWindow = new LogsWindow(vault, vaultState, recorder.path(), commands).bindTo(server);
        }
        logsWindow.show();
    }

    /** Every screen and the actions worth a shortcut, for Ctrl+K. */
    public java.util.List<com.kubo.ui.Palette.Entry> paletteEntries() {
        if (connection == null || closed) {
            return java.util.List.of();
        }
        java.util.List<com.kubo.ui.Palette.Entry> all = new java.util.ArrayList<>();
        all.add(screen(t("health"), "", this::showHealth));
        all.add(screen(t("files"), "", this::openFiles));
        all.add(screen(t("services"), "", this::openServices));
        all.add(screen(t("apps"), "", this::openApps));
        all.add(screen(t("tasks"), "", this::openTasks));
        all.add(screen(t("users"), "", this::openUsers));
        all.add(screen(t("network"), "", this::openNetwork));
        all.add(screen("docker", "", this::openDocker));
        all.add(screen("redis", "", this::openRedis));
        all.add(screen("github", "", this::openGitHub));
        all.add(action(t("clone from github"), "", () -> afterRoot(() ->
                com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, rootSession, null))));
        all.add(action(t("add software"), "", this::openSoftware));
        all.add(screen(t("databases"), "", this::openDatabases));
        all.add(screen("kubernetes", "", this::openKubernetes));
        all.add(screen(t("machines"), "", this::openMachines));
        all.add(screen(com.kubo.i18n.Words.context("screen", "keys"), "", this::openKeys));
        all.add(screen(t("servers"), "", this::openServers));
        all.add(action(t("link a server"), "", () -> openServers(true)));
        all.add(screen(t("packages"), "", () -> showPackages(true)));
        all.add(screen(t("server"), "", () -> showPackages(false)));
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
        closed = true;
        shutdown();
        onClosed.run();
    }

    private VBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        disconnectButton.getStyleClass().add("ghost-button");
        disconnectButton.setOnAction(event -> leave());
        filesButton.getStyleClass().add("ghost-button");
        filesButton.setOnAction(event -> openFiles());
        logsButton.getStyleClass().add("ghost-button");
        logsButton.setOnAction(event -> openLogs());
        dockerButton.getStyleClass().add("ghost-button");
        dockerButton.setOnAction(event -> openDocker());
        redisButton.getStyleClass().add("ghost-button");
        redisButton.setOnAction(event -> openRedis());
        githubButton.getStyleClass().add("ghost-button");
        githubButton.setOnAction(event -> openGitHub());
        databasesButton.getStyleClass().add("ghost-button");
        databasesButton.setOnAction(event -> openDatabases());
        kubernetesButton.getStyleClass().add("ghost-button");
        kubernetesButton.setOnAction(event -> openKubernetes());
        kubernetesButton.setVisible(false);
        kubernetesButton.setManaged(false);
        machinesButton.getStyleClass().add("ghost-button");
        machinesButton.setOnAction(event -> openMachines());
        machinesButton.setVisible(false);
        machinesButton.setManaged(false);
        keysButton.getStyleClass().add("ghost-button");
        keysButton.setOnAction(event -> openKeys());
        serversButton.getStyleClass().add("ghost-button");
        serversButton.setOnAction(event -> openServers());
        networkButton.getStyleClass().add("ghost-button");
        networkButton.setOnAction(event -> openNetwork());
        servicesButton.getStyleClass().add("ghost-button");
        servicesButton.setOnAction(event -> openServices());
        appsButton.getStyleClass().add("ghost-button");
        appsButton.setOnAction(event -> openApps());
        tasksButton.getStyleClass().add("ghost-button");
        tasksButton.setOnAction(event -> openTasks());
        usersButton.getStyleClass().add("ghost-button");
        usersButton.setOnAction(event -> openUsers());
        serverTab.getStyleClass().addAll("scope-tab", "scope-tab-active");
        serverTab.setFocusTraversable(false);
        serverTab.setOnAction(event -> showPackages(false));
        packagesTab.getStyleClass().add("scope-tab");
        packagesTab.setFocusTraversable(false);
        packagesTab.setOnAction(event -> showPackages(true));
        localShellButton.getStyleClass().add("ghost-button");
        localShellButton.setOnAction(event -> openLocalShell());

        problemLabel.setVisible(false);
        problemLabel.setManaged(false);
        problemLabel.setMaxWidth(420);
        healthTab.getStyleClass().add("scope-tab");
        healthTab.setFocusTraversable(false);
        healthTab.setOnAction(event -> showHealth());
        HBox tabs = new HBox(2, healthTab, serverTab, packagesTab);
        tabs.getStyleClass().add("scope-switch");
        tabs.setAlignment(Pos.CENTER_LEFT);
        rootSlot.setAlignment(Pos.CENTER_LEFT);

        // The bar tmux keeps: the session in a block, then where you are.
        targetLabel.getStyleClass().setAll("label", "term-window");
        Button software = new Button();
        software.setGraphic(com.kubo.ui.Glyph.of(com.kubo.ui.Glyph.Kind.DOWNLOAD, 15, Color.web("#35e8ff")));
        software.getStyleClass().add("kicon-button");
        software.setFocusTraversable(false);
        Tooltip.install(software, new Tooltip(t("software")));
        software.setOnAction(event -> openSoftware());
        viaLabel.setVisible(false);
        viaLabel.setManaged(false);
        accessLabel.setVisible(false);
        accessLabel.setManaged(false);
        HBox header = new HBox(14, wordmark, targetLabel, viaLabel, accessLabel, spacer, software, rootSlot,
                disconnectButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("term-bar");
        terminalButton.getStyleClass().add("ghost-button");
        terminalButton.setOnAction(event -> toggleTerminal());
        // Lower case and nothing else. The current one is the lit block.
        serverTab.setText(t("server"));
        packagesTab.setText(t("packages"));
        filesButton.setText(t("files"));
        servicesButton.setText("services");
        networkButton.setText(t("network"));
        dockerButton.setText("docker");
        redisButton.setText("redis");
        logsButton.setText("logs");
        disconnectButton.setText(t("disconnect"));
        localShellButton.setText(t("local shell"));
        terminalButton.setText("shell");
        Region navGap = new Region();
        HBox.setHgrow(navGap, Priority.ALWAYS);
        HBox destinations = new HBox(20, tabs, filesButton, servicesButton, appsButton, tasksButton, usersButton,
                networkButton,
                dockerButton, redisButton, databasesButton, githubButton, kubernetesButton, machinesButton,
                keysButton, serversButton,
                navGap, terminalButton, localShellButton, logsButton);
        destinations.setAlignment(Pos.CENTER_LEFT);
        destinations.getStyleClass().add("home-nav");
        VBox top = new VBox(header, destinations, problemLabel);
        return top;
    }

    /**
     * The machine read out the way fastfetch reads one out: who and where on the first line, a rule, then
     * one fact per line with every value on the same column.
     */
    private Node buildMachine() {
        titleLabel.getStyleClass().setAll("label", "fetch-host");
        titleLabel.setMinHeight(Region.USE_PREF_SIZE);
        GridPane facts = new GridPane();
        facts.setHgap(18);
        facts.setVgap(4);
        String[] names = {"os", t("kernel"), "cpu", t("memory"), t("uptime"), t("processes"), t("load"), t("net")};
        Label[] values = {osValue, kernelValue, cpuFact, memoryFact, uptimeValue, processesValue, loadValue,
                transferValue};
        int half = (names.length + 1) / 2;
        for (int i = 0; i < names.length; i++) {
            // Two columns of four, so the tile stays short and the dials keep the height.
            int column = (i / half) * 2;
            facts.add(label(names[i], "fetch-key"), column, i % half);
            values[i].getStyleClass().setAll("label", "fetch-value");
            values[i].setMinWidth(0);
            facts.add(values[i], column + 1, i % half);
        }
        for (int i = 0; i < 4; i++) {
            javafx.scene.layout.ColumnConstraints column = new javafx.scene.layout.ColumnConstraints();
            if (i % 2 == 0) {
                column.setMinWidth(i == 0 ? 76 : 96);
            } else {
                column.setHgrow(Priority.ALWAYS);
                column.setPercentWidth(i == 1 ? 46 : -1);
            }
            facts.getColumnConstraints().add(column);
        }
        logTrouble.setWrapText(true);
        logTrouble.setVisible(false);
        logTrouble.setManaged(false);
        HBox who = new HBox(16, titleLabel, badges);
        who.setAlignment(Pos.CENTER_LEFT);
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox inside = new VBox(9, who, rule, logTrouble, facts);
        inside.getStyleClass().add("home-machine");
        return inside;
    }

    private Region buildJournal() {
        logOk.setGraphic(new Circle(3, LIVE));
        logFailed.setGraphic(new Circle(3, ALERT));
        logNotRun.setGraphic(new Circle(3, AMBER));
        HBox counts = new HBox(14, logOk, logFailed, logNotRun);
        counts.setAlignment(Pos.CENTER_LEFT);
        counts.setMinHeight(Region.USE_PREF_SIZE);
        logBox.setMinHeight(Region.USE_PREF_SIZE);
        ScrollPane history = scroll(logBox);
        history.setMinSize(0, 0);
        VBox.setVgrow(history, Priority.ALWAYS);
        Button all = new Button(t("open the full log →"));
        all.getStyleClass().add("ghost-button");
        all.setOnAction(event -> openLogs());
        all.setMinHeight(Region.USE_PREF_SIZE);
        VBox content = new VBox(12, counts, history, all);
        content.setMinHeight(0);
        com.kubo.ui.Tile box = new com.kubo.ui.Tile("log", content).accent("tile-green");
        box.setMinHeight(0);
        box.setMinWidth(310);
        box.setMaxWidth(380);
        box.prefWidthProperty().bind(widthProperty().multiply(0.29));
        logBox.getChildren().add(label(t("waiting for commands…"), "home-muted"));
        return box;
    }

    private HBox buildStatus() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        connectionState.getStyleClass().setAll("label", "status-mode", "status-mode-live");
        sampleTime.getStyleClass().setAll("label", "status-message");
        latencyLabel.getStyleClass().setAll("label", "status-fact");
        HBox status = new HBox(14, connectionState, sampleTime, spacer, latencyLabel,
                label(t("poll {0}s", ServerMonitor.METRICS_INTERVAL.toSeconds()), "status-fact"));
        status.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("status-line");
        return status;
    }

    private void toggleTerminal() {
        if (console == null) return;
        terminalVisible = !terminalVisible;
        if (terminalVisible) {
            showPackages(false);
        }
        terminalButton.setText(terminalVisible ? t("close shell") : "shell");
        serverBody.setRight(terminalVisible ? null : journal);
        if (terminalVisible) {
            console.setCollapsed(false);
            console.showShell();
            // A split, the way a terminal splits: the shell gets a frame of its own under the others and
            // the dials above it fold down to the dial alone. It used to slide up from the bottom edge of
            // the window in a different style and cut the tiles above it off at the knees.
            if (shellTile == null) {
                shellTile = new com.kubo.ui.Tile("shell", console).accent("tile-green");
                BorderPane.setMargin(shellTile, new Insets(20, 0, 0, 0));
            }
            console.setBare(true);
            // The shell is what somebody opened this for, so it gets the room: the tiles above keep what
            // they need and everything else is the terminal.
            serverBody.setCenter(shellTile);
            serverBody.setTop(machineArea);
        } else {
            serverBody.setTop(null);
            serverBody.setCenter(machineArea);
        }
    }

    private VBox pane(String name, Node content) {
        Label tab = label(name, "pane-tab");
        Region rule = new Region();
        rule.getStyleClass().add("terminal-rule");
        rule.setMaxHeight(1);
        HBox.setHgrow(rule, Priority.ALWAYS);
        HBox top = new HBox(12, tab, rule);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("pane-top");
        VBox body = new VBox(content);
        body.setMinHeight(0);
        body.getStyleClass().add("pane-body");
        VBox.setVgrow(content, Priority.ALWAYS);
        VBox box = new VBox(top, body);
        VBox.setVgrow(body, Priority.ALWAYS);
        box.getStyleClass().add("pane");
        return box;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return pane;
    }

    private static Label badge(String text, String styleClass) {
        Label badge = label(text, "badge");
        if (!styleClass.equals("badge")) {
            badge.getStyleClass().add(styleClass);
        }
        return badge;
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
