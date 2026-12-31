package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Hops;
import com.kubo.connection.Knock;
import com.kubo.connection.AddressBook;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SshLine;
import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.keys.KeptKeys;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Check;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.Spinner;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

/** The way in to one server, saved or new: where it is, through whom, what signs in, what is kept of it, and the key it is known by. */
final class AccessPane extends VBox {

    interface Host {
        /** @param settled true once somebody is done with the address: it can be looked at */
        void edited(boolean settled);

        void connect();

        void cancel();

        void wake();

        List<KeyRing.Entry> mine();

        /** The other servers it can go through. */
        List<SavedSession> others();

        /** This computer's own chooser, or null when nothing was chosen. */
        String choose(String near);

        /** Forgets the password or the passphrase that is kept. */
        void forget();

        void remove();

        void keys();

        /** The addresses that may be meant while one is typed. */
        List<AddressBook.Known> known();

        /** One of them was meant: it is filled in with all that is kept of it. */
        void take(String id);

        /** The keys the agents of this computer hold, told on this thread. */
        void agents(java.util.function.Consumer<com.kubo.keys.KeyAgents.Look> heard);

        /**
         * The servers a text goes through, each with what signs in to it.
         *
         * @throws IllegalArgumentException when one of them cannot be read
         */
        List<Hops.Between> hops(String said, String user);
    }

    /** What repairs a failure, in a word. */
    record Cure(String words, Runnable act) {
    }

    private static final double NAMES = 88;

    private final Host host;
    private final boolean remembers;
    private final Label title = new Label();
    private final HBox acts = new HBox(14);
    private final VBox rows = new VBox();
    private final ScrollPane scroll = new ScrollPane(rows);

    private final TextField target = field(t("user@host, or an ssh command"));
    private final AddressHints targets;
    private final AddressHints jumps;
    private final Label answer = Sheet.quiet("");
    private final TextField jump = field(Words.context("route", "directly"));
    private final Button through = Sheet.link(t("choose"), () -> { });
    private final HopRows hops;
    private final Segments<Auth> mode;
    private final PasswordField password = secret(t("password"));
    private final TextField keyFile = field(t("private key file"));
    private final Label keySaid = Sheet.quiet("");
    private final PasswordField phrase = secret(t("passphrase"));
    private final VBox passwordBox;
    private final VBox keyBox;
    private final AgentKeys agents;
    private final Button forgetPassword = Sheet.link(t("forget it"), () -> { });
    private final Button forgetPhrase = Sheet.link(t("forget it"), () -> { });
    private final Check save;
    private final Check remember;
    private final HBox trusted = new HBox(12);
    /** Shown once there is something to say of them. */
    private final HBox trustedRow;
    private final HBox commandRow;
    private final Label command = Sheet.quiet("");

    private final Label problem = Sheet.words("");
    private final FlowPane cures = new FlowPane(16, 6);
    private final Button connect = new Button(t("connect"));
    private final Button cancel = Sheet.link(t("cancel"), () -> { });
    private final Button wake = Sheet.link(t("wake it up"), () -> { });
    private final VBox foot = new VBox(8);

    private SavedSession saved;
    private boolean filling;
    private ContextMenu menu;

    /** @param passage what an attempt goes through: shown while there is one */
    AccessPane(Host host, boolean remembers, Passage passage) {
        this.host = host;
        this.remembers = remembers;
        hops = new HopRows(new HopRows.Hands() {
            @Override
            public List<KeyRing.Entry> mine() {
                return host.mine();
            }

            @Override
            public String choose(String near) {
                return host.choose(near);
            }

            @Override
            public void open(String id) {
                host.take(id);
            }

            @Override
            public void changed() {
                between(true);
                edited(false);
            }
        }, remembers);
        mode = new Segments<>(List.of(new Cell<>(Auth.PASSWORD, t("password")), new Cell<>(Auth.KEY, t("key")), new Cell<>(Auth.AGENT, t("agent"))),
                Auth.PASSWORD, 3, one -> {
            shape();
            edited(false);
        }).tight();
        agents = new AgentKeys(host::agents, () -> edited(false));
        save = new Check(t("this server"), "", true, on -> shape());
        remember = new Check(t("its password"), "", false, on -> { });
        title.getStyleClass().add("way-title");
        title.setMnemonicParsing(false);
        title.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        acts.setAlignment(Pos.CENTER_RIGHT);
        HBox top = new HBox(12, title, gap, acts);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(2, 10, 8, 0));

        forgetPassword.setOnAction(event -> host.forget());
        forgetPhrase.setOnAction(event -> host.forget());
        through.setOnAction(event -> chooseJump());
        passwordBox = new VBox(5, beside(password, forgetPassword));
        Button mine = Sheet.link(t("choose"), () -> { });
        mine.setOnAction(event -> chooseMine(mine));
        Button browse = Sheet.link(t("browse"), () -> {
            String its = host.choose(keyFile());
            if (its != null) {
                name(its);
                edited(true);
            }
        });
        HBox ways = new HBox(16, mine, browse);
        ways.setAlignment(Pos.CENTER_LEFT);
        // The end of a path says which key it is: it is brought back in sight once the field has its width.
        keyFile.widthProperty().addListener((observable, before, now) -> javafx.application.Platform.runLater(() -> {
            if (!keyFile.isFocused()) {
                keyFile.home();
                keyFile.end();
            }
        }));
        keyBox = new VBox(7, keyFile, keySaid, ways, beside(phrase, forgetPhrase));
        trusted.setAlignment(Pos.CENTER_LEFT);

        targets = new AddressHints(target, false, host::known, its -> {
            if (its.id().isEmpty()) {
                write(target, its);
                edited(true);
            } else {
                host.take(its.id());
            }
        });
        jumps = new AddressHints(jump, true, this::others, its -> {
            write(jump, its);
            between(true);
        });
        row(t("address"), targets.place(), answer);
        row(t("through"), beside(jumps.place(), through), hops);
        row(t("opens with"), mode, passwordBox, keyBox, agents);
        FlowPane keeps = new FlowPane(20, 6, save, remember);
        keeps.setPrefWrapLength(200);
        if (!remembers) {
            keeps.getChildren().add(Sheet.quiet(t("not available on this system")));
        }
        row(t("keep"), keeps);
        trustedRow = row(t("host key"), trusted);
        Sheet.show(trustedRow, false);
        trusted.getChildren().addListener((javafx.collections.ListChangeListener<Node>) change ->
                Sheet.show(trustedRow, trusted.getChildren().stream().anyMatch(one -> !(one instanceof Label its) || !its.getText().isEmpty())));
        command.setWrapText(false);
        Button copy = Sheet.link(t("copy"), () -> { });
        copy.setOnAction(event -> {
            copy(command.getText().replaceFirst("^\\$ ", ""));
            copy.setText(t("copied"));
        });
        command.textProperty().addListener((observable, before, now) -> copy.setText(t("copy")));
        HBox line = beside(command, copy);
        commandRow = row(t("command"), line);
        Sheet.show(commandRow, false);

        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        rows.setPadding(new Insets(0, 10, 4, 0));

        connect.getStyleClass().addAll("kprimary", "bench-apply");
        connect.setMinWidth(USE_PREF_SIZE);
        connect.setDefaultButton(true);
        connect.setOnAction(event -> host.connect());
        cancel.setOnAction(event -> host.cancel());
        wake.setOnAction(event -> host.wake());
        Region push = new Region();
        HBox.setHgrow(push, Priority.ALWAYS);
        HBox buttons = new HBox(18, push, cancel, wake, connect);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        Sheet.tone(problem, "bad");
        foot.getChildren().setAll(passage, problem, cures, buttons);
        Sheet.show(passage, false);
        foot.getStyleClass().add("bench-foot");
        foot.setMinHeight(USE_PREF_SIZE);
        problem("", List.of());
        Sheet.show(cancel, false);
        Sheet.show(wake, false);

        getStyleClass().add("make-form");
        setMinHeight(0);
        getChildren().setAll(top, scroll, foot, targets, jumps);
        scroll.vvalueProperty().addListener((observable, before, now) -> {
            targets.hide();
            jumps.hide();
        });

        target.textProperty().addListener((observable, before, now) -> {
            if (!filling && now.length() - before.length() > 3) {
                // Pasted: an ssh command is taken apart, once the field is done with it.
                Platform.runLater(() -> pasted(now));
            }
            edited(false);
        });
        target.focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                pasted(target.getText());
                edited(true);
            }
        });
        jump.textProperty().addListener((observable, before, now) -> {
            between(false);
            edited(false);
        });
        jump.focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                between(true);
                tell();
            }
        });
        keyFile.textProperty().addListener((observable, before, now) -> edited(false));
        password.textProperty().addListener((observable, before, now) -> {
            if (!now.isEmpty() && saysProblem()) {
                edited(false);
            }
        });
        phrase.textProperty().addListener((observable, before, now) -> {
            if (!now.isEmpty() && saysProblem()) {
                edited(false);
            }
        });
        shape();
    }

    private void write(TextField field, AddressBook.Offer its) {
        (field == target ? targets : jumps).settle(its.address());
        field.setText(its.address());
        field.end();
    }

    /** The servers that can be in between: the saved ones, but the one that is asked for. */
    private List<AddressBook.Known> others() {
        SshTarget its = parsed();
        List<Hops.Between> there = hops.hops();
        return host.others().stream().filter(one -> its == null || !one.host().equals(its.host()) || one.port() != its.port())
                .filter(one -> there.stream().noneMatch(hop -> hop.target().equals(one.target())))
                .map(one -> new AddressBook.Known(one.id(), one.title().equals(one.host()) ? "" : one.title(), one.username(), one.host(),
                one.port()))
                .toList();
    }

    /**
     * Reads who is in between.
     *
     * @param settled false while it is typed: only what is there already is told
     */
    private void between(boolean settled) {
        List<Hops.Between> read = List.of();
        try {
            SshTarget its = parsed();
            read = jump().isEmpty() ? read : host.hops(jump(), its == null ? System.getProperty("user.name", "root") : its.username());
        } catch (IllegalArgumentException notYet) {
            // Said when it is tried.
        }
        if (settled || read.stream().map(Hops.Between::target).toList().equals(hops.hops().stream().map(Hops.Between::target).toList())
                || read.isEmpty()) {
            hops.show(read, auth(), auth() == Auth.KEY ? keyFile() : "", save.on());
        }
    }

    /** The servers in between as they stand now, or null when one of them cannot be read. */
    List<Hops.Between> hops() {
        between(true);
        return hops.hops().isEmpty() && !jump().isEmpty() ? null : hops.hops();
    }

    HopRows between() {
        return hops;
    }

    /** What else could sign in to one of them, asked for where it is shown. */
    void askAccess(Hops.Between one) {
        scroll.setVvalue(0);
        hops.choose(one);
    }

    /** One a key file signs in to the last server in between of. */
    void jumpKey(String file) {
        if (!file.isEmpty()) {
            between(true);
            hops.lastWith(file);
            between(true);
            tell();
        }
    }

    // Building

    private static TextField field(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.getStyleClass().add("kfield");
        field.setMinWidth(40);
        return field;
    }

    private static PasswordField secret(String prompt) {
        PasswordField field = new PasswordField();
        field.setPromptText(prompt);
        field.getStyleClass().add("kfield");
        field.setMinWidth(40);
        return field;
    }

    private static HBox beside(Region wide, Node after) {
        wide.setMinWidth(0);
        wide.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(wide, Priority.ALWAYS);
        HBox both = new HBox(12, wide, after);
        both.setAlignment(Pos.CENTER_LEFT);
        return both;
    }

    private HBox row(String name, Node... content) {
        Label called = Sheet.quiet(name);
        called.setMinWidth(NAMES);
        called.setPrefWidth(NAMES);
        called.setMaxWidth(NAMES);
        called.setPadding(new Insets(5, 8, 0, 0));
        VBox side = new VBox(6, content);
        side.setMinWidth(0);
        side.setAlignment(Pos.CENTER_LEFT);
        side.setMinHeight(26);
        HBox.setHgrow(side, Priority.ALWAYS);
        HBox row = new HBox(called, side);
        row.setPadding(new Insets(6, 0, 6, 0));
        row.getStyleClass().add("bench-row");
        rows.getChildren().add(row);
        return row;
    }

    static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    // What is asked

    String target() {
        return target.getText().strip();
    }

    SshTarget parsed() {
        try {
            return SshTarget.parse(target());
        } catch (IllegalArgumentException notYet) {
            return null;
        }
    }

    String jump() {
        return jump.getText().strip();
    }

    Auth auth() {
        return mode.chosen();
    }

    /** The key of the agent that signs in, as a session keeps it; empty for any of them. */
    String agentKey() {
        return agents.wanted();
    }

    /** Without the quotes Windows puts around a path it copies. */
    String keyFile() {
        String its = keyFile.getText().strip();
        return KeysSheet.path(its.length() >= 2 && its.startsWith("\"") && its.endsWith("\"") ? its.substring(1, its.length() - 1) : its);
    }

    /** What was typed to sign in; it is gone from the fields once it is taken. */
    String take() {
        PasswordField from = auth() == Auth.KEY ? phrase : password;
        String its = from.getText();
        password.clear();
        phrase.clear();
        return its;
    }

    boolean typed() {
        return auth() != Auth.AGENT && !(auth() == Auth.KEY ? phrase : password).getText().isEmpty();
    }

    boolean saves() {
        return save.on();
    }

    boolean keepsSecret() {
        return save.on() && remember.on() && remembers && auth() != Auth.AGENT;
    }

    void askSecret() {
        if (auth() == Auth.AGENT) {
            agents.ask();
            javafx.application.Platform.runLater(this::agentsInSight);
            return;
        }
        (auth() == Auth.KEY ? phrase : password).requestFocus();
    }

    /** What is chosen among the keys of the agents, at the top of what is seen. */
    void agentsInSight() {
        double seen = scroll.getViewportBounds().getHeight();
        double hidden = rows.getHeight() - seen;
        if (hidden > 0) {
            scroll.setVvalue(Math.clamp(rows.sceneToLocal(mode.localToScene(0, 0)).getY() / hidden, 0, 1));
        }
    }

    void handForPreview(com.kubo.keys.KeyAgent agent, Path file) {
        agents.hand(agent, file);
    }

    void hintsForPreview(String typed, boolean account) {
        target.setText(typed);
        target.positionCaret(account ? typed.indexOf('@') : typed.length());
        applyCss();
        layout();
        targets.look();
    }

    void askTarget() {
        target.requestFocus();
        if (target().startsWith("@")) {
            // Only who signs in is missing.
            target.positionCaret(0);
            targets.look();
        } else {
            target.selectAll();
        }
    }

    void askKey() {
        keyFile.requestFocus();
    }

    // What is shown

    /** One that is kept. */
    void fill(SavedSession session) {
        saved = session;
        put(session.target().toString(), session.jump(), session.auth(), session.keyFile(), session.remembersSecret());
    }

    /** One that is not: what is known of it already, or nothing. */
    void fresh(String address, String jump, String keyFile) {
        saved = null;
        put(address, jump, keyFile.isEmpty() ? Auth.PASSWORD : Auth.KEY, keyFile, false);
    }

    /** One an agent signs in to. @param key as a session keeps it, or empty for any of them */
    void freshByAgent(String address, String jump, String key) {
        saved = null;
        put(address, jump, Auth.AGENT, key, false);
    }

    /** The agent signs in from now on. @param key as a session keeps it, or empty for any of them */
    void agent(String key) {
        agents.want(key);
        signWith(Auth.AGENT);
    }

    private void put(String address, String via, Auth auth, String key, boolean kept) {
        filling = true;
        targets.settle(address);
        target.setText(address);
        jumps.settle(via);
        hops.clear();
        jump.setText(via);
        mode.choose(auth);
        name(auth == Auth.AGENT ? "" : key);
        agents.want(auth == Auth.AGENT ? key : "");
        password.clear();
        phrase.clear();
        save.put(true);
        remember.put(kept);
        between(true);
        filling = false;
        problem("", List.of());
        shape();
        tell();
    }

    /** The one that was filled in is no longer the one that is asked for. */
    void letGo() {
        saved = null;
        shape();
    }

    /** A key file, as short as it can be said without naming another. */
    private void name(String file) {
        String said = KeysSheet.home(file);
        keyFile.setText(KeysSheet.path(said).equals(file) ? said : file);
        keyFile.end();
    }

    void signWith(Auth auth) {
        mode.choose(auth);
        shape();
        edited(false);
    }

    void key(String file) {
        mode.choose(Auth.KEY);
        name(file);
        shape();
        edited(true);
    }

    private void edited(boolean settled) {
        tell();
        if (!filling) {
            host.edited(settled);
        }
    }

    private void pasted(String text) {
        SshLine line = SshLine.read(text);
        if (line == null || !text.equals(target.getText())) {
            return;
        }
        target.setText(line.target());
        if (!line.jump().isEmpty()) {
            jumps.settle(line.jump());
            jump.setText(line.jump());
        }
        if (!line.key().isEmpty()) {
            key(line.key());
        }
        between(true);
        jumpKey(line.jumpKey());
        target.end();
    }

    /** What is shown depends on what signs in, and on what is kept. */
    private void shape() {
        boolean key = auth() == Auth.KEY;
        boolean kept = saved != null && saved.remembersSecret() && saved.auth() == auth();
        boolean agent = auth() == Auth.AGENT;
        if (agent) {
            agents.need();
        }
        Sheet.show(agents, agent);
        Sheet.show(passwordBox, auth() == Auth.PASSWORD);
        Sheet.show(keyBox, key);
        password.setPromptText(kept ? t("remembered") : t("password"));
        phrase.setPromptText(kept ? t("remembered") : t("passphrase"));
        Sheet.show(forgetPassword, kept);
        Sheet.show(forgetPhrase, kept);
        ((Label) remember.getChildren().get(1)).setText(key ? t("its passphrase") : t("its password"));
        Sheet.show(remember, !agent);
        remember.setDisable(!save.on() || !remembers);
        remember.setOpacity(remember.isDisabled() ? 0.4 : 1);
        if (!save.on()) {
            remember.put(false);
        }
        between(false);
        title.setText(saved == null ? t("new server") : saved.title());
        acts.getChildren().setAll(saved == null ? List.of() : List.of(Sheet.link(t("remove"), this::sure)));
    }

    /** Taken out of the list only once it was said twice. */
    private void sure() {
        Button yes = Sheet.link(t("remove it"), host::remove);
        yes.getStyleClass().add("page-link-danger");
        acts.getChildren().setAll(Sheet.link(t("keep it"), this::shape), yes);
    }

    /** What the fields amount to: the key file that is named, and the command all this stands for. */
    private void tell() {
        SshTarget its = parsed();
        String via = jump();
        boolean key = auth() == Auth.KEY;
        Sheet.show(commandRow, its != null);
        command.setText(its == null ? "" : "$ ssh " + (key && !keyFile().isEmpty() ? "-i " + quoted(KeysSheet.home(keyFile())) + " " : "")
                + (via.isEmpty() ? "" : through(via)) + (its.port() == 22 ? "" : "-p " + its.port() + " ") + its.username() + "@" + its.host());
        String protection = protection(keyFile());
        KeyRing.Entry known = !key ? null : host.mine().stream().filter(one -> !one.publicOnly() && KeysSheet.same(one.privateFile(), keyFile()))
                .findFirst().orElse(null);
        boolean sealed = protection.equals(KeyRing.KEPT);
        String words = protection.equals("missing") ? t("file not there") : sealed ? t("sealed by kubo") : protection.equals("none")
                ? t("no passphrase") : "";
        keySaid.setText(!words.isEmpty() || known == null ? words : known.shortType());
        Sheet.show(keySaid, !keySaid.getText().isEmpty());
        Sheet.tone(keySaid, protection.equals("missing") ? "bad" : "");
        // A key that opens by itself asks for nothing.
        Sheet.show(phrase.getParent(), !protection.equals("none") && !sealed && !protection.equals("missing") && !keyFile().isEmpty());
    }

    /** As ssh is told who is in between: with -J, it takes the key of the end for the end only. */
    private String through(String via) {
        List<Hops.Between> all = hops.hops();
        if (all.size() == 1) {
            Hops.Between one = all.get(0);
            String file = one.by() == null ? auth() == Auth.KEY ? keyFile() : "" : one.by().auth() == Auth.KEY ? one.by().keyFile() : "";
            if (!file.isEmpty()) {
                SshTarget its = one.target();
                return "-o ProxyCommand=\"ssh -i " + quoted(KeysSheet.home(file)).replace('"', '\'') + " -W %h:%p " + (its.port() == 22 ? ""
                        : "-p " + its.port() + " ") + its.username() + "@" + its.host() + "\" ";
            }
        }
        return "-J " + (all.isEmpty() ? via : Hops.text(all.stream().map(Hops.Between::target).toList())) + " ";
    }

    private static String quoted(String path) {
        return path.contains(" ") ? "\"" + path + "\"" : path;
    }

    /** "none", "passphrase", sealed, "missing", or empty when that cannot be told. */
    private static String protection(String file) {
        // A folder of the network could keep the screen waiting: such a key is tried as it is.
        if (file.isEmpty() || file.startsWith("\\\\") || file.startsWith("//")) {
            return "";
        }
        try {
            Path path = Path.of(file);
            return !Files.isRegularFile(path) ? "missing" : KeptKeys.holds(path) ? KeyRing.KEPT : KeyReader.protectionOf(path);
        } catch (InvalidPathException notOne) {
            return "missing";
        }
    }

    /** Whether it answers, said under its address. */
    void answer(Knock knock, boolean asking, String road) {
        SshTarget its = parsed();
        String words = its == null ? "" : knock == null ? asking ? t("asked") : road : switch (knock.found()) {
            case SSH -> t("answers in {0} ms", knock.millis()) + (!knock.system().isEmpty() ? " · " + knock.system() : knock.program().isEmpty()
                    ? "" : " · " + knock.program());
            case OTHER -> t("something answers, not ssh");
            case REFUSED -> t("port {0} closed", its.port());
            case SILENT -> t("no answer");
            case NO_NAME -> t("unknown name");
        };
        answer.setText(words);
        Sheet.tone(answer, knock == null ? "" : knock.answers() ? "good" : knock.found() == Knock.Found.SILENT ? "warn" : "bad");
        Sheet.show(answer, !words.isEmpty());
    }

    /** The key it is known by. @param all null while that is read */
    void trusted(List<KnownHosts.Kept> all) {
        trusted.getChildren().clear();
        if (all == null || all.isEmpty()) {
            trusted.getChildren().add(Sheet.quiet(all == null ? "" : t("never seen")));
            return;
        }
        SshConnection.HostKey one = all.get(0).key();
        Label print = Sheet.quiet(one.fingerprint().substring(0, Math.min(19, one.fingerprint().length())) + "…");
        print.setWrapText(false);
        print.setMinWidth(USE_PREF_SIZE);
        Button copy = Sheet.link(t("copy"), () -> { });
        copy.setOnAction(event -> {
            copy(one.fingerprint());
            copy.setText(t("copied"));
        });
        Label known = Sheet.tone(Sheet.quiet(t("known")), "good");
        known.setMinWidth(USE_PREF_SIZE);
        // Where it is written, all of them when it is known by several.
        com.kubo.ui.Tips.later(known, all.stream().map(its -> its.key().algorithm() + "  " + HostKeyTalk.where(its))
                .collect(java.util.stream.Collectors.joining("\n")));
        trusted.getChildren().setAll(known, print, copy);
    }

    void problem(String words, List<Cure> all) {
        problem.setText(words);
        Sheet.tone(problem, "bad");
        Sheet.show(problem, !words.isEmpty());
        cures.getChildren().setAll(all.stream().map(one -> Sheet.link(one.words(), one.act())).toList());
        Sheet.show(cures, !all.isEmpty());
    }

    boolean saysProblem() {
        return !problem.getText().isEmpty();
    }

    /** Nothing came of it, and nothing is broken. */
    void quietly(String words) {
        problem(words, List.of());
        Sheet.tone(problem, "warn");
    }

    /** Whether Enter connects. */
    void leads(boolean on) {
        connect.setDefaultButton(on);
    }

    void wakes(boolean can) {
        Sheet.show(wake, can);
    }

    /** @param doing what goes on, or null when nothing does */
    void busy(String doing) {
        boolean on = doing != null;
        rows.setMouseTransparent(on);
        rows.setOpacity(on ? 0.45 : 1);
        rows.setDisable(on);
        acts.setDisable(on);
        connect.setDisable(on);
        connect.setGraphic(on ? spinner() : null);
        connect.setText(on ? doing : t("connect"));
        cancel.setText(t("cancel"));
        Sheet.show(cancel, on);
    }

    private static Spinner spinner() {
        Spinner spinner = new Spinner();
        spinner.getStyleClass().add("way-spinner");
        return spinner;
    }

    /** It is open: until the page goes, it can still be closed again. */
    void done(String words) {
        busy(words);
        cancel.setText(t("disconnect"));
        connect.setGraphic(null);
    }

    // Menus

    private void chooseJump() {
        List<MenuItem> items = new java.util.ArrayList<>();
        List<MenuItem> after = new java.util.ArrayList<>();
        for (AddressBook.Known one : others()) {
            String address = Hops.address(new SshTarget(one.user(), one.host(), one.port()));
            String words = one.title().isEmpty() ? address : one.title() + "   " + address;
            items.add(item(words, () -> through(address, false)));
            after.add(item(words, () -> through(address, true)));
        }
        if (!jump().isEmpty()) {
            if (!after.isEmpty()) {
                javafx.scene.control.Menu then = new javafx.scene.control.Menu(t("then through"));
                then.getItems().setAll(after);
                items.add(new javafx.scene.control.SeparatorMenuItem());
                items.add(then);
            }
            items.add(item(Words.context("route", "directly"), () -> through("", false)));
        }
        if (items.isEmpty()) {
            MenuItem none = item(t("no other server saved"), () -> { });
            none.setDisable(true);
            items.add(none);
        }
        menu(through, items);
    }

    private void through(String address, boolean after) {
        String all = after ? jump().replaceFirst("[,\\s]+$", "") + "," + address : address;
        jumps.settle(all);
        jump.setText(all);
        jump.end();
        between(true);
        edited(true);
    }

    private void chooseMine(Button from) {
        List<MenuItem> items = new java.util.ArrayList<>();
        for (KeyRing.Entry one : host.mine()) {
            if (!one.publicOnly()) {
                items.add(item(one.name() + "   " + one.shortType() + (one.protection().equals("passphrase") ? "   " + t("locked") : ""), () -> {
                    name(one.privateFile());
                    edited(true);
                }));
            }
        }
        if (!items.isEmpty()) {
            items.add(new javafx.scene.control.SeparatorMenuItem());
        }
        items.add(item(items.isEmpty() ? t("make a key") : t("all of them"), host::keys));
        menu(from, items);
    }

    private static MenuItem item(String words, Runnable act) {
        MenuItem item = new MenuItem(words);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> act.run());
        return item;
    }

    private void menu(Node from, List<MenuItem> items) {
        if (menu != null) {
            menu.hide();
        }
        menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.getStyleClass().add("redis-context-menu");
        menu.setAutoHide(true);
        menu.show(from, Side.BOTTOM, 0, 4);
    }
}
