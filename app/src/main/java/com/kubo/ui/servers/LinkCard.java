package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.SavedSession;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.files.FileBrowser;
import com.kubo.links.Access;
import com.kubo.links.AdminReach;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.model.files.DirectoryListing;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Makes a link from this server to another, changes what one may do, or removes one.
 *
 * <p>The other server is reached through this one, as an account that can become root there: that is what makes
 * the account the link signs in with. Then the rights; then the link is made step by step, each step's verdict in
 * the journal's words. A link whose server is open with root already skips the first step.
 */
final class LinkCard extends KuboCard {

    /** What the card is for. */
    enum Purpose { MAKE, CHANGE, REMOVE }

    /** What the card asks of its screen. */
    interface Hands {
        void close();

        /** The links changed here: read them again. */
        void changed(String name);

        /** Opens the server a link goes to. */
        void open(String name);

        /** Shows the other server's folders over the screen, opened at a path. */
        void pickFolder(PathPicker.Lister lister, String start, Consumer<String> chosen);
    }

    /**
     * The account over there that acts as root: one reached for this card, or the session's own when the server is
     * open with root.
     */
    private interface Admin {
        RemoteRunner runner();

        boolean elevated();

        boolean needsPassword();

        boolean sudo(char[] password);

        PathPicker.Lister folders();

        void close();
    }

    private final Purpose purpose;
    private final Link link;
    private final ServerConnection connection;
    private final CommandService commands;
    private final LinkService links;
    private final String hostname;
    private final String me;
    private final SessionStore store;
    private final ExecutorService worker;
    private final Hands hands;
    private final LinkPicture picture = new LinkPicture();

    private final Field address;
    private final Field user;
    private final Field password = Field.password(t("password"), "");
    private final Field keyFile = Field.text(t("key file on this computer"), "~/.ssh/id_ed25519", "");
    private final Field passphrase = Field.password(t("passphrase"), "");
    private Choice<SavedSession.Auth> auth;
    private final com.kubo.ui.connection.AgentKeys agents = new com.kubo.ui.connection.AgentKeys(this::askAgents, () -> { });
    private final VBox secrets = new VBox(10);
    private SavedSession saved;
    /** The other server as reached from this one. */
    private SshTarget reached;

    private Admin admin;
    private LinkService.Look look;
    private String other = "";
    private Field nameField;
    private Field accountField;
    private Field sudoField;
    private RightsForm rights;
    private boolean named = true;
    private volatile boolean closed;

    /**
     * @param link     the link to change or remove; null to make one
     * @param hostname this server's name, written into the account's description over there
     * @param me       the account this server is signed in with
     * @param session  the other server's own session, open with root, or null
     */
    LinkCard(Purpose purpose, Link link, ServerConnection connection, CommandService commands, LinkService links,
             String hostname, String me, SessionStore store, ExecutorService worker,
             com.kubo.session.Server session, Hands hands) {
        super(purpose == Purpose.REMOVE ? Glyph.Kind.TRASH : Glyph.Kind.LINK,
                purpose == Purpose.REMOVE ? RED : CYAN, title(purpose, link), "", hands::close);
        this.purpose = purpose;
        this.link = link;
        this.connection = connection;
        this.commands = commands;
        this.links = links;
        this.hostname = hostname != null && !hostname.isBlank() ? hostname
                : connection == null ? "" : connection.target().host();
        this.me = me != null && !me.isBlank() ? me : connection == null ? "" : connection.target().username();
        this.store = store;
        this.worker = worker;
        this.hands = hands;
        setPrefWidth(660);
        address = Field.text(t("address, as {0} reaches it", this.hostname), "db-01.example.org:22",
                link == null ? "" : link.address());
        user = Field.text(t("account over there"), "root", this.me);
        picture(picture);
        if (session != null && session.open() && session.root() != null && session.root().isElevated()) {
            admin = sessionAdmin(session);
            other = session.name();
            afterReach();
        } else {
            stepReach();
        }
    }

    /** A link to make to this address: only the account is left to say. */
    void to(String host) {
        address.input().setText(host);
    }

    private static String title(Purpose purpose, Link link) {
        return switch (purpose) {
            case MAKE -> t("link a server");
            case CHANGE -> t("rights of {0}", link.name());
            case REMOVE -> t("remove {0}", link.name());
        };
    }

    /** Closes what the card opened over there. */
    void dispose() {
        closed = true;
        Admin open = admin;
        admin = null;
        if (open != null) {
            worker.execute(open::close);
        }
    }

    // Step 1: reach the other server through this one

    private void stepReach() {
        clearBody();
        clearActions();
        drawPicture(LinkPicture.Stage.PLANNED);
        if (store != null) {
            FlowPane known = new FlowPane(8, 8);
            VBox section = section(t("known to kubo"), known);
            Parts.show(section, false);
            store.whenReady(() -> Platform.runLater(() -> {
                known.getChildren().clear();
                for (SavedSession session : store.list()) {
                    if (connection != null && session.host().equals(connection.target().host())) {
                        continue;
                    }
                    known.getChildren().add(KuboCard.smallQuiet(session.username() + "@" + session.host()
                            + (session.port() == 22 ? "" : ":" + session.port()), () -> fill(session)));
                }
                Parts.show(section, !known.getChildren().isEmpty());
            }));
        }
        address.input().textProperty().addListener((observable, before, now) -> drawPicture(LinkPicture.Stage.PLANNED));
        section(t("the other server"), new VBox(10, address, user));

        auth = new Choice<>(List.of(
                new Option<>(SavedSession.Auth.PASSWORD, Glyph.Kind.LOCK, t("password"), "", CYAN),
                new Option<>(SavedSession.Auth.KEY, Glyph.Kind.KEY, t("key file"), "", CYAN),
                new Option<>(SavedSession.Auth.AGENT, Glyph.Kind.KEY, t("key agent"), "", CYAN)), SavedSession.Auth.PASSWORD, its -> drawAuth());
        section(t("sign in with"), new VBox(10, auth, secrets));
        drawAuth();
        secondary(t("cancel"), hands::close);
        primary(com.kubo.i18n.Words.context("verb", "reach"), this::reach);
    }

    private void drawAuth() {
        if (auth.chosen() == SavedSession.Auth.AGENT) {
            agents.need();
            secrets.getChildren().setAll(agents);
        } else if (auth.chosen() == SavedSession.Auth.KEY) {
            Button browse = KuboCard.smallQuiet(t("browse"), this::browseKey);
            HBox row = new HBox(10, keyFile, browse);
            row.setAlignment(Pos.BOTTOM_LEFT);
            HBox.setHgrow(keyFile, Priority.ALWAYS);
            secrets.getChildren().setAll(row, passphrase);
        } else {
            secrets.getChildren().setAll(password);
        }
    }

    private void askAgents(java.util.function.Consumer<com.kubo.keys.KeyAgents.Look> heard) {
        worker.execute(() -> {
            com.kubo.keys.KeyAgents.Look its = com.kubo.keys.KeyAgents.look();
            Platform.runLater(() -> heard.accept(its));
        });
    }

    private void browseKey() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        java.io.File ssh = new java.io.File(System.getProperty("user.home"), ".ssh");
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        java.io.File picked = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (picked != null) {
            keyFile.input().setText(picked.getAbsolutePath());
        }
    }

    /** Fills the fields from a session saved on this computer; its remembered secret is used if none is typed. */
    private void fill(SavedSession session) {
        saved = session;
        address.input().setText(session.host() + (session.port() == 22 ? "" : ":" + session.port()));
        user.input().setText(session.username());
        boolean key = session.auth() == SavedSession.Auth.KEY;
        auth.pick(session.auth(), false);
        agents.want(session.auth() == SavedSession.Auth.AGENT ? session.keyFile() : "");
        drawAuth();
        if (key && session.keyFile() != null) {
            keyFile.input().setText(session.keyFile());
        }
        password.say(session.remembersSecret() && !key ? t("remembered") : "", true);
        passphrase.say(session.remembersSecret() && key ? t("remembered") : "", true);
    }

    private void reach() {
        address.say("", true);
        String typed = address.text().strip();
        if (typed.isEmpty()) {
            address.say(t("host or host:port"), false);
            return;
        }
        SshTarget target;
        try {
            target = SshTarget.parse(user.text().strip() + "@" + typed);
        } catch (IllegalArgumentException wrong) {
            address.say(t("host or host:port"), false);
            return;
        }
        boolean agent = auth.chosen() == SavedSession.Auth.AGENT;
        boolean key = auth.chosen() == SavedSession.Auth.KEY;
        Path keyPath = null;
        if (key) {
            String file = keyFile.text().strip();
            if (file.startsWith("~")) {
                file = System.getProperty("user.home") + file.substring(1);
            }
            try {
                keyPath = file.isEmpty() ? null : Path.of(file);
            } catch (InvalidPathException wrong) {
                keyPath = null;
            }
            if (keyPath == null) {
                keyFile.say(t("choose a key file"), false);
                return;
            }
        }
        char[] typedSecret = (key ? passphrase : password).text().toCharArray();
        password.input().clear();
        passphrase.input().clear();
        SavedSession from = !agent && saved != null && saved.sameAs(target, key ? SavedSession.Auth.KEY : SavedSession.Auth.PASSWORD,
                key ? keyFile.text().strip() : null) && saved.remembersSecret() && typedSecret.length == 0 ? saved : null;
        if (!key && !agent && typedSecret.length == 0 && from == null) {
            password.say(t("type the password"), false);
            return;
        }
        body().setDisable(true);
        say(Tone.WORKING, t("reaching {0} through {1}", target.host(), hostname));
        Path finalKey = keyPath;
        String held = agent ? agents.wanted().split(" ", 2)[0] : null;
        worker.execute(() -> {
            char[] secret = typedSecret;
            if (from != null) {
                try {
                    secret = store.secret(from);
                } catch (IOException unreadable) {
                    fail(t("saved secret unreadable: {0}", unreadable.getMessage()));
                    return;
                }
            }
            SshCredentials credentials = held != null ? new SshCredentials.Agent(held) : finalKey != null
                    ? new SshCredentials.KeyFile(finalKey, secret)
                    : new SshCredentials.Password(secret);
            AdminReach opened;
            try {
                opened = AdminReach.open(connection, target, credentials, this::askHostKey,
                        entry -> commands.add(entry, CommandService.Origin.LINKS));
            } catch (SshConnectionException failed) {
                fail(failed.getMessage());
                return;
            } finally {
                Arrays.fill(secret, '\0');
            }
            Platform.runLater(() -> {
                if (closed) {
                    worker.execute(opened::close);
                    return;
                }
                admin = reachAdmin(opened);
                reached = target;
                other = target.host();
                afterReach();
            });
        });
    }

    private void fail(String why) {
        Platform.runLater(() -> {
            if (closed) {
                return;
            }
            body().setDisable(false);
            say(Tone.PROBLEM, Parts.lower(why == null ? t("the server did not answer") : why));
        });
    }

    /** Asked from the reaching thread when Kubo meets the other server for the first time. */
    private boolean askHostKey(SshConnection.HostKey key) {
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        Platform.runLater(() -> {
            if (closed) {
                decision.complete(false);
                return;
            }
            Label host = KuboCard.mono(key.host());
            Label print = KuboCard.mono(key.algorithm() + "  " + key.fingerprint());
            print.setWrapText(true);
            Button refuse = KuboCard.smallQuiet(t("refuse"), () -> decision.complete(false));
            Button trust = KuboCard.small(t("trust"), () -> decision.complete(true));
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox actions = new HBox(10, gap, refuse, trust);
            VBox block = KuboCard.block(AMBER, KuboCard.pill(t("new server"), AMBER), host, print, actions);
            body().getChildren().add(0, block);
            body().setDisable(false);
            for (Node node : body().getChildren()) {
                if (node != block) {
                    node.setDisable(true);
                }
            }
            say(Tone.NOTE, t("trust this server?"));
            decision.whenComplete((answer, problem) -> Platform.runLater(() -> {
                body().getChildren().remove(block);
                body().getChildren().forEach(node -> node.setDisable(false));
                body().setDisable(true);
                say(Tone.WORKING, t("reaching {0} through {1}", key.host(), hostname));
            }));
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

    /** Reached: what it says of itself is read, then the next step. */
    private void afterReach() {
        if (purpose != Purpose.MAKE) {
            stepRights();
            return;
        }
        body().setDisable(true);
        say(Tone.WORKING, t("reading {0}", other));
        String account = LinkService.accountFor(hostname);
        Admin reached = admin;
        worker.execute(() -> {
            LinkService.Look seen;
            try {
                seen = LinkService.look(reached.runner(), account);
            } catch (RuntimeException failed) {
                fail(failed.getMessage());
                return;
            }
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                look = seen;
                if (!seen.hostname().isBlank()) {
                    other = seen.hostname();
                }
                stepRights();
            });
        });
    }

    // Step 2: the rights

    private void stepRights() {
        clearBody();
        clearActions();
        body().setDisable(false);
        say(Tone.NOTE, "");
        RemoteRunner runner = admin.runner();
        boolean canRoot = runner.rootPossible();
        FlowPane facts = new FlowPane(8, 6);
        facts.getChildren().add(KuboCard.fact(t("server"), other));
        if (look != null && !look.seen().isBlank()) {
            facts.getChildren().add(KuboCard.fact(t("sees {0} as", hostname), look.seen()));
        }
        facts.getChildren().add(KuboCard.fact("root", admin.elevated() ? t("yes") : admin.needsPassword()
                ? t("with the sudo password") : t("no")));
        section(t("over there"), facts);
        if (!canRoot) {
            say(Tone.PROBLEM, t("{0} cannot become root on {1}", user.text().strip(), other));
            secondary(t("back"), this::back);
            return;
        }
        if (purpose == Purpose.REMOVE) {
            stepRemove();
            return;
        }
        if (purpose == Purpose.MAKE) {
            nameField = Field.text(t("link name"), "", LinkService.nameFor(other));
            accountField = Field.text(t("account over there"), "", LinkService.accountFor(hostname));
            if (look != null && !look.accountUsable()) {
                accountField.say(t("taken by an account kubo did not make"), false);
            }
            nameField.input().textProperty().addListener((observable, before, now) -> drawPicture(LinkPicture.Stage.PLANNED));
            accountField.input().textProperty().addListener((observable, before, now) -> {
                accountField.say("", true);
                drawPicture(LinkPicture.Stage.PLANNED);
            });
            HBox names = new HBox(12, nameField, accountField);
            HBox.setHgrow(nameField, Priority.ALWAYS);
            HBox.setHgrow(accountField, Priority.ALWAYS);
            section(t("names"), names);
        }
        rights = new RightsForm(link == null ? Access.READ : link.access(), link == null ? List.of() : link.paths(),
                null, (start, chosen) -> hands.pickFolder(admin.folders(), start, chosen),
                () -> drawPicture(LinkPicture.Stage.PLANNED));
        section(t("it may"), rights);
        if (purpose == Purpose.MAKE) {
            Toggles<Boolean> ssh = new Toggles<>(List.of(new Option<>(true, Glyph.Kind.TERMINAL,
                    t("ssh name on {0}", hostname), "", CYAN)), named ? List.of(true) : List.of(),
                    (value, on) -> named = on);
            section(t("on {0}", hostname), ssh);
        }
        if (admin.needsPassword()) {
            sudoField = Field.password(t("sudo password on {0}", other), "");
            section("sudo", sudoField);
        }
        drawPicture(LinkPicture.Stage.PLANNED);
        secondary(t("back"), this::back);
        primary(purpose == Purpose.MAKE ? com.kubo.i18n.Words.context("verb", "link") : t("change"),
                purpose == Purpose.MAKE ? this::make : this::change);
    }

    private void back() {
        Admin open = admin;
        admin = null;
        look = null;
        if (open != null) {
            worker.execute(open::close);
        }
        stepReach();
    }

    private void drawPicture(LinkPicture.Stage stage) {
        String to = !other.isBlank() ? other : link != null ? link.name() : address.text().strip();
        String account = accountField != null ? accountField.text().strip() : link != null ? link.account()
                : LinkService.accountFor(hostname);
        Access access = rights != null ? rights.access() : link != null ? link.access() : Access.READ;
        List<String> paths = rights != null ? rights.paths() : link != null ? link.paths() : List.of();
        String seen = look != null ? look.seen() : link != null ? link.seen() : "";
        picture.show(hostname, me, to, account, access, paths, seen, stage);
    }

    // Step 3: the work, step by step

    /** One line of the work, the way the journal writes one. */
    private static final class Step extends HBox {
        private final Label verdict = new Label("[  ..  ]");
        private final Label words;
        private final Label why = new Label();

        Step(String text) {
            super(10);
            verdict.getStyleClass().add("journal-warning");
            verdict.setMinWidth(Region.USE_PREF_SIZE);
            words = KuboCard.line(text);
            why.getStyleClass().add("journal-error");
            why.setWrapText(true);
            why.setVisible(false);
            why.setManaged(false);
            VBox text2 = new VBox(2, words, why);
            HBox.setHgrow(text2, Priority.ALWAYS);
            getChildren().addAll(verdict, text2);
            setAlignment(Pos.TOP_LEFT);
            setOpacity(0.5);
        }

        void running() {
            setOpacity(1);
        }

        void ok() {
            setOpacity(1);
            verdict.setText("[  OK  ]");
            verdict.getStyleClass().setAll("label", "journal-ok");
        }

        void failed(String reason) {
            setOpacity(1);
            verdict.setText("[FAILED]");
            verdict.getStyleClass().setAll("label", "journal-error");
            if (reason != null && !reason.isBlank()) {
                why.setText(Parts.lower(reason));
                why.setVisible(true);
                why.setManaged(true);
            }
        }

        void skipped(String reason) {
            setOpacity(1);
            verdict.setText("[ SKIP ]");
            verdict.getStyleClass().setAll("label", "journal-warning");
            if (reason != null && !reason.isBlank()) {
                why.setText(Parts.lower(reason));
                why.getStyleClass().setAll("label", "journal-warning");
                why.setVisible(true);
                why.setManaged(true);
            }
        }
    }

    private void make() {
        String name = nameField.text().strip();
        String account = accountField.text().strip();
        nameField.say("", true);
        accountField.say("", true);
        if (!LinkService.validName(name)) {
            nameField.say(t("letters, digits, dots and dashes"), false);
            return;
        }
        if (!LinkService.validAccount(account)) {
            accountField.say(t("lower case letters, digits and dashes"), false);
            return;
        }
        if (!rights.ready()) {
            say(Tone.PROBLEM, t("pick a folder it may write in"));
            return;
        }
        char[] sudo = sudoField == null ? null : sudoField.text().toCharArray();
        if (sudoField != null && sudo.length == 0) {
            sudoField.say(t("type the password"), false);
            return;
        }
        LinkService.Plan plan = new LinkService.Plan(name, reached.host(), reached.port(), account,
                rights.access(), rights.paths(), hostname, named);
        clearBody();
        clearActions();
        drawPicture(LinkPicture.Stage.MAKING);
        Step sudoStep = sudo == null ? null : new Step(t("sudo on {0}", other));
        Step key = new Step(t("key made on {0}", hostname));
        Step grant = new Step(t("account {0} made on {1}", account, other));
        Step write = new Step(t("link written on {0}", hostname));
        Step tried = new Step(t("{0} reaches {1}", hostname, other));
        VBox steps = new VBox(8);
        if (sudoStep != null) {
            steps.getChildren().add(sudoStep);
        }
        steps.getChildren().addAll(key, grant, write, tried);
        section(t("linking"), steps);
        say(Tone.WORKING, t("linking {0}", other));
        Admin reached = admin;
        LinkService.Look seen = look;
        worker.execute(() -> {
            if (sudo != null) {
                Platform.runLater(sudoStep::running);
                String refused;
                try {
                    refused = reached.sudo(sudo) ? null : t("sudo said no");
                } catch (RuntimeException unanswered) {
                    refused = unanswered.getMessage();
                }
                Arrays.fill(sudo, '\0');
                if (refused != null) {
                    String why = refused;
                    Platform.runLater(() -> {
                        sudoStep.failed(why);
                        madeFailed();
                    });
                    return;
                }
                Platform.runLater(sudoStep::ok);
            }
            String[] made;
            Platform.runLater(key::running);
            try {
                made = links.prepare(plan);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    key.failed(failed.getMessage());
                    madeFailed();
                });
                return;
            }
            Platform.runLater(() -> {
                key.ok();
                grant.running();
            });
            try {
                LinkService.grant(reached.runner(), plan, made[1], seen.seen());
            } catch (RuntimeException failed) {
                // Nothing half made is left behind: the key just made here goes.
                quietly(() -> links.forget(plan.name()));
                Platform.runLater(() -> {
                    grant.failed(failed.getMessage());
                    madeFailed();
                });
                return;
            }
            Platform.runLater(() -> {
                grant.ok();
                write.running();
            });
            List<LinkService.Said> said;
            try {
                said = links.finish(plan, seen.hostKeys(), seen.seen());
            } catch (RuntimeException failed) {
                quietly(() -> LinkService.revoke(reached.runner(), plan.account()));
                quietly(() -> links.forget(plan.name()));
                Platform.runLater(() -> {
                    write.failed(failed.getMessage());
                    madeFailed();
                });
                return;
            }
            boolean reaches = said.stream().anyMatch(one -> one.kind().equals("TRY") && one.field(0).equals(name)
                    && one.field(1).equals("ok"));
            Platform.runLater(() -> {
                write.ok();
                if (reaches) {
                    tried.ok();
                } else {
                    tried.failed(t("{0} does not reach {1} with the link", hostname, other));
                }
                madeDone(name, reaches);
            });
        });
    }

    private void madeFailed() {
        drawPicture(LinkPicture.Stage.PLANNED);
        say(Tone.PROBLEM, t("not linked"));
        secondary(t("close"), hands::close);
        primary(t("back"), this::stepRights);
    }

    private void madeDone(String name, boolean reaches) {
        drawPicture(reaches ? LinkPicture.Stage.MADE : LinkPicture.Stage.PLANNED);
        Admin open = admin;
        admin = null;
        if (open != null) {
            worker.execute(open::close);
        }
        say(reaches ? Tone.DONE : Tone.PROBLEM, reaches ? t("linked") : t("made, but it does not reach"));
        hands.changed(name);
        secondary(t("close"), hands::close);
        if (reaches) {
            primary(t("open {0}", name), () -> hands.open(name));
        }
    }

    // Changing and removing

    private void change() {
        if (!rights.ready()) {
            say(Tone.PROBLEM, t("pick a folder it may write in"));
            return;
        }
        char[] sudo = sudoField == null ? null : sudoField.text().toCharArray();
        if (sudoField != null && sudo.length == 0) {
            sudoField.say(t("type the password"), false);
            return;
        }
        Access access = rights.access();
        List<String> paths = rights.paths();
        Admin reached = admin;
        body().setDisable(true);
        say(Tone.WORKING, t("changing the rights on {0}", other));
        worker.execute(() -> {
            try {
                if (sudo != null && !reached.sudo(sudo)) {
                    fail(t("sudo said no"));
                    return;
                }
                LinkService.change(reached.runner(), link, access, paths, hostname, link.fingerprint());
            } catch (RuntimeException failed) {
                fail(failed.getMessage());
                return;
            } finally {
                if (sudo != null) {
                    Arrays.fill(sudo, '\0');
                }
            }
            com.kubo.command.CommandEntry described = links.describe(link, access, paths);
            Platform.runLater(() -> {
                body().setDisable(false);
                drawPicture(LinkPicture.Stage.MADE);
                say(described.success() ? Tone.DONE : Tone.PROBLEM, described.success() ? t("changed")
                        : t("changed on {0}, not written here", other));
                hands.changed(link.name());
                clearActions();
                primary(t("close"), hands::close);
            });
        });
    }

    private void stepRemove() {
        drawPicture(LinkPicture.Stage.CUT);
        if (admin.needsPassword()) {
            sudoField = Field.password(t("sudo password on {0}", other), "");
            section("sudo", sudoField);
        }
        Button go = primary(t("remove"), () -> { });
        Field typed = KuboCard.typedGuard(link.name(), go);
        add(typed);
        go.setOnAction(event -> remove(false));
        secondary(t("back"), this::back);
    }

    private void remove(boolean hereOnly) {
        char[] sudo = sudoField == null || hereOnly ? null : sudoField.text().toCharArray();
        if (!hereOnly && sudoField != null && sudo.length == 0) {
            sudoField.say(t("type the password"), false);
            return;
        }
        Admin reached = admin;
        body().setDisable(true);
        say(Tone.WORKING, t("removing {0}", link.name()));
        worker.execute(() -> {
            if (!hereOnly) {
                try {
                    if (sudo != null && !reached.sudo(sudo)) {
                        fail(t("sudo said no"));
                        return;
                    }
                    LinkService.revoke(reached.runner(), link.account());
                } catch (RuntimeException failed) {
                    fail(failed.getMessage());
                    return;
                } finally {
                    if (sudo != null) {
                        Arrays.fill(sudo, '\0');
                    }
                }
            }
            com.kubo.command.CommandEntry gone = links.forget(link.name());
            Platform.runLater(() -> {
                body().setDisable(false);
                say(gone.success() ? Tone.DONE : Tone.PROBLEM, gone.success() ? t("removed")
                        : t("removed on {0}, still here", other));
                hands.changed(link.name());
                clearActions();
                primary(t("close"), hands::close);
            });
        });
    }

    // Who acts over there

    private Admin reachAdmin(AdminReach reach) {
        FileBrowser browser = new FileBrowser(reach.connection(), new CommandService());
        return new Admin() {
            @Override
            public RemoteRunner runner() {
                return reach.runner();
            }

            @Override
            public boolean elevated() {
                return reach.elevated();
            }

            @Override
            public boolean needsPassword() {
                return reach.needsPassword();
            }

            @Override
            public boolean sudo(char[] password) {
                return reach.sudo(password);
            }

            @Override
            public PathPicker.Lister folders() {
                return lister(browser);
            }

            @Override
            public void close() {
                reach.close();
            }
        };
    }

    private Admin sessionAdmin(com.kubo.session.Server session) {
        RemoteRunner runner = new RemoteRunner(session.connection(), session.commands(), session.root(),
                CommandService.Origin.LINKS);
        FileBrowser browser = new FileBrowser(session.connection(), session.commands());
        return new Admin() {
            @Override
            public RemoteRunner runner() {
                return runner;
            }

            @Override
            public boolean elevated() {
                return runner.elevated();
            }

            @Override
            public boolean needsPassword() {
                return false;
            }

            @Override
            public boolean sudo(char[] password) {
                return runner.elevated();
            }

            @Override
            public PathPicker.Lister folders() {
                return lister(browser);
            }

            @Override
            public void close() {
                // The session's own: it stays open.
            }
        };
    }

    private PathPicker.Lister lister(FileBrowser browser) {
        return (path, done) -> worker.execute(() -> {
            DirectoryListing listing;
            try {
                listing = browser.list(path);
            } catch (RuntimeException failed) {
                listing = DirectoryListing.failed(path, failed.getMessage() == null ? "unreadable"
                        : failed.getMessage());
            }
            DirectoryListing read = listing;
            Platform.runLater(() -> done.accept(read));
        });
    }

    private static void quietly(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // Cleaning up after a failure: what is left is shown when the links are read again.
        }
    }

    /** Only for the previews: the card at its rights step, as if the other server had answered. */
    void rightsForPreview(String otherName, LinkService.Look seen) {
        other = otherName;
        look = seen;
        reached = new SshTarget("root", otherName, 22);
        admin = new Admin() {
            private final RemoteRunner runner = new RemoteRunner((command, input, timeout) ->
                    new com.kubo.command.CommandEntry(java.time.Instant.now(), command, false,
                            com.kubo.command.CommandEntry.NOT_RUN, "", "preview", java.time.Duration.ZERO),
                    new CommandService(),
                    new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_NOPASSWD),
                    CommandService.Origin.LINKS);

            @Override
            public RemoteRunner runner() {
                return runner;
            }

            @Override
            public boolean elevated() {
                return true;
            }

            @Override
            public boolean needsPassword() {
                return false;
            }

            @Override
            public boolean sudo(char[] password) {
                return true;
            }

            @Override
            public PathPicker.Lister folders() {
                return (path, done) -> { };
            }

            @Override
            public void close() {
            }
        };
        stepRights();
    }

    /** Only for the previews: the linking steps, part way. */
    void makingForPreview() {
        nameField.input().setText(nameField.text());
        clearBody();
        clearActions();
        drawPicture(LinkPicture.Stage.MAKING);
        Step key = new Step(t("key made on {0}", hostname));
        Step grant = new Step(t("account {0} made on {1}", accountField.text(), other));
        Step write = new Step(t("link written on {0}", hostname));
        Step tried = new Step(t("{0} reaches {1}", hostname, other));
        key.ok();
        grant.ok();
        write.running();
        section(t("linking"), new VBox(8, key, grant, write, tried));
        say(Tone.WORKING, t("linking {0}", other));
    }
}
