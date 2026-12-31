package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.bridge.Bridge;
import com.kubo.bridge.BridgeMaker;
import com.kubo.bridge.BridgeRead;
import com.kubo.bridge.BridgeService;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.Road;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.files.FileBrowser;
import com.kubo.files.ShellQuote;
import com.kubo.hardware.HardwareWords;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.links.Links;
import com.kubo.links.Peer;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.PathKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.monitor.Waiting;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.trust.Door;
import com.kubo.trust.Held;
import com.kubo.trust.PcKeys;
import com.kubo.trust.ServerTrust;
import com.kubo.trust.TrustGraph;
import com.kubo.trust.TrustService;
import com.kubo.ui.CommandLines;
import com.kubo.ui.FactTable;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.ItsScreen;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import com.kubo.ui.Tips;
import com.kubo.ui.connection.Reaching;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Every server at once: the ones of the session and the ones saved on this computer, how each is doing, and what runs
 * between them. A saved server is looked at or opened from here, beside the others; what needs a look is said on its
 * line. The servers this one is linked with too: the ones it goes to, with what each link may do over there, and the
 * accounts other servers come in with. A link is made, opened, tried, changed and removed from here.
 *
 * <p>Read as the account, other accounts' links and the rights of the accounts coming in are closed: they need root
 * and are said to, never said to be absent.
 */
public final class ServersScope extends ScreenFrame {

    public static final String ATTENTION = "SERVERS";
    /** How many of the same are written one under another before the rest is counted. */
    private static final int FIRST = 12;
    /** The interfaces Docker makes: its own, then one for each network. */
    private static final java.util.regex.Pattern DOCKER = java.util.regex.Pattern.compile("docker0|br-[0-9a-f]{12}");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .withZone(ZoneId.systemDefault());

    private final Server server;
    private final CommandService commands;
    private final RemoteRunner runner;
    private final LinkService links;
    private final SessionStore store;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-servers");
        thread.setDaemon(true);
        return thread;
    });

    private final FleetMap map = new FleetMap(this::pick);
    /** What reads every server, the saved ones looked at included. */
    private final Lookout lookout;
    private final Lookout.Watcher watcher = new Lookout.Watcher() {
        @Override
        public void changed() {
            if (!closed) {
                draw();
                bridgesStale();
            }
        }

        @Override
        public boolean inSight() {
            return !preview && !trustShown && getScene() != null && getScene().getWindow() != null
                    && getScene().getWindow().isShowing();
        }
    };
    /** What each server is called on the map: the same whatever joins or leaves. */
    private final Map<Server, String> ids = new java.util.IdentityHashMap<>();
    /** Cards that a server looked at from here asks for. */
    private final Reaching.Place questions = new Reaching.Place() {
        @Override
        public void show(Region card) {
            showOverlay(card);
        }

        @Override
        public void hide() {
            hideOverlay();
        }
    };
    /** What this screen sent to every server, newest first. */
    private final VBox trail = new VBox(6);
    private final List<Runnable> trailStops = new ArrayList<>();
    /** The session as last drawn. */
    private Network network;
    /** What each open server said of itself, as root where root is on, as last read. */
    private final Map<Server, BridgeRead> bridgeReads = new LinkedHashMap<>();
    /** The servers whose bridges could not be read, with why. */
    private final Map<Server, String> bridgeTroubles = new LinkedHashMap<>();
    /** What "try" said of each bridge, by its interface, until the bridges are read again. */
    private final Map<String, List<String[]>> bridgeTried = new HashMap<>();
    /** Only for the previews: servers shown as if root were in force there. */
    private final java.util.Set<Server> rootForPreview = new java.util.HashSet<>();
    private boolean bridgesRead;
    private boolean bridgesReading;
    private boolean bridgeTrying;
    private BridgeCard bridgeCard;
    private final javafx.beans.InvalidationListener rootMoved = observable -> bridgesStale();
    private final VBox detail = new VBox(10);
    private final VBox closedBox = new VBox(10);
    /** What "try" said of each link, by name, until the links are read again. */
    private final Map<String, Boolean> tried = new HashMap<>();
    private final javafx.beans.value.ChangeListener<Links> linksChanged = (observable, before, now) -> draw();
    private final javafx.beans.InvalidationListener stateChanged = observable -> {
        draw();
        trustStale();
        bridgesStale();
    };
    private final ListChangeListener<Server> serversChanged = change -> {
        watchStates();
        draw();
        trustStale();
        bridgesStale();
    };
    private final java.util.List<Server> watched = new java.util.ArrayList<>();

    // Who enters where
    private final Button linksTab = action(t("servers"), () -> showTrust(false));
    private final Button trustTab = action(t("who enters where"), () -> showTrust(true));
    private final Stat waysStat = new Stat(t("ways in"), KuboCard.CYAN, () -> { });
    private final Stat rootStat = new Stat(t("to root"), KuboCard.RED, () -> { });
    private final Stat strangerStat = new Stat(t("keys from nobody known"), KuboCard.AMBER, () -> { });
    private final TrustMap trustMap = new TrustMap(this::pickTrust, this::openPlace);
    private final VBox trustBox = new VBox(10);
    private final VBox trustDetail = new VBox(10);
    private final VBox trustNotes = new VBox(10);
    /** The server behind each place of the map, by the place's id. */
    private final Map<String, Server> placeServers = new LinkedHashMap<>();
    private VBox linksPage;
    private VBox trustPage;
    private boolean trustShown;
    private boolean trustReading;
    private TrustGraph graph;
    private TrustMap.Item trustPicked;

    private ServersMap.Item picked;
    private LinkCard card;
    private boolean preview;
    /** There while a saved server is not looked at. */
    private final Button lookAll;
    /** A link just made, to open once the links are read again and its server is known. */
    private String openOnceKnown;
    private boolean trying;
    private boolean closed;
    private javafx.animation.Timeline poll;

    public ServersScope(Server server, CommandService commands, RemoteRunner runner, SessionStore store) {
        super(t("servers"));
        this.server = server;
        this.commands = commands;
        this.runner = runner;
        this.store = store;
        this.lookout = Lookout.join(store, watcher);
        ServerConnection connection = server.connection();
        this.links = new LinkService(runner, connection);
        setWho(connection == null ? "" : connection.target().toString());
        lookAll = action(t("look at them all"), lookout::lookAtAll);
        addActions(linksTab, trustTab, separator(), lookAll, action(t("try them"), this::tryAll),
                action(t("re-read"), this::reread));
        if (server.computer()) {
            // It is the one in the middle: what it reaches is told, and is opened from its own page.
            picked = new ServersMap.Machine(Network.PC);
        } else {
            addActions(action(t("link a server"), this::link), action(t("new bridge"), () -> newBridge(server, null)));
        }
        light(linksTab, linksTab, trustTab);

        javafx.scene.layout.StackPane mapStack = new javafx.scene.layout.StackPane(map);
        mapStack.setMinSize(0, 0);
        Tile mapTile = new Tile(t("servers"), mapStack).accent("tile-cyan");
        mapTile.setMinWidth(480);
        HBox.setHgrow(mapTile, Priority.ALWAYS);
        ScrollPane detailScroll = new ScrollPane(detail);
        detailScroll.setFitToWidth(true);
        detailScroll.getStyleClass().add("track-scroll");
        detailScroll.setMinHeight(0);
        Tile detailTile = new Tile(t("picked"), detailScroll).accent("tile-violet");
        VBox.setVgrow(detailTile, Priority.ALWAYS);
        ScrollPane trailScroll = new ScrollPane(trail);
        trailScroll.setFitToWidth(true);
        trailScroll.getStyleClass().add("track-scroll");
        trailScroll.setMinHeight(0);
        trail.setPadding(new Insets(2, 6, 4, 2));
        Tile trailTile = new Tile(t("journal"), trailScroll).accent("tile-green");
        trailTile.setMinHeight(120);
        trailTile.setPrefHeight(176);
        trailTile.setMaxHeight(210);
        VBox right = new VBox(18, detailTile, trailTile);
        HBox board = new HBox(18, mapTile, right);
        // The drawing needs the width more than what is picked does.
        right.setMinWidth(320);
        right.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() ->
                Math.max(320, Math.min(400, board.getWidth() * 0.275)), board.widthProperty()));
        right.setMaxWidth(Region.USE_PREF_SIZE);
        VBox.setVgrow(board, Priority.ALWAYS);
        board.setMinHeight(0);
        closedBox.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, closedBox, board);
        page.getStyleClass().addAll("home-body", "tiles");
        linksPage = page;
        trustPage = trustPage();
        setBody(page);

        server.linksProperty().addListener(linksChanged);
        Servers.all().addListener(serversChanged);
        Servers.saved().addListener(serversChanged);
        com.kubo.privilege.RootSession.changes().addListener(rootMoved);
        watchStates();
        draw();
    }

    // Life

    /** Reads the links as the screen opens, even when the main window read them already: they may have moved. */
    public void start() {
        read();
        readBridges();
        lookout.read();
        // What is connected now moves: the servers are read again while the map is in sight, one reading at a time.
        javafx.animation.Timeline again = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.seconds(30), event -> {
                    if (!trustShown && getScene() != null && getScene().getWindow() != null
                            && getScene().getWindow().isShowing() && !busy()) {
                        readBridges(true);
                    }
                }));
        again.setCycleCount(javafx.animation.Animation.INDEFINITE);
        again.play();
        poll = again;
    }

    /** Root came on or went off: other accounts' links and the accounts coming in are read again. */
    public void rootChanged() {
        read();
        readBridges();
        if (graph != null || trustShown) {
            readTrust();
        }
    }

    private void reread() {
        if (trustShown) {
            readTrust();
        } else {
            read();
            readBridges();
            lookout.read();
        }
    }

    /**
     * Reads the links again with the screen's pulse running, and the journal over it on the first reading; what
     * stopped the reading is said rather than left as an empty map.
     */
    private void read() {
        begin(t("reading the links"));
        server.readLinks(problem -> {
            if (closed) {
                return;
            }
            if (problem != null) {
                unread(com.kubo.ui.Parts.lower(problem));
                com.kubo.ui.Missed.in(this, this::read);
            } else {
                answered();
            }
            end();
        });
    }

    public void shutdown() {
        closed = true;
        if (poll != null) {
            poll.stop();
        }
        if (card != null) {
            card.dispose();
        }
        if (bridgeCard != null) {
            bridgeCard.dispose();
        }
        com.kubo.privilege.RootSession.changes().removeListener(rootMoved);
        server.linksProperty().removeListener(linksChanged);
        Servers.all().removeListener(serversChanged);
        Servers.saved().removeListener(serversChanged);
        lookout.leave(watcher);
        for (Server one : watched) {
            one.stateProperty().removeListener(stateChanged);
        }
        trailStops.forEach(Runnable::run);
        trailStops.clear();
        dispose();
        worker.shutdownNow();
    }

    private void watchStates() {
        for (Server one : watched) {
            one.stateProperty().removeListener(stateChanged);
        }
        watched.clear();
        trailStops.forEach(Runnable::run);
        trailStops.clear();
        // Every server: the links of this one, and the places of who enters where.
        java.util.Set<CommandService> heard = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Server one : Servers.others()) {
            one.stateProperty().addListener(stateChanged);
            watched.add(one);
            CommandService journal = one == server ? commands : one.commands();
            if (journal != null && heard.add(journal)) {
                trailStops.add(journal.addLoggedListener(logged -> {
                    if (logged.origin() == CommandService.Origin.LINKS) {
                        Platform.runLater(() -> told(one, logged.entry()));
                    }
                }));
            }
        }
    }

    /** A command this screen sent, at the top of the commands tile: when, where, how it ended, what it was. */
    private void told(Server one, CommandEntry entry) {
        if (closed) {
            return;
        }
        Label time = new Label(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
                .withZone(ZoneId.systemDefault()).format(entry.executedAt()));
        time.getStyleClass().add("journal-time");
        time.setMinWidth(Region.USE_PREF_SIZE);
        Label verdict = new Label(entry.success() ? "[  OK  ]" : "[FAILED]");
        verdict.getStyleClass().add(entry.success() ? "journal-ok" : "journal-error");
        verdict.setMinWidth(Region.USE_PREF_SIZE);
        Label where = new Label(one.name() + (entry.asRoot() ? " #" : " $"));
        where.getStyleClass().add("journal-who");
        where.setMinWidth(Region.USE_PREF_SIZE);
        Label command = new Label(readable(entry.command()));
        command.getStyleClass().add("journal-command");
        command.setMinWidth(0);
        Tips.later(command, entry.command());
        HBox.setHgrow(command, Priority.ALWAYS);
        Label took = new Label(entry.duration() == null ? "" : entry.duration().toMillis() + " ms");
        took.getStyleClass().add("journal-times");
        took.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, time, verdict, where, command, took);
        row.setAlignment(Pos.CENTER_LEFT);
        trail.getChildren().add(0, row);
        if (trail.getChildren().size() > 150) {
            trail.getChildren().remove(150, trail.getChildren().size());
        }
    }

    /** A script Kubo sends is told by its name, "kubo bridge read", not by the shell that reads it. */
    static String readable(String command) {
        String shell = "sh -s  # ";
        if (command == null || !command.startsWith(shell)) {
            return command == null ? "" : command;
        }
        return command.substring(shell.length()).replace(": ", " ").strip();
    }

    // Drawing

    private void draw() {
        Links read = server.links();
        if (read != null && openOnceKnown != null) {
            Server made = serverOf(read.out(openOnceKnown));
            if (made != null) {
                openOnceKnown = null;
                show(made);
            }
        }
        network = Network.of(server, everyone(), one -> ids.computeIfAbsent(one, key -> "s" + ids.size()), bridgeReads,
                this::state, this::elevated);
        if (picked != null) {
            picked = refind(picked);
        }
        drawClosed(server.computer() ? null : read);
        drawMap();
        drawDetail();
        Parts.show(lookAll, !trustShown && Servers.saved().stream().anyMatch(one -> !lookout.watched(one)
                && !lookout.reaching(one) && !lookout.waking(one)));
        if (!trustShown) {
            if (read != null) {
                setFacts(read.root() ? com.kubo.i18n.Words.context("state", "read as root")
                        : t("read as {0}", read.me()));
            }
            long servers = everyone().size();
            long troubled = everyone().stream().filter(one -> lookout.vitals(one) != null
                    && !lookout.vitals(one).concerns().isEmpty()).count();
            setTally((troubled == 0 ? "" : t("{0} to look at", troubled) + "  ·  ")
                    + (servers == 1 ? t("1 server") : t("{0} servers", servers)));
        }
    }

    /** The servers of the session, then the ones saved on this computer that are not part of it. */
    private static List<Server> everyone() {
        List<Server> all = new ArrayList<>(Servers.others());
        all.addAll(Servers.saved());
        return all;
    }

    /** The same thing in what was just read, or null when it is gone. */
    private ServersMap.Item refind(ServersMap.Item was) {
        if (was instanceof ServersMap.Out out) {
            for (Server one : Servers.others()) {
                Links read = one.links();
                if (read == null) {
                    continue;
                }
                for (Link link : read.out()) {
                    if (link.name().equals(out.link().name()) && link.dir().equals(out.link().dir())
                            && network.owners.get(link) == network.owners.get(out.link())) {
                        return new ServersMap.Out(link);
                    }
                }
            }
            Server reached = serverOf(out.link());
            return reached != null && reached.link() != null ? new ServersMap.Out(reached.link()) : null;
        }
        if (was instanceof ServersMap.In in) {
            Server owner = network.owners.get(in.peer());
            Links read = owner == null ? server.links() : owner.links();
            return read == null ? null : read.in().stream().filter(peer -> peer.account()
                    .equals(in.peer().account())).findFirst().map(ServersMap.In::new).orElse(null);
        }
        if (was instanceof ServersMap.Machine machine) {
            return machine.id().equals(Network.PC) || network.servers.containsKey(machine.id()) ? was : null;
        }
        if (was instanceof ServersMap.Bridged bridged) {
            return network.bridge(bridged) == null ? null : was;
        }
        if (was instanceof ServersMap.Port port) {
            Server one = network.servers.get(port.id());
            BridgeRead read = one == null ? null : bridgeReads.get(one);
            Serving serving = one == null ? null : lookout.serving(one);
            return read != null && read.tcp().stream().anyMatch(listening -> listening.port() == port.port())
                    || serving != null && serving.on(port.port()) != null ? was : null;
        }
        if (was instanceof ServersMap.Works works) {
            return programs(works).isEmpty() ? null : was;
        }
        if (was instanceof ServersMap.Group group) {
            return network.servers.keySet().containsAll(group.ids()) ? was : null;
        }
        if (was instanceof ServersMap.Calls calls) {
            return calls(calls).isEmpty() ? null : was;
        }
        if (was instanceof ServersMap.Traffic traffic) {
            return network.flow(traffic) == null ? null : was;
        }
        return null;
    }

    /**
     * What could not be read: other accounts' links, the rights of the accounts coming in, the bridges of the
     * servers open without root. Unknown, not empty.
     */
    private void drawClosed(Links read) {
        if (com.kubo.ui.Steady.waits(() -> drawClosed(server.links()), closedBox)) {
            return;
        }
        closedBox.getChildren().clear();
        List<String> said = new ArrayList<>();
        if (read != null && !read.root() && !read.closed().isEmpty()) {
            said.add(t("links of {0}", String.join(", ", read.closed().stream()
                    .map(path -> path.replaceFirst("^/home/", "").replaceFirst("/.*$", "")).distinct().toList())));
        }
        if (read != null && !read.root() && read.in().stream().anyMatch(Peer::closed)) {
            said.add(t("rights of the accounts coming in"));
        }
        List<String> noRoot = Servers.others().stream().filter(one -> one.open() && one.connection() != null
                && !elevated(one)).map(Server::name).toList();
        if (!noRoot.isEmpty()) {
            said.add(t("bridges of {0}", String.join(", ", noRoot)));
        }
        if (said.isEmpty()) {
            Parts.show(closedBox, false);
            return;
        }
        Label words = KuboCard.line(String.join("  ·  ", said));
        HBox row = new HBox(12, Glyph.of(Glyph.Kind.LOCK, 13, KuboCard.terminal(KuboCard.AMBER)),
                KuboCard.pill(t("needs root"), KuboCard.AMBER), words);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(words, Priority.ALWAYS);
        if (!runner.elevated()) {
            row.getChildren().add(askRoot());
        }
        closedBox.getChildren().add(row);
        for (Map.Entry<Server, String> trouble : bridgeTroubles.entrySet()) {
            Label why = KuboCard.line(trouble.getKey().name() + "  ·  " + Parts.lower(trouble.getValue()));
            Worn.style(why, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
            closedBox.getChildren().add(why);
        }
        Parts.show(closedBox, true);
    }

    private void drawMap() {
        List<Server> session = new ArrayList<>();
        List<Server> waiting = new ArrayList<>(Servers.saved());
        for (Server one : Servers.others()) {
            // A saved server keeps its place among the others until it is open.
            if (one.via() == null && one.saved() != null && !live(one)) {
                waiting.add(one);
            } else {
                session.add(one);
            }
        }
        waiting.sort(java.util.Comparator.comparingLong((Server one) -> one.saved().lastUsedMillis()).reversed());
        session.addAll(waiting);
        map.show(network, session.stream().map(this::unit).toList(), picked);
    }

    /** One server on the drawing: the way to it, how it is doing and what answers on it, or why nothing is known. */
    private FleetMap.Unit unit(Server one) {
        Cabinet.Stage stage = stage(one);
        boolean open = stage == Cabinet.Stage.OPEN;
        String silent = open ? lookout.silent(one) : null;
        Vitals vitals = open && silent == null ? lookout.vitals(one) : null;
        Reaching.Failure failure = lookout.failure(one);
        String said = "";
        Color colour = KuboCard.GREY;
        List<Cabinet.Verb> verbs = new ArrayList<>();
        if (silent != null) {
            said = silent;
            colour = MapSigns.ALERT;
            verbs.add(new Cabinet.Verb(t("re-read"), KuboCard.LIGHT, lookout::read));
        } else if (stage == Cabinet.Stage.WAKING) {
            said = t("waking up");
            colour = Heart.ICE;
        } else if (stage == Cabinet.Stage.COMING) {
            said = t("connecting");
            colour = MapSigns.AMBER;
        } else if (!open) {
            if (asleep(one)) {
                verbs.add(new Cabinet.Verb(t("wake it up"), Heart.ICE, () -> lookout.wake(one, questions)));
            }
            if (one.state() == Server.State.FAILED) {
                said = one.problem().isBlank() ? t("unreachable") : Parts.lower(one.problem());
                colour = one.met() == Server.Met.QUESTION ? MapSigns.AMBER : MapSigns.ALERT;
                verbs.add(new Cabinet.Verb(t("try again"), KuboCard.LIGHT, () -> show(one)));
            } else {
                Boolean reaches = reaches(one);
                if (failure != null) {
                    said = failure.words();
                    colour = failure.calm() ? MapSigns.AMBER : MapSigns.ALERT;
                    verbs.add(new Cabinet.Verb(answer(failure.why()), colour, () -> lookout.look(one, questions)));
                } else if (one.saved() != null) {
                    verbs.add(new Cabinet.Verb(t("look at it"), Heart.ICE, () -> lookout.look(one, questions)));
                } else if (reaches != null) {
                    said = ServersMap.word(state(one));
                    colour = ServersMap.colour(state(one));
                }
                verbs.add(new Cabinet.Verb(t("open"), KuboCard.LIGHT, () -> show(one)));
            }
        }
        String address = Network.addressOf(one);
        return new FleetMap.Unit(network.node(network.idOf(one)), one.via() == null, lookout.road(one), stage,
                Network.accountOf(one), address.equalsIgnoreCase(one.name()) ? "" : address, Network.jumpOf(one),
                live(one) && elevated(one), lookout.answers(one), vitals, lookout.history(one), lookout.serving(one),
                said, colour, verbs, vitals == null ? List.of() : notices(one, vitals), () -> show(one));
    }

    /** How far the way to a server goes. */
    private Cabinet.Stage stage(Server one) {
        if (live(one) || lookout.watched(one)) {
            return Cabinet.Stage.OPEN;
        }
        if (lookout.waking(one)) {
            return Cabinet.Stage.WAKING;
        }
        if (one.state() == Server.State.OPENING || lookout.reaching(one)) {
            return Cabinet.Stage.COMING;
        }
        return switch (met(one)) {
            case NOTHING -> Boolean.TRUE.equals(reaches(one)) ? Cabinet.Stage.REACHES : Cabinet.Stage.REST;
            case SILENCE -> Cabinet.Stage.SILENT;
            case REFUSAL -> Cabinet.Stage.REFUSED;
            case QUESTION -> Cabinet.Stage.ASKS;
        };
    }

    /** What the last try met there. */
    private Server.Met met(Server one) {
        if (one.state() == Server.State.FAILED) {
            return one.met();
        }
        Reaching.Failure failure = lookout.failure(one);
        return failure != null ? failure.met() : Boolean.FALSE.equals(reaches(one)) ? Server.Met.SILENCE
                : Server.Met.NOTHING;
    }

    /** What "try" said of the link that leads to a server not open, or null. */
    private Boolean reaches(Server one) {
        return one.via() == server && one.link() != null ? tried.get(one.link().name()) : null;
    }

    /** Nothing answers there, and it can be woken from here. One that refuses the connection is awake. */
    private boolean asleep(Server one) {
        return met(one) == Server.Met.SILENCE && !lookout.waking(one) && lookout.wakes(one);
    }

    /** The verb that answers what a server asks for before it opens. */
    private static String answer(Reaching.Why why) {
        return switch (why) {
            case PASSWORD, REFUSED -> t("type it");
            case PASSPHRASE, KEY -> com.kubo.i18n.Words.context("key", "unlock it");
            case UNKNOWN_HOST, HOST_CHANGED -> t("see its key");
            default -> t("try again");
        };
    }

    /** What needs a look on a server, each leading to the screen where it is dealt with. */
    private List<Cabinet.Notice> notices(Server one, Vitals vitals) {
        List<Cabinet.Notice> all = new ArrayList<>();
        for (Vitals.Concern concern : vitals.concerns()) {
            String words = switch (concern.trouble()) {
                case SERVICES -> vitals.failed().size() == 1
                        ? t("{0} failed", vitals.failed().get(0).replaceFirst("\\.service$", ""))
                        : com.kubo.i18n.Words.context("servers", "{0} services failed").replace("{0}",
                        String.valueOf(vitals.failed().size()));
                case DISK -> t("{0} is {1} % full", vitals.disk().mountPoint(), Math.round(vitals.diskUsed() * 100));
                case MEMORY -> t("memory {0} % used", Math.round(vitals.memoryUsed() * 100));
                case LOAD -> t("load {0} for {1} cores", String.format(java.util.Locale.ROOT, "%.1f", vitals.load()),
                        vitals.cores());
                case REBOOT -> com.kubo.i18n.Words.context("servers", "reboot needed");
                case ARRAY -> t("{0} degraded", String.join(", ", vitals.broken()));
                case HEAT -> t("{0} at {1}", HardwareWords.part(vitals.heat()),
                        HardwareWords.degrees(vitals.heat().celsius()));
            };
            String brief = switch (concern.trouble()) {
                case SERVICES -> vitals.failed().size() == 1 ? words : com.kubo.i18n.Words.context("servers",
                        "{0} failed").replace("{0}", String.valueOf(vitals.failed().size()));
                case DISK -> t("disk") + " " + Math.round(vitals.diskUsed() * 100) + " %";
                case MEMORY -> t("memory") + " " + Math.round(vitals.memoryUsed() * 100) + " %";
                case LOAD -> t("load") + " " + Math.round(vitals.load());
                case HEAT -> HardwareWords.degrees(vitals.heat().celsius());
                case REBOOT, ARRAY -> words;
            };
            Runnable act = switch (concern.trouble()) {
                case SERVICES -> () -> Servers.open(one, opened -> opened.openScreen("services:" + vitals.failed().get(0)));
                case ARRAY, HEAT -> () -> Servers.open(one, opened -> opened.openScreen("hardware"));
                case DISK, MEMORY, LOAD, REBOOT -> () -> show(one);
            };
            all.add(new Cabinet.Notice(words, brief, concern.grave() ? MapSigns.ALERT : MapSigns.AMBER, false, act));
        }
        int updates = updates(one, vitals);
        if (updates > 0) {
            // Said, and no more: it can wait, and it is no reason to call the server in trouble.
            String words = updates == 1 ? t("1 update") : t("{0} updates", updates);
            all.add(new Cabinet.Notice(words, words, KuboCard.LIGHT, true, lookout.waiting(one).security() < 0
                    ? () -> show(one) : () -> Servers.open(one, opened -> opened.openScreen("packages"))));
        }
        return all;
    }

    /** The updates waiting, as its package manager counts them, or as the server noted them; -1 when neither says. */
    private int updates(Server one, Vitals vitals) {
        int counted = lookout.waiting(one).updates();
        return counted >= 0 ? counted : vitals.updates();
    }

    /** How a server of the session stands; a link not open says what "try" found. */
    private ServersMap.State state(Server one) {
        if (one.state() == Server.State.KNOWN && one.saved() != null) {
            Reaching.Failure failure = lookout.failure(one);
            return lookout.watched(one) ? ServersMap.State.WATCHED : lookout.reaching(one) ? ServersMap.State.OPENING
                    : failure != null && !failure.calm() ? ServersMap.State.FAILED : ServersMap.State.KNOWN;
        }
        switch (one.state()) {
            case OPEN:
                return ServersMap.State.OPEN;
            case OPENING:
                return ServersMap.State.OPENING;
            case FAILED:
                return ServersMap.State.FAILED;
            default:
                break;
        }
        Boolean reaches = reaches(one);
        return reaches == null ? ServersMap.State.KNOWN : reaches ? ServersMap.State.REACHES
                : ServersMap.State.DOES_NOT_REACH;
    }

    private ServersMap.State state(Link link) {
        Server one = serverOf(link);
        if (one != null) {
            return state(one);
        }
        Boolean reaches = tried.get(link.name());
        return reaches == null ? ServersMap.State.KNOWN : reaches ? ServersMap.State.REACHES
                : ServersMap.State.DOES_NOT_REACH;
    }

    /** The session's server a link goes to, whichever server holds the link; null when there is none. */
    private Server serverOf(Link link) {
        if (link == null) {
            return null;
        }
        for (Server one : Servers.others()) {
            if (one.link() == link) {
                return one;
            }
        }
        Server owner = network == null ? null : network.owners.get(link);
        Server via = owner == null ? server : owner;
        for (Server one : Servers.others()) {
            if (one.via() == via && one.link() != null && one.link().name().equals(link.name())
                    && one.link().dir().equals(link.dir())) {
                return one;
            }
        }
        return null;
    }

    /** The server whose links hold a link: the server it goes out from. */
    private Server ownerOf(Link link) {
        Server owner = network == null ? null : network.owners.get(link);
        if (owner != null) {
            return owner;
        }
        Server reached = serverOf(link);
        return reached != null && reached.via() != null ? reached.via() : server;
    }

    private void pick(ServersMap.Item item) {
        picked = item == null || item.equals(picked) || sameAs(item, picked) ? null : item;
        draw();
        if (picked instanceof ServersMap.Machine machine) {
            map.reveal(machine.id());
        }
    }

    private static boolean sameAs(ServersMap.Item one, ServersMap.Item other) {
        if (one instanceof ServersMap.Out a && other instanceof ServersMap.Out b) {
            return a.link() == b.link();
        }
        if (one instanceof ServersMap.In a && other instanceof ServersMap.In b) {
            return a.peer() == b.peer();
        }
        return false;
    }

    private void drawDetail() {
        if (com.kubo.ui.Steady.waits(this::drawDetail, detail)) {
            return;
        }
        detail.getChildren().clear();
        if (picked == null) {
            // Nothing picked: the server this screen belongs to, the middle of the map.
            drawMachine(network.centre);
            return;
        }
        if (picked instanceof ServersMap.Port port) {
            drawPort(port);
        } else if (picked instanceof ServersMap.Works works) {
            drawWorks(works);
        } else if (picked instanceof ServersMap.Group group) {
            drawGroup(group);
        } else if (picked instanceof ServersMap.Calls calls) {
            drawCalls(calls);
        } else if (picked instanceof ServersMap.Traffic traffic) {
            drawTraffic(network.flow(traffic));
        } else if (picked instanceof ServersMap.Out out) {
            drawOut(out.link());
        } else if (picked instanceof ServersMap.In in) {
            drawIn(in.peer());
        } else if (picked instanceof ServersMap.Machine machine) {
            drawMachine(machine.id());
        } else if (picked instanceof ServersMap.Bridged bridged) {
            drawBridge(network.bridge(bridged));
        }
    }

    private void drawOut(Link link) {
        ServersMap.State now = state(link);
        Server owner = ownerOf(link);
        HBox head = Parts.head(ServersMap.colour(now), link.name(), ServersMap.word(now));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        Label address = KuboCard.mono(owner.name() + "  →  " + link.account() + "@" + link.address());
        detail.getChildren().add(address);
        Server one = serverOf(link);
        if (one != null && one.state() == Server.State.FAILED && !one.problem().isBlank()) {
            Label problem = KuboCard.line(Parts.lower(one.problem()));
            Worn.style(problem, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
            detail.getChildren().add(problem);
        }

        FactTable facts = new FactTable();
        facts.add(t("it may"), ServersMap.access(link.access()));
        if (!link.paths().isEmpty()) {
            facts.add(t("writes in"), String.join("  ", link.paths()));
        }
        Links read = owner.links();
        if (read != null && !link.owner().equals(read.me())) {
            facts.add(t("held by"), link.owner());
        }
        if (!link.seen().isBlank()) {
            facts.add(t("only from"), link.seen());
        }
        if (link.made() != null) {
            facts.add(t("made"), DAY.format(link.made()));
        }
        if (!link.fingerprint().isBlank()) {
            facts.add(t("key"), brief(link.fingerprint()));
        }
        facts.add(t("named"), link.named() ? "ssh " + link.name() : t("not named"));
        detail.getChildren().add(facts);

        boolean here = owner == server;
        if (link.keyShared() && here) {
            Label said = KuboCard.line(t("its key: others can read it"));
            Worn.style(said, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(10, Glyph.of(Glyph.Kind.CROSS, 11, KuboCard.terminal(KuboCard.RED)), said, gap,
                    KuboCard.small(t("keep it to its owner"), () -> restrictKey(link)));
            row.setAlignment(Pos.CENTER_LEFT);
            detail.getChildren().add(row);
        }

        FlowPane verbs = new FlowPane(10, 8);
        boolean open = one != null && one.open();
        boolean opening = one != null && one.state() == Server.State.OPENING;
        Button go = KuboCard.small(open ? t("show") : opening ? t("opening") : t("open"), () -> {
            if (one != null) {
                show(one);
            }
        });
        go.setDisable(one == null || opening);
        verbs.getChildren().add(go);
        if (here) {
            Button tryIt = KuboCard.smallQuiet(t("try"), this::tryAll);
            tryIt.setDisable(trying);
            verbs.getChildren().add(tryIt);
            boolean mine = read == null || link.owner().equals(read.me()) || runner.elevated();
            Button rights = KuboCard.smallQuiet(t("rights"), () -> openCard(LinkCard.Purpose.CHANGE, link));
            Button remove = KuboCard.smallDanger(t("remove"), () -> openCard(LinkCard.Purpose.REMOVE, link));
            rights.setDisable(!mine);
            remove.setDisable(!mine);
            verbs.getChildren().addAll(rights, remove);
        } else {
            verbs.getChildren().add(KuboCard.smallQuiet(t("links of {0}", owner.name()),
                    () -> Servers.open(owner, opened -> opened.openScreen("servers"))));
        }
        detail.getChildren().add(verbs);

        List<CommandLines.Line> lines = new ArrayList<>();
        if (HOST.matcher(link.host()).matches()) {
            String key = ShellQuote.quote(link.dir() + "/key");
            boolean ownKey = read == null || link.owner().equals(read.me());
            Boolean reached = tried.get(link.name());
            lines.add(line(owner, "timeout 4 bash -c '</dev/tcp/" + link.host() + "/" + link.port()
                    + "' && echo open", reached == null ? "" : reached ? t("reaches") : t("does not reach"),
                    reached == null || reached ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.terminal(KuboCard.RED),
                    false));
            lines.add(line(owner, "ssh-keygen -lf " + key, brief(link.fingerprint()), KuboCard.LIGHT, !ownKey));
            lines.add(new CommandLines.Line(owner.name(), owner, "ssh -i " + key + " -p " + link.port() + " "
                    + ShellQuote.quote(link.account()) + "@" + link.host(), "", KuboCard.LIGHT, !ownKey, ""));
            if (link.named()) {
                lines.add(new CommandLines.Line(owner.name(), owner, "ssh " + ShellQuote.quote(link.name()), "",
                        KuboCard.LIGHT, false, ""));
            }
        }
        commands(lines);
    }

    /** What a host may be to go into a command line: a name or an address, nothing a shell would read. */
    private static final java.util.regex.Pattern HOST = java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9.:-]{0,252}");
    private static final java.util.regex.Pattern ACCOUNT = java.util.regex.Pattern.compile("[a-z_][a-z0-9_.-]{0,31}");

    private void drawIn(Peer peer) {
        Server owner = network.owners.getOrDefault(peer, server);
        String name = peer.from().isBlank() ? peer.account() : peer.from();
        HBox head = Parts.head(peer.in() ? KuboCard.GREEN : KuboCard.GREY, name,
                peer.in() ? t("in now") : t("not in"));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        detail.getChildren().add(KuboCard.mono(name + "  →  " + peer.account() + "@" + owner.name()));
        FactTable facts = new FactTable();
        if (peer.closed()) {
            FactTable.colour(facts.add(t("it may"), t("needs root")), KuboCard.terminal(KuboCard.AMBER), false);
        } else {
            facts.add(t("it may"), ServersMap.access(peer.access()));
            if (!peer.paths().isEmpty()) {
                facts.add(t("writes in"), String.join("  ", peer.paths()));
            }
            if (!peer.address().isBlank()) {
                facts.add(t("only from"), peer.address());
            }
            if (peer.made() != null) {
                facts.add(t("made"), DAY.format(peer.made()));
            }
            if (!peer.fingerprint().isBlank()) {
                facts.add(t("key"), brief(peer.fingerprint()));
            }
        }
        detail.getChildren().add(facts);
        FlowPane verbs = new FlowPane(10, 8);
        if (owner != server) {
            verbs.getChildren().add(KuboCard.smallQuiet(t("links of {0}", owner.name()),
                    () -> Servers.open(owner, opened -> opened.openScreen("servers"))));
        } else if (!runner.elevated()) {
            verbs.getChildren().addAll(KuboCard.locked(t("needs root"), ""), askRoot());
        } else {
            verbs.getChildren().addAll(
                    KuboCard.smallQuiet(t("rights"), () -> openPeer(false, peer)),
                    KuboCard.smallDanger(t("remove"), () -> openPeer(true, peer)));
            if (peer.closed()) {
                verbs.getChildren().get(0).setDisable(true);
            }
        }
        detail.getChildren().add(verbs);
        if (ACCOUNT.matcher(peer.account()).matches()) {
            commands(List.of(
                    line(owner, "id " + peer.account(), "", KuboCard.LIGHT, false),
                    line(owner, "last -n 5 " + peer.account(), peer.in() ? t("in now") : t("not in"),
                            peer.in() ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.GREY, false)));
        }
    }

    /**
     * A server of the session, this PC, or a server known only from afar: everything read of it, the commands that
     * read it, and what can be done there.
     */
    private void drawMachine(String id) {
        if (id.equals(Network.PC)) {
            drawPc();
            return;
        }
        Network.Node node = network.node(id);
        Server one = network.servers.get(id);
        if (one == null) {
            if (node != null) {
                HBox head = Parts.head(KuboCard.GREY, node.name(), node.stateWord());
                head.setPadding(Insets.EMPTY);
                detail.getChildren().addAll(head, KuboCard.mono(node.under()));
            }
            return;
        }
        ServersMap.State now = state(one);
        HBox head = Parts.head(ServersMap.colour(now), one.name(), ServersMap.word(now));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        String under = Network.under(one);
        if (!under.isEmpty()) {
            detail.getChildren().add(KuboCard.mono(under));
        }
        if (one.state() == Server.State.FAILED && !one.problem().isBlank()) {
            detail.getChildren().add(red(Parts.lower(one.problem())));
        }
        boolean root = elevated(one);
        FactTable facts = new FactTable();
        drawVitals(one, facts);
        detail.getChildren().add(verbs(one, root));
        BridgeRead read = bridgeReads.get(one);
        if (read != null) {
            if (!read.os().isEmpty()) {
                facts.add(t("system"), read.os());
            }
            if (!read.kernel().isEmpty()) {
                facts.add(t("kernel"), read.kernel());
            }
            if (read.uptime() >= 0) {
                facts.add(t("up for"), Network.uptime(read.uptime()));
            }
        }
        drawWay(one, facts);
        if (live(one)) {
            facts.add("root", root ? t("yes") : t("no"));
        }
        if (read != null) {
            if (!read.gateway().isEmpty()) {
                facts.add(t("route"), t("{0} through {1}", read.gateway(), read.routeDevice()));
            }
            facts.add("ufw", Network.ufwWord(read.ufw()));
            facts.add("wireguard", read.wg()
                    ? com.kubo.i18n.Words.context("tool", "installed") : t("not installed"));
            if (read.bridgesKnown()) {
                facts.add(t("bridges"), String.valueOf(read.bridges().size()));
            }
        } else if (live(one)) {
            facts.add(t("bridges"), bridgesReading ? "…" : t("needs root"));
        }
        Links held = one.links();
        if (held != null) {
            facts.add(t("links"), String.valueOf(held.out().size()));
        }
        detail.getChildren().add(facts);

        if (read != null) {
            detail.getChildren().add(section(t("interfaces")));
            FactTable interfaces = new FactTable();
            // Docker makes one for each of its networks and names it after nothing: they are counted.
            long docker = read.addresses().stream().filter(address -> DOCKER.matcher(address.device()).matches()).count();
            for (BridgeRead.Address address : read.addresses()) {
                if (address.device().equals("lo") || docker > 2 && DOCKER.matcher(address.device()).matches()) {
                    continue;
                }
                List<Label> row = interfaces.add(address.device(), address.cidr(),
                        address.device().equals(read.routeDevice()) ? t("route") : "");
                if (address.device().startsWith("wg")) {
                    FactTable.colour(row, KuboCard.CYAN, true);
                }
            }
            if (docker > 2) {
                interfaces.add("docker", t("{0} networks", docker));
            }
            detail.getChildren().add(interfaces);
        }
        List<Listens.Heard> heard = heard(one);
        if (!heard.isEmpty()) {
            detail.getChildren().addAll(section(t("listens")), Listens.table(heard, leads(id)));
        }
        if (read != null) {
            FactTable current = new FactTable();
            heard.stream().map(Listens.Heard::port).sorted().forEach(port -> {
                Map<String, Integer> callers = callers(read, port);
                // Who they are is said while they can be counted at a glance.
                Map<String, Integer> said = callers.size() <= 3 ? callers : Map.of(t("{0} addresses", callers.size()),
                        callers.values().stream().mapToInt(Integer::intValue).sum());
                said.forEach((from, count) -> FactTable.leads(FactTable.colour(current.add(":" + port, "← " + from,
                        count > 1 ? "×" + count : ""), Network.TRAFFIC, false), () -> leads(id).accept(port)));
            });
            if (!current.empty()) {
                detail.getChildren().addAll(section(t("connections now")), current);
            }
        }

        if (read != null && !read.bridges().isEmpty()) {
            detail.getChildren().add(section(t("bridges")));
            for (Network.Joined joined : network.bridges) {
                if (joined.a() == one || joined.b() == one) {
                    detail.getChildren().add(bridgeRow(joined));
                }
            }
        }

        List<CommandLines.Line> lines = new ArrayList<>();
        lines.add(line(one, "uptime -p", read == null || read.uptime() < 0 ? ""
                : t("up {0}", Network.uptime(read.uptime())), KuboCard.LIGHT, false));
        lines.add(line(one, "ip -4 -o addr show", read == null ? "" : read.addresses().size() == 1 ? t("1 address")
                : t("{0} addresses", read.addresses().size()), KuboCard.LIGHT, false));
        lines.add(line(one, "ip -4 route show default", read == null || read.gateway().isEmpty() ? ""
                : read.gateway() + "  " + read.routeDevice(), KuboCard.LIGHT, false));
        lines.add(line(one, root ? "ss -ltnp" : "ss -ltn", read == null ? ""
                : t("{0} ports", read.tcp().stream().map(BridgeRead.Listening::port).distinct().count()),
                KuboCard.LIGHT, false));
        lines.add(line(one, "ss -tn state established", read == null ? "" : connections(read.established().size()),
                Network.TRAFFIC, false));
        lines.add(line(one, "ufw status verbose", read == null || !read.bridgesKnown() ? ""
                : Network.ufwWord(read.ufw()), read != null && read.ufwActive()
                ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.terminal(KuboCard.AMBER), true));
        lines.add(line(one, "wg show", read == null || !read.bridgesKnown() ? ""
                : t("{0} bridges", read.bridges().size()), KuboCard.CYAN, true));
        commands(lines);
    }

    /** What a server waits on: as it says itself, with the addresses; else as its service manager says it. */
    private List<Listens.Heard> heard(Server one) {
        BridgeRead read = bridgeReads.get(one);
        Serving serving = lookout.serving(one);
        if (read == null) {
            return serving == null ? List.of() : Listens.heard(serving.programs());
        }
        Map<Integer, List<BridgeRead.Listening>> ports = new java.util.TreeMap<>();
        read.tcp().forEach(port -> ports.computeIfAbsent(port.port(), key -> new ArrayList<>()).add(port));
        List<Listens.Heard> all = new ArrayList<>();
        ports.forEach((port, held) -> {
            boolean local = held.stream().allMatch(BridgeRead.Listening::local);
            boolean everywhere = held.stream().anyMatch(listening -> listening.address().matches(
                    "0\\.0\\.0\\.0|\\[::]|\\*"));
            Serving.Program holds = serving == null ? null : serving.on(port);
            Serving.Program program = holds != null && !holds.name().isEmpty() ? holds : new Serving.Program(
                    program(one, port), false, List.of(new Serving.Port(port, local)));
            all.add(new Listens.Heard(program.name(), Family.of(program), port, local, local || everywhere ? ""
                    : held.get(0).address()));
        });
        return all;
    }

    /** What a port of a server leads to. */
    private java.util.function.IntConsumer leads(String id) {
        return port -> pick(new ServersMap.Port(id, port));
    }

    /** Who is connected to a port of a server now, the one with the most connections first. */
    private Map<String, Integer> callers(BridgeRead read, int port) {
        Map<String, Integer> all = new HashMap<>();
        read.established().stream().filter(connection -> connection.localPort() == port)
                .forEach(connection -> all.merge(who(read, connection.peerAddress()), 1, Integer::sum));
        Map<String, Integer> sorted = new LinkedHashMap<>();
        all.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey())).forEach(one -> sorted.put(one.getKey(), one.getValue()));
        return sorted;
    }

    /** What can be done with a server. */
    private FlowPane verbs(Server one, boolean root) {
        FlowPane verbs = new FlowPane(10, 8);
        boolean opening = one.state() == Server.State.OPENING || lookout.reaching(one);
        Button go = KuboCard.small(one.open() ? t("show") : opening ? t("opening") : t("open"), () -> show(one));
        go.setDisable(opening);
        verbs.getChildren().add(go);
        if (one.saved() != null && !live(one)) {
            Button look = lookout.watched(one) ? KuboCard.smallQuiet(t("stop looking"), () -> lookout.drop(one))
                    : KuboCard.smallQuiet(t("look at it"), () -> lookout.look(one, questions));
            look.setDisable(opening);
            verbs.getChildren().add(look);
            for (com.kubo.connection.SavedSession account : one.accounts().subList(1, one.accounts().size())) {
                Button as = KuboCard.smallQuiet(t("open as {0}", account.username()), () -> {
                    lookout.drop(one);
                    one.use(account);
                    show(one);
                });
                as.setDisable(opening);
                verbs.getChildren().add(as);
            }
        }
        if (asleep(one)) {
            verbs.getChildren().add(KuboCard.small(t("wake it up"), () -> lookout.wake(one, questions)));
        }
        Button files = KuboCard.smallQuiet(t("files"), () -> Servers.open(one, opened -> opened.openScreen("files")));
        files.setDisable(opening);
        verbs.getChildren().add(files);
        if (live(one) && !root) {
            verbs.getChildren().add(KuboCard.locked(t("new bridge"), t("needs root")));
        } else {
            Button bridge = KuboCard.smallQuiet(t("new bridge"), () -> newBridge(one == server ? server : one,
                    one == server ? null : server));
            bridge.setDisable(!live(one));
            verbs.getChildren().add(bridge);
        }
        if (one == server) {
            verbs.getChildren().add(KuboCard.smallQuiet(t("link a server"), this::link));
        }
        return verbs;
    }

    /** How it is reached: the network, the server in between, and how long it takes to answer. */
    private void drawWay(Server one, FactTable facts) {
        Road road = lookout.road(one);
        if (road != null && road.kind() != Road.Kind.UNKNOWN) {
            facts.add(t("network"), FleetMap.name(road) + (road.net().isEmpty() ? "" : "  " + road.net()));
        }
        String through = one.via() == null ? Network.jumpOf(one) : one.via().name();
        if (!through.isEmpty()) {
            facts.add(t("through"), through);
        }
        if (stage(one) == Cabinet.Stage.OPEN && lookout.answers(one) >= 0) {
            facts.add(t("answers in"), Cabinet.answers(lookout.answers(one)));
        }
    }

    /** How a server is doing: what needs a look at once, its figures with the other facts. */
    private void drawVitals(Server one, FactTable facts) {
        Vitals vitals = lookout.silent(one) == null ? lookout.vitals(one) : null;
        Reaching.Failure failure = lookout.failure(one);
        if (vitals == null) {
            String why = lookout.silent(one) != null ? lookout.silent(one) : failure == null ? "" : failure.words();
            if (!why.isEmpty() && !lookout.reaching(one)) {
                Label said = KuboCard.line(why);
                Worn.style(said, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(failure != null && failure.calm()
                        ? KuboCard.AMBER : KuboCard.RED)) + ";");
                detail.getChildren().add(said);
                if (failure != null && failure.why() == Reaching.Why.CALLED) {
                    detail.getChildren().add(Parts.muted(t("its BIOS has to allow it")));
                }
            }
            return;
        }
        List<Cabinet.Notice> notices = notices(one, vitals);
        if (!notices.isEmpty()) {
            FactTable looks = new FactTable();
            for (Cabinet.Notice notice : notices) {
                FactTable.leads(FactTable.colour(looks.add(notice.words()), notice.colour(), true), notice.act());
            }
            detail.getChildren().add(looks);
        }
        if (vitals.cpu() >= 0) {
            facts.add(t("processor"), Math.round(vitals.cpu() * 100) + " %", vitals.cores() <= 0 ? ""
                    : vitals.cores() == 1 ? t("1 core") : t("{0} cores", vitals.cores()));
        }
        if (vitals.load() >= 0) {
            facts.add(t("load"), String.format(java.util.Locale.ROOT, "%.2f", vitals.load()));
        }
        if (vitals.memory() > 0) {
            facts.add(t("memory"), Math.round(vitals.memoryUsed() * 100) + " %",
                    t("{0} free of {1}", Format.bytes(vitals.free()), Format.bytes(vitals.memory())));
        }
        if (vitals.disk() != null) {
            facts.add(t("disk {0}", vitals.disk().mountPoint()), Math.round(vitals.diskUsed() * 100) + " %",
                    t("{0} free of {1}", Format.bytes(vitals.disk().availableBytes()),
                            Format.bytes(vitals.disk().totalBytes())));
        }
        if (vitals.heat() != null) {
            facts.add(t("temperature"), HardwareWords.degrees(vitals.heat().celsius()),
                    HardwareWords.part(vitals.heat()));
        }
        int updates = updates(one, vitals);
        if (updates >= 0) {
            Waiting waiting = lookout.waiting(one);
            long age = waiting.age(System.currentTimeMillis() / 1000);
            List<String> besides = new ArrayList<>();
            if (updates > 0 && waiting.security() > 0) {
                besides.add(t("{0} for security", waiting.security()));
            }
            if (age >= 7) {
                besides.add(t("lists {0} days old", age));
            }
            String count = updates == 0 ? com.kubo.i18n.Words.context("updates", "none") : String.valueOf(updates);
            if (updates == 0 && besides.isEmpty()) {
                facts.add(t("updates"), count);
            } else if (!besides.isEmpty()) {
                // Their number alone is said above, with what needs a look.
                facts.add(t("updates"), count, String.join("  ·  ", besides));
            }
        }
        if (!vitals.kernel().isEmpty()) {
            // Its number alone: the rest names the kind of kernel, which does not change.
            facts.add(t("next kernel"), vitals.kernel().replaceFirst("[.+-]?[a-zA-Z].*$", ""), t("after a reboot"));
        }
        if (bridgeReads.get(one) == null) {
            if (!vitals.os().isEmpty()) {
                facts.add(t("system"), vitals.os());
            }
            if (vitals.uptime() >= 0) {
                facts.add(t("up for"), Network.uptime(vitals.uptime()));
            }
        }
    }

    /** This computer: the servers it reaches itself, and the command that reaches each one. */
    private void drawPc() {
        HBox head = Parts.head(KuboCard.LIGHT, t("this PC"), "");
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        List<Server> direct = everyone().stream().filter(one -> one.via() == null).toList();
        FactTable facts = new FactTable();
        facts.add("ssh", String.valueOf(direct.size()));
        facts.add(com.kubo.i18n.Words.context("servers", "open"),
                String.valueOf(direct.stream().filter(this::live).count()));
        if (!network.pcSeen.isEmpty()) {
            facts.add(t("seen as"), network.pcSeen);
        }
        detail.getChildren().add(facts);
        Map<String, Road> networks = new LinkedHashMap<>();
        for (Server one : direct) {
            Road road = lookout.road(one);
            if (road != null && !road.own().isEmpty()) {
                networks.putIfAbsent(FleetMap.name(road) + " " + road.net(), road);
            }
        }
        if (!networks.isEmpty()) {
            detail.getChildren().add(section(t("networks")));
            FactTable each = new FactTable();
            networks.values().forEach(road -> each.add(FleetMap.name(road), road.own(), road.net()));
            detail.getChildren().add(each);
        }
        detail.getChildren().add(section(t("reaches")));
        FactTable reaches = new FactTable();
        detail.getChildren().add(reaches);
        List<CommandLines.Line> lines = new ArrayList<>();
        for (Server one : direct) {
            ServersMap.State now = state(one);
            List<Label> row = reaches.add(one.name(), Network.under(one), ServersMap.word(now));
            Worn.style(row.get(2), "-fx-text-fill: " + KuboCard.hex(ServersMap.colour(now)) + ";");
            FactTable.leads(row, () -> pick(new ServersMap.Machine(network.idOf(one))));
            if (one.connection() != null || one.saved() != null) {
                var target = one.connection() != null ? one.connection().target() : one.saved().target();
                lines.add(new CommandLines.Line(t("this PC"), null, "ssh -p " + target.port() + " "
                        + target.username() + "@" + target.host(), ServersMap.word(now), ServersMap.colour(now),
                        false, ""));
            }
        }
        if (!server.computer()) {
            FlowPane verbs = new FlowPane(10, 8);
            verbs.getChildren().addAll(KuboCard.small(t("link a server"), this::link),
                    KuboCard.smallQuiet(t("new bridge"), () -> newBridge(server, null)));
            detail.getChildren().add(verbs);
        }
        commands(lines);
    }

    /** A port a server listens on: what listens, on which addresses, who reaches it, and who is connected now. */
    private void drawPort(ServersMap.Port item) {
        Server one = network.servers.get(item.id());
        BridgeRead read = one == null ? null : bridgeReads.get(one);
        int port = item.port();
        List<BridgeRead.Listening> on = read == null ? List.of() : read.tcp().stream()
                .filter(listening -> listening.port() == port).toList();
        // What the service manager says of it needs no root; what the port itself says does.
        Serving.Program holds = one == null || lookout.serving(one) == null ? null : lookout.serving(one).on(port);
        boolean local = on.isEmpty() ? holds != null && holds.ports().stream().anyMatch(held -> held.number() == port
                && held.local()) : on.stream().allMatch(BridgeRead.Listening::local);
        String known = read == null ? "" : read.program(port);
        String program = holds != null && !holds.name().isEmpty() ? holds.name() : known;
        HBox head = Parts.head(local ? KuboCard.GREY : KuboCard.LIGHT, ":" + port + (program.isEmpty() ? ""
                : "  " + Contents.brief(program)), local ? t("local only") : on.isEmpty() ? "" : t("all addresses"));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        detail.getChildren().add(KuboCard.mono(network.nameOf(item.id()) + (on.isEmpty() ? "" : "  ·  "
                + String.join("  ", on.stream().map(listening -> listening.address() + ":" + port).toList()))));
        FactTable facts = new FactTable();
        facts.add(t("program"), program.isEmpty() ? read == null || !read.root() ? t("needs root") : "?" : program,
                known.isEmpty() || known.equals(program) ? "" : known);
        if (holds != null && holds.container()) {
            facts.add(t("container"), t("yes"));
        }
        List<String> through = new ArrayList<>();
        for (Network.Joined joined : network.bridges) {
            Bridge mine = joined.a() == one ? joined.onA() : joined.b() == one ? joined.onB() : null;
            Bridge theirs = joined.a() == one ? joined.onB() : joined.onA();
            boolean offered = mine != null ? mine.offers().contains(port)
                    : theirs != null && theirs.peerOffers().contains(port);
            if (offered) {
                through.add(joined.iface() + " ← " + (joined.a() == one ? joined.nameB() : joined.nameA()));
            }
        }
        facts.add(t("through a bridge"), through.isEmpty() ? t("no")
                : String.join("  ", through));
        List<Serving.Port> others = holds == null || holds.name().isEmpty() ? List.of() : holds.ports().stream()
                .filter(held -> held.number() != port).toList();
        if (!others.isEmpty()) {
            // Each by itself, since from ports written together only the first is reached.
            facts.add(t("other ports"), Listens.ports(others.size() > 24 ? Serving.runs(others) : others.stream()
                    .map(held -> new Serving.Run(held.number(), held.number(), held.local())).toList(),
                    leads(item.id())));
        }
        detail.getChildren().add(facts);
        if (read != null) {
            Map<String, Integer> open = callers(read, port);
            detail.getChildren().add(section(t("connections now")));
            if (open.isEmpty()) {
                detail.getChildren().add(Parts.muted(t("none")));
            }
            FactTable now = new FactTable();
            open.entrySet().stream().limit(FIRST).forEach(from -> FactTable.colour(now.add("←", from.getKey(),
                    from.getValue() > 1 ? "×" + from.getValue() : ""), Network.TRAFFIC, true));
            if (!now.empty()) {
                detail.getChildren().add(now);
            }
            left(open.size());
        }
        detail.getChildren().add(further(item.id(), one, ItsScreen.of(program).stream().toList()));
        if (one != null) {
            boolean root = read != null && read.root();
            commands(List.of(
                    line(one, (root ? "ss -ltnp" : "ss -ltn") + " 'sport = :" + port + "'", program,
                            KuboCard.LIGHT, false),
                    line(one, "ss -tn state established '( sport = :" + port + " )'", read == null ? ""
                            : connections(read.established().stream().filter(connection -> connection.localPort()
                            == port).count()), Network.TRAFFIC, false),
                    line(one, "ufw status | grep -w " + port, "", KuboCard.LIGHT, true)));
        }
    }

    /** What more there is to see of something of a server: the server itself, its network, the screens it has. */
    private FlowPane further(String id, Server one, List<ItsScreen> screens) {
        FlowPane verbs = new FlowPane(10, 8);
        verbs.getChildren().add(KuboCard.smallQuiet(network.nameOf(id), () -> pick(new ServersMap.Machine(id))));
        if (one != null) {
            Button net = KuboCard.smallQuiet(t("network of {0}", one.name()),
                    () -> Servers.open(one, opened -> opened.openScreen("network")));
            net.setDisable(!live(one));
            verbs.getChildren().add(net);
            List<String> said = new ArrayList<>();
            for (ItsScreen screen : screens) {
                if (said.contains(screen.word())) {
                    // One page holds several of them: it opens at the first.
                    continue;
                }
                said.add(screen.word());
                Button button = KuboCard.smallQuiet(screen.verb(),
                        () -> Servers.open(one, opened -> opened.openScreen(screen.key())));
                button.setDisable(!live(one));
                verbs.getChildren().add(button);
            }
        }
        return verbs;
    }

    /** The programs of one kind on a server, or all of them, by what they are for. */
    private Map<Family, List<Serving.Program>> programs(ServersMap.Works item) {
        Server one = network.servers.get(item.id());
        Serving serving = one == null ? null : lookout.serving(one);
        Map<Family, List<Serving.Program>> all = new java.util.EnumMap<>(Family.class);
        for (Serving.Program program : serving == null ? List.<Serving.Program>of() : serving.programs()) {
            Family family = Family.of(program);
            if (item.family() == null || item.family() == family) {
                all.computeIfAbsent(family, key -> new ArrayList<>()).add(program);
            }
        }
        return all;
    }

    /** What a server does: each program with its ports, by what it is for. */
    private void drawWorks(ServersMap.Works item) {
        Map<Family, List<Serving.Program>> programs = programs(item);
        HBox head = Parts.head(KuboCard.LIGHT, item.family() == null ? t("programs") : item.family().word(), "");
        head.setPadding(Insets.EMPTY);
        detail.getChildren().addAll(head, KuboCard.mono(network.nameOf(item.id())));
        programs.forEach((family, all) -> {
            if (item.family() == null) {
                detail.getChildren().add(section(family.word()));
            }
            detail.getChildren().add(Listens.table(Listens.heard(all), leads(item.id())));
        });
        List<ItsScreen> screens = new ArrayList<>();
        programs.values().forEach(all -> all.forEach(program -> ItsScreen.of(program.container() ? "docker"
                : program.name()).filter(screen -> !screens.contains(screen)).ifPresent(screens::add)));
        detail.getChildren().add(further(item.id(), network.servers.get(item.id()), screens));
    }

    /** What listens on a port, as the drawing calls it: by its service, else by itself; empty when neither is known. */
    private String program(Server one, int port) {
        BridgeRead read = bridgeReads.get(one);
        Serving.Program holds = lookout.serving(one) == null ? null : lookout.serving(one).on(port);
        return holds != null && !holds.name().isEmpty() ? holds.name() : read == null ? "" : read.program(port);
    }

    /** Servers that stand together: each with its figures, what is wrong, what answers there, who is connected. */
    private void drawGroup(ServersMap.Group item) {
        List<Server> all = item.ids().stream().map(network.servers::get).toList();
        List<FleetMap.Unit> units = all.stream().map(this::unit).toList();
        boolean open = units.stream().allMatch(unit -> unit.stage() == Cabinet.Stage.OPEN);
        String title = Contents.title(units);
        HBox head = Parts.head(open ? KuboCard.GREEN : KuboCard.GREY, title.isEmpty() ? t("servers") : title,
                t("{0} servers", all.size()));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);

        FactTable wrong = new FactTable();
        FactTable each = new FactTable();
        FactTable.quiet(each.add("", "cpu", "ram", t("disk")));
        for (int i = 0; i < all.size(); i++) {
            Server one = all.get(i);
            Vitals vitals = units.get(i).vitals();
            units.get(i).notices().stream().filter(notice -> !notice.waits()).forEach(notice -> FactTable.leads(
                    FactTable.colour(wrong.add(one.name(), notice.words()), notice.colour(), true), notice.act()));
            List<Label> row;
            if (vitals == null) {
                row = FactTable.colour(each.add(one.name(), units.get(i).said().isEmpty() ? t("not open")
                        : units.get(i).said()), units.get(i).saidColour(), false);
            } else {
                double[] used = {vitals.cpu(), vitals.memoryUsed(), vitals.diskUsed()};
                row = each.add(one.name(), share(used[0]), share(used[1]), share(used[2]));
                for (int k = 0; k < used.length; k++) {
                    FactTable.colour(List.of(row.get(k + 1)), Contents.level(used[k], KuboCard.LIGHT), true);
                }
            }
            FactTable.leads(row, () -> pick(new ServersMap.Machine(network.idOf(one))));
        }
        if (!wrong.empty()) {
            detail.getChildren().add(wrong);
        }
        detail.getChildren().add(each);

        List<Serving.Program> programs = Contents.shared(units, List.of());
        if (!programs.isEmpty()) {
            detail.getChildren().addAll(section(t("listens")), Listens.table(Listens.heard(programs), null));
        }
        FactTable now = new FactTable();
        connections(item.ids()).forEach((way, flows) -> {
            int count = flows.stream().mapToInt(flow -> flow.connections().size()).sum();
            List<Label> row = FactTable.colour(now.add(way.in() ? "←" : "→", network.nameOf(way.other()), ":"
                    + way.port() + (count > 1 ? "  ×" + count : "")), Network.TRAFFIC, true);
            Network.Flowing first = flows.get(0);
            FactTable.leads(row, () -> pick(flows.size() == 1 ? new ServersMap.Traffic(first.from(), first.to(),
                    first.port()) : new ServersMap.Machine(way.other())));
        });
        if (!now.empty()) {
            detail.getChildren().addAll(section(t("connections now")), now);
        }
    }

    private static String share(double used) {
        return used < 0 ? "…" : Math.round(used * 100) + " %";
    }

    /** What goes between servers that stand together and another one, on one port. */
    private record Way(boolean in, String other, int port) {
    }

    /** What goes between these servers and the others, without what only measures them. */
    private Map<Way, List<Network.Flowing>> connections(List<String> ids) {
        Map<Way, List<Network.Flowing>> all = new LinkedHashMap<>();
        for (boolean in : new boolean[]{true, false}) {
            network.flows.stream().filter(flow -> ids.contains(in ? flow.to() : flow.from())
                    && !ids.contains(in ? flow.from() : flow.to()) && !measures(flow)).forEach(flow ->
                    all.computeIfAbsent(new Way(in, in ? flow.from() : flow.to(), flow.port()), way -> new ArrayList<>())
                            .add(flow));
        }
        return all;
    }

    private boolean measures(Network.Flowing flow) {
        Server to = network.servers.get(flow.to());
        return to != null && FleetMap.measures(lookout.serving(to), flow.port());
    }

    /** What these servers call on many others, by the port. */
    private Map<Integer, List<Network.Flowing>> calls(ServersMap.Calls item) {
        Map<Integer, List<Network.Flowing>> all = new java.util.TreeMap<>();
        network.flows.stream().filter(flow -> item.from().contains(flow.from())).forEach(flow ->
                all.computeIfAbsent(flow.port(), port -> new ArrayList<>()).add(flow));
        all.values().removeIf(flows -> flows.size() < FleetMap.EVERYBODY && flows.stream().noneMatch(this::measures));
        return all;
    }

    /** A server that calls many others: which ones, on which port. */
    private void drawCalls(ServersMap.Calls item) {
        Map<Integer, List<Network.Flowing>> calls = calls(item);
        long count = calls.values().stream().flatMap(List::stream).map(Network.Flowing::to).distinct().count();
        HBox head = Parts.head(Network.TRAFFIC, String.join("  ", item.from().stream().map(network::nameOf).toList())
                + "  →", t("{0} servers", count));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        calls.forEach((port, flows) -> {
            Server first = network.servers.get(flows.get(0).to());
            String program = first == null ? "" : program(first, port);
            detail.getChildren().add(section(":" + port + (program.isEmpty() ? "" : "  " + program)));
            FactTable each = new FactTable();
            for (Network.Flowing flow : flows) {
                int open = flow.connections().size();
                List<Label> row = item.from().size() == 1 ? each.add(network.nameOf(flow.to()), open > 1 ? "×" + open
                        : "") : each.add(network.nameOf(flow.from()), "→", network.nameOf(flow.to())
                        + (open > 1 ? "  ×" + open : ""));
                FactTable.leads(row, () -> pick(new ServersMap.Traffic(flow.from(), flow.to(), flow.port())));
            }
            detail.getChildren().add(each);
        });
        FlowPane verbs = new FlowPane(10, 8);
        item.from().forEach(id -> verbs.getChildren().add(KuboCard.smallQuiet(network.nameOf(id),
                () -> pick(new ServersMap.Machine(id)))));
        detail.getChildren().add(verbs);
    }

    /** Connections open now from one server to a port of another: each of them, and the commands that show them. */
    private void drawTraffic(Network.Flowing flow) {
        if (flow == null) {
            return;
        }
        String from = network.nameOf(flow.from());
        String to = network.nameOf(flow.to());
        int count = flow.connections().size();
        HBox head = Parts.head(Network.TRAFFIC, from + "  →  " + to + ":" + flow.port(),
                count == 1 ? t("1 open") : t("{0} open", count));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        Server sender = network.servers.get(flow.from());
        Server receiver = network.servers.get(flow.to());
        BridgeRead senderRead = sender == null ? null : bridgeReads.get(sender);
        FactTable facts = new FactTable();
        String program = receiver == null ? "" : program(receiver, flow.port());
        facts.add(t("port"), ":" + flow.port() + (program.isEmpty() ? "" : "  "
                + program));
        String source = flow.connections().get(0).peerAddress();
        BridgeRead.Address leaves = senderRead == null ? null : senderRead.addresses().stream()
                .filter(address -> address.ip().equals(source)).findFirst().orElse(null);
        if (leaves != null) {
            facts.add(t("through"), leaves.device());
        }
        detail.getChildren().add(facts);
        detail.getChildren().add(section(t("connections now")));
        FactTable each = new FactTable();
        Map<List<String>, Integer> same = new LinkedHashMap<>();
        flow.connections().forEach(connection -> same.merge(List.of(connection.peerAddress(),
                connection.localAddress() + ":" + connection.localPort()), 1, Integer::sum));
        same.forEach((ends, times) -> FactTable.colour(each.add(ends.get(0), "→", ends.get(1)
                + (times > 1 ? "  ×" + times : "")), Network.TRAFFIC, true));
        detail.getChildren().add(each);
        FlowPane verbs = new FlowPane(10, 8);
        verbs.getChildren().addAll(
                KuboCard.smallQuiet(":" + flow.port(), () -> pick(new ServersMap.Port(flow.to(), flow.port()))),
                KuboCard.smallQuiet(from, () -> pick(new ServersMap.Machine(flow.from()))),
                KuboCard.smallQuiet(to, () -> pick(new ServersMap.Machine(flow.to()))));
        detail.getChildren().add(verbs);
        List<CommandLines.Line> lines = new ArrayList<>();
        if (receiver != null) {
            lines.add(line(receiver, "ss -tn state established '( sport = :" + flow.port() + " )'",
                    connections(count), Network.TRAFFIC, false));
        }
        if (sender != null) {
            lines.add(line(sender, (elevated(sender) ? "ss -tnp" : "ss -tn") + " state established '( dport = :"
                    + flow.port() + " )'", "", Network.TRAFFIC, false));
        }
        commands(lines);
    }

    /** Who an address is: the server of the session that owns it, with the address, or the address alone. */
    private String who(BridgeRead asked, String address) {
        if (asked.owns(address) || address.startsWith("127.") || address.equals("[::1]")) {
            return t("itself") + " (" + address + ")";
        }
        for (Map.Entry<String, BridgeRead> read : network.reads.entrySet()) {
            if (read.getValue().owns(address)) {
                return network.nameOf(read.getKey()) + " (" + address + ")";
            }
        }
        if (address.equals(network.pcSeen)) {
            return t("this PC") + " (" + address + ")";
        }
        return address;
    }

    private static String connections(long count) {
        return count == 1 ? t("1 connection") : t("{0} connections", count);
    }

    /** Of a list whose first ones are written, how many are not. */
    private void left(int all) {
        if (all > FIRST) {
            detail.getChildren().add(Parts.muted(t("and {0} more", all - FIRST)));
        }
    }

    private static Label section(String words) {
        Label label = new Label(words);
        label.getStyleClass().add("detail-section");
        return label;
    }

    private static Label red(String words) {
        Label label = KuboCard.line(words);
        Worn.style(label, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
        return label;
    }

    /** A command for the commands block: run as root, it is locked until root is on there. */
    private CommandLines.Line line(Server one, String command, String said, javafx.scene.paint.Color colour,
                                   boolean asRoot) {
        String locked = !live(one) ? t("not open") : asRoot && !elevated(one) ? t("needs root") : null;
        return new CommandLines.Line(one.name(), one, command, said == null ? "" : said, colour, asRoot, locked);
    }

    /** The commands behind what the panel shows, under it. */
    private void commands(List<CommandLines.Line> lines) {
        if (lines.isEmpty()) {
            return;
        }
        detail.getChildren().add(section(t("commands")));
        detail.getChildren().add(new CommandLines(lines, this::runLine));
    }

    /** Runs one line of a commands block on its server, as the journal records every command. */
    private void runLine(CommandLines.Line line, Consumer<CommandLines.Answer> answer) {
        if (!(line.at() instanceof Server one) || closed) {
            return;
        }
        if (preview || one.connection() == null) {
            answer.accept(new CommandLines.Answer("", false, 0));
            return;
        }
        RemoteRunner remote = runnerOf(one);
        begin(t("running on {0}", one.name()));
        worker.execute(() -> {
            CommandEntry entry;
            String problem = null;
            try {
                entry = line.root() ? remote.asRoot(line.command(), java.time.Duration.ofSeconds(20))
                        : remote.run(line.command(), java.time.Duration.ofSeconds(20));
            } catch (RuntimeException failed) {
                entry = null;
                problem = failed.getMessage();
            }
            CommandEntry done = entry;
            String why = problem;
            Platform.runLater(() -> {
                end();
                if (done == null) {
                    answer.accept(new CommandLines.Answer(why == null ? t("the server did not answer") : why, false,
                            0));
                    return;
                }
                String output = done.output() == null ? "" : done.output();
                if (!done.success() && done.error() != null && !done.error().isBlank()) {
                    output = output + (output.isBlank() ? "" : "\n") + done.error();
                }
                answer.accept(new CommandLines.Answer(output, done.success(),
                        done.duration() == null ? 0 : done.duration().toMillis()));
            });
        });
    }

    /** One bridge of a server, as a row that picks it. */
    private Region bridgeRow(Network.Joined joined) {
        Bridge.State now = joined.state();
        Label name = KuboCard.mono(joined.iface() + "  " + joined.nameA() + " ⇄ " + joined.nameB());
        Label state = KuboCard.line(Network.word(now));
        Worn.style(state, "-fx-text-fill: " + KuboCard.hex(Network.colour(now)) + ";");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(10, name, gap, state);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setCursor(javafx.scene.Cursor.HAND);
        row.setOnMouseClicked(event -> pick(joined.item()));
        return row;
    }

    /** A bridge: both its servers, what each opens to the other, how it answers, and its two actions. */
    private void drawBridge(Network.Joined joined) {
        if (joined == null) {
            return;
        }
        Bridge.State now = joined.state();
        HBox head = Parts.head(Network.colour(now), joined.iface(), Network.word(now));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        BridgePicture picture = new BridgePicture();
        picture.show(bridgeSide(joined, true), bridgeSide(joined, false), "udp " + joined.any().listen(),
                stage(now));
        detail.getChildren().add(picture);

        Bridge any = joined.any();
        FactTable facts = new FactTable();
        long seenAgo = ago(joined);
        facts.add(t("last answer"), seenAgo < 0 ? t("never") : age(seenAgo));
        facts.add(t("at boot"), any.survivesReboot() ? t("yes") : t("no"));
        facts.add(t("received"), com.kubo.ui.scope.Format.bytes(any.received()));
        facts.add(t("sent"), com.kubo.ui.scope.Format.bytes(any.sent()));
        facts.add("nftables", any.guarded() ? "kubo_" + joined.iface().replace('-', '_')
                : t("none"));
        if (!any.ufwRules().isEmpty()) {
            facts.add("ufw", String.valueOf(any.ufwRules().size()));
        }
        if (!any.made().isBlank()) {
            facts.add(t("made"), any.made().length() >= 10 ? any.made().substring(0, 10)
                    : any.made());
        }
        detail.getChildren().add(facts);

        List<String[]> said = bridgeTried.get(joined.iface());
        if (said != null) {
            VBox lines = new VBox(4);
            for (String[] line : said) {
                Label verdict = new Label(line[0].equals("ok") ? "[  OK  ]" : "[FAILED]");
                verdict.getStyleClass().add(line[0].equals("ok") ? "journal-ok" : "journal-error");
                verdict.setMinWidth(Region.USE_PREF_SIZE);
                HBox row = new HBox(10, verdict, KuboCard.line(line[1]));
                row.setAlignment(Pos.CENTER_LEFT);
                lines.getChildren().add(row);
            }
            detail.getChildren().add(lines);
        }

        FlowPane verbs = new FlowPane(10, 8);
        Button tryIt = KuboCard.small(bridgeTrying ? t("trying") : t("try"), () -> tryBridge(joined));
        tryIt.setDisable(bridgeTrying);
        verbs.getChildren().add(tryIt);
        String unreadable = joined.onA() == null ? joined.nameA() : joined.onB() == null && joined.b() != null
                ? joined.nameB() : null;
        if (unreadable != null) {
            verbs.getChildren().add(KuboCard.locked(t("remove"), t("turn root on in {0}", unreadable)));
        } else {
            verbs.getChildren().add(KuboCard.smallDanger(t("remove"), () -> removeBridge(joined)));
        }
        detail.getChildren().add(verbs);

        List<CommandLines.Line> lines = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            Server at = side == 0 ? joined.a() : joined.b();
            Bridge on = side == 0 ? joined.onA() : joined.onB();
            long nowThere = side == 0 ? joined.nowA() : joined.nowB();
            if (at == null || on == null) {
                continue;
            }
            String iface = joined.iface();
            boolean active = on.active().equals("active");
            lines.add(line(at, "systemctl is-active wg-quick@" + iface, on.active(), active
                    ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.terminal(KuboCard.RED), false));
            long heard = on.handshake() > 0 ? Math.max(0, nowThere - on.handshake()) : -1;
            lines.add(line(at, "wg show " + iface, heard < 0 ? t("never answered") : t("last answer {0}", age(heard)),
                    Network.colour(on.state(nowThere)), true));
            if (HOST.matcher(on.peerTunnel()).matches()) {
                lines.add(line(at, "ping -c 3 -W 2 " + on.peerTunnel(), "", KuboCard.LIGHT, false));
            }
            lines.add(line(at, "nft list table inet kubo_" + iface.replace('-', '_'), on.guarded() ? t("present")
                    : t("none"), on.guarded() ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.terminal(KuboCard.AMBER),
                    true));
            if (!on.ufwRules().isEmpty()) {
                lines.add(line(at, "ufw status | grep 'kubo " + iface + "'", t("{0} rules", on.ufwRules().size()),
                        KuboCard.LIGHT, true));
            }
        }
        commands(lines);
    }

    private BridgePicture.Side bridgeSide(Network.Joined joined, boolean first) {
        Bridge on = first ? joined.onA() : joined.onB();
        Bridge other = first ? joined.onB() : joined.onA();
        String name = first ? joined.nameA() : joined.nameB();
        if (on != null) {
            List<String> offers = on.offers().stream().map(String::valueOf).toList();
            String where = other != null ? other.endpointHost() : "";
            return new BridgePicture.Side(name, where, on.tunnel(), offers, "", true);
        }
        Bridge known = other;
        List<String> offers = known == null ? List.of() : known.peerOffers().stream().map(String::valueOf).toList();
        return new BridgePicture.Side(name, known == null ? "" : known.endpointHost(),
                known == null ? "" : known.peerTunnel(), offers, "", true);
    }

    private static BridgePicture.Stage stage(Bridge.State state) {
        return switch (state) {
            case LIVE -> BridgePicture.Stage.LIVE;
            case SILENT -> BridgePicture.Stage.SILENT;
            case DOWN -> BridgePicture.Stage.DOWN;
        };
    }

    /** Seconds since either side last heard the other, or -1 for never. */
    private static long ago(Network.Joined joined) {
        long best = -1;
        if (joined.onA() != null && joined.onA().handshake() > 0) {
            best = joined.nowA() - joined.onA().handshake();
        }
        if (joined.onB() != null && joined.onB().handshake() > 0) {
            long other = joined.nowB() - joined.onB().handshake();
            best = best < 0 ? other : Math.min(best, other);
        }
        return best < 0 ? -1 : Math.max(0, best);
    }

    private static String age(long seconds) {
        if (seconds < 60) {
            return t("{0} s ago", seconds);
        }
        if (seconds < 3600) {
            return t("{0} min ago", seconds / 60);
        }
        if (seconds < 86400) {
            return t("{0} h ago", seconds / 3600);
        }
        return t("{0} d ago", seconds / 86400);
    }

    private static String brief(String fingerprint) {
        return fingerprint.length() > 22 ? fingerprint.substring(0, 22) + "…" : fingerprint;
    }

    // Acting

    /** Opens the link card, to make a link. */
    public void link() {
        openCard(LinkCard.Purpose.MAKE, null);
    }

    /** The same, to a machine already picked elsewhere. */
    public void link(String host) {
        link();
        if (card != null && !host.isEmpty()) {
            card.to(host);
        }
    }

    private void openCard(LinkCard.Purpose purpose, Link link) {
        if (closed || (server.connection() == null && !preview)) {
            return;
        }
        if (card != null) {
            card.dispose();
        }
        Links read = server.links();
        Server session = link == null ? null : serverOf(link);
        card = new LinkCard(purpose, link, server.connection(), commands, links,
                read == null ? server.name() : read.hostname(), read == null ? "" : read.me(), store, worker,
                session, new LinkCard.Hands() {
                    @Override
                    public void close() {
                        if (card != null) {
                            card.dispose();
                            card = null;
                        }
                        hideOverlay();
                    }

                    @Override
                    public void changed(String name) {
                        tried.remove(name);
                        read();
                    }

                    @Override
                    public void open(String name) {
                        close();
                        Links now = server.links();
                        Server made = now == null ? null : serverOf(now.out(name));
                        if (made != null) {
                            show(made);
                        } else {
                            openOnceKnown = name;
                        }
                    }

                    @Override
                    public void pickFolder(PathPicker.Lister lister, String start, Consumer<String> chosen) {
                        PathPicker picker = new PathPicker(t("a folder it writes in"), PathKind.FOLDER, lister,
                                start, path -> {
                                    hideTop();
                                    chosen.accept(path);
                                }, ServersScope.this::hideTop);
                        showOnTop(picker);
                    }
                });
        showOverlay(card);
    }

    private void openPeer(boolean remove, Peer peer) {
        Links read = server.links();
        FileBrowser browser = new FileBrowser(server.connection(), commands);
        browser.setRootSession(server.root());
        PeerCard peerCard = new PeerCard(remove, peer, read == null ? server.name() : read.hostname(), runner, worker,
                new PeerCard.Hands() {
                    @Override
                    public void close() {
                        hideOverlay();
                    }

                    @Override
                    public void changed() {
                        read();
                    }

                    @Override
                    public void pickFolder(String start, Consumer<String> chosen) {
                        PathPicker picker = new PathPicker(t("a folder it writes in"), PathKind.FOLDER,
                                (path, done) -> worker.execute(() -> {
                                    DirectoryListing listing;
                                    try {
                                        listing = browser.list(path);
                                    } catch (RuntimeException failed) {
                                        listing = DirectoryListing.failed(path, failed.getMessage() == null
                                                ? "unreadable" : failed.getMessage());
                                    }
                                    DirectoryListing answer = listing;
                                    Platform.runLater(() -> done.accept(answer));
                                }), start, path -> {
                                    hideTop();
                                    chosen.accept(path);
                                }, ServersScope.this::hideTop);
                        showOnTop(picker);
                    }
                });
        showOverlay(peerCard);
    }

    /** Shows a server of the session in the main window, opening it through this one first when it is not. */
    private void show(Server one) {
        for (Window window : Window.getWindows()) {
            if (Servers.isMain(window) && window instanceof Stage stage) {
                stage.toFront();
            }
        }
        Servers.show(one);
    }

    private void tryAll() {
        if (trying || closed) {
            return;
        }
        trying = true;
        begin(t("trying the links"));
        drawDetail();
        worker.execute(() -> {
            List<LinkService.Said> said;
            String trouble = null;
            try {
                said = links.tryAll();
            } catch (RuntimeException failed) {
                said = List.of();
                trouble = failed.getMessage();
            }
            List<LinkService.Said> answers = said;
            String problem = trouble;
            Platform.runLater(() -> {
                trying = false;
                end();
                if (closed) {
                    return;
                }
                if (problem != null) {
                    notice(Parts.lower(problem), true);
                }
                int good = 0;
                int bad = 0;
                for (LinkService.Said one : answers) {
                    if (one.kind().equals("TRY")) {
                        boolean ok = one.field(1).equals("ok");
                        tried.put(one.field(0), ok);
                        if (ok) {
                            good++;
                        } else {
                            bad++;
                        }
                    }
                }
                if (problem == null) {
                    notice(bad == 0 ? t("{0} reached", good) : t("{0} reached, {1} not", good, bad), bad > 0);
                }
                draw();
            });
        });
    }

    private void restrictKey(Link link) {
        Links read = server.links();
        boolean asRoot = read != null && !link.owner().equals(read.me());
        begin(t("keeping it to its owner"));
        worker.execute(() -> {
            CommandEntry entry;
            try {
                String command = "chmod 600 " + ShellQuote.quote(link.dir() + "/key");
                entry = asRoot ? runner.asRoot(command, java.time.Duration.ofSeconds(15))
                        : runner.run(command, java.time.Duration.ofSeconds(15));
            } catch (RuntimeException failed) {
                entry = null;
            }
            CommandEntry done = entry;
            Platform.runLater(() -> {
                end();
                boolean ok = done != null && done.success();
                notice(ok ? t("only its owner can read it now") : done == null || !done.ran()
                        ? t("the server did not answer") : done.error().isBlank()
                        ? t("it said no (exit {0})", done.exitCode())
                        : Parts.lower(done.error().strip().lines().findFirst().orElse("")), !ok);
                read();
            });
        });
    }

    // Bridges

    /** The bridges of a server, through its session; null when it has none. */
    private BridgeService bridgeService(Server one) {
        return one == null || one.connection() == null ? null : new BridgeService(runnerOf(one));
    }

    /** True when a server is open in the session; in the previews, when it is said to be. */
    private boolean live(Server one) {
        return one.open() || preview && one.state() == Server.State.OPEN;
    }

    /** True when root is in force on a server open in the session. */
    private boolean elevated(Server one) {
        if (rootForPreview.contains(one)) {
            return true;
        }
        if (one == server) {
            return runner.elevated();
        }
        return one.open() && one.connection() != null && one.root() != null && one.root().isElevated();
    }

    /**
     * Reads the bridges of every open server where root is in force, one after the other. A server open without root
     * keeps its bridges unknown, and says so.
     */
    private void readBridges() {
        readBridges(false);
    }

    /**
     * Reads every open server, one after the other: as root where root is on, else as the account, whose firewall
     * and bridges then stay unknown and are said to.
     *
     * @param again true for the reading that keeps the map current: what "try" said stays
     */
    private void readBridges(boolean again) {
        if (bridgesReading || closed || preview) {
            return;
        }
        Map<Server, RemoteRunner> runners = new LinkedHashMap<>();
        for (Server one : everyone()) {
            if (Lookout.wire(one) != null) {
                runners.put(one, runnerOf(one));
            }
        }
        if (!again) {
            bridgeTried.clear();
        }
        if (runners.isEmpty()) {
            bridgeReads.clear();
            bridgeTroubles.clear();
            bridgesRead = true;
            draw();
            return;
        }
        bridgesReading = true;
        // Root may come or go on a server while it is read: then it is read again at once.
        Map<Server, Boolean> rootAtStart = new HashMap<>();
        runners.keySet().forEach(one -> rootAtStart.put(one, elevated(one)));
        begin(t("reading the servers"));
        worker.execute(() -> {
            Map<Server, BridgeRead> found = new LinkedHashMap<>();
            Map<Server, String> troubles = new LinkedHashMap<>();
            for (Map.Entry<Server, RemoteRunner> one : runners.entrySet()) {
                try {
                    found.put(one.getKey(), new BridgeService(one.getValue()).look());
                } catch (RuntimeException failed) {
                    troubles.put(one.getKey(), failed.getMessage() == null ? t("the server did not answer")
                            : failed.getMessage());
                }
            }
            Platform.runLater(() -> {
                bridgesReading = false;
                end();
                if (closed) {
                    return;
                }
                bridgeReads.clear();
                bridgeReads.putAll(found);
                bridgeTroubles.clear();
                bridgeTroubles.putAll(troubles);
                bridgesRead = true;
                draw();
                if (rootAtStart.entrySet().stream().anyMatch(one -> Lookout.wire(one.getKey()) != null
                        && elevated(one.getKey()) != one.getValue())) {
                    readBridges(true);
                }
            });
        });
    }

    /** A server opened, closed, or root came or went on one: the bridges are read again. */
    private void bridgesStale() {
        if (closed || preview || bridgesReading || !bridgesRead) {
            return;
        }
        boolean gone = bridgeReads.entrySet().stream().anyMatch(read ->
                Lookout.wire(read.getKey()) == null || read.getValue().root() != elevated(read.getKey()));
        boolean added = everyone().stream().anyMatch(one -> Lookout.wire(one) != null && !bridgeReads.containsKey(one)
                && !bridgeTroubles.containsKey(one));
        if (gone || added) {
            readBridges();
        }
    }

    /** Opens the card that builds a bridge from this server. */
    void newBridge() {
        newBridge(server, null);
    }

    /** Opens the card that builds a bridge, with these two servers picked when they can be. */
    private void newBridge(Server first, Server second) {
        if (closed || (server.connection() == null && !preview)) {
            return;
        }
        if (bridgeCard != null) {
            bridgeCard.dispose();
        }
        List<BridgeCard.Candidate> candidates = new ArrayList<>();
        for (Server one : Servers.others()) {
            if (one.connection() == null && !preview) {
                continue;
            }
            String locked = !live(one) ? t("not open") : !elevated(one) ? t("needs root") : null;
            BridgeService service = bridgeService(one);
            String fallback = one.connection() == null ? one.name() : one.connection().target().host();
            candidates.add(new BridgeCard.Candidate(one, service, fallback, locked));
        }
        Server other = second;
        if (other == null) {
            other = Servers.others().stream().filter(one -> one != first && elevated(one)).findFirst().orElse(null);
        }
        bridgeCard = new BridgeCard(candidates, first, other, worker, new BridgeCard.Hands() {
            @Override
            public void close() {
                if (bridgeCard != null) {
                    bridgeCard.dispose();
                    bridgeCard = null;
                }
                hideOverlay();
            }

            @Override
            public void made(String iface, Server a, Server b) {
                close();
                Network now = network;
                String idA = now.idOf(a);
                String idB = now.idOf(b);
                picked = new ServersMap.Bridged(iface, idA, idB);
                readBridges();
            }
        });
        showOverlay(bridgeCard);
    }

    /** Tries a bridge from each side that can be read: the other side answers, offered ports open, 22 shut. */
    private void tryBridge(Network.Joined joined) {
        if (bridgeTrying || closed) {
            return;
        }
        bridgeTrying = true;
        begin(t("trying {0}", joined.iface()));
        drawDetail();
        List<Object[]> sides = new ArrayList<>();
        if (joined.onA() != null) {
            sides.add(new Object[]{joined.nameA(), joined.nameB(), bridgeService(joined.a()),
                    joined.onA()});
        }
        if (joined.onB() != null && joined.b() != null) {
            sides.add(new Object[]{joined.nameB(), joined.nameA(), bridgeService(joined.b()),
                    joined.onB()});
        }
        worker.execute(() -> {
            List<String[]> said = new ArrayList<>();
            for (Object[] side : sides) {
                String from = (String) side[0];
                String to = (String) side[1];
                BridgeService service = (BridgeService) side[2];
                Bridge bridge = (Bridge) side[3];
                List<Integer> shut = bridge.peerOffers().contains(22) ? List.of() : List.of(22);
                try {
                    BridgeService.Check check = service.check(bridge.iface(), bridge.peerTunnel(),
                            bridge.peerOffers(), shut);
                    said.add(new String[]{check.answers() ? "ok" : "no", t("{0} reaches {1}", from, to)
                            + (check.answers() ? "  ·  " + check.ping() + " ms" : "")});
                    check.open().forEach((port, open) -> said.add(new String[]{open ? "ok" : "no",
                            t("{0} reaches {1}:{2}", from, to, String.valueOf(port))}));
                    check.guarded().forEach((port, open) -> said.add(new String[]{open ? "no" : "ok",
                            t("{0}:{1} stays shut", to, String.valueOf(port))}));
                } catch (RuntimeException failed) {
                    said.add(new String[]{"no", from + "  ·  " + Parts.lower(failed.getMessage() == null
                            ? t("the server did not answer") : failed.getMessage())});
                }
            }
            Platform.runLater(() -> {
                bridgeTrying = false;
                end();
                if (closed) {
                    return;
                }
                boolean good = said.stream().allMatch(line -> line[0].equals("ok"));
                notice(good ? t("{0} answers", joined.iface()) : t("{0} does not answer as it should",
                        joined.iface()), !good);
                readBridges();
                bridgeTried.put(joined.iface(), said);
                drawDetail();
            });
        });
    }

    /** Asks, then takes a bridge away on both its servers: interface, unit, conf, key and firewall rules. */
    private void removeBridge(Network.Joined joined) {
        List<BridgeMaker.Side> sides = new ArrayList<>();
        if (joined.a() != null && joined.onA() != null) {
            sides.add(new BridgeMaker.Side(joined.nameA(), bridgeService(joined.a()), "", List.of()));
        }
        if (joined.b() != null && joined.onB() != null) {
            sides.add(new BridgeMaker.Side(joined.nameB(), bridgeService(joined.b()), "", List.of()));
        }
        BridgePicture picture = new BridgePicture();
        picture.show(bridgeSide(joined, true), bridgeSide(joined, false), "udp " + joined.any().listen(),
                BridgePicture.Stage.CUT);
        com.kubo.ui.ConfirmCard confirm = new com.kubo.ui.ConfirmCard(Glyph.Kind.TRASH,
                t("remove {0}?", joined.iface()), t("{0} and {1} no longer reach each other through it",
                joined.nameA(), joined.nameB()), null, t("remove the bridge"), true, done -> {
                    begin(t("removing {0}", joined.iface()));
                    worker.execute(() -> {
                        List<String> left = new ArrayList<>();
                        boolean all = BridgeMaker.remove(joined.iface(), sides, (step, side, ok, detail) -> {
                            if (!ok) {
                                left.add(side);
                            }
                        });
                        Platform.runLater(() -> {
                            end();
                            done.accept(all ? null : t("left on {0}", String.join(", ", left)));
                            if (all) {
                                hideOverlay();
                                notice(t("{0} taken away", joined.iface()), false);
                                picked = null;
                            }
                            readBridges();
                        });
                    });
                }, this::hideOverlay);
        confirm.setMark(t("bridge"));
        confirm.pin(picture);
        confirm.setPrefWidth(Math.max(confirm.getPrefWidth(), 580));
        showOverlay(confirm);
    }

    // Who enters where

    private VBox trustPage() {
        HBox stats = new HBox(10, waysStat, rootStat, strangerStat);
        ScrollPane scroll = new ScrollPane(trustBox);
        scroll.getStyleClass().add("track-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        trustBox.setPadding(new Insets(14, 8, 10, 4));
        Tile mapTile = new Tile(t("who enters where"), scroll).accent("tile-cyan");
        mapTile.setMinWidth(480);
        HBox.setHgrow(mapTile, Priority.ALWAYS);
        ScrollPane detailScroll = new ScrollPane(trustDetail);
        detailScroll.setFitToWidth(true);
        detailScroll.getStyleClass().add("track-scroll");
        detailScroll.setMinHeight(0);
        Tile detailTile = new Tile(t("picked"), detailScroll).accent("tile-violet");
        detailTile.setMinWidth(330);
        detailTile.setPrefWidth(420);
        detailTile.setMaxWidth(500);
        HBox board = new HBox(18, mapTile, detailTile);
        VBox.setVgrow(board, Priority.ALWAYS);
        board.setMinHeight(0);
        trustNotes.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, stats, trustNotes, board);
        page.getStyleClass().addAll("home-body", "tiles");
        return page;
    }

    private void showTrust(boolean on) {
        trustShown = on;
        light(on ? trustTab : linksTab, linksTab, trustTab);
        setBody(on ? trustPage : linksPage);
        if (on) {
            if (graph == null && !preview) {
                readTrust();
            }
            drawTrust();
        } else {
            draw();
        }
    }

    /** A server opened or closed while the map shows: it is read again when what it shows is no longer so. */
    private void trustStale() {
        if (graph == null || trustReading || closed || preview) {
            return;
        }
        boolean differs = false;
        for (Map.Entry<String, Server> one : placeServers.entrySet()) {
            TrustGraph.Place place = graph.place(one.getKey());
            if (place != null && (place.read() != null) != one.getValue().open()) {
                differs = true;
            }
        }
        boolean newOpen = Servers.others().stream().anyMatch(one -> one.open() && !placeServers.containsValue(one));
        if (differs || newOpen) {
            if (trustShown) {
                readTrust();
            } else {
                graph = null;
            }
        }
    }

    /**
     * Reads every open server of the session, one after the other, and this PC's keys, then matches the doors to
     * the keys. Each server is read as root when root is on there.
     */
    private void readTrust() {
        if (trustReading || closed) {
            return;
        }
        trustReading = true;
        begin(t("reading keys and doors"));
        List<Server> all = List.copyOf(Servers.others());
        worker.execute(() -> {
            List<TrustGraph.Place> places = new ArrayList<>();
            Map<String, Server> ids = new LinkedHashMap<>();
            String pcKey = "";
            for (int i = 0; i < all.size(); i++) {
                Server one = all.get(i);
                String id = "s" + i;
                ids.put(id, one);
                ServerConnection connection = one.connection();
                CommandService journal = one == server ? commands : one.commands();
                if (!one.open() || connection == null || journal == null) {
                    places.add(new TrustGraph.Place(id, one.name(), false, null, List.of(), "", "",
                            one.state() == Server.State.FAILED ? "unreachable" : "not open"));
                    continue;
                }
                String account = connection.target().username();
                String key = connection.keyFingerprint().orElse("");
                if (one.via() == null) {
                    pcKey = key;
                }
                ServerTrust read = null;
                String state = "";
                try {
                    RemoteRunner there = one == server ? runner
                            : new RemoteRunner(connection, journal, one.root(), CommandService.Origin.LINKS);
                    read = new TrustService(there).read();
                } catch (RuntimeException failed) {
                    state = "did not answer";
                }
                String name = read != null && !read.hostname().isBlank() ? read.hostname() : one.name();
                places.add(new TrustGraph.Place(id, name, false, read, List.of(), account, key, state));
            }
            List<com.kubo.keys.KeyRing.Entry> ring;
            try {
                ring = com.kubo.keys.KeyRing.standard().list();
            } catch (RuntimeException unreadable) {
                ring = List.of();
            }
            List<Held> pc = PcKeys.read(java.nio.file.Path.of(System.getProperty("user.home"), ".ssh"), ring, pcKey,
                    "");
            places.add(0, TrustGraph.Place.pc(pc));
            TrustGraph made = TrustGraph.of(places);
            Platform.runLater(() -> {
                trustReading = false;
                end();
                if (closed) {
                    return;
                }
                placeServers.clear();
                placeServers.putAll(ids);
                graph = made;
                trustPicked = refindTrust(made, trustPicked);
                drawTrust();
            });
        });
    }

    private static TrustMap.Item refindTrust(TrustGraph read, TrustMap.Item was) {
        if (was instanceof TrustMap.Keys keys) {
            return read.holders().stream().filter(holder -> holder.id().equals(keys.holder().id())).findFirst()
                    .map(TrustMap.Keys::new).orElse(null);
        }
        if (was instanceof TrustMap.Doors doors) {
            return read.entries().stream().filter(entry -> entry.id().equals(doors.entry().id())).findFirst()
                    .map(TrustMap.Doors::new).orElse(null);
        }
        return null;
    }

    /** Opens a server of the map that is not open: once it is, the map reads it again by itself. */
    private void openPlace(String id) {
        Server there = placeServers.get(id);
        if (there != null && !preview && !closed) {
            Servers.open(there, opened -> { });
        }
    }

    private void pickTrust(TrustMap.Item item) {
        boolean same = trustPicked != null && item != null && item.getClass() == trustPicked.getClass()
                && idOf(item).equals(idOf(trustPicked));
        trustPicked = same ? null : item;
        drawTrust();
    }

    private static String idOf(TrustMap.Item item) {
        return item instanceof TrustMap.Keys keys ? keys.holder().id()
                : ((TrustMap.Doors) item).entry().id();
    }

    private String placeName(String id) {
        TrustGraph.Place place = graph == null ? null : graph.place(id);
        if (place == null) {
            return id;
        }
        return place.pc() ? t("this PC") : place.name();
    }

    private void drawTrust() {
        trustBox.getChildren().clear();
        drawTrustStats();
        drawTrustNotes();
        if (graph == null) {
            trustBox.getChildren().add(com.kubo.ui.Pulse.waiting(t("reading keys and doors")));
            trustDetail.getChildren().clear();
            return;
        }
        trustMap.show(graph, this::placeName, trustPicked);
        trustBox.getChildren().add(trustMap);
        drawTrustDetail();
        if (trustShown) {
            long servers = graph.places().stream().filter(place -> place.read() != null).count();
            setFacts(servers == 1 ? t("1 server read") : t("{0} servers read", servers));
            int doors = graph.entries().stream().mapToInt(entry -> entry.doors().size()).sum();
            setTally(doors == 1 ? t("1 door") : t("{0} doors", doors));
        }
    }

    private void drawTrustStats() {
        if (graph == null) {
            waysStat.set("—", true);
            rootStat.set("—", true);
            strangerStat.set("—", true);
            return;
        }
        waysStat.set(graph.ways().stream().filter(TrustGraph.Way::open).count());
        rootStat.set(graph.rootWays());
        strangerStat.set(graph.holders().stream().filter(holder -> holder.kind() == TrustGraph.Kind.STRANGER)
                .count());
    }

    /** The servers read without root, whose other accounts stay unknown, and what this one can do about it. */
    private void drawTrustNotes() {
        if (com.kubo.ui.Steady.waits(this::drawTrustNotes, trustNotes)) {
            return;
        }
        trustNotes.getChildren().clear();
        if (graph == null) {
            Parts.show(trustNotes, false);
            return;
        }
        List<String> partly = new ArrayList<>();
        List<String> noKeygen = new ArrayList<>();
        for (TrustGraph.Place place : graph.places()) {
            ServerTrust read = place.read();
            if (read == null) {
                continue;
            }
            if (!read.root() && (!read.shut().isEmpty() || !read.closed().isEmpty())) {
                partly.add(place.name());
            }
            if (!read.keygen()) {
                noKeygen.add(place.name());
            }
        }
        if (!partly.isEmpty()) {
            Label words = KuboCard.line(t("other accounts of {0}", String.join(", ", partly)));
            HBox row = new HBox(12, Glyph.of(Glyph.Kind.LOCK, 13, KuboCard.terminal(KuboCard.AMBER)),
                    KuboCard.pill(t("needs root"), KuboCard.AMBER), words);
            row.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(words, Priority.ALWAYS);
            if (!runner.elevated() && partly.contains(placeNameOf(server))) {
                row.getChildren().add(askRoot());
            }
            trustNotes.getChildren().add(row);
        }
        if (!noKeygen.isEmpty()) {
            Label words = KuboCard.line(String.join(", ", noKeygen));
            HBox row = new HBox(12, KuboCard.pill(t("ssh-keygen missing"), KuboCard.AMBER), words);
            row.setAlignment(Pos.CENTER_LEFT);
            trustNotes.getChildren().add(row);
        }
        Parts.show(trustNotes, !trustNotes.getChildren().isEmpty());
    }

    private String placeNameOf(Server one) {
        for (Map.Entry<String, Server> entry : placeServers.entrySet()) {
            if (entry.getValue() == one) {
                return placeName(entry.getKey());
            }
        }
        return one.name();
    }

    private void drawTrustDetail() {
        if (graph != null && com.kubo.ui.Steady.waits(this::drawTrustDetail, trustDetail)) {
            return;
        }
        trustDetail.getChildren().clear();
        if (graph == null) {
            return;
        }
        if (trustPicked == null) {
            trustDetail.getChildren().add(Parts.muted(graph.holders().isEmpty() ? "" : t("nothing picked")));
            return;
        }
        if (trustPicked instanceof TrustMap.Doors doors) {
            drawDoors(doors.entry());
        } else if (trustPicked instanceof TrustMap.Keys keys) {
            drawKeys(keys.holder());
        }
    }

    /** What to call whoever holds a key, with where. */
    private String holderName(TrustGraph.Holder holder) {
        return switch (holder.kind()) {
            case PC -> holder.name() + " · " + t("this PC");
            case ACCOUNT -> holder.name() + "@" + placeName(holder.place());
            case STRANGER -> holder.name();
        };
    }

    /** An account's doors: who comes in through each, what it may do there, and a way to close each one. */
    private void drawDoors(TrustGraph.Entry entry) {
        String where = placeName(entry.place());
        String power = TrustMap.word(entry.power());
        HBox head = Parts.head(TrustMap.colour(entry.power()), entry.account() + "@" + where,
                power.isEmpty() ? t("ordinary account") : power);
        head.setPadding(Insets.EMPTY);
        trustDetail.getChildren().add(head);

        List<TrustGraph.Way> ways = graph.into(entry);
        List<DoorPicture.Source> sources = ways.stream().map(way -> new DoorPicture.Source(holderName(way.from()),
                way.from().kind() == TrustGraph.Kind.STRANGER, false)).toList();
        String shut = ways.isEmpty() || ways.stream().anyMatch(TrustGraph.Way::open) ? "" : ways.get(0).shut();
        TrustGraph.Place place = graph.place(entry.place());
        boolean sshdRead = place != null && place.read() != null && place.read().gate().read();
        trustDetail.getChildren().add(new DoorPicture(sources, entry.account(), where, entry.power(),
                sshdRead ? shut : null));

        FlowPane facts = new FlowPane(8, 6);
        facts.getChildren().add(KuboCard.fact(t("doors"), String.valueOf(entry.doors().size())));
        if (!sshdRead) {
            facts.getChildren().add(KuboCard.fact("sshd", t("needs root")));
        } else if (place.read().gate().fromCommand()) {
            facts.getChildren().add(KuboCard.fact("sshd", t("also asks a command")));
        }
        trustDetail.getChildren().add(facts);

        for (Door door : entry.doors()) {
            trustDetail.getChildren().add(doorRow(entry, door));
        }

        FlowPane verbs = new FlowPane(10, 8);
        Server there = placeServers.get(entry.place());
        Button file = KuboCard.smallQuiet(t("show the file"), () -> showFile(there, entry.doors().get(0).file()));
        file.setDisable(there == null || !there.open() || entry.doors().isEmpty());
        Button accounts = KuboCard.smallQuiet(t("accounts"), () -> {
            if (there != null) {
                Servers.open(there, opened -> opened.openScreen("users"));
            }
        });
        accounts.setDisable(there == null);
        verbs.getChildren().addAll(file, accounts);
        trustDetail.getChildren().add(verbs);
    }

    /** One door: who holds its key, what its options keep it to, and its close button. */
    private Region doorRow(TrustGraph.Entry entry, Door door) {
        List<TrustGraph.Holder> holders = graph.holdersOf(door, entry.place());
        String who = holders.isEmpty() ? t("nobody known") + " · " + door.key().label()
                : String.join(", ", holders.stream().map(this::holderName).toList());
        Label name = KuboCard.mono(who);
        if (holders.isEmpty()) {
            Worn.style(name, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
        }
        List<String> said = new ArrayList<>();
        said.add(TrustMap.brief(door.key().type(), door.fingerprint()));
        if (!door.from().isEmpty()) {
            said.add(t("only from {0}", door.from()));
        }
        if (!door.command().isEmpty()) {
            said.add(t("runs only {0}", door.command()));
        }
        if (door.restricted()) {
            said.add(t("no tunnels"));
        }
        said.add(t("line {0}", door.key().line() + 1));
        Label under = KuboCard.line(String.join("  ·  ", said));
        VBox words = new VBox(2, name, under);
        HBox.setHgrow(words, Priority.ALWAYS);
        words.setMinWidth(0);
        HBox row = new HBox(10, words);
        row.setAlignment(Pos.CENTER_LEFT);
        if (graph.sessionDoor(door, entry.place())) {
            row.getChildren().add(KuboCard.pill(t("this session"), KuboCard.GREEN));
        } else {
            Button close = KuboCard.smallDanger(t("close"), () -> closeDoors(entry, List.of(door), who));
            row.getChildren().add(close);
        }
        return row;
    }

    /** Whoever holds keys: each key, where it opens, and what can be done about it. */
    private void drawKeys(TrustGraph.Holder holder) {
        com.kubo.trust.Power reach = TrustMap.reach(graph, holder);
        String state = switch (holder.kind()) {
            case PC -> t("this PC");
            case ACCOUNT -> placeName(holder.place());
            case STRANGER -> t("held by nobody known");
        };
        HBox head = Parts.head(reach == null ? KuboCard.GREY : TrustMap.colour(reach),
                holder.kind() == TrustGraph.Kind.ACCOUNT ? holder.name() + "@" + placeName(holder.place())
                        : holder.name(), state);
        head.setPadding(Insets.EMPTY);
        trustDetail.getChildren().add(head);

        if (holder.kind() == TrustGraph.Kind.STRANGER) {
            trustDetail.getChildren().add(KuboCard.mono(holder.fingerprint()));
        }
        Server there = placeServers.get(holder.place());
        for (Held key : holder.keys()) {
            trustDetail.getChildren().add(keyRow(holder, key, there));
        }

        Label opens = KuboCard.line(t("opens"));
        opens.getStyleClass().add("jv-count");
        trustDetail.getChildren().add(opens);
        for (TrustGraph.Way way : graph.from(holder)) {
            trustDetail.getChildren().add(wayRow(holder, way));
        }
    }

    private Region keyRow(TrustGraph.Holder holder, Held key, Server there) {
        Label name = KuboCard.mono(key.label());
        List<String> said = new ArrayList<>();
        said.add(TrustMap.brief(key.type(), key.fingerprint()));
        said.add(key.sealed() ? t("passphrase") : t("no passphrase"));
        if (key.link()) {
            said.add(t("Kubo link"));
        }
        Label under = KuboCard.line(String.join("  ·  ", said));
        Tips.later(under, key.file());
        VBox words = new VBox(2, name, under);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(10, words);
        row.setAlignment(Pos.CENTER_LEFT);
        if (key.exposed()) {
            Label exposed = KuboCard.pill(t("key exposed"), KuboCard.RED);
            Button keep = KuboCard.small(t("keep it to its owner"), () -> keepToOwner(holder, key, there));
            keep.setDisable(there == null || !there.open());
            row.getChildren().addAll(exposed, keep);
        }
        if (holder.kind() == TrustGraph.Kind.ACCOUNT) {
            Button show = KuboCard.smallQuiet(t("show"), () -> showFile(there, key.file()));
            show.setDisable(there == null || !there.open());
            row.getChildren().add(show);
        }
        return row;
    }

    private Region wayRow(TrustGraph.Holder holder, TrustGraph.Way way) {
        TrustGraph.Entry entry = way.to();
        Label name = KuboCard.mono(entry.account() + "@" + placeName(entry.place()));
        String power = TrustMap.word(entry.power());
        Label reach = KuboCard.line(power.isEmpty() ? t("ordinary account") : power);
        Worn.style(reach, "-fx-text-fill: " + KuboCard.hex(TrustMap.colour(entry.power())) + ";");
        HBox top = new HBox(10, name, reach);
        top.setAlignment(Pos.BASELINE_LEFT);
        VBox words = new VBox(2, top);
        if (!way.open()) {
            Label shut = KuboCard.line(t(way.shut()));
            Worn.style(shut, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
            words.getChildren().add(shut);
        }
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(10, words);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean session = way.doors().stream().anyMatch(door -> graph.sessionDoor(door, entry.place()));
        if (session) {
            row.getChildren().add(KuboCard.pill(t("this session"), KuboCard.GREEN));
        } else {
            row.getChildren().add(KuboCard.smallDanger(t("close"),
                    () -> closeDoors(entry, way.doors(), holderName(holder))));
        }
        return row;
    }

    private void showFile(Server there, String path) {
        if (there == null || path == null || path.isEmpty()) {
            return;
        }
        Servers.open(there, opened -> {
            if (opened.connection() != null && opened.commands() != null) {
                com.kubo.ui.files.FilesWindow.reveal(opened.connection(), opened.commands(), opened.root(), path,
                        false);
            }
        });
    }

    /** The runner of a server of the map: this screen's own for this server. */
    private RemoteRunner runnerOf(Server there) {
        if (there == server) {
            return runner;
        }
        if (!there.open()) {
            return new RemoteRunner(there.lent(), lookout.journal(there), null, CommandService.Origin.LINKS);
        }
        CommandService journal = there.commands() == null ? commands : there.commands();
        return new RemoteRunner(there.connection(), journal, there.root(), CommandService.Origin.LINKS);
    }

    /**
     * Asks before taking doors out of their file. The session's own door is refused: a server reached over SSH
     * alone has no other way back in.
     */
    private void closeDoors(TrustGraph.Entry entry, List<Door> doors, String who) {
        Server there = placeServers.get(entry.place());
        if (there == null || !there.open() || there.connection() == null) {
            notice(t("not open"), true);
            return;
        }
        if (doors.stream().anyMatch(door -> graph.sessionDoor(door, entry.place()))) {
            notice(t("this session signed in with this key"), true);
            return;
        }
        RemoteRunner remote = runnerOf(there);
        boolean own = entry.account().equals(there.connection().target().username()) && !remote.elevated();
        if (!own && !remote.elevated()) {
            if (there == server) {
                notice(t("needs root"), true);
            } else {
                notice(t("turn root on in {0}", placeName(entry.place())), true);
            }
            return;
        }
        closeCard(entry, doors, who, remote, own);
    }

    /** The card that asks before closing, with the account's doors drawn as they will be. */
    private void closeCard(TrustGraph.Entry entry, List<Door> doors, String who, RemoteRunner remote, boolean own) {
        String where = placeName(entry.place());
        List<DoorPicture.Source> sources = new ArrayList<>();
        for (TrustGraph.Way way : graph.into(entry)) {
            boolean closing = way.doors().stream().allMatch(doors::contains);
            sources.add(new DoorPicture.Source(holderName(way.from()),
                    way.from().kind() == TrustGraph.Kind.STRANGER, closing));
        }
        com.kubo.ui.ConfirmCard card = new com.kubo.ui.ConfirmCard(Glyph.Kind.LOCK, t("close this door?"),
                t("{0} no longer signs in as {1} on {2}", who, entry.account(), where), null, t("close the door"), true,
                done -> {
                    begin(t("closing the door"));
                    worker.execute(() -> {
                        String trouble = null;
                        try {
                            TrustService service = new TrustService(remote);
                            for (Door door : doors) {
                                service.close(door, own);
                            }
                        } catch (RuntimeException failed) {
                            trouble = failed.getMessage() == null ? t("the server did not answer")
                                    : failed.getMessage();
                        }
                        String outcome = trouble;
                        Platform.runLater(() -> {
                            end();
                            done.accept(outcome);
                            if (outcome == null) {
                                hideOverlay();
                                notice(t("door closed"), false);
                                readTrust();
                            }
                        });
                    });
                }, this::hideOverlay);
        card.setMark(t("door"));
        card.pin(new DoorPicture(sources, entry.account(), where, entry.power(), null));
        card.setPrefWidth(Math.max(card.getPrefWidth(), 580));
        showOverlay(card);
    }

    private void keepToOwner(TrustGraph.Holder holder, Held key, Server there) {
        if (there == null || !there.open() || there.connection() == null) {
            return;
        }
        RemoteRunner remote = runnerOf(there);
        boolean own = holder.name().equals(there.connection().target().username()) && !remote.elevated();
        if (!own && !remote.elevated()) {
            notice(there == server ? t("needs root") : t("turn root on in {0}", placeName(holder.place())), true);
            return;
        }
        begin(t("keeping it to its owner"));
        worker.execute(() -> {
            String trouble = null;
            try {
                new TrustService(remote).keepToOwner(key, own);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String outcome = trouble;
            Platform.runLater(() -> {
                end();
                notice(outcome == null ? t("only its owner can read it now") : Parts.lower(outcome), outcome != null);
                readTrust();
            });
        });
    }

    // Previews

    /** Only for the previews: links as if read, one picked, and how the open ones stand. */
    void showForPreview(Links read, String pickedName, Map<String, Boolean> tries) {
        tried.putAll(tries);
        server.setLinks(read);
        if (pickedName != null) {
            Link link = read.out(pickedName);
            if (link != null) {
                picked = new ServersMap.Out(link);
            } else {
                read.in().stream().filter(peer -> peer.account().equals(pickedName)).findFirst()
                        .ifPresent(peer -> picked = new ServersMap.In(peer));
            }
        }
        draw();
    }

    /** Only for the previews: bridges as if read on these servers, root in force on each. */
    void showBridgesForPreview(Map<Server, BridgeRead> reads) {
        preview = true;
        rootForPreview.addAll(reads.keySet());
        bridgeReads.clear();
        bridgeReads.putAll(reads);
        bridgesRead = true;
        map.freeze(2.15);
        draw();
        // What the screen sent, as the commands tile lists it.
        String[][] sent = {{"web-01", "sh -s  # kubo links: read", "42"}, {"web-01", "sh -s  # kubo bridge read", "180"},
                {"db-01", "sh -s  # kubo bridge read", "212"}, {"db-01", "wg show wg-kubo0", "9"}};
        for (String[] one : sent) {
            Server at = Servers.others().stream().filter(s -> s.name().equals(one[0])).findFirst().orElse(server);
            told(at, new CommandEntry(java.time.Instant.parse("2026-12-08T09:20:00Z"), one[1],
                    one[1].contains("bridge") || one[1].startsWith("wg"), 0, "", "",
                    java.time.Duration.ofMillis(Long.parseLong(one[2]))));
        }
    }

    /** Only for the previews: how each server is doing, as if read. */
    Lookout lookoutForPreview() {
        return lookout;
    }

    /** Only for the previews: drawn again after the lookout was told something, scrolled this far. */
    void drawForPreview(double scroll) {
        preview = true;
        map.freeze(2.15);
        draw();
        map.scrollForPreview(scroll);
    }

    /**
     * Only for the previews: picks a server by its name, what it does ("web-01/DATA"), several servers ("web-01+web-02"),
     * what one calls on many ("mon-01>"), a bridge by its interface, or a link by its name.
     */
    void pickForPreview(String what) {
        picked = null;
        if (what.contains("+") || what.endsWith(">")) {
            List<String> named = java.util.Arrays.stream(what.replace(">", "").split("\\+")).map(name -> network.servers
                    .entrySet().stream().filter(one -> one.getValue().name().equals(name)).findFirst().orElseThrow()
                    .getKey()).toList();
            picked = what.endsWith(">") ? new ServersMap.Calls(named) : new ServersMap.Group(named);
            draw();
            return;
        }
        if (what.startsWith("flow:")) {
            int port = Integer.parseInt(what.substring(5));
            network.flows.stream().filter(flow -> flow.port() == port).findFirst()
                    .ifPresent(flow -> picked = new ServersMap.Traffic(flow.from(), flow.to(), port));
            draw();
            return;
        }
        if (what.matches("[a-z0-9-]+:[0-9]+")) {
            String name = what.substring(0, what.indexOf(':'));
            int port = Integer.parseInt(what.substring(what.indexOf(':') + 1));
            network.servers.forEach((id, one) -> {
                if (one.name().equals(name)) {
                    picked = new ServersMap.Port(id, port);
                }
            });
            draw();
            return;
        }
        for (Network.Joined joined : network.bridges) {
            if (joined.iface().equals(what)) {
                picked = joined.item();
            }
        }
        for (Map.Entry<String, Server> one : network.servers.entrySet()) {
            if (picked == null && one.getValue().name().equals(what)) {
                picked = new ServersMap.Machine(one.getKey());
            } else if (picked == null && what.startsWith(one.getValue().name() + "/")) {
                String kind = what.substring(what.indexOf('/') + 1);
                picked = new ServersMap.Works(one.getKey(), kind.isEmpty() ? null : Family.valueOf(kind));
            }
        }
        Links read = server.links();
        if (picked == null && read != null && read.out(what) != null) {
            picked = new ServersMap.Out(read.out(what));
        }
        if (picked == null && read != null) {
            read.in().stream().filter(peer -> peer.account().equals(what)).findFirst()
                    .ifPresent(peer -> picked = new ServersMap.In(peer));
        }
        draw();
    }

    /** Only for the previews: the card that builds a bridge between two servers, both read, ports on. */
    void bridgeCardForPreview(Server a, Server b, BridgeRead readA, BridgeRead readB, List<Integer> offersA,
                              List<Integer> offersB) {
        newBridge(a, b);
        bridgeCard.readForPreview(readA, readB, offersA, offersB);
    }

    /** Only for the previews: the card building, as far as the servers told it. */
    void bridgeBuildingForPreview(List<Object[]> told) {
        bridgeCard.buildingForPreview(told);
    }

    /** Only for the previews: the card that asks before removing the bridge picked. */
    void removeBridgeForPreview() {
        if (picked instanceof ServersMap.Bridged bridged) {
            removeBridge(network.bridge(bridged));
        }
    }

    /** Only for the previews: tries told as if the servers had answered. */
    void bridgeTriedForPreview(String iface, List<String[]> said) {
        bridgeTried.put(iface, said);
        draw();
    }

    /** Only for the previews: who enters where as if read, one row picked by its id. */
    void showTrustForPreview(TrustGraph made, String pick) {
        preview = true;
        placeServers.clear();
        List<Server> all = Servers.others();
        for (int i = 0; i < all.size(); i++) {
            placeServers.put("s" + i, all.get(i));
        }
        graph = made;
        trustPicked = null;
        for (TrustGraph.Holder holder : made.holders()) {
            if (holder.id().equals(pick)) {
                trustPicked = new TrustMap.Keys(holder);
            }
        }
        for (TrustGraph.Entry entry : made.entries()) {
            if (entry.id().equals(pick)) {
                trustPicked = new TrustMap.Doors(entry);
            }
        }
        showTrust(true);
    }

    /** Only for the previews: the card that closes the first door of the account picked. */
    void closeCardForPreview() {
        if (trustPicked instanceof TrustMap.Doors doors) {
            TrustGraph.Entry entry = doors.entry();
            Door first = entry.doors().get(0);
            List<TrustGraph.Holder> holders = graph.holdersOf(first, entry.place());
            String who = holders.isEmpty() ? t("nobody known") : holderName(holders.get(0));
            closeCard(entry, List.of(first), who, runner, false);
        }
    }

    /** Only for the previews: the card that makes a link, at its rights step. */
    LinkCard linkCardForPreview(LinkService.Look seen) {
        preview = true;
        openCard(LinkCard.Purpose.MAKE, null);
        card.rightsForPreview("db-01", seen);
        return card;
    }

    /** The card shown over the screen, for the previews. */
    Node cardForPreview() {
        return card;
    }
}
