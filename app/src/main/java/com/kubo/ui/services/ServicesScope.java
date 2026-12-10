package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.files.FileBrowser;
import com.kubo.i18n.Words;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.model.services.Action;
import com.kubo.model.services.BootState;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.services.Lifeline;
import com.kubo.model.services.Move;
import com.kubo.model.services.Removal;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Signal;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Surroundings;
import com.kubo.model.services.UnitDraft;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.services.ServiceCommands;
import com.kubo.services.ServiceControl;
import com.kubo.services.ServiceReader;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.RootButton;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import javafx.animation.KeyFrame;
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
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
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
import javafx.util.Duration;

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
 * What systemd keeps running: the board of every service in the middle, the chosen one on the right with what
 * can be done to it, and under it what it last wrote.
 *
 * <p>Reading needs nothing special. Changing needs root, and whatever takes something away makes the user
 * type the service name back first. The two that would cut this very connection are refused rather than
 * confirmed; see {@link Lifeline}.
 *
 * <p>Whatever the screen says about a service, it also lets the reader change, on the same line: a service
 * that does not start at boot has the switch beside it, one that is stopped has its start.
 */
public final class ServicesScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "SERVICES";

    private static final System.Logger LOG = System.getLogger(ServicesScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int JOURNAL_LINES = 200;

    private final ServiceReader reader;
    private final ServiceControl control;
    /** Only for walking the server's folders from the new-service card. */
    private final FileBrowser browser;
    private final RootSession root;
    private final SshConnection connection;
    private final CommandService commands;
    private final ServerConsole console;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-services");
        thread.setDaemon(true);
        return thread;
    });
    /** The state of the machine drifts slowly: a reading every half minute, held back while behind. */
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION)) {
            refresh();
        }
    }));
    /** The journal, read again every few seconds while it is followed. */
    private final Timeline followPoll = new Timeline(new KeyFrame(Duration.seconds(4), event -> {
        if (this.following && !this.showingFile && com.kubo.command.Attention.holds(ATTENTION)) {
            readJournal();
        }
    }));

    private final ServicesBoard board = new ServicesBoard();
    /** The first reading, as the journal of what systemd is being asked, over the board it fills. */
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(ServicesScope::words);
    private Runnable stopJournal = () -> { };
    private Tile consoleTile;

    private final Label who = new Label();
    private final Label tally = new Label();
    private final TextField find = new TextField();
    private final Button logButton = action(t("commands"), event -> toggleConsole(false));
    private final Button shellButton = action(t("shell"), event -> toggleConsole(true));
    private final Label statusMode = new Label(t("services"));
    private final Label statusMessage = new Label("");
    private final Label bootLabel = new Label("");
    private final Label readLabel = new Label("");

    private final VBox facts = new VBox(6);
    private final ServiceLife life = new ServiceLife();
    private final FlowPane actions = new FlowPane(16, 8);
    private final Pulse working = new Pulse();
    private final Label status = new Label();
    private Tile serviceTile;
    private Tile linesTile;

    private final LogList journalList = new LogList(count -> copied(count));
    private final VBox fileLines = new VBox(1);
    private ScrollPane fileScroll;
    private final HBox closedBar = new HBox(10);
    private final Label emptyLines = muted("");
    private final StackPane lines = new StackPane();
    private final Pulse linesPulse = new Pulse();
    private final Button journalTab = action(t("journal"), event -> showFile(false));
    private final Button fileTab = action(t("unit file"), event -> showFile(true));
    private final Button troubleButton = action(t("errors"), event -> toggleTrouble());
    private final Button followButton = action(t("follow"), event -> toggleFollow());
    private final Button largeButton = action(t("enlarge"), event -> enlarge());
    private LogCard large;
    private boolean onlyTrouble;
    private boolean showingFile;
    /** The journal as it was last read, and whether part of it was closed to this account. */
    private List<JournalEntry> journalEntries = List.of();
    private boolean journalClosed;
    /** False until the chosen service's journal answered: not read is not empty. */
    private boolean journalRead;
    private int wantedLines = JOURNAL_LINES;
    private boolean following;
    private boolean linesReading;
    /** Set once the user asked for the journal to be read as root, which it then is for the session. */
    private boolean journalAsRoot;

    private ServicesReport reading = ServicesReport.EMPTY;
    /** What systemd said about the chosen service, and which service that was. */
    private Map<String, String> detail = Map.of();
    private String detailFor;
    private boolean detailReading;
    /** The settings Kubo gave the chosen service, or empty when it has none. */
    private String dropIn = "";
    private String unitFile;
    private String whoText = "you@server";
    /** A service to pick as soon as a reading has it: the one just created. */
    private String pickWhenRead;
    private boolean everRead;
    /** Only for the previews. */
    private boolean forcedForPreview;
    private boolean refreshing;
    private boolean closed;
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public ServicesScope(ServiceReader reader, ServiceControl control, SshConnection connection,
                         CommandService commands, RootSession root) {
        this.reader = reader;
        this.control = control;
        this.root = root;
        this.connection = connection;
        this.commands = commands;
        this.browser = connection == null ? null : new FileBrowser(connection, commands);
        if (this.browser != null) {
            // The same root session as everything else on this screen, so making a folder under /opt works
            // here exactly as it does on the file screen.
            this.browser.setRootSession(root);
        }
        this.console = new ServerConsole(connection, commands, root, "SERVICES",
                CommandService.Origin.SERVICES, java.util.Set.of());
        getStyleClass().add("scope-view");
        if (connection != null) {
            whoText = connection.target().username() + "@" + connection.target().host();
        }

        // The menu goes away on any press, scroll or Escape in the screen, and when the window loses focus.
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

        board.setOnSelect(unit -> chose());
        board.setOnOpen(unit -> {
            showFile(false);
            enlarge();
        });
        board.setOnMenu(this::showMenu);
        board.setEmpty(t("reading"), "");
        stopJournal = journal.follow(commands, CommandService.Origin.SERVICES);

        BorderPane layout = new BorderPane(buildBody());
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        followPoll.setCycleCount(Timeline.INDEFINITE);
        paintTabs();
        drawHeader();
        drawStatus();
        drawChosen();
    }

    public void start() {
        journal.start(t("reading"), whoText);
        // Root on or off: the journal said "needs root" and the actions were held back; both are read again.
        com.kubo.ui.RootWatch.attach(this, () -> {
            journalAsRoot = false;
            drawChosen();
            readLines();
            refresh();
        });
        refresh();
        poll.play();
        followPoll.play();
    }

    /** The window is in front again: read now rather than at the next tick. */
    public void resume() {
        refresh();
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        followPoll.stop();
        stopJournal.run();
        hideMenu();
        console.shutdown();
        worker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label wordmark = RootButton.wordmark();
        Label window = new Label(t("services"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(t("systemd on {0}", whoText));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        RootButton rootButton = new RootButton(root, verification(), this::showOverlay, this::hideOverlay);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");

        Button reread = action(t("re-read"), event -> refresh());
        Button create = action(t("new service"), event -> openBuilder());
        Button apps = action(t("apps"), event -> showApps());
        Button tasks = action(t("tasks"), event -> showTasks());
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find a service"));
        find.textProperty().addListener((observable, before, now) -> board.setFilter(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                board.requestFocus();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                board.requestFocus();
            }
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, reread, create, apps, tasks, logButton, shellButton, gap, find, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private Node buildBody() {
        StackPane boardStack = new StackPane(board, journal);
        boardStack.setMinSize(0, 0);
        Tile boardTile = new Tile(t("services"), boardStack).accent("tile-cyan");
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
        // Short windows scroll the service rather than push the journal off the screen.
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
        serviceTile = new Tile(t("service"), columnScroll).accent("tile-violet");
        serviceTile.setMinHeight(120);
        // Another service is another height.
        column.heightProperty().addListener((observable, before, now) -> columnScroll.requestLayout());

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tabs = new HBox(16, journalTab, fileTab, gap, troubleButton, followButton, largeButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        fileScroll = scroll(fileLines);
        closedBar.setAlignment(Pos.CENTER_LEFT);
        hide(closedBar);
        lines.getChildren().setAll(journalList, fileScroll, emptyLines);
        StackPane.setAlignment(emptyLines, Pos.TOP_LEFT);
        lines.setMinHeight(0);
        VBox.setVgrow(lines, Priority.ALWAYS);
        linesPulse.setRunning(false);
        hide(linesPulse);
        VBox linesBox = new VBox(8, tabs, closedBar, linesPulse, lines);
        linesBox.setMinHeight(0);
        linesTile = new Tile(t("journal"), linesBox).accent("tile-green");
        linesTile.setMinHeight(0);
        linesTile.setPrefHeight(120);
        VBox.setVgrow(linesTile, Priority.ALWAYS);

        // The service takes what it needs, the journal everything else, and never less than half a dozen lines.
        VBox right = new VBox(18, serviceTile, linesTile) {
            @Override
            protected void layoutChildren() {
                double room = getHeight() - getSpacing();
                double keep = linesTile.isManaged() ? Math.max(150, room * 0.36) : 0;
                double most = Math.max(120, linesTile.isManaged() ? room - keep : getHeight());
                double wanted = Math.min(most, serviceTile.prefHeight(getWidth()));
                serviceTile.setMinHeight(wanted);
                serviceTile.setMaxHeight(wanted);
                super.layoutChildren();
            }
        };
        right.setMinHeight(0);
        right.setMinWidth(420);
        right.setPrefWidth(540);
        right.setMaxWidth(600);

        HBox frames = new HBox(18, boardTile, right);
        frames.setMinHeight(0);
        VBox.setVgrow(frames, Priority.ALWAYS);
        frames.widthProperty().addListener((observable, before, now) ->
                right.setPrefWidth(Math.max(420, Math.min(600, now.doubleValue() * 0.42))));

        // The log and the shell: there when asked for, not before, in the place the journal had.
        console.setFramed();
        consoleTile = new Tile(t("commands"), console).accent("tile-green");
        consoleTile.setMinHeight(0);
        hide(consoleTile);

        VBox body = new VBox(18, frames, consoleTile) {
            @Override
            protected void layoutChildren() {
                double tall = Math.max(190, Math.min(340, getHeight() * 0.46));
                consoleTile.setMinHeight(tall);
                consoleTile.setPrefHeight(tall);
                consoleTile.setMaxHeight(tall);
                super.layoutChildren();
            }
        };
        body.setMinHeight(0);
        body.getStyleClass().add("tiles");
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        bootLabel.getStyleClass().add("status-fact");
        readLabel.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, bootLabel, readLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
    }

    /** Shows the log, or the shell, under the tiles; the same button again puts it away. */
    private void toggleConsole(boolean shell) {
        boolean shown = consoleTile.isVisible();
        if (shown && console.showingShell() == shell) {
            hide(consoleTile);
            show(linesTile);
        } else {
            if (shell) {
                console.showShell();
            } else {
                console.showLogs();
            }
            show(consoleTile);
            hide(linesTile);
            consoleTile.setTitle(shell ? t("shell") : t("commands"));
        }
        Parts.lit(logButton, consoleTile.isVisible() && !console.showingShell());
        Parts.lit(shellButton, consoleTile.isVisible() && console.showingShell());
    }

    // Reading

    private void refresh() {
        if (reader == null || refreshing || closed || worker.isShutdown()) {
            return;
        }
        refreshing = true;
        worker.execute(() -> {
            ServicesReport read;
            try {
                read = reader.read();
            } catch (RuntimeException e) {
                // A screen stuck on "reading" tells the user nothing.
                LOG.log(System.Logger.Level.ERROR, "Reading the services failed", e);
                String trouble = reason(e);
                Platform.runLater(() -> {
                    refreshing = false;
                    if (!everRead) {
                        journal.finish(Words.context("journal", "read"), trouble);
                    }
                    board.setEmpty(t("systemd could not be read"), trouble);
                    say(false, trouble);
                });
                return;
            }
            Platform.runLater(() -> {
                refreshing = false;
                if (!closed) {
                    apply(read);
                }
            });
            // The links are a second, longer reading. Nothing waits for it: the board is already up.
            try {
                Surroundings around = reader.surroundings(read.units());
                Platform.runLater(() -> setSurroundings(around));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading what depends on what failed", e);
            }
        });
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(ServicesReport read) {
        reading = read;
        if (!everRead) {
            everRead = true;
            journal.finish(Words.context("journal", "read"), null);
        }
        board.show(read);
        if (pickWhenRead != null && board.unit(pickWhenRead) != null) {
            board.choose(pickWhenRead);
            pickWhenRead = null;
        }
        if (read.absent()) {
            board.setEmpty(t("no systemd"), "");
        } else if (read.units().isEmpty()) {
            board.setEmpty(t("no service"), read.unreadable().isEmpty() ? "" : t(read.unreadable().get(0)));
        }
        drawHeader();
        drawStatus();
        ServiceUnit unit = board.chosenUnit();
        if (unit != null && !unit.name().equals(detailFor)) {
            chose();
        } else {
            drawChosen();
        }
    }

    void setSurroundings(Surroundings around) {
        board.setSurroundings(around);
    }

    private void drawHeader() {
        if (!everRead) {
            tally.setText("");
            return;
        }
        List<String> parts = new ArrayList<>();
        int total = reading.units().size();
        parts.add(total == 1 ? t("1 service") : t("{0} services", total));
        int failed = reading.count(Standing.FAILED);
        if (failed > 0) {
            parts.add(failed == 1 ? t("1 failed") : t("{0} failed", failed));
        }
        int wrong = reading.count(Standing.WILL_NOT_RETURN) + reading.count(Standing.NOT_RUNNING);
        if (wrong > 0) {
            parts.add(t("{0} to look at", wrong));
        }
        tally.setText(String.join("  ·  ", parts));
    }

    private void drawStatus() {
        int failed = reading.count(Standing.FAILED);
        int leaving = reading.count(Standing.WILL_NOT_RETURN);
        int stopped = reading.count(Standing.NOT_RUNNING);
        String mode;
        String style = "status-mode-busy";
        String message;
        if (!everRead) {
            mode = t("reading");
            message = "systemd";
        } else if (reading.absent()) {
            mode = t("note");
            message = t("no systemd");
        } else if (failed > 0) {
            mode = Words.context("service", "failed");
            style = "status-mode-error";
            message = failed == 1 ? t("1 service failed") : t("{0} services failed", failed);
        } else if (leaving > 0) {
            mode = Words.context("status", "reboot");
            message = leaving == 1 ? t("1 service lost at reboot") : t("{0} services lost at reboot", leaving);
        } else if (stopped > 0) {
            mode = Words.context("service", "stopped");
            message = stopped == 1 ? t("1 service should be up") : t("{0} services should be up", stopped);
        } else if (!reading.unreadable().isEmpty()) {
            mode = t("note");
            message = t(reading.unreadable().get(0));
        } else {
            mode = t("services");
            style = "status-mode-ok";
            message = "";
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", style);
        statusMessage.setText(message);
        bootLabel.setText(reading.boot() == null ? "" : t("last boot {0}", ServicesBoard.shortTime(reading.boot())));
        readLabel.setText(everRead ? t("read at {0}", LocalTime.now().format(CLOCK)) : "");
    }

    // The chosen service

    /** A new pick on the board: the right side follows it. */
    private void chose() {
        ServiceUnit unit = board.chosenUnit();
        if (unit == null) {
            drawChosen();
            return;
        }
        if (!unit.name().equals(detailFor)) {
            detailFor = unit.name();
            detail = Map.of();
            dropIn = "";
            unitFile = null;
            journalEntries = List.of();
            journalClosed = false;
            journalRead = false;
            wantedLines = JOURNAL_LINES;
            onlyTrouble = false;
            journalList.setOnlyTrouble(false);
            journalList.show(unit.shortName(), List.of());
            hide(closedBar);
            hide(emptyLines);
            fileLines.getChildren().clear();
            paintTabs();
            hide(status);
            readDetail(unit.name());
            readLines();
        }
        drawChosen();
    }

    private void readDetail(String name) {
        if (reader == null || worker.isShutdown()) {
            return;
        }
        detailReading = true;
        worker.execute(() -> {
            Map<String, String> properties;
            String settings;
            try {
                properties = reader.detail(name);
                settings = reader.settings(name);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading one unit failed", e);
                String trouble = reason(e);
                Platform.runLater(() -> {
                    if (name.equals(detailFor)) {
                        detailReading = false;
                        drawChosen();
                        say(false, t("{0} could not be read: {1}", name, trouble));
                    }
                });
                return;
            }
            Platform.runLater(() -> {
                if (name.equals(detailFor)) {
                    detailReading = false;
                    detail = properties;
                    dropIn = settings == null ? "" : settings;
                    drawChosen();
                }
            });
        });
    }

    private boolean canAct() {
        return forcedForPreview || (control != null && control.available());
    }

    private void drawChosen() {
        facts.getChildren().clear();
        actions.getChildren().clear();
        ServiceUnit unit = board.chosenUnit();
        boolean none = unit == null;
        Parts.show(actions, !none);
        Parts.show(life, !none);
        followButton.setDisable(none);
        largeButton.setDisable(none);
        if (none) {
            serviceTile.setTag("");
            if (!everRead) {
                facts.getChildren().add(muted(t("reading")));
            }
            return;
        }
        boolean known = unit.name().equals(detailFor) && !detail.isEmpty();
        boolean act = canAct();
        serviceTile.setTag(board.facts(unit.name()).written(unit.name()) ? t("made here") : "");
        facts.getChildren().add(head(unit));
        String under = unit.description();
        String since = since(detail.get("ActiveEnterTimestamp"));
        if (known && unit.active() && since != null) {
            String cost = unit.startup() == null || unit.startup().isZero() ? ""
                    : "  ·  " + t("up in {0}", ServicesBoard.shortTime(unit.startup()));
            under = t("since {0}", since) + cost + (under.isEmpty() ? "" : "  ·  " + under);
        }
        if (Lifeline.carriesTheConnection(unit.name())) {
            under = t("carries this connection") + (under.isEmpty() ? "" : "  ·  " + under);
        }
        if (!under.isEmpty()) {
            Label line = muted(under);
            line.setWrapText(false);
            line.setMinHeight(Region.USE_PREF_SIZE);
            facts.getChildren().add(line);
        }
        String says = known ? detail.getOrDefault("StatusText", "") : "";
        if (!says.isBlank()) {
            Label line = muted(says);
            line.setWrapText(false);
            facts.getChildren().add(line);
        }
        if (detailReading && unit.name().equals(detailFor) && !known) {
            Pulse pulse = new Pulse();
            pulse.setText(t("reading"));
            pulse.setRunning(true);
            facts.getChildren().add(pulse);
        }
        boolean ours = act && unit.boot() != BootState.MASKED;
        life.show(unit, known ? detail : Map.of(), Lifeline.refusal(Action.DISABLE, unit.name()) == null,
                ours ? lifeHands(unit) : null);
        drawActions(unit, act, known);
    }

    /** The service's square and name, and what it does now. */
    private static HBox head(ServiceUnit unit) {
        HBox head = Parts.head(ServicesBoard.nowColour(unit), unit.shortName(), ServicesBoard.nowWord(unit));
        head.setPadding(Insets.EMPTY);
        return head;
    }

    private ServiceLife.Hands lifeHands(ServiceUnit unit) {
        return new ServiceLife.Hands() {
            @Override
            public void boot(boolean on) {
                ask(on ? Action.ENABLE : Action.DISABLE, unit);
            }

            @Override
            public void restartPolicy() {
                showSettings(unit);
            }

            @Override
            public void limits() {
                showLimits(unit);
            }

            @Override
            public void signal(double[] at) {
                showSignals(unit, at);
            }

            @Override
            public ActionPreview.Scene bootScene(boolean on) {
                return scene(on ? Action.ENABLE : Action.DISABLE, unit);
            }
        };
    }

    private void drawActions(ServiceUnit unit, boolean act, boolean known) {
        if (!act) {
            if (control != null) {
                actions.getChildren().add(muted(t("needs root")));
            }
            return;
        }
        boolean masked = unit.boot() == BootState.MASKED;
        if ((!unit.active() || unit.failed()) && !masked) {
            Button start = previewed(action(t("start"), event -> ask(Action.START, unit)), Action.START, unit);
            start.getStyleClass().add(unit.standing() == Standing.NOT_RUNNING || unit.failed() ? "apps-warn"
                    : "apps-lit");
            actions.getChildren().add(start);
        }
        if (unit.active() && !unit.oneShot()) {
            actions.getChildren().add(previewed(action(t("restart"), event -> ask(Action.RESTART, unit)),
                    Action.RESTART, unit));
            if (Lifeline.refusal(Action.STOP, unit.name()) == null) {
                actions.getChildren().add(previewed(action(t("stop"), event -> ask(Action.STOP, unit)), Action.STOP,
                        unit));
            }
        }
        Button limits = action(t("limits"), event -> showLimits(unit));
        Button settings = action(t("settings"), event -> showSettings(unit));
        if (known && !dropIn.isBlank()) {
            settings.getStyleClass().add("apps-lit");
        }
        actions.getChildren().addAll(limits, settings);
        String file = detail.getOrDefault("FragmentPath", "");
        if (known && Removal.refusal(unit.name(), file) == null) {
            Button delete = action(t("delete"), event -> askRemoval(unit, file));
            ActionPreview.on(delete, () -> removal(unit));
            delete.getStyleClass().add("port-danger");
            actions.getChildren().add(delete);
        }
    }

    /** {@code Tue 2026-11-24 09:23:46 CET} as a person says it: 24 nov., 09:23. */
    static String since(String stamp) {
        if (stamp == null) {
            return null;
        }
        java.util.regex.Matcher parts = java.util.regex.Pattern
                .compile("(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2})").matcher(stamp);
        if (!parts.find()) {
            return null;
        }
        Locale locale = Words.french() ? Locale.FRENCH : Locale.ENGLISH;
        return java.time.LocalDate.parse(parts.group(1)).format(DateTimeFormatter.ofPattern("d MMM", locale)) + ", "
                + parts.group(2);
    }

    // The journal and the unit file

    private void showFile(boolean file) {
        showingFile = file;
        paintTabs();
        drawLines();
        readLines();
    }

    private void toggleFollow() {
        following = !following;
        paintTabs();
        if (following && !showingFile) {
            readJournal();
        }
    }

    private void toggleTrouble() {
        onlyTrouble = !onlyTrouble;
        journalList.setOnlyTrouble(onlyTrouble);
        paintTabs();
        drawLines();
    }

    private void paintTabs() {
        Parts.lit(journalTab, !showingFile);
        Parts.lit(fileTab, showingFile);
        Parts.lit(followButton, following);
        Parts.lit(troubleButton, onlyTrouble);
        followButton.setText(following ? t("following") : t("follow"));
        Parts.show(followButton, !showingFile);
        long troubles = journalList.troubles();
        troubleButton.setText(troubles == 0 ? t("errors") : t("errors {0}", troubles));
        Parts.show(troubleButton, !showingFile && (troubles > 0 || onlyTrouble));
        Parts.show(journalList, !showingFile);
        Parts.show(fileScroll, showingFile);
    }

    /** What is shown in place of lines, when there are none. */
    private void drawLines() {
        boolean empty = !showingFile && journalRead && journalList.getItems().isEmpty();
        emptyLines.setText(onlyTrouble && journalList.size() > 0 ? t("no error") : journalClosed ? ""
                : t("nothing written"));
        Parts.show(emptyLines, empty && board.chosenUnit() != null);
    }

    private void copied(int count) {
        say(true, count == 1 ? t("1 line copied") : t("{0} lines copied", count));
    }

    /** The journal over the whole screen. */
    private void enlarge() {
        ServiceUnit unit = board.chosenUnit();
        if (unit == null) {
            return;
        }
        if (showingFile) {
            showFile(false);
        }
        LogCard card = new LogCard(this, t("journal"), unit.shortName(), this::hideOverlay, new LogCard.Hands() {
            @Override
            public void follow(boolean on) {
                if (following != on) {
                    toggleFollow();
                }
            }

            @Override
            public void readAsRoot() {
                ServicesScope.this.readAsRoot();
            }

            @Override
            public void lines(int count) {
                wantedLines = count;
                readJournal();
            }
        });
        showOverlay(card);
        large = card;
        if (journalRead) {
            card.show(unit.shortName(), journalEntries, journalClosed, canAct(), following, wantedLines);
        } else {
            card.reading();
        }
    }

    private void readAsRoot() {
        withRoot(() -> {
            journalAsRoot = true;
            readJournal();
        }, null);
    }

    private void readLines() {
        if (showingFile) {
            readUnitFile();
        } else {
            readJournal();
        }
    }

    private void readJournal() {
        ServiceUnit unit = board.chosenUnit();
        if (unit == null || reader == null || linesReading || closed || worker.isShutdown()) {
            return;
        }
        boolean quiet = following && !journalEntries.isEmpty();
        if (!quiet) {
            linesPulse.setText(t("reading its journal"));
            linesPulse.setRunning(true);
            show(linesPulse);
            hide(emptyLines);
        }
        linesReading = true;
        String name = unit.name();
        int count = wantedLines;
        boolean asRoot = (journalAsRoot || (root != null && root.isElevated())) && canAct()
                && !control.needsPassword();
        worker.execute(() -> {
            String text;
            try {
                text = asRoot ? control.journal(name, count).output() : reader.journal(name, count);
            } catch (RuntimeException e) {
                text = "!" + reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                linesReading = false;
                linesPulse.setRunning(false);
                hide(linesPulse);
                ServiceUnit now = board.chosenUnit();
                if (now != null && now.name().equals(name)) {
                    fillJournal(now, read);
                    if (count != wantedLines) {
                        // Asked for more lines while these were on their way.
                        readJournal();
                    }
                } else if (now != null) {
                    readLines();
                }
            });
        });
    }

    private void readUnitFile() {
        ServiceUnit unit = board.chosenUnit();
        if (unit == null || reader == null || closed || worker.isShutdown()) {
            return;
        }
        if (unitFile != null && unit.name().equals(detailFor)) {
            fillFile(unitFile);
            return;
        }
        linesPulse.setText(t("reading its unit file"));
        linesPulse.setRunning(true);
        show(linesPulse);
        String name = unit.name();
        worker.execute(() -> {
            String text;
            try {
                text = reader.unitFile(name);
            } catch (RuntimeException e) {
                text = "!" + reason(e);
            }
            String read = text;
            Platform.runLater(() -> {
                linesPulse.setRunning(false);
                hide(linesPulse);
                if (name.equals(detailFor) && !read.startsWith("!")) {
                    unitFile = read;
                }
                ServiceUnit now = board.chosenUnit();
                if (now != null && now.name().equals(name) && showingFile) {
                    fillFile(read);
                }
            });
        });
    }

    /** Only for the previews: what was read, without a server. */
    void linesForPreview(String text, boolean file) {
        showingFile = file;
        ServiceUnit unit = board.chosenUnit();
        if (file) {
            fillFile(text);
        } else if (unit != null) {
            fillJournal(unit, text);
        }
        paintTabs();
    }

    /** Only for the previews: the journal over the screen. */
    void enlargeForPreview() {
        enlarge();
    }

    /** Only for the previews: the log or the shell out. */
    void consoleForPreview(boolean shell, List<CommandService.Logged> sent) {
        if (sent != null) {
            console.showForPreview(sent);
        }
        toggleConsole(shell);
    }

    /**
     * The journal, the newest line at the bottom where a terminal puts it.
     *
     * <p>journalctl run by an account outside the adm and systemd-journal groups shows only that account's own
     * lines: the screen says so, and offers to read it as root.
     */
    private void fillJournal(ServiceUnit unit, String text) {
        journalRead = true;
        if (text.startsWith("!")) {
            journalEntries = List.of();
            journalClosed = false;
            journalList.show(unit.shortName(), List.of());
            say(false, text.substring(1));
        } else {
            JournalEntry.Read read = JournalEntry.read(text);
            journalEntries = read.entries();
            journalClosed = read.closed();
            journalList.show(unit.shortName(), journalEntries);
        }
        closedBar.getChildren().clear();
        Parts.show(closedBar, journalClosed);
        if (journalClosed) {
            Label words = new Label(canAct() ? t("needs root") : t("needs root or the adm group"));
            words.getStyleClass().add("fetch-note");
            closedBar.getChildren().add(words);
            if (canAct()) {
                Button read = action(t("read as root"), event -> readAsRoot());
                read.getStyleClass().addAll("apps-warn", "apps-inline");
                closedBar.getChildren().add(read);
            }
        }
        paintTabs();
        drawLines();
        if (large != null) {
            large.show(unit.shortName(), journalEntries, journalClosed, canAct(), following, wantedLines);
        }
    }

    /** The unit file from the top: comments quiet, the section names marked. */
    private void fillFile(String text) {
        fileLines.getChildren().clear();
        if (text.startsWith("!")) {
            fileLines.getChildren().add(line(text.substring(1), "journal-error"));
            return;
        }
        if (text.isBlank()) {
            fileLines.getChildren().add(muted(t("no file")));
            return;
        }
        for (String row : text.strip().split("\\R", -1)) {
            String trimmed = row.strip();
            fileLines.getChildren().add(line(row.isEmpty() ? " " : row, trimmed.startsWith("#")
                    || trimmed.startsWith(";") ? "journal-detail" : trimmed.startsWith("[") ? "fetch-key"
                    : "journal-command"));
        }
        Platform.runLater(() -> fileScroll.setVvalue(0));
    }

    private static Label line(String text, String style) {
        Label row = new Label(text);
        row.getStyleClass().add(style);
        row.setMinWidth(0);
        row.setWrapText(true);
        row.setMinHeight(Region.USE_PREF_SIZE);
        return row;
    }

    // Cards

    private void showLimits(ServiceUnit unit) {
        LimitCard card = new LimitCard(unit.shortName(), detail.getOrDefault("MemoryCurrent", ""),
                detail.getOrDefault("MemoryMax", ""), pretty("CPUQuotaPerSecUSec", detail.get("CPUQuotaPerSecUSec")),
                (resource, value, done) -> send(done, () -> control.setLimit(resource, value, unit.name()),
                        t("limiting {0}", unit.shortName())), this::hideOverlay);
        showOverlay(card);
    }

    private void showSettings(ServiceUnit unit) {
        showOverlay(new SettingsCard(unit.shortName(), ServiceCommands.dropInFile(unit.name()), dropIn,
                detail.getOrDefault("Restart", ""), detail.getOrDefault("RestartUSec", ""),
                unit, new SettingsCard.Hands() {
                    @Override
                    public void save(String content, Consumer<String> done) {
                        send(done, () -> {
                            CommandEntry written = control.saveOverride(unit.name(), content);
                            // No point telling systemd to re-read a file that was never written.
                            return written.success() ? control.reloadUnits() : written;
                        }, t("saving"));
                    }

                    @Override
                    public void remove(Consumer<String> done) {
                        send(done, () -> {
                            CommandEntry gone = control.removeOverride(unit.name());
                            return gone.success() ? control.reloadUnits() : gone;
                        }, t("removing"));
                    }
                }, this::hideOverlay));
    }

    /** The signals, as a menu. The ones that end the service ask first. */
    private void showSignals(ServiceUnit unit, double[] at) {
        hideMenu();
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
        styledMenu(items).show(this, at[0], at[1]);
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
            send(trouble -> say(trouble == null, trouble == null ? sent : trouble),
                    () -> control.signal(signal, false, unit.name()), sending);
            return;
        }
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("send {0} to {1}?", name, unit.shortName()), "", null,
                t("send {0}", name), true, done -> send(trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                        say(true, sent);
                    }
                }, () -> control.signal(signal, signal == Signal.KILL, unit.name()), sending), this::hideOverlay);
        card.picture(ActionPreview.picture(ActionPreview.Scene.of(signal == Signal.KILL ? ActionPreview.Verb.FORCE_OFF
                : ActionPreview.Verb.STOP, unit.shortName(), ServicesBoard.sign(unit)).running(unit.running())));
        showOverlay(card);
    }

    // The menu

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private ContextMenu styledMenu(List<MenuItem> items) {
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
        return shown;
    }

    /**
     * What can be done with the service that was right clicked: the verbs, where to read it, and the moves.
     *
     * <p>A standing is not a place a service is put: it is what its two answers add up to. So "make it
     * running" is a short sequence of ordinary verbs, and only the moves that would really land where they
     * say are offered.
     */
    private void showMenu(ServiceUnit unit, double[] at) {
        hideMenu();
        List<MenuItem> items = new ArrayList<>();
        boolean act = canAct();
        if (act) {
            if (unit.active() && !unit.oneShot()) {
                items.add(item(t("restart"), () -> ask(Action.RESTART, unit)));
            }
            if ((!unit.active() || unit.failed()) && unit.boot() != BootState.MASKED) {
                items.add(item(t("start"), () -> ask(Action.START, unit)));
            } else if (!unit.oneShot() && Lifeline.refusal(Action.STOP, unit.name()) == null) {
                items.add(item(t("stop"), () -> ask(Action.STOP, unit)));
            }
            if (unit.boot() == BootState.DISABLED) {
                items.add(item(t("turn on at boot"), () -> ask(Action.ENABLE, unit)));
            } else if (unit.boot() == BootState.ENABLED && Lifeline.refusal(Action.DISABLE, unit.name()) == null) {
                items.add(item(t("turn off at boot"), () -> ask(Action.DISABLE, unit)));
            }
            if (!items.isEmpty()) {
                items.add(new SeparatorMenuItem());
            }
        }
        items.add(item(t("journal"), () -> {
            showFile(false);
            enlarge();
        }));
        items.add(item(t("unit file"), () -> showFile(true)));
        if (act) {
            items.add(item(t("limits"), () -> showLimits(unit)));
            items.add(item(t("settings"), () -> showSettings(unit)));
            List<Standing> targets = Move.targets(unit);
            if (!targets.isEmpty()) {
                items.add(new SeparatorMenuItem());
                for (Standing target : targets) {
                    MenuItem entry = item(moveWords(target), () -> askMove(target, unit));
                    // The moves that take something away are marked as such, the way they are everywhere else.
                    if (Move.stepsTo(target, unit).stream().anyMatch(Action::takesAway)) {
                        entry.getStyleClass().add("redis-menu-danger");
                    }
                    items.add(entry);
                }
            }
            items.add(new SeparatorMenuItem());
            // Whether it may go at all depends on where its file is, which is one read away.
            MenuItem delete = item(t("delete {0}", unit.shortName()), () -> findThenRemove(unit));
            delete.getStyleClass().add("redis-menu-danger");
            items.add(delete);
        }
        styledMenu(items).show(this, at[0], at[1]);
    }

    /** A move in words: what it does now and at boot once it is done. */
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

    /**
     * Anything that takes something away makes the user type the service name back first. Anything that only
     * adds, starting and enabling, runs on the click, because the button beside it undoes it.
     */
    private void ask(Action action, ServiceUnit unit) {
        String refusal = Lifeline.refusal(action, unit.name());
        if (refusal != null) {
            // The guard is in the service layer as well; this is the one the user reads.
            showOverlay(ConfirmCard.refusal(verb(action) + " " + unit.shortName(), refusal, this::hideOverlay));
            return;
        }
        if (!action.takesAway()) {
            act(action, unit, null);
            return;
        }
        String expected = unit.shortName();
        String question = switch (action) {
            case STOP -> t("stop {0}?", expected);
            case RESTART -> t("restart {0}?", expected);
            default -> t("turn off {0} at boot?", expected);
        };
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, question, reach(action, unit), expected, verb(action),
                true, done -> act(action, unit, done), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(action, unit)));
        showOverlay(card);
    }

    /** A button that plays what its action does to the unit while the pointer rests on it. */
    private static Button previewed(Button button, Action action, ServiceUnit unit) {
        ActionPreview.on(button, () -> scene(action, unit));
        return button;
    }

    private static ActionPreview.Scene scene(Action action, ServiceUnit unit) {
        ActionPreview.Verb verb = switch (action) {
            case START -> ActionPreview.Verb.START;
            case STOP -> ActionPreview.Verb.STOP;
            case RESTART -> ActionPreview.Verb.RESTART;
            case ENABLE -> ActionPreview.Verb.BOOT_ON;
            case DISABLE -> ActionPreview.Verb.BOOT_OFF;
        };
        return ActionPreview.Scene.of(verb, unit.shortName(), ServicesBoard.sign(unit))
                .running(unit.running());
    }

    /** Its file goes, and its settings with it; the program it ran stays where it is. */
    private static ActionPreview.Scene removal(ServiceUnit unit) {
        return ActionPreview.Scene.of(ActionPreview.Verb.REMOVE, unit.shortName(),
                ServicesBoard.sign(unit)).running(unit.running()).keeping(List.of(t("program")));
    }

    private static String verb(Action action) {
        return switch (action) {
            case START -> t("start");
            case STOP -> t("stop");
            case RESTART -> t("restart");
            case ENABLE -> t("turn on at boot");
            case DISABLE -> t("turn off at boot");
        };
    }

    private void act(Action action, ServiceUnit unit, Consumer<String> finished) {
        if (control == null) {
            return;
        }
        working(verb(action) + " " + unit.shortName());
        withRoot(() -> worker.execute(() -> {
            String trouble;
            try {
                CommandEntry result = control.run(action, unit.name());
                trouble = result.success() ? null : said(result);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Acting on a service failed", e);
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                resting();
                if (finished != null) {
                    finished.accept(outcome);
                }
                if (outcome == null) {
                    hideOverlay();
                    say(true, t("{0}: done", unit.shortName()));
                    refresh();
                    readDetail(unit.name());
                    readLines();
                } else if (finished == null) {
                    say(false, outcome);
                }
            });
        }), finished);
    }

    /**
     * Runs one thing on the server for a card, asking for the sudo password first if it is not held yet.
     * The card is told what came of it, and the board is read again when it worked.
     */
    private void send(Consumer<String> done, Supplier<CommandEntry> work, String saying) {
        if (!canAct()) {
            done.accept(t("needs root"));
            return;
        }
        working(saying);
        withRoot(() -> worker.execute(() -> {
            String trouble;
            try {
                CommandEntry result = work.get();
                trouble = result.success() ? null : said(result);
            } catch (IllegalArgumentException | IllegalStateException e) {
                // A value Kubo would not send, or an action it will not run: its own words, not systemd's.
                trouble = e.getMessage();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "A service change failed", e);
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                resting();
                done.accept(outcome);
                if (outcome == null) {
                    refresh();
                    if (detailFor != null) {
                        readDetail(detailFor);
                    }
                }
            });
        }), done);
    }

    /**
     * Asks before a move that takes something away, and refuses the ones that would cut this very connection:
     * each step of the move is judged, not only the move as a whole.
     */
    private void askMove(Standing target, ServiceUnit unit) {
        List<Action> steps = Move.stepsTo(target, unit);
        for (Action step : steps) {
            String refusal = Lifeline.refusal(step, unit.name());
            if (refusal != null) {
                showOverlay(ConfirmCard.refusal(unit.shortName(), refusal, this::hideOverlay));
                return;
            }
        }
        if (steps.stream().noneMatch(Action::takesAway)) {
            walk(steps, unit, target, null);
            return;
        }
        String expected = unit.shortName();
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, expected + "  ·  " + moveWords(target),
                joined(describe(steps), reach(steps.get(0), unit)), expected, t("go"), true, done -> walk(steps, unit, target, done), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(steps.get(0), unit)));
        showOverlay(card);
    }

    /** The steps in words, so the card says what it is about to run rather than only where it lands. */
    private static String describe(List<Action> steps) {
        List<String> words = new ArrayList<>();
        for (Action step : steps) {
            words.add(verb(step));
        }
        return String.join(", ", words);
    }

    /**
     * Runs the steps of a move in order, stopping at the first one that fails. A move is not one command, so
     * it can fail half way; when it does, the screen says which step failed and reads again.
     */
    private void walk(List<Action> steps, ServiceUnit unit, Standing target, Consumer<String> finished) {
        working(unit.shortName() + "  ·  " + moveWords(target));
        withRoot(() -> worker.execute(() -> {
            String trouble = null;
            Action failedAt = null;
            for (Action step : steps) {
                try {
                    CommandEntry result = control.run(step, unit.name());
                    if (!result.success()) {
                        trouble = said(result);
                    }
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.ERROR, "A step of a move failed", e);
                    trouble = reason(e);
                }
                if (trouble != null) {
                    failedAt = step;
                    break;
                }
            }
            String outcome = trouble == null ? null : t("{0} failed: {1}", verb(failedAt), trouble);
            Platform.runLater(() -> {
                resting();
                if (finished != null) {
                    finished.accept(outcome);
                }
                if (outcome == null) {
                    hideOverlay();
                    say(true, t("{0}: done", unit.shortName()));
                    // The board moves now rather than in five round trips' time; the reading that follows
                    // either agrees or corrects it.
                    apply(with(reading, Move.after(steps, unit)));
                } else if (finished == null) {
                    say(false, outcome);
                }
                refresh();
            });
        }), finished);
    }

    /** The same reading with one service replaced, which is how a move is shown before it is confirmed. */
    private static ServicesReport with(ServicesReport report, ServiceUnit moved) {
        List<ServiceUnit> units = new ArrayList<>(report.units().size());
        for (ServiceUnit unit : report.units()) {
            units.add(unit.name().equals(moved.name()) ? moved : unit);
        }
        return new ServicesReport(units, report.boot(), report.userspace(), report.unreadable());
    }

    /** Reads where the unit file is, then asks. Only the menu needs this: the tile already knows the path. */
    private void findThenRemove(ServiceUnit unit) {
        if (reader == null) {
            return;
        }
        if (unit.name().equals(detailFor) && !detail.isEmpty()) {
            askRemoval(unit, detail.getOrDefault("FragmentPath", ""));
            return;
        }
        working(t("reading"));
        worker.execute(() -> {
            String filePath;
            try {
                filePath = reader.detail(unit.name()).getOrDefault("FragmentPath", "");
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading one unit failed", e);
                String trouble = reason(e);
                Platform.runLater(() -> {
                    resting();
                    say(false, trouble);
                });
                return;
            }
            String found = filePath;
            Platform.runLater(() -> {
                resting();
                askRemoval(unit, found);
            });
        });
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
        List<Action> steps = Removal.steps(unit);
        String expected = unit.shortName();
        ConfirmCard card = new ConfirmCard(t("delete {0}?", expected),
                joined((steps.isEmpty() ? "" : describe(steps) + ", ") + "rm " + filePath, reach(Action.STOP, unit)),
                expected, t("delete"), true, done -> erase(steps, unit, filePath, done), this::hideOverlay);
        card.picture(ActionPreview.picture(removal(unit)));
        showOverlay(card);
    }

    /**
     * Stops it, disables it, deletes its file, takes its settings with it and tells systemd. The order is the
     * point: anything failing before the file goes stops the whole thing, so a half-deleted service is not a
     * state this can end in.
     */
    private void erase(List<Action> steps, ServiceUnit unit, String filePath, Consumer<String> finished) {
        working(t("deleting {0}", unit.shortName()));
        withRoot(() -> worker.execute(() -> {
            String trouble = null;
            try {
                for (Action first : steps) {
                    CommandEntry result = control.run(first, unit.name());
                    if (!result.success()) {
                        trouble = t("{0} failed: {1}", verb(first), said(result));
                        break;
                    }
                }
                if (trouble == null) {
                    trouble = step(control.removeUnit(unit.name(), filePath), t("deleting {0}", filePath));
                }
                if (trouble == null) {
                    // A drop-in for a unit that is gone is a file nothing will ever read again.
                    trouble = step(control.removeOverride(unit.name()), t("removing its settings"));
                }
                if (trouble == null) {
                    trouble = step(control.reloadUnits(), "daemon-reload");
                }
                if (trouble == null) {
                    // Allowed to find nothing: it only clears a failed entry, and most units never failed.
                    control.resetFailed(unit.name());
                }
            } catch (IllegalStateException e) {
                trouble = e.getMessage();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Deleting a service failed", e);
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                resting();
                if (finished != null) {
                    finished.accept(outcome);
                }
                if (outcome == null) {
                    hideOverlay();
                    say(true, t("{0} deleted", unit.name()));
                    detailFor = null;
                    refresh();
                }
            });
        }), finished);
    }

    /** What else this may take with it, when the reading knows of something leaning on this service. */
    private String reach(Action action, ServiceUnit unit) {
        List<String> dependents = board.dependencies().neededByOf(unit.name());
        if (dependents.isEmpty() || action == Action.ENABLE || action == Action.DISABLE) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (String name : dependents) {
            names.add(name.endsWith(".service") ? name.substring(0, name.length() - ".service".length()) : name);
        }
        return t("needed by {0}", String.join(", ", names));
    }

    private static String joined(String first, String second) {
        return second.isEmpty() ? first : first + "  ·  " + second;
    }

    // A new service

    /** The card for making something on this server into a service. */
    private void openBuilder() {
        String account = connection == null ? null : connection.target().username();
        showOverlay(new NewServiceCard(account, browser == null ? null : this::pick, this::hideOverlay,
                this::write));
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

    /**
     * Writes a new service, tells systemd it is there, and does what was asked with it. Four commands, and the
     * screen says which one failed rather than a single word for the lot.
     */
    private void write(UnitDraft draft, String text, boolean startIt, Consumer<String> done) {
        if (!canAct()) {
            done.accept(t("needs root"));
            return;
        }
        String unit = draft.unitName();
        withRoot(() -> worker.execute(() -> {
            String trouble = null;
            try {
                if (reader != null && reader.exists(unit)) {
                    trouble = t("{0} is already there", unit);
                }
                if (trouble == null) {
                    // The text the screen showed, not a second generation of it.
                    trouble = step(control.createUnit(unit, text), t("writing {0}", unit));
                }
                if (trouble == null) {
                    trouble = step(control.reloadUnits(), "daemon-reload");
                }
                if (trouble == null && draft.atBoot()) {
                    trouble = step(control.run(Action.ENABLE, unit), t("turn on at boot"));
                }
                if (trouble == null && startIt) {
                    trouble = step(control.run(Action.START, unit), t("start"));
                }
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Creating a service failed", e);
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                done.accept(outcome);
                if (outcome == null) {
                    hideOverlay();
                    say(true, t("{0} created", unit));
                    find.clear();
                    pickWhenRead = unit;
                    refresh();
                }
            });
        }), done);
    }

    // Small pieces

    private void working(String what) {
        working.setText(what);
        working.setRunning(true);
        show(working);
        hide(status);
    }

    private void resting() {
        working.setRunning(false);
        hide(working);
    }

    private void say(boolean good, String text) {
        status.getStyleClass().setAll("label", good ? "card-success" : "card-problem");
        status.setText(text);
        show(status);
    }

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
                resting();
                if (cancelled != null) {
                    cancelled.accept(t("cancelled"));
                }
            }));
        } else {
            action.run();
        }
    }

    /** Checks a sudo password against this server, for the root button and the prompts. */
    private BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verification() {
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
            showOverlay(com.kubo.ui.apps.AppsMini.open(connection, commands, root, null, this::hideOverlay));
        }
    }

    /** The cron lines and timers as a card over the screen: a timer is a service that starts on a schedule. */
    private void showTasks() {
        if (connection != null) {
            showOverlay(com.kubo.ui.tasks.TasksMini.open(connection, commands, root, null, this::hideOverlay));
        }
    }

    private void showOverlay(Region card) {
        hideOverlay();
        hideMenu();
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

    /** One command of a sequence, named by what it was for so a failure says where it stopped. */
    private static String step(CommandEntry result, String what) {
        return result.success() ? null : t("{0} failed: {1}", what, said(result));
    }

    /** The first line systemctl gave, the error when there is one. */
    private static String said(CommandEntry result) {
        String text = result.error().isBlank() ? result.output() : result.error();
        return text == null || text.isBlank() ? Words.context("service", "failed")
                : text.strip().lines().findFirst().orElse(Words.context("service", "failed"));
    }

    private static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    /**
     * systemd's raw values, in the words a person uses: a byte count is a size, an unset property is left out
     * rather than shown as the largest number a computer can hold, and ExecStart is a whole structure of which
     * only the command line matters.
     */
    static String pretty(String key, String value) {
        if (value == null || value.isBlank() || value.equals("[not set]") || value.equals("18446744073709551615")) {
            return null;
        }
        if ((key.equals("MainPID") && value.equals("0")) || (key.equals("ActiveEnterTimestamp") && value.isBlank())) {
            return null;
        }
        return switch (key) {
            case "MemoryCurrent", "MemoryMax" -> size(value);
            case "CPUQuotaPerSecUSec" -> quota(value);
            case "ExecStart" -> commandLine(value);
            default -> value;
        };
    }

    /** systemd answers a quota as microseconds of processor per second. A person reads it as a percentage. */
    private static String quota(String value) {
        String trimmed = value.trim();
        if (trimmed.equals("infinity")) {
            return null;
        }
        try {
            long micros;
            if (trimmed.endsWith("ms")) {
                micros = Math.round(Double.parseDouble(trimmed.replace("ms", "").trim()) * 1000);
            } else if (trimmed.endsWith("us")) {
                micros = Long.parseLong(trimmed.replace("us", "").trim());
            } else if (trimmed.endsWith("s")) {
                micros = Math.round(Double.parseDouble(trimmed.replace("s", "").trim()) * 1_000_000);
            } else {
                micros = Long.parseLong(trimmed);
            }
            return Math.round(micros / 10_000.0) + " %";
        } catch (NumberFormatException e) {
            return trimmed;
        }
    }

    /** ExecStart reads {@code { path=... ; argv[]=... ; ignore_errors=no ... }}: only the argv is the command. */
    private static String commandLine(String value) {
        int start = value.indexOf("argv[]=");
        if (start < 0) {
            return value;
        }
        int end = value.indexOf(" ; ", start);
        return value.substring(start + "argv[]=".length(), end < 0 ? value.length() : end).trim();
    }

    /** systemd's word for a limit that is not one. */
    static final String NO_LIMIT = "infinity";

    private static String size(String value) {
        String trimmed = value.trim();
        if (trimmed.equals(NO_LIMIT)) {
            return NO_LIMIT;
        }
        try {
            return ServicesBoard.bytes(Long.parseLong(trimmed));
        } catch (NumberFormatException e) {
            return trimmed;
        }
    }

    /** What one of the services commands reads, in a few words. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(ServiceCommands.PRESENT)) {
            return "systemd";
        }
        if (command.equals(ServiceCommands.UNITS)) {
            return t("services");
        }
        if (command.equals(ServiceCommands.UNIT_FILES)) {
            return t("at boot");
        }
        if (command.equals(ServiceCommands.BLAME) || command.equals(ServiceCommands.BOOT_TIME)) {
            return t("the last boot");
        }
        if (command.contains("show ")) {
            return t("links");
        }
        for (String part : command.strip().split("\\s+")) {
            if (!part.contains("=")) {
                return part;
            }
        }
        return t("command");
    }

    // Previews

    /** Fills the screen from a reading already in hand. Nothing is sent to a server. */
    void preview(ServicesReport read, Surroundings around) {
        setSurroundings(around);
        apply(read);
    }

    /** Only for the previews: picks a service and fills its detail as if it had been read. */
    void pickForPreview(String name, Map<String, String> properties, String settings) {
        board.choose(name);
        detailFor = name;
        detail = properties;
        dropIn = settings == null ? "" : settings;
        drawChosen();
    }

    void filterForPreview(String text) {
        find.setText(text);
    }

    void openForPreview(Standing standing) {
        board.openStanding(standing);
    }

    void newServiceForPreview(String path, String folder) {
        NewServiceCard card = new NewServiceCard("alex", null, this::hideOverlay, (draft, text, now, done) -> { });
        card.fillForPreview(path, folder);
        showOverlay(card);
    }

    ServicesBoard board() {
        return board;
    }

    void showForPreview(Region card) {
        showOverlay(card);
    }

    void limitsForPreview(String memory, String cpu) {
        ServiceUnit unit = board.chosenUnit();
        if (unit != null) {
            showLimits(unit);
            if (overlay != null && overlay.getChildren().get(1) instanceof LimitCard card) {
                card.chooseForPreview(memory, cpu);
            }
        }
    }

    void settingsForPreview() {
        ServiceUnit unit = board.chosenUnit();
        if (unit != null) {
            showSettings(unit);
        }
    }

    void confirmForPreview() {
        ServiceUnit unit = board.chosenUnit();
        if (unit != null) {
            ask(Action.STOP, unit);
        }
    }

    ServiceLife life() {
        return life;
    }

    /** Only for the previews: drawn as for an account that may change things. */
    void allowForPreview() {
        forcedForPreview = true;
        drawChosen();
    }

    /** Only for the previews: the first reading, part way through. */
    void readingForPreview() {
        java.time.Instant now = java.time.Instant.now();
        journal.showForPreview("reading", "alex@web-01", List.of(
                        new CommandEntry(now, ServiceCommands.PRESENT, false, 0, "", "",
                                java.time.Duration.ofMillis(22)),
                        new CommandEntry(now, ServiceCommands.UNITS, false, 0, "", "",
                                java.time.Duration.ofMillis(141)),
                        new CommandEntry(now, ServiceCommands.UNIT_FILES, false, 0, "", "",
                                java.time.Duration.ofMillis(96))));
    }
}
