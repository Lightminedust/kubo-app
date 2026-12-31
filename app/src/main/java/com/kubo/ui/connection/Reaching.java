package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Hops;
import com.kubo.connection.Reach;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ServerConnection;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Reaches a server saved on this computer from inside a session, one card at a time for what it asks: its password or
 * passphrase when it is not kept, whether its host key is trusted when it is not known; and the same for each server
 * it is reached through. Used on the JavaFX thread; the opening itself runs aside.
 */
public final class Reaching {

    /** Where a card is shown, over which screen. */
    public interface Place {
        void show(Region card);

        void hide();
    }

    /** Why a server was not opened. */
    public enum Why { GIVEN_UP, PASSWORD, PASSPHRASE, KEY_FILE, KEY, UNKNOWN_HOST, HOST_CHANGED,
        /** It shows a key that was given up: nothing opens it. */
        HOST_REVOKED, REFUSED, NO_ANSWER,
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
    private final Consumer<ServerConnection> done;
    private final Consumer<Failure> failed;
    private volatile boolean unknownHost;
    /** Those in between, the nearest first. */
    private List<Hops.Between> hops = List.of();
    /** What was typed, by the server it is for: held until the attempt is over, for one more try. */
    private final Map<String, Typed> typed = new HashMap<>();

    private record Typed(char[] secret, boolean keep) {
    }

    private Reaching(SavedSession session, SessionStore store, Place place, Consumer<ServerConnection> done,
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
    public static void open(SavedSession session, SessionStore store, Place place, Consumer<ServerConnection> done,
                            Consumer<Failure> failed) {
        new Reaching(session, store, place, done, failed).start();
    }

    private void opened(ServerConnection open) {
        forget();
        done.accept(open);
    }

    private void fail(Why why, String words) {
        forget();
        failed.accept(new Failure(why, words));
    }

    private void forget() {
        typed.values().forEach(one -> Arrays.fill(one.secret(), '\0'));
        typed.clear();
    }

    /** What is said of one of those in between names it. */
    private String of(SavedSession one, String words) {
        return one == session ? words : one.title() + ": " + words;
    }

    private void start() {
        aside(() -> {
            List<Hops.Between> through;
            try {
                through = Reach.between(session, store);
            } catch (SshConnectionException unreadable) {
                Platform.runLater(() -> fail(Why.NO_ANSWER, unreadable.getMessage()));
                return;
            }
            Map<SavedSession, Reach.Asks> asks = new LinkedHashMap<>();
            through.stream().filter(one -> one.by() != null).forEach(one -> asks.put(one.by(), one.asks()));
            asks.put(session, Reach.asks(session));
            Platform.runLater(() -> {
                hops = through;
                ask(asks);
            });
        });
    }

    /** One question after another, for those that have one; then it is tried. */
    private void ask(Map<SavedSession, Reach.Asks> all) {
        for (Map.Entry<SavedSession, Reach.Asks> each : all.entrySet()) {
            SavedSession one = each.getKey();
            Reach.Asks asks = each.getValue();
            if (asks == Reach.Asks.NOTHING || typed.containsKey(one.id())) {
                continue;
            }
            if (asks == Reach.Asks.KEY_FILE) {
                fail(Why.KEY_FILE, of(one, t("its key is no longer at {0}", one.keyFile())));
            } else if (place != null) {
                askSecret(one, "", () -> ask(all));
            } else if (asks == Reach.Asks.PASSWORD) {
                fail(Why.PASSWORD, of(one, t("password needed")));
            } else {
                fail(Why.PASSPHRASE, of(one, t("its key is locked")));
            }
            return;
        }
        attempt();
    }

    private void attempt() {
        Map<String, char[]> secrets = new HashMap<>();
        typed.forEach((id, one) -> secrets.put(id, one.secret().clone()));
        List<SavedSession> kept = new ArrayList<>();
        hops.stream().filter(Hops.Between::saved).map(Hops.Between::by).forEach(kept::add);
        kept.add(session);
        kept.removeIf(one -> !typed.containsKey(one.id()) || !typed.get(one.id()).keep());
        Map<String, char[]> keep = new HashMap<>();
        kept.forEach(one -> keep.put(one.id(), typed.get(one.id()).secret().clone()));
        aside(() -> {
            try {
                ServerConnection open = Reach.open(session, hops, store, secrets, asking());
                for (SavedSession one : kept) {
                    try {
                        store.remember(one.target(), one.auth(), one.auth() == Auth.KEY ? one.keyFile() : null, true, keep.get(one.id()),
                                one.jump());
                    } catch (IOException notKept) {
                        // Open all the same: it will ask again next time.
                    }
                }
                if (session.jump().isEmpty()) {
                    com.kubo.connection.Wake.learn(open, session.target(), store);
                }
                Platform.runLater(() -> opened(open));
            } catch (SshConnectionException refused) {
                Platform.runLater(() -> told(refused));
            } finally {
                keep.values().forEach(one -> Arrays.fill(one, '\0'));
                secrets.values().forEach(one -> Arrays.fill(one, '\0'));
            }
        });
    }

    /** The one it stopped at: the server itself, or one of those in between that has an access of its own. */
    private SavedSession stoppedAt(SshConnectionException refused) {
        return refused.at() == null ? session : hops.stream().filter(one -> one.by() != null && one.target().equals(refused.at()))
                .map(Hops.Between::by).findFirst().orElse(session);
    }

    private void told(SshConnectionException refused) {
        SavedSession one = stoppedAt(refused);
        // Refused by one in between that is given what the server itself is given: what is kept was good for the server.
        boolean borrowed = refused.at() != null && one == session;
        String name = !borrowed ? "" : hops.stream().filter(its -> its.target().equals(refused.at())).map(Hops.Between::title).findFirst()
                .orElse(refused.at().host()) + ": ";
        boolean wasTyped = typed.containsKey(one.id());
        switch (refused.reason()) {
            case AUTH_FAILED -> {
                boolean secret = one.auth() == Auth.PASSWORD;
                if (place != null && secret && (!borrowed || wasTyped)) {
                    askSecret(one, name + t("sign-in refused"), this::attempt);
                } else {
                    fail(secret ? Why.REFUSED : Why.KEY_FILE, name + of(one, secret ? t("sign-in refused") : t("its key is refused")));
                }
            }
            case AGENT_WITHOUT_KEY, AGENT_REFUSED -> fail(Why.KEY, name + of(one, refused.getMessage()));
            case KEY_UNREADABLE -> {
                if (place != null && one.auth() == Auth.KEY) {
                    askSecret(one, wasTyped ? t("this passphrase does not open its key") : "", this::attempt);
                } else {
                    fail(Why.KEY, of(one, t("its key does not open")));
                }
            }
            case HOST_KEY_CHANGED -> fail(place == null ? Why.HOST_CHANGED : Why.GIVEN_UP, name + of(one, t("its host key changed")));
            case HOST_KEY_REVOKED -> fail(Why.HOST_REVOKED, name + of(one, refused.getMessage()));
            case HOST_KEY_REJECTED -> fail(unknownHost && place == null ? Why.UNKNOWN_HOST : Why.GIVEN_UP,
                    name + of(one, unknownHost && place == null ? t("host key not known yet") : t("host key not trusted")));
            // Past the first one, it is said by the one before it, which names both.
            case UNREACHABLE -> fail(Why.NO_ANSWER, !hops.isEmpty() && !hops.get(0).target().equals(refused.at()) ? refused.getMessage()
                    : name + of(one, refused.met() == SshConnectionException.Met.NO_NAME ? t("no server of that name")
                    : refused.met() == SshConnectionException.Met.REFUSAL ? t("connection refused") : t("no answer")));
        }
    }

    // The questions

    private void askSecret(SavedSession one, String problem, Runnable then) {
        boolean password = one.auth() == Auth.PASSWORD;
        KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.AMBER, one.title(), "", this::giveUp);
        card.setMark(password ? t("password") : t("passphrase"));
        card.setPrefWidth(480);
        KuboCard.Field field = KuboCard.Field.password(password ? t("password of {0}", one.target())
                : t("passphrase of {0}", fileName(one.keyFile())), "");
        if (one != session) {
            card.section(t("on the way to"), KuboCard.mono(session.title()));
        }
        card.add(field);
        KuboCard.Toggles<String> keep = new KuboCard.Toggles<>(List.of(new KuboCard.Option<>("keep",
                Glyph.Kind.LOCK, t("remember it"), "", KuboCard.GREEN)), List.of(), (what, on) -> { });
        // What only ~/.ssh/config knows has nowhere to keep it.
        boolean keeps = store.canRememberSecrets() && (one == session || hops.stream().anyMatch(its -> its.by() == one && its.saved()));
        if (keeps) {
            card.add(keep);
        }
        card.secondary(t("cancel"), this::giveUp);
        javafx.scene.control.Button go = card.primary(t("open"), () -> {
            Typed before = typed.put(one.id(), new Typed(field.text().toCharArray(), keeps && keep.isOn("keep")));
            if (before != null) {
                Arrays.fill(before.secret(), '\0');
            }
            field.input().clear();
            place.hide();
            then.run();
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

    /** Asks about the keys servers show, where there is a place to ask. */
    private SshConnection.HostKeyPrompt asking() {
        return place != null ? asking(place, () -> false) : key -> {
            unknownHost = true;
            return false;
        };
    }

    /**
     * Asks whether a server's host key is trusted, or what to do when it is not the one it is known by. Used on the opening's thread,
     * which waits for the answer.
     *
     * @param over true once there is nobody left to ask
     */
    public static SshConnection.HostKeyPrompt asking(Place place, BooleanSupplier over) {
        return HostKeySheet.asking(place, over);
    }

    private void giveUp() {
        place.hide();
        fail(Why.GIVEN_UP, "");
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
