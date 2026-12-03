package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Pulse;
import com.kubo.users.UserService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/**
 * The users screen as a card any other screen can put over itself: the SSH door drawn, with who tried, how keys and
 * passwords get through, and every account behind it; under it, the keys of the account picked and what to do.
 *
 * <p>It is the short version on purpose. Adding a key, locking a password, sudo, the end of an account and the SSH
 * settings are in the full screen, which the card opens on the account that is picked.
 */
public final class UsersMini extends KuboCard {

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
    private final SignInMap door = new SignInMap();
    private final AccountReach reach = new AccountReach();
    private final VBox rows = new VBox(8);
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
        super(Glyph.Kind.PEOPLE, CYAN, t("who can sign in"), "", onClose);
        this.service = service;
        this.chosen = focus;
        this.onOpenFull = onOpenFull;
        setPrefWidth(640);

        door.setOnPick(name -> {
            chosen = name;
            drawDoor();
            drawRows();
        });
        pin(door);

        Pulse first = new Pulse();
        first.setText(t("reading"));
        first.setRunning(service != null);
        rows.getChildren().add(first);
        add(rows);
        primary(t("full screen"), () -> onOpenFull.accept(chosen, false));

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
                        List.of(), List.of(), false, "", List.of(e.getMessage() == null ? t("the reading failed")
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

    /** The door, drawn, and at the bottom only what needs doing about it. */
    private void drawDoor() {
        door.show(report, chosen);
        long empty = report.accounts().stream().filter(account -> account.canSignIn()
                && account.password() == Account.Password.EMPTY).count();
        long freeSudo = report.accounts().stream().filter(account -> report.standing(account.name()).sudo()
                == com.kubo.model.users.Standing.Sudo.FREE_ALL).count();
        List<String> without = report.withoutKeys().stream().map(Account::name).toList();
        if (empty > 0) {
            say(Tone.NOTE, empty == 1 ? t("1 account without a password")
                    : t("{0} accounts without a password", empty));
        } else if (freeSudo > 0) {
            say(Tone.NOTE, freeSudo == 1 ? t("1 account is root without a password")
                    : t("{0} accounts are root without a password", freeSudo));
        } else if (report.sshd().passwordsAccepted() && !without.isEmpty()) {
            say(Tone.NOTE, t("no key: {0}", String.join(", ", without)));
        } else {
            say(Tone.NOTE, "");
        }
    }

    private void drawRows() {
        rows.getChildren().clear();
        if (!everRead) {
            return;
        }
        List<Account> accounts = report.accounts().stream().filter(Account::canSignIn).toList();
        if (accounts.isEmpty()) {
            rows.getChildren().add(line(!report.notes().isEmpty() ? t(report.notes().get(0)) : t("no account signs in")));
            return;
        }
        Account account = report.account(chosen);
        if (account != null) {
            rows.getChildren().add(detail(account));
        }
    }

    /** The picked account, drawn as on the full screen: every way in, the account, every way on. */
    private VBox detail(Account account) {
        VBox box = new VBox(8);
        com.kubo.model.users.Reach walk = com.kubo.model.users.Reach.of(report, account);
        box.getChildren().add(com.kubo.ui.Parts.head(AccountReach.colourOf(walk.verdict()), account.name()
                + (account.name().equals(report.login()) ? "  " + t("(you)") : ""), AccountReach.words(walk)));
        reach.show(report, account, AccountReach.Allowed.NOTHING, null);
        box.getChildren().add(reach);
        HBox actions = new HBox(16);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(4, 0, 0, 0));
        boolean own = account.name().equals(report.login());
        if (account.canSignIn() && (own || service == null || service.rootPossible())) {
            Button add = UsersScope.action(t("add a key"), event -> onOpenFull.accept(account.name(), true));
            add.getStyleClass().add(account.keysReadable() && account.keys().isEmpty() ? "apps-warn" : "apps-lit");
            actions.getChildren().add(add);
        }
        actions.getChildren().add(UsersScope.action(t("its sign ins and keys"),
                event -> onOpenFull.accept(account.name(), false)));
        box.getChildren().add(actions);
        return box;
    }
}
