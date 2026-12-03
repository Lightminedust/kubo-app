package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyRing;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A key that signs in as an account: a new one made on this PC, one of this PC's keys, or one pasted.
 *
 * <p>A new key is made here, never on the server: its private half does not travel, and the server needs nothing
 * installed. Its private half is Kubo's to keep, sealed on this PC and opened in memory only to sign in, with a
 * session ready for the account; or it goes to a folder of the user's, as a .ppk or an OpenSSH key, and Kubo writes
 * down nothing about it.
 *
 * <p>The drawing shows whether the sign in will get through before anything is sent; the line at the bottom says
 * what will be done.
 */
final class AddKeyCard extends KuboCard {

    /** How the key comes. */
    enum Way { MAKE, MINE, PASTE }

    /** What the card is asked to do. */
    interface Hands {
        /** Puts a public line in the account's authorized_keys. */
        void add(String publicLine);

        /** Makes a key, writes its private half where asked, and puts its public half on the account. */
        void make(Making making);
    }

    /**
     * A key to make.
     *
     * @param kept       true when Kubo keeps the private half sealed; false for a folder of the user's
     * @param folder     the folder, when not kept
     * @param passphrase what locks the private half in the folder, empty for nothing; wiped once used
     */
    record Making(KeyMaker.Type type, String name, String comment, boolean kept, Path folder,
                  KeyMaker.Format format, char[] passphrase) {
    }

    /** What the card needs to know about where it is. */
    record Context(String host, boolean canSeal, SshdSettings sshd, Standing standing) {
    }

    private final Account account;
    private final Hands hands;
    private final KeyRoute route;
    private final Choice<Way> way;
    private final Choice<Boolean> keeping;
    private final Choice<KeyMaker.Format> format;
    private final Field name;
    private final Field folder;
    private final Field passphrase = Field.password(null, t("passphrase, or nothing"));
    private final Field again = Field.password(null, t("the same again"));
    private final TextArea key = new TextArea();
    private final Field pasted = new Field(null, key);
    private final HBox understood = new HBox(10);
    private final VBox makeBox;
    private final VBox folderBox;
    private final VBox mineBox;
    private final VBox pasteBox;
    private String mineLine = "";

    AddKeyCard(Account account, List<KeyRing.Entry> mine, Context context, Runnable onClose, Hands hands) {
        super(Glyph.Kind.KEY, VIOLET, t("a key for {0}", account.name()), "", onClose);
        this.account = account;
        this.hands = hands;
        setPrefWidth(640);
        route = new KeyRoute(account, context.sshd(), context.standing());
        pin(route);

        List<Option<Way>> ways = new ArrayList<>();
        ways.add(new Option<>(Way.MAKE, Glyph.Kind.PLUS, t("a new one"), t("made on this PC"), GREEN));
        if (!mine.isEmpty()) {
            ways.add(new Option<>(Way.MINE, Glyph.Kind.KEY, t("one of mine"), mine.size() == 1 ? t("1 key")
                    : t("{0} keys", mine.size()), VIOLET));
        }
        ways.add(new Option<>(Way.PASTE, Glyph.Kind.FILE, t("pasted"), t("its public half"), GREY));
        way = new Choice<>(ways, Way.MAKE, picked -> update());
        section(t("the key"), way);

        // A new key: a name, where the private half goes, and for a folder, the file it is written as.
        name = Field.text(null, t("its name"), suggestedName(account.name(), context.host()));
        keeping = new Choice<>(List.of(
                new Option<>(Boolean.TRUE, Glyph.Kind.LOCK, t("kubo keeps it"), t("sealed on this PC"), GREEN,
                        context.canSeal() ? null : t("this PC cannot seal a file")),
                new Option<>(Boolean.FALSE, Glyph.Kind.FOLDER, t("a folder"), t("kubo forgets it"), AMBER)),
                context.canSeal() ? Boolean.TRUE : Boolean.FALSE, picked -> update());
        folder = Field.text(null, t("a folder"), defaultFolder().toString());
        Button browse = ghost(t("choose…"));
        browse.setGraphic(Glyph.of(Glyph.Kind.FOLDER, 12, GREY));
        browse.setOnAction(event -> chooseFolder());
        HBox where = new HBox(10, folder, browse);
        HBox.setHgrow(folder, Priority.ALWAYS);
        where.setAlignment(Pos.TOP_LEFT);
        format = new Choice<>(List.of(
                new Option<>(KeyMaker.Format.PPK, Glyph.Kind.FILE, ".ppk", "PuTTY", VIOLET),
                new Option<>(KeyMaker.Format.OPENSSH, Glyph.Kind.FILE, "OpenSSH", "ssh, git, WinSCP", GREY)),
                KeyMaker.Format.PPK, picked -> update());
        HBox secret = new HBox(10, passphrase, again);
        HBox.setHgrow(passphrase, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        folderBox = new VBox(14, labelled(t("folder"), where), labelled(t("format"), format),
                labelled(t("passphrase"), secret));
        makeBox = new VBox(14, labelled(t("name"), name), labelled(t("private half"), keeping), folderBox);
        for (Field field : List.of(name, folder, passphrase, again)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
        }

        // One of this PC's keys.
        mineBox = new VBox(10);
        if (!mine.isEmpty()) {
            List<Option<String>> options = new ArrayList<>();
            for (KeyRing.Entry entry : mine) {
                String state = entry.publicOnly() ? t("public half") : entry.protection().equals(KeyRing.KEPT)
                        ? t("sealed by kubo") : entry.protection().equals("passphrase") ? t("passphrase")
                        : t("no passphrase");
                options.add(new Option<>(entry.publicLine(), Glyph.Kind.KEY, entry.name(), entry.shortType()
                        + "  ·  " + state, VIOLET, account.holds(entry.fingerprint())
                        ? t("{0} already has this key", account.name()) : null));
            }
            mineBox.getChildren().add(labelled(t("my keys"), new Choice<>(options, null, line -> {
                mineLine = line;
                update();
            })));
        }

        // Pasted.
        key.setWrapText(true);
        key.setPrefRowCount(3);
        key.setPromptText("ssh-ed25519 AAAAC3Nza… you@laptop");
        key.textProperty().addListener((observable, before, now) -> update());
        Button file = ghost(t("a .pub file…"));
        file.setGraphic(Glyph.of(Glyph.Kind.FILE, 12, GREY));
        file.setOnAction(event -> readFile());
        understood.setAlignment(Pos.CENTER_LEFT);
        understood.getStyleClass().add("kunderstood");
        understood.setPadding(new Insets(10, 12, 10, 12));
        pasteBox = new VBox(10, labelled(t("public half"), new VBox(8, pasted, file)), understood);

        add(makeBox);
        add(mineBox);
        add(pasteBox);

        secondary(t("cancel"), onClose);
        primary(t("add it"), this::go).setDisable(true);
        update();
    }

    private static Node labelled(String words, Node content) {
        Label label = new Label(words);
        label.getStyleClass().add("ksection-title");
        return new VBox(9, label, content);
    }

    /** "olivier_srv": the account and the server, in letters a file name takes. */
    static String suggestedName(String account, String host) {
        String raw = account + (host == null || host.isBlank() ? "" : "_" + host);
        String safe = raw.replaceAll("[^A-Za-z0-9._-]", "-");
        if (safe.isEmpty() || !Character.isLetterOrDigit(safe.charAt(0))) {
            safe = "key-" + safe;
        }
        return safe.length() > 60 ? safe.substring(0, 60) : safe;
    }

    /** The folder offered first: the one ssh and PuTTY users already keep keys in. */
    private static Path defaultFolder() {
        return Path.of(System.getProperty("user.home"), ".ssh");
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(t("Where the private half goes"));
        File start = new File(folder.text());
        if (start.isDirectory()) {
            chooser.setInitialDirectory(start);
        }
        File picked = chooser.showDialog(getScene().getWindow());
        if (picked != null) {
            folder.input().setText(picked.getAbsolutePath());
        }
    }

    private void readFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("Choose a public key"));
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(t("Public keys"), "*.pub"),
                new FileChooser.ExtensionFilter(t("All files"), "*.*"));
        File ssh = defaultFolder().toFile();
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        File picked = chooser.showOpenDialog(getScene().getWindow());
        if (picked == null) {
            return;
        }
        try {
            if (picked.length() > 16_384) {
                pasted.say(t("too large"), false);
                return;
            }
            key.setText(Files.readString(picked.toPath(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            pasted.say(t("it could not be read: {0}", e.getMessage()), false);
        }
    }

    void failed(String trouble) {
        say(Tone.PROBLEM, trouble);
        if (primaryButton() != null) {
            primaryButton().setDisable(false);
        }
    }

    /** Only for the previews. */
    void fillForPreview(String text) {
        way.pick(Way.PASTE, false);
        key.setText(text);
        update();
    }

    /** Only for the previews: a key to be made into a folder, with or without a passphrase. */
    void folderForPreview(String path, boolean locked) {
        keeping.pick(Boolean.FALSE, false);
        folder.input().setText(path);
        if (locked) {
            passphrase.input().setText("a long passphrase");
            again.input().setText("a long passphrase");
        }
        update();
    }

    KeyRoute routeForPreview() {
        return route;
    }

    /** Asks for what the card is set to, once it is all there. */
    private void go() {
        if (way.chosen() == Way.MAKE) {
            if (nameProblem() != null || folderProblem() != null || againProblem() != null) {
                return;
            }
            boolean kept = Boolean.TRUE.equals(keeping.chosen());
            String fileName = name.text().strip();
            if (!kept && format.chosen() == KeyMaker.Format.PPK) {
                fileName += ".ppk";
            }
            char[] secret = kept ? new char[0] : passphrase.text().toCharArray();
            passphrase.input().clear();
            again.input().clear();
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("making the key"));
            hands.make(new Making(KeyMaker.Type.ED25519, fileName, comment(), kept,
                    kept ? null : Path.of(folder.text().strip()), format.chosen(), secret));
            return;
        }
        String line = currentLine();
        if (AuthorizedKey.problem(line) == null) {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("adding the key to {0}", account.name()));
            hands.add(line);
        }
    }

    private String currentLine() {
        return way.chosen() == Way.MINE ? mineLine : key.getText() == null ? "" : key.getText().strip();
    }

    /** What the key says it is: its name, which is what a key list shows later. */
    private String comment() {
        String written = name.text().strip().replaceAll("[^A-Za-z0-9@._ -]", "-");
        return written.length() > 80 ? written.substring(0, 80) : written;
    }

    private String nameProblem() {
        String fileName = name.text().strip();
        if (!KeyMaker.validName(fileName)) {
            return t("letters, digits, dots, dashes and underscores");
        }
        if (Boolean.TRUE.equals(keeping.chosen())) {
            return Files.exists(com.kubo.keys.KeptKeys.ROOT.resolve(fileName)) ? t("kubo keeps a key of that name")
                    : null;
        }
        Path file = target();
        if (file != null && (Files.exists(file) || Files.exists(KeyMaker.publicFileOf(file)))) {
            return t("a key of that name is there already");
        }
        return null;
    }

    private String folderProblem() {
        if (Boolean.TRUE.equals(keeping.chosen())) {
            return null;
        }
        String where = folder.text().strip();
        if (where.isEmpty()) {
            return t("pick a folder");
        }
        try {
            Path.of(where);
        } catch (InvalidPathException notAPath) {
            return t("not a folder");
        }
        return null;
    }

    private String againProblem() {
        if (Boolean.TRUE.equals(keeping.chosen())) {
            return null;
        }
        return passphrase.text().equals(again.text()) ? null : t("the two are not the same");
    }

    /** The private file a new key would be written to, or null when the folder is not one. */
    private Path target() {
        try {
            String where = folder.text().strip();
            return where.isEmpty() ? null : Path.of(where).resolve(name.text().strip()
                    + (format.chosen() == KeyMaker.Format.PPK ? ".ppk" : ""));
        } catch (InvalidPathException notAPath) {
            return null;
        }
    }

    private void update() {
        Way chosen = way.chosen();
        shown(makeBox, chosen == Way.MAKE);
        shown(mineBox, chosen == Way.MINE);
        shown(pasteBox, chosen == Way.PASTE);
        boolean kept = Boolean.TRUE.equals(keeping.chosen());
        shown(folderBox, chosen == Way.MAKE && !kept);

        boolean ready;
        String summary;
        if (chosen == Way.MAKE) {
            String nameProblem = nameProblem();
            String folderProblem = folderProblem();
            String againProblem = againProblem();
            name.say(nameProblem == null ? "" : nameProblem, false);
            folder.say(folderProblem == null ? "" : folderProblem, false);
            again.say(againProblem == null || again.text().isEmpty() ? "" : againProblem, false);
            ready = nameProblem == null && folderProblem == null && againProblem == null;
            route.show(ready, false, kept, kept ? "" : folder.text().strip());
            summary = kept ? "ed25519  ·  " + t("sealed by kubo")
                    : "ed25519  ·  " + (format.chosen() == KeyMaker.Format.PPK ? ".ppk" : "OpenSSH") + "  ·  "
                    + (passphrase.text().isEmpty() ? t("no passphrase") : t("passphrase"));
        } else {
            String line = currentLine();
            String trouble = line.isEmpty() ? null : AuthorizedKey.problem(line);
            if (chosen == Way.PASTE) {
                pasted.say(trouble == null ? "" : trouble, false);
            }
            AuthorizedKey parsed = trouble == null && !line.isEmpty() ? AuthorizedKey.parse(0, line) : null;
            boolean held = parsed != null && account.holds(parsed.fingerprint());
            ready = parsed != null && !held;
            understand(parsed, held);
            route.show(parsed != null, held, false, "");
            summary = parsed == null ? "" : parsed.type().replace("ssh-", "") + "  ·  "
                    + (parsed.comment().isBlank() ? t("no name") : parsed.comment());
        }
        String refusal = route.refusal();
        if (!summary.isEmpty() && !refusal.isEmpty()) {
            summary += "  ·  " + refusal;
        }
        say(Tone.NOTE, summary);
        if (primaryButton() != null) {
            primaryButton().setText(chosen == Way.MAKE ? t("make and add") : t("add it"));
            primaryButton().setDisable(!ready);
        }
    }

    /** The key pasted, as Kubo understood it: its type, fingerprint and name. */
    private void understand(AuthorizedKey parsed, boolean held) {
        understood.getChildren().clear();
        boolean shown = parsed != null && way.chosen() == Way.PASTE;
        shown(understood, shown);
        if (!shown) {
            return;
        }
        Label kind = new Label(parsed.type().replace("ssh-", ""));
        kind.getStyleClass().add("ktile-title");
        Label print = new Label(parsed.fingerprint());
        print.getStyleClass().add("ktile-line");
        Label called = new Label(parsed.comment().isBlank() ? t("no name") : parsed.comment());
        called.getStyleClass().add("ktile-line");
        VBox words = new VBox(2, kind, print, called);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        understood.getChildren().addAll(Glyph.badge(Glyph.Kind.KEY, 34, held ? AMBER : GREEN), words);
        if (held) {
            understood.getChildren().add(locked(t("already there"), t("{0} already has this key", account.name())));
        }
    }

    private static void shown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** Wipes a passphrase that was never sent. */
    static void wipe(char[] secret) {
        if (secret != null) {
            Arrays.fill(secret, '\0');
        }
    }

    /** The folder a key was written to, as words. */
    static String home(Path path) {
        String home = System.getProperty("user.home");
        String text = path.toString();
        return text.toLowerCase(Locale.ROOT).startsWith(home.toLowerCase(Locale.ROOT))
                ? "~" + text.substring(home.length()) : text;
    }
}
