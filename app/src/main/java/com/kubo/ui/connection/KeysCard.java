package com.kubo.ui.connection;

import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.platform.Host;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Pulse;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The keys of this computer that Kubo knows: which ones, locked or not, which servers they open. Makes a new
 * pair, takes in one that exists, gives a saved session its key.
 *
 * <p>The private halves stay in their own files, locked by their passphrase, in the folder ssh reads them from.
 * This card keeps their paths and fingerprints, never a private key and never a passphrase.
 */
final class KeysCard extends StackPane {

    private static final Color CYAN = Color.web("#35e8ff");
    private static final Color VIOLET = Color.web("#b58cff");
    private static final Color AMBER = Color.web("#ffb347");
    private static final Color GREY = Color.web("#6b6b80");

    private final KeyRing ring;
    private final SessionStore store;
    private final Runnable onClose;
    private final Runnable onSessionsChanged;
    private final Consumer<String> onPick;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-keys");
        thread.setDaemon(true);
        return thread;
    });
    private final VBox card = new VBox(14);
    private final VBox rows = new VBox(0);
    private final Label status = new Label();
    private final Pulse working = new Pulse();
    private String lit;
    private ContextMenu menu;

    /**
     * @param onPick            puts a key's file in the connection form
     * @param onSessionsChanged told when a saved session was given a key
     */
    KeysCard(KeyRing ring, SessionStore store, Consumer<String> onPick, Runnable onSessionsChanged, Runnable onClose) {
        this.ring = ring;
        this.store = store;
        this.onPick = onPick;
        this.onSessionsChanged = onSessionsChanged;
        this.onClose = () -> {
            worker.shutdownNow();
            onClose.run();
        };
        card.getStyleClass().addAll("float-card", "redis-help");
        card.setPadding(new Insets(22, 26, 18, 26));
        card.setPrefWidth(700);
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        card.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                this.onClose.run();
                event.consume();
            }
        });
        getChildren().add(card);
        showList();
    }

    // The list

    void showList() {
        Label title = new Label("my keys");
        title.getStyleClass().add("fetch-host");
        Label under = new Label("on this computer");
        under.getStyleClass().add("home-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button make = action("new key", event -> showMaker());
        make.getStyleClass().add("apps-lit");
        Button bring = action("import", event -> importKey());
        Button close = action("close", event -> onClose.run());
        HBox top = new HBox(14, title, under, spacer, make, bring, close);
        top.setAlignment(Pos.BASELINE_LEFT);

        Label note = new Label("the private halves stay in their files, locked by their passphrase. kubo keeps "
                + "their paths and fingerprints, never a key or a passphrase.");
        note.getStyleClass().add("home-muted");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);

        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        scroll.setPrefViewportHeight(330);
        scroll.setMaxHeight(440);

        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        working.setRunning(false);
        working.setVisible(false);
        working.setManaged(false);
        card.getChildren().setAll(top, note, scroll, working, status);
        fill();
    }

    private void fill() {
        rows.getChildren().clear();
        List<KeyRing.Entry> keys = ring.list();
        List<SavedSession> sessions = store.list();
        if (keys.isEmpty()) {
            Label empty = new Label("no key yet. new key makes a pair in " + home(KeyMaker.folder().toString())
                    + ", import takes one you already have.");
            empty.getStyleClass().add("home-muted");
            empty.setWrapText(true);
            empty.setPadding(new Insets(24, 0, 24, 0));
            rows.getChildren().add(empty);
            return;
        }
        for (KeyRing.Entry key : keys) {
            rows.getChildren().add(row(key, sessions));
        }
    }

    /** One key: a mark of its type, its name, whether it is locked, where it lives, what it opens. */
    private VBox row(KeyRing.Entry key, List<SavedSession> sessions) {
        boolean missing = !key.publicOnly() && !Files.exists(Path.of(key.privateFile()));
        Color colour = key.publicOnly() || missing ? GREY : key.type().equals("ssh-ed25519") ? CYAN : VIOLET;
        Canvas mark = mark(colour);
        Label name = new Label(key.name());
        name.getStyleClass().add(key.id().equals(lit) ? "apps-mini-name-on" : "apps-mini-name");
        Label type = new Label(key.shortType());
        type.getStyleClass().add("home-muted");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label lock = new Label(missing ? "file not there" : key.publicOnly() ? "public half only"
                : key.protection().equals("passphrase") ? "locked by a passphrase"
                : key.protection().equals("none") ? "no passphrase" : "");
        lock.getStyleClass().add(missing ? "port-alert" : key.protection().equals("none") ? "fetch-note"
                : key.publicOnly() ? "port-what" : "journal-ok");
        lock.setMinWidth(Region.USE_PREF_SIZE);
        if (key.protection().equals("none") && !missing) {
            lock.setTooltip(new Tooltip("whoever copies this file signs in with it. a key with a passphrase is "
                    + "useless to them"));
        }
        HBox head = new HBox(10, mark, name, type, gap, lock);
        head.setAlignment(Pos.CENTER_LEFT);

        String where = key.publicOnly() ? "someone else's key, to put on servers" : home(key.privateFile());
        Label facts = new Label(shortPrint(key.fingerprint()) + "   " + where);
        facts.getStyleClass().add("port-quiet");
        facts.setPadding(new Insets(0, 0, 0, 28));

        List<String> used = new ArrayList<>();
        for (SavedSession session : sessions) {
            if (session.auth() == SavedSession.Auth.KEY && !key.publicOnly() && samePath(session.keyFile(),
                    key.privateFile())) {
                used.add(session.username() + "@" + session.host() + (session.port() == 22 ? "" : ":" + session.port()));
            }
        }
        for (KeyRing.Placement place : key.placements()) {
            if (!used.contains(place.words())) {
                used.add(place.words());
            }
        }
        Label opens = new Label(used.isEmpty() ? "on no server kubo knows of yet" : "opens " + String.join("  ·  ",
                used));
        opens.getStyleClass().add(used.isEmpty() ? "home-muted" : "fetch-value");
        opens.setWrapText(true);
        opens.setMinHeight(Region.USE_PREF_SIZE);
        opens.setPadding(new Insets(0, 0, 0, 28));

        HBox actions = new HBox(14);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(4, 0, 0, 28));
        actions.getChildren().add(action("copy public half", event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(key.publicLine());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            say(true, "the public half of " + key.name() + " is copied: paste it in a server's users screen, "
                    + "add a key");
        }));
        if (!key.publicOnly() && !missing) {
            Button use = action("use for…", null);
            use.setOnAction(event -> useMenu(key, use));
            actions.getChildren().add(use);
            actions.getChildren().add(action("in the form", event -> {
                onPick.accept(key.privateFile());
                onClose.run();
            }));
            actions.getChildren().add(action("show the file", event -> {
                try {
                    Host.reveal(Path.of(key.privateFile()));
                } catch (IOException e) {
                    say(false, "the folder could not be opened: " + e.getMessage());
                }
            }));
        }
        Region push = new Region();
        HBox.setHgrow(push, Priority.ALWAYS);
        Button forget = action("forget", event -> forget(key));
        forget.getStyleClass().add("port-danger");
        forget.setTooltip(new Tooltip("off this list. the files stay where they are"));
        actions.getChildren().addAll(push, forget);

        VBox box = new VBox(4, head, facts, opens, actions);
        box.getStyleClass().add(key.id().equals(lit) ? "apps-mini-row-on" : "apps-mini-row");
        box.setPadding(new Insets(10, 10, 10, 10));
        return box;
    }

    /** A small key drawn in the type's colour. */
    private static Canvas mark(Color colour) {
        Canvas canvas = new Canvas(18, 18);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(colour.deriveColor(0, 1, 0.25, 1));
        gc.fillRoundRect(0, 0, 18, 18, 5, 5);
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(0.5, 0.5, 17, 17, 5, 5);
        gc.strokeOval(3.5, 6, 6, 6);
        gc.strokeLine(9.5, 9, 14.5, 9);
        gc.strokeLine(12.5, 9, 12.5, 11.5);
        return canvas;
    }

    /** The saved sessions this key can be given to: it signs them in from then on. */
    private void useMenu(KeyRing.Entry key, Button anchor) {
        if (menu != null) {
            menu.hide();
        }
        List<MenuItem> items = new ArrayList<>();
        for (SavedSession session : store.list()) {
            String words = session.username() + "@" + session.host() + (session.port() == 22 ? "" : ":" + session.port());
            boolean already = session.auth() == SavedSession.Auth.KEY && samePath(session.keyFile(), key.privateFile());
            MenuItem item = new MenuItem(already ? words + "  ·  already" : words);
            item.setDisable(already);
            item.setMnemonicParsing(false);
            item.setOnAction(event -> giveTo(key, session));
            items.add(item);
        }
        if (items.isEmpty()) {
            MenuItem none = new MenuItem("no saved session yet");
            none.setDisable(true);
            items.add(none);
        }
        menu = new ContextMenu(items.toArray(new MenuItem[0]));
        menu.getStyleClass().add("redis-context-menu");
        menu.setAutoHide(true);
        menu.show(anchor, javafx.geometry.Side.BOTTOM, 0, 4);
    }

    private void giveTo(KeyRing.Entry key, SavedSession session) {
        try {
            store.useKey(session.id(), key.privateFile());
            onSessionsChanged.run();
            lit = key.id();
            fill();
            say(true, session.username() + "@" + session.host() + " signs in with " + key.name() + " from now on. "
                    + "its public half has to be on the server: connect once the old way, then users, add a key");
        } catch (IOException | RuntimeException e) {
            say(false, "the session could not be changed: " + e.getMessage());
        }
    }

    private void forget(KeyRing.Entry key) {
        Region question = new ConfirmCard("forget " + key.name() + "?", "it goes off this list. its files stay in "
                + (key.publicOnly() ? "the folder they came from" : home(key.privateFile()))
                + ", and the servers that have it still accept it.", null, "forget it", false, done -> {
                    try {
                        ring.forget(key.id());
                        done.accept(null);
                        getChildren().remove(getChildren().size() - 1);
                        fill();
                    } catch (IOException e) {
                        done.accept(e.getMessage());
                    }
                }, () -> getChildren().remove(getChildren().size() - 1));
        StackPane over = new StackPane(question);
        over.getStyleClass().add("picker-scrim");
        getChildren().add(over);
    }

    private void importKey() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose a key: the private file, or a .pub");
        File ssh = KeyMaker.folder().toFile();
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        File picked = chooser.showOpenDialog(getScene().getWindow());
        if (picked == null) {
            return;
        }
        try {
            KeyReader.Read read = KeyReader.read(picked.toPath());
            KeyRing.Entry entry = ring.add(read);
            lit = entry.id();
            fill();
            say(true, entry.name() + " is on the list" + (read.privateFile().isEmpty()
                    ? ": its public half, to put on servers" : ""));
        } catch (IOException e) {
            say(false, e.getMessage() == null ? "that file could not be read" : e.getMessage());
        }
    }

    // A new pair

    /** Only for the previews. */
    void makerForPreview() {
        showMaker();
    }

    private void showMaker() {
        Label title = new Label("new key");
        title.getStyleClass().add("fetch-host");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button back = action("back", event -> showList());
        HBox top = new HBox(14, title, spacer, back);
        top.setAlignment(Pos.BASELINE_LEFT);

        ToggleGroup types = new ToggleGroup();
        ToggleButton ed25519 = chip("ed25519 · recommended");
        ToggleButton rsa = chip("rsa 4096");
        ed25519.setToggleGroup(types);
        rsa.setToggleGroup(types);
        ed25519.setSelected(true);
        types.selectedToggleProperty().addListener((observable, before, now) -> {
            if (now == null) {
                before.setSelected(true);
            }
        });
        Label typeNote = new Label("rsa only for old servers that do not know ed25519");
        typeNote.getStyleClass().add("home-muted");

        TextField name = new TextField(freeName("kubo_ed25519"));
        TextField comment = new TextField(defaultComment());
        PasswordField phrase = new PasswordField();
        PasswordField again = new PasswordField();
        phrase.setPromptText("passphrase");
        again.setPromptText("the same again");
        types.selectedToggleProperty().addListener((observable, before, now) -> {
            if (name.getText().startsWith("kubo_")) {
                name.setText(freeName(now == rsa ? "kubo_rsa" : "kubo_ed25519"));
            }
        });
        Label where = new Label();
        where.getStyleClass().add("home-muted");
        Label phraseNote = new Label();
        phraseNote.setWrapText(true);
        phraseNote.setMinHeight(Region.USE_PREF_SIZE);
        Label problem = new Label();
        problem.getStyleClass().add("card-problem");
        problem.setWrapText(true);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        problem.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(problem, Priority.ALWAYS);
        Button make = new Button("make it");
        make.getStyleClass().addAll("primary-button", "compact-button");
        make.setMinWidth(Region.USE_PREF_SIZE);

        Runnable check = () -> {
            String file = name.getText().strip();
            Path path = KeyMaker.folder().resolve(file.isEmpty() ? "_" : file);
            where.setText("→ " + home(path.toString()) + "  and  " + home(path + ".pub"));
            String trouble = null;
            if (!KeyMaker.validName(file)) {
                trouble = "a file name: letters, digits, dot, dash, underscore";
            } else if (Files.exists(path) || Files.exists(Path.of(path + ".pub"))) {
                trouble = "a key of that name is already there: kubo never writes over a key";
            } else if (!KeyMaker.validComment(comment.getText().strip())) {
                trouble = "the comment: letters, digits, spaces and @ . _ - only";
            } else if (!phrase.getText().equals(again.getText())) {
                trouble = "the two passphrases are not the same";
            }
            boolean none = phrase.getText().isEmpty();
            phraseNote.setText(none ? "no passphrase: whoever copies the file signs in with it. allowed, not advised"
                    : phrase.getText().length() < 8 ? "short: a passphrase is only as strong as it is long"
                    : "it locks the file: copied without it, the key is worth nothing");
            phraseNote.getStyleClass().setAll("label", none ? "fetch-note" : phrase.getText().length() < 8
                    ? "fetch-note" : "journal-ok");
            problem.setText(trouble == null ? "" : trouble);
            make.setDisable(trouble != null);
        };
        name.textProperty().addListener((observable, before, now) -> check.run());
        comment.textProperty().addListener((observable, before, now) -> check.run());
        phrase.textProperty().addListener((observable, before, now) -> check.run());
        again.textProperty().addListener((observable, before, now) -> check.run());
        check.run();

        make.setOnAction(event -> {
            KeyMaker.Type type = types.getSelectedToggle() == rsa ? KeyMaker.Type.RSA : KeyMaker.Type.ED25519;
            Path file = KeyMaker.folder().resolve(name.getText().strip());
            String note = comment.getText().strip();
            char[] secret = phrase.getText().toCharArray();
            phrase.clear();
            again.clear();
            make.setDisable(true);
            working.setText(type == KeyMaker.Type.RSA ? "making a 4096-bit rsa key: a few seconds" : "making the key");
            working.setRunning(true);
            working.setVisible(true);
            working.setManaged(true);
            worker.execute(() -> {
                String trouble = null;
                KeyRing.Entry made = null;
                try {
                    KeyMaker.Made pair = KeyMaker.generate(type, note, secret, file);
                    made = ring.add(pair, file.getFileName().toString());
                } catch (FileAlreadyExistsException e) {
                    trouble = "a key of that name is already there";
                } catch (Exception e) {
                    trouble = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                } finally {
                    Arrays.fill(secret, '\0');
                }
                String outcome = trouble;
                KeyRing.Entry entry = made;
                Platform.runLater(() -> {
                    working.setRunning(false);
                    working.setVisible(false);
                    working.setManaged(false);
                    if (outcome != null) {
                        problem.setText(outcome);
                        make.setDisable(false);
                        return;
                    }
                    lit = entry.id();
                    showList();
                    ClipboardContent content = new ClipboardContent();
                    content.putString(entry.publicLine());
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                    say(true, entry.name() + " is made, and its public half copied. give it to a session with "
                            + "use for, then put it on the server from its users screen");
                });
            });
        });

        HBox typeRow = new HBox(8, ed25519, rsa);
        typeRow.setAlignment(Pos.CENTER_LEFT);
        HBox phraseRow = new HBox(10, phrase, again);
        HBox.setHgrow(phrase, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        Button cancel = action("cancel", event -> showList());
        HBox buttons = new HBox(16, problem, cancel, make);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().setAll(top,
                line("type", new VBox(6, typeRow, typeNote)),
                line("name", new VBox(6, name, where)),
                line("comment", comment),
                line("phrase", new VBox(6, phraseRow, phraseNote)),
                working, buttons);
        name.requestFocus();
    }

    private String freeName(String base) {
        String name = base;
        for (int i = 2; Files.exists(KeyMaker.folder().resolve(name)) || Files.exists(KeyMaker.folder().resolve(name
                + ".pub")); i++) {
            name = base + "_" + i;
        }
        return name;
    }

    private static String defaultComment() {
        String user = System.getProperty("user.name", "me").replaceAll("[^A-Za-z0-9._-]", "");
        String host;
        try {
            host = java.net.InetAddress.getLocalHost().getHostName().replaceAll("[^A-Za-z0-9._-]", "");
        } catch (IOException e) {
            host = "kubo";
        }
        return (user.isEmpty() ? "me" : user).toLowerCase(Locale.ROOT) + "@" + host.toLowerCase(Locale.ROOT);
    }

    // Small pieces

    private void say(boolean good, String text) {
        status.getStyleClass().setAll("label", good ? "card-success" : "card-problem");
        status.setText(text);
    }

    private static HBox line(String key, javafx.scene.Node value) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(70);
        HBox row = new HBox(12, name, value);
        row.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(value, Priority.ALWAYS);
        return row;
    }

    private static Button action(String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (handler != null) {
            button.setOnAction(handler);
        }
        return button;
    }

    private static ToggleButton chip(String text) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("service-chip");
        button.setFocusTraversable(false);
        return button;
    }

    private static String shortPrint(String fingerprint) {
        return fingerprint.length() > 24 ? fingerprint.substring(0, 23) + "…" : fingerprint;
    }

    /** A path with the home folder said as ~. */
    static String home(String path) {
        String home = System.getProperty("user.home");
        return path.startsWith(home) ? "~" + path.substring(home.length()).replace('\\', '/') : path;
    }

    private static boolean samePath(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        try {
            return Path.of(a).toAbsolutePath().normalize().equals(Path.of(b).toAbsolutePath().normalize());
        } catch (RuntimeException e) {
            return a.equals(b);
        }
    }
}
