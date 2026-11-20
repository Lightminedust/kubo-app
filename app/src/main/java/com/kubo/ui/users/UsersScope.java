package com.kubo.ui.users;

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
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH);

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
    private final Button addKeyButton = action("add key", event -> showAddKey(board.chosen()));
    private final Label statusMode = new Label("users");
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

    private final VBox lines = new VBox(1);
    private ScrollPane linesScroll;
    private final Label linesSource = new Label();
    private final Button ownTab = action("this account", event -> showFailed(false));
    private final Button failedTab = action("failed", event -> showFailed(true));
    private boolean showingFailed;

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
            drawChosen();
            fillLines();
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
        RootSession.elevatedProperty().removeListener(rootWatch);
        RootSession.elevatedProperty().addListener(rootWatch);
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
            say(true, "the key signs in as " + account.name() + " now");
            return;
        }
        com.kubo.keys.KeyRing.Entry mine = ring.byFingerprint(fingerprint);
        if (mine == null) {
            say(true, "the key signs in as " + account.name() + " now");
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
            say(true, mine.name() + " signs in as " + account.name() + " now");
            return;
        }
        say(true, mine.name() + " signs in as " + account.name() + " now. kubo can use it for this server "
                + "instead of " + (saved.auth() == com.kubo.connection.SavedSession.Auth.KEY ? "the key it uses"
                : "the password") + ".");
        Button use = action("sign in with it from now on", event -> {
            try {
                sessions.useKey(saved.id(), mine.privateFile());
                say(true, "the next connection to " + serverHost + " signs in with " + mine.name()
                        + (mine.protection().equals("passphrase") ? ": its passphrase is asked then" : ""));
            } catch (java.io.IOException | RuntimeException e) {
                say(false, "the saved session could not be changed: " + e.getMessage());
            }
            hide(offer);
        });
        use.getStyleClass().add("apps-lit");
        Button no = action("not now", event -> hide(offer));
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
        RootSession.elevatedProperty().removeListener(rootWatch);
        poll.stop();
        board.stop();
        hideMenu();
        worker.shutdownNow();
    }

    // Building

    private VBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label("users");
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText("accounts, keys and the ssh door");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");

        Button reread = action("re-read", event -> refresh());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        readingPulse.setRunning(false);
        hide(readingPulse);
        Button create = action("new account", event -> showNewAccount());
        HBox row = new HBox(18, reread, create, addKeyButton, gap, readingPulse, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    private HBox buildBody() {
        ScrollPane boardScroll = scroll(board);
        boardScroll.setFitToHeight(true);
        Tile boardTile = new Tile("accounts", boardScroll).accent("tile-cyan");
        boardTile.setMinWidth(600);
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
        accountTile = new Tile("account", columnScroll).accent("tile-violet");
        accountTile.setMinHeight(220);

        linesSource.getStyleClass().add("home-muted");
        HBox tabs = new HBox(16, ownTab, failedTab);
        tabs.setAlignment(Pos.CENTER_LEFT);
        linesScroll = scroll(lines);
        // Small by its nature: the room left under the account is what it fills.
        linesScroll.setPrefViewportHeight(120);
        VBox.setVgrow(linesScroll, Priority.ALWAYS);
        VBox linesBox = new VBox(8, tabs, linesSource, linesScroll);
        Tile linesTile = new Tile("sign ins", linesBox).accent("tile-green");
        linesTile.setMinHeight(170);
        VBox.setVgrow(linesTile, Priority.ALWAYS);

        VBox right = new VBox(18, accountTile, linesTile);
        right.setMinWidth(360);
        right.setPrefWidth(440);
        right.setMaxWidth(480);

        HBox body = new HBox(18, boardTile, right);
        body.getStyleClass().add("tiles");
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
            board.setEmpty(read.notes().isEmpty() ? "no account read" : read.notes().get(0));
        }
        drawHeader();
        drawStatus();
        drawChosen();
        fillLines();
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
        parts.add(people + (people == 1 ? " account signs in" : " accounts sign in"));
        long keys = report.accounts().stream().mapToLong(account -> account.keys().size()).sum();
        parts.add(keys + (keys == 1 ? " key" : " keys"));
        if (report.failuresRead()) {
            parts.add(report.failuresSince(report.now().minus(java.time.Duration.ofDays(1))) + " failed in 24 h");
        }
        tally.setText(String.join("  ·  ", parts));
        addKeyButton.setDisable(board.chosen() == null || !canChangeKeys(board.chosen()));
    }

    private void drawStatus() {
        long empty = report.accounts().stream().filter(account -> account.canSignIn()
                && account.password() == Account.Password.EMPTY).count();
        String mode;
        String message;
        if (empty > 0 && report.sshd().passwordsAccepted()) {
            mode = "open";
            message = empty + (empty == 1 ? " account signs in" : " accounts sign in") + " with no password at all";
        } else if (report.sshd().readable() && report.sshd().passwordsAccepted()) {
            mode = "passwords";
            message = "the ssh server accepts passwords: a guessed one gets in";
        } else if (!report.notes().isEmpty()) {
            mode = "note";
            message = report.notes().get(0);
        } else {
            mode = "users";
            message = report.sshd().readable() ? "keys only: a password alone gets nobody in" : "";
        }
        statusMode.setText(mode);
        statusMode.getStyleClass().setAll("label", "status-mode", mode.equals("users") ? "status-mode-ok"
                : mode.equals("open") ? "status-mode-error" : "status-mode-busy");
        statusMessage.setText(message);
        sshFact.setText(report.sshd().readable() ? "ssh :" + report.sshd().port() : "");
        readLabel.setText(everRead ? "read " + LocalTime.now().format(CLOCK) : "");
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
        return service != null && account.canSignIn() && (ownAccount(account) || service.rootPossible());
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
            facts.getChildren().add(muted(everRead ? "pick an account" : "reading"));
            return;
        }
        accountTile.setTag(account.root() ? "root" : "uid " + account.uid());

        Label initial = new Label(account.name().substring(0, 1).toUpperCase(Locale.ROOT));
        Color colour = UsersBoard.colour(account);
        initial.setStyle("-fx-text-fill: " + hex(colour) + "; -fx-border-color: " + hex(colour)
                + "; -fx-border-radius: 5; -fx-padding: 0 7 0 7; -fx-font-weight: bold;");
        Label name = new Label(account.name() + (ownAccount(account) ? "  (you)" : ""));
        name.getStyleClass().add("fetch-host");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label state = new Label(account.canSignIn() ? "● can sign in" : "● cannot sign in");
        state.getStyleClass().add(account.canSignIn() ? "journal-ok" : "port-what");
        state.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(10, initial, name, gap, state);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 0, 4, 0));
        facts.getChildren().add(head);

        facts.getChildren().add(fact("signs in", signsIn(account), account.canSignIn()
                && account.keys().isEmpty() && report.sshd().passwordsAccepted() ? "fetch-note" : "fetch-value"));
        drawPassword(account);
        drawSudo(account);
        if (account.docker()) {
            facts.getChildren().add(fact("docker", "in the docker group: it can do what root can, through docker",
                    "fetch-note"));
        }
        facts.getChildren().add(fact("home", account.home(), "port-quiet"));
        drawKeys(account);
        Instant last = Account.lastOf(account.name(), report.logins());
        String from = "";
        for (Login login : report.logins()) {
            if (login.user().equals(account.name()) && login.ok() && login.at().equals(last)) {
                from = login.from();
            }
        }
        facts.getChildren().add(fact("last in", last == null ? "no sign in in the record"
                : stamp(last) + (from.isEmpty() ? "" : "  ·  from " + from), last == null ? "port-quiet" : "fetch-value"));

        if (canChangeKeys(account)) {
            Button add = action("add key", event -> showAddKey(account));
            add.getStyleClass().add("apps-lit");
            actions.getChildren().add(add);
        }
        if (canRoot()) {
            actions.getChildren().add(action("settings", event -> showSettings(account)));
        }
        if (service == null) {
            actions.getChildren().add(muted("nothing to change in a preview"));
        }
    }

    private String signsIn(Account account) {
        if (!account.canSignIn()) {
            return "it cannot: its shell is " + account.shellShown();
        }
        boolean passwords = report.sshd().passwordsAccepted() && account.password() == Account.Password.SET
                || account.password() == Account.Password.EMPTY;
        boolean keys = !account.keys().isEmpty();
        if (account.root()) {
            String root = report.sshd().rootLogin().toLowerCase(Locale.ROOT);
            if (root.equals("no")) {
                return "never over ssh: the server refuses root";
            }
            if (!root.equals("yes")) {
                return keys ? "with a key only" : "not over ssh: root has no key, and passwords are refused for it";
            }
        }
        if (!account.keysReadable()) {
            return passwords ? "with a password, and maybe a key: root reads its keys" : "root reads its keys";
        }
        if (keys && passwords) {
            return "with a key or a password";
        }
        if (keys) {
            return "with a key";
        }
        return passwords ? "with a password only" : "it cannot: no key, and no password accepted";
    }

    private void drawPassword(Account account) {
        Button trailing = null;
        String text;
        String style;
        switch (account.password()) {
            case SET -> {
                text = "set";
                style = "fetch-value";
                if (canRoot() && Lockout.locking(report, account) == null) {
                    trailing = action("lock", event -> confirmLock(account, true));
                }
            }
            case LOCKED -> {
                text = "locked: no password works, keys still do";
                style = "port-quiet";
                if (canRoot()) {
                    trailing = action("unlock", event -> confirmLock(account, false));
                }
            }
            case EMPTY -> {
                text = "empty: no password is asked";
                style = "port-alert";
                if (canRoot() && Lockout.locking(report, account) == null) {
                    trailing = action("lock", event -> confirmLock(account, true));
                    trailing.getStyleClass().add("apps-warn");
                }
            }
            default -> {
                text = "root reads it";
                style = "port-quiet";
                if (service != null && service.rootPossible() && !rootOn()) {
                    trailing = readAsRootButton();
                }
            }
        }
        facts.getChildren().add(fact("password", text, style, trailing));
    }

    private boolean canRoot() {
        return service != null && service.rootPossible();
    }

    private void drawSudo(Account account) {
        if (account.root()) {
            return;
        }
        Button trailing = null;
        if (canRoot() && !report.sudoGroup().isEmpty()) {
            if (account.sudo() && Lockout.removingSudo(report, account) == null) {
                trailing = action("take away", event -> confirmSudo(account, false));
            } else if (!account.sudo() && account.canSignIn()) {
                trailing = action("give", event -> confirmSudo(account, true));
            }
        }
        facts.getChildren().add(fact("sudo", account.sudo() ? "yes: it can become root" : "no",
                account.sudo() ? "fetch-note" : "port-quiet", trailing));
    }

    private void drawKeys(Account account) {
        if (!account.keysReadable()) {
            Button read = service != null && service.rootPossible() && !rootOn()
                    ? readAsRootButton() : null;
            facts.getChildren().add(fact("keys", "its key file is closed to this account", "port-quiet", read));
            return;
        }
        if (account.keys().isEmpty()) {
            Button add = canChangeKeys(account) ? action("add", event -> showAddKey(account)) : null;
            if (add != null) {
                add.getStyleClass().add("apps-warn");
            }
            facts.getChildren().add(fact("keys", "none", "fetch-note", add));
            return;
        }
        boolean first = true;
        for (AuthorizedKey key : account.keys()) {
            boolean session = ownAccount(account) && key.fingerprint().equals(report.sessionKey());
            Node trailing;
            if (session) {
                Label you = new Label("in use");
                javafx.scene.control.Tooltip.install(you, new javafx.scene.control.Tooltip(
                        "this session signed in with it: it cannot be removed from here"));
                you.getStyleClass().add("journal-ok");
                you.setMinWidth(Region.USE_PREF_SIZE);
                trailing = you;
            } else if (canChangeKeys(account)) {
                Button remove = action("remove", event -> confirmRemoveKey(account, key));
                remove.getStyleClass().add("port-danger");
                trailing = remove;
            } else {
                trailing = null;
            }
            String type = key.type().startsWith("ssh-") ? key.type().substring(4) : key.type();
            String print = key.fingerprint().length() > 27 ? key.fingerprint().substring(0, 26) + "…"
                    : key.fingerprint();
            String text = key.label() + "\n" + type + "  " + print
                    + (key.options().isEmpty() ? "" : "\nonly " + key.options()) + used(account, key);
            facts.getChildren().add(fact(first ? "keys" : "", text, "fetch-value", trailing));
            first = false;
        }
    }

    /** When the key last signed in, a line under it; only sshd's log knows which key a session used. */
    private String used(Account account, AuthorizedKey key) {
        if (!report.signInsFrom().equals("sshd's log")) {
            return "";
        }
        Instant used = Account.lastUse(account.name(), key.fingerprint(), report.logins());
        return used == null ? "\nnot used in two weeks"
                : "\nlast used " + UsersBoard.ago(java.time.Duration.between(used, report.now()));
    }

    /** How a sign in got in: the key's name when it is one of the account's, else how sshd calls it. */
    private String how(Login login) {
        if (!login.key().isEmpty()) {
            Account account = report.account(login.user());
            if (account != null) {
                for (AuthorizedKey key : account.keys()) {
                    if (key.fingerprint().equals(login.key())) {
                        return "key " + key.label();
                    }
                }
            }
            return "a key not in its file now";
        }
        return switch (login.method()) {
            case "" -> "";
            case "publickey" -> "a key";
            case "password", "keyboard-interactive/pam" -> "a password";
            default -> login.method();
        };
    }

    // Sign ins

    private void showFailed(boolean failed) {
        showingFailed = failed;
        paintTabs();
        fillLines();
    }

    private void paintTabs() {
        ownTab.getStyleClass().remove("tab-on");
        failedTab.getStyleClass().remove("tab-on");
        (showingFailed ? failedTab : ownTab).getStyleClass().add("tab-on");
    }

    private void fillLines() {
        lines.getChildren().clear();
        if (showingFailed) {
            if (!report.failuresRead()) {
                linesSource.setText("");
                lines.getChildren().add(muted(report.asRoot()
                        ? "this server keeps no record of failed sign ins: no sshd log kubo can find, no lastb"
                        : "failed sign ins are root's to read: turn on root"));
                return;
            }
            Map<String, Integer> names = new HashMap<>();
            for (Login login : report.failures()) {
                names.merge(login.user(), 1, Integer::sum);
            }
            String most = names.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(4).map(entry -> entry.getKey() + " " + entry.getValue())
                    .reduce((a, b) -> a + ", " + b).orElse("");
            linesSource.setText(report.failures().size() + " in " + (report.signInsFrom().isEmpty() ? "the record"
                    : report.signInsFrom()) + (most.isEmpty() ? "" : "  ·  tried: " + most));
            if (report.failures().isEmpty()) {
                lines.getChildren().add(muted("no failed sign in in the record"));
                return;
            }
            for (Login login : report.failures().subList(0, Math.min(120, report.failures().size()))) {
                lines.getChildren().add(line(String.format("%-18s %-10s %s", stamp(login.at()), login.user(),
                                login.from()),
                        report.account(login.user()) != null ? "journal-error" : "journal-detail"));
            }
            return;
        }
        Account account = board.chosen();
        if (account == null) {
            linesSource.setText("");
            return;
        }
        linesSource.setText(report.signInsFrom().isEmpty() ? "no record of sign ins on this server"
                : report.signInsFrom() + ", for " + account.name());
        int shown = 0;
        for (Login login : report.logins()) {
            if (login.user().equals(account.name()) && shown < 80) {
                lines.getChildren().add(line(String.format("%-18s %-20s %s", stamp(login.at()),
                        login.from().isEmpty() ? "at the console" : "from " + login.from(), how(login)),
                        "journal-command"));
                shown++;
            }
        }
        if (shown == 0) {
            lines.getChildren().add(muted(report.signInsFrom().isEmpty() ? (report.asRoot()
                    ? "no sshd log kubo can read, and last has nothing" : "turn on root to read sshd's log")
                    : "no sign in in two weeks"));
        }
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
            showOverlay(ConfirmCard.refusal("not from here", "this server's sshd_config does not read "
                    + "/etc/ssh/sshd_config.d, so kubo has nowhere safe to write. change it by hand.", this::hideOverlay));
            return false;
        }
        if (!canRoot()) {
            say(false, "this needs root, and this account cannot become root here");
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
                showOverlay(ConfirmCard.refusal("keep passwords for now", refusal, this::hideOverlay));
                return;
            }
            List<String> without = report.withoutKeys().stream().map(Account::name).toList();
            String consequence = "only a key will sign in from then on. guessing a password stops working for "
                    + "everybody." + (without.isEmpty() ? "" : " " + String.join(", ", without)
                    + (without.size() == 1 ? " has" : " have") + " no key and will not get in.")
                    + " the sessions open now stay open.";
            showOverlay(new ConfirmCard("keys only?", consequence, "keys only", "keys only", true,
                    done -> sshd("PasswordAuthentication", "no", "only keys sign in now", done), this::hideOverlay));
        } else {
            showOverlay(new ConfirmCard("accept passwords again?", "anybody who knows or guesses a password can "
                    + "sign in with it again.", null, "accept them", false,
                    done -> sshd("PasswordAuthentication", "yes", "passwords are accepted again", done),
                    this::hideOverlay));
        }
    }

    private void rootSwitch() {
        if (service == null || !sshdChangeable()) {
            return;
        }
        Label title = new Label("how root signs in");
        title.getStyleClass().add("fetch-host");
        Label now = new Label(report.sshd().rootWords());
        now.getStyleClass().add("home-muted");
        String refusal = Lockout.rootLoginOff(report);
        Button keyOnly = action("with a key only", event -> {
            hideOverlay();
            sshd("PermitRootLogin", "prohibit-password", "root signs in with a key only", trouble -> { });
        });
        Button never = action("never", event -> {
            hideOverlay();
            sshd("PermitRootLogin", "no", "root cannot sign in over ssh any more", trouble -> { });
        });
        never.setDisable(refusal != null);
        Button password = action("with a password too", event -> {
            hideOverlay();
            sshd("PermitRootLogin", "yes", "root signs in with a password again", trouble -> { });
        });
        password.getStyleClass().add("port-danger");
        Button cancel = action("cancel", event -> hideOverlay());
        HBox choices = new HBox(18, keyOnly, never, password);
        Label note = new Label(refusal != null ? "never is not offered: this session is root."
                : "a person signs in as themselves and becomes root with sudo: root needs no door of its own.");
        note.getStyleClass().add(refusal != null ? "fetch-note" : "home-muted");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        VBox card = new VBox(14, title, now, choices, note, new HBox(gap, cancel));
        card.getStyleClass().addAll("float-card", "redis-help");
        card.setPadding(new Insets(22, 26, 20, 26));
        card.setPrefWidth(500);
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        showOverlay(card);
    }

    /** "read as root", or while a reading is on its way, a word saying so that cannot be clicked twice. */
    private Button readAsRootButton() {
        if (reading) {
            Button busy = action("reading…", null);
            busy.setDisable(true);
            return busy;
        }
        return action("read as root", event -> readAsRoot());
    }

    private void readAsRoot() {
        if (!reading) {
            withRoot(this::refresh);
        }
    }

    private void sshd(String key, String value, String done, Consumer<String> answer) {
        withRoot(() -> {
            working("changing the ssh server");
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
                        say(true, done + ". the sessions open now are untouched");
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
        card[0] = new AddKeyCard(account, myKeys(), this::hideOverlay, key -> {
            Runnable go = () -> {
                working("adding a key to " + account.name());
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
                            card[0].failed(outcome);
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
        });
        showOverlay(card[0]);
    }

    // The account itself

    /** Its name, password, shell, groups, and deleting it: each change sent on its own, as root. */
    private void showSettings(Account account) {
        if (account == null) {
            return;
        }
        showOverlay(new AccountCard(report, account, new AccountCard.Changes() {
            @Override
            public void rename(String newName, boolean moveHome, Consumer<String> done) {
                change(() -> service.rename(report, account, newName, moveHome), done, () -> {
                    hideOverlay();
                    preferred = newName;
                    say(true, account.name() + " is " + newName + " now");
                });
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
            public void delete(boolean removeHome, Consumer<String> done) {
                change(() -> service.delete(report, account, removeHome), done, () -> {
                    hideOverlay();
                    preferred = report.login();
                    say(true, account.name() + " is deleted");
                });
            }
        }, this::hideOverlay));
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
            say(false, "making an account needs root, and this account cannot become root here");
            return;
        }
        NewAccountCard[] card = new NewAccountCard[1];
        card[0] = new NewAccountCard(report, this::hideOverlay, draft -> withRoot(() -> worker.execute(() -> {
            String trouble;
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
                say(outcome == null, outcome != null ? outcome : draft.name() + " is made. add a key so it can "
                        + "sign in" + (draft.password().length == 0 ? ": it has no password" : ""));
                refresh();
            });
        })));
        showOverlay(card[0]);
    }

    private void confirmRemoveKey(Account account, AuthorizedKey key) {
        String refusal = Lockout.removingKey(report, account, key);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal("keep this key", refusal, this::hideOverlay));
            return;
        }
        String expected = account.name();
        showOverlay(new ConfirmCard("remove " + key.label() + "?", "it stops signing in as " + account.name()
                + ". whoever holds its private half is shut out, and any session they have open stays open.",
                expected, "remove it", true, done -> act("removing a key", () -> service.removeKey(report, account, key),
                        !ownAccount(account), "the key is gone from " + account.name(), done), this::hideOverlay));
    }

    private void confirmLock(Account account, boolean lock) {
        String refusal = lock ? Lockout.locking(report, account) : null;
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal("keep this password", refusal, this::hideOverlay));
            return;
        }
        showOverlay(new ConfirmCard((lock ? "lock the password of " : "unlock the password of ") + account.name() + "?",
                lock ? "no password signs in as " + account.name() + " any more. its keys still do."
                        : "its password works again, where the ssh server accepts passwords.",
                lock ? account.name() : null, lock ? "lock it" : "unlock it", lock,
                done -> act(lock ? "locking" : "unlocking", () -> service.lock(report, account, lock), true,
                        account.name() + (lock ? "'s password is locked" : "'s password works again"), done),
                this::hideOverlay));
    }

    private void confirmSudo(Account account, boolean give) {
        String refusal = give ? null : Lockout.removingSudo(report, account);
        if (refusal != null) {
            showOverlay(ConfirmCard.refusal("keep sudo", refusal, this::hideOverlay));
            return;
        }
        showOverlay(new ConfirmCard((give ? "give sudo to " : "take sudo from ") + account.name() + "?",
                give ? account.name() + " can become root with its own password, and do anything on this server."
                        : account.name() + " cannot become root any more. its next sign in shows it.",
                account.name(), give ? "give sudo" : "take it away", true,
                done -> act(give ? "giving sudo" : "taking sudo away", () -> service.sudo(report, account, give), true,
                        account.name() + (give ? " can use sudo now" : " cannot use sudo any more"), done),
                this::hideOverlay));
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
            say(false, "this needs root, and this account cannot become root on this server");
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

    private BiConsumer<Privilege.Command, Consumer<Boolean>> verification() {
        return (command, done) -> {
            if (service == null || worker.isShutdown()) {
                done.accept(false);
                return;
            }
            worker.execute(() -> {
                CommandEntry entry = service.verify(command);
                Platform.runLater(() -> done.accept(entry.success()));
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
            items.add(item("add a key…", () -> showAddKey(account)));
        }
        if (canRoot() && account.password() == Account.Password.LOCKED) {
            items.add(item("unlock its password…", () -> confirmLock(account, false)));
        } else if (canRoot() && Lockout.locking(report, account) == null
                && (account.password() == Account.Password.SET || account.password() == Account.Password.EMPTY)) {
            items.add(item("lock its password…", () -> confirmLock(account, true)));
        }
        if (canRoot() && !account.root() && !report.sudoGroup().isEmpty()) {
            if (account.sudo() && Lockout.removingSudo(report, account) == null) {
                MenuItem take = item("take sudo away…", () -> confirmSudo(account, false));
                take.getStyleClass().add("redis-menu-danger");
                items.add(take);
            } else if (!account.sudo() && account.canSignIn()) {
                items.add(item("give sudo…", () -> confirmSudo(account, true)));
            }
        }
        if (canRoot()) {
            items.add(item("settings…", () -> showSettings(account)));
        }
        items.add(new SeparatorMenuItem());
        items.add(item("its sign ins", () -> showFailed(false)));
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
        return LocalDateTime.ofInstant(at, report.offset()).format(WHEN).toLowerCase(Locale.ROOT);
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

    private static Label key(String text) {
        Label name = new Label(text);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(66);
        return name;
    }

    private static HBox fact(String key, String value, String style) {
        return fact(key, value, style, null);
    }

    private static HBox fact(String key, String value, String style, Node trailing) {
        Label text = new Label(value);
        text.getStyleClass().add(style);
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, key(key), text);
        row.setAlignment(Pos.TOP_LEFT);
        if (trailing != null) {
            trailing.getStyleClass().add("apps-inline");
            row.getChildren().add(trailing);
        }
        return row;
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

    private static String hex(Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }

    private static String problem(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text == null || text.isBlank() ? "it failed without saying why"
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

    UsersBoard board() {
        return board;
    }

    void addKeyForPreview(String name, String text, java.util.List<com.kubo.keys.KeyRing.Entry> mine) {
        Account account = report.account(name);
        AddKeyCard card = new AddKeyCard(account, mine, this::hideOverlay, key -> { });
        card.fillForPreview(text);
        showOverlay(card);
    }

    void settingsForPreview(String name) {
        showSettings(report.account(name));
    }

    void newAccountForPreview() {
        showOverlay(new NewAccountCard(report, this::hideOverlay, draft -> { }));
    }

    void passwordsForPreview() {
        List<String> without = report.withoutKeys().stream().map(Account::name).toList();
        showOverlay(new ConfirmCard("keys only?", "only a key will sign in from then on. guessing a password stops "
                + "working for everybody." + (without.isEmpty() ? "" : " " + String.join(", ", without)
                + (without.size() == 1 ? " has" : " have") + " no key and will not get in.")
                + " the sessions open now stay open.", "keys only", "keys only", true, done -> { },
                this::hideOverlay));
    }
}
