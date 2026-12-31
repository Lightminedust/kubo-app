package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyRing;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.look.Worn;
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
 * A key for an account: a new one, one of this PC's, one that is pasted or read from a file, or the ones somebody shows on
 * GitHub.
 *
 * <p>A new key is made on this PC and only its public half is sent. Its private half is Kubo's to keep, sealed on this PC and
 * opened in memory only to sign in, with a session ready for the account; or it goes to a folder of the user's, as a .ppk or an
 * OpenSSH key, and Kubo writes down nothing about it.
 */
final class AddKeyCard extends Sheet {

    /** How the key comes. */
    enum Way { MAKE, MINE, PASTE, GITHUB }

    /** What the window is asked to do. */
    interface Hands {
        /** Puts these public lines in the account's authorized_keys. */
        void add(List<String> publicLines);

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
    record Making(KeyMaker.Type type, String name, String comment, boolean kept, Path folder, KeyMaker.Format format, char[] passphrase) {
    }

    /** What the window needs to know about where it is. */
    record Context(String host, boolean canSeal, UsersReport report, GitHubPick.Source github) {
    }

    private final Account account;
    private final Person one;
    private final RouteStrip route = new RouteStrip();
    private final Context context;
    private final Hands hands;
    private final Segments<Way> way;
    private final Segments<Boolean> keeping;
    private final Segments<KeyMaker.Format> format;
    private final Field name;
    private final Field folder;
    private final Field passphrase = Field.password(null, t("passphrase, or nothing"));
    private final Field again = Field.password(null, t("the same again"));
    private final TextArea key = new TextArea();
    private final Field pasted = new Field(null, key);
    private final VBox makeBox;
    private final VBox folderBox;
    private final VBox mineBox = new VBox();
    private final VBox mineRow;
    private final VBox pasteRow;
    private final GitHubPick github;
    private final VBox hubRow;
    private String mineLine = "";
    private List<KeyRing.Entry> mine;

    AddKeyCard(Account account, List<KeyRing.Entry> mine, Context context, Runnable onClose, Hands hands) {
        super(t("a key for {0}", account.name()), onClose);
        this.account = account;
        this.context = context;
        this.hands = hands;
        this.mine = mine;
        one = Person.of(context.report(), account);
        pin(route);

        List<Cell<Way>> ways = new ArrayList<>(List.of(new Cell<>(Way.MAKE, t("a new one"))));
        if (!mine.isEmpty()) {
            ways.add(new Cell<>(Way.MINE, t("one of mine")));
        }
        ways.add(new Cell<>(Way.PASTE, t("pasted")));
        ways.add(new Cell<>(Way.GITHUB, "GitHub"));
        way = new Segments<>(ways, Way.MAKE, picked -> update());
        github = new GitHubPick(context.github(), account::holds, this::update);
        section(t("key"), way);

        // A new key: a name, where the private half goes, and for a folder, the file it is written as.
        name = Field.text(null, "", suggestedName(account.name(), context.host()));
        keeping = new Segments<>(List.of(new Cell<>(Boolean.TRUE, t("kubo keeps it"), t("sealed on this PC"), context.canSeal() ? null
                : t("this PC cannot seal a file")), new Cell<>(Boolean.FALSE, t("in a folder"), t("kubo forgets it"))), context.canSeal()
                ? Boolean.TRUE : Boolean.FALSE, picked -> update());
        folder = Field.text(null, "", defaultFolder().toString());
        HBox where = new HBox(18, folder, link(t("choose…"), this::chooseFolder));
        HBox.setHgrow(folder, Priority.ALWAYS);
        where.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        format = new Segments<>(List.of(new Cell<>(KeyMaker.Format.PPK, ".ppk", "PuTTY"), new Cell<>(KeyMaker.Format.OPENSSH, "OpenSSH",
                "ssh, git, WinSCP")), KeyMaker.Format.PPK, picked -> update());
        HBox secret = new HBox(24, passphrase, again);
        HBox.setHgrow(passphrase, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        folderBox = new VBox(16, row(t("folder"), where), row(t("format"), format), row(t("locked by"), secret));
        makeBox = new VBox(16, row(t("name"), name), row(t("private half"), keeping), folderBox);
        for (Field field : List.of(name, folder, passphrase, again)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
        }
        drawMine();

        key.setWrapText(true);
        key.setPrefRowCount(4);
        key.setMinHeight(28 + 4 * 19);
        key.setPromptText("ssh-ed25519 AAAAC3Nza… you@laptop");
        key.textProperty().addListener((observable, before, now) -> update());
        HBox file = new HBox(link(t("a .pub file…"), this::readFile));
        add(makeBox);
        mineRow = section(t("this PC"), mineBox);
        pasteRow = section(t("public half"), new VBox(10, pasted, file));
        hubRow = section(t("on github"), github);
        primary(t("add"), this::go).setDisable(true);
        update();
    }

    /** The keys of this PC, the one that is picked in full light. */
    private void drawMine() {
        List<HBox> lines = new ArrayList<>();
        for (KeyRing.Entry entry : mine) {
            boolean has = account.holds(entry.fingerprint());
            String state = has ? t("it has this key already") : entry.publicOnly() ? t("public half") : entry.protection().equals(KeyRing.KEPT)
                    ? t("sealed by kubo") : entry.protection().equals("passphrase") ? t("passphrase") : t("no passphrase");
            boolean on = entry.publicLine().equals(mineLine);
            Label called = name(entry.name());
            if (!on) {
                Worn.style(called, "-fx-text-fill: " + (has ? "#6b6b80" : "#a9abbd") + ";");
            }
            HBox line = line(called, quiet(entry.shortType() + ", " + state));
            line.setPadding(new javafx.geometry.Insets(8, 12, 8, 12));
            if (on) {
                line.getStyleClass().add("sheet-picked");
            }
            lines.add(has ? line : pick(line, () -> {
                mineLine = entry.publicLine();
                drawMine();
                update();
            }));
        }
        mineBox.getChildren().setAll(lines(lines));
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
        way.choose(Way.PASTE);
        key.setText(text);
        update();
    }

    /** Only for the previews: a key to be made into a folder, with or without a passphrase. */
    void folderForPreview(String path, boolean locked) {
        keeping.choose(Boolean.FALSE);
        folder.input().setText(path);
        if (locked) {
            passphrase.input().setText("a long passphrase");
            again.input().setText("a long passphrase");
        }
        update();
    }

    /** Asks for what the window is set to, once it is all there. */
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
            hands.make(new Making(KeyMaker.Type.ED25519, fileName, comment(), kept, kept ? null : Path.of(folder.text().strip()), format
                    .chosen(), secret));
            return;
        }
        List<String> lines = way.chosen() == Way.GITHUB ? github.taken() : List.of(currentLine());
        if (!lines.isEmpty() && lines.stream().allMatch(line -> AuthorizedKey.problem(line) == null)) {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("adding the key to {0}", account.name()));
            hands.add(lines);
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
            return Files.exists(com.kubo.keys.KeptKeys.ROOT.resolve(fileName)) ? t("kubo keeps a key of that name") : null;
        }
        Path file = target();
        return file != null && (Files.exists(file) || Files.exists(KeyMaker.publicFileOf(file))) ? t("a key of that name is there already")
                : null;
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
        return Boolean.TRUE.equals(keeping.chosen()) || passphrase.text().equals(again.text()) ? null : t("the two are not the same");
    }

    /** The private file a new key would be written to, or null when the folder is not one. */
    private Path target() {
        try {
            String where = folder.text().strip();
            return where.isEmpty() ? null : Path.of(where).resolve(name.text().strip() + (format.chosen() == KeyMaker.Format.PPK ? ".ppk" : ""));
        } catch (InvalidPathException notAPath) {
            return null;
        }
    }

    /** Why a key would not get in once it is there, or empty when it would. */
    private String refusal() {
        SshdSettings sshd = context.report().sshd();
        if (sshd.readable() && !sshd.keys()) {
            return t("ssh refuses keys");
        }
        if (account.root() && sshd.readable() && sshd.rootLogin().equalsIgnoreCase("no")) {
            return t("ssh lets nobody in as root");
        }
        if (!account.canSignIn()) {
            return t("{0} opens no session", account.name());
        }
        return context.report().standing(account.name()).ended() ? t("{0} is shut out for now", account.name()) : "";
    }

    private void update() {
        if (primaryButton() == null) {
            return;
        }
        Way chosen = way.chosen();
        boolean kept = Boolean.TRUE.equals(keeping.chosen());
        show(makeBox, chosen == Way.MAKE);
        show(folderBox, !kept);
        show(mineRow, chosen == Way.MINE);
        show(pasteRow, chosen == Way.PASTE);
        show(hubRow, chosen == Way.GITHUB);
        boolean ready;
        if (chosen == Way.MAKE) {
            String nameProblem = nameProblem();
            String folderProblem = folderProblem();
            String againProblem = againProblem();
            name.say(nameProblem == null ? "" : nameProblem, false);
            folder.say(folderProblem == null ? "" : folderProblem, false);
            again.say(againProblem == null || again.text().isEmpty() ? "" : againProblem, false);
            ready = nameProblem == null && folderProblem == null && againProblem == null;
        } else if (chosen == Way.GITHUB) {
            ready = !github.taken().isEmpty();
        } else {
            String line = currentLine();
            String trouble = line.isEmpty() ? null : AuthorizedKey.problem(line);
            AuthorizedKey parsed = trouble == null && !line.isEmpty() ? AuthorizedKey.parse(0, line) : null;
            boolean held = parsed != null && account.holds(parsed.fingerprint());
            ready = parsed != null && !held;
            if (chosen == Way.PASTE) {
                pasted.say(trouble != null ? trouble : parsed == null ? "" : held ? t("it has this key already") : AccountWords.type(parsed) + "  "
                        + (parsed.comment().isBlank() ? "" : parsed.comment() + "  ") + parsed.fingerprint(), ready);
            }
        }
        say(Tone.NOTE, "");
        primaryButton().setText(chosen == Way.MAKE ? t("make and add") : t("add"));
        primaryButton().setDisable(!ready);
        draw(ready);
    }

    /** The way the key opens, or where it is stopped. */
    private void draw(boolean ready) {
        String called = switch (way.chosen()) {
            case MAKE -> name.text().strip();
            case MINE -> mine.stream().filter(entry -> entry.publicLine().equals(mineLine)).map(KeyRing.Entry::name).findFirst().orElse(t(
                    "a key"));
            case PASTE -> ready ? AuthorizedKey.parse(0, currentLine()).label() : t("a key");
            case GITHUB -> github.taken().size() > 1 ? t("{0} keys", github.taken().size()) : github.taken().isEmpty() ? t("a key") : github
                    .field().text().strip();
        };
        String refusal = refusal();
        RouteStrip.Stop gate = refusal.isEmpty() ? Routes.gate(one.report()) : RouteStrip.gate(FineSigns.FAULT, refusal);
        List<RouteStrip.Stop> all = List.of(RouteStrip.earth(t("internet")), RouteStrip.key(called.isEmpty() ? t("a key") : called), gate, Routes
                .who(one), Routes.to(one));
        if (!refusal.isEmpty()) {
            route.show(all, 2);
        } else if (ready) {
            route.show(all);
        } else {
            route.waits(all, 1);
        }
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
        return text.toLowerCase(Locale.ROOT).startsWith(home.toLowerCase(Locale.ROOT)) ? "~" + text.substring(home.length()) : text;
    }
}
