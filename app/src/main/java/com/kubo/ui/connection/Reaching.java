package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Reach;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.session.Server;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Reaches a server saved on this computer from inside a session, one card at a time for what it asks: its password or
 * passphrase when it is not kept, whether its host key is trusted when it is not known. Used on the JavaFX thread;
 * the opening itself runs aside.
 */
public final class Reaching {

    /** Where a card is shown, over which screen. */
    public interface Place {
        void show(Region card);

        void hide();
    }

    /** Why a server was not opened. */
    public enum Why { GIVEN_UP, PASSWORD, PASSPHRASE, KEY_FILE, KEY, UNKNOWN_HOST, HOST_CHANGED, REFUSED, NO_ANSWER,
        /** Called out of its sleep, it did not come: its firmware may not allow it, which nothing says. */
        CALLED }

    public record Failure(Why why, String words) {
        /** True when it opens once someone types or accepts something. */
        public boolean asks() {
            return why == Why.PASSWORD || why == Why.PASSPHRASE || why == Why.UNKNOWN_HOST || why == Why.REFUSED
                    || why == Why.HOST_CHANGED || why == Why.KEY;
        }

        /** True when nothing is broken as far as can be told. */
        public boolean calm() {
            return asks() || why == Why.CALLED;
        }

        public Server.Met met() {
            return switch (why) {
                case NO_ANSWER -> words.equals(t("connection refused")) ? Server.Met.REFUSAL : Server.Met.SILENCE;
                case CALLED -> Server.Met.SILENCE;
                case GIVEN_UP -> Server.Met.NOTHING;
                default -> Server.Met.QUESTION;
            };
        }
    }

    private final SavedSession session;
    private final SessionStore store;
    /** Null to open only what opens without a question. */
    private final Place place;
    private final Consumer<SshConnection> done;
    private final Consumer<Failure> failed;
    private volatile boolean unknownHost;

    private Reaching(SavedSession session, SessionStore store, Place place, Consumer<SshConnection> done,
                     Consumer<Failure> failed) {
        this.session = session;
        this.store = store;
        this.place = place;
        this.done = done;
        this.failed = failed;
    }

    /**
     * Opens a saved server.
     *
     * @param place  where to ask, or null to give up on the first question
     * @param done   handed the open connection, on the JavaFX thread
     * @param failed told why not, on the JavaFX thread
     */
    public static void open(SavedSession session, SessionStore store, Place place, Consumer<SshConnection> done,
                            Consumer<Failure> failed) {
        new Reaching(session, store, place, done, failed).start();
    }

    private void start() {
        aside(() -> {
            Reach.Asks asks = Reach.asks(session);
            Platform.runLater(() -> {
                switch (asks) {
                    case NOTHING -> attempt(null, false);
                    case KEY_FILE -> failed.accept(new Failure(Why.KEY_FILE,
                            t("its key is no longer at {0}", session.keyFile())));
                    case PASSWORD, PASSPHRASE -> {
                        if (place == null) {
                            failed.accept(asks == Reach.Asks.PASSWORD
                                    ? new Failure(Why.PASSWORD, t("password needed"))
                                    : new Failure(Why.PASSPHRASE, t("its key is locked")));
                        } else {
                            askSecret("");
                        }
                    }
                }
            });
        });
    }

    private void attempt(char[] typed, boolean keep) {
        char[] kept = typed != null && keep ? typed.clone() : null;
        aside(() -> {
            try {
                SshConnection open = Reach.open(session, store, typed, this::trust);
                if (kept != null) {
                    try {
                        store.remember(session.target(), session.auth(), session.auth() == Auth.KEY
                                ? session.keyFile() : null, true, kept, session.jump());
                    } catch (IOException notKept) {
                        // Open all the same: it will ask again next time.
                    }
                }
                if (session.jump().isEmpty()) {
                    com.kubo.connection.Wake.learn(open, session.target(), store);
                }
                Platform.runLater(() -> done.accept(open));
            } catch (SshConnectionException refused) {
                Platform.runLater(() -> told(refused, typed != null));
            } finally {
                if (kept != null) {
                    Arrays.fill(kept, '\0');
                }
            }
        });
    }

    private void told(SshConnectionException refused, boolean typed) {
        switch (refused.reason()) {
            case AUTH_FAILED -> {
                boolean secret = session.auth() == Auth.PASSWORD;
                if (place != null && secret) {
                    askSecret(t("sign-in refused"));
                } else {
                    failed.accept(new Failure(secret ? Why.REFUSED : Why.KEY_FILE, secret ? t("sign-in refused")
                            : t("its key is refused")));
                }
            }
            case KEY_UNREADABLE -> {
                if (place != null && session.auth() == Auth.KEY) {
                    askSecret(typed ? t("this passphrase does not open its key") : "");
                } else {
                    failed.accept(new Failure(Why.KEY, t("its key does not open")));
                }
            }
            case HOST_KEY_CHANGED -> {
                if (place != null && !refused.host().isBlank()) {
                    askChanged(refused.host());
                } else {
                    failed.accept(new Failure(Why.HOST_CHANGED, t("its host key changed")));
                }
            }
            case HOST_KEY_REJECTED -> failed.accept(unknownHost && place == null
                    ? new Failure(Why.UNKNOWN_HOST, t("host key not known yet"))
                    : new Failure(Why.GIVEN_UP, t("host key not trusted")));
            case UNREACHABLE -> failed.accept(new Failure(Why.NO_ANSWER, refused.met() == SshConnectionException.Met.NO_NAME
                    ? t("no server of that name") : refused.met() == SshConnectionException.Met.REFUSAL
                    ? t("connection refused") : t("no answer")));
        }
    }

    // The questions

    private void askSecret(String problem) {
        boolean password = session.auth() == Auth.PASSWORD;
        KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.AMBER, session.title(), "", this::giveUp);
        card.setMark(password ? t("password") : t("passphrase"));
        card.setPrefWidth(480);
        KuboCard.Field field = KuboCard.Field.password(password ? t("password of {0}", session.target())
                : t("passphrase of {0}", fileName(session.keyFile())), "");
        card.add(field);
        KuboCard.Toggles<String> keep = new KuboCard.Toggles<>(List.of(new KuboCard.Option<>("keep",
                Glyph.Kind.LOCK, t("remember it"), "", KuboCard.GREEN)), List.of(), (what, on) -> { });
        if (store.canRememberSecrets()) {
            card.add(keep);
        }
        card.secondary(t("cancel"), this::giveUp);
        javafx.scene.control.Button go = card.primary(t("open"), () -> {
            char[] typed = field.text().toCharArray();
            boolean remember = store.canRememberSecrets() && keep.isOn("keep");
            field.input().clear();
            place.hide();
            attempt(typed, remember);
        });
        go.setDisable(true);
        field.input().textProperty().addListener((observable, before, now) -> go.setDisable(now == null
                || now.isEmpty()));
        if (field.input() instanceof TextField text) {
            text.setOnAction(event -> go.fire());
        }
        if (!problem.isEmpty()) {
            card.say(KuboCard.Tone.PROBLEM, problem);
        }
        place.show(card);
        Platform.runLater(() -> field.input().requestFocus());
    }

    /** A host key that is not the one trusted before: nothing goes on until the old one is let go by hand. */
    private void askChanged(String host) {
        KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.RED, t("its host key changed"), "", this::giveUp);
        card.setMark(session.title());
        card.setPrefWidth(520);
        card.section(t("server"), KuboCard.mono(host));
        card.section(t("either"), KuboCard.line(t("the server was reinstalled")));
        card.section(t("or"), KuboCard.line(t("another machine answers in its place")));
        card.secondary(t("cancel"), this::giveUp);
        javafx.scene.control.Button go = card.primary(t("forget the old key"), () -> {
            place.hide();
            aside(() -> {
                String problem = null;
                try {
                    SshConnection.forgetHostKey(host);
                } catch (IOException kept) {
                    problem = kept.getMessage();
                }
                String said = problem;
                Platform.runLater(() -> {
                    if (said == null) {
                        attempt(null, false);
                    } else {
                        failed.accept(new Failure(Why.HOST_CHANGED, t("its host key changed")));
                    }
                });
            });
        });
        card.add(KuboCard.typedGuard(session.host(), go));
        place.show(card);
    }

    /** Called on the opening's thread, which waits for the answer. */
    private boolean trust(SshConnection.HostKey key) {
        unknownHost = true;
        return place != null && trust(key, place);
    }

    /** Asks whether a server's host key is trusted. Called on the opening's thread, which waits for the answer. */
    public static boolean trust(SshConnection.HostKey key, Place place) {
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        Platform.runLater(() -> {
            KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.AMBER, t("trust this server?"), "",
                    () -> decision.complete(false));
            card.section(t("server"), KuboCard.mono(key.host()));
            card.section(key.algorithm(), KuboCard.mono(key.fingerprint()));
            card.secondary(t("refuse"), () -> decision.complete(false));
            card.primary(t("trust"), () -> decision.complete(true));
            place.show(card);
            decision.whenComplete((answer, problem) -> Platform.runLater(place::hide));
        });
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }

    private void giveUp() {
        place.hide();
        failed.accept(new Failure(Why.GIVEN_UP, ""));
    }

    private static String fileName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(slash + 1);
    }

    private static void aside(Runnable work) {
        Thread thread = new Thread(work, "kubo-reach");
        thread.setDaemon(true);
        thread.start();
    }
}
