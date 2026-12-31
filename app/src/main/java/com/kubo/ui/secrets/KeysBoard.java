package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.model.secrets.Secrets;
import com.kubo.model.secrets.Secrets.Secret;
import com.kubo.secrets.SecretsService;
import com.kubo.secrets.SecretsService.Tried;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.ui.drawn.Pair;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The keys of a server on their wires with, beside them, what to put right or what is known of the one picked: the body of the keys
 * screen, and what the GitHub screen shows of the keys and tokens that reach it.
 */
public final class KeysBoard extends StackPane {

    /** What the board can open elsewhere. */
    public interface Hands {
        /** The file manager, at this path. */
        void reveal(String path, boolean folder);

        /** The file, to read it. */
        void read(String path);

        /** The GitHub screen, on the repository in this folder. */
        void repository(String path);
    }

    /** The screen the board is on. */
    public interface Screen {
        void notice(String words, boolean bad);

        void cover(Region card);

        void uncover();

        /** The keys are read again. */
        void again();

        /** Root is asked for. */
        void root();
    }

    private final SecretsService service;
    private final Executor worker;
    private final Hands hands;
    private final Screen screen;
    private final boolean hub;
    private final KeysMap map;
    private final KeysSide side;
    private final Tile sideTile;
    private final Node back;
    private final Waiting waiting = new Waiting();

    private Secrets read;
    private List<Secret> base = List.of();
    private String none = "";
    private Secret picked;
    private KeysMap.Only only = KeysMap.Only.ALL;
    private String place = "";
    private String words = "";
    private final Map<String, Tried> tried = new HashMap<>();
    /** What gives back the rights that were taken last. */
    private Supplier<Boolean> undo;
    private String undone = "";

    /**
     * @param service null in the previews
     * @param hub     whether only what reaches GitHub is shown
     */
    public KeysBoard(SecretsService service, Executor worker, Hands hands, Screen screen, boolean hub) {
        this.service = service;
        this.worker = worker;
        this.hands = hands;
        this.screen = screen;
        this.hub = hub;
        map = new KeysMap(new KeysMap.Hands() {
            @Override
            public void pick(Secret secret) {
                KeysBoard.this.pick(secret);
            }

            @Override
            public void only(KeysMap.Only which) {
                only = which;
                place = "";
                draw();
            }

            @Override
            public void root() {
                screen.root();
            }
        });
        side = new KeysSide(new Desk());
        Tile large = new Tile(hub ? t("what reaches github") : t("map"), map).accent("tile-amber");
        sideTile = new Tile(t("right now"), side).accent("tile-green");
        back = Tile.back(() -> pick((Secret) null));
        sideTile.before(back);
        com.kubo.ui.Sheet.show(back, false);
        getChildren().setAll(new Pair(large, sideTile), waiting);
        setMinSize(0, 0);
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK && back()) {
                event.consume();
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && back()) {
                event.consume();
            }
        });
    }

    /** Whose keys they are, as the map names it. */
    public void setServer(String name) {
        map.setServer(name);
    }

    /** Says over the board what is asked of the server, until what it gives back is run. */
    public Runnable over(String word, String what) {
        return waiting.over(word, what, null);
    }

    /**
     * Shows a scan.
     *
     * @param found null as long as nothing was read
     * @param none  what to say when it found none
     */
    public void show(Secrets found, String none) {
        read = found;
        this.none = none;
        base = found == null ? List.of() : hub ? found.github() : found.secrets();
        if (picked != null) {
            Secret was = picked;
            picked = base.stream().filter(one -> one.path().equals(was.path()) && one.name().equals(was.name()) && one.opens().equals(was.opens()))
                    .findFirst().or(() -> base.stream().filter(one -> one.path().equals(was.path()) && one.name().equals(was.name())).findFirst())
                    .orElse(null);
            map.still(picked);
        }
        draw();
    }

    /** Only those that these words are found in. */
    public void search(String looked) {
        words = looked == null ? "" : looked.strip().toLowerCase(Locale.ROOT);
        draw();
    }

    /** Picks the secret of this name. */
    public void pick(String name) {
        pick(base.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null));
    }

    /** Picks the secret this file holds, whatever the map was narrowed to. */
    public void pickFile(String path) {
        base.stream().filter(one -> one.path().equals(path) || one.path().isBlank() && one.name().equals(path)).findFirst().ifPresent(one -> {
            only = KeysMap.Only.ALL;
            place = "";
            pick(one);
        });
    }

    /** Lets go of what is picked, then of what the map was narrowed to. False when there was nothing. */
    public boolean back() {
        if (picked != null) {
            pick((Secret) null);
            return true;
        }
        if (only != KeysMap.Only.ALL || !place.isEmpty()) {
            only = KeysMap.Only.ALL;
            place = "";
            draw();
            return true;
        }
        return false;
    }

    private void pick(Secret secret) {
        picked = secret;
        draw();
        map.pick(secret);
    }

    private List<Secret> shown() {
        return base.stream().filter(one -> KeysMap.in(one, only)).filter(one -> place.isEmpty() || one.places().contains(place))
                .filter(one -> words.isEmpty() || String.join(" ", one.name(), one.path(), one.opens(), one.owner(), t(one.kind().word()),
                        KeysWords.place(one.opens())).toLowerCase(Locale.ROOT).contains(words)).toList();
    }

    private void draw() {
        List<Secret> shown = shown();
        if (picked != null && !shown.contains(picked)) {
            picked = null;
            map.pick(null);
        }
        map.show(read, base, shown, only, only != KeysMap.Only.ALL || !place.isEmpty() || !words.isEmpty(), hub,
                base.isEmpty() ? none : t("nothing matches"));
        side.show(read, base, picked, tried, undone);
        com.kubo.ui.Sheet.show(back, picked != null);
        sideTile.setTitle(picked == null ? t("right now") : t(picked.kind().word()));
    }

    /** For the previews: the day it is, and what a place answered. */
    void preview(Instant now, Map<String, Tried> answers) {
        map.setNow(now);
        side.setNow(now);
        tried.putAll(answers);
    }

    /** For the previews: only what opens this place. */
    void find(String its) {
        place = its;
        draw();
    }

    KeysMap map() {
        return map;
    }

    KeysSide side() {
        return side;
    }

    // What is done

    /** Asks the server away from the screen, says so over the board, and gives what came back or why it did not. */
    private <T> void ask(String word, String what, Supplier<T> asked, Consumer<T> then) {
        if (service == null || waiting.on()) {
            return;
        }
        Runnable over = over(word, what);
        worker.execute(() -> {
            T answer = null;
            String trouble = null;
            try {
                answer = asked.get();
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            T its = answer;
            String said = trouble;
            Platform.runLater(() -> {
                over.run();
                if (said != null) {
                    screen.notice(said, true);
                } else {
                    then.accept(its);
                }
            });
        });
    }

    private void shut(List<Secret> all) {
        List<String> files = all.stream().map(Secret::file).distinct().toList();
        String what = files.size() == 1 ? files.get(0) : t("{0} files", files.size());
        ask(t("keeping it to its owner"), what, () -> done(service.restrict(files)), done -> {
            undone = files.size() == 1 ? t("{0}: only its owner reads it now", all.get(0).name())
                    : t("{0} files: only their owner reads them now", files.size());
            undo = () -> {
                all.forEach(one -> done(service.restore(one.file(), one.mode())));
                return true;
            };
            screen.notice(t("only its owner can read it now"), false);
            screen.again();
        });
    }

    private static boolean done(com.kubo.command.CommandEntry entry) {
        if (!entry.answered().success()) {
            throw new IllegalStateException(entry.error().strip().lines().findFirst().orElse(t("it said no (exit {0})", entry.exitCode())));
        }
        return true;
    }

    /** Makes a new key: for whom, what it is called and where it goes. */
    public void make() {
        if (read == null) {
            return;
        }
        boolean root = service != null && service.elevated();
        List<String> accounts = root ? read.homes().keySet().stream().filter(who -> !read.closed().contains(read.homes().get(who))).toList()
                : List.of(read.me());
        NewKeySheet card = new NewKeySheet(accounts, read.me(), map.server(), read, screen::uncover);
        card.setOnMake(asked -> worker.execute(() -> {
            try {
                SecretsService.Made made = service.make(asked.account(), read.homes().getOrDefault(asked.account(), "~"), asked.name(),
                        asked.comment(),
                        asked.phrase(), asked.to());
                Platform.runLater(() -> {
                    card.made(made, asked);
                    screen.again();
                });
            } catch (RuntimeException failed) {
                Platform.runLater(() -> card.refused(failed.getMessage() == null ? t("the server did not answer") : failed.getMessage()));
            } finally {
                asked.forget();
            }
        }));
        screen.cover(card);
    }

    private void lock(Secret key) {
        LockSheet card = new LockSheet(key.name(), screen::uncover);
        card.setOnLock(phrase -> worker.execute(() -> {
            try {
                service.lock(key, phrase);
                Platform.runLater(() -> {
                    screen.uncover();
                    screen.notice(t("{0} asks for its passphrase now", key.name()), false);
                    screen.again();
                });
            } catch (RuntimeException failed) {
                Platform.runLater(() -> card.refused(failed.getMessage() == null ? t("the server did not answer") : failed.getMessage()));
            } finally {
                java.util.Arrays.fill(phrase, '\0');
            }
        }));
        screen.cover(card);
    }

    static void copy(String words) {
        ClipboardContent content = new ClipboardContent();
        content.putString(words);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private final class Desk implements KeysSide.Hands {
        @Override
        public void pick(Secret secret) {
            KeysBoard.this.pick(secret);
        }

        @Override
        public void place(String its) {
            only = KeysMap.Only.ALL;
            place = its.equals(place) ? "" : its;
            draw();
        }

        @Override
        public void cure(Secret secret, String flag) {
            if (flag.contains("can read it") || flag.contains("can change it")) {
                shut(List.of(secret));
            } else if (flag.equals("no passphrase")) {
                lock(secret);
            } else if (flag.equals("token in the remote's address")) {
                ask(t("moving the token"), secret.path(), () -> service.moveToken(secret), moved -> {
                    screen.notice(moved ? t("the token is out of the address, git finds it in its own file")
                            : t("the repository did not answer that way: everything was put back"), !moved);
                    screen.again();
                });
            } else {
                hands.read(secret.file());
            }
        }

        @Override
        public void restrict(List<Secret> all) {
            shut(all);
        }

        @Override
        public void undo() {
            Supplier<Boolean> back = undo;
            if (back != null) {
                ask(t("putting it back"), "", back, done -> {
                    undo = null;
                    undone = "";
                    screen.notice(t("put back as it was"), false);
                    screen.again();
                });
            }
        }

        @Override
        public void reveal(Secret secret) {
            boolean folder = secret.kind() == Secrets.Kind.REMOTE || secret.kind() == Secrets.Kind.CERTIFICATE || secret.kind() == Secrets.Kind.GPG;
            hands.reveal(secret.path(), folder);
        }

        @Override
        public void read(String path) {
            hands.read(path);
        }

        @Override
        public void repository(Secret secret) {
            hands.repository(secret.path());
        }

        @Override
        public void copyPublic(Secret key) {
            ask(t("reading"), key.name(), () -> service.publicHalf(key), half -> {
                KeysBoard.copy(half);
                screen.notice(t("public half copied"), false);
            });
        }

        @Override
        public void copy(String text, String said) {
            KeysBoard.copy(text);
            screen.notice(said, false);
        }

        @Override
        public void attempt(Secret key, String to) {
            ask(t("trying the key"), to, () -> service.attempt(key, to), answer -> {
                tried.put(key.path() + " " + to, answer);
                draw();
            });
        }
    }
}
