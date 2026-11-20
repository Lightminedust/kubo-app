package com.kubo.ui.databases;

import com.kubo.databases.Db;
import com.kubo.databases.DbService;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The databases of a server, on the model of the Redis screen: how big each one is and which tables take the room,
 * who is connected and what they are running, and the queries the server spent the most time on.
 *
 * <p>One tab per database server found, on the host or in a container. The counts on top are also filters: the
 * connections that are running something, the ones holding a transaction open while doing nothing. A connection
 * can be ended from its row, after a yes.
 */
public final class DatabaseScope extends ScreenFrame {

    public static final String ATTENTION = "DATABASES";

    /** What the screen needs from the window around it. */
    public interface Hands {
        /** Opens the download page over this screen. */
        void software();
    }

    private enum Only { ALL, ACTIVE, STUCK }

    private final DbService service;
    private final Hands hands;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-databases");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(10), event -> quietRead()));

    private final HBox tabs = new HBox(18);
    private final Stat databasesStat = new Stat("databases", KuboCard.CYAN, () -> { });
    private final Stat diskStat = new Stat("on disk", KuboCard.VIOLET, () -> { });
    private final Stat connectionsStat = new Stat("connections", KuboCard.GREEN, () -> only(Only.ALL));
    private final Stat activeStat = new Stat("running a query", KuboCard.CYAN, () -> only(Only.ACTIVE));
    private final Stat stuckStat = new Stat("idle in a transaction", KuboCard.AMBER, () -> only(Only.STUCK));
    private final ToggleButton showSystem = new ToggleButton("system databases");
    private final VBox databasesBox = new VBox(2);
    private final VBox tablesBox = new VBox(2);
    private final VBox sessionsBox = new VBox(2);
    private final VBox slowBox = new VBox(2);
    private final VBox emptyBox = new VBox(12);
    private final HBox tiles;
    private HBox stats;
    private final Tile databasesTile;
    private final Tile tablesTile;
    private final Tile sessionsTile;
    private final Tile slowTile;

    private List<Db.Instance> instances = List.of();
    private boolean dockerHidden;
    private boolean searched;
    private Db.Instance instance;
    private Db.Overview overview;
    private String problem;
    private String database;
    private List<Db.Table> tables;
    private String tablesProblem;
    private boolean tablesLoading;
    private Only only = Only.ALL;
    private boolean reading;
    private boolean closed;

    public DatabaseScope(DbService service, Hands hands, String who) {
        super("databases");
        this.service = service;
        this.hands = hands;
        setWho(who);
        setSoftware(hands::software);

        tabs.setAlignment(Pos.CENTER_LEFT);
        Button reread = action("re-read", this::start);
        Button help = action("?", () -> showOverlay(help()));
        addActions(tabs, separator(), reread, help);

        connectionsStat.setTip("every connection to this server: click to show them all");
        activeStat.setTip("connections running a query right now");
        stuckStat.setTip("connections holding a transaction open while doing nothing: they block other writes");
        stats = new HBox(10, databasesStat, diskStat, connectionsStat, activeStat, stuckStat);

        showSystem.getStyleClass().add("kfilter");
        showSystem.setFocusTraversable(false);
        showSystem.setOnAction(event -> drawDatabases());
        databasesTile = new Tile("databases", column(databasesBox, showSystem)).accent("tile-cyan");
        tablesTile = new Tile("tables", column(tablesBox, null)).accent("tile-violet");
        sessionsTile = new Tile("connections", column(sessionsBox, null)).accent("tile-green");
        slowTile = new Tile("slow queries", column(slowBox, null)).accent("tile-amber");
        for (Tile tile : new Tile[]{databasesTile, tablesTile, sessionsTile, slowTile}) {
            tile.setMinHeight(160);
            VBox.setVgrow(tile, Priority.ALWAYS);
        }
        VBox left = new VBox(18, databasesTile, tablesTile);
        VBox right = new VBox(18, sessionsTile, slowTile);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        left.setMinWidth(380);
        left.setPrefWidth(520);
        right.setMinWidth(420);
        right.setPrefWidth(640);
        tiles = new HBox(18, left, right);
        VBox.setVgrow(tiles, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, stats, emptyBox, tiles);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    // Reading

    /** Looks for database servers, then reads the first one. */
    public void start() {
        if (service == null || closed) {
            return;
        }
        begin("looking for databases");
        worker.execute(() -> {
            DbService.Found found;
            try {
                found = service.find();
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    notice("the search did not work: " + failed.getMessage(), true);
                });
                return;
            }
            Platform.runLater(() -> {
                end();
                if (closed) {
                    return;
                }
                searched = true;
                instances = found.instances();
                dockerHidden = found.dockerHidden();
                Db.Instance keep = instance != null && instances.contains(instance) ? instance
                        : instances.isEmpty() ? null
                        : instances.get(0);
                drawTabs();
                pick(keep);
                if (!poll.getStatus().equals(javafx.animation.Animation.Status.RUNNING)) {
                    poll.play();
                }
            });
        });
    }

    /** Root changed: what can be read changed with it. */
    public void rootChanged() {
        start();
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        dispose();
        worker.shutdownNow();
    }

    private void pick(Db.Instance chosen) {
        instance = chosen;
        overview = null;
        problem = null;
        database = null;
        tables = null;
        drawTabs();
        draw();
        if (chosen != null) {
            read(false);
        }
    }

    private void read(boolean quiet) {
        if (instance == null || reading || closed) {
            return;
        }
        if (service.needsRoot(instance)) {
            problem = null;
            draw();
            return;
        }
        reading = true;
        Db.Instance asked = instance;
        if (!quiet) {
            begin("reading " + asked.label());
        }
        worker.execute(() -> {
            Db.Overview read = null;
            String trouble = null;
            try {
                read = service.overview(asked);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            Db.Overview answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                reading = false;
                if (!quiet) {
                    end();
                }
                if (closed || !asked.equals(instance)) {
                    return;
                }
                if (answer != null) {
                    overview = answer;
                    problem = null;
                    if (database == null) {
                        database = answer.databases().stream().filter(one -> !one.system())
                                .map(Db.Database::name).findFirst().orElse(null);
                        if (database != null) {
                            readTables();
                        }
                    }
                } else if (!quiet) {
                    problem = said;
                    troubled(said);
                }
                draw();
            });
        });
    }

    private void quietRead() {
        if (!busy() && overview != null && getScene() != null && getScene().getWindow() != null
                && getScene().getWindow().isFocused()) {
            read(true);
        }
    }

    private void readTables() {
        if (instance == null || database == null || service == null) {
            return;
        }
        Db.Instance asked = instance;
        String name = database;
        tables = null;
        tablesProblem = null;
        tablesLoading = true;
        drawTables();
        worker.execute(() -> {
            List<Db.Table> read = null;
            String trouble = null;
            try {
                read = service.tables(asked, name);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            List<Db.Table> answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                if (asked.equals(instance) && name.equals(database)) {
                    tablesLoading = false;
                    tables = answer;
                    tablesProblem = said;
                    drawTables();
                }
            });
        });
    }

    private void endSession(Db.Session session) {
        ConfirmCard card = new ConfirmCard("end connection " + session.id() + "?",
                "what it has not committed is rolled back, and " + (session.user().isEmpty() ? "its program"
                        : session.user()) + " has to connect again.", null, "end it", true, done ->
                worker.execute(() -> {
                    String trouble;
                    try {
                        var entry = service.end(instance, session.id());
                        trouble = entry.success() ? null : Db.problem(entry.error()).isEmpty()
                                ? "it did not end (exit " + entry.exitCode() + ")" : Db.problem(entry.error());
                    } catch (RuntimeException failed) {
                        trouble = failed.getMessage();
                    }
                    String said = trouble;
                    Platform.runLater(() -> {
                        done.accept(said);
                        if (said == null) {
                            hideOverlay();
                            notice("connection " + session.id() + " ended", false);
                            read(true);
                        }
                    });
                }), this::hideOverlay);
        showOverlay(card);
    }

    // Drawing

    private void drawTabs() {
        tabs.getChildren().clear();
        for (Db.Instance one : instances) {
            Button tab = action(one.label(), () -> pick(one));
            if (one.equals(instance)) {
                tab.getStyleClass().add("tab-on");
            }
            tabs.getChildren().add(tab);
        }
        setTally(instances.isEmpty() ? "" : instances.size() + (instances.size() == 1 ? " server" : " servers"));
    }

    private void draw() {
        emptyBox.getChildren().clear();
        boolean nothing = searched && instances.isEmpty();
        boolean locked = instance != null && service != null && service.needsRoot(instance);
        boolean failed = instance != null && problem != null && overview == null;
        Parts.show(emptyBox, nothing || locked || failed || dockerHidden);
        Parts.show(tiles, !nothing && !locked && !failed);
        Parts.show(stats, !nothing && !locked && !failed);
        if (nothing) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.BOX, KuboCard.CYAN, "no database found",
                    "kubo looked for postgresql and mysql or mariadb running on the host and in docker containers.",
                    KuboCard.small("add one", hands::software)));
        } else if (locked) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.LOCK, KuboCard.AMBER, "reading "
                            + instance.engine().word() + " needs root",
                    instance.docker() ? "docker answers to root only on this server. turn root on with the button "
                            + "at the top right." : "kubo asks it as its own administrator, which takes root. turn "
                            + "root on with the button at the top right: no database password is ever asked for."));
        } else if (failed) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, instance.label()
                    + " did not answer", Parts.lower(problem)));
        }
        if (dockerHidden && !locked) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.LOCK, KuboCard.GREY, "containers not searched",
                    "docker answers to root only here: with root on, kubo looks inside docker too."));
        }
        drawStats();
        drawDatabases();
        drawTables();
        drawSessions();
        drawSlow();
        if (overview != null && instance != null) {
            setWho(instance.label() + "  ·  " + instance.engine().word() + " " + overview.version());
            setFacts(overview.uptimeSeconds() < 0 ? "" : "up " + Parts.duration(overview.uptimeSeconds()),
                    instance.engine().word() + " " + overview.version());
            if (problem == null) {
                notice(overview.databases().size() + " databases  ·  " + overview.sessions().size()
                        + " connections", false);
            }
        }
    }

    private void drawStats() {
        if (overview == null) {
            for (Stat stat : new Stat[]{databasesStat, diskStat, connectionsStat, activeStat, stuckStat}) {
                stat.set("—", true);
            }
            return;
        }
        databasesStat.set(overview.databases().stream().filter(one -> !one.system()).count());
        diskStat.set(Parts.bytes(overview.bytes()), false);
        int used = overview.sessions().size();
        connectionsStat.set(used + (overview.maxConnections() > 0 ? " / " + overview.maxConnections() : ""),
                false);
        connectionsStat.setWords(overview.maxConnections() > 0 && used > overview.maxConnections() * 0.8
                ? "connections · nearly full" : "connections");
        activeStat.set(overview.sessions().stream().filter(Db.Session::active).count());
        stuckStat.set(overview.sessions().stream().filter(Db.Session::stuck).count());
        connectionsStat.setLit(only == Only.ALL);
        activeStat.setLit(only == Only.ACTIVE);
        stuckStat.setLit(only == Only.STUCK);
    }

    private void only(Only which) {
        only = only == which && which != Only.ALL ? Only.ALL : which;
        drawStats();
        drawSessions();
    }

    private void drawDatabases() {
        databasesBox.getChildren().clear();
        if (overview == null) {
            if (instance != null) {
                databasesBox.getChildren().add(com.kubo.ui.Pulse.waiting("reading " + instance.label()));
            }
            return;
        }
        List<Db.Database> shown = overview.databases().stream()
                .filter(one -> showSystem.isSelected() || !one.system()).toList();
        long most = Math.max(1, shown.stream().mapToLong(Db.Database::bytes).max().orElse(1));
        databasesTile.setTag(String.valueOf(shown.size()));
        for (Db.Database one : shown) {
            Color colour = one.system() ? KuboCard.GREY : KuboCard.CYAN;
            Label name = new Label(one.name());
            name.getStyleClass().add("kaddress");
            name.setMinWidth(0);
            Label meta = Parts.quiet((one.tables() >= 0 ? one.tables() + " tables  ·  " : "")
                    + (one.connections() == 1 ? "1 connection" : one.connections() + " connections")
                    + (one.system() ? "  ·  kept by " + instance.engine().word() : ""));
            VBox words = new VBox(1, name, meta);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            Label size = Parts.quiet(Parts.bytes(one.bytes()));
            size.setMinWidth(70);
            size.setAlignment(Pos.CENTER_RIGHT);
            HBox row = row(Glyph.of(Glyph.Kind.BOX, 15, KuboCard.terminal(colour)), words,
                    Parts.bar(one.bytes() / (double) most, colour, 110), size);
            if (one.name().equals(database)) {
                row.setStyle("-fx-background-color: rgba(53, 232, 255, 0.07);");
            }
            row.setOnMouseClicked(event -> {
                database = one.name();
                drawDatabases();
                readTables();
            });
            databasesBox.getChildren().add(row);
        }
        if (shown.isEmpty()) {
            databasesBox.getChildren().add(Parts.muted("only the server's own databases are here"));
        }
    }

    private void drawTables() {
        tablesBox.getChildren().clear();
        tablesTile.setTitle(database == null ? "tables" : "tables  ·  " + database);
        if (database == null) {
            tablesTile.setTag("");
            tablesBox.getChildren().add(Parts.muted("pick a database to see what takes its room"));
            return;
        }
        if (tablesLoading) {
            tablesBox.getChildren().add(Parts.muted("weighing the tables…"));
            return;
        }
        if (tablesProblem != null) {
            tablesBox.getChildren().add(Parts.muted(Parts.lower(tablesProblem)));
            return;
        }
        if (tables == null || tables.isEmpty()) {
            tablesTile.setTag("");
            tablesBox.getChildren().add(Parts.headline(Glyph.Kind.CHECK, KuboCard.GREY, "no table in this database"));
            return;
        }
        tablesTile.setTag(tables.size() >= 40 ? "the 40 largest" : String.valueOf(tables.size()));
        long most = Math.max(1, tables.stream().mapToLong(Db.Table::bytes).max().orElse(1));
        for (Db.Table table : tables) {
            Label name = new Label(table.name());
            name.getStyleClass().add("fetch-value");
            name.setMinWidth(0);
            Label meta = Parts.quiet(table.schema() + (table.rows() >= 0 ? "  ·  about " + rows(table.rows())
                    : ""));
            VBox words = new VBox(1, name, meta);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            Label size = Parts.quiet(Parts.bytes(table.bytes()));
            size.setMinWidth(70);
            size.setAlignment(Pos.CENTER_RIGHT);
            tablesBox.getChildren().add(row(Glyph.of(Glyph.Kind.LOG, 14, KuboCard.terminal(KuboCard.VIOLET)), words,
                    Parts.bar(table.bytes() / (double) most, KuboCard.VIOLET, 110), size));
        }
    }

    private void drawSessions() {
        sessionsBox.getChildren().clear();
        if (overview == null) {
            sessionsTile.setTag("");
            return;
        }
        List<Db.Session> shown = new ArrayList<>(overview.sessions().stream()
                .filter(session -> only == Only.ALL || only == Only.ACTIVE && session.active()
                        || only == Only.STUCK && session.stuck()).toList());
        shown.sort(Comparator.comparing((Db.Session session) -> !session.stuck())
                .thenComparing(session -> !session.active()).thenComparing(Db.Session::seconds,
                        Comparator.reverseOrder()));
        sessionsTile.setTag(String.valueOf(shown.size()));
        if (shown.isEmpty()) {
            sessionsBox.getChildren().add(Parts.headline(Glyph.Kind.CHECK, KuboCard.GREEN, only == Only.ALL
                    ? "nobody is connected" : "none right now"));
            return;
        }
        for (Db.Session session : shown) {
            Color colour = session.stuck() ? KuboCard.AMBER : session.active() ? KuboCard.CYAN : KuboCard.GREY;
            Label who = new Label((session.user().isEmpty() ? "?" : session.user()) + "  →  "
                    + (session.database().isEmpty() ? "no database" : session.database()));
            who.getStyleClass().add("fetch-value");
            who.setMinWidth(0);
            Label query = Parts.quiet(session.query().isEmpty() ? "from " + session.client()
                    : session.query());
            query.setStyle("-fx-font-size: 10.5px;" + (session.active() ? " -fx-text-fill: #9a9caf;" : ""));
            if (!session.query().isEmpty()) {
                String said = session.query() + "\n\nfrom " + session.client();
                com.kubo.ui.Tips.later(query, () -> {
                    Tooltip tip = new Tooltip(said);
                    tip.setWrapText(true);
                    tip.setMaxWidth(560);
                    return tip;
                });
            }
            VBox words = new VBox(1, who, query);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            Label state = KuboCard.pill(state(session), colour);
            Label time = Parts.quiet(Parts.duration(session.seconds()));
            time.setMinWidth(64);
            time.setAlignment(Pos.CENTER_RIGHT);
            Button end = KuboCard.smallQuiet("end", () -> endSession(session));
            HBox row = row(dot(colour), words, state, time, end);
            row.setCursor(Cursor.DEFAULT);
            sessionsBox.getChildren().add(row);
        }
    }

    private void drawSlow() {
        slowBox.getChildren().clear();
        if (overview == null) {
            slowTile.setTag("");
            return;
        }
        if (!overview.slowAvailable()) {
            slowTile.setTag("off");
            boolean postgres = instance.engine() == Db.Engine.POSTGRES;
            slowBox.getChildren().add(Parts.headline(Glyph.Kind.EYE, KuboCard.GREY, "the server keeps no statistics "
                    + "on its queries"));
            slowBox.getChildren().add(KuboCard.line(postgres
                    ? "turn pg_stat_statements on: add it to shared_preload_libraries in postgresql.conf, restart "
                    + "postgres, then run create extension pg_stat_statements in the postgres database."
                    : "turn performance_schema on in the server's settings and restart it."));
            slowBox.getChildren().add(slowRunning());
            return;
        }
        slowTile.setTag(overview.slow().isEmpty() ? "" : "by total time");
        if (overview.slow().isEmpty()) {
            slowBox.getChildren().add(Parts.headline(Glyph.Kind.CHECK, KuboCard.GREEN, "nothing measured yet"));
            return;
        }
        long most = Math.max(1, overview.slow().stream().mapToLong(Db.Slow::totalMs).max().orElse(1));
        for (Db.Slow slow : overview.slow()) {
            Label query = new Label(slow.query());
            query.getStyleClass().add("mono");
            query.setMinWidth(0);
            com.kubo.ui.Tips.later(query, () -> {
                Tooltip tip = new Tooltip(slow.query());
                tip.setWrapText(true);
                tip.setMaxWidth(620);
                return tip;
            });
            Label meta = Parts.quiet(String.format(Locale.ROOT, "%,d runs  ·  %.1f ms each  ·  %s in all",
                    slow.calls(), slow.meanMs(), millis(slow.totalMs())));
            VBox words = new VBox(1, query, meta);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            Color colour = slow.meanMs() > 500 ? KuboCard.RED : slow.meanMs() > 50 ? KuboCard.AMBER : KuboCard.GREEN;
            slowBox.getChildren().add(row(dot(colour), words, Parts.bar(slow.totalMs() / (double) most, colour, 90)));
        }
    }

    /** Without statistics, the connections running longest are the next best thing. */
    private Node slowRunning() {
        VBox box = new VBox(2);
        List<Db.Session> running = overview.sessions().stream().filter(Db.Session::active)
                .filter(session -> session.seconds() >= 1).sorted(Comparator.comparing(Db.Session::seconds)
                        .reversed()).limit(5).toList();
        if (running.isEmpty()) {
            return box;
        }
        box.getChildren().add(Parts.rule());
        box.getChildren().add(Parts.quiet("running the longest right now"));
        for (Db.Session session : running) {
            Label query = new Label(session.query());
            query.getStyleClass().add("mono");
            query.setMinWidth(0);
            HBox.setHgrow(query, Priority.ALWAYS);
            box.getChildren().add(row(dot(KuboCard.AMBER), query, Parts.quiet(Parts.duration(session.seconds()))));
        }
        return box;
    }

    // Pieces

    private static VBox column(VBox rows, Node top) {
        rows.setMinWidth(0);
        VBox box = new VBox(10);
        if (top != null) {
            HBox line = new HBox(top);
            line.setAlignment(Pos.CENTER_RIGHT);
            box.getChildren().add(line);
        }
        javafx.scene.control.ScrollPane scroll = Parts.scroll(rows);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        box.getChildren().add(scroll);
        return box;
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(12, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        row.setCursor(Cursor.HAND);
        return row;
    }

    private static Node dot(Color colour) {
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(4, colour);
        HBox box = new HBox(dot);
        box.setAlignment(Pos.CENTER);
        box.setMinWidth(14);
        return box;
    }

    private static String state(Db.Session session) {
        String value = session.state().toLowerCase(Locale.ROOT);
        if (session.stuck()) {
            return "idle in transaction";
        }
        if (session.active()) {
            return "running";
        }
        return value.isEmpty() ? "?" : value.equals("sleep") ? "idle" : value;
    }

    private static String rows(long count) {
        if (count >= 1_000_000) {
            return String.format(Locale.ROOT, "%.1f M rows", count / 1_000_000.0);
        }
        if (count >= 10_000) {
            return count / 1000 + " k rows";
        }
        return count + (count == 1 ? " row" : " rows");
    }

    private static String millis(long ms) {
        return ms >= 60_000 ? Parts.duration(ms / 1000) : ms >= 1000 ? String.format(Locale.ROOT, "%.1f s",
                ms / 1000.0) : ms + " ms";
    }

    private KuboCard help() {
        KuboCard card = new KuboCard(Glyph.Kind.BOX, KuboCard.CYAN, "reading the databases",
                "what kubo asks, and how", this::hideOverlay);
        card.setPrefWidth(600);
        card.section("how kubo gets in", null, KuboCard.line("on the host, postgres is asked as its own postgres "
                + "account and mysql as root over its socket: both need root on, and no database password is ever "
                + "asked for. in a container, kubo uses the container's own settings, and the password never leaves "
                + "it."));
        card.section("what it reads", "every question is a fixed script, sent on standard input: it is not in the "
                + "log.", KuboCard.line("the size of each database and its 40 largest tables, every connection "
                + "and what it runs, and the queries the server spent the most time on. it changes nothing, except "
                + "ending a connection when you ask."));
        card.section("the colours", null, KuboCard.line("cyan runs a query now, amber holds a transaction open "
                + "while doing nothing, grey waits for its program."));
        card.primary("close", this::hideOverlay);
        return card;
    }

    // Previews

    /** Only for the previews: a server read, one database open. */
    public void showForPreview(List<Db.Instance> found, Db.Instance picked, Db.Overview read, String open,
                        List<Db.Table> sizes) {
        searched = true;
        instances = found;
        instance = picked;
        overview = read;
        database = open;
        tables = sizes;
        drawTabs();
        draw();
    }

    /** Only for the previews: nothing found, or root needed. */
    public void showEmptyForPreview() {
        searched = true;
        instances = List.of();
        drawTabs();
        draw();
    }
}
