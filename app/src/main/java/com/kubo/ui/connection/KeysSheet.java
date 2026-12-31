package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.keys.KeptKeys;
import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.platform.Host;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.application.Platform;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The keys of this computer that Kubo knows: which servers each one opens, what guards it, and what can be done with it. Makes a new pair,
 * takes in one that exists, gives a saved server its key.
 *
 * <p>The private halves stay in their own files, in the folder ssh reads them from. Only their paths and fingerprints are kept here, never
 * a private key and never a passphrase.
 */
final class KeysSheet extends Sheet {

    private static final double TALLEST = 262;

    private final KeyRing ring;
    private final SessionStore store;
    private final Runnable onSessions;
    private final Consumer<String> onPick;
    private final KeysMap map = new KeysMap();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-keys");
        thread.setDaemon(true);
        return thread;
    });
    private String chosen = "";
    private ContextMenu menu;

    /**
     * @param onPick     signs in with this key file from now on
     * @param onSessions told when a saved server was given a key
     */
    KeysSheet(KeyRing ring, SessionStore store, Consumer<String> onPick, Runnable onSessions, Runnable onClose) {
        super(t("my keys"), onClose);
        this.ring = ring;
        this.store = store;
        this.onPick = onPick;
        this.onSessions = onSessions;
        setPrefWidth(760);
        map.setOnPick(id -> {
            chosen = id;
            list();
        });
        List<KeyRing.Entry> keys = keys(store.list());
        chosen = keys.isEmpty() ? "" : keys.get(0).id();
        list();
    }

    void close() {
        worker.shutdownNow();
    }

    // The keys

    private void list() {
        setTitle(t("my keys"));
        danger(false);
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        List<SavedSession> sessions = store.list();
        List<KeyRing.Entry> keys = keys(sessions);
        setSubtitle(keys.isEmpty() ? "" : keys.size() == 1 ? t("1 key") : t("{0} keys", keys.size()));
        if (keys.isEmpty()) {
            unpin();
            add(Sheet.quiet(t("no key yet")));
        } else {
            draw(keys.stream().map(one -> row(one, sessions)).toList(), chosen);
        }
        ring.list().stream().filter(one -> one.id().equals(chosen)).findFirst().ifPresent(this::chosen);
        secondary(t("import"), this::bring);
        primary(t("new key"), this::maker);
    }

    /** The ones that open the most first. */
    private List<KeyRing.Entry> keys(List<SavedSession> sessions) {
        return ring.list().stream().sorted(Comparator.comparing((KeyRing.Entry one) -> -opens(one, sessions).size())
                .thenComparing(KeyRing.Entry::publicOnly)).toList();
    }

    private void draw(List<KeysMap.Row> rows, String lit) {
        map.show(rows, lit);
        double tall = Math.min(TALLEST, map.whole(716));
        map.setMinHeight(tall);
        map.setPrefHeight(tall);
        map.setMaxHeight(tall);
        if (pinnedPicture() != map) {
            pin(map);
        }
    }

    private static boolean gone(KeyRing.Entry key) {
        return !key.publicOnly() && !Files.exists(Path.of(key.privateFile()));
    }

    private KeysMap.Row row(KeyRing.Entry key, List<SavedSession> sessions) {
        boolean gone = gone(key);
        boolean bare = key.protection().equals("none");
        String guard = gone ? t("file not there") : key.publicOnly() ? t("public half only") : key.protection().equals(KeyRing.KEPT)
                ? t("sealed by kubo") : key.protection().equals("passphrase") ? t("passphrase") : bare ? t("no passphrase") : "";
        Color tone = gone ? FineSigns.FAULT : bare ? MapSigns.AMBER : key.publicOnly() ? MapSigns.MUTED : MapSigns.DIM;
        return new KeysMap.Row(key.id(), key.name(), key.shortType() + (guard.isEmpty() ? "" : " · " + guard), tone, opens(key, sessions),
                !gone && !key.publicOnly(), true);
    }

    /** The servers it opens: the saved ones that sign in with it, and those it was put on. */
    static List<String> opens(KeyRing.Entry key, List<SavedSession> sessions) {
        List<String> all = new ArrayList<>();
        List<String> places = new ArrayList<>();
        for (SavedSession one : sessions) {
            if (one.auth() == SavedSession.Auth.KEY && !key.publicOnly() && same(one.keyFile(), key.privateFile())) {
                all.add(called(one));
                places.add(address(one));
            }
        }
        for (KeyRing.Placement place : key.placements()) {
            if (!places.contains(place.words())) {
                String name = sessions.stream().filter(one -> address(one).equals(place.words())).map(KeysSheet::called)
                        .findFirst().orElse(place.words());
                if (!all.contains(name)) {
                    all.add(name);
                }
            }
        }
        return all;
    }

    /** Its name when it has one, else its whole address. */
    private static String called(SavedSession one) {
        return one.title().equals(one.host()) ? address(one) : one.title();
    }

    private static String address(SavedSession one) {
        return one.username() + "@" + one.host() + (one.port() == 22 ? "" : ":" + one.port());
    }

    /** What the picked one is, and what can be done with it. */
    private void chosen(KeyRing.Entry key) {
        boolean kept = key.protection().equals(KeyRing.KEPT);
        TextField name = new TextField(key.name());
        name.getStyleClass().add("kfield");
        Runnable rename = () -> {
            String its = name.getText().strip();
            if (its.isEmpty() || its.equals(key.name())) {
                return;
            }
            try {
                ring.rename(key.id(), its);
                list();
            } catch (IOException e) {
                say(Tone.PROBLEM, t("not saved: {0}", e.getMessage()));
            }
        };
        name.setOnAction(event -> rename.run());
        name.focusedProperty().addListener((observable, before, now) -> {
            if (!now && getScene() != null) {
                rename.run();
            }
        });
        section(t("name"), name);
        if (!key.publicOnly()) {
            Label where = Sheet.words(kept ? t("sealed on this PC") : home(key.privateFile()));
            HBox line = new HBox(16, where);
            if (!kept && !gone(key)) {
                line.getChildren().add(Sheet.link(t("show the file"), () -> {
                    try {
                        Host.reveal(Path.of(key.privateFile()));
                    } catch (IOException e) {
                        say(Tone.PROBLEM, t("not opened: {0}", e.getMessage()));
                    }
                }));
            }
            section(t("file"), line);
        }
        section(t("fingerprint"), Sheet.words(key.fingerprint()));
        FlowPane acts = new FlowPane(18, 8);
        acts.getChildren().add(Sheet.link(t("copy the public half"), () -> {
            AccessPane.copy(key.publicLine());
            say(Tone.DONE, t("public half of {0} copied", key.name()));
        }));
        if (!key.publicOnly() && !gone(key)) {
            Button give = Sheet.link(t("use it for a server"), () -> { });
            give.setOnAction(event -> give(key, give));
            acts.getChildren().add(give);
            acts.getChildren().add(Sheet.link(t("sign in with it"), () -> onPick.accept(key.privateFile())));
        }
        Button forget = Sheet.link(t("forget"), () -> forget(key));
        forget.getStyleClass().add("page-link-danger");
        acts.getChildren().add(forget);
        section("", acts);
    }

    /** The saved servers this key can be given to: it signs them in from then on. */
    private void give(KeyRing.Entry key, Button from) {
        if (menu != null) {
            menu.hide();
        }
        List<MenuItem> items = new ArrayList<>();
        for (SavedSession one : store.list()) {
            boolean already = one.auth() == SavedSession.Auth.KEY && same(one.keyFile(), key.privateFile());
            MenuItem item = new MenuItem((one.title().equals(one.host()) ? "" : one.title() + "   ") + address(one)
                    + (already ? "   " + t("already") : ""));
            item.setDisable(already);
            item.setMnemonicParsing(false);
            item.setOnAction(event -> {
                try {
                    store.useKey(one.id(), key.privateFile());
                    onSessions.run();
                    list();
                    say(Tone.DONE, t("{0} now signs in with {1}", one.title(), key.name()));
                } catch (IOException | RuntimeException e) {
                    say(Tone.PROBLEM, t("not saved: {0}", e.getMessage()));
                }
            });
            items.add(item);
        }
        if (items.isEmpty()) {
            MenuItem none = new MenuItem(t("no saved server yet"));
            none.setDisable(true);
            items.add(none);
        }
        menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.getStyleClass().add("redis-context-menu");
        menu.setAutoHide(true);
        menu.show(from, Side.BOTTOM, 0, 4);
    }

    private void forget(KeyRing.Entry key) {
        // A key Kubo keeps sealed has no other copy: forgetting it is deleting it.
        boolean kept = key.protection().equals(KeyRing.KEPT);
        setTitle(t("forget {0}?", key.name()));
        danger(true);
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        draw(List.of(row(key, store.list())), "");
        add(Sheet.words(kept ? t("the sealed key is deleted: nothing signs in with it any more") : t("its files stay.")));
        secondary(t("cancel"), this::list);
        primary(t("forget it"), () -> {
            try {
                if (kept) {
                    KeptKeys.standard().delete(Path.of(key.privateFile()));
                }
                ring.forget(key.id());
                chosen = ring.list().isEmpty() ? "" : ring.list().get(0).id();
                list();
            } catch (IOException e) {
                say(Tone.PROBLEM, e.getMessage());
            }
        });
    }

    private void bring() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("Choose a private key"));
        File ssh = KeyMaker.folder().toFile();
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        File picked = chooser.showOpenDialog(getScene().getWindow());
        if (picked != null) {
            take(picked.toPath());
        }
    }

    void take(Path file) {
        try {
            KeyRing.Entry entry = ring.add(KeyReader.read(file));
            chosen = entry.id();
            list();
            say(Tone.DONE, t("{0} added", entry.name()));
        } catch (IOException e) {
            say(Tone.PROBLEM, e.getMessage() == null ? t("unreadable file") : e.getMessage());
        }
    }

    // A new pair

    /** Only for the previews. */
    void makerForPreview() {
        maker();
    }

    private void maker() {
        setTitle(t("new key"));
        setSubtitle("");
        danger(false);
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        TextField name = new TextField(free("kubo_ed25519"));
        name.getStyleClass().add("kfield");
        Field comment = Field.text(null, "", comment());
        Field phrase = Field.password(null, t("passphrase"));
        Field again = Field.password(null, t("again"));
        Label where = Sheet.quiet("");
        Segments<KeyMaker.Type> type = new Segments<>(List.of(new Cell<>(KeyMaker.Type.ED25519, "ed25519"), new Cell<>(KeyMaker.Type.RSA,
                "rsa 4096")), KeyMaker.Type.ED25519, 2, one -> {
            if (name.getText().startsWith("kubo_")) {
                name.setText(free(one == KeyMaker.Type.RSA ? "kubo_rsa" : "kubo_ed25519"));
            }
        });
        HBox secrets = new HBox(16, phrase, again);
        HBox.setHgrow(phrase, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        section(t("type"), type);
        section(t("name"), new VBox(6, name, where));
        section(t("comment"), comment);
        section(t("passphrase"), secrets);
        secondary("‹ " + t("back"), this::list);
        Button make = primary(t("make the key"), () -> make(type.chosen(), name.getText().strip(), comment.text().strip(), phrase, again));
        Runnable check = () -> {
            String file = name.getText().strip();
            Path path = KeyMaker.validName(file) ? KeyMaker.folder().resolve(file) : null;
            String wrong = path == null ? t("name: letters, digits, . - _") : Files.exists(path) || Files.exists(Path.of(path + ".pub"))
                    ? t("that name is taken") : !KeyMaker.validComment(comment.text().strip()) ? t("comment: letters, digits, spaces, @ . _ -")
                    : !phrase.text().equals(again.text()) ? t("the two passphrases differ") : "";
            where.setText(path == null ? "" : home(path.toString()) + "  ·  " + home(path + ".pub"));
            boolean none = phrase.text().isEmpty();
            draw(List.of(new KeysMap.Row("", file, (type.chosen() == KeyMaker.Type.RSA ? "rsa" : "ed25519") + " · " + (none ? t("no passphrase")
                    : phrase.text().length() < 8 ? t("short passphrase") : t("passphrase")), none || phrase.text().length() < 8 ? MapSigns.AMBER
                    : MapSigns.GREEN, List.of(), true, false)), "");
            say(wrong.isEmpty() ? Tone.NOTE : Tone.PROBLEM, wrong);
            make.setDisable(!wrong.isEmpty());
        };
        name.textProperty().addListener((observable, before, now) -> check.run());
        for (Field one : List.of(comment, phrase, again)) {
            one.input().textProperty().addListener((observable, before, now) -> check.run());
        }
        check.run();
        Platform.runLater(name::requestFocus);
    }

    private void make(KeyMaker.Type type, String name, String comment, Field phrase, Field again) {
        Path file = KeyMaker.folder().resolve(name);
        char[] secret = phrase.text().toCharArray();
        phrase.input().clear();
        again.input().clear();
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("making the key"));
        worker.execute(() -> {
            String wrong = null;
            KeyRing.Entry made = null;
            try {
                made = ring.add(KeyMaker.generate(type, comment, secret, file), file.getFileName().toString());
            } catch (FileAlreadyExistsException e) {
                wrong = t("that name is taken");
            } catch (Exception e) {
                wrong = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                Arrays.fill(secret, '\0');
            }
            String why = wrong;
            KeyRing.Entry entry = made;
            Platform.runLater(() -> {
                if (why != null) {
                    say(Tone.PROBLEM, why);
                    primaryButton().setDisable(false);
                    return;
                }
                chosen = entry.id();
                list();
                AccessPane.copy(entry.publicLine());
                say(Tone.DONE, t("{0} made, its public half is copied", entry.name()));
            });
        });
    }

    private static String free(String base) {
        String name = base;
        for (int i = 2; Files.exists(KeyMaker.folder().resolve(name)) || Files.exists(KeyMaker.folder().resolve(name + ".pub")); i++) {
            name = base + "_" + i;
        }
        return name;
    }

    private static String comment() {
        String user = System.getProperty("user.name", "me").replaceAll("[^A-Za-z0-9._-]", "");
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName().replaceAll("[^A-Za-z0-9._-]", "");
        } catch (IOException e) {
            host = "kubo";
        }
        return (user.isEmpty() ? "me" : user).toLowerCase(Locale.ROOT) + "@" + host.toLowerCase(Locale.ROOT);
    }

    /** A path with the home folder said as ~. */
    static String home(String path) {
        String home = Path.of(System.getProperty("user.home")).toString() + File.separator;
        return path.startsWith(home) ? "~/" + path.substring(home.length()).replace('\\', '/') : path;
    }

    /** The other way: the path that ~ stands for. */
    static String path(String said) {
        return said.startsWith("~/") || said.startsWith("~\\") ? Path.of(System.getProperty("user.home")) + File.separator
                + said.substring(2).replace('/', File.separatorChar) : said;
    }

    static boolean same(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        try {
            return Path.of(a).toAbsolutePath().normalize().equals(Path.of(b).toAbsolutePath().normalize());
        } catch (InvalidPathException notOne) {
            return a.equals(b);
        }
    }
}
