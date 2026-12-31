package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.GitHubKeys;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Running;
import com.kubo.model.users.Session;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.users.KnownAccounts;
import com.kubo.users.UserService;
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
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Who comes in to the server, and what they can do there: the map of everybody, from the internet through the ssh door to root or to
 * their own folder, and beside it what goes on now. A click on somebody shows their way alone, in the place of what goes on.
 *
 * <p>Every change that would shut the person using Kubo out of their own server is refused, with the reason in
 * place of the button: the key this session uses, passwords off for a session signed in with one, sudo taken
 * from the account Kubo becomes root through. See {@link Lockout}.
 */
public final class UsersScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "USERS";

    private static final System.Logger LOG = System.getLogger(UsersScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** With more people than this, one is looked for by its name. */
    private static final int MANY = 10;
    /** How long what was changed from here may take to be read back. */
    private static final long EXPECTED = java.time.Duration.ofMinutes(2).toNanos();
    /** How long what went well stays said. */
    private static final Duration SAID = Duration.seconds(12);

    private final UserService service;
    /** How this server was when somebody last looked at it; null in the previews. */
    private final KnownAccounts known;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users");
        thread.setDaemon(true);
        return thread;
    });
    /** Who is there changes by itself: that much is read again, and the two weeks of the log only now and then. */
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION) && !this.reading && this.pace.rested()) {
            refresh(false);
        }
    }));
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> refresh(true);

    private final PeopleMap people = new PeopleMap();
    private final NowPanel now = new NowPanel();
    private final PersonRoute person = new PersonRoute();
    private final GroupsMap groups = new GroupsMap();
    private final Tiles tiles = new Tiles();
    private final Tile map = new Tile(t("map"), new StackPane(people, groups)).accent("tile-amber");
    private final Tile side = new Tile(t("right now"), new StackPane(now, person)).accent("tile-green");
    private final Button fromPerson = Tile.back(this::letGo);
    private final Button fromGroups = Tile.back(this::flipGroups);
    /** The commands that were sent and a shell, under the map when they are asked for; null in the previews. */
    private ServerConsole console;
    private Tile consoleTile;
    private final Button groupsButton = action(t("groups"), this::flipGroups);
    private final Button logButton = action(t("commands"), () -> toggleConsole(false));
    private final Button shellButton = action(t("shell"), () -> toggleConsole(true));
    /** The groups are in the place of the map. */
    private boolean grouping;
    /** The window of a group, null once it is closed. */
    private GroupSheet groupSheet;
    /** The settings of an account while they are on top, and those a window was opened from: they come back once it is put away. */
    private SettingsSheet settings;
    private SettingsSheet behind;
    /** The window of what somebody did, or everybody, null once it is closed. */
    private DaysSheet days;
    /** Whose days they are, empty for everybody's. */
    private String daysOf = "";
    /** Whose way is shown, null for nobody's. */
    private String open;
    private final Label tally = new Label();
    private final TextField find = new TextField();
    private final VBox first = new VBox(16);
    private final HBox rootSlot = new HBox();
    private final Label statusMode = new Label(t("users"));
    private final Label statusMessage = new Label("");
    private final Label readLabel = new Label("");
    /** Says a reading is on its way: reading as root takes a few seconds, and a click must show it was heard. */
    private final Pulse readingPulse = new Pulse();
    private final Button again = action(t("re-read"), () -> refresh(true));
    private final Pulse working = new Pulse();
    /** An offer that follows a change, such as signing in with the key just put: kept across a reading. */
    private final HBox offer = new HBox(20);
    /** How the last change went, null once that is no longer said. */
    private String said;
    private boolean saidGood;
    private final PauseTransition saidEnough = new PauseTransition(SAID);

    /** Samples the processes of the account whose programs are looked at, apart from the worker: a sample takes a second. */
    private final ExecutorService sampler = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users-sample");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline samplePoll = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
        if (measures() && com.kubo.command.Attention.holds(ATTENTION) && this.samplingPace.rested()) {
            sample();
        }
    }));
    private boolean sampling;
    private final com.kubo.command.Pace samplingPace = com.kubo.ui.Attentive.pace(this);
    private Running running = Running.NONE;
    private String runningOf = "";
    /** Why the last sample got no answer, null once one does. */
    private String unsampled;

    private UsersReport report = UsersReport.EMPTY;
    private KnownAccounts.News news = KnownAccounts.News.NONE;
    /** How many times all was said to be well: what was compared before that is no news any more. */
    private int accepted;
    /** What was changed from here, and until when it may be read back: it is no news. */
    private final Map<String, Long> expected = new ConcurrentHashMap<>();
    /** Where the keys of a name on GitHub are read; another place only in the tests. */
    private GitHubPick.Source github = new GitHubKeys()::of;
    /** This computer's keys and the server this window is on, so a key put here is remembered as being here. */
    private com.kubo.keys.KeyRing ring;
    private com.kubo.connection.SessionStore sessions;
    private String serverUser = "";
    private String serverHost = "";
    private int serverPort = 22;
    private RootSession rootSession;
    private boolean reading;
    /** A whole reading was asked for while one was on its way. */
    private boolean oncemore;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    private boolean everRead;
    /** Why the last reading failed, what is on screen being older; null once one succeeds. */
    private String lost;
    private String preferred;
    private boolean preferredAddKey;
    /** The window of the ssh door is wanted as soon as root has read what it needs. */
    private boolean doorAwaited;
    private boolean closed;
    private Runnable onFirstRead = () -> { };
    /** Shows a folder of the server in the files window, or null. */
    private Consumer<String> browser;
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public UsersScope(UserService service) {
        this(service, service == null ? null : KnownAccounts.standard());
    }

    UsersScope(UserService service, KnownAccounts known) {
        this.service = service;
        this.known = known;
        getStyleClass().add("scope-view");
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hideMenu());
        addEventFilter(ScrollEvent.SCROLL, event -> hideMenu());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && menu != null && menu.isShowing()) {
                hideMenu();
                event.consume();
            }
        });
        people.setHands(new PeopleMap.Hands() {
            @Override
            public void open(Account account) {
                if (account.name().equals(open)) {
                    letGo();
                } else {
                    UsersScope.this.open(account.name());
                }
            }

            @Override
            public void menu(Account account, double[] at) {
                showMenu(account, at);
            }

            @Override
            public void door() {
                showDoor(null, null);
            }

            @Override
            public void tries() {
                showDoor(null, null).who();
            }

            @Override
            public void acts() {
                showDays(null, PersonDays.View.ROOT);
            }

            @Override
            public Runnable read() {
                return asRoot();
            }
        });
        now.setHands(new NowPanel.Hands() {
            @Override
            public void open(Account account) {
                UsersScope.this.open(account.name());
            }

            @Override
            public void menu(Account account, double[] at) {
                showMenu(account, at);
            }

            @Override
            public Runnable end(Session session) {
                Account account = report.account(session.user());
                boolean may = account != null && ownAccount(account) || canRoot();
                return !may || service == null && !previewHands || Lockout.ending(session) != null ? null : () -> confirmEndSession(session);
            }

            @Override
            public void acts() {
                showDays(null, PersonDays.View.ROOT);
            }

            @Override
            public void news() {
                showNews();
            }

            @Override
            public void accept() {
                UsersScope.this.accept();
            }

            @Override
            public Runnable read() {
                return asRoot();
            }
        });
        groups.setHands(new GroupsMap.Hands() {
            @Override
            public void open(Group group) {
                showGroup(group);
            }

            @Override
            public Runnable create() {
                return canRoot() ? () -> showGroup(null) : null;
            }
        });
        side.before(fromPerson);
        map.before(fromGroups);
        people.setOnBlank(() -> {
            if (open != null) {
                letGo();
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && overlay == null && topOverlay == null && !typed(event) && back()) {
                event.consume();
            }
        });
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK && overlay == null && topOverlay == null && back()) {
                event.consume();
            }
        });
        saidEnough.setOnFinished(event -> unsay());

        StackPane body = new StackPane(buildBody(), first);
        body.setMinHeight(0);
        BorderPane layout = new BorderPane(body);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        samplePoll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    /** What shows a folder of the server. */
    public void setBrowser(Consumer<String> browser) {
        this.browser = browser;
    }

    public void setRootSession(RootSession session) {
        rootSession = session;
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, verification(), this::showOverlay,
                this::hideOverlay));
        session.elevatedProperty().removeListener(rootWatch);
        session.elevatedProperty().addListener(rootWatch);
    }

    /** What tells the commands that were sent, and opens a shell; put away until it is asked for. */
    void setConsole(ServerConsole console) {
        this.console = console;
        console.setFramed();
        consoleTile = new Tile(t("commands"), console).accent("tile-green").corner(Tile.way(t("close"), () -> toggleConsole(console.showingShell())));
        consoleTile.setVisible(false);
        Sheet.show(logButton, true);
        Sheet.show(shellButton, true);
        tiles.put(consoleTile);
    }

    /** The keys of this computer, and where this window is connected to. */
    public void setKeys(com.kubo.keys.KeyRing keys, com.kubo.connection.SessionStore store, String user, String host,
                        int port) {
        ring = keys;
        sessions = store;
        serverUser = user == null ? "" : user;
        serverHost = host == null ? "" : host;
        serverPort = port;
    }

    private java.util.List<com.kubo.keys.KeyRing.Entry> myKeys() {
        return ring == null ? java.util.List.of() : ring.list();
    }

    /**
     * A key just put on an account: noted as being on this server, and when it is this computer's own key on the
     * account kubo signs in as, an offer to sign in with it from now on.
     */
    private void placedKey(Account account, String publicLine) {
        String fingerprint = com.kubo.keys.KeyRing.fingerprintOf(publicLine);
        if (ring == null || fingerprint == null) {
            say(true, t("the key signs in as {0} now", account.name()));
            return;
        }
        com.kubo.keys.KeyRing.Entry mine = ring.byFingerprint(fingerprint);
        if (mine == null) {
            say(true, t("the key signs in as {0} now", account.name()));
            return;
        }
        try {
            ring.placed(fingerprint, account.name(), serverHost, serverPort);
        } catch (java.io.IOException e) {
            LOG.log(System.Logger.Level.WARNING, "Noting where a key was put failed", e);
        }
        com.kubo.connection.SavedSession saved = savedSession();
        if (mine.publicOnly() || !account.name().equals(report.login()) || saved == null
                || saved.auth() == com.kubo.connection.SavedSession.Auth.KEY
                && mine.privateFile().equals(saved.keyFile())) {
            say(true, t("{0} signs in as {1} now", mine.name(), account.name()));
            return;
        }
        say(true, t("{0} signs in as {1} now", mine.name(), account.name()));
        Button use = Sheet.link(t("use it for this server"), () -> {
            try {
                sessions.useKey(saved.id(), mine.privateFile());
                say(true, t("{0} now signs in with {1}", serverHost, mine.name()));
            } catch (java.io.IOException | RuntimeException e) {
                say(false, t("not saved: {0}", e.getMessage()));
            }
            hide(offer);
        });
        Button no = Sheet.link(t("not now"), () -> hide(offer));
        use.getStyleClass().add("status-link");
        no.getStyleClass().add("status-link");
        offer.getChildren().setAll(use, no);
        show(offer);
    }

    /** The saved session of this server and account, or null. */
    private com.kubo.connection.SavedSession savedSession() {
        if (sessions == null) {
            return null;
        }
        for (com.kubo.connection.SavedSession session : sessions.list()) {
            if (session.host().equalsIgnoreCase(serverHost) && session.port() == serverPort
                    && session.username().equals(serverUser)) {
                return session;
            }
        }
        return null;
    }

    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead == null ? () -> { } : onFirstRead;
    }

    public void start() {
        refresh(true);
        poll.play();
    }

    public void resume() {
        refresh(false);
    }

    public void shutdown() {
        closed = true;
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(rootWatch);
        }
        if (console != null) {
            console.shutdown();
        }
        poll.stop();
        samplePoll.stop();
        hideMenu();
        worker.shutdownNow();
        sampler.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label window = new Label(t("users"));
        window.getStyleClass().add("term-window");
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("users"), window, null, rootSlot);

        find.getStyleClass().add("find-field");
        find.setPromptText(t("find somebody"));
        find.setPrefWidth(190);
        find.textProperty().addListener((observable, before, now) -> people.find(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                people.requestFocus();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                people.requestFocus();
                event.consume();
            }
        });
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        Sheet.show(find, false);
        Sheet.show(logButton, false);
        Sheet.show(shellButton, false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(18, again, action(t("invite someone"), this::showInvite), groupsButton, logButton, shellButton, gap, find, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private static Button action(String words, Runnable act) {
        Button button = new Button(words);
        button.getStyleClass().add("ghost-button");
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setFocusTraversable(false);
        button.setOnAction(event -> act.run());
        return button;
    }

    private Region buildBody() {
        first.setAlignment(Pos.CENTER);
        first.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        groups.setVisible(false);
        person.setVisible(false);
        tiles.getStyleClass().addAll("tiles", "people-tiles");
        map.getStyleClass().add("tile-drawn");
        side.getStyleClass().add("tile-drawn");
        tiles.put(map, side);
        return tiles;
    }

    /** The map with the most of the width, what goes on beside it, and the commands under the map once they are asked for. */
    private final class Tiles extends Region {

        private static final double GAP = 18;

        private void put(Tile... more) {
            getChildren().addAll(more);
        }

        @Override
        protected void layoutChildren() {
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            double beside = Math.round(Math.max(340, Math.min(430, w * 0.306)));
            double wide = w - beside - GAP;
            boolean typing = consoleTile != null && consoleTile.isVisible();
            double low = typing ? Math.round(Math.max(210, (h - GAP) * 0.4)) : 0;
            map.resizeRelocate(x, y, wide, typing ? h - GAP - low : h);
            side.resizeRelocate(x + wide + GAP, y, beside, h);
            if (typing) {
                consoleTile.resizeRelocate(x, y + h - low, wide, low);
            }
        }
    }

    /** Shows the commands that were sent, or the shell; the same button again puts that away. */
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
        Parts.lit(logButton, !away && !shell);
        Parts.lit(shellButton, !away && shell);
        tiles.requestLayout();
    }

    /** Whether a key was meant for the shell. */
    private boolean typed(KeyEvent event) {
        for (javafx.scene.Node up = event.getTarget() instanceof javafx.scene.Node node ? node : null; up != null; up = up.getParent()) {
            if (up == consoleTile) {
                return true;
            }
        }
        return false;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        statusMessage.setWrapText(true);
        readLabel.getStyleClass().add("status-fact");
        readLabel.setMinWidth(Region.USE_PREF_SIZE);
        working.setRunning(false);
        hide(working);
        readingPulse.setRunning(false);
        hide(readingPulse);
        offer.setAlignment(Pos.CENTER_LEFT);
        hide(offer);
        HBox said = new HBox(14, working, statusMessage, offer);
        said.setAlignment(Pos.CENTER_LEFT);
        said.setMinWidth(0);
        return new com.kubo.ui.FootBar(statusMode, said, readingPulse, readLabel);
    }

    // Reading

    /**
     * @param whole true to read everything, which is what a click asks for; false for how the accounts stand and who is
     *              there, which is read by itself and says nothing of it
     */
    private void refresh(boolean whole) {
        if (service == null || closed || worker.isShutdown()) {
            return;
        }
        if (reading) {
            oncemore |= whole;
            return;
        }
        reading = true;
        pace.begins();
        if (whole) {
            readingPulse.setText(rootOn() ? t("reading as root") : t("reading"));
            readingPulse.setRunning(true);
            show(readingPulse);
            again.setDisable(true);
            drawPages();
        }
        if (whole && settings != null) {
            settings.reads(true);
        }
        int before = accepted;
        worker.execute(() -> {
            UsersReport read;
            try {
                read = service.read(whole);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the users failed", e);
                Platform.runLater(() -> {
                    ended();
                    if (!closed) {
                        failed(reason(e));
                        readAgain();
                    }
                });
                return;
            }
            KnownAccounts.News told = compared(read);
            Platform.runLater(() -> {
                ended();
                if (!closed) {
                    apply(read, before == accepted ? told : null);
                    readAgain();
                }
            });
        });
    }

    private void ended() {
        reading = false;
        pace.ends();
        readingPulse.setRunning(false);
        hide(readingPulse);
        again.setDisable(false);
        if (settings != null) {
            settings.reads(false);
        }
    }

    private void readAgain() {
        if (oncemore) {
            oncemore = false;
            refresh(true);
        }
    }

    // What changed since the last visit

    private String place() {
        return serverHost + ":" + serverPort;
    }

    /** What is not as it was when somebody last looked at this server; null when that cannot be told. */
    private KnownAccounts.News compared(UsersReport read) {
        if (known == null) {
            return null;
        }
        try {
            return known.compare(place(), read, change -> {
                Long until = expected.get(called(change.kind(), change.account(), change.id()));
                return until != null && System.nanoTime() - until < 0;
            });
        } catch (java.io.IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Comparing the accounts with those of the last visit failed", e);
            return null;
        }
    }

    private static String called(AccountChange.Kind kind, String account, String id) {
        return kind + "\n" + account + "\n" + id;
    }

    /** What is about to be changed from here: once read back, it is no news. */
    private void expect(String account, String id, AccountChange.Kind... kinds) {
        for (AccountChange.Kind kind : kinds) {
            expected.put(called(kind, account, id), System.nanoTime() + EXPECTED);
        }
    }

    /** An account put in a group, or taken out of it: with sudo's own, what it can do as root changes too. */
    private void expectMember(String account, String group, boolean add) {
        expect(account, group, add ? AccountChange.Kind.GROUP : AccountChange.Kind.GROUP_GONE);
        expect(account, "", AccountChange.Kind.SUDO, AccountChange.Kind.SUDO_LESS);
    }

    /** All is as it should be: from now on, what is not as it is now is what will be told. */
    private void accept() {
        accepted++;
        news = KnownAccounts.News.NONE;
        people.show(report, news);
        now.show(report, news);
        drawStatus();
        if (known == null || worker.isShutdown()) {
            return;
        }
        UsersReport seen = report;
        worker.execute(() -> {
            try {
                known.accept(place(), seen);
            } catch (java.io.IOException | RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Writing down how the accounts are failed", e);
                Platform.runLater(() -> say(false, t("not saved: {0}", e.getMessage())));
            }
        });
    }

    // What is shown

    /** What was read stays on screen, said to be old. */
    void failed(String why) {
        lost = why;
        if (!everRead) {
            onFirstRead.run();
            onFirstRead = () -> { };
        }
        draw();
    }

    /** @param told what changed since the last visit, or null to leave what was told */
    void apply(UsersReport read, KnownAccounts.News told) {
        boolean before = everRead;
        everRead = true;
        lost = null;
        report = read;
        news = told == null ? news : told;
        people.show(read, news);
        now.show(read, news);
        groups.show(read);
        boolean many = people.count() > MANY;
        Sheet.show(find, many);
        if (!many) {
            find.clear();
        }
        draw();
        if (days != null) {
            days.draw();
        }
        if (settings != null) {
            if (read.account(settings.name()) == null) {
                putAway();
            } else {
                settings.show(read);
            }
        }
        if (groupSheet != null) {
            groupSheet.show(read);
        }
        if (doorAwaited) {
            doorAwaited = false;
            showDoor(null, null);
        }
        if (!before) {
            onFirstRead.run();
        }
        takePreferred();
    }

    /**
     * Shows the way of this account as soon as it is known, as if it had been clicked.
     *
     * @param addKey also opens the card that adds a key to it
     */
    public void prefer(String name, boolean addKey) {
        preferred = name;
        preferredAddKey = addKey;
        takePreferred();
    }

    private void takePreferred() {
        if (preferred == null || !everRead) {
            return;
        }
        Account account = report.account(preferred);
        if (account != null) {
            open(account.name());
            if (preferredAddKey && canChangeKeys(account)) {
                showAddKey(account);
            }
        }
        preferred = null;
        preferredAddKey = false;
    }

    private void draw() {
        drawHeader();
        drawStatus();
        drawPages();
    }

    /** Before anything is read, that it is being read or why it is not; then the map, and beside it what goes on or one of them. */
    private void drawPages() {
        boolean none = !everRead || report.accounts().isEmpty();
        Account account = chosen();
        if (account == null) {
            open = null;
        }
        tiles.setVisible(!none);
        first.setVisible(none);
        people.setVisible(!grouping);
        groups.setVisible(grouping);
        people.choose(open == null ? "" : open);
        map.setTitle(grouping ? t("groups") : t("map"));
        map.setTag(grouping ? t("{0} groups", groups.count()) : report.signInsFrom().isEmpty() ? "" : report.comings().since() == null ? t(
                "last 14 days") : t("since {0}", AccountWords.when(report.comings().since(), report)));
        now.setVisible(account == null);
        person.setVisible(account != null);
        Sheet.show(fromPerson, account != null);
        Sheet.show(fromGroups, grouping);
        side.setTitle(account == null ? t("right now") : t("person"));
        side.getStyleClass().removeAll("tile-green");
        if (account == null) {
            side.accent("tile-green");
        } else {
            person.show(Person.of(report, account), hands(account));
        }
        if (!none) {
            first.getChildren().clear();
        } else if (reading || !everRead && lost == null) {
            first.getChildren().setAll(Pulse.waiting(t("reading")));
        } else {
            Label why = Sheet.words(lost != null ? t("{0}: {1}", t("not read"), Parts.lower(lost)) : report.notes().isEmpty()
                    ? t("no account read") : t(report.notes().get(0)));
            why.setMaxWidth(640);
            first.getChildren().setAll(why, Sheet.link(t("re-read"), () -> refresh(true)));
        }
    }

    private void drawHeader() {
        int many = people.count();
        long here = report.comings().sessions().stream().map(Session::user).distinct().count();
        tally.setText(!everRead ? "" : (many == 1 ? t("1 person") : t("{0} people", many)) + (here == 0 ? "" : "  ·  " + t("{0} there", here)));
        Parts.lit(groupsButton, grouping);
    }

    /** Not read, the worst of what is wrong, then what is new: the first of them that there is. */
    private void drawStatus() {
        String mode = "users";
        String message = "";
        Trouble worst = null;
        Account its = null;
        int grave = 0;
        for (Account account : report.everyone()) {
            Trouble one = Trouble.of(report, account).stream().filter(Trouble::grave).findFirst().orElse(null);
            grave += one == null ? 0 : 1;
            if (one != null && (worst == null || one.compareTo(worst) < 0)) {
                worst = one;
                its = account;
            }
        }
        if (said != null) {
            mode = saidGood ? "done" : "failed";
            message = said;
        } else if (lost != null) {
            mode = "not read";
            message = Parts.lower(lost);
        } else if (worst != null) {
            mode = "to fix";
            message = t("{0}: {1}", its.name(), AccountWords.said(worst, report, its)) + others(grave - 1);
        } else if (!news.changes().isEmpty()) {
            mode = "new";
            AccountChange change = news.changes().get(0);
            message = t("{0}: {1}", change.account(), AccountWords.said(change, report)) + others(news.changes().size() - 1);
        } else if (report.sshd().readable() && !report.sshd().absent()) {
            message = report.sshd().passwordsAccepted() ? t("ssh accepts passwords") : t("keys only");
        } else if (!report.notes().isEmpty()) {
            mode = "note";
            message = t(report.notes().get(0));
        }
        statusMode.setText(t(mode));
        statusMode.getStyleClass().setAll("label", "status-mode", switch (mode) {
            case "users", "done" -> "status-mode-ok";
            case "not read", "to fix", "failed" -> "status-mode-error";
            default -> "status-mode-busy";
        });
        statusMessage.setText(message);
        if (lost == null) {
            readLabel.setText(everRead ? t("read {0}", LocalTime.now().format(CLOCK)) : "");
        }
    }

    private static String others(int many) {
        return many <= 0 ? "" : "  ·  " + (many == 1 ? t("1 other") : t("{0} others", many));
    }

    // Who is looked at

    private Account chosen() {
        return open == null ? null : report.account(open);
    }

    private void open(String name) {
        if (!name.equals(open)) {
            unsay();
            hide(offer);
        }
        open = name;
        drawPages();
        (grouping ? groups : people).requestFocus();
    }

    /** Nobody's way is shown any more: beside the map is what goes on. */
    private void letGo() {
        open = null;
        unsay();
        hide(offer);
        drawPages();
        (grouping ? groups : people).requestFocus();
    }

    /** One step back: from a person, then from the groups. */
    private boolean back() {
        if (open != null) {
            letGo();
        } else if (grouping) {
            flipGroups();
        } else {
            return false;
        }
        return true;
    }

    /** The groups in the place of the map, or the map again. */
    private void flipGroups() {
        grouping = !grouping;
        draw();
        (grouping ? groups : people).requestFocus();
    }

    private boolean rootOn() {
        return service != null && service.rootOn();
    }

    private boolean ownAccount(Account account) {
        return account.name().equals(report.login());
    }

    /** Its own keys an account changes itself; anybody else's need root. */
    private boolean canChangeKeys(Account account) {
        return (service != null || previewHands) && account.canSignIn() && (ownAccount(account) || canRoot());
    }

    private boolean canRoot() {
        return previewHands || service != null && service.rootPossible();
    }

    /** Only for the previews: draws what root could do, with no server behind it. */
    private boolean previewHands;

    void handsForPreview() {
        previewHands = true;
        browser = path -> { };
        draw();
        List.of(people, now, groups).forEach(com.kubo.ui.ClickMap::paint);
    }

    /** Reads as root what the account may not see; null when there is no way to, or when it is root already. */
    private Runnable asRoot() {
        return canRoot() && !rootOn() ? this::readAsRoot : null;
    }

    /** What is done with this account, wherever it is asked. */
    private PersonHands hands(Account account) {
        return new PersonHands() {
            @Override
            public boolean keys() {
                return canChangeKeys(account);
            }

            @Override
            public boolean root() {
                return canRoot();
            }

            @Override
            public boolean ends() {
                return (service != null || previewHands) && (ownAccount(account) || canRoot());
            }

            @Override
            public void close() {
                letGo();
            }

            @Override
            public void days(PersonDays.View which) {
                showDays(account, which);
            }

            @Override
            public void menu(double[] at) {
                showMenu(account, at);
            }

            @Override
            public void addKey() {
                showAddKey(account);
            }

            @Override
            public void limit(AuthorizedKey key) {
                showLimit(account, key);
            }

            @Override
            public void remove(AuthorizedKey key) {
                confirmRemoveKey(account, key);
            }

            @Override
            public void password() {
                showPassword(account);
            }

            @Override
            public void lock() {
                confirmLock(account, true);
            }

            @Override
            public void unlock() {
                confirmLock(account, false);
            }

            @Override
            public void sudo() {
                showSudo(account);
            }

            @Override
            public void leave(Group group) {
                confirmLeave(account, group);
            }

            @Override
            public void give() {
                showGive(account);
            }

            @Override
            public void settings() {
                showSettings(account);
            }

            @Override
            public void shell() {
                showShell(account);
            }

            @Override
            public void expire() {
                showEnd(account);
            }

            @Override
            public void delete() {
                showDelete(account);
            }

            @Override
            public void suspend() {
                confirmSuspend(account);
            }

            @Override
            public void resume() {
                confirmResume(account);
            }

            @Override
            public void closeShell() {
                confirmCloseShell(account);
            }

            @Override
            public void end(Session session) {
                confirmEndSession(session);
            }

            @Override
            public void end(Running.Process process) {
                confirmEndProcess(account, process);
            }

            @Override
            public void endAll() {
                confirmEndAll(account);
            }

            @Override
            public void door() {
                showDoor(null, null);
            }

            @Override
            public void rootSignIn() {
                showDoor(null, "prohibit-password");
            }

            @Override
            public void keysOnly() {
                showDoor(false, null);
            }

            @Override
            public Runnable browse(String folder) {
                return browser == null ? null : () -> browser.accept(folder);
            }

            @Override
            public Runnable read() {
                return asRoot();
            }
        };
    }

    // What they did, and what runs as one of them

    /** @param account whose days are shown, or null for everybody's */
    DaysSheet showDays(Account account, PersonDays.View view) {
        String its = account == null ? "" : account.name();
        if (days != null && daysOf.equals(its)) {
            days.look(view);
            measure();
            return days;
        }
        if (!runningOf.equals(its)) {
            running = Running.NONE;
            unsampled = null;
        }
        daysOf = its;
        DaysSheet shown = new DaysSheet(account == null ? t("what was done") : t("what {0} does", its), account != null, view, (which, kubos,
                flip) -> {
                    Account one = its.isEmpty() ? null : report.account(its);
                    return one == null && !its.isEmpty() ? List.of() : new PersonDays(report, one, one == null ? everybody() : hands(one)).of(which,
                            runningOf.equals(its) ? running : Running.NONE, unsampled, kubos, flip);
                }, this::measure, this::hideOverlay);
        showOverlay(shown);
        days = shown;
        measure();
        return shown;
    }

    /** For the days of everybody: a session is ended there too, and what root knows is asked for. */
    private PersonHands everybody() {
        return report.accounts().isEmpty() ? null : hands(report.accounts().get(0));
    }

    /** Whether what runs is on screen. */
    private boolean measures() {
        return days != null && !daysOf.isEmpty() && days.view() == PersonDays.View.PROGRAMS;
    }

    private void measure() {
        if (measures()) {
            sample();
            samplePoll.playFromStart();
        } else {
            samplePoll.stop();
        }
    }

    private void drawRunning() {
        if (days != null) {
            days.draw();
        }
    }

    /** Samples the processes of the account they are asked of; one sample at a time. */
    private void sample() {
        Account account = measures() ? report.account(daysOf) : null;
        if (account == null || service == null || sampling || closed || sampler.isShutdown() || !report.activityKnown(account)) {
            return;
        }
        sampling = true;
        samplingPace.begins();
        drawRunning();
        sampler.execute(() -> {
            Running read = null;
            String trouble = null;
            try {
                read = service.sample(account);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Sampling the processes of an account failed", e);
                trouble = reason(e);
            }
            Running answer = read;
            String why = trouble;
            Platform.runLater(() -> {
                sampling = false;
                samplingPace.ends();
                if (closed || !measures()) {
                    return;
                }
                if (!daysOf.equals(account.name())) {
                    sample();
                    return;
                }
                unsampled = why;
                if (answer != null) {
                    running = answer;
                    runningOf = account.name();
                }
                drawRunning();
            });
        });
    }

    // Everybody, and how ssh lets them in

    /** What is not as it was at the last visit; each line shows the way of who it is about. */
    void showNews() {
        if (news.changes().isEmpty()) {
            return;
        }
        showOverlay(PersonSheets.news(report, news, account -> {
            hideOverlay();
            open(account.name());
        }, () -> {
            hideOverlay();
            accept();
        }, this::hideOverlay));
    }

    /**
     * What ssh lets in.
     *
     * @param passwords what is proposed for passwords, or null for what is
     * @param root      the same for root
     */
    DoorSheet showDoor(Boolean passwords, String root) {
        DoorSheet door = new DoorSheet(report, canRoot(), passwords, root, new DoorSheet.Hands() {
            @Override
            public void set(Boolean typed, String login, Consumer<String> done) {
                sshd(typed, login, done);
            }

            @Override
            public Runnable read() {
                Runnable read = asRoot();
                return read == null ? null : () -> {
                    hideOverlay();
                    doorAwaited = true;
                    read.run();
                };
            }
        }, this::hideOverlay);
        showOverlay(door);
        return door;
    }

    private void sshd(Boolean passwords, String root, Consumer<String> answer) {
        withRoot(() -> {
            working(t("changing the ssh server"));
            worker.execute(() -> {
                String trouble;
                try {
                    trouble = service.setSshd(report, passwords, root);
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    answer.accept(outcome);
                    if (outcome == null) {
                        hideOverlay();
                        List<String> now = new ArrayList<>();
                        if (passwords != null) {
                            now.add(passwords ? t("passwords accepted") : t("only keys sign in now"));
                        }
                        if (root != null) {
                            now.add(root.equals("no") ? t("root: never") : root.equals("yes") ? t("root: password") : t("root: key only"));
                        }
                        say(true, String.join("  ·  ", now));
                    }
                    refresh(true);
                });
            });
        }, () -> answer.accept(""));
    }

    private void readAsRoot() {
        withRoot(() -> {
            // Becoming root has it read again already.
            if (!reading) {
                refresh(true);
            }
        });
    }

    // The groups

    void showGroups() {
        if (!grouping) {
            flipGroups();
        }
    }

    /** @param group whose members are shown, or null to make a new one */
    GroupSheet showGroup(Group group) {
        groupSheet = new GroupSheet(report, group, canRoot(), new GroupSheet.Hands() {
            @Override
            public void member(Account account, Group its, boolean add) {
                groupMember(account, its, add);
            }

            @Override
            public void create(String name) {
                groupChange(t("making the group {0}", name), () -> service.createGroup(report, name), () -> { });
            }

            @Override
            public void delete(Group its) {
                groupChange(t("deleting the group {0}", its.name()), () -> service.deleteGroup(report, its.name()), UsersScope.this::hideOverlay);
            }

            @Override
            public void endAll(Account account) {
                String refusal = Lockout.endingAll(report, account);
                if (refusal != null) {
                    groupSheet.failed(refusal);
                    return;
                }
                showOverlayOnTop(endAllCard(account, UsersScope.this::hideTopOverlay));
            }

            @Override
            public void browse(String start, Consumer<String> chosen) {
                pickFolder(start, chosen);
            }

            @Override
            public void facts(String path, Consumer<com.kubo.model.users.Sharing.Facts> done, Consumer<String> unread) {
                folderFacts(path, done, unread);
            }

            @Override
            public void share(com.kubo.model.users.Sharing sharing, Consumer<String> done) {
                change(() -> service.share(report, sharing), done, () -> { });
            }
        }, this::hideOverlay);
        GroupSheet shown = groupSheet;
        showOverlay(shown);
        groupSheet = shown;
        return shown;
    }

    private void folderFacts(String path, Consumer<com.kubo.model.users.Sharing.Facts> done, Consumer<String> unread) {
        if (service == null || worker.isShutdown()) {
            done.accept(null);
            return;
        }
        worker.execute(() -> {
            com.kubo.model.users.Sharing.Facts facts;
            try {
                facts = service.folderFacts(path);
            } catch (RuntimeException e) {
                Platform.runLater(() -> unread.accept(Parts.lower(reason(e))));
                return;
            }
            com.kubo.model.users.Sharing.Facts read = facts;
            Platform.runLater(() -> done.accept(read));
        });
    }

    /**
     * An account put in a group or taken out of it from the window of the group. A group as strong as root is asked about first,
     * over it; any other changes at once, the window saying it.
     */
    private void groupMember(Account account, Group group, boolean add) {
        String refusal = add ? null : Lockout.leaving(report, account, group.name());
        if (refusal != null) {
            groupSheet.failed(refusal);
            return;
        }
        String what = add ? t("putting {0} in {1}", account.name(), group.name()) : t("taking {0} out of {1}", account.name(), group.name());
        Supplier<CommandEntry> send = () -> member(account, group, add);
        if (!group.asRoot()) {
            groupChange(what, send, () -> { });
            return;
        }
        showOverlayOnTop(membership(account, group, add, done -> {
            hideTopOverlay();
            groupChange(what, send, () -> { });
        }, this::hideTopOverlay));
    }

    private CommandEntry member(Account account, Group group, boolean add) {
        expectMember(account.name(), group.name(), add);
        return service.member(report, account, group.name(), add);
    }

    /** Asks before an account joins a group or leaves it; to join one as strong as root its name is typed. */
    private Ask membership(Account account, Group group, boolean add, Consumer<Consumer<String>> go, Runnable close) {
        Ask ask = new Ask(add ? t("put {0} in {1}?", account.name(), group.name()) : t("take {0} out of {1}?", account.name(), group.name()),
                add ? t("put it in") : t("take out"), group.asRoot(), go, close);
        Person one = Person.of(report, account);
        List<RouteStrip.Stop> stops = new ArrayList<>(List.of(Routes.who(one), RouteStrip.chip(group.name(), GroupsMap.colour(report.kindOf(
                group)), "")));
        if (group.asRoot()) {
            stops.add(RouteStrip.root(group.sudoGroup() ? t("sudo, its password") : t("as strong as root")));
        } else if (!group.opens().isEmpty()) {
            stops.add(RouteStrip.chip(AccountWords.opens(group), FineSigns.BLUE, ""));
        }
        ask.way(stops, add ? -1 : 1);
        if (report.activityKnown(account) && report.activity(account.name()).running()) {
            ask.tell(add ? t("from its next session on") : t("its open sessions keep {0} until they end", group.name()));
        }
        return add && group.asRoot() ? ask.typed(account.name()) : ask;
    }

    /** Opens the server's folders over what is on screen, to walk to a folder rather than type it. */
    private void pickFolder(String start, Consumer<String> chosen) {
        com.kubo.ui.PathPicker picker = new com.kubo.ui.PathPicker(t("folder"), com.kubo.model.files.PathKind.FOLDER,
                (path, done) -> {
                    if (service == null || worker.isShutdown()) {
                        return;
                    }
                    worker.execute(() -> {
                        com.kubo.model.files.DirectoryListing listing;
                        try {
                            listing = service.list(path);
                        } catch (RuntimeException e) {
                            listing = com.kubo.model.files.DirectoryListing.failed(path, reason(e));
                        }
                        com.kubo.model.files.DirectoryListing read = listing;
                        Platform.runLater(() -> done.accept(read));
                    });
                }, start, picked -> {
                    hideTopOverlay();
                    chosen.accept(picked);
                }, this::hideTopOverlay);
        showOverlayOnTop(picker);
    }

    /**
     * One change to the groups, as root, said in the window of the group, and the screen read again once it took.
     *
     * @param after what else to do once it took
     */
    private void groupChange(String what, Supplier<CommandEntry> send, Runnable after) {
        GroupSheet sheet = groupSheet;
        withRoot(() -> {
            working(what);
            sheet.working(what);
            worker.execute(() -> {
                String trouble = troubleOf(send);
                Platform.runLater(() -> {
                    resting();
                    if (trouble != null) {
                        sheet.failed(trouble);
                    } else {
                        sheet.done();
                        after.run();
                        refresh(true);
                    }
                });
            });
        });
    }

    // Its keys

    private void showAddKey(Account account) {
        if (account == null) {
            return;
        }
        AddKeyCard[] card = new AddKeyCard[1];
        AddKeyCard.Context context = new AddKeyCard.Context(serverHost, kept().canSeal(), report, github);
        card[0] = new AddKeyCard(account, myKeys(), context, this::hideOverlay, new AddKeyCard.Hands() {
            @Override
            public void add(List<String> publicLines) {
                addKeys(card[0], account, publicLines);
            }

            @Override
            public void make(AddKeyCard.Making making) {
                Runnable go = () -> makeKey(card[0], account, making);
                if (ownAccount(account)) {
                    go.run();
                } else {
                    withRoot(go);
                }
            }
        });
        showOverlay(card[0]);
    }

    private com.kubo.keys.KeptKeys keptKeys;

    /** Where Kubo keeps the keys it is asked to keep; another one only in the previews. */
    private com.kubo.keys.KeptKeys kept() {
        if (keptKeys == null) {
            keptKeys = com.kubo.keys.KeptKeys.standard();
        }
        return keptKeys;
    }

    /**
     * Makes a key on this PC for an account, then puts its public half on it.
     *
     * <p>The private half is written first, where the user said: if that fails, nothing is sent. If the server then
     * refuses the public half, what was just written is taken back, so no key is left that opens nothing. Only a key
     * Kubo keeps is written in Kubo's lists, with a session ready for the account; one in a folder of the user's is
     * not, until the user signs in with it.
     */
    private void makeKey(AddKeyCard card, Account account, AddKeyCard.Making making) {
        working(t("making a key for {0}", account.name()));
        worker.execute(() -> {
            String trouble = null;
            java.nio.file.Path written = null;
            java.nio.file.Path writtenPublic = null;
            com.kubo.keys.KeyMaker.Pair pair = null;
            try {
                pair = com.kubo.keys.KeyMaker.make(making.type(), making.comment());
                if (making.kept()) {
                    written = kept().keep(pair, making.name());
                } else {
                    com.kubo.keys.KeyMaker.Made made = com.kubo.keys.KeyMaker.write(pair,
                            making.folder().resolve(making.name()), making.format(), making.passphrase());
                    written = made.privateFile();
                    writtenPublic = made.publicFile();
                }
                expect(account.name(), pair.fingerprint(), AccountChange.Kind.KEY);
                CommandEntry entry = service.addKey(report, account, pair.publicLine());
                if (!entry.success()) {
                    trouble = problem(entry);
                }
            } catch (java.io.IOException | java.security.GeneralSecurityException | RuntimeException e) {
                trouble = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                AddKeyCard.wipe(making.passphrase());
            }
            if (trouble != null && written != null) {
                // The server did not take it: the key that would open nothing is not kept.
                try {
                    if (making.kept()) {
                        kept().delete(written);
                    } else {
                        java.nio.file.Files.deleteIfExists(written);
                        if (writtenPublic != null) {
                            java.nio.file.Files.deleteIfExists(writtenPublic);
                        }
                    }
                } catch (java.io.IOException | RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "Taking back a key the server refused failed", e);
                }
            }
            String ready = null;
            if (trouble == null && making.kept()) {
                ready = keepInKubo(account, pair, written, making.name());
            }
            String outcome = trouble;
            java.nio.file.Path file = written;
            String note = ready;
            Platform.runLater(() -> {
                resting();
                if (outcome != null) {
                    card.failed(outcome);
                    return;
                }
                hideOverlay();
                refresh(true);
                if (making.kept()) {
                    say(true, note != null ? note : t("{0} signs in with the key kubo keeps", account.name()));
                } else {
                    say(true, t("the key is in {0}", AddKeyCard.home(file)));
                }
            });
        });
    }

    /**
     * A key Kubo keeps: in the key ring, noted on this server, and a session ready for the account, so the
     * connection screen signs in with it at once. Returns what to say, or null when all went as it should.
     */
    private String keepInKubo(Account account, com.kubo.keys.KeyMaker.Pair pair, java.nio.file.Path file,
                              String name) {
        try {
            if (ring != null) {
                ring.addKept(pair, file, name);
                ring.placed(pair.fingerprint(), account.name(), serverHost, serverPort);
            }
            if (sessions != null && !serverHost.isBlank()) {
                com.kubo.connection.SavedSession current = savedSession();
                sessions.remember(new com.kubo.connection.ssh.SshTarget(account.name(), serverHost,
                        serverPort <= 0 ? 22 : serverPort), com.kubo.connection.SavedSession.Auth.KEY,
                        file.toString(), false, null, current == null ? "" : current.jump());
            }
            return null;
        } catch (java.io.IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Writing down a kept key failed", e);
            return t("the key works, but kubo could not note it: {0}", e.getMessage());
        }
    }

    private void addKeys(AddKeyCard card, Account account, List<String> keys) {
        Runnable go = () -> {
            working(t("adding the key to {0}", account.name()));
            worker.execute(() -> {
                String trouble = null;
                try {
                    for (String key : keys) {
                        expect(account.name(), AuthorizedKey.parse(0, key).fingerprint(), AccountChange.Kind.KEY);
                        CommandEntry entry = service.addKey(report, account, key);
                        trouble = entry.success() ? trouble : problem(entry);
                    }
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    if (outcome != null) {
                        card.failed(outcome);
                        refresh(true);
                        return;
                    }
                    hideOverlay();
                    refresh(true);
                    placedKey(account, keys.get(0));
                });
            });
        };
        if (ownAccount(account)) {
            go.run();
        } else {
            withRoot(go);
        }
    }

    /** What a key is held to, and changing it. */
    void showLimit(Account account, AuthorizedKey key) {
        String refusal = Lockout.limitingKey(report, account, key);
        if (refusal != null) {
            refuse(t("keep this key"), refusal);
            return;
        }
        KeyLimitCard[] card = new KeyLimitCard[1];
        Runnable remove = Lockout.removingKey(report, account, key) == null ? () -> confirmRemoveKey(account, key) : null;
        card[0] = new KeyLimitCard(report, account, key, remove, this::hideOverlay, limits -> act(t("limiting {0}", key.label()), () -> {
            expect(account.name(), key.fingerprint(), AccountChange.Kind.KEY_LIMITS);
            return service.limitKey(report, account, key, limits);
        }, !ownAccount(account), limits.any() ? t("{0} is limited", key.label()) : t("{0} opens everything again", key.label()),
                trouble -> {
                    if (trouble != null) {
                        card[0].failed(trouble);
                    }
                }));
        showOverlay(card[0]);
    }

    /** Takes a key away, after asking; the same key often opens other accounts, and who leaves leaves all of them. */
    void confirmRemoveKey(Account account, AuthorizedKey key) {
        String refusal = Lockout.removingKey(report, account, key);
        if (refusal != null) {
            refuse(t("keep this key"), refusal);
            return;
        }
        List<Account> others = !canRoot() ? List.of() : report.everyone().stream().filter(other -> !other.name().equals(account.name())
                && other.holds(key.fingerprint()) && Lockout.removingKey(report, other, in(other, key)) == null).toList();
        List<Account> from = new ArrayList<>(List.of(account));
        Ask ask = new Ask(t("remove {0}?", key.label()), t("remove it"), true, done -> act(t("removing a key"), () -> removeFrom(List.copyOf(from),
                key), from.size() > 1 || !ownAccount(account), t("key removed"), done), this::hideOverlay);
        Person person = Person.of(report, account);
        List<com.kubo.model.users.Reach.Way> ways = person.reach().entering();
        boolean only = !ways.isEmpty() && ways.stream().allMatch(way -> way.key() != null && way.key().fingerprint().equals(key.fingerprint()));
        int times = Tally.key(report, account.name(), key.fingerprint()).sum();
        ask.way(List.of(Routes.earth(report, account.name()), RouteStrip.key(key.label()).over(times == 0 ? "" : t("{0} in 14 days", PeopleMap
                .times(times))), Routes.gate(report), only ? RouteStrip.face(account.name(), Face.Look.OFF) : Routes.who(person), Routes.to(
                person)), 2).tell(only ? t("nothing else lets {0} in", account.name()) : "");
        if (!others.isEmpty()) {
            VBox also = new VBox(10);
            others.forEach(other -> also.getChildren().add(new Sheet.Check(other.name(), t("remove it there too"), false, on -> {
                from.remove(other);
                if (on) {
                    from.add(other);
                }
            })));
            ask.section(t("it also opens"), also);
        }
        showOverlay(ask.typed(account.name()));
    }

    /** The same key as another account has it. */
    private static AuthorizedKey in(Account account, AuthorizedKey key) {
        return account.keys().stream().filter(one -> one.fingerprint().equals(key.fingerprint())).findFirst().orElse(key);
    }

    private CommandEntry removeFrom(List<Account> accounts, AuthorizedKey key) {
        CommandEntry last = null;
        for (Account account : accounts) {
            expect(account.name(), key.fingerprint(), AccountChange.Kind.KEY_GONE);
            last = service.removeKey(report, account, in(account, key));
            if (!last.success()) {
                break;
            }
        }
        return last;
    }

    // Its password

    void showPassword(Account account) {
        PasswordCard[] card = new PasswordCard[1];
        boolean locked = account.password() == Account.Password.LOCKED;
        Runnable lock = !locked && Lockout.locking(report, account) != null ? null : () -> confirmLock(account, !locked);
        card[0] = new PasswordCard(report, account, lock, this::hideOverlay, typed -> act(t("setting the password of {0}", account.name()),
                () -> {
                    expect(account.name(), "", AccountChange.Kind.PASSWORD, AccountChange.Kind.PASSWORD_CHANGED);
                    return service.setPassword(account, typed);
                }, true, t("{0} has a new password", account.name()), trouble -> {
                    if (trouble != null) {
                        card[0].failed(trouble);
                    }
                }));
        showOverlay(card[0]);
    }

    void confirmLock(Account account, boolean lock) {
        String refusal = lock ? Lockout.locking(report, account) : null;
        if (refusal != null) {
            refuse(t("keep this password"), refusal);
            return;
        }
        boolean without = account.keysReadable() && account.keys().isEmpty();
        Ask ask = new Ask(lock ? t("lock the password of {0}?", account.name()) : t("unlock the password of {0}?", account.name()),
                lock ? t("lock it") : t("unlock it"), lock, done -> act(lock ? t("locking") : t("unlocking"), () -> {
                    expect(account.name(), "", AccountChange.Kind.PASSWORD, AccountChange.Kind.PASSWORD_GONE);
                    return service.lock(report, account, lock);
                }, true, lock ? t("locked") : t("unlocked"), done), this::hideOverlay);
        Person one = Person.of(report, account);
        ask.way(List.of(Routes.earth(report, account.name()), RouteStrip.password(t("password")), Routes.gate(report), lock && without
                ? RouteStrip.face(account.name(), Face.Look.OFF) : Routes.who(one), Routes.to(one)), lock ? 2 : -1).tell(!lock
                ? t("the password it had works again") : without ? t("{0} has no key, and will not get in", account.name())
                : account.keysReadable() ? t("keys still work") : "");
        showOverlay(lock ? ask.typed(account.name()) : ask);
    }

    // What it can do

    /** What sudo does for an account, and changing it. */
    void showSudo(Account account) {
        if (!account.root()) {
            showOverlay(sudoCard(account, this::hideOverlay));
        }
    }

    /** @param close puts the card away: the whole overlay, or only what lies over the groups. */
    private SudoCard sudoCard(Account account, Runnable close) {
        return new SudoCard(report, account, close, (everything, rule, done) -> withRoot(() ->
                worker.execute(() -> {
                    String trouble = null;
                    try {
                        expect(account.name(), "", AccountChange.Kind.SUDO, AccountChange.Kind.SUDO_LESS);
                        if (everything != null) {
                            expectMember(account.name(), report.sudoGroup(), everything);
                            CommandEntry entry = service.sudo(report, account, everything);
                            trouble = entry.success() ? null : problem(entry);
                        }
                        if (trouble == null && rule != null) {
                            CommandEntry entry = service.writeSudo(report, account, rule);
                            trouble = entry.success() ? null : problem(entry);
                        }
                    } catch (RuntimeException e) {
                        trouble = reason(e);
                    }
                    String outcome = trouble;
                    Platform.runLater(() -> {
                        done.accept(outcome);
                        if (outcome == null) {
                            close.run();
                            say(true, t("sudo of {0} written", account.name()));
                            refresh(true);
                        }
                    });
                })));
    }

    /** What else an account may be given: root, and each group it is not in that opens something. */
    void showGive(Account account) {
        showOverlay(PersonSheets.give(report, account, new PersonSheets.Gifts() {
            @Override
            public void sudo() {
                showSudo(account);
            }

            @Override
            public void join(Group group) {
                confirmJoin(account, group);
            }

            @Override
            public void groups() {
                putAway();
                showGroups();
            }
        }, this::hideOverlay));
    }

    private void confirmJoin(Account account, Group group) {
        showOverlay(membership(account, group, true, done -> act(t("putting {0} in {1}", account.name(), group.name()),
                () -> member(account, group, true), true, t("{0} is in {1}", account.name(), group.name()), done), this::hideOverlay));
    }

    /** Takes an account out of a group, after asking; its open sessions keep the group until they end. */
    void confirmLeave(Account account, Group group) {
        String refusal = Lockout.leaving(report, account, group.name());
        if (refusal != null) {
            refuse(t("keep {0}", group.name()), refusal);
            return;
        }
        showOverlay(membership(account, group, false, done -> act(t("taking {0} out of {1}", account.name(), group.name()),
                () -> member(account, group, false), true, t("{0} left {1}", account.name(), group.name()), done), this::hideOverlay));
    }

    // The account itself

    /** All that it is set to, in one window. */
    void showSettings(Account account) {
        showOverlay(new SettingsSheet(report, account, this::hands, this::set, this::hideOverlay));
    }

    /**
     * What was chosen in the settings of an account, its name last: until then it is asked for by the one it has. What took stays
     * when something after it did not.
     */
    private void set(Account account, SettingsSheet.Wanted wanted, Consumer<String> done) {
        List<String> took = new ArrayList<>();
        change(() -> {
            CommandEntry last = null;
            if (wanted.shell() != null) {
                expect(account.name(), "", AccountChange.Kind.SHELL, AccountChange.Kind.SHELL_GONE);
                last = service.shell(report, account, wanted.shell());
                if (!last.success()) {
                    return last;
                }
                took.add(opensWith(account, wanted.shell()));
            }
            if (wanted.ends()) {
                last = service.expire(report, account, wanted.end());
                if (!last.success()) {
                    return last;
                }
                took.add(getsIn(account, wanted.end()));
            }
            if (wanted.name() != null) {
                expect(wanted.name(), "", AccountChange.Kind.ACCOUNT);
                expect(account.name(), "", AccountChange.Kind.ACCOUNT_GONE);
                last = service.rename(report, account, wanted.name(), wanted.moveHome());
                if (last.success()) {
                    took.add(t("{0} is {1} now", account.name(), wanted.name()));
                }
            }
            return last;
        }, trouble -> {
            done.accept(trouble);
            if (trouble != null && !took.isEmpty()) {
                refresh(true);
            }
        }, () -> {
            if (wanted.name() != null) {
                preferred = wanted.name();
            }
            close(took.size() == 1 ? took.get(0) : t("the settings of {0} are changed", account.name()));
        });
    }

    private static String opensWith(Account account, String shell) {
        return shell.endsWith("nologin") ? t("{0} has no shell now", account.name()) : t("{0} opens with {1} now", account.name(), PersonSheets
                .base(shell));
    }

    /** @param day the first one it no longer does, or null */
    private static String getsIn(Account account, java.time.LocalDate day) {
        return day == null ? t("{0} has no end now", account.name()) : t("{0} gets in until {1}", account.name(), PersonSheets.day(day));
    }

    void showRename(Account account) {
        showOverlay(PersonSheets.rename(report, account, (name, moveHome, done) -> change(() -> {
            expect(name, "", AccountChange.Kind.ACCOUNT);
            expect(account.name(), "", AccountChange.Kind.ACCOUNT_GONE);
            return service.rename(report, account, name, moveHome);
        }, done, () -> {
            preferred = name;
            close(t("{0} is {1} now", account.name(), name));
        }), this::hideOverlay));
    }

    void showShell(Account account) {
        showOverlay(PersonSheets.shell(report, account, (shell, done) -> change(() -> {
            expect(account.name(), "", AccountChange.Kind.SHELL, AccountChange.Kind.SHELL_GONE);
            return service.shell(report, account, shell);
        }, done, () -> close(opensWith(account, shell))), this::hideOverlay));
    }

    void showEnd(Account account) {
        showOverlay(PersonSheets.end(report, account, (day, done) -> change(() -> service.expire(report, account, day), done, () -> close(
                getsIn(account, day))), this::hideOverlay));
    }

    void showDelete(Account account) {
        String refusal = Lockout.deleting(report, account);
        if (refusal != null) {
            refuse(t("keep {0}", account.name()), refusal);
            return;
        }
        showOverlay(PersonSheets.delete(report, account, (home, done) -> {
            String stamp = AccountWords.clock(report).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"));
            change(() -> {
                expect(account.name(), "", AccountChange.Kind.ACCOUNT_GONE);
                return home == PersonSheets.Home.ARCHIVE ? service.deleteArchiving(report, account, stamp)
                        : service.delete(report, account, home == PersonSheets.Home.REMOVE);
            }, done, () -> {
                // Its settings, when it was asked from there, are gone with it.
                behind = null;
                letGo();
                close(home == PersonSheets.Home.ARCHIVE ? t("{0} is deleted, its home is in {1}", account.name(),
                        com.kubo.users.UserCommands.archiveOf(account.name(), stamp)) : t("{0} is deleted", account.name()));
            });
        }, this::hideOverlay));
    }

    /** What was asked in a window took: it goes, and the bar says it. */
    private void close(String done) {
        hideOverlay();
        say(true, done);
    }

    /** Nothing gets in as it any more, its keys included; what runs as it is ended too, unless that is turned off. */
    void confirmSuspend(Account account) {
        String refusal = Lockout.suspending(report, account);
        if (refusal != null) {
            refuse(t("keep {0} open", account.name()), refusal);
            return;
        }
        com.kubo.model.users.Activity activity = report.activity(account.name());
        boolean live = report.activityKnown(account) && activity.running();
        boolean[] end = {live};
        Ask ask = new Ask(t("suspend {0}?", account.name()), t("suspend it"), true, done -> act(t("suspending {0}", account.name()),
                () -> service.suspend(report, account, end[0]), true, t("{0} is suspended", account.name()), done), this::hideOverlay);
        Person one = Person.of(report, account);
        ask.way(List.of(Routes.earth(report, account.name()), Routes.with(one), Routes.gate(report), RouteStrip.face(account.name(), Face.Look
                .OFF), Routes.to(one)), 3);
        if (live) {
            ask.section(t("what runs"), new Sheet.Check(activity.processes() == 1 ? t("end its program") : t("end its {0} programs", activity
                    .processes()), "", true, on -> end[0] = on));
        }
        showOverlay(ask.typed(account.name()));
    }

    void confirmResume(Account account) {
        Person after = Person.of(report, account, report.standing(account.name()).withExpiry(com.kubo.model.users.Standing.Expiry.NEVER, null));
        Ask ask = new Ask(t("let {0} in again?", account.name()), t("let in"), false, done -> act(t("letting {0} in", account.name()),
                () -> service.resume(report, account), true, t("{0} is open again", account.name()), done), this::hideOverlay);
        showOverlay(ask.way(Routes.whole(after, ""), -1));
    }

    /** Gives a service the shell that refuses every session, after asking. */
    void confirmCloseShell(Account account) {
        String nologin = report.tools().nologin();
        String refusal = Lockout.shell(report, account, nologin);
        if (refusal != null) {
            refuse(t("keep its shell"), refusal);
            return;
        }
        Ask ask = new Ask(t("close the shell of {0}?", account.name()), t("close it"), true, done -> act(t("closing the shell of {0}",
                account.name()), () -> {
                    expect(account.name(), "", AccountChange.Kind.SHELL_GONE);
                    return service.shell(report, account, nologin);
                }, true, t("{0} has no shell now", account.name()), done), this::hideOverlay);
        String shell = account.shellShown();
        showOverlay(ask.way(List.of(Routes.earth(report, account.name()), Routes.gate(report), RouteStrip.face(account.name(), Face.Look.OFF),
                RouteStrip.chip(shell.substring(shell.lastIndexOf('/') + 1), com.kubo.ui.MapSigns.GREEN, shell)), 2));
    }

    // What runs as it

    private static String processes(int count) {
        return count == 1 ? t("1 program") : t("{0} programs", count);
    }

    /** Ends a session, after asking: what runs in it ends with it. */
    void confirmEndSession(Session session) {
        String refusal = Lockout.ending(session);
        if (refusal != null) {
            refuse(t("keep this session"), refusal);
            return;
        }
        Account account = report.account(session.user());
        Ask ask = new Ask(t("disconnect {0}?", session.user()), com.kubo.i18n.Words.context("session", "disconnect"), true,
                done -> act(t("disconnecting {0}", session.user()), () -> service.end(report, session), account == null || !ownAccount(account),
                        t("{0} is disconnected", session.user()), done), this::hideOverlay);
        showOverlay(ask.way(List.of(RouteStrip.earth(AccountWords.from(session)), Routes.gate(report), RouteStrip.face(session.user(), Face.Look
                .AWAKE), RouteStrip.chip(NowPanel.does(session), com.kubo.ui.MapSigns.GREEN, "").over(AccountWords.lasted(session.since(),
                report))), 1));
    }

    /** Ends everything that runs as an account, after asking. */
    void confirmEndAll(Account account) {
        String refusal = Lockout.endingAll(report, account);
        if (refusal != null) {
            refuse(t("keep what runs"), refusal);
            return;
        }
        showOverlay(endAllCard(account, this::hideOverlay));
    }

    /** @param close puts the card away: the whole overlay, or only what lies over a group. */
    private Ask endAllCard(Account account, Runnable close) {
        Ask ask = new Ask(t("end everything {0} runs?", account.name()), t("end them"), true, done -> act(t("ending what {0} runs",
                account.name()), () -> service.endAll(report, account), true, t("nothing runs as {0} now", account.name()), done, close), close);
        return ask.way(List.of(Routes.who(Person.of(report, account)), RouteStrip.chip(processes(report.activity(account.name()).processes()),
                com.kubo.ui.MapSigns.GREEN, "")), 1).typed(account.name());
    }

    /** Ends one process, after asking. */
    private void confirmEndProcess(Account account, Running.Process process) {
        String refusal = Lockout.endingProcess(report, account, process);
        if (refusal != null) {
            refuse(t("keep it running"), refusal);
            return;
        }
        Ask ask = new Ask(t("end {0}?", AccountWords.shortCommand(process.command())), t("end it"), true, done -> act(t("ending {0}",
                process.pid()), () -> service.endProcess(report, account, process), !ownAccount(account), t("{0} ended", process.pid()),
                trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        running = Running.NONE;
                        sample();
                    }
                }, this::hideTopOverlay), this::hideTopOverlay);
        showOverlayOnTop(ask.way(List.of(Routes.who(Person.of(report, account)), RouteStrip.chip(AccountWords.shortCommand(process.command()),
                com.kubo.ui.MapSigns.GREEN, "pid " + process.pid())), 1));
    }

    // Somebody new

    /** The card that invites somebody, as the button opens it. */
    public void newAccount() {
        showInvite();
    }

    private void showInvite() {
        if (service == null) {
            return;
        }
        if (!canRoot()) {
            say(false, t("needs root"));
            return;
        }
        InviteCard[] card = new InviteCard[1];
        card[0] = new InviteCard(report, github, this::hideOverlay, wanted -> withRoot(() -> worker.execute(() -> {
            boolean typed = wanted.password().length > 0;
            UserService.Invited made;
            try {
                expect(wanted.name(), "", AccountChange.Kind.ACCOUNT);
                made = service.invite(report, wanted);
            } catch (RuntimeException e) {
                made = new UserService.Invited(false, reason(e), List.of());
            }
            UserService.Invited came = made;
            Platform.runLater(() -> {
                if (!came.made()) {
                    card[0].failed(came.trouble());
                    return;
                }
                preferred = wanted.name();
                if (came.trouble() == null && (wanted.keys().isEmpty() && !typed || wanted.shell().endsWith("nologin"))) {
                    // Nobody opens a session as it: there is nothing to send to anybody.
                    close(t("{0} is made", wanted.name()));
                    refresh(true);
                    return;
                }
                card[0].made(new InviteCard.Letter(wanted.name(), serverHost, serverPort, came.prints(), wanted.end() == null ? null
                        : report.lastDay(wanted.end()), typed), came.trouble());
                refresh(true);
            });
        }), () -> card[0].failed("")));
        showOverlay(card[0]);
    }

    // Sending

    /** Says why something will not be done. */
    private void refuse(String title, String reason) {
        showOverlay(Ask.refusal(title, reason, this::hideOverlay));
    }

    /** Sends a change and answers null when it took, or what went wrong. */
    private static String troubleOf(Supplier<CommandEntry> send) {
        try {
            CommandEntry entry = send.get();
            return entry.success() ? null : problem(entry);
        } catch (RuntimeException e) {
            return reason(e);
        }
    }

    /**
     * One change asked in a window, as root: the window is told how it went, and the screen reads again.
     *
     * @param after what to do once it took
     */
    private void change(Supplier<CommandEntry> send, Consumer<String> done, Runnable after) {
        withRoot(() -> worker.execute(() -> {
            String trouble = troubleOf(send);
            Platform.runLater(() -> {
                done.accept(trouble);
                if (trouble == null) {
                    after.run();
                    refresh(true);
                }
            });
        }), () -> done.accept(""));
    }

    private void act(String what, Supplier<CommandEntry> send, boolean root, String done, Consumer<String> card) {
        act(what, send, root, done, card, this::hideOverlay);
    }

    /** One change, as root when it needs to be; the card that asked is told how it went, and closed once it took. */
    private void act(String what, Supplier<CommandEntry> send, boolean root, String done, Consumer<String> card, Runnable close) {
        Runnable go = () -> {
            working(what);
            worker.execute(() -> {
                String trouble = troubleOf(send);
                Platform.runLater(() -> {
                    resting();
                    card.accept(trouble);
                    if (trouble == null) {
                        close.run();
                        say(true, done);
                        refresh(true);
                    }
                });
            });
        };
        if (root) {
            withRoot(go, () -> card.accept(""));
        } else {
            go.run();
        }
    }

    private void withRoot(Runnable action) {
        withRoot(action, () -> { });
    }

    /** @param refused when the password was not given, for a card that waits */
    private void withRoot(Runnable action, Runnable refused) {
        if (service == null) {
            return;
        }
        if (!service.rootPossible()) {
            say(false, t("needs root"));
            refused.run();
            return;
        }
        if (service.needsPassword() && rootSession != null) {
            showOverlayOnTop(new SudoPrompt(rootSession.privilege(), verification(), () -> {
                rootSession.refresh();
                hideTopOverlay();
                action.run();
            }, () -> {
                hideTopOverlay();
                refused.run();
            }));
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

    // The menu

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    /** Everything that can be done with an account, under the right button; what takes something away comes last. */
    private void showMenu(Account account, double[] at) {
        hideMenu();
        boolean root = canRoot();
        List<MenuItem> items = new ArrayList<>();
        if (root) {
            items.add(item(t("settings…"), () -> showSettings(account)));
        }
        if (canChangeKeys(account)) {
            items.add(item(t("add a key…"), () -> showAddKey(account)));
        }
        if (root && account.canSignIn()) {
            items.add(item(t("password…"), () -> showPassword(account)));
        }
        if (root && account.password() == Account.Password.LOCKED) {
            items.add(item(t("unlock its password…"), () -> confirmLock(account, false)));
        } else if (root && Lockout.locking(report, account) == null
                && (account.password() == Account.Password.SET || account.password() == Account.Password.EMPTY)) {
            items.add(item(t("lock its password…"), () -> confirmLock(account, true)));
        }
        if (root && !account.root()) {
            items.add(item(t("sudo…"), () -> showSudo(account)));
        }
        if (root && !account.root() && Lockout.renaming(report, account) == null) {
            items.add(item(t("rename…"), () -> showRename(account)));
        }
        if (!report.signInsFrom().isEmpty()) {
            items.add(item(t("its sign ins…"), () -> showDays(account, PersonDays.View.SIGN_INS)));
        }
        if (report.activityKnown(account) && report.activity(account.name()).running()) {
            items.add(item(t("its programs…"), () -> showDays(account, PersonDays.View.PROGRAMS)));
        }
        List<MenuItem> last = new ArrayList<>();
        if (root && !account.root()) {
            if (report.service(account) && account.canSignIn() && !report.tools().nologin().isEmpty()) {
                last.add(item(t("close its shell…"), () -> confirmCloseShell(account)));
            }
            if (report.activityKnown(account) && report.activity(account.name()).running()
                    && Lockout.endingAll(report, account) == null) {
                last.add(danger(item(t("end what it runs…"), () -> confirmEndAll(account))));
            }
            if (report.standing(account.name()).expiry() == com.kubo.model.users.Standing.Expiry.SUSPENDED) {
                last.add(item(t("let in again…"), () -> confirmResume(account)));
            } else if (Lockout.suspending(report, account) == null) {
                last.add(danger(item(t("suspend…"), () -> confirmSuspend(account))));
            }
            if (Lockout.deleting(report, account) == null) {
                last.add(danger(item(t("delete…"), () -> showDelete(account))));
            }
        }
        if (!items.isEmpty() && !last.isEmpty()) {
            items.add(new SeparatorMenuItem());
        }
        items.addAll(last);
        if (!items.isEmpty()) {
            open(items, at[0], at[1]);
        }
    }

    private static MenuItem danger(MenuItem item) {
        item.getStyleClass().add("redis-menu-danger");
        return item;
    }

    private void open(List<MenuItem> items, double x, double y) {
        ContextMenu shown = new ContextMenu(items.toArray(new MenuItem[0]));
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

    // Small pieces

    /** What is being sent, in the bar, in the place of what it says. */
    private void working(String what) {
        working.setText(what);
        working.setRunning(true);
        show(working);
        hide(statusMessage);
        hide(offer);
    }

    private void resting() {
        working.setRunning(false);
        hide(working);
        show(statusMessage);
    }

    /** How a change went: what went well for a while, what did not until something else is done. */
    private void say(boolean good, String text) {
        said = text;
        saidGood = good;
        if (settings != null) {
            settings.tell(good, text);
        }
        saidEnough.stop();
        if (good) {
            saidEnough.playFromStart();
        }
        drawStatus();
    }

    private void unsay() {
        saidEnough.stop();
        said = null;
        drawStatus();
    }

    private void showOverlay(Region card) {
        SettingsSheet from = settings == null ? behind : settings;
        putAway();
        hideMenu();
        settings = card instanceof SettingsSheet its ? its : null;
        behind = settings == null ? from : null;
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        getChildren().add(overlay);
    }

    /** Puts the window away; the settings it was opened from come back, as they are now. */
    private void hideOverlay() {
        SettingsSheet back = behind;
        putAway();
        if (back != null && report.account(back.name()) != null) {
            back.show(report);
            showOverlay(back);
        }
    }

    /** No window at all any more. */
    private void putAway() {
        hideTopOverlay();
        settings = null;
        behind = null;
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
            groupSheet = null;
            days = null;
            samplePoll.stop();
            // Escape goes back from there.
            (grouping ? groups : people).requestFocus();
        }
    }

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

    private static void show(Node node) {
        node.setVisible(true);
        node.setManaged(true);
    }

    private static void hide(Node node) {
        node.setVisible(false);
        node.setManaged(false);
    }

    private static String problem(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text == null || text.isBlank() ? t("it failed without saying why") : text.strip().lines().findFirst().orElse("");
    }

    private static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    // Previews and tests

    void pickForPreview(String name) {
        open(name);
    }

    /** What an account did; with a sample as the server would give it, what runs as it. */
    void daysForPreview(String name, PersonDays.View view, String sample) {
        if (sample != null) {
            running = com.kubo.users.UserCommands.running(sample);
            runningOf = name;
        }
        showDays(name == null ? null : report.account(name), view);
    }

    void findForPreview(String words) {
        find.setText(words);
    }

    void programsForPreview() {
        people.showPrograms(true);
    }

    void allGroupsForPreview() {
        showGroups();
        groups.showAll(true);
    }

    /** Where the keys of a name are read. */
    void setGitHub(GitHubPick.Source source) {
        github = source;
    }

    void sudoForPreview(String name, String added) {
        SudoCard card = sudoCard(report.account(name), this::hideOverlay);
        if (added != null) {
            card.addForPreview(added);
        }
        showOverlay(card);
    }

    /** An invitation, its keys found; made when there is a letter to show. */
    void inviteForPreview(String name, List<String> keys, InviteCard.Letter made) {
        InviteCard card = new InviteCard(report, asked -> keys, this::hideOverlay, wanted -> { });
        if (name != null) {
            card.fillForPreview(name, keys);
        }
        if (made != null) {
            card.made(made, null);
        }
        showOverlay(card);
    }

    /** An account that nothing opens yet. */
    void inviteNothingForPreview() {
        InviteCard card = new InviteCard(report, asked -> List.of(), this::hideOverlay, wanted -> { });
        card.nothingForPreview("shop-worker");
        showOverlay(card);
    }

    void addKeyForPreview(String name, String text, java.util.List<com.kubo.keys.KeyRing.Entry> mine) {
        AddKeyCard card = previewKeyCard(name, mine);
        card.fillForPreview(text);
        showOverlay(card);
    }

    /** A new key, kept by Kubo, or written to a folder with or without a passphrase. */
    void makeKeyForPreview(String name, String folder, boolean locked) {
        AddKeyCard card = previewKeyCard(name, java.util.List.of());
        if (folder != null) {
            card.folderForPreview(folder, locked);
        }
        showOverlay(card);
    }

    private AddKeyCard previewKeyCard(String name, java.util.List<com.kubo.keys.KeyRing.Entry> mine) {
        return new AddKeyCard(report.account(name), mine,
                new AddKeyCard.Context("203.0.113.10", true, report, asked -> List.of()),
                this::hideOverlay,
                new AddKeyCard.Hands() {
                    @Override
                    public void add(List<String> publicLines) {
                    }

                    @Override
                    public void make(AddKeyCard.Making making) {
                        AddKeyCard.wipe(making.passphrase());
                    }
                });
    }
}
