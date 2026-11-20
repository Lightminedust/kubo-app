package com.kubo.ui.users;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Pulse;
import com.kubo.users.UserService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/**
 * The users screen as a card any other screen can put over itself: what the SSH server accepts, how many tried
 * to get in, and every account that signs in, one line each, with its keys on the one picked.
 *
 * <p>It is the short version on purpose. Adding or removing a key, locking a password, sudo and the SSH settings
 * are in the full screen, which the card opens on the account that is picked.
 */
public final class UsersMini extends VBox {

    private static final System.Logger LOG = System.getLogger(UsersMini.class.getName());

    private final UserService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users-mini");
        thread.setDaemon(true);
        return thread;
    });
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(60), event -> {
        if (com.kubo.ui.Attentive.inFront(this)) {
            refresh();
        }
    }));
    private final Label door = new Label();
    private final VBox rows = new VBox(0);
    private final Label facts = new Label();
    /** Opens the full screen on an account, with the add key card on it when the second value says so. */
    private final BiConsumer<String, Boolean> onOpenFull;

    private UsersReport report = UsersReport.EMPTY;
    private String chosen;
    private boolean reading;
    private boolean everRead;
    private boolean closed;

    /**
     * The card for this server, reading through its own connection.
     *
     * @param focus   the account to open on, or null for the one signed in
     * @param onClose puts the card away
     */
    public static UsersMini open(SshConnection connection, CommandService commands, RootSession root, String focus,
                                 Runnable onClose) {
        UserService service = new UserService(connection, commands, root == null ? null : root.privilege());
        return new UsersMini(service, focus, (account, addKey) -> {
            onClose.run();
            UsersWindow.open(connection, commands, root, account, addKey);
        }, onClose);
    }

    UsersMini(UserService service, String focus, BiConsumer<String, Boolean> onOpenFull, Runnable onClose) {
        this.service = service;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        getStyleClass().addAll("float-card", "redis-help");
        setSpacing(12);
        setPadding(new Insets(20, 24, 16, 24));
        setPrefWidth(620);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        Label title = new Label("users");
        title.getStyleClass().add("fetch-host");
        Label who = new Label("who can sign in");
        who.getStyleClass().add("home-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button full = UsersScope.action("full screen", event -> onOpenFull.accept(chosen, false));
        full.getStyleClass().add("apps-lit");
        Button close = UsersScope.action("close", event -> onClose.run());
        HBox top = new HBox(14, title, who, spacer, full, close);
        top.setAlignment(Pos.BASELINE_LEFT);

        door.setWrapText(true);
        door.setMinHeight(Region.USE_PREF_SIZE);
        door.getStyleClass().add("home-muted");

        Pulse first = new Pulse();
        first.setText("reading the accounts and their keys");
        first.setRunning(service != null);
        rows.getChildren().add(first);
        ScrollPane body = new ScrollPane(rows);
        body.setFitToWidth(true);
        body.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        body.getStyleClass().add("track-scroll");
        body.setMinHeight(120);
        body.setPrefHeight(320);
        body.setMaxHeight(420);

        facts.getStyleClass().add("home-muted");
        facts.setWrapText(true);
        facts.setMinHeight(Region.USE_PREF_SIZE);
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);

        setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });
        getChildren().addAll(top, door, body, rule, facts);

        poll.setCycleCount(Timeline.INDEFINITE);
        // It reads while it is on a screen, and stops the moment it is taken off.
        sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                shutdown();
            } else if (service != null && !closed) {
                refresh();
                poll.play();
            }
        });
    }

    private void shutdown() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
    }

    // Reading

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        worker.execute(() -> {
            UsersReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the users failed", e);
                read = new UsersReport(Instant.now(), java.time.ZoneOffset.UTC, "", null, List.of(), null,
                        List.of(), List.of(), false, "", List.of(e.getMessage() == null ? "the reading failed"
                        : e.getMessage()));
            }
            UsersReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    /** Shows a reading. Also the way the previews fill the card without a server. */
    void apply(UsersReport read) {
        report = read;
        everRead = true;
        if (chosen == null || read.account(chosen) == null) {
            chosen = read.account(read.login()) != null ? read.login()
                    : read.accounts().isEmpty() ? null : read.accounts().get(0).name();
        }
        drawDoor();
        drawRows();
    }

    private void drawDoor() {
        List<String> parts = new ArrayList<>();
        if (report.sshd().readable()) {
            parts.add("ssh :" + report.sshd().port());
            parts.add(report.sshd().passwordsAccepted() ? "passwords accepted" : "keys only");
            parts.add(report.sshd().rootWords());
        } else {
            parts.add("the ssh settings need root to be read");
        }
        if (report.failuresRead()) {
            parts.add(report.failuresSince(report.now().minus(java.time.Duration.ofDays(1))) + " failed in 24 h");
        }
        door.setText(String.join("  ·  ", parts));
        door.getStyleClass().setAll("label", report.sshd().readable() && report.sshd().passwordsAccepted()
                ? "fetch-note" : "home-muted");
        List<Account> without = report.withoutKeys();
        long empty = report.accounts().stream().filter(account -> account.canSignIn()
                && account.password() == Account.Password.EMPTY).count();
        String said;
        if (empty > 0) {
            said = empty + (empty == 1 ? " account signs in" : " accounts sign in") + " with no password at all";
        } else if (report.sshd().passwordsAccepted() && !without.isEmpty()) {
            said = String.join(", ", without.stream().map(Account::name).toList())
                    + (without.size() == 1 ? " has" : " have") + " no key: a password is the only way in";
        } else if (report.sshd().readable() && !report.sshd().passwordsAccepted()) {
            said = "a password alone gets nobody in";
        } else {
            said = "";
        }
        facts.setText(said);
        facts.getStyleClass().setAll("label", empty > 0 ? "port-alert" : said.startsWith("a password") ? "journal-ok"
                : "fetch-note");
    }

    private void drawRows() {
        rows.getChildren().clear();
        if (!everRead) {
            return;
        }
        List<Account> accounts = report.accounts().stream().filter(Account::canSignIn).toList();
        if (accounts.isEmpty()) {
            Label empty = new Label(!report.notes().isEmpty() ? report.notes().get(0) : "no account signs in");
            empty.getStyleClass().add("home-muted");
            empty.setWrapText(true);
            empty.setPadding(new Insets(18, 0, 18, 0));
            rows.getChildren().add(empty);
            return;
        }
        for (Account account : accounts) {
            rows.getChildren().add(row(account));
        }
    }

    /** One account: who it is, what it may do, how many keys, when it last signed in. */
    private VBox row(Account account) {
        boolean picked = account.name().equals(chosen);
        Color colour = UsersBoard.colour(account);
        Label initial = new Label(account.name().substring(0, 1).toUpperCase(Locale.ROOT));
        initial.setStyle("-fx-text-fill: " + hex(colour) + "; -fx-border-color: " + hex(colour)
                + "; -fx-border-radius: 4; -fx-padding: 0 5 0 5; -fx-font-weight: bold;");
        initial.setMinWidth(Region.USE_PREF_SIZE);
        Label name = new Label(account.name() + (account.name().equals(report.login()) ? "  (you)" : ""));
        name.getStyleClass().add(picked ? "apps-mini-name-on" : "apps-mini-name");
        name.setMinWidth(140);
        name.setPrefWidth(140);
        Label marks = new Label(account.root() ? "root" : account.sudo() ? "sudo" : "");
        marks.getStyleClass().add(account.root() ? "port-alert" : "fetch-note");
        marks.setMinWidth(40);
        Label keys = new Label(!account.keysReadable() ? "keys closed" : account.keys().isEmpty() ? "no key"
                : account.keys().size() + (account.keys().size() == 1 ? " key" : " keys"));
        keys.getStyleClass().add(account.keysReadable() && account.keys().isEmpty()
                && report.sshd().passwordsAccepted() ? "fetch-note" : "fetch-value");
        keys.setMinWidth(Region.USE_PREF_SIZE);
        Label password = new Label(account.password() == Account.Password.EMPTY ? "no password" : "");
        password.getStyleClass().add("port-alert");
        password.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Instant last = Account.lastOf(account.name(), report.logins());
        Label when = new Label(last == null ? "no sign in" : UsersBoard.ago(java.time.Duration.between(last,
                report.now())));
        when.getStyleClass().add(last == null ? "port-what" : "home-muted");
        when.setMinWidth(70);
        when.setPrefWidth(70);
        when.setAlignment(Pos.CENTER_RIGHT);
        HBox line = new HBox(10, initial, name, marks, keys, password, gap, when);
        line.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(6, line);
        box.getStyleClass().add(picked ? "apps-mini-row-on" : "apps-mini-row");
        box.setPadding(new Insets(9, 10, 9, 10));
        box.setOnMouseClicked(event -> {
            chosen = account.name();
            drawRows();
        });
        if (picked) {
            box.setStyle("-fx-border-color: transparent transparent transparent " + hex(colour)
                    + "; -fx-border-width: 0 0 0 2;");
            for (AuthorizedKey key : account.keys()) {
                boolean session = account.name().equals(report.login()) && key.fingerprint().equals(report.sessionKey());
                String type = key.type().startsWith("ssh-") ? key.type().substring(4) : key.type();
                Label shown = new Label(key.label() + "   " + type + (session ? "   in use" : ""));
                shown.getStyleClass().add(session ? "journal-ok" : "port-quiet");
                shown.setPadding(new Insets(0, 0, 0, 30));
                box.getChildren().add(shown);
            }
            HBox actions = new HBox(16);
            actions.setAlignment(Pos.CENTER_LEFT);
            actions.setPadding(new Insets(2, 0, 0, 30));
            boolean own = account.name().equals(report.login());
            if (own || service == null || service.rootPossible()) {
                Button add = UsersScope.action("add a key", event -> onOpenFull.accept(account.name(), true));
                if (account.keysReadable() && account.keys().isEmpty()) {
                    add.getStyleClass().add("apps-warn");
                }
                actions.getChildren().add(add);
            }
            actions.getChildren().add(UsersScope.action("its sign ins and keys",
                    event -> onOpenFull.accept(account.name(), false)));
            box.getChildren().add(actions);
        }
        return box;
    }

    private static String hex(Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }
}
