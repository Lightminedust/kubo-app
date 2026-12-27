package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Around;
import com.kubo.connection.Knock;
import com.kubo.connection.Reach;
import com.kubo.connection.Road;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.SshConfig;
import com.kubo.connection.Wake;
import com.kubo.connection.ssh.SshConnection;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * First screen: this computer, the networks it goes through and every server it can reach, drawn; beside them the way in to the one that is
 * picked, or to a new one.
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
    /** From this many on, a name is found faster than it is looked for. */
    private static final int MANY = 9;

    /** A saved server or one of ~/.ssh/config, and what its key file said of it: read once, not each time the map is drawn. */
    private record Held(String id, SavedSession session, SshConfig.Host config, SshTarget target, boolean key, String keyFile, String with,
                        boolean lost, boolean kept) {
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
    private final AboutPane about;
    /** The library, the news, help and support, the studio: cards over this screen. */
    private final GemmieSheets gemmie = new GemmieSheets(this);
    private final StatusLine statusLine = new StatusLine();
    private final Tile mapTile;
    private final TextField find = new TextField();
    private final Circle stateDot = new Circle(3.5, DOT_IDLE);
    private final Label portLabel = new Label("port —");
    private final Label tally = new Label();
    private StackPane keysOverlay;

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
    private CompletableFuture<Boolean> hostKeyDecision;
    private volatile long promptNanos;
    private boolean busy;
    private SshConnection connection;
    private Consumer<SshConnection> onConnected;
    private Runnable onLanguage = () -> { };
    private Runnable check = () -> { };
    // Set when the view closes: a connection finishing afterwards is closed at once instead of being handed over.
    private volatile boolean closed;
    private long attempt;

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
        BorderPane workspace = new BorderPane(new Pair(mapTile, access, new Tile(t("about"), about).accent("tile-cyan")));
        workspace.setTop(header());
        workspace.setBottom(statusLine);
        workspace.getStyleClass().add("connection-workspace");
        getChildren().add(workspace);
        // Enter is for what lies over this screen, while something does.
        getChildren().addListener((ListChangeListener<Node>) change -> form.leads(getChildren().size() == 1));

        outside.home();
        read();
        first();
        Palette.offer(this::paletteEntries);
    }

    /** Receives the open connection once the "connected" state has been shown; the receiver then owns it. */
    public void setOnConnected(Consumer<SshConnection> onConnected) {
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
        if (keysOverlay != null) {
            hideKeys();
        }
        if (connection != null) {
            connection.close();
            connection = null;
        }
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(false);
        }
        worker.shutdownNow();
    }

    /** The bar across the top, the way tmux keeps one; under it what this screen has besides connecting. */
    private VBox header() {
        Label window = new Label(t("connect"));
        window.getStyleClass().add("term-window");
        HBox state = new HBox(8, stateDot, portLabel);
        state.setAlignment(Pos.CENTER_LEFT);
        state.getStyleClass().add("term-block");
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("connect"), window, null, languages(), state);

        Button support = action(t("help and support"), gemmie::support);
        support.getStyleClass().add("redis-action-lit");
        Region divider = new Region();
        divider.getStyleClass().add("nav-divider");
        divider.setMinSize(1, 14);
        divider.setMaxSize(1, 14);
        tally.setMinWidth(USE_PREF_SIZE);
        HBox row = new HBox(18, action(t("new connection"), this::fresh), action(t("my keys"), this::showKeys), action(t("re-read"), this::reread),
                find, gap(), action(t("library"), gemmie::library), action(t("what's new"), () -> gemmie.news(GemmieSheets.version())), support,
                divider,
                tally);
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
        String name = System.getenv("COMPUTERNAME");
        if (name == null || name.isBlank()) {
            name = System.getenv("HOSTNAME");
        }
        return name == null || name.isBlank() ? t("this computer") : name.toLowerCase(Locale.ROOT);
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
            all.add(new Held(one.id(), one, null, one.target(), key, one.keyFile(), key ? keyName(one.keyFile()) : "", asks == Reach.Asks.KEY_FILE,
                    asks == Reach.Asks.NOTHING));
        }
        for (SshConfig.Host host : configHosts()) {
            if (sessions.stream().noneMatch(one -> one.target().equals(host.target()))) {
                boolean key = !host.identityFile().isEmpty() && isFile(host.identityFile());
                all.add(new Held(CONFIG + host.alias(), null, host, host.target(), key, key ? host.identityFile() : "",
                        key ? keyName(host.identityFile()) : "", false, key && !locked(host.identityFile())));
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
        for (SshTarget one : between()) {
            outside.look(one);
            outside.ask(one, false);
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
        for (SshTarget one : wanted.isEmpty() ? between() : List.<SshTarget>of()) {
            ways.add(new Way("between:" + one, Way.Sort.BETWEEN, one.host(), one, true, "", true, false, "", 0, outside.roadTo(one),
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
        map.show(ways, openers(), !store.ready());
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
                outside.asking(to), outside.at(to), outside.left(to));
    }

    /** The servers others are reached through and that are not known by themselves. */
    private List<SshTarget> between() {
        List<SshTarget> all = new ArrayList<>();
        for (Held one : held) {
            SshTarget jump = one.session() == null ? null : WayPlan.jump(one.session().jump(), one.session().username());
            if (jump != null && held.stream().noneMatch(other -> WayPlan.address(other.target()).equals(WayPlan.address(jump)))
                    && all.stream().noneMatch(other -> WayPlan.address(other).equals(WayPlan.address(jump)))) {
                all.add(jump);
            }
        }
        return all;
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

    private static boolean isFile(String file) {
        try {
            return Files.isRegularFile(Path.of(file));
        } catch (InvalidPathException notOne) {
            return false;
        }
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
        read();
        for (Held one : held) {
            if (one.session() != null && one.session().jump().isEmpty()) {
                outside.ask(one.target(), true);
            }
        }
        between().forEach(one -> outside.ask(one, true));
        look();
        draw();
    }

    // The one that is picked

    private void pick(String id) {
        if (busy || connection != null) {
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
        } else {
            form.fresh(one.target().toString(), one.config().jump(), one.keyFile());
        }
        rest();
        if (one.config() != null && !one.config().note().isEmpty()) {
            form.quietly(one.config().note());
        }
        look();
        draw();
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
        passage.setKey(form.auth() == Auth.KEY);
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
                        form.auth() == Auth.KEY ? form.keyFile() : null) : target.equals(chosen.target()));
                if (!same) {
                    chosen = null;
                    form.letGo();
                }
            }
            // What was wrong is being put right.
            if (passage.phase() != Passage.Phase.IDLE || form.saysProblem()) {
                rest();
            }
            passage.setKey(form.auth() == Auth.KEY);
            if (settled) {
                look();
            } else {
                seen();
            }
            ConnectionView.this.choose();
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
        public List<SavedSession> others() {
            return store.ready() ? store.list() : List.of();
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
        SshTarget jump = WayPlan.jump(form.jump(), target.username());
        if (jump == null && !form.jump().isEmpty()) {
            form.problem(t("jump host: user@host or user@host:port"), List.of());
            return;
        }
        Auth auth = form.auth();
        String keyFile = auth == Auth.KEY ? form.keyFile() : null;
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
        } else if (!typed && stored == null && !lookLater) {
            form.problem(t("type the password"), List.of());
            form.askSecret();
            return;
        }
        boolean save = form.saves();
        boolean remember = form.keepsSecret();
        // The fields hold Strings we cannot wipe; at least they drop them as soon as the secret is copied.
        char[] typedSecret = form.take().toCharArray();
        char[] toRemember = remember && typedSecret.length > 0 ? typedSecret.clone() : null;

        begin(target);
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
            SshCredentials credentials = auth == Auth.KEY ? new SshCredentials.KeyFile(finalKeyPath, secret) : new SshCredentials.Password(secret);
            SshConnection opened;
            try {
                opened = SshConnection.open(target, credentials, this::askHostKey, step -> Platform.runLater(() -> step(thisAttempt, step)), jump);
            } catch (SshConnectionException e) {
                wipe(toRemember);
                Platform.runLater(() -> {
                    if (!closed && thisAttempt == attempt) {
                        failed(target, jump != null, e);
                    }
                });
                return;
            }
            if (closed) {
                // The window closed while connecting: nobody will use this connection.
                wipe(toRemember);
                opened.close();
                return;
            }
            long took = (System.nanoTime() - started - promptNanos) / 1_000_000;
            String saveProblem = null;
            if (save) {
                try {
                    store.remember(target, auth, keyFile, remember, toRemember, jump == null ? "" : jump.toString());
                } catch (IOException e) {
                    saveProblem = t("the session was not saved: {0}", e.getMessage());
                }
            }
            wipe(toRemember);
            if (save && jump == null) {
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

    private void connected(SshConnection opened, SshTarget target, long took, String problem) {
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

    private void handOver(SshConnection opened) {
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

    private void begin(SshTarget target) {
        busy = true;
        form.problem("", List.of());
        form.wakes(false);
        form.busy(t("connecting"));
        map.moving(current());
        passage.begin(form.auth() == Auth.KEY);
        stateDot.setFill(DOT_BUSY);
        say(StatusLine.Mode.BUSY, t("working"), t("opening a connection to {0}", target));
    }

    /** Nothing goes on any more: the form and the map can be used again. */
    private void over() {
        busy = false;
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(false);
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
        passage.reach(switch (step) {
            case READING_THE_KEY -> Passage.KEY;
            case REACHING_THE_SERVER -> Passage.REACH;
            case AUTHENTICATING -> Passage.SIGN_IN;
        });
        form.busy(switch (step) {
            case READING_THE_KEY -> t("unlocking the key");
            case REACHING_THE_SERVER -> t("reaching the server");
            case AUTHENTICATING -> t("signing in");
        });
    }

    /**
     * Gives up on what goes on, or closes what was just opened. The server may still answer, but that answer now belongs to nobody: the
     * attempt number has moved on, so the connection is closed when it arrives rather than used.
     */
    private void stop() {
        attempt++;
        if (connection != null) {
            SshConnection closing = connection;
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

    private void failed(SshTarget target, boolean through, SshConnectionException failure) {
        over();
        stateDot.setFill(DOT_ALERT);
        Reason reason = failure.reason();
        String words = switch (reason) {
            case KEY_UNREADABLE -> t("key unreadable");
            case UNREACHABLE -> t("no answer");
            case HOST_KEY_REJECTED -> t("host key rejected");
            case HOST_KEY_CHANGED -> t("host key changed");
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
        passage.failed(switch (reason) {
            case KEY_UNREADABLE -> Passage.KEY;
            case UNREACHABLE -> Passage.REACH;
            case HOST_KEY_REJECTED, HOST_KEY_CHANGED -> Passage.HOST_KEY;
            case AUTH_FAILED -> Passage.SIGN_IN;
        }, words);
        if (reason != Reason.UNREACHABLE && reason != Reason.KEY_UNREADABLE && !through && outside.at(target) != null
                && !outside.at(target).answers()) {
            // It did answer: what was found of it a while ago is no longer so.
            outside.ask(target, true);
        }
        String said = failure.getMessage() == null ? "" : failure.getMessage();
        // Said already, unless there is more to it than the word.
        String detail = switch (reason) {
            case HOST_KEY_CHANGED, HOST_KEY_REJECTED -> "";
            // Through another one, it matters which of the two did not answer.
            case UNREACHABLE -> through ? lower(said) : failure.met() == SshConnectionException.Met.NO_NAME
                    || failure.met() == SshConnectionException.Met.REFUSAL
                    || failure.met() == SshConnectionException.Met.SILENCE ? "" : lower(said);
            case AUTH_FAILED -> accepts(said);
            case KEY_UNREADABLE -> lower(said);
        };
        wrong(words + (detail.isBlank() ? "" : "  ·  " + detail), cures(reason, said.toLowerCase(Locale.ROOT)));
        switch (reason) {
            case UNREACHABLE -> form.wakes(failure.met() != SshConnectionException.Met.REFUSAL && sleeper() != null);
            case AUTH_FAILED, KEY_UNREADABLE -> form.askSecret();
            case HOST_KEY_CHANGED -> {
                if (!failure.host().isBlank()) {
                    changedKey(target, failure);
                }
            }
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

    /** What can be done about it, from here. */
    private List<Cure> cures(Reason reason, String detail) {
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

    /** Called by the SSH layer on its own thread; blocks it until the user trusts or rejects the server. */
    private boolean askHostKey(HostKey key) {
        if (closed) {
            return false;
        }
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        long shownAt = System.nanoTime();
        Platform.runLater(() -> showHostKey(key, decision));
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        } finally {
            promptNanos += System.nanoTime() - shownAt;
        }
    }

    private void showHostKey(HostKey key, CompletableFuture<Boolean> decision) {
        if (closed || !busy) {
            // Given up on meanwhile.
            decision.complete(false);
            return;
        }
        hostKeyDecision = decision;
        hostKey.unknown(key, () -> settle(true), () -> settle(false));
        form.setVisible(false);
        hostKey.setVisible(true);
        passage.reach(Passage.HOST_KEY);
        stateDot.setFill(DOT_ALERT);
        say(StatusLine.Mode.BUSY, t("working"), t("unknown host key"));
    }

    private void settle(boolean trusted) {
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(trusted);
            hostKeyDecision = null;
        }
        hideHostKey();
        if (trusted) {
            passage.trusted();
            stateDot.setFill(DOT_BUSY);
        }
    }

    private void hideHostKey() {
        hostKey.setVisible(false);
        form.setVisible(true);
    }

    /**
     * A server that answered with another key than the one trusted. Refused, as it must be; and since the trusted keys are sealed and cannot
     * be edited by hand, the one way past it is here: for a server that was reinstalled.
     */
    private void changedKey(SshTarget target, SshConnectionException failure) {
        form.setVisible(false);
        hostKey.setVisible(true);
        String name = failure.host();
        Consumer<HostKey> show = known -> hostKey.changed(name, known, failure.shown(), () -> forget(name), () -> {
            hideHostKey();
            look();
        });
        show.accept(null);
        outside.trusted(target, all -> {
            // The one of the same sort: a server is known by several.
            HostKey known = all == null || all.isEmpty() ? null : all.stream().filter(one -> failure.shown() != null
                    && one.algorithm().equals(failure.shown().algorithm())).findFirst().orElse(all.get(0));
            if (known != null && hostKey.isVisible() && !busy) {
                show.accept(known);
            }
        });
    }

    private void forget(String name) {
        hostKey.still(true);
        say(StatusLine.Mode.BUSY, t("working"), t("forgetting {0}", name));
        worker.execute(() -> {
            String said;
            boolean done;
            try {
                done = SshConnection.forgetHostKey(name) > 0;
                said = done ? t("old key of {0} forgotten", name) : t("no key kept for {0}", name);
            } catch (IOException e) {
                done = false;
                said = t("not forgotten: {0}", lower(e.getMessage()));
            }
            boolean forgotten = done;
            String words = said;
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                hostKey.still(false);
                if (forgotten) {
                    hideHostKey();
                    rest();
                    look();
                    quiet(words);
                } else {
                    say(StatusLine.Mode.ERROR, t("failed"), words);
                }
            });
        });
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
        begin(session.target());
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
    private List<Palette.Entry> paletteEntries() {
        List<Palette.Entry> all = new ArrayList<>();
        all.add(new Palette.Entry(t("new connection"), "", t("action"), this::fresh));
        all.add(new Palette.Entry(t("my keys"), "", t("screen"), this::showKeys));
        all.add(new Palette.Entry(t("library"), t("how Kubo works"), t("screen"), gemmie::library));
        all.add(new Palette.Entry(t("what's new"), "", t("screen"), () -> gemmie.news(GemmieSheets.version())));
        all.add(new Palette.Entry(t("help and support"), "reddit · youtube · github · mail", t("screen"), gemmie::support));
        all.add(new Palette.Entry(t("about Gemmie"), "gemmi-e.com/contact", t("screen"), gemmie::support));
        for (Held one : held) {
            if (one.session() == null) {
                all.add(new Palette.Entry(one.config().alias(), one.target() + "  ·  ~/.ssh/config", t("server"), () -> pick(one.id())));
                continue;
            }
            String address = one.target().username() + "@" + one.target().host() + (one.target().port() == 22 ? "" : ":" + one.target().port());
            String how = one.key() ? t("with a key") : t("with a password");
            boolean named = !one.session().name().isBlank();
            all.add(new Palette.Entry(named ? one.session().name() : address, named ? address + "  ·  " + how : how, t("server"),
                    () -> open(one.id())));
        }
        return all;
    }

    /** The keys of this computer, made, imported, given to servers: a card over the screen. */
    void showKeys() {
        if (keysOverlay != null || busy) {
            return;
        }
        if (!store.ready()) {
            // Asked for in the moment Windows is still opening the key: the card opens as soon as it has.
            say(StatusLine.Mode.BUSY, t("working"), t("opening keys"));
            store.whenReady(() -> Platform.runLater(() -> {
                if (!closed) {
                    quiet("");
                    showKeys();
                }
            }));
            return;
        }
        KeysSheet card = new KeysSheet(ring, store, path -> {
            hideKeys();
            form.key(path);
        }, this::again, this::hideKeys);
        keysOverlay = new StackPane(card);
        keysOverlay.setPadding(new Insets(24));
        keysOverlay.getStyleClass().add("picker-scrim");
        getChildren().add(keysOverlay);
    }

    private void hideKeys() {
        if (keysOverlay != null) {
            for (Node one : keysOverlay.getChildren()) {
                ((KeysSheet) one).close();
            }
            getChildren().remove(keysOverlay);
            keysOverlay = null;
            if (!closed) {
                again();
            }
        }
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
        return (KeysSheet) keysOverlay.getChildren().get(0);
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

    void computerForPreview(String name) {
        me = name;
        draw();
    }

    void searchForPreview() {
        outside.search();
    }

    Passage beginForPreview() {
        begin(form.parsed());
        return passage;
    }

    void askForPreview(HostKey key) {
        showHostKey(key, new CompletableFuture<>());
    }

    void failForPreview(SshConnectionException failure) {
        failed(form.parsed(), !form.jump().isEmpty(), failure);
    }

    void asleepForPreview() {
        form.wakes(true);
    }

    void findForPreview(String words) {
        find.setText(words);
    }
}
