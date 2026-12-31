package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.AddressBook;
import com.kubo.connection.Around;
import com.kubo.connection.Hops;
import com.kubo.connection.Knock;
import com.kubo.connection.Reach;
import com.kubo.connection.Road;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.connection.SshConfig;
import com.kubo.connection.Wake;
import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnection.Answer;
import com.kubo.connection.ssh.SshConnection.Change;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.keys.KeptKeys;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.library.Greeting;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Palette;
import com.kubo.ui.Sheet;
import com.kubo.ui.StatusLine;
import com.kubo.ui.Tile;
import com.kubo.ui.connection.AccessPane.Cure;
import com.kubo.ui.drawn.Pair;
import com.kubo.ui.gemmie.GemmieSheets;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * First screen: this computer, the networks it goes through and every server it can reach, drawn; beside them the way in to the one that is
 * picked, or to a new one. Opened from a session, it adds a server to those that are open, without a link or a bridge between them.
 */
public final class ConnectionView extends StackPane {

    private static final Color DOT_IDLE = Color.web("#6e6e7d");
    private static final Color DOT_BUSY = Color.web("#ffb454");
    private static final Color DOT_LIVE = Color.web("#35e0a1");
    private static final Color DOT_ALERT = Color.web("#ff5a78");
    /** How the connection says what the server signs in with. */
    private static final String METHODS = "Methods accepted by the server: ";
    private static final String CONFIG = "config:";
    private static final String FOUND = "found:";
    private static final double BACK = 280;
    /** From this many on, a name is found faster than it is looked for. */
    private static final int MANY = 9;

    /** A saved server or one of ~/.ssh/config, and what its key file said of it: read once, not each time the map is drawn. */
    private record Held(String id, SavedSession session, SshConfig.Host config, SshTarget target, boolean key, String keyFile, String with,
                        boolean lost, boolean kept, boolean agent) {
    }

    private final SessionStore store;
    private final KeyRing ring;
    private final Supplier<List<SshConfig.Host>> configHosts;
    private final Outside outside;
    private List<SshConfig.Host> configCache;
    private List<Held> held = List.of();

    private final Passage passage = new Passage();
    private final WayMap map = new WayMap();
    private final AccessPane form;
    private final HostKeyPane hostKey = new HostKeyPane();
    /** It makes room while a server's key is asked about. */
    private final Tile aboutPlace;
    private final AboutPane about;
    /** The library, the news, help and support, the studio: cards over this screen. */
    private final GemmieSheets gemmie = new GemmieSheets(this);
    private final StatusLine statusLine = new StatusLine();
    /** The servers that are open already, or null on the first page. */
    private final Beside beside;
    private final Runnable back;
    private SessionPane session;
    private Button leave;
    private final Tile mapTile;
    private final TextField find = new TextField();
    private final Circle stateDot = new Circle(3.5, DOT_IDLE);
    private final Label portLabel = new Label("port —");
    private final Label tally = new Label();
    /** The window over this screen, the keys or the import, or null. */
    private StackPane overlay;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh");
        thread.setDaemon(true);
        return thread;
    });

    private String me = computer();
    /** The one of the map that is in the form, or null while something else is typed. */
    private Held chosen;
    /** Set while the saved servers wait for Windows to open their key, so the wait is asked for once. */
    private boolean waitingForSeal;
    private CompletableFuture<Answer> hostKeyDecision;
    private volatile long promptNanos;
    private boolean busy;
    private ServerConnection connection;
    private Consumer<ServerConnection> onConnected;
    private Runnable onLanguage = () -> { };
    private Runnable check = () -> { };
    // Set when the view closes: a connection finishing afterwards is closed at once instead of being handed over.
    private volatile boolean closed;
    private long attempt;
    /** The servers in between of what goes on, and the one it is at: -1 before the first, their number once they are behind. */
    private List<Hops.Between> through = List.of();
    private int crossed;

    public ConnectionView() {
        this(SessionStore.standard());
    }

    public ConnectionView(SessionStore store) {
        this(store, KeyRing.standard());
    }

    public ConnectionView(SessionStore store, KeyRing ring) {
        this(store, ring, SshConfig::standard, new Outside());
    }

    ConnectionView(SessionStore store, KeyRing ring, Supplier<List<SshConfig.Host>> configHosts, Outside outside) {
        this(store, ring, configHosts, outside, null);
    }

    /**
     * The page beside the servers of the session, to open another one.
     *
     * @param back leaves it for the server it was opened from
     */
    public static ConnectionView beside(SessionStore store, Runnable back) {
        return new ConnectionView(store, KeyRing.standard(), SshConfig::standard, new Outside(), back);
    }

    ConnectionView(SessionStore store, KeyRing ring, Supplier<List<SshConfig.Host>> configHosts, Outside outside, Runnable back) {
        this.back = back;
        beside = back == null ? null : new Beside(this::sessionMoved, this::notOpened);
        this.store = store;
        this.ring = ring;
        this.configHosts = configHosts;
        this.outside = outside;
        getStyleClass().add("connection-view");

        form = new AccessPane(new Access(), store.canRememberSecrets(), passage);
        about = new AboutPane(gemmie::news, gemmie::support);
        map.setPassage(passage);
        map.setHands(new Drawn());
        passage.setOnMove(() -> {
            Sheet.show(passage, passage.phase() != Passage.Phase.IDLE);
            map.paint();
        });
        outside.setOnTold(this::told);

        find.setPromptText(t("find"));
        find.getStyleClass().add("find-field");
        find.textProperty().addListener((observable, before, now) -> draw());
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                map.first();
                event.consume();
            }
        });
        mapTile = new Tile(t("map"), map).accent("tile-violet");
        StackPane both = new StackPane(form, hostKey);
        hostKey.setVisible(false);
        both.setMinHeight(0);
        Tile access = new Tile(t("access"), both).accent("tile-green");

        portLabel.getStyleClass().setAll("label", "term-fact");
        tally.getStyleClass().add("home-muted");
        statusLine.fact("ssh");
        Server from = beside == null ? null : Beside.from();
        if (beside == null) {
            aboutPlace = new Tile(t("about"), about).accent("tile-cyan");
        } else if (from != null) {
            session = new SessionPane(from, beside, screen -> {
                back.run();
                from.openScreen(screen);
            });
            aboutPlace = new Tile(from.name(), session).accent("tile-cyan");
        } else {
            aboutPlace = null;
        }
        BorderPane workspace = new BorderPane(new Pair(mapTile, access, aboutPlace));
        workspace.setTop(header());
        workspace.setBottom(statusLine);
        workspace.getStyleClass().add("connection-workspace");
        getChildren().add(workspace);
        if (back != null) {
            setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ESCAPE && overlay == null && !busy) {
                    event.consume();
                    back.run();
                }
            });
        }
        // Enter is for what lies over this screen, while something does.
        getChildren().addListener((ListChangeListener<Node>) change -> form.leads(getChildren().size() == 1));

        outside.home();
        read();
        first();
        if (beside == null) {
            Palette.offer(this::paletteEntries);
        }
    }

    /** Receives the open connection once the "connected" state has been shown; the receiver then owns it. */
    public void setOnConnected(Consumer<ServerConnection> onConnected) {
        this.onConnected = onConnected;
    }

    /** Called once another language is picked, to build the connection screen again in it. */
    public void setOnLanguage(Runnable then) {
        onLanguage = then == null ? () -> { } : then;
    }

    public void setOnCheckUpdates(Runnable check) {
        this.check = check;
        about.setOnCheckUpdates(check);
    }

    /** A version that can be had and does not run here yet, or null. */
    public void update(String version) {
        about.found(version);
        gemmie.offer(version, check);
    }

    /**
     * What this start has to show once, over the screen: the thank-you message the first time, the news after an update. Called on the first
     * screen of a start only, never when the screen is built again.
     */
    public void greet() {
        gemmie.greet(Greeting.here());
    }

    /** Closes the session and stops background work. Call when the window closes. */
    public void shutdown() {
        closed = true;
        gemmie.close();
        outside.close();
        if (beside != null) {
            beside.close();
        }
        if (overlay != null) {
            hide();
        }
        if (connection != null) {
            connection.close();
            connection = null;
        }
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(Answer.REFUSE);
        }
        worker.shutdownNow();
    }

    /** The bar across the top, the way tmux keeps one; under it what this screen has besides connecting. */
    private VBox header() {
        Label window = new Label(beside == null ? t("connect") : t("another server"));
        window.getStyleClass().add("term-window");
        HBox state = new HBox(8, stateDot, portLabel);
        state.setAlignment(Pos.CENTER_LEFT);
        state.getStyleClass().add("term-block");
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("connect"), window, null, beside == null ? new Node[]{languages(), state} : new Node[]{state});

        Button support = action(t("help and support"), gemmie::support);
        support.getStyleClass().add("redis-action-lit");
        Region divider = new Region();
        divider.getStyleClass().add("nav-divider");
        divider.setMinSize(1, 14);
        divider.setMaxSize(1, 14);
        tally.setMinWidth(USE_PREF_SIZE);
        HBox row = new HBox(18, action(t("new connection"), this::fresh), action(t("my keys"), this::showKeys),
                action(t("import servers"), this::showImport), action(t("re-read"), this::reread), find, gap());
        if (beside == null) {
            row.getChildren().addAll(action(t("library"), gemmie::library), action(t("what's new"), () -> gemmie.news(GemmieSheets.version())),
                    support, divider);
        } else {
            leave = action(leaving(), back);
            leave.setMaxWidth(BACK);
            leave.setMinWidth(Region.USE_COMPUTED_SIZE);
            leave.setMnemonicParsing(false);
            leave.getStyleClass().add("redis-action-lit");
            row.getChildren().add(0, leave);
        }
        row.getChildren().add(tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    /** Each language by its own name, the one spoken now lit. */
    private HBox languages() {
        HBox row = new HBox();
        for (Words.Language language : Words.Language.values()) {
            boolean spoken = language == Words.language();
            Button button = new Button(language.nativeName());
            button.getStyleClass().setAll("button", "tongue");
            if (spoken) {
                button.getStyleClass().add("tongue-on");
            }
            button.setFocusTraversable(false);
            button.setMinWidth(USE_PREF_SIZE);
            button.setOnAction(event -> {
                if (!spoken) {
                    Words.choose(language);
                    onLanguage.run();
                }
            });
            row.getChildren().add(button);
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxHeight(USE_PREF_SIZE);
        row.getStyleClass().add("tongues");
        return row;
    }

    private static Region gap() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }

    private static Button action(String text, Runnable act) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> act.run());
        return button;
    }

    private static String computer() {
        String name = com.kubo.here.HereConnection.name();
        return name.equals("localhost") ? t("this computer") : name;
    }

    // What the map shows

    /** The saved servers and those of ~/.ssh/config, with what their key files say. */
    private void read() {
        if (!store.ready()) {
            // Windows opens the key that seals the saved servers once, at start: a moment, never on this thread.
            if (!waitingForSeal) {
                waitingForSeal = true;
                store.whenReady(() -> Platform.runLater(() -> {
                    waitingForSeal = false;
                    if (!closed) {
                        read();
                        first();
                    }
                }));
            }
        }
        List<SavedSession> sessions = store.ready() ? store.list() : List.of();
        List<Held> all = new ArrayList<>();
        for (SavedSession one : sessions) {
            boolean key = one.auth() == Auth.KEY;
            Reach.Asks asks = Reach.asks(one);
            boolean agent = one.auth() == Auth.AGENT;
            all.add(new Held(one.id(), one, null, one.target(), key || agent, one.keyFile(), agent ? agentName(one) : key ? keyName(one.keyFile())
                    : "", asks == Reach.Asks.KEY_FILE, asks == Reach.Asks.NOTHING, agent));
        }
        // A place for code opens no session: it is no server of this map.
        for (SshConfig.Host host : SshConfig.servers(configHosts()).stream().map(SshConfig.Server::host).filter(one -> !one.forge()).toList()) {
            if (sessions.stream().noneMatch(one -> one.target().equals(host.target()))) {
                boolean key = host.opensWithFile();
                String held = key ? null : host.byAgent();
                if (held != null) {
                    all.add(new Held(CONFIG + host.alias(), null, host, host.target(), true, held, t("key agent"), false, true, true));
                    continue;
                }
                all.add(new Held(CONFIG + host.alias(), null, host, host.target(), key, key ? host.identityFile() : "",
                        key ? keyName(host.identityFile()) : "", false, key && !locked(host.identityFile()), false));
            }
        }
        held = List.copyOf(all);
        if (chosen != null) {
            String id = chosen.id();
            chosen = held.stream().filter(one -> one.id().equals(id)).findFirst().orElse(null);
        }
        for (Held one : held) {
            if (one.session() != null) {
                outside.look(one.target());
                if (one.session().jump().isEmpty()) {
                    outside.ask(one.target(), false);
                }
            }
        }
        for (Between one : between()) {
            outside.look(one.target());
            if (one.before().isEmpty()) {
                outside.ask(one.target(), false);
            }
        }
        long remembered = sessions.stream().filter(SavedSession::remembersSecret).count();
        tally.setText(sessions.isEmpty() ? "" : (sessions.size() == 1 ? t("1 saved") : t("{0} saved", sessions.size()))
                + (remembered == 0 ? "" : "  ·  " + (remembered == 1 ? t("1 remembered") : t("{0} remembered", remembered))));
        mapTile.setTag(held.isEmpty() ? "" : String.valueOf(held.size()));
        Sheet.show(find, held.size() >= MANY);
        draw();
        if (!store.problem().isEmpty()) {
            say(StatusLine.Mode.ERROR, t("failed"), store.problem());
        }
    }

    // The session it is opened from

    private void sessionMoved() {
        if (!closed) {
            leave.setText(leaving());
            draw();
            if (session != null) {
                session.paint();
            }
        }
    }

    /** The server the way back leads to. */
    private static String leaving() {
        Server shown = Servers.shown();
        return shown == null ? t("‹ back") : "‹ " + shown.name();
    }

    /** Goes to one that is open, or that a link leads to. */
    private void enter(Server server) {
        if (busy || connection != null || server.state() == Server.State.OPENING) {
            return;
        }
        if (!server.open()) {
            say(StatusLine.Mode.BUSY, t("working"), t("opening {0}", server.name()));
        }
        beside.enter(server);
    }

    private void notOpened(Server server) {
        say(StatusLine.Mode.ERROR, t("failed"), server.name() + (server.problem().isBlank() ? "" : "  ·  " + server.problem()));
    }

    private Server open(SshTarget target) {
        return beside == null || target == null ? null : Beside.signedIn(target);
    }

    /** A new one is waited for: those that are known are one click away on the map. */
    private void first() {
        if (chosen != null || busy || !form.target().isEmpty()) {
            return;
        }
        fresh();
        quiet("");
    }

    private void told() {
        draw();
        seen();
    }

    private void draw() {
        String wanted = find.isVisible() ? find.getText().strip().toLowerCase(Locale.ROOT) : "";
        List<Way> ways = new ArrayList<>();
        for (Held one : held) {
            Way way = way(one);
            if (wanted.isEmpty() || (way.title() + " " + way.target() + " " + way.with()).toLowerCase(Locale.ROOT).contains(wanted)) {
                ways.add(way);
            }
        }
        for (Between between : wanted.isEmpty() ? between() : List.<Between>of()) {
            SshTarget one = between.target();
            ways.add(new Way("between:" + one, Way.Sort.BETWEEN, one.host(), one, true, "", true, false, between.before(), 0, outside.roadTo(one),
                    outside.asking(one), outside.at(one), outside.left(one)));
        }
        Road house = outside.plugged();
        for (Around.Seen one : wanted.isEmpty() ? found() : List.<Around.Seen>of()) {
            ways.add(new Way(FOUND + one.host(), Way.Sort.FOUND, one.name().isEmpty() ? one.host() : one.name(),
                    new SshTarget("user", one.host(), 22),
                    false, "", false, false, "", 0, house, false, one.knock(), null));
        }
        map.computer(me, house == null ? "" : house.own());
        map.house(house == null || !wanted.isEmpty() ? null : house.net(), outside.searched(), outside.seen() != null);
        map.bringing((int) held.stream().filter(one -> one.config() != null && one.config().note().isEmpty()).count());
        map.here(beside != null && Servers.computer().open());
        map.show(beside == null ? ways : beside.with(ways, outside, wanted), openers(), !store.ready());
        choose();
    }

    /** The servers that answered on this network and are not known by themselves. */
    private List<Around.Seen> found() {
        List<Around.Seen> all = outside.seen();
        return all == null ? List.of() : all.stream().filter(one -> held.stream().noneMatch(its -> its.target().host().equals(one.host()))).toList();
    }

    private void choose() {
        String id = current();
        map.choose(id.equals("+") ? "" : id, id.equals("+") ? form.target() : null);
    }

    /** Which one of the map the form is about; "+" for one that is only typed. */
    private String current() {
        if (chosen != null) {
            return chosen.id();
        }
        String host = form.target().replaceFirst("^[^@]*@", "");
        return found().stream().filter(one -> one.host().equals(host)).findFirst().map(one -> FOUND + one.host()).orElse("+");
    }

    private Way way(Held one) {
        SavedSession session = one.session();
        SshTarget to = one.target();
        String title = session == null ? one.config().alias() : session.title();
        return new Way(one.id(), session == null ? Way.Sort.CONFIG : Way.Sort.SAVED, title, to, one.key(), one.with(), one.kept(), one.lost(),
                session == null ? one.config().jump() : session.jump(), session == null ? 0 : session.lastUsedMillis(), outside.roadTo(to),
                outside.asking(to), outside.at(to), outside.left(to), one.agent());
    }

    /** The servers others are reached through and that are not known by themselves. */
    private List<Between> between() {
        List<Between> all = new ArrayList<>();
        for (Held one : held) {
            List<SshTarget> hops = one.session() == null ? List.of() : one.session().hops();
            for (int i = 0; i < hops.size(); i++) {
                String place = WayPlan.address(hops.get(i));
                if (held.stream().noneMatch(other -> WayPlan.address(other.target()).equals(place))
                        && all.stream().noneMatch(other -> WayPlan.address(other.target()).equals(place))) {
                    all.add(new Between(hops.get(i), Hops.text(hops.subList(0, i))));
                }
            }
        }
        return all;
    }

    /** @param before the servers that lead to it, or empty */
    private record Between(SshTarget target, String before) {
    }

    /** What this computer signs in with, and how many servers each opens. */
    private List<WayMap.Opener> openers() {
        Map<String, int[]> keys = new LinkedHashMap<>();
        int[] passwords = new int[2];
        for (Held one : held) {
            if (one.session() != null) {
                int[] its = one.key() ? keys.computeIfAbsent(one.with(), name -> new int[2]) : passwords;
                its[0]++;
                its[1] += one.kept() ? 1 : 0;
            }
        }
        mine().stream().filter(one -> !one.publicOnly()).forEach(one -> keys.computeIfAbsent(one.name(), name -> new int[2]));
        List<WayMap.Opener> all = new ArrayList<>();
        keys.forEach((name, its) -> all.add(new WayMap.Opener(name, true, its[0], its[1])));
        if (passwords[0] > 0) {
            all.add(new WayMap.Opener(passwords[0] == 1 ? t("password") : t("passwords"), false, passwords[0], passwords[1]));
        }
        return all;
    }

    private List<KeyRing.Entry> mine() {
        return store.ready() ? ring.list() : List.of();
    }

    private List<SshConfig.Host> configHosts() {
        if (configCache == null) {
            configCache = configHosts.get();
        }
        return configCache;
    }

    private String keyName(String file) {
        return mine().stream().filter(one -> KeysSheet.same(one.privateFile(), file)).map(KeyRing.Entry::name).findFirst().orElseGet(() -> {
            try {
                Path name = Path.of(file).getFileName();
                return name == null ? file : name.toString();
            } catch (InvalidPathException notOne) {
                return file;
            }
        });
    }

    /** What the key of an agent is called: as here when it is one of the keys of this computer, else as in the agent. */
    private String agentName(SavedSession session) {
        return mine().stream().filter(one -> one.fingerprint().equals(session.agentKey())).map(KeyRing.Entry::name).findFirst()
                .orElseGet(() -> session.agentKeyName().isEmpty() ? t("key agent") : session.agentKeyName());
    }

    private static boolean locked(String file) {
        Path path = Path.of(file);
        return !KeptKeys.holds(path) && KeyReader.protectionOf(path).equals("passphrase");
    }

    private void reread() {
        if (busy || connection != null) {
            return;
        }
        configCache = null;
        outside.again();
        if (beside != null) {
            beside.readBridges();
        }
        read();
        for (Held one : held) {
            if (one.session() != null && one.session().jump().isEmpty()) {
                outside.ask(one.target(), true);
            }
        }
        between().stream().filter(one -> one.before().isEmpty()).forEach(one -> outside.ask(one.target(), true));
        look();
        draw();
    }

    // The one that is picked

    private void pick(String id) {
        if (busy || connection != null) {
            return;
        }
        Server open = beside == null ? null : beside.of(id);
        if (open != null) {
            enter(open);
            return;
        }
        Server near = beside == null ? null : beside.bridgedTo(id);
        if (near != null) {
            bridged(id, near);
            return;
        }
        if (id.startsWith(FOUND)) {
            // Only its address is known: who signs in there is asked for.
            chosen = null;
            form.fresh("@" + id.substring(FOUND.length()), "", "");
            rest();
            look();
            draw();
            form.askTarget();
            return;
        }
        Held one = held.stream().filter(its -> its.id().equals(id)).findFirst().orElse(null);
        if (one == null) {
            return;
        }
        chosen = one;
        if (one.session() != null) {
            form.fill(one.session());
        } else if (one.agent()) {
            form.freshByAgent(one.target().toString(), one.config().jump(), one.keyFile());
        } else {
            form.fresh(one.target().toString(), one.config().jump(), one.keyFile());
        }
        if (one.config() != null) {
            form.jumpKey(one.config().jumpKey());
        }
        rest();
        if (one.config() != null && !one.config().note().isEmpty()) {
            form.quietly(one.config().note());
        }
        look();
        draw();
    }

    /** One at the other end of a bridge: only its address is known, and who can reach it. */
    private void bridged(String id, Server near) {
        SshTarget at = map.target(id);
        if (at == null) {
            return;
        }
        chosen = null;
        Road road = outside.roadTo(at);
        boolean straight = road != null && road.kind() != Road.Kind.ELSEWHERE && road.kind() != Road.Kind.UNKNOWN;
        form.fresh("@" + at.host(), straight ? "" : Hops.text(List.of(Beside.target(near))), "");
        rest();
        look();
        draw();
        form.askTarget();
    }

    /** Empties the form for a server that is not saved yet. */
    private void fresh() {
        if (busy || connection != null) {
            return;
        }
        chosen = null;
        form.fresh("", "", "");
        rest();
        look();
        draw();
        Platform.runLater(form::askTarget);
    }

    /** Nothing goes on: the steps are dark again. */
    private void rest() {
        passage.setWith(form.auth());
        passage.setThrough(form.between().hops().stream().map(Hops.Between::title).toList());
        passage.reset();
        form.wakes(false);
        form.problem("", List.of());
        stateDot.setFill(DOT_IDLE);
        quiet("");
    }

    /** What is in the form is looked up: its network, whether it answers, the key it is trusted by. */
    private void look() {
        SshTarget target = form.parsed();
        seen();
        form.trusted(null);
        if (target == null) {
            return;
        }
        outside.look(target);
        if (form.jump().isEmpty()) {
            outside.ask(target, false);
        }
        outside.trusted(target, all -> {
            if (target.equals(form.parsed())) {
                form.trusted(all == null ? List.of() : all);
            }
        });
        seen();
    }

    /** What was found of the address in the form, and the port in the bar. */
    private void seen() {
        SshTarget target = form.parsed();
        portLabel.setText(target == null ? "port —" : "port " + target.port());
        boolean straight = target != null && form.jump().isEmpty();
        form.answer(straight ? outside.at(target) : null, straight && outside.asking(target), "");
    }

    private final class Drawn implements WayMap.Hands {

        @Override
        public void pick(String id) {
            ConnectionView.this.pick(id);
        }

        @Override
        public void connect(String id) {
            open(id);
        }

        @Override
        public void cancel() {
            stop();
        }

        @Override
        public void find(String id) {
            ConnectionView.this.pick(id);
            relocate();
        }

        @Override
        public void fresh() {
            ConnectionView.this.fresh();
        }

        @Override
        public void here() {
            if (beside != null) {
                enter(Servers.computer());
                return;
            }
            if (!busy && connection == null && onConnected != null) {
                onConnected.accept(com.kubo.here.HereConnection.open());
            }
        }

        @Override
        public void bring() {
            showImport();
        }

        @Override
        public void search() {
            outside.search();
        }

        @Override
        public void keys() {
            showKeys();
        }
    }

    private final class Access implements AccessPane.Host {

        @Override
        public void edited(boolean settled) {
            if (busy || connection != null) {
                return;
            }
            // Changed away from the one that was picked: what is kept for it is not used for another server.
            if (chosen != null) {
                SshTarget target = form.parsed();
                boolean same = target != null && (chosen.session() != null ? chosen.session().sameAs(target, form.auth(),
                        signs(form.auth())) : target.equals(chosen.target()));
                if (!same) {
                    chosen = null;
                    form.letGo();
                }
            }
            // What was wrong is being put right.
            if (passage.phase() != Passage.Phase.IDLE || form.saysProblem()) {
                rest();
            }
            passage.setWith(form.auth());
            if (settled) {
                look();
            } else {
                seen();
            }
            ConnectionView.this.choose();
        }

        @Override
        public void agents(java.util.function.Consumer<com.kubo.keys.KeyAgents.Look> heard) {
            outside.agents(heard);
        }

        @Override
        public void connect() {
            attempt();
        }

        @Override
        public void cancel() {
            stop();
        }

        @Override
        public void wake() {
            ConnectionView.this.wake();
        }

        @Override
        public List<KeyRing.Entry> mine() {
            return ConnectionView.this.mine();
        }

        @Override
        public List<AddressBook.Known> known() {
            List<AddressBook.Known> all = new ArrayList<>();
            for (Held one : held) {
                String name = one.session() == null ? one.config().alias() : one.session().title();
                all.add(new AddressBook.Known(one.id(), name.equals(one.target().host()) ? "" : name, one.target().username(), one.target().host(),
                        one.target().port()));
            }
            for (SshConfig.Server one : SshConfig.servers(configHosts())) {
                SshTarget its = one.host().target();
                one.also().forEach(name -> all.add(new AddressBook.Known(CONFIG + one.host().alias(), name, its.username(), its.host(), its.port())));
            }
            found().forEach(one -> all.add(new AddressBook.Known(FOUND + one.host(), one.name(), "", one.host(), SshTarget.DEFAULT_PORT)));
            return all;
        }

        @Override
        public void take(String id) {
            ConnectionView.this.pick(id);
            // Straight to what is still to be typed, if anything is.
            if (chosen != null && !chosen.kept() && !chosen.lost()) {
                form.askSecret();
            }
        }

        @Override
        public List<SavedSession> others() {
            return store.ready() ? store.list() : List.of();
        }

        @Override
        public List<Hops.Between> hops(String said, String user) {
            return Hops.read(said, user, held.stream().map(Held::session).filter(Objects::nonNull).toList(), configHosts());
        }

        @Override
        public String choose(String near) {
            File file = chooseKeyFile(near);
            return file == null ? null : file.getAbsolutePath();
        }

        @Override
        public void forget() {
            if (chosen != null && chosen.session() != null && change(() -> store.forgetSecret(chosen.session().id()))) {
                again();
            }
        }

        @Override
        public void remove() {
            if (chosen != null && chosen.session() != null && change(() -> store.delete(chosen.session().id()))) {
                chosen = null;
                form.fresh("", "", "");
                read();
                first();
            }
        }

        @Override
        public void keys() {
            showKeys();
        }
    }

    private interface StoreChange {
        void run() throws IOException;
    }

    private boolean change(StoreChange change) {
        try {
            change.run();
            return true;
        } catch (IOException e) {
            say(StatusLine.Mode.ERROR, t("failed"), t("not saved: {0}", e.getMessage()));
            return false;
        }
    }

    /** What is saved changed: the one in the form is read again with it. */
    private void again() {
        read();
        if (chosen != null) {
            pick(chosen.id());
        }
    }

    /** Points a session at its key file where it is now, keeping its remembered passphrase. */
    private void relocate() {
        if (chosen == null || chosen.session() == null) {
            return;
        }
        SavedSession session = chosen.session();
        File file = chooseKeyFile(session.keyFile());
        if (file != null && change(() -> store.relocateKey(session.id(), file.getAbsolutePath()))) {
            again();
            quiet(t("the key of {0} is now {1}", session.target(), file.getAbsolutePath()));
        }
    }

    /** This computer's file chooser, opened where the key was, or in ~/.ssh. */
    private File chooseKeyFile(String near) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("Choose a private key"));
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(t("Private keys"), "*.ppk", "*.pem", "*.key", "id_*"),
                new FileChooser.ExtensionFilter(t("All files"), "*.*"));
        File start = null;
        try {
            Path parent = near == null || near.isBlank() ? null : Path.of(near).getParent();
            start = parent != null && Files.isDirectory(parent) ? parent.toFile() : null;
        } catch (InvalidPathException notOne) {
            // It opens where keys are.
        }
        if (start == null) {
            File ssh = Path.of(System.getProperty("user.home"), ".ssh").toFile();
            start = ssh.isDirectory() ? ssh : null;
        }
        if (start != null) {
            chooser.setInitialDirectory(start);
        }
        return chooser.showOpenDialog(getScene().getWindow());
    }

    // Opening one

    /** From the map: at once when nothing has to be typed for it, else once that is typed. */
    private void open(String id) {
        if (busy || connection != null) {
            return;
        }
        if (beside != null && beside.of(id) != null) {
            enter(beside.of(id));
            return;
        }
        if (chosen == null || !chosen.id().equals(id)) {
            pick(id);
        }
        if (chosen == null) {
            return;
        }
        if (chosen.lost()) {
            relocate();
        } else if (!chosen.kept() && !form.typed()) {
            form.askSecret();
            say(StatusLine.Mode.BUSY, t("ready"), form.auth() == Auth.KEY ? t("type the passphrase of {0}", chosen.with())
                    : t("type the password for {0}", chosen.target()));
        } else {
            attempt();
        }
    }

    private void attempt() {
        // The button is off during an attempt; the state is looked at too, so that Enter never opens a second one.
        if (busy || connection != null) {
            return;
        }
        SshTarget target = form.parsed();
        if (target == null) {
            form.problem(t("address: user@host or user@host:port"), List.of());
            form.askTarget();
            return;
        }
        Server already = open(target);
        if (already != null) {
            enter(already);
            return;
        }
        List<Hops.Between> hops = form.hops();
        if (hops == null) {
            form.problem(t("jump host: user@host or user@host:port"), List.of());
            return;
        }
        Hops.Between lost = form.between().lost();
        if (lost != null) {
            form.problem(lost.title() + "  ·  " + t("file not there"), List.of(access(lost)));
            return;
        }
        Hops.Between silent = form.between().missing();
        if (silent != null) {
            form.problem(silent.by().auth() == Auth.PASSWORD ? t("type the password for {0}", silent.title())
                    : t("type the passphrase of {0}", keyName(silent.by().keyFile())), List.of());
            form.between().ask(silent);
            return;
        }
        Auth auth = form.auth();
        String keyFile = signs(auth);
        boolean typed = form.typed();
        // What is kept is used when nothing was typed, for exactly this server, account and key. Looked up here when the
        // list is open; otherwise away from this thread, which may wait.
        SavedSession stored = !typed && store.ready() ? remembered(target, auth, keyFile) : null;
        boolean lookLater = !typed && !store.ready();
        Path keyPath = null;
        if (auth == Auth.KEY) {
            if (keyFile.isEmpty()) {
                form.problem(t("choose a key file"), List.of());
                form.askKey();
                return;
            }
            try {
                keyPath = Path.of(keyFile);
            } catch (InvalidPathException e) {
                form.problem(t("not a path: {0}", keyFile), List.of());
                return;
            }
        } else if (auth == Auth.PASSWORD && !typed && stored == null && !lookLater) {
            form.problem(t("type the password"), List.of());
            form.askSecret();
            return;
        }
        boolean save = form.saves();
        boolean remember = form.keepsSecret();
        List<HopRows.Keep> keeps = form.between().keeps();
        Map<String, char[]> secrets = form.between().take();
        Map<String, char[]> hopSecrets = new HashMap<>();
        keeps.stream().filter(HopRows.Keep::secret).forEach(one -> hopSecrets.put(one.by().id(), secrets.get(one.by().id()).clone()));
        // The fields hold Strings we cannot wipe; at least they drop them as soon as the secret is copied.
        char[] typedSecret = form.take().toCharArray();
        char[] toRemember = remember && typedSecret.length > 0 ? typedSecret.clone() : null;

        begin(target, hops);
        promptNanos = 0;
        long started = System.nanoTime();
        long thisAttempt = ++attempt;
        Path finalKeyPath = keyPath;
        worker.execute(() -> {
            char[] secret = typedSecret;
            try {
                SavedSession from = stored != null ? stored : lookLater ? remembered(target, auth, keyFile) : null;
                if (from != null) {
                    Arrays.fill(typedSecret, '\0');
                    secret = store.secret(from);
                }
            } catch (IOException e) {
                wipe(toRemember);
                hopSecrets.values().forEach(ConnectionView::wipe);
                secrets.values().forEach(ConnectionView::wipe);
                Platform.runLater(() -> {
                    if (!closed && thisAttempt == attempt) {
                        over();
                        passage.failed(Passage.KEY, t("saved secret unreadable"));
                        stateDot.setFill(DOT_ALERT);
                        wrong(t("saved secret unreadable: {0}", e.getMessage()), List.of());
                        form.askSecret();
                    }
                });
                return;
            }
            SshCredentials credentials = switch (auth) {
                case KEY -> new SshCredentials.KeyFile(finalKeyPath, secret);
                case AGENT -> new SshCredentials.Agent(keyFile.split(" ", 2)[0]);
                case PASSWORD -> new SshCredentials.Password(secret);
            };
            ServerConnection opened;
            try {
                opened = SshConnection.open(target, credentials, asking, step -> Platform.runLater(() -> step(thisAttempt, step)),
                        Reach.route(hops, store, secrets, hop -> Platform.runLater(() -> crossed(thisAttempt, hop))));
            } catch (SshConnectionException e) {
                credentials.wipe();
                wipe(toRemember);
                hopSecrets.values().forEach(ConnectionView::wipe);
                Platform.runLater(() -> {
                    if (!closed && thisAttempt == attempt) {
                        failed(target, hops, e);
                    }
                });
                return;
            }
            if (closed) {
                // The window closed while connecting: nobody will use this connection.
                wipe(toRemember);
                hopSecrets.values().forEach(ConnectionView::wipe);
                opened.close();
                return;
            }
            long took = (System.nanoTime() - started - promptNanos) / 1_000_000;
            String saveProblem = null;
            if (save) {
                try {
                    // Of the keys of an agent, the one that opened it: the others are not tried again next time.
                    String opens = opened.agentKey().map(SavedSession::agentKey).orElse(keyFile);
                    // Those in between first: the one that was asked for is the last used.
                    for (HopRows.Keep one : keeps) {
                        if (one.by() == null) {
                            // Of the same agent, another key may be the one that opened it.
                            store.remember(one.hop().target(), auth, auth == Auth.AGENT ? "" : opens, remember, toRemember, one.before());
                        } else {
                            store.remember(one.hop().target(), one.by().auth(), one.by().auth() == Auth.PASSWORD ? null : one.by().keyFile(),
                                    one.secret(), hopSecrets.get(one.by().id()), one.before());
                        }
                    }
                    store.remember(target, auth, opens, remember, toRemember, Hops.text(hops.stream().map(Hops.Between::target).toList()));
                } catch (IOException e) {
                    saveProblem = t("the session was not saved: {0}", e.getMessage());
                }
            }
            wipe(toRemember);
            hopSecrets.values().forEach(ConnectionView::wipe);
            if (save && hops.isEmpty()) {
                Wake.learn(opened, target, store);
            }
            String problem = saveProblem;
            Platform.runLater(() -> {
                if (closed || thisAttempt != attempt) {
                    if (closed) {
                        opened.close();
                    } else {
                        worker.execute(opened::close);
                    }
                    return;
                }
                connected(opened, target, took, problem);
            });
        });
    }

    /** What a session keeps of what signs in: the key file, the key of an agent, or null for a password. */
    private String signs(Auth auth) {
        return switch (auth) {
            case KEY -> form.keyFile();
            case AGENT -> form.agentKey();
            case PASSWORD -> null;
        };
    }

    private void connected(ServerConnection opened, SshTarget target, long took, String problem) {
        connection = opened;
        busy = false;
        hideHostKey();
        passage.connected();
        form.done(t("connected"));
        stateDot.setFill(DOT_LIVE);
        List<String> warnings = new ArrayList<>();
        opened.hostKeyWarning().ifPresent(warning -> warnings.add(lower(warning)));
        if (problem != null) {
            warnings.add(problem);
        }
        String words = t("connected to {0}", target) + "  ·  " + took + " ms";
        say(warnings.isEmpty() ? StatusLine.Mode.OK : StatusLine.Mode.BUSY, t("connected"), warnings.isEmpty() ? words : words + "  ·  "
                + String.join("  ·  ", warnings));
        // Seen before the page goes; longer when there are warnings to read.
        PauseTransition pause = new PauseTransition(Duration.millis(warnings.isEmpty() ? 900 : 6000));
        pause.setOnFinished(event -> handOver(opened));
        pause.play();
    }

    private void handOver(ServerConnection opened) {
        // It may have been closed again meanwhile.
        if (onConnected == null || connection != opened) {
            return;
        }
        connection = null;
        onConnected.accept(opened);
    }

    private static void wipe(char[] secret) {
        if (secret != null) {
            Arrays.fill(secret, '\0');
        }
    }

    /** The saved session that remembers a secret for exactly this server, account and key, or null. */
    private SavedSession remembered(SshTarget target, Auth auth, String keyFile) {
        return store.list().stream().filter(one -> one.sameAs(target, auth, keyFile) && one.remembersSecret()).findFirst().orElse(null);
    }

    // What goes on

    private void begin(SshTarget target, List<Hops.Between> hops) {
        busy = true;
        through = hops;
        crossed = -1;
        form.problem("", List.of());
        form.wakes(false);
        form.busy(t("connecting"));
        map.moving(current());
        passage.setThrough(hops.stream().map(Hops.Between::title).toList());
        passage.begin(form.auth());
        stateDot.setFill(DOT_BUSY);
        say(StatusLine.Mode.BUSY, t("working"), t("opening a connection to {0}", target));
    }

    /** Nothing goes on any more: the form and the map can be used again. */
    private void over() {
        busy = false;
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(Answer.REFUSE);
            hostKeyDecision = null;
        }
        hideHostKey();
        form.busy(null);
        map.moving("");
    }

    /**
     * Names the wait the attempt is actually in. Each step is reported by the connection itself as it begins, not on a timer, so a slow
     * server never looks like a missed click.
     */
    private void step(long thisAttempt, SshConnection.Step step) {
        if (closed || thisAttempt != attempt || !busy) {
            return;
        }
        if (crossed >= 0 && crossed < through.size()) {
            // Still on the way: the sign in is to one of those in between.
            form.busy(step == SshConnection.Step.AGENT_SIGNING ? t("waiting for the agent") : t("signing in to {0}", through.get(crossed).title()));
            return;
        }
        passage.reach(switch (step) {
            case READING_THE_KEY -> Passage.KEY;
            case REACHING_THE_SERVER -> Passage.REACH;
            case AUTHENTICATING, AGENT_SIGNING -> Passage.SIGN_IN;
        });
        form.busy(switch (step) {
            case READING_THE_KEY -> t("unlocking the key");
            case REACHING_THE_SERVER -> t("reaching the server");
            case AUTHENTICATING -> t("signing in");
            case AGENT_SIGNING -> t("waiting for the agent");
        });
    }

    /** It got to one of those in between, or past the last of them. */
    private void crossed(long thisAttempt, int hop) {
        if (closed || thisAttempt != attempt || !busy) {
            return;
        }
        crossed = hop;
        if (hop < through.size()) {
            passage.between(hop);
        } else {
            form.busy(t("reaching the server"));
        }
    }

    /**
     * Gives up on what goes on, or closes what was just opened. The server may still answer, but that answer now belongs to nobody: the
     * attempt number has moved on, so the connection is closed when it arrives rather than used.
     */
    private void stop() {
        attempt++;
        if (connection != null) {
            ServerConnection closing = connection;
            connection = null;
            worker.execute(closing::close);
        }
        over();
        rest();
        quiet(t("cancelled"));
        // What was typed is gone with the attempt.
        if (chosen == null || !chosen.kept()) {
            form.askSecret();
        }
    }

    private void failed(SshTarget asked, List<Hops.Between> hops, SshConnectionException failure) {
        over();
        stateDot.setFill(DOT_ALERT);
        Reason reason = failure.reason();
        // Where it stopped: one of those in between, or the server itself.
        int stop = -1;
        for (int i = 0; i < hops.size() && stop < 0; i++) {
            stop = hops.get(i).target().equals(failure.at()) ? i : -1;
        }
        Hops.Between at = stop < 0 ? null : hops.get(stop);
        SshTarget target = at == null ? asked : at.target();
        // What does not answer to another server says nothing of what this computer reaches.
        boolean through = !hops.isEmpty() && stop != 0;
        String words = switch (reason) {
            case KEY_UNREADABLE -> t("key unreadable");
            case AGENT_WITHOUT_KEY -> t("no key to sign with");
            case AGENT_REFUSED -> t("not signed");
            case UNREACHABLE -> t("no answer");
            case HOST_KEY_REJECTED -> t("host key rejected");
            case HOST_KEY_CHANGED -> t("host key changed");
            case HOST_KEY_REVOKED -> t("host key revoked");
            case AUTH_FAILED -> t("sign-in refused");
        };
        if (reason == Reason.UNREACHABLE && !through) {
            words = switch (failure.met()) {
                case NO_NAME -> t("unknown name");
                case REFUSAL -> t("port {0} closed", target.port());
                case BREAK -> t("cut by the server");
                default -> words;
            };
            Knock.Found found = switch (failure.met()) {
                case NO_NAME -> Knock.Found.NO_NAME;
                case REFUSAL -> Knock.Found.REFUSED;
                case SILENCE -> Knock.Found.SILENT;
                default -> null;
            };
            if (found != null) {
                outside.hear(target, new Knock(found, -1, ""));
            }
        }
        if (!hops.isEmpty() && (through || at != null) && !(stop == 0 && reason == Reason.UNREACHABLE)
                && (at != null || reason == Reason.UNREACHABLE)) {
            // The one before is the one that did not reach it.
            boolean past = reason == Reason.UNREACHABLE;
            passage.failedAt(!past ? stop : stop < 0 ? hops.size() - 1 : stop - 1, past, past ? t("does not reach") : words);
        } else {
            passage.failed(switch (reason) {
                case KEY_UNREADABLE, AGENT_WITHOUT_KEY -> Passage.KEY;
                case UNREACHABLE -> Passage.REACH;
                case HOST_KEY_REJECTED, HOST_KEY_CHANGED, HOST_KEY_REVOKED -> Passage.HOST_KEY;
                case AUTH_FAILED, AGENT_REFUSED -> Passage.SIGN_IN;
            }, words);
        }
        if (reason != Reason.UNREACHABLE && reason != Reason.KEY_UNREADABLE && reason != Reason.AGENT_WITHOUT_KEY && !through
                && outside.at(target) != null
                && !outside.at(target).answers()) {
            // It did answer: what was found of it a while ago is no longer so.
            outside.ask(target, true);
        }
        String said = failure.getMessage() == null ? "" : failure.getMessage();
        // Said already, unless there is more to it than the word.
        String detail = switch (reason) {
            case HOST_KEY_CHANGED, HOST_KEY_REJECTED, HOST_KEY_REVOKED -> "";
            // Through another one, it matters which of the two did not answer.
            case UNREACHABLE -> through ? t("{0} does not reach {1}", hops.get(stop < 0 ? hops.size() - 1 : stop - 1).title(),
                    target.host() + ":" + target.port()) : failure.met() == SshConnectionException.Met.NO_NAME
                    || failure.met() == SshConnectionException.Met.REFUSAL
                    || failure.met() == SshConnectionException.Met.SILENCE ? "" : lower(said);
            case AUTH_FAILED -> accepts(said);
            case KEY_UNREADABLE -> lower(said);
            case AGENT_WITHOUT_KEY, AGENT_REFUSED -> said;
        };
        wrong(through && reason == Reason.UNREACHABLE ? detail : (at == null ? "" : at.title() + "  ·  ")
                + (reason == Reason.HOST_KEY_REVOKED ? said : words)
                + (detail.isBlank() ? "" : "  ·  " + detail), at == null ? cures(reason, said.toLowerCase(Locale.ROOT)) : cures(reason, at));
        if (at != null) {
            return;
        }
        switch (reason) {
            case UNREACHABLE -> form.wakes(failure.met() != SshConnectionException.Met.REFUSAL && sleeper() != null);
            case AUTH_FAILED, KEY_UNREADABLE, AGENT_WITHOUT_KEY -> form.askSecret();
            default -> {
            }
        }
    }

    /** What the server takes instead, in words. */
    private static String accepts(String said) {
        if (!said.startsWith(METHODS)) {
            return lower(said);
        }
        String all = Arrays.stream(said.substring(METHODS.length()).split("[,\\s]+")).filter(one -> !one.isEmpty()).map(one -> switch (one) {
            case "publickey" -> t("key");
            case "password", "keyboard-interactive" -> t("password");
            default -> one;
        }).distinct().collect(Collectors.joining(", "));
        return all.isEmpty() ? "" : t("the server takes: {0}", all);
    }

    /** What can be done about one of those in between. */
    private List<Cure> cures(Reason reason, Hops.Between at) {
        List<Cure> all = new ArrayList<>();
        if (reason == Reason.AUTH_FAILED || reason == Reason.KEY_UNREADABLE || reason == Reason.AGENT_WITHOUT_KEY) {
            all.add(access(at));
        }
        held.stream().filter(one -> one.session() != null && one.target().equals(at.target())).findFirst()
                .ifPresent(one -> all.add(new Cure(t("open {0}", at.title()), () -> pick(one.id()))));
        return all;
    }

    private Cure access(Hops.Between one) {
        return new Cure(t("sign in to {0} another way", one.title()), () -> form.askAccess(one));
    }

    /** What can be done about it, from here. */
    private List<Cure> cures(Reason reason, String detail) {
        if (form.auth() == Auth.AGENT) {
            List<Cure> all = new ArrayList<>();
            // One key was asked for: another one of the agent may be the right one.
            if (!form.agentKey().isEmpty() && (reason == Reason.AUTH_FAILED || reason == Reason.AGENT_WITHOUT_KEY)) {
                all.add(new Cure(t("try any of them"), () -> {
                    form.agent("");
                    attempt();
                }));
            }
            if (reason == Reason.AUTH_FAILED && (detail.contains("password") || detail.contains("keyboard-interactive"))) {
                all.add(new Cure(t("sign in with a password"), () -> {
                    form.signWith(Auth.PASSWORD);
                    form.askSecret();
                }));
            }
            return all;
        }
        boolean key = form.auth() == Auth.KEY;
        if (reason == Reason.KEY_UNREADABLE) {
            return List.of(new Cure(t("another key"), () -> {
                File file = chooseKeyFile(form.keyFile());
                if (file != null) {
                    form.key(file.getAbsolutePath());
                }
            }));
        }
        if (reason == Reason.AUTH_FAILED) {
            if (!key && detail.contains("publickey")) {
                return List.of(new Cure(t("sign in with a key"), () -> {
                    form.signWith(Auth.KEY);
                    form.askKey();
                }));
            }
            if (key && (detail.contains("password") || detail.contains("keyboard-interactive"))) {
                return List.of(new Cure(t("sign in with a password"), () -> {
                    form.signWith(Auth.PASSWORD);
                    form.askSecret();
                }));
            }
        }
        return List.of();
    }

    // The key a server shows

    /** Asked by the SSH layer on a thread of its own, which waits until the user trusts or refuses the server. */
    private final SshConnection.HostKeyPrompt asking = new SshConnection.HostKeyPrompt() {
        @Override
        public boolean trust(HostKey key) {
            List<KnownHosts.Kept> others = KnownHosts.standard().others(key);
            return answer(decision -> showHostKey(key, others, decision)) != Answer.REFUSE;
        }

        @Override
        public Answer changed(Change change) {
            return answer(decision -> showChanged(change, decision));
        }
    };

    private Answer answer(Consumer<CompletableFuture<Answer>> ask) {
        if (closed) {
            return Answer.REFUSE;
        }
        CompletableFuture<Answer> decision = new CompletableFuture<>();
        long shownAt = System.nanoTime();
        Platform.runLater(() -> ask.accept(decision));
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Answer.REFUSE;
        } catch (ExecutionException e) {
            return Answer.REFUSE;
        } finally {
            promptNanos += System.nanoTime() - shownAt;
        }
    }

    private void showHostKey(HostKey key, List<KnownHosts.Kept> others, CompletableFuture<Answer> decision) {
        if (asks(decision)) {
            hostKey.unknown(key, others, this::settle);
            say(StatusLine.Mode.BUSY, t("working"), t("unknown host key"));
        }
    }

    /**
     * A server that answers with another key than the ones it is known by. Nothing goes on until somebody says whether it was reinstalled:
     * otherwise another machine answers in its place, and what signs in would be given to it.
     */
    private void showChanged(Change change, CompletableFuture<Answer> decision) {
        if (asks(decision)) {
            passage.changed(t("another key"));
            hostKey.changed(change, this::settle);
            say(StatusLine.Mode.ERROR, t("stopped"), t("host key changed"));
        }
    }

    /** Makes room for a question; false when the attempt was given up meanwhile. */
    private boolean asks(CompletableFuture<Answer> decision) {
        if (closed || !busy) {
            decision.complete(Answer.REFUSE);
            return false;
        }
        hostKeyDecision = decision;
        form.setVisible(false);
        hostKey.setVisible(true);
        about(false);
        if (!through.isEmpty() && crossed < through.size()) {
            // The key of the next one on the way.
            passage.asked(Math.min(crossed + 1, through.size() - 1));
        } else {
            passage.reach(Passage.HOST_KEY);
        }
        stateDot.setFill(DOT_ALERT);
        return true;
    }

    private void settle(Answer answer) {
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(answer);
            hostKeyDecision = null;
        }
        hideHostKey();
        if (answer != Answer.REFUSE) {
            passage.trusted();
            stateDot.setFill(DOT_BUSY);
            say(StatusLine.Mode.BUSY, t("working"), t("signing in"));
        }
    }

    private void about(boolean shown) {
        if (aboutPlace != null) {
            Sheet.show(aboutPlace, shown);
        }
    }

    private void hideHostKey() {
        hostKey.setVisible(false);
        form.setVisible(true);
        about(true);
    }

    // One that sleeps

    /** The server in the form, when it can be woken from here; or null. */
    private SavedSession sleeper() {
        SshTarget target = form.parsed();
        SavedSession session = target == null || !store.ready() || !form.jump().isEmpty() ? null : store.list().stream()
                .filter(one -> one.target().equals(target) && !one.card().isEmpty()).findFirst().orElse(null);
        return Wake.possible(session) ? session : null;
    }

    /** Calls it, waits for it to answer, then connects as the form says. */
    private void wake() {
        SavedSession session = sleeper();
        if (busy || session == null) {
            return;
        }
        long thisAttempt = ++attempt;
        begin(session.target(), List.of());
        passage.reach(Passage.REACH);
        form.busy(t("waking up {0}", session.title()));
        say(StatusLine.Mode.BUSY, t("working"), t("waking up {0}", session.title()));
        Wake.up(session, () -> !closed && thisAttempt == attempt, () -> Platform.runLater(() -> {
            if (!closed && thisAttempt == attempt) {
                over();
                rest();
                if (chosen != null && !chosen.kept() && !form.typed()) {
                    open(chosen.id());
                } else {
                    attempt();
                }
            }
        }), silence -> Platform.runLater(() -> {
            if (!closed && thisAttempt == attempt) {
                over();
                rest();
                String words = silence == Wake.Silence.CALLED ? t("called, no answer") + "  ·  " + t("its BIOS has to allow it")
                        : t("the call could not leave this computer");
                form.quietly(words);
                form.wakes(true);
                quiet(words);
            }
        }));
    }

    // Around it

    /** Ctrl+K before a session: a new connection, the keys, and every saved session to connect to. */
    public List<Palette.Entry> paletteEntries() {
        List<Palette.Entry> all = new ArrayList<>();
        all.add(new Palette.Entry(t("new connection"), "", t("action"), this::fresh));
        all.add(new Palette.Entry(t("my keys"), "", t("screen"), this::showKeys));
        all.add(new Palette.Entry(t("import servers"), "~/.ssh/config", t("action"), this::showImport));
        if (beside == null) {
            all.add(new Palette.Entry(t("library"), t("how Kubo works"), t("screen"), gemmie::library));
            all.add(new Palette.Entry(t("what's new"), "", t("screen"), () -> gemmie.news(GemmieSheets.version())));
            all.add(new Palette.Entry(t("help and support"), "reddit · youtube · github · mail", t("screen"), gemmie::support));
            all.add(new Palette.Entry(t("about Gemmie"), "gemmi-e.com/contact", t("screen"), gemmie::support));
        }
        for (Held one : held) {
            if (open(one.target()) != null) {
                // Offered with the open ones.
                continue;
            }
            if (one.session() == null) {
                all.add(new Palette.Entry(one.config().alias(), one.target() + "  ·  ~/.ssh/config", t("server"), () -> pick(one.id())));
                continue;
            }
            String address = one.target().username() + "@" + one.target().host() + (one.target().port() == 22 ? "" : ":" + one.target().port());
            String how = one.agent() ? t("with an agent") : one.key() ? t("with a key") : t("with a password");
            String title = one.session().title();
            boolean named = !title.equals(one.target().host());
            all.add(new Palette.Entry(named ? title : address, named ? address + "  ·  " + how : how, t("server"),
                    () -> open(one.id())));
        }
        return all;
    }

    /** The keys of this computer, made, imported, given to servers: a card over the screen. */
    void showKeys() {
        over(() -> new KeysSheet(ring, store, path -> {
            hide();
            form.key(path);
        }, this::again, this::hide));
    }

    /** The servers of ~/.ssh/config, or of another file like it, to save at once. */
    void showImport() {
        over(() -> {
            ConfigSheet card = new ConfigSheet(me, store::list, this::bring, this::hide);
            card.open(SshConfig.FILE);
            outside.agents(heard -> card.agent(!heard.keys().isEmpty()));
            return card;
        });
    }

    /** Puts a window over this screen, as soon as the saved servers can be read. */
    private void over(Supplier<Sheet> window) {
        if (overlay != null || busy) {
            return;
        }
        if (!store.ready()) {
            // Asked for in the moment Windows is still opening the key: the card opens as soon as it has.
            say(StatusLine.Mode.BUSY, t("working"), t("opening saved servers"));
            store.whenReady(() -> Platform.runLater(() -> {
                if (!closed) {
                    quiet("");
                    over(window);
                }
            }));
            return;
        }
        overlay = new StackPane(window.get());
        overlay.setPadding(new Insets(24));
        overlay.getStyleClass().add("picker-scrim");
        getChildren().add(overlay);
    }

    private void hide() {
        if (overlay != null) {
            for (Node one : overlay.getChildren()) {
                if (one instanceof KeysSheet keys) {
                    keys.close();
                }
            }
            getChildren().remove(overlay);
            overlay = null;
            if (!closed) {
                again();
            }
        }
    }

    private void bring(List<SavedSession> servers) {
        try {
            store.bring(servers);
        } catch (IOException e) {
            ((Sheet) overlay.getChildren().get(0)).say(Sheet.Tone.PROBLEM, t("not saved: {0}", e.getMessage()));
            return;
        }
        hide();
        say(StatusLine.Mode.OK, t("done"), servers.size() == 1 ? t("{0} imported", servers.get(0).title())
                : t("{0} servers imported", servers.size()));
    }

    // Words

    private void wrong(String words, List<Cure> cures) {
        form.problem(words, cures);
        say(StatusLine.Mode.ERROR, t("failed"), words);
    }

    private void quiet(String words) {
        say(StatusLine.Mode.IDLE, t("ready"), words);
    }

    private void say(StatusLine.Mode mode, String word, String words) {
        statusLine.show(mode, word, words);
    }

    /** A sentence from another layer, started in lower case like every other line of the screen. */
    private static String lower(String sentence) {
        return sentence == null || sentence.isEmpty() ? "" : Character.toLowerCase(sentence.charAt(0)) + sentence.substring(1);
    }

    // Previews: the page as it is while something goes on, with no server

    GemmieSheets gemmieForPreview() {
        return gemmie;
    }

    KeysSheet keysForPreview() {
        showKeys();
        return (KeysSheet) overlay.getChildren().get(0);
    }

    ConfigSheet importForPreview(SshConfig.Reading reading) {
        over(() -> {
            ConfigSheet card = new ConfigSheet(me, store::list, this::bring, this::hide);
            card.show(reading);
            outside.agents(heard -> card.agent(!heard.keys().isEmpty()));
            return card;
        });
        return (ConfigSheet) overlay.getChildren().get(0);
    }

    void pickForPreview(String title) {
        held.stream().filter(one -> title.equals(one.session() == null ? one.config().alias() : one.session().title())).findFirst()
                .ifPresent(one -> pick(one.id()));
    }

    void typeForPreview(String address, String jump, String key) {
        fresh();
        form.fresh(address, jump, key);
        look();
        draw();
    }

    void agentForPreview(String address, String key) {
        fresh();
        form.freshByAgent(address, "", key);
        look();
        draw();
    }

    /** Typed by hand, the caret at its end or before its "@". */
    void hintsForPreview(String typed, boolean account) {
        applyCss();
        layout();
        form.hintsForPreview(typed, account);
    }

    void computerForPreview(String name) {
        me = name;
        draw();
    }

    void searchForPreview() {
        outside.search();
    }

    Passage beginForPreview() {
        begin(form.parsed(), form.between().hops());
        return passage;
    }

    void crossedForPreview(int hop) {
        crossed(attempt, hop);
    }

    HostKeyTalk askForPreview(HostKey key, List<KnownHosts.Kept> others) {
        showHostKey(key, others, new CompletableFuture<>());
        return hostKey.talkForPreview();
    }

    HostKeyPane changedForPreview(Change change) {
        showChanged(change, new CompletableFuture<>());
        return hostKey;
    }

    void failForPreview(SshConnectionException failure) {
        failed(form.parsed(), form.between().hops(), failure);
    }

    void handForPreview(com.kubo.keys.KeyAgent agent, Path file) {
        form.handForPreview(agent, file);
    }

    void agentsForPreview() {
        applyCss();
        layout();
        form.agentsInSight();
    }

    void asleepForPreview() {
        form.wakes(true);
    }

    Beside besideForPreview() {
        return beside;
    }

    void findForPreview(String words) {
        find.setText(words);
    }
}
