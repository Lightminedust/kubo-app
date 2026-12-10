package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Login;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.users.UserService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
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

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Who can sign in to the server, and how: the accounts, their keys, sudo, their passwords, and the SSH server's
 * own settings, with who signed in and who tried.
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
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm",
            com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ENGLISH);

    private final UserService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION)) {
            refresh();
        }
    }));
    private final ChangeListener<Boolean> rootWatch = (observable, before, now) -> refresh();

    private final UsersBoard board = new UsersBoard();
    private final HBox rootSlot = new HBox();
    private final Label who = new Label();
    private final Label tally = new Label();
    /** Says a reading is on its way: reading as root takes a few seconds, and a click must show it was heard. */
    private final Pulse readingPulse = new Pulse();
    private final Button addKeyButton = action(t("add a key"), event -> showAddKey(board.chosen()));
    private final Label statusMode = new Label(t("users"));
    private final Label statusMessage = new Label("");
    private final Label sshFact = new Label("");
    private final Label readLabel = new Label("");

    private final VBox facts = new VBox(7);
    private final FlowPane actions = new FlowPane(16, 8);
    private final Region actionsRule = new Region();
    private final Pulse working = new Pulse();
    private final Label status = new Label();
    /** An offer that follows a change, such as signing in with the key just put: kept across a reading. */
    private final HBox offer = new HBox(12);
    private Tile accountTile;

    /** The account picked, drawn: every way in, the account, every way on. */
    private final AccountReach reachMap = new AccountReach();

    private final VBox lines = new VBox(1);
    private ScrollPane linesScroll;
    private final Label linesSource = new Label();

    /** What the activity tile shows. */
    private enum Showing { SIGN_INS, PROCESSES, FAILED }

    private Showing showing = Showing.SIGN_INS;
    private final Button ownTab = action(t("sign ins"), event -> showTab(Showing.SIGN_INS));
    private final Button processesTab = action(t("processes"), event -> showTab(Showing.PROCESSES));
    private final Button failedTab = action(t("failed"), event -> showTab(Showing.FAILED));
    private final Button endAllButton = action(t("end all"), event -> confirmEndAll(board.chosen()));
    private final Pulse samplingPulse = new Pulse();
    /** Samples the processes of the account picked, apart from the worker: a sample takes a second. */
    private final ExecutorService sampler = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users-sample");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline samplePoll = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
        if (showing == Showing.PROCESSES && com.kubo.command.Attention.holds(ATTENTION)) {
            sample();
        }
    }));
    private boolean sampling;
    private com.kubo.model.users.Running running = com.kubo.model.users.Running.NONE;
    private String runningOf = "";

    private UsersReport report = UsersReport.EMPTY;
    /** This computer's keys and the server this window is on, so a key put here is remembered as being here. */
    private com.kubo.keys.KeyRing ring;
    private com.kubo.connection.SessionStore sessions;
    private String serverUser = "";
    private String serverHost = "";
    private int serverPort = 22;
    private RootSession rootSession;
    private boolean reading;
    private boolean everRead;
    private String preferred;
    private boolean preferredAddKey;
    private boolean closed;
    private Runnable onFirstRead = () -> { };
    private StackPane overlay;
    private StackPane topOverlay;
    private ContextMenu menu;

    public UsersScope(UserService service) {
        this.service = service;
        getStyleClass().add("scope-view");
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hideMenu());
        addEventFilter(ScrollEvent.SCROLL, event -> hideMenu());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && menu != null && menu.isShowing()) {
                hideMenu();
                event.consume();
            }
        });
        board.setOnSelect(account -> {
            hide(status);
            running = com.kubo.model.users.Running.NONE;
            runningOf = "";
            drawChosen();
            paintTabs();
            fillLines();
            if (showing == Showing.PROCESSES) {
                sample();
            }
        });
        board.setOnMenu(this::showMenu);
        board.setOnSwitch(this::switched);

        BorderPane layout = new BorderPane(buildBody());
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        paintTabs();
        drawChosen();
    }

    public void setRootSession(RootSession session) {
        rootSession = session;
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, verification(), this::showOverlay,
                this::hideOverlay));
        session.elevatedProperty().removeListener(rootWatch);
        session.elevatedProperty().addListener(rootWatch);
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
        Button use = action(t("use it for this server"), event -> {
            try {
                sessions.useKey(saved.id(), mine.privateFile());
                say(true, t("{0} now signs in with {1}", serverHost, mine.name()));
            } catch (java.io.IOException | RuntimeException e) {
                say(false, t("not saved: {0}", e.getMessage()));
            }
            hide(offer);
        });
        use.getStyleClass().add("apps-lit");
        Button no = action(t("not now"), event -> hide(offer));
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
        refresh();
        poll.play();
    }

    public void resume() {
        refresh();
    }

    public void shutdown() {
        closed = true;
        if (rootSession != null) {
            rootSession.elevatedProperty().removeListener(rootWatch);
        }
        poll.stop();
        samplePoll.stop();
        board.stop();
        hideMenu();
        worker.shutdownNow();
        sampler.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label(t("users"));
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText("");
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
        readingPulse.setRunning(false);
        hide(readingPulse);
        Button create = action(t("new account"), event -> showNewAccount());
        Button groups = action(t("groups"), event -> showGroups());
        HBox row = new HBox(18, reread, create, addKeyButton, groups, gap, readingPulse, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private HBox buildBody() {
        ScrollPane boardScroll = scroll(board);
        boardScroll.setFitToHeight(true);
        Tile boardTile = new Tile(t("accounts"), boardScroll).accent("tile-cyan");
        boardTile.setMinWidth(560);
        HBox.setHgrow(boardTile, Priority.ALWAYS);

        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        hide(status);
        hide(working);
        actions.setAlignment(Pos.CENTER_LEFT);
        actionsRule.getStyleClass().add("fetch-rule");
        actionsRule.setMinHeight(1);
        actionsRule.setMaxHeight(1);
        offer.setAlignment(Pos.CENTER_LEFT);
        hide(offer);
        VBox column = new VBox(14, facts, actionsRule, actions, working, status, offer);
        column.setMinWidth(0);
        // The account takes the height its facts need once wrapped at the width they have; the sign ins get
        // what is left.
        ScrollPane columnScroll = new ScrollPane(column) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                if (inner <= 0) {
                    return super.computePrefHeight(width);
                }
                return Math.ceil(column.prefHeight(inner)) + snappedTopInset() + snappedBottomInset() + 2;
            }
        };
        columnScroll.setFitToWidth(true);
        columnScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        columnScroll.getStyleClass().add("track-scroll");
        columnScroll.setFitToHeight(false);
        accountTile = new Tile(t("account"), columnScroll).accent("tile-violet");
        accountTile.setMinHeight(220);

        linesSource.getStyleClass().add("home-muted");
        linesSource.setMinWidth(0);
        Region tabsGap = new Region();
        HBox.setHgrow(tabsGap, Priority.ALWAYS);
        samplingPulse.setRunning(false);
        hide(samplingPulse);
        endAllButton.getStyleClass().add("port-danger");
        hide(endAllButton);
        HBox tabs = new HBox(16, ownTab, processesTab, failedTab, tabsGap, samplingPulse, endAllButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        linesScroll = scroll(lines);
        // Small by its nature: the room left under the account is what it fills.
        linesScroll.setPrefViewportHeight(120);
        VBox.setVgrow(linesScroll, Priority.ALWAYS);
        VBox linesBox = new VBox(8, tabs, linesSource, linesScroll);
        Tile linesTile = new Tile(t("activity"), linesBox).accent("tile-green");
        linesTile.setMinHeight(170);
        VBox.setVgrow(linesTile, Priority.ALWAYS);

        VBox right = new VBox(18, accountTile, linesTile);
        right.setMinWidth(440);
        right.setPrefWidth(600);
        right.setMaxWidth(660);

        HBox body = new HBox(18, boardTile, right);
        body.getStyleClass().add("tiles");
        samplePoll.setCycleCount(Timeline.INDEFINITE);
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        sshFact.getStyleClass().add("status-fact");
        readLabel.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, sshFact, readLabel);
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
        readingPulse.setText(rootOn() ? "reading as root" : "reading");
        readingPulse.setRunning(true);
        show(readingPulse);
        board.setReading(true);
        drawChosen();
        worker.execute(() -> {
            UsersReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the users failed", e);
                read = new UsersReport(Instant.now(), java.time.ZoneOffset.UTC, "", null, List.of(), null,
                        List.of(), List.of(), false, "", List.of(reason(e)));
            }
            UsersReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                readingPulse.setRunning(false);
                hide(readingPulse);
                board.setReading(false);
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    void apply(UsersReport read) {
        boolean first = !everRead;
        everRead = true;
        report = read;
        board.show(read);
        if (read.accounts().isEmpty()) {
            board.setEmpty(read.notes().isEmpty() ? t("no account read") : t(read.notes().get(0)));
        }
        drawHeader();
        drawStatus();
        drawChosen();
        fillLines();
        if (groupsCard != null) {
            groupsCard.show(read);
        }
        if (first) {
            onFirstRead.run();
        }
        takePreferred();
    }

    /**
     * Picks this account as soon as it is known, as if it had been clicked.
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
            board.choose(account.name());
            drawChosen();
            fillLines();
            if (preferredAddKey && canChangeKeys(account)) {
                showAddKey(account);
            }
        }
        preferred = null;
        preferredAddKey = false;
    }

    private void drawHeader() {
        List<String> parts = new ArrayList<>();
        long people = report.accounts().stream().filter(Account::canSignIn).count();
        parts.add(people == 1 ? t("1 account signs in") : t("{0} accounts sign in", people));
        long keys = report.everyone().stream().mapToLong(account -> account.keys().size()).sum();
        parts.add(keys == 1 ? t("1 key") : t("{0} keys", keys));
        if (report.failuresRead()) {
            parts.add(t("{0} failed in 24 h", report.failuresSince(report.now().minus(java.time.Duration.ofDays(1)))));
        }
        tally.setText(String.join("  ·  ", parts));
        addKeyButton.setDisable(board.chosen() == null || !canChangeKeys(board.chosen()));
    }

    private void drawStatus() {
        long empty = report.accounts().stream().filter(account -> account.canSignIn()
                && account.password() == Account.Password.EMPTY).count();
        String mode;
        String message;
        long freeSudo = report.accounts().stream().filter(account -> report.standing(account.name()).sudo()
                == com.kubo.model.users.Standing.Sudo.FREE_ALL).count();
        if (empty > 0 && report.sshd().passwordsAccepted()) {
            mode = "open";
            message = empty == 1 ? t("1 account without a password") : t("{0} accounts without a password", empty);
        } else if (freeSudo > 0) {
            mode = "sudo";
            message = freeSudo == 1 ? t("1 account is root without a password")
                    : t("{0} accounts are root without a password", freeSudo);
        } else if (!report.openServices().isEmpty()) {
            mode = "service";
            List<String> names = report.openServices().stream().map(Account::name).toList();
            message = t("a service opens a session: {0}", String.join(", ", names));
        } else if (report.sshd().readable() && report.sshd().passwordsAccepted()) {
            mode = "passwords";
            message = t("ssh accepts passwords");
        } else if (!report.notes().isEmpty()) {
            mode = "note";
            message = t(report.notes().get(0));
        } else {
            mode = "users";
            message = report.sshd().readable() ? t("keys only") : "";
        }
        statusMode.setText(t(mode));
        statusMode.getStyleClass().setAll("label", "status-mode", mode.equals("users") ? "status-mode-ok"
                : mode.equals("open") || mode.equals("sudo") || mode.equals("service") ? "status-mode-error"
                : "status-mode-busy");
        statusMessage.setText(message);
        sshFact.setText(report.sshd().readable() ? "ssh :" + report.sshd().port() : "");
        readLabel.setText(everRead ? t("read {0}", LocalTime.now().format(CLOCK)) : "");
    }

    // The chosen account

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

    private void drawChosen() {
        facts.getChildren().clear();
        actions.getChildren().clear();
        Account account = board.chosen();
        boolean none = account == null;
        actionsRule.setVisible(!none);
        actionsRule.setManaged(!none);
        actions.setVisible(!none);
        actions.setManaged(!none);
        addKeyButton.setDisable(none || !canChangeKeys(account));
        if (none) {
            accountTile.setTag("");
            facts.getChildren().add(muted(everRead ? "—" : t("reading")));
            return;
        }
        boolean service = report.service(account);
        accountTile.setTag(account.root() ? "root" : (service ? t("service") + "  ·  " : "") + "uid " + account.uid());
        com.kubo.model.users.Reach reach = com.kubo.model.users.Reach.of(report, account);
        facts.getChildren().add(com.kubo.ui.Parts.head(AccountReach.colourOf(reach.verdict()), account.name()
                + (ownAccount(account) ? "  " + t("(you)") : ""), AccountReach.words(reach)));
        reachMap.show(report, account, new AccountReach.Allowed(canChangeKeys(account), canRoot(),
                canRoot() && !account.root(), canRoot() && !rootOn() && !reading), reachHands(account));
        facts.getChildren().add(reachMap);

        if (canChangeKeys(account)) {
            Button add = action(t("add a key"), event -> showAddKey(account));
            add.getStyleClass().add("apps-lit");
            actions.getChildren().add(add);
        }
        if (canRoot() && !account.root()) {
            actions.getChildren().add(action("sudo", event -> showSudo(account)));
            com.kubo.model.users.Standing standing = report.standing(account.name());
            if (standing.expiry() == com.kubo.model.users.Standing.Expiry.SUSPENDED) {
                Button resume = action(t("let in again"), event -> confirmResume(account));
                resume.getStyleClass().add("apps-lit");
                actions.getChildren().add(resume);
            } else if (Lockout.suspending(report, account) == null) {
                Button suspend = action(t("suspend"), event -> confirmSuspend(account));
                suspend.getStyleClass().add("port-danger");
                actions.getChildren().add(suspend);
            }
            if (service && account.canSignIn() && !report.tools().nologin().isEmpty()) {
                Button close = action(t("close its shell"), event -> confirmCloseShell(account));
                if (report.openServices().contains(account)) {
                    close.getStyleClass().add("apps-warn");
                }
                actions.getChildren().add(close);
            }
        }
        if (canRoot()) {
            actions.getChildren().add(action(t("settings"), event -> showSettings(account)));
        }
    }

    /** What a click on the drawing of the account asks for. */
    private AccountReach.Hands reachHands(Account account) {
        return new AccountReach.Hands() {
            @Override
            public void removeKey(AuthorizedKey key) {
                confirmRemoveKey(account, key);
            }

            @Override
            public void lock(boolean lock) {
                confirmLock(account, lock);
            }

            @Override
            public void addKey() {
                showAddKey(account);
            }

            @Override
            public void readAsRoot() {
                UsersScope.this.readAsRoot();
            }

            @Override
            public void settings() {
                showSettings(account);
            }

            @Override
            public void sudo() {
                showSudo(account);
            }

            @Override
            public void leave(com.kubo.model.users.Group group) {
                confirmLeave(account, group);
            }

            @Override
            public void endAll() {
                confirmEndAll(account);
            }
        };
    }

    /** Takes an account out of a group, after asking; its open sessions keep the group until they end. */
    private void confirmLeave(Account account, com.kubo.model.users.Group group) {
        String refusal = Lockout.leaving(report, account, group.name());
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep {0}", group.name()), t(refusal), this::hideOverlay));
            return;
        }
        boolean live = report.activityKnown(account) && report.activity(account.name()).running();
        showOverlay(marked(t("group"), new ConfirmCard(com.kubo.ui.Glyph.Kind.PEOPLE, t("take {0} out of {1}?", account.name(),
                group.name()), live ? t("its open sessions keep {0} until they end", group.name()) : "", null,
                t("take out"), group.asRoot(), done -> act(t("taking {0} out of {1}", account.name(), group.name()),
                () -> service.member(report, account, group.name(), false), true,
                t("{0} left {1}", account.name(), group.name()), done), this::hideOverlay)));
    }

    private boolean canRoot() {
        return previewHands || service != null && service.rootPossible();
    }

    /** Only for the previews: draws what root could do, with no server behind it. */
    private boolean previewHands;

    void handsForPreview() {
        previewHands = true;
        drawChosen();
    }

    /** How a sign in got in: the key's name when it is one of the account's, else how sshd calls it. */
    private String how(Login login) {
        if (!login.key().isEmpty()) {
            Account account = report.account(login.user());
            if (account != null) {
                for (AuthorizedKey key : account.keys()) {
                    if (key.fingerprint().equals(login.key())) {
                        return t("key {0}", key.label());
                    }
                }
            }
            return t("a removed key");
        }
        return switch (login.method()) {
            case "" -> "";
            case "publickey" -> t("a key");
            case "password", "keyboard-interactive/pam" -> t("a password");
            default -> login.method();
        };
    }

    // Sign ins

    private void showFailed(boolean failed) {
        showTab(failed ? Showing.FAILED : Showing.SIGN_INS);
    }

    private void showTab(Showing which) {
        showing = which;
        paintTabs();
        fillLines();
        if (which == Showing.PROCESSES) {
            sample();
            samplePoll.playFromStart();
        } else {
            samplePoll.stop();
        }
    }

    private void paintTabs() {
        for (Button tab : List.of(ownTab, processesTab, failedTab)) {
            tab.getStyleClass().remove("tab-on");
        }
        (switch (showing) {
            case SIGN_INS -> ownTab;
            case PROCESSES -> processesTab;
            case FAILED -> failedTab;
        }).getStyleClass().add("tab-on");
        Account account = board.chosen();
        boolean endable = showing == Showing.PROCESSES && account != null && canRoot()
                && Lockout.endingAll(report, account) == null && report.activityKnown(account)
                && report.activity(account.name()).running();
        if (endable) {
            show(endAllButton);
        } else {
            hide(endAllButton);
        }
    }

    private void fillLines() {
        lines.getChildren().clear();
        switch (showing) {
            case FAILED -> fillFailed();
            case PROCESSES -> fillProcesses();
            default -> fillSignIns();
        }
    }

    private void fillFailed() {
        if (!report.failuresRead()) {
            linesSource.setText("");
            lines.getChildren().add(muted(report.asRoot() ? t("no record") : t("needs root")));
            return;
        }
        Map<String, Integer> names = new HashMap<>();
        for (Login login : report.failures()) {
            names.merge(login.user(), 1, Integer::sum);
        }
        String most = names.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(4).map(entry -> entry.getKey() + " " + entry.getValue())
                .reduce((a, b) -> a + ", " + b).orElse("");
        linesSource.setText(t("{0} in {1}", report.failures().size(), report.signInsFrom().isEmpty()
                ? t("the record") : t(report.signInsFrom())) + (most.isEmpty() ? "" : "  ·  " + t("tried: {0}", most)));
        if (report.failures().isEmpty()) {
            lines.getChildren().add(muted(t("none")));
            return;
        }
        for (Login login : report.failures().subList(0, Math.min(120, report.failures().size()))) {
            lines.getChildren().add(line(String.format("%-18s %-10s %s", stamp(login.at()), login.user(),
                            login.from()),
                    report.account(login.user()) != null ? "journal-error" : "journal-detail"));
        }
    }

    private void fillSignIns() {
        Account account = board.chosen();
        if (account == null) {
            linesSource.setText("");
            return;
        }
        linesSource.setText(report.signInsFrom().isEmpty() ? t("no record")
                : t("{0}, for {1}", t(report.signInsFrom()), account.name()));
        int shown = 0;
        for (Login login : report.logins()) {
            if (login.user().equals(account.name()) && shown < 80) {
                lines.getChildren().add(line(String.format("%-18s %-20s %s", stamp(login.at()),
                        login.from().isEmpty() ? t("at the console") : login.from(), how(login)),
                        "journal-command"));
                shown++;
            }
        }
        if (shown == 0) {
            lines.getChildren().add(muted(report.signInsFrom().isEmpty() ? (report.asRoot() ? t("no record")
                    : t("needs root")) : t("none in two weeks")));
        }
    }

    /** What runs as the account picked: the busiest first, each with its share of a core, measured. */
    private void fillProcesses() {
        Account account = board.chosen();
        if (account == null) {
            linesSource.setText("");
            return;
        }
        if (!report.activityKnown(account)) {
            linesSource.setText("");
            lines.getChildren().add(muted(t("needs root")));
            return;
        }
        com.kubo.model.users.Activity activity = report.activity(account.name());
        boolean measured = running.read() && runningOf.equals(account.name());
        if (!measured) {
            linesSource.setText(summary(activity.processes(), activity.memoryKb(), -1));
            if (!activity.running()) {
                lines.getChildren().add(muted(t("nothing runs as {0}", account.name())));
            }
            return;
        }
        linesSource.setText(summary(running.processes().size(), running.memoryKb(), running.cpu()));
        if (running.processes().isEmpty()) {
            lines.getChildren().add(muted(t("nothing runs as {0}", account.name())));
            return;
        }
        for (com.kubo.model.users.Running.Process process
                : running.processes().subList(0, Math.min(80, running.processes().size()))) {
            lines.getChildren().add(processRow(account, process));
        }
    }

    private static String summary(int processes, long memoryKb, double cpu) {
        String count = processes == 1 ? t("1 process") : t("{0} processes", processes);
        return count + "  ·  " + UsersBoard.memory(memoryKb)
                + (cpu < 0 ? "" : "  ·  " + t("{0} % of a core", String.format(Locale.ROOT, "%.0f", cpu)));
    }

    /** One process: what it runs, its number, its share of a core, its memory, its age, and ending it. */
    private HBox processRow(Account account, com.kubo.model.users.Running.Process process) {
        Label name = new Label(AccountReach.shortCommand(process.command()));
        name.getStyleClass().add("journal-command");
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        name.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        HBox.setHgrow(name, Priority.ALWAYS);
        Label pid = new Label(String.valueOf(process.pid()));
        pid.getStyleClass().add("home-muted");
        pid.setMinWidth(50);
        Color colour = process.cpu() >= 80 ? UsersBoard.RED : process.cpu() >= 30 ? UsersBoard.AMBER : UsersBoard.CYAN;
        javafx.scene.layout.StackPane bar = com.kubo.ui.Parts.bar(process.cpu() / 100, colour, 48);
        Label cpu = new Label(String.format(Locale.ROOT, "%.0f %%", process.cpu()));
        cpu.getStyleClass().add("journal-command");
        cpu.setMinWidth(40);
        cpu.setAlignment(Pos.CENTER_RIGHT);
        Label memory = new Label(UsersBoard.memory(process.memoryKb()));
        memory.getStyleClass().add("journal-command");
        memory.setMinWidth(62);
        memory.setAlignment(Pos.CENTER_RIGHT);
        Label age = new Label(UsersBoard.age(process.seconds()));
        age.getStyleClass().add("home-muted");
        age.setMinWidth(62);
        age.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(10, name, pid, bar, cpu, memory, age);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean may = (service != null || previewHands) && (ownAccount(account) || canRoot())
                && Lockout.endingProcess(report, account, process) == null;
        if (may) {
            Button end = action(t("end"), event -> confirmEndProcess(account, process));
            end.getStyleClass().add("port-danger");
            row.getChildren().add(end);
        } else {
            Region room = new Region();
            room.setMinWidth(30);
            row.getChildren().add(room);
        }
        return row;
    }

    /** Samples the processes of the account picked; one sample at a time. */
    private void sample() {
        Account account = board.chosen();
        if (account == null || service == null || sampling || closed || sampler.isShutdown()
                || !report.activityKnown(account)) {
            return;
        }
        sampling = true;
        samplingPulse.setText(t("measuring"));
        samplingPulse.setRunning(true);
        show(samplingPulse);
        sampler.execute(() -> {
            com.kubo.model.users.Running read;
            try {
                read = service.sample(account);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Sampling the processes of an account failed", e);
                read = com.kubo.model.users.Running.NONE;
            }
            com.kubo.model.users.Running answer = read;
            Platform.runLater(() -> {
                sampling = false;
                samplingPulse.setRunning(false);
                hide(samplingPulse);
                Account now = board.chosen();
                if (closed || now == null || !now.name().equals(account.name())) {
                    return;
                }
                running = answer;
                runningOf = account.name();
                if (showing == Showing.PROCESSES) {
                    fillLines();
                }
            });
        });
    }

    // Changes

    private void switched(UsersBoard.Switch which) {
        switch (which) {
            case READ_AS_ROOT -> readAsRoot();
            case PASSWORDS -> passwordsSwitch();
            case ROOT -> rootSwitch();
        }
    }

    private boolean sshdChangeable() {
        if (!report.sshd().dropIns()) {
            showOverlay(ConfirmCard.refusal(t("not from here"), t("sshd_config does not include sshd_config.d"),
                    this::hideOverlay));
            return false;
        }
        if (!canRoot()) {
            say(false, t("needs root"));
            return false;
        }
        return true;
    }

    private void passwordsSwitch() {
        if (service == null || !sshdChangeable()) {
            return;
        }
        if (report.sshd().passwordsAccepted()) {
            String refusal = Lockout.passwordsOff(report);
            if (refusal != null) {
                showOverlay(pictured(ConfirmCard.refusal(t("keep passwords for now"), refusal, this::hideOverlay),
                        door(false, report.sshd().rootLogin())));
                return;
            }
            List<String> without = report.withoutKeys().stream().map(Account::name).toList();
            String consequence = without.isEmpty() ? "" : t("no key: {0}", String.join(", ", without));
            showOverlay(pictured(marked("ssh", new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("keys only?"), consequence, t("keys only"), t("keys only"), true,
                    done -> sshd("PasswordAuthentication", "no", t("only keys sign in now"), done), this::hideOverlay)),
                    door(false, report.sshd().rootLogin())));
        } else {
            showOverlay(pictured(marked("ssh", new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("accept passwords again?"), "", null, t("accept them"), false,
                    done -> sshd("PasswordAuthentication", "yes", t("passwords accepted"), done),
                    this::hideOverlay)), door(true, report.sshd().rootLogin())));
        }
    }

    /** The SSH door as a change would leave it. */
    private SshDoor door(boolean passwords, String rootLogin) {
        SshDoor door = new SshDoor(report);
        door.show(passwords, rootLogin);
        return door;
    }

    /** A card with the drawing of what it is about on top. */
    private static <T extends javafx.scene.layout.Region> T pictured(T card, Node picture) {
        if (card instanceof com.kubo.ui.KuboCard kubo) {
            kubo.pin(picture);
            kubo.setPrefWidth(Math.max(kubo.getPrefWidth(), 620));
        }
        return card;
    }

    private void rootSwitch() {
        if (service == null || !sshdChangeable()) {
            return;
        }
        showOverlay(rootCard());
    }

    /** How root signs in: the door drawn with root's lines, and the three answers, each previewed under the pointer. */
    private com.kubo.ui.KuboCard rootCard() {
        com.kubo.ui.KuboCard card = new com.kubo.ui.KuboCard(com.kubo.ui.Glyph.Kind.LOCK, com.kubo.ui.KuboCard.AMBER,
                t("how root signs in"), "", this::hideOverlay);
        card.setPrefWidth(620);
        String current = report.sshd().rootLogin();
        SshDoor door = door(report.sshd().passwordsAccepted(), current);
        card.pin(door);
        String refusal = Lockout.rootLoginOff(report);
        Button keyOnly = com.kubo.ui.KuboCard.small(t("key only"), () -> {
            hideOverlay();
            sshd("PermitRootLogin", "prohibit-password", t("root: key only"), trouble -> { });
        });
        Button never = com.kubo.ui.KuboCard.small(t("never"), () -> {
            hideOverlay();
            sshd("PermitRootLogin", "no", t("root: never"), trouble -> { });
        });
        never.setDisable(refusal != null);
        Button password = com.kubo.ui.KuboCard.smallDanger(t("password too"), () -> {
            hideOverlay();
            sshd("PermitRootLogin", "yes", t("root: password"), trouble -> { });
        });
        boolean passwords = report.sshd().passwordsAccepted();
        hover(keyOnly, door, passwords, "prohibit-password", current);
        hover(never, door, passwords, "no", current);
        hover(password, door, passwords, "yes", current);
        HBox choices = new HBox(10, keyOnly, never, password);
        choices.setAlignment(Pos.CENTER_LEFT);
        card.add(choices);
        if (refusal != null) {
            card.add(com.kubo.ui.KuboCard.locked(t("never"), null));
        }
        card.secondary(t("cancel"), this::hideOverlay);
        return card;
    }

    /** Under the pointer, the door drawn as the button would leave it; back as it is when the pointer leaves. */
    private static void hover(Button button, SshDoor door, boolean passwords, String rootLogin, String current) {
        button.setOnMouseEntered(event -> door.show(passwords, rootLogin));
        button.setOnMouseExited(event -> door.show(passwords, current));
    }

    private void readAsRoot() {
        if (!reading) {
            withRoot(this::refresh);
        }
    }

    private void sshd(String key, String value, String done, Consumer<String> answer) {
        withRoot(() -> {
            working(t("changing the ssh server"));
            worker.execute(() -> {
                String trouble;
                try {
                    trouble = service.setSshd(report, key, value);
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    answer.accept(outcome);
                    if (outcome == null) {
                        hideOverlay();
                        say(true, done);
                    } else {
                        say(false, outcome);
                    }
                    refresh();
                });
            });
        });
    }

    private void showAddKey(Account account) {
        if (account == null) {
            return;
        }
        AddKeyCard[] card = new AddKeyCard[1];
        AddKeyCard.Context context = new AddKeyCard.Context(serverHost, kept().canSeal(), report.sshd(),
                report.standing(account.name()));
        card[0] = new AddKeyCard(account, myKeys(), context, this::hideOverlay, new AddKeyCard.Hands() {
            @Override
            public void add(String publicLine) {
                addKey(card[0], account, publicLine);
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

    private GroupsCard groupsCard;

    /** The groups, drawn, and changed from there. */
    private void showGroups() {
        groupsCard = new GroupsCard(report, canRoot(), () -> {
            groupsCard = null;
            hideOverlay();
        }, new GroupsCard.Hands() {
            @Override
            public void member(Account account, com.kubo.model.users.Group group, boolean add) {
                groupMember(account, group, add);
            }

            @Override
            public void create(String name) {
                groupChange(t("making the group {0}", name), () -> service.createGroup(report, name));
            }

            @Override
            public void delete(com.kubo.model.users.Group group) {
                groupChange(t("deleting the group {0}", group.name()),
                        () -> service.deleteGroup(report, group.name()));
            }

            @Override
            public void endAll(Account account) {
                String refusal = Lockout.endingAll(report, account);
                if (refusal != null) {
                    groupsCard.failed(t(refusal));
                    return;
                }
                showOverlayOnTop(endAllCard(account, UsersScope.this::hideTopOverlay));
            }

            @Override
            public void restrict(Account account) {
                if (!account.root()) {
                    showOverlayOnTop(sudoCard(account, UsersScope.this::hideTopOverlay));
                }
            }

            @Override
            public void browse(String start, Consumer<String> chosen) {
                pickFolder(start, chosen);
            }

            @Override
            public void facts(String path, Consumer<com.kubo.model.users.Sharing.Facts> done) {
                if (service == null || worker.isShutdown()) {
                    done.accept(null);
                    return;
                }
                worker.execute(() -> {
                    com.kubo.model.users.Sharing.Facts facts;
                    try {
                        facts = service.folderFacts(path);
                    } catch (RuntimeException e) {
                        facts = null;
                    }
                    com.kubo.model.users.Sharing.Facts read = facts;
                    Platform.runLater(() -> done.accept(read));
                });
            }

            @Override
            public void share(com.kubo.model.users.Sharing sharing, Consumer<String> done) {
                withRoot(() -> worker.execute(() -> {
                    String trouble;
                    try {
                        CommandEntry entry = service.share(report, sharing);
                        trouble = entry.success() ? null : problem(entry);
                    } catch (RuntimeException e) {
                        trouble = reason(e);
                    }
                    String outcome = trouble;
                    Platform.runLater(() -> {
                        done.accept(outcome);
                        if (outcome == null) {
                            refresh();
                        }
                    });
                }));
            }
        });
        showOverlay(groupsCard);
    }

    /**
     * An account put in a group or taken out from the groups card. A group as strong as root is asked about first,
     * over the card; any other changes at once, the card saying it.
     */
    private void groupMember(Account account, com.kubo.model.users.Group group, boolean add) {
        if (!add) {
            String refusal = Lockout.leaving(report, account, group.name());
            if (refusal != null) {
                groupsCard.failed(t(refusal));
                return;
            }
        }
        String what = add ? t("putting {0} in {1}", account.name(), group.name())
                : t("taking {0} out of {1}", account.name(), group.name());
        Supplier<CommandEntry> send = () -> service.member(report, account, group.name(), add);
        if (!group.asRoot()) {
            groupChange(what, send);
            return;
        }
        boolean live = report.activityKnown(account) && report.activity(account.name()).running();
        ConfirmCard card = new ConfirmCard(com.kubo.ui.Glyph.Kind.SHIELD, add
                ? t("put {0} in {1}?", account.name(), group.name())
                : t("take {0} out of {1}?", account.name(), group.name()),
                add ? t("as much as root") : live ? t("its open sessions keep {0} until they end", group.name()) : "",
                add ? account.name() : null, add ? t("put it in") : t("take out"), true, done -> {
                    hideTopOverlay();
                    groupChange(what, send);
                }, this::hideTopOverlay);
        card.setMark(t("group"));
        showOverlayOnTop(card);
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

    /** One change to the groups, as root, said on the card, and the screen read again once it took. */
    private void groupChange(String what, Supplier<CommandEntry> send) {
        GroupsCard card = groupsCard;
        withRoot(() -> {
            working(what);
            if (card != null) {
                card.working(what);
            }
            worker.execute(() -> {
                String trouble;
                try {
                    CommandEntry entry = send.get();
                    trouble = entry.success() ? null : problem(entry);
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    if (card == null) {
                        return;
                    }
                    if (outcome != null) {
                        card.failed(outcome);
                    } else {
                        card.done(what);
                        refresh();
                    }
                });
            });
        });
    }

    /** Only for the previews: the groups card in one of its views, adding to one thing or with one picked. */
    GroupsNet groupsForPreview(boolean groups, String addTo, String picked) {
        showGroups();
        groupsCard.openForPreview(groups, addTo, picked);
        return groupsCard.netForPreview();
    }

    /** Only for the previews: the step that gives a folder to a group, the folder read. */
    void sharingForPreview(String group, String folder, com.kubo.model.users.Sharing.Facts facts) {
        showGroups();
        groupsCard.sharingForPreview(group, folder, facts);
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
                refresh();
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

    private void addKey(AddKeyCard card, Account account, String key) {
            Runnable go = () -> {
                working(t("adding the key to {0}", account.name()));
                worker.execute(() -> {
                    String trouble;
                    try {
                        CommandEntry entry = service.addKey(report, account, key);
                        trouble = entry.success() ? null : problem(entry);
                    } catch (RuntimeException e) {
                        trouble = reason(e);
                    }
                    String outcome = trouble;
                    Platform.runLater(() -> {
                        resting();
                        if (outcome != null) {
                            card.failed(outcome);
                            return;
                        }
                        hideOverlay();
                        refresh();
                        placedKey(account, key);
                    });
                });
            };
            if (ownAccount(account)) {
                go.run();
            } else {
                withRoot(go);
            }
    }

    // The account itself

    /** Its name, password, shell, groups, and deleting it: each change sent on its own, as root. */
    private void showSettings(Account account) {
        if (account == null) {
            return;
        }
        showOverlay(settingsCard(account));
    }

    /** Only for the previews: the settings of an account, on the step that deletes it. */
    void deleteForPreview(String name) {
        AccountCard card = settingsCard(report.account(name));
        card.deleteForPreview();
        showOverlay(card);
    }

    private AccountCard settingsCard(Account account) {
        return new AccountCard(report, account, new AccountCard.Changes() {
            @Override
            public void rename(String newName, boolean moveHome, Consumer<String> done) {
                change(() -> service.rename(report, account, newName, moveHome), done, () -> {
                    hideOverlay();
                    preferred = newName;
                    say(true, t("{0} is {1} now", account.name(), newName));
                });
            }

            @Override
            public void expire(java.time.LocalDate day, Consumer<String> done) {
                change(() -> service.expire(report, account, day), done, null);
            }

            @Override
            public void password(char[] password, Consumer<String> done) {
                change(() -> service.setPassword(account, password), done, null);
            }

            @Override
            public void shell(String shell, Consumer<String> done) {
                change(() -> service.shell(report, account, shell), done, null);
            }

            @Override
            public void group(String group, boolean add, Consumer<String> done) {
                change(() -> service.member(report, account, group, add), done, null);
            }

            @Override
            public void delete(AccountCard.Home home, Consumer<String> done) {
                String stamp = java.time.LocalDateTime.ofInstant(report.now(), report.offset())
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"));
                Supplier<CommandEntry> send = home == AccountCard.Home.ARCHIVE
                        ? () -> service.deleteArchiving(report, account, stamp)
                        : () -> service.delete(report, account, home == AccountCard.Home.REMOVE);
                change(send, done, () -> {
                    hideOverlay();
                    preferred = report.login();
                    say(true, home == AccountCard.Home.ARCHIVE
                            ? t("{0} is deleted, its home is in {1}", account.name(),
                                    com.kubo.users.UserCommands.archiveOf(account.name(), stamp))
                            : t("{0} is deleted", account.name()));
                });
            }
        }, this::hideOverlay);
    }

    /**
     * One change of the account card, as root: the card is told how it went, and the screen reads again.
     *
     * @param after what to do once it took, or null to stay on the card
     */
    private void change(Supplier<CommandEntry> send, Consumer<String> done, Runnable after) {
        withRoot(() -> worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = send.get();
                trouble = entry.success() ? null : problem(entry);
            } catch (RuntimeException e) {
                trouble = reason(e);
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                done.accept(outcome);
                if (outcome == null) {
                    if (after != null) {
                        after.run();
                    }
                    refresh();
                }
            });
        }));
    }

    /** The card for a new account, as the button opens it. */
    public void newAccount() {
        showNewAccount();
    }

    private void showNewAccount() {
        if (service == null) {
            return;
        }
        if (!canRoot()) {
            say(false, t("needs root"));
            return;
        }
        NewAccountCard[] card = new NewAccountCard[1];
        card[0] = new NewAccountCard(report, this::hideOverlay, draft -> withRoot(() -> worker.execute(() -> {
            String trouble;
            boolean keyOnly = draft.password().length == 0;
            try {
                trouble = service.create(report, draft.name(), draft.shell(), draft.password(), draft.sudo());
            } catch (RuntimeException e) {
                trouble = reason(e);
            } finally {
                java.util.Arrays.fill(draft.password(), '\0');
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                if (outcome != null && !outcome.startsWith("the account is made")) {
                    card[0].failed(outcome);
                    return;
                }
                hideOverlay();
                preferred = draft.name();
                // Without a password it signs in with a key only: the key card opens on it as soon as it is read.
                preferredAddKey = keyOnly;
                say(outcome == null, outcome != null ? outcome : t("{0} created", draft.name()));
                refresh();
            });
        })));
        showOverlay(card[0]);
    }

    private void confirmRemoveKey(Account account, AuthorizedKey key) {
        String refusal = Lockout.removingKey(report, account, key);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep this key"), refusal, this::hideOverlay));
            return;
        }
        String expected = account.name();
        showOverlay(marked(t("key"), new ConfirmCard(t("remove {0}?", key.label()), "", expected, t("remove it"), true,
                done -> act(t("removing a key"), () -> service.removeKey(report, account, key),
                        !ownAccount(account), t("key removed"), done), this::hideOverlay)));
    }

    private void confirmLock(Account account, boolean lock) {
        String refusal = lock ? Lockout.locking(report, account) : null;
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep this password"), refusal, this::hideOverlay));
            return;
        }
        showOverlay(marked(t("password"), new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, lock ? t("lock the password of {0}?", account.name())
                : t("unlock the password of {0}?", account.name()),
                lock ? t("keys still work") : "",
                lock ? account.name() : null, lock ? t("lock it") : t("unlock it"), lock,
                done -> act(lock ? t("locking") : t("unlocking"), () -> service.lock(report, account, lock), true,
                        lock ? t("locked") : t("unlocked"), done),
                this::hideOverlay)));
    }

    private void confirmSudo(Account account, boolean give) {
        String refusal = give ? null : Lockout.removingSudo(report, account);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep sudo"), refusal, this::hideOverlay));
            return;
        }
        showOverlay(marked("sudo", new ConfirmCard(com.kubo.ui.Glyph.Kind.SHIELD, give ? t("give sudo to {0}?", account.name())
                : t("take sudo from {0}?", account.name()),
                "",
                account.name(), give ? t("give sudo") : t("take it away"), true,
                done -> act(give ? t("giving sudo") : t("taking sudo away"), () -> service.sudo(report, account, give),
                        true, give ? t("sudo given") : t("sudo taken away"), done),
                this::hideOverlay)));
    }

    /**
     * Suspends an account after asking, with the account drawn as it will be: every way in stopped at it. What runs
     * as it is ended too, unless the toggle is turned off.
     */
    private void confirmSuspend(Account account) {
        String refusal = Lockout.suspending(report, account);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep {0} open", account.name()), t(refusal), this::hideOverlay));
            return;
        }
        com.kubo.model.users.Standing standing = report.standing(account.name());
        AccountReach after = new AccountReach();
        after.preview(report, account, standing.withExpiry(com.kubo.model.users.Standing.Expiry.SUSPENDED,
                java.time.LocalDate.ofEpochDay(com.kubo.model.users.Standing.SUSPENDED_DAY)));
        com.kubo.model.users.Activity activity = report.activity(account.name());
        boolean live = report.activityKnown(account) && activity.running();
        boolean[] end = {live};
        ConfirmCard card = marked(t("account"), new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("suspend {0}?", account.name()),
                t("nothing gets in, keys included"), null, t("suspend it"), true,
                done -> act(t("suspending {0}", account.name()), () -> service.suspend(report, account, end[0]), true,
                        t("{0} is suspended", account.name()), done), this::hideOverlay));
        card.picture(after);
        if (live) {
            card.add(new com.kubo.ui.KuboCard.Toggles<>(List.of(new com.kubo.ui.KuboCard.Option<>("end",
                    com.kubo.ui.Glyph.Kind.CROSS, t("end what runs"), activity.processes() == 1
                    ? t("1 process") : t("{0} processes", activity.processes()), com.kubo.ui.KuboCard.RED)),
                    List.of("end"), (value, on) -> end[0] = on));
        }
        card.add(com.kubo.ui.KuboCard.typedGuard(account.name(), card.primaryButton()));
        showOverlay(card);
    }

    /** Lifts a suspension after asking, the account drawn as it will be: open again. */
    private void confirmResume(Account account) {
        com.kubo.model.users.Standing standing = report.standing(account.name());
        AccountReach after = new AccountReach();
        after.preview(report, account, standing.withExpiry(com.kubo.model.users.Standing.Expiry.NEVER, null));
        ConfirmCard card = marked(t("account"), new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("let {0} in again?", account.name()), "",
                null, t("let in"), false, done -> act(t("letting {0} in", account.name()),
                () -> service.resume(report, account), true, t("{0} is open again", account.name()), done),
                this::hideOverlay));
        card.picture(after);
        showOverlay(card);
    }

    /** Ends everything that runs as an account, after asking. */
    private void confirmEndAll(Account account) {
        if (account == null) {
            return;
        }
        String refusal = Lockout.endingAll(report, account);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep what runs"), t(refusal), this::hideOverlay));
            return;
        }
        showOverlay(endAllCard(account, this::hideOverlay));
    }

    private ConfirmCard endAllCard(Account account, Runnable close) {
        int count = report.activity(account.name()).processes();
        ConfirmCard card = new ConfirmCard(com.kubo.ui.Glyph.Kind.CROSS, t("end everything {0} runs?",
                account.name()), count == 1 ? t("1 process") : t("{0} processes", count), account.name(),
                t("end them"), true, done -> act(t("ending what {0} runs", account.name()),
                () -> service.endAll(report, account), true, t("nothing runs as {0} now", account.name()), trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        close.run();
                    }
                }), close);
        card.setMark(t("process"));
        return card;
    }

    /** Ends one process, after asking. */
    private void confirmEndProcess(Account account, com.kubo.model.users.Running.Process process) {
        String refusal = Lockout.endingProcess(report, account, process);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep it running"), t(refusal), this::hideOverlay));
            return;
        }
        showOverlay(marked(t("process"), new ConfirmCard(com.kubo.ui.Glyph.Kind.CROSS, t("end {0}?",
                AccountReach.shortCommand(process.command())), "pid " + process.pid(), null, t("end it"), true,
                done -> act(t("ending {0}", process.pid()), () -> service.endProcess(report, account, process),
                        !ownAccount(account), t("{0} ended", process.pid()), trouble -> {
                            done.accept(trouble);
                            if (trouble == null) {
                                running = com.kubo.model.users.Running.NONE;
                                sample();
                            }
                        }), this::hideOverlay)));
    }

    /** Gives a service the shell that refuses every session, after asking. */
    private void confirmCloseShell(Account account) {
        String nologin = report.tools().nologin();
        String refusal = Lockout.shell(report, account, nologin);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal(t("keep its shell"), t(refusal), this::hideOverlay));
            return;
        }
        showOverlay(marked(t("account"), new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("close the shell of {0}?", account.name()),
                account.shellShown() + "  →  " + nologin, null, t("close it"), true,
                done -> act(t("closing the shell of {0}", account.name()),
                        () -> service.shell(report, account, nologin), true,
                        t("{0} has no shell now", account.name()), done), this::hideOverlay)));
    }

    /** What sudo does for an account, drawn and changed. */
    private void showSudo(Account account) {
        if (account == null || account.root()) {
            return;
        }
        showOverlay(sudoCard(account, this::hideOverlay));
    }

    /** @param close puts the card away: the whole overlay, or only what lies over the groups. */
    private SudoCard sudoCard(Account account, Runnable close) {
        return new SudoCard(report, account, close, (everything, rule, done) -> withRoot(() ->
                worker.execute(() -> {
                    String trouble = null;
                    try {
                        if (everything != null) {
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
                            refresh();
                        }
                    });
                })));
    }

    /** One change, as root when it needs to be; the card that asked is told how it went. */
    private void act(String what, Supplier<CommandEntry> send, boolean root, String done, Consumer<String> card) {
        Runnable go = () -> {
            working(what);
            worker.execute(() -> {
                String trouble;
                try {
                    CommandEntry entry = send.get();
                    trouble = entry.success() ? null : problem(entry);
                } catch (RuntimeException e) {
                    trouble = reason(e);
                }
                String outcome = trouble;
                Platform.runLater(() -> {
                    resting();
                    card.accept(outcome);
                    if (outcome == null) {
                        hideOverlay();
                        say(true, done);
                        refresh();
                    }
                });
            });
        };
        if (root) {
            withRoot(go);
        } else {
            go.run();
        }
    }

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

    // The menu

    private void hideMenu() {
        if (menu != null) {
            menu.hide();
            menu = null;
        }
    }

    private void showMenu(Account account, double[] at) {
        hideMenu();
        List<MenuItem> items = new ArrayList<>();
        if (canChangeKeys(account)) {
            items.add(item(t("add a key…"), () -> showAddKey(account)));
        }
        if (canRoot() && account.password() == Account.Password.LOCKED) {
            items.add(item(t("unlock its password…"), () -> confirmLock(account, false)));
        } else if (canRoot() && Lockout.locking(report, account) == null
                && (account.password() == Account.Password.SET || account.password() == Account.Password.EMPTY)) {
            items.add(item(t("lock its password…"), () -> confirmLock(account, true)));
        }
        if (canRoot() && !account.root() && !report.sudoGroup().isEmpty()) {
            if (account.sudo() && Lockout.removingSudo(report, account) == null) {
                MenuItem take = item(t("take sudo away…"), () -> confirmSudo(account, false));
                take.getStyleClass().add("redis-menu-danger");
                items.add(take);
            } else if (!account.sudo() && account.canSignIn()) {
                items.add(item(t("give sudo…"), () -> confirmSudo(account, true)));
            }
        }
        if (canRoot() && !account.root()) {
            items.add(item(t("sudo…"), () -> showSudo(account)));
            if (report.standing(account.name()).expiry() == com.kubo.model.users.Standing.Expiry.SUSPENDED) {
                items.add(item(t("let in again…"), () -> confirmResume(account)));
            } else if (Lockout.suspending(report, account) == null) {
                MenuItem suspend = item(t("suspend…"), () -> confirmSuspend(account));
                suspend.getStyleClass().add("redis-menu-danger");
                items.add(suspend);
            }
            if (report.activityKnown(account) && report.activity(account.name()).running()
                    && Lockout.endingAll(report, account) == null) {
                MenuItem end = item(t("end what it runs…"), () -> confirmEndAll(account));
                end.getStyleClass().add("redis-menu-danger");
                items.add(end);
            }
            if (report.service(account) && account.canSignIn() && !report.tools().nologin().isEmpty()) {
                items.add(item(t("close its shell…"), () -> confirmCloseShell(account)));
            }
        }
        if (canRoot()) {
            items.add(item(t("settings…"), () -> showSettings(account)));
        }
        items.add(new SeparatorMenuItem());
        items.add(item(t("its sign ins"), () -> showTab(Showing.SIGN_INS)));
        items.add(item(t("its processes"), () -> showTab(Showing.PROCESSES)));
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

    private String stamp(Instant at) {
        return LocalDateTime.ofInstant(at, report.offset()).format(WHEN).toLowerCase(Locale.ROOT).replace(".", "");
    }

    /** A confirmation with the word its head block says, rather than the one its sign gives. */
    private static ConfirmCard marked(String word, ConfirmCard card) {
        card.setMark(word);
        return card;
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
        hideTopOverlay();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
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

    static Button action(String text, EventHandler<ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (handler != null) {
            button.setOnAction(handler);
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

    private static Label line(String text, String style) {
        Label row = new Label(text);
        row.getStyleClass().add(style);
        row.setMinWidth(0);
        row.setWrapText(true);
        row.setMinHeight(Region.USE_PREF_SIZE);
        return row;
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

    private static String problem(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text == null || text.isBlank() ? "failed"
                : text.strip().lines().findFirst().orElse("it failed");
    }

    private static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    // Previews

    void pickForPreview(String name) {
        board.choose(name);
        drawChosen();
        fillLines();
    }

    void failedForPreview() {
        showFailed(true);
    }

    /** Only for the previews: the processes tab, with a sample as the server would give it. */
    void processesForPreview(String sample) {
        showing = Showing.PROCESSES;
        running = com.kubo.users.UserCommands.running(sample);
        runningOf = board.chosen() == null ? "" : board.chosen().name();
        paintTabs();
        fillLines();
    }

    void sudoForPreview(String name, String added) {
        SudoCard card = sudoCard(report.account(name), this::hideOverlay);
        if (added != null) {
            card.addForPreview(added);
        }
        card.flowForPreview().freeze(1.2);
        showOverlay(card);
    }

    void suspendForPreview(String name) {
        confirmSuspend(report.account(name));
    }

    void leaveForPreview(String name, String group) {
        confirmLeave(report.account(name), report.group(group));
    }

    AccountReach reachForPreview() {
        return reachMap;
    }

    UsersBoard board() {
        return board;
    }

    void addKeyForPreview(String name, String text, java.util.List<com.kubo.keys.KeyRing.Entry> mine) {
        AddKeyCard card = previewKeyCard(name, mine);
        card.fillForPreview(text);
        card.routeForPreview().freeze(1.3);
        showOverlay(card);
    }

    /** Only for the previews: a new key, kept by Kubo, or written to a folder with or without a passphrase. */
    void makeKeyForPreview(String name, String folder, boolean locked) {
        AddKeyCard card = previewKeyCard(name, java.util.List.of());
        if (folder != null) {
            card.folderForPreview(folder, locked);
        }
        card.routeForPreview().freeze(1.3);
        showOverlay(card);
    }

    private AddKeyCard previewKeyCard(String name, java.util.List<com.kubo.keys.KeyRing.Entry> mine) {
        return new AddKeyCard(report.account(name), mine,
                new AddKeyCard.Context("203.0.113.10", true, report.sshd(), report.standing(name)),
                this::hideOverlay,
                new AddKeyCard.Hands() {
                    @Override
                    public void add(String publicLine) {
                    }

                    @Override
                    public void make(AddKeyCard.Making making) {
                        AddKeyCard.wipe(making.passphrase());
                    }
                });
    }

    void settingsForPreview(String name) {
        showSettings(report.account(name));
    }

    void newAccountForPreview() {
        showOverlay(new NewAccountCard(report, this::hideOverlay, draft -> { }));
    }

    void passwordsForPreview() {
        List<String> without = report.withoutKeys().stream().map(Account::name).toList();
        SshDoor door = door(false, report.sshd().rootLogin());
        door.freeze(1.4);
        showOverlay(pictured(marked("ssh", new ConfirmCard(com.kubo.ui.Glyph.Kind.LOCK, t("keys only?"), without.isEmpty() ? "" : t("no key: {0}",
                String.join(", ", without)), t("keys only"), t("keys only"), true, done -> { }, this::hideOverlay)), door));
    }

    void rootForPreview() {
        com.kubo.ui.KuboCard card = rootCard();
        if (card.pinnedPicture() instanceof SshDoor door) {
            door.show(report.sshd().passwordsAccepted(), "yes");
            door.freeze(1.4);
        }
        showOverlay(card);
    }
}
