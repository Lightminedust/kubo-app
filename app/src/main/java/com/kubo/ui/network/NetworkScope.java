package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ServerConnection;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.NginxSites;
import com.kubo.network.NetworkCommands;
import com.kubo.model.network.Program;
import com.kubo.model.network.Risk;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Vhost;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.command.CommandService;
import com.kubo.network.NetworkService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.PromptCard;
import com.kubo.ui.RootButton;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.ui.look.Worn;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The network screen, in the same tiles as the others: the machine on the left, every listening port in the
 * middle grouped by how far it can be reached, and on the right the chosen port, what stands in front of it
 * and what can be done to it. The log is out of the way until somebody asks for it.
 */
public final class NetworkScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "NETWORK";

    /** Under this many pixels the picture of a port says nothing: the tile scrolls instead. */
    private static final double LEAST_PICTURE = 150;

    private final NetworkService network;
    /** The map or the nginx screen, whichever the operator asked for. */
    private final javafx.scene.layout.StackPane screens = new javafx.scene.layout.StackPane();
    private javafx.scene.Node mapView;
    private NginxScreen nginx;
    /** The networks as somebody draws them again; what was drawn stays there while one looks at something else. */
    private com.kubo.ui.wiring.WiringScreen wiring;
    private final VBox masthead = new VBox();
    /** Asks the server which of the probes it has, and runs them. */
    private final com.kubo.tools.ToolService tools;
    /**
     * What the last look found, kept so a card can open on it instead of waiting for a round trip. Tools do
     * not come and go on their own: the only thing that changes this is an install, from this very screen.
     */
    private java.util.Set<com.kubo.model.tools.Tool> knownTools = java.util.Set.of();
    private final RootSession root;
    private BlockedScreen blockedScreen;
    private final String target;
    /** Only to show what is being asked while a screen waits. Null in the previews. */
    private final CommandService commands;
    private final ServerConnection connection;
    private final ServerConsole console;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-network");
        thread.setDaemon(true);
        return thread;
    });

    private final NetworkTree ports = new NetworkTree();
    /**
     * The quiet re-reading, so a port opened or closed outside Kubo shows up. It shows nothing while it runs:
     * nothing is happening that anybody needs to watch.
     */
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(20), event -> refresh(false)));
    /** True while a reading is on its way back. A poll that finds one in flight does not queue a second. */
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    /** Somebody asked for a fresh reading while one was in flight: it starts as soon as that one lands. */
    private boolean readAgain;
    /** Re-reads the moment root is turned on or off, since that changes what can be read at all. */
    private final javafx.beans.value.ChangeListener<Boolean> onRoot = (observable, before, now) ->
            Platform.runLater(() -> rootChanged(now));
    /** The journal of a reading somebody asked for, over the map. */
    private final com.kubo.ui.Journal readingOverlay = new com.kubo.ui.Journal(NetworkScope::words);
    /** The same journal over the Nginx and blocked screens, which have no map to lay it on. */
    private final com.kubo.ui.Journal screenJournal = new com.kubo.ui.Journal(NetworkScope::words);
    /** True while a reading somebody asked for is out, and so is shown. */
    private boolean watched;
    /** Why the next shown reading happens, when there is something to say about it. */
    private Runnable stopWatching = () -> { };

    // The bar, the actions and the status line
    private HBox actionsBar;
    private final Label statusMode = label("network", "status-mode");
    private final Label statusMessage = label("", "status-message");
    private final Label firewallFact = label("", "status-fact");
    private final Label listeningFact = label("", "status-fact");
    private final Label readFact = label("", "status-fact");
    /** How many ports of the server are open on this computer right now, so none is forgotten open. */
    private final Label tunnelFact = label("", "status-fact-warn");
    private com.kubo.ui.Tile consoleTile;

    // The chosen port
    private final VBox portBox = new VBox(10);
    /** The map on what was chosen alone. */
    private final PortMap picture = new PortMap();
    /** The whole map in small, while nothing is chosen on one that goes far past its tile. */
    private final WholeMap whole = new WholeMap(ports);
    /** How those on it talk, while it is looked at. Null in the previews. */
    private final Listening listening;
    /** Its port open on this computer, when it is. */
    private final VBox here = new VBox();
    private final FlowPane actions = new FlowPane(16, 8);
    private final Label status = label("", "card-note");

    private static final System.Logger LOG = System.getLogger(NetworkScope.class.getName());

    private NetworkMap map = NetworkMap.empty();
    private final MachinePanel machine = new MachinePanel();
    private static final java.time.format.DateTimeFormatter CLOCK =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(java.time.ZoneId.systemDefault());
    /** The edge card while it is open, so a ban can report into the card it was clicked in. */
    private GuardCard guard;
    private FirewallCard firewallCard;
    /**
     * True between a firewall change and the reading after it, so the card comes back with the new rules rather
     * than closing. Its numbers are only right for the reading they were printed in.
     */
    private boolean reopenFirewall;
    /** What the change said, carried into the card that comes back. */
    private String firewallNote = "";
    /** The port Kubo's own connection came in on, which is what deleting the wrong UFW rule would close. */
    private final int sshPort;
    private Endpoint selected;
    /** The port asked for before the map was read, 0 for none. */
    private int wanted;
    /** What was chosen on the map that is not a port, null when it is one or nothing. */
    private Object chosen;
    private StackPane overlay;
    private ContextMenu menu;

    public NetworkScope(NetworkService network, RootSession root, ServerConnection connection, CommandService commands) {
        this.network = network;
        this.root = root;
        this.sshPort = connection == null ? 22 : connection.target().port();
        // Kept for the exported journal, which is read away from this screen and has to say which server.
        this.target = connection == null ? "?" : connection.target().toString();
        this.tools = connection == null ? null : new com.kubo.tools.ToolService(connection, commands);
        this.commands = commands;
        this.connection = connection;
        this.console = new ServerConsole(connection, commands, root, "NETWORK",
                CommandService.Origin.NETWORK, java.util.Set.of());
        getStyleClass().add("scope-view");

        ports.setOnSelect(this::showEndpoint);
        ports.setOnWay(this::showWay);
        ports.setOnFirewall(this::showFirewall);
        ports.setOnMoved(this::showWhole);
        machine.setOnPort(this::showEndpoint);
        machine.setHere(connection != null && connection.here());
        picture.setOnPick(what -> {
            if (what instanceof Endpoint endpoint) {
                showEndpoint(endpoint);
            } else {
                showWay(what);
            }
        });
        picture.setOnOpen(this::browse);
        picture.setOnFirewall(this::showFirewall);
        picture.setOnVisits(this::showConnections);
        listening = network == null ? null : new Listening(network::listen,
                () -> onMap() && com.kubo.command.Attention.holds(ATTENTION), picture::hear);
        ports.setOnMenu(request -> showMenu(request.endpoint(), request.screenX(), request.screenY()));
        ports.setOnSpaceMenu(request -> showSpaceMenu(request.screenX(), request.screenY()));
        if (connection != null) {
            ports.setHostname(hostOf(String.valueOf(connection.target())));
        }

        com.kubo.ui.Tile machineTile = new com.kubo.ui.Tile("machine", machine).accent("tile-cyan");
        com.kubo.ui.Tile portsTile = new com.kubo.ui.Tile(t("map"), new StackPane(ports, readingOverlay))
                .accent("tile-amber");
        com.kubo.ui.Tile portTile = new com.kubo.ui.Tile(t("port"), buildInspector());
        // A little wider than a list needed: the machine is drawn, with an address and its tag on one line.
        machineTile.setMinWidth(240);
        Worn.follow(machineTile, look -> {
            machineTile.setPrefWidth(286 * look.letters().room());
            machineTile.setMaxWidth(320 * look.letters().room());
        });
        portsTile.setMinWidth(380);
        portsTile.setPrefWidth(640);
        HBox.setHgrow(portsTile, Priority.ALWAYS);
        portTile.setMinWidth(270);
        portTile.setPrefWidth(300);
        portTile.setMaxWidth(340);
        HBox frames = new HBox(18, machineTile, portsTile, portTile);
        VBox.setVgrow(frames, Priority.ALWAYS);

        // The log and the shell: there when asked for, not before. Most visits never need either.
        console.setFramed();
        consoleTile = new com.kubo.ui.Tile("log", console).accent("tile-green");
        consoleTile.setMinHeight(160);
        consoleTile.setPrefHeight(200);
        consoleTile.setMaxHeight(240);
        consoleTile.setVisible(false);
        consoleTile.setManaged(false);

        VBox body = new VBox(22, frames, consoleTile);
        body.getStyleClass().add("tiles");
        mapView = body;

        // The ports and the nginx screen take turns in the same place. Nginx is not a card over the ports: it
        // is a screen of its own, with its own rail, and it needs the whole window to say anything useful.
        screens.getChildren().add(body);

        masthead.getChildren().setAll(buildMasthead());
        BorderPane layout = new BorderPane(new StackPane(screens, screenJournal));
        layout.setTop(masthead);
        layout.setBottom(buildStatus());
        getChildren().add(layout);

        // While a reading somebody asked for is out, each answer is shown as it comes back: what was asked, and
        // that something is being asked at all.
        if (commands != null) {
            stopWatching = commands.addLoggedListener(logged -> {
                if (logged.origin() == CommandService.Origin.NETWORK) {
                    CommandEntry answer = logged.entry();
                    Platform.runLater(() -> answered(answer));
                }
            });
        }
        if (root != null) {
            root.elevatedProperty().addListener(onRoot);
        }

        showEndpoint(null);
        poll.setCycleCount(Timeline.INDEFINITE);
    }

    /**
     * Builds the screen without a live service, for previews.
     */
    NetworkScope() {
        this(null, null, null, new CommandService());
    }

    private static String hostOf(String target) {
        if (target == null || target.isBlank()) {
            return "SERVER";
        }
        String host = target.contains("@") ? target.substring(target.indexOf('@') + 1) : target;
        return host.contains(":") ? host.substring(0, host.indexOf(':')) : host;
    }

    public void start() {
        network.forget();
        lookAtTools(found -> { });
        refresh(true);
        poll.play();
    }

    /**
     * Which measuring tools this server has, asked once at the start and again after an install.
     *
     * <p>A card that needs the answer used to ask for it as it opened, which meant a round trip behind whatever
     * the poll was already doing before the card could appear. It is asked once instead, and every card reads
     * what was found.
     */
    private void lookAtTools(java.util.function.Consumer<java.util.Set<com.kubo.model.tools.Tool>> then) {
        if (tools == null) {
            then.accept(knownTools);
            return;
        }
        worker.execute(() -> {
            java.util.Set<com.kubo.model.tools.Tool> present;
            try {
                present = tools.present();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the tools failed", e);
                return;
            }
            javafx.application.Platform.runLater(() -> {
                boolean changed = !present.equals(knownTools);
                knownTools = present;
                if (changed) {
                    then.accept(present);
                }
            });
        });
    }

    /**
     * Called when this window comes back to the front. Its poll was held back while it was behind, so it reads
     * once now rather than leaving the operator looking at a stale screen until the next tick.
     */
    public void resume() {
        refresh(false);
    }

    /**
     * Reads everything again, including what is normally read once a session: which firewall this server uses,
     * what nginx serves, whether fail2ban is there. The poll leaves those alone, so this is how a change made
     * outside Kubo reaches the screen.
     */
    private void reread() {
        reread(true);
    }

    private void reread(boolean announce) {
        network.forget();
        refresh(announce);
    }

    public void shutdown() {
        poll.stop();
        if (listening != null) {
            listening.stop();
        }
        stopWatching.run();
        if (root != null) {
            root.elevatedProperty().removeListener(onRoot);
        }
        if (wiring != null) {
            wiring.close();
        }
        console.shutdown();
        worker.shutdownNow();
    }

    // Reading

    private void refresh(boolean announce) {
        // A poll from a window nobody is looking at takes the connection from the one they are. A click still
        // goes through: announce is true when a person asked for it.
        if (!announce && !(com.kubo.command.Attention.holds(ATTENTION) && pace.rested())) {
            return;
        }
        if (network == null || !onMap()) {
            // Nothing of the map is on screen, so re-reading it would only take the connection from the screen
            // that is.
            return;
        }
        // One reading at a time. The poll used to queue a new one every twelve seconds whether the last had
        // come back or not; with root, a reading takes longer than that, so they piled up behind each other
        // and a click waited for every one queued before it. Now a poll that finds one out does nothing, and a
        // click asks for one more as soon as it lands.
        if (announce && !watched) {
            // Somebody is waiting on this one: it is shown, answer by answer, until the last lands.
            watched = true;
            readingOverlay.start(t("reading"), who());
            showReading();
        }
        if (reading) {
            readAgain |= announce;
            return;
        }
        reading = true;
        pace.begins();
        worker.execute(() -> {
            NetworkMap read;
            try {
                read = network.read();
            } catch (RuntimeException e) {
                // Anything unexpected is shown, not swallowed: a screen stuck reading tells the user nothing,
                // and the stack trace goes to a terminal they may never see.
                LOG.log(System.Logger.Level.ERROR, "Reading the network failed", e);
                Platform.runLater(() -> {
                    reading = false;
                    pace.ends();
                    showReadFailure(e);
                    if (!readAgain && watched) {
                        watched = false;
                        readingOverlay.finish(com.kubo.i18n.Words.context("journal", "read"), com.kubo.i18n.Words.context("journal", "stopped"));
                    }
                    again();
                });
                return;
            }
            String you = whoAsks(network);
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                picture.know(you);
                apply(read);
                if (!readAgain && watched) {
                    watched = false;
                    readingOverlay.finish(com.kubo.i18n.Words.context("journal", "read"), null);
                }
                again();
            });
        });
    }

    /** The address this computer is seen from, or nothing when the server did not say. */
    private static String whoAsks(NetworkService asked) {
        try {
            return asked.cameFrom();
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "The address of this computer was not read", e);
            return "";
        }
    }

    private static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank()
                ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    private void again() {
        if (readAgain) {
            readAgain = false;
            refresh(true);
        }
    }

    /**
     * Root was turned on or off. What only root may read becomes readable, or stops being, so everything kept
     * from the last reading is thrown away and the server is read now rather than on the next tick.
     */
    private void rootChanged(boolean elevated) {
        if (network == null) {
            return;
        }
        network.forget();
        // Whichever screen is in front is the one read again. The map used to be the only one, so turning
        // root on from the Nginx screen changed nothing on it until somebody went back to the map.
        if (nginx != null && screens.getChildren().contains(nginx)) {
            readNginx();
            return;
        }
        if (blockedScreen != null && screens.getChildren().contains(blockedScreen)) {
            readBlocked();
            return;
        }
        if (wiring != null && screens.getChildren().contains(wiring)) {
            wiring.rooted();
            return;
        }
        refresh(true);
    }

    /** Who is reading what, the way a prompt writes it. */
    private String who() {
        return "?".equals(target) ? "you@server" : target.replaceFirst(":\\d+$", "");
    }

    private void showReading() {
        statusMode.setText(t("reading"));
        statusMode.getStyleClass().setAll("label", "status-mode", "status-mode-busy");
        statusMessage.setText(t("asking the server\u2026"));
    }

    /** One answer came back. Shown only while somebody is watching the reading. */
    private void answered(CommandEntry entry) {
        if (!watched) {
            return;
        }
        String shown = entry.command().replaceAll("echo '?@@\\w+'?;\\s*", "").replaceAll("\\s+", " ").strip();
        statusMessage.setText("$ " + (shown.length() > 90 ? shown.substring(0, 89) + "\u2026" : shown));
        readingOverlay.answered(entry);
    }

    /**
     * The read could not be finished at all. The ports stay as they were; the reason is in the status line.
     */
    private void showReadFailure(RuntimeException problem) {
        statusMode.setText(t("not read"));
        statusMode.getStyleClass().setAll("label", "status-mode", "status-mode-error");
        statusMessage.setText(reason(problem));
        com.kubo.ui.Missed.in(this, () -> {
            pace.lineBack();
            refresh(false);
        });
    }

    private void apply(NetworkMap read) {
        this.map = read;
        if (reopenFirewall) {
            reopenFirewall = false;
            showFirewall();
            if (!firewallNote.isEmpty()) {
                firewallCard.report(null, firewallNote);
                firewallNote = "";
            }
        }
        ports.setMap(read);
        long open = read.endpoints().stream().filter(Endpoint::isOpenToTheWorld)
                .map(Endpoint::port).distinct().count();
        long alerts = read.alerts();
        long unknown = read.endpoints().stream().filter(endpoint -> endpoint.reach() == Endpoint.Reach.UNKNOWN)
                .map(Endpoint::port).distinct().count();

        statusMode.setText(alerts > 0 ? com.kubo.i18n.Words.context("ports", "exposed") : t("network"));
        statusMode.getStyleClass().setAll("label", "status-mode",
                alerts > 0 ? "status-mode-error" : "status-mode-live");
        statusMessage.setText(alerts > 0
                ? alerts == 1 ? t("1 exposed to the internet") : t("{0} exposed to the internet", alerts)
                : unknown > 0 ? t("{0} unknown: firewall needs root", unknown)
                : open == 0 && read.edge().behind() ? t("{0} open to the local network", read.openToTheNetwork())
                : open == 0 ? t("nothing open to the internet")
                : open == 1 ? t("1 open to the internet") : t("{0} open to the internet", open));
        firewallFact.setText(read.firewall().title().toLowerCase(Locale.ROOT) + " "
                + com.kubo.i18n.Words.context("firewall", read.firewall().shortState().toLowerCase(Locale.ROOT)));
        Worn.style(firewallFact, "-fx-text-fill: " + web(NetworkTree.colourOfFirewall(read.firewall())) + ";");
        // Counted as the map counts it: two numbers that disagree on the same screen are a question nobody needs.
        long listening = read.listening().size();
        listeningFact.setText(t("{0} listening", listening));
        readFact.setText(t("read {0}", CLOCK.format(java.time.Instant.now())));

        machine.show(read.identity(), read.rates(), read.naming(), read.endpoints());
        machine.setNotes(read.notes().stream().map(com.kubo.i18n.Words::t).toList());

        if (chosen != null) {
            showWay(ports.found(chosen));
        } else if (selected == null) {
            showEndpoint(null);
        } else {
            read.endpoints().stream()
                    .filter(endpoint -> endpoint.port() == selected.port()
                            && endpoint.socket().bindAddress().equals(selected.socket().bindAddress()))
                    .findFirst()
                    .ifPresentOrElse(this::showEndpoint, () -> showEndpoint(null));
        }
        takeWanted();
        wanted = 0;
    }

    // Inspector

    private void showEndpoint(Endpoint endpoint) {
        selected = endpoint;
        chosen = null;
        ports.select(endpoint);
        clear();
        draw(endpoint);
        if (endpoint == null) {
            for (com.kubo.connection.ssh.Tunnel tunnel : openTunnels()) {
                portBox.getChildren().add(tunnelLine("open", tunnel));
            }
            if (canChangeFirewall()) {
                actions.getChildren().addAll(
                        action(t("open a port"), "ghost-button", event -> showPortCard(true, -1, Protocol.TCP)),
                        action(t("block a port"), "ghost-button", event -> showPortCard(false, -1, Protocol.TCP)));
            }
            return;
        }
        Color colour = NetworkTree.colourOf(endpoint);
        Label title = label(endpoint.port() + "/" + endpoint.socket().protocol().name().toLowerCase(Locale.ROOT),
                "fetch-host");
        Worn.style(title, "-fx-text-fill: " + web(colour) + ";");
        Label reach = label(switch (endpoint.reach()) {
            case OPEN -> t("open to the internet");
            case LAN -> t("open to the local network");
            case TRUSTED -> t("trusted only");
            case SHIELDED -> t("behind the firewall");
            case UNKNOWN -> t("needs root");
            case PRIVATE -> t("private network");
            case ISOLATED -> t("this machine only");
        }, "fetch-value");
        Worn.style(reach, "-fx-text-fill: " + web(colour) + ";");
        HBox head = new HBox(12, title, reach);
        head.setAlignment(Pos.BASELINE_LEFT);
        portBox.getChildren().addAll(head, rule());
        Risk.of(endpoint).filter(risk -> risk.level() == Risk.Level.ALERT).ifPresent(risk -> {
            Label said = label(risk.title() + (risk.detail().isEmpty() ? "" : ". " + risk.detail()), "port-alert");
            said.setWrapText(true);
            said.setMinHeight(Region.USE_PREF_SIZE);
            portBox.getChildren().add(said);
        });
        com.kubo.connection.ssh.Tunnel tunnel = tunnelFor(endpoint);
        if (tunnel != null) {
            here.getChildren().add(tunnelLine("here", tunnel));
        }
        buildActions(endpoint);
    }

    private void clear() {
        status.setText("");
        actions.getChildren().clear();
        portBox.getChildren().clear();
        here.getChildren().clear();
    }

    /** What was chosen, with who comes to it and what it calls; nothing when that says nothing. */
    private void draw(Object what) {
        boolean drawn = what != null && !(what instanceof com.kubo.model.network.Edge);
        picture.setVisible(drawn);
        picture.setManaged(drawn);
        if (drawn) {
            picture.show(what, map, ports.lines());
        }
        showWhole();
        if (listening != null) {
            listening.to(drawn ? picture.talks() : List.of());
        }
    }

    private void showWhole() {
        boolean shown = selected == null && chosen == null && ports.vast();
        if (shown != whole.isManaged()) {
            // The map can say so in the middle of being laid out: the tile beside it is laid out again after.
            whole.setVisible(shown);
            whole.setManaged(shown);
            Platform.runLater(whole.getParent()::requestLayout);
        }
        if (shown) {
            whole.paint();
        }
    }

    private static Region rule() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        return rule;
    }

    /**
     * What is on the map and is not a port of the server: the router, a private network, a tunnel or a name it
     * publishes, a program that listens on nothing, a port of a container, what is called outside.
     */
    private void showWay(Object way) {
        if (way == null) {
            showEndpoint(null);
            ports.choose(null);
            return;
        }
        selected = null;
        chosen = way;
        ports.choose(way);
        clear();
        draw(way);
        if (way instanceof com.kubo.model.network.Edge edge) {
            place(t("local network"), "", NetworkTree.HOUSE,
                    step(t("network"), edge.lan().isEmpty() ? "\u2014" : edge.lan()),
                    step(t("router"), edge.router().isEmpty() ? "\u2014" : edge.router()),
                    step(t("came in"), edge.seen().isEmpty() ? t("nobody from the internet so far")
                            : edge.seen().stream().map(port -> ":" + port)
                            .collect(java.util.stream.Collectors.joining("  "))));
            if (!edge.router().isEmpty()) {
                actions.getChildren().add(action(t("open the router"), "ghost-button",
                        event -> browse("http://" + edge.router())));
            }
        } else if (way instanceof com.kubo.model.network.Edge.Private network) {
            place(NetworkTree.makerOf(network), t("members only"), NetworkTree.SAPPHIRE);
            actions.getChildren().add(copy(t("copy the address"), network.address()));
            if (!network.name().isEmpty()) {
                actions.getChildren().add(copy(t("copy the name"), network.name()));
            }
        } else if (way instanceof com.kubo.model.network.Edge.Tunnel tunnel) {
            place(tunnel.by(), tunnel.cut() ? t("not connected") : t("open to the internet"), tunnel.cut()
                    ? NetworkTree.MUTED : NetworkTree.TUNNEL);
        } else if (way instanceof com.kubo.model.network.Edge.Passage passage) {
            boolean cut = map.edge().cut(passage);
            place(passage.host(), cut ? t("not connected") : t("open to the internet"), cut ? NetworkTree.MUTED
                    : NetworkTree.TUNNEL);
            actions.getChildren().addAll(action(t("open the site"), "ghost-button",
                    event -> browse(passage.url())), copy(t("copy the address"), passage.url()));
        } else if (way instanceof Program program) {
            place(NetworkTree.name(program, map.naming()), t("no port"), NetworkTree.MUTED);
            programActions(program);
        } else if (way instanceof ServerLines.Within within) {
            place(within.port() + "/tcp", PortMap.networkOf(within.program(), map.naming()),
                    NetworkTree.colourOf(ServerLines.Kind.DOCKER));
            programActions(within.program());
        } else if (way instanceof com.kubo.model.docker.DockerNetwork net) {
            place(net.name(), net.subnet().isEmpty() ? t("docker network") : NetworkTree.stateOf(net),
                    NetworkTree.colourOf(ServerLines.Kind.NETWORK));
            actions.getChildren().add(action(t("change it"), "ghost-button", event -> showWiring(net.name(), "")));
        } else if (way instanceof ServerLines.Several several) {
            place(t("{0} more", several.programs().size()), t("no port"), NetworkTree.MUTED);
        } else if (way instanceof ServerLines.Out out) {
            place(ServerMap.calledAs(out), out.where() == com.kubo.model.network.Naming.Place.INTERNET
                    ? t("internet") : t("private network"), NetworkTree.colourOf(out.where()));
        }
    }

    /** What can be done to a program that has no port of the server: where it runs says it. */
    private void programActions(Program program) {
        if (program.kind() == ServiceOwner.Kind.PM2) {
            appActions(program.name());
        }
        com.kubo.session.Server server = connection == null ? null : com.kubo.session.Servers.of(connection);
        if (server != null && program.kind() == ServiceOwner.Kind.DOCKER) {
            com.kubo.ui.ItsScreen screen = com.kubo.ui.ItsScreen.of("docker").orElseThrow();
            actions.getChildren().addAll(action(screen.verb(), "ghost-button",
                    event -> server.openScreen(screen.key())), action(t("its networks"), "ghost-button",
                    event -> showWiring("", program.name())));
        }
    }

    private void appActions(String app) {
        actions.getChildren().addAll(
                action(t("restart"), "ghost-button", event -> act(com.kubo.i18n.Words.context("app", "restarted"), () -> network.restartApp(app))),
                action(t("stop"), "ghost-button", event -> act(com.kubo.i18n.Words.context("app", "stopped"), () -> network.stopApp(app))),
                action(t("app logs"), "ghost-button", event -> showAppLogs(app)),
                action(t("in apps"), "ghost-button", event -> showApps(app)));
    }

    /**
     * Whether ending the process that holds a port ends what answers on it, and nothing else: PM2 holds the ports of
     * the applications it runs on several processors, and Docker those of its containers.
     */
    private static boolean endsAlone(Endpoint endpoint) {
        return endpoint.socket().hasPid() && endpoint.owner().kind() == ServiceOwner.Kind.SYSTEM
                && !com.kubo.model.network.Kin.heldByPm2(endpoint.socket())
                && !endpoint.socket().processName().equals("docker-proxy");
    }

    void wayForPreview(Object way) {
        if (way instanceof Endpoint endpoint) {
            showEndpoint(endpoint);
        } else {
            showWay(way);
        }
    }

    PortMap pictureForPreview() {
        return picture;
    }

    private void browse(String url) {
        try {
            com.kubo.platform.Host.openLink(url);
        } catch (java.io.IOException | IllegalArgumentException refused) {
            status.setText(refused.getMessage() == null ? t("could not open it") : refused.getMessage());
        }
    }

    private Button copy(String verb, String value) {
        return action(verb, "ghost-button", event -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(value);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            status.setText(t("copied"));
        });
    }

    private void place(String name, String state, Color colour, HBox... facts) {
        Label title = label(name, "fetch-host");
        Worn.style(title, "-fx-text-fill: " + web(colour) + ";");
        title.setMinWidth(0);
        Label said = label(state, "fetch-value");
        Worn.style(said, "-fx-text-fill: " + web(colour) + ";");
        said.setMinWidth(Region.USE_PREF_SIZE);
        // A long name keeps its whole line, and what is said of it goes under.
        javafx.scene.layout.FlowPane head = new javafx.scene.layout.FlowPane(12, 3, title, said);
        head.setRowValignment(javafx.geometry.VPos.BASELINE);
        title.maxWidthProperty().bind(head.widthProperty());
        portBox.getChildren().addAll(head, rule());
        if (facts.length > 0) {
            portBox.getChildren().add(new VBox(6, facts));
        }
    }

    /**
     * True when the firewall in front of this server is one Kubo can write to: UFW or firewalld.
     */
    private boolean canChangeFirewall() {
        return map != null && map.firewall().takesRules() && map.firewall().isEnforcing();
    }

    private void buildActions(Endpoint endpoint) {
        ServiceOwner owner = endpoint.owner();
        // A port of the server, opened on this computer through the SSH connection: nothing is exposed.
        if (connection != null && endpoint.socket().protocol() == Protocol.TCP && tunnelFor(endpoint) == null) {
            Button here = action(t("open on my computer"), "ghost-button", event -> openTunnel(endpoint));
            here.getStyleClass().add("apps-lit");
            actions.getChildren().add(here);
        }
        // The door people sign in through: who can, with which keys.
        if (connection != null && (owner.label().startsWith("sshd") || "sshd".equals(endpoint.socket().processName()))) {
            actions.getChildren().add(action(t("who signs in"), "ghost-button", event -> showUsers()));
        }
        // What Kubo knows how to open further: the databases behind 5432, the cluster behind 6443.
        com.kubo.session.Server server = connection == null ? null : com.kubo.session.Servers.of(connection);
        if (server != null) {
            java.util.List<com.kubo.ui.ItsScreen> screens = new java.util.ArrayList<>();
            // A firewall rule closes nothing Docker publishes: it closes where it was opened, in its container.
            if (endpoint.pastTheFirewall()) {
                com.kubo.ui.ItsScreen.of("docker").ifPresent(screens::add);
            }
            (owner.kind() == ServiceOwner.Kind.DOCKER
                    ? java.util.Optional.of(com.kubo.ui.ItsScreen.of(owner.label(), owner.detail()))
                    : com.kubo.ui.ItsScreen.of(endpoint.socket().processName()))
                    .filter(screen -> !screens.contains(screen)).ifPresent(screens::add);
            screens.forEach(screen -> actions.getChildren().add(action(screen.verb(), "ghost-button",
                    event -> server.openScreen(screen.key()))));
        }
        // Kubo writes firewall rules through UFW and firewalld. On nftables or raw iptables it reads and shows
        // what it finds, but offering a button that would run the wrong tool is worse than offering none.
        if (canChangeFirewall()) {
            if (endpoint.isWideOpen() && !endpoint.pastTheFirewall()) {
                actions.getChildren().add(action(t("close port"), "port-danger",
                        event -> confirmClose(endpoint)));
            } else if (endpoint.reach() == Endpoint.Reach.SHIELDED) {
                actions.getChildren().add(action(t("open port"), "ghost-button",
                        event -> confirmOpen(endpoint)));
            }
        }
        if (owner.kind() == ServiceOwner.Kind.PM2) {
            appActions(owner.handle());
        }
        if (server != null && owner.kind() == ServiceOwner.Kind.SYSTEM && owner.handle().endsWith(".service")) {
            actions.getChildren().add(action(t("open {0}", t("services")), "ghost-button",
                    event -> server.openScreen("services:" + owner.handle())));
        }
        if (endpoint.isBehindNginx()) {
            actions.getChildren().add(action(t("test & reload nginx"), "ghost-button", event -> reloadNginx()));
        }
        if (endsAlone(endpoint)) {
            actions.getChildren().add(action(t("kill {0}", String.valueOf(endpoint.socket().pid())), "port-danger",
                    event -> confirmKill(endpoint)));
        }
    }

    // Ports of the server on this computer

    private java.util.List<com.kubo.connection.ssh.Tunnel> openTunnels() {
        return connection == null ? java.util.List.of() : connection.tunnels();
    }

    private com.kubo.connection.ssh.Tunnel tunnelFor(Endpoint endpoint) {
        for (com.kubo.connection.ssh.Tunnel tunnel : openTunnels()) {
            if (tunnel.remotePort() == endpoint.port()) {
                return tunnel;
            }
        }
        return null;
    }

    /**
     * Opens this port of the server on this computer. The same port number when it is free here, so a client
     * set up for the server works unchanged; another one when it is taken.
     */
    private void openTunnel(Endpoint endpoint) {
        String target = com.kubo.connection.ssh.Tunnel.targetFor(endpoint.socket().bindAddress());
        java.time.Instant started = java.time.Instant.now();
        try {
            com.kubo.connection.ssh.Tunnel tunnel = connection.openTunnel(target, endpoint.port(), endpoint.port());
            // Not a command run on the server, but the log is where everything Kubo does over SSH is listed.
            commands.add(new com.kubo.command.CommandEntry(started, tunnel.command(), false, 0, "", "",
                    java.time.Duration.between(started, java.time.Instant.now())), CommandService.Origin.NETWORK);
            status.getStyleClass().setAll("label", "card-success");
            status.setText(endpoint.port() + " → " + tunnel.local());
        } catch (java.io.IOException | RuntimeException e) {
            status.getStyleClass().setAll("label", "card-problem");
            status.setText(t("failed: {0}", e.getMessage() == null ? e.getClass().getSimpleName()
                    : e.getMessage()));
        }
        drawTunnels();
        showEndpoint(endpoint);
        keepStatus();
    }

    private void closeTunnel(com.kubo.connection.ssh.Tunnel tunnel) {
        connection.closeTunnel(tunnel);
        drawTunnels();
        showEndpoint(selected);
    }

    /** The status line says how many are open, so a forgotten one shows. */
    private void drawTunnels() {
        int open = openTunnels().size();
        tunnelFact.setText(open == 0 ? "" : open == 1 ? t("1 port open here") : t("{0} ports open here", open));
        tunnelFact.setVisible(open > 0);
        tunnelFact.setManaged(open > 0);
    }

    /** The message a tunnel action left, kept across the redraw that follows it. */
    private void keepStatus() {
        String text = status.getText();
        java.util.List<String> style = java.util.List.copyOf(status.getStyleClass());
        Platform.runLater(() -> {
            status.getStyleClass().setAll(style);
            status.setText(text);
        });
    }

    /** One open tunnel: where it answers here, and what can be done with it. */
    private HBox tunnelLine(String key, com.kubo.connection.ssh.Tunnel tunnel) {
        Label caption = label(key, "fetch-key");
        caption.setMinWidth(70);
        Label where = label(tunnel.local() + (key.equals("open") ? "  \u2192  " + tunnel.remotePort() : ""),
                "journal-ok");
        where.setMinWidth(0);
        HBox.setHgrow(where, Priority.ALWAYS);
        where.setMaxWidth(Double.MAX_VALUE);
        Button copy = action(t("copy"), "ghost-button", event -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(tunnel.local());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            status.getStyleClass().setAll("label", "card-success");
            status.setText(t("{0} is copied", tunnel.local()));
        });
        HBox row = new HBox(10, caption, where, copy);
        if (looksLikeWeb(tunnel.remotePort())) {
            row.getChildren().add(action(t("browser"), "ghost-button", event -> {
                try {
                    com.kubo.platform.Host.openLink("http://" + tunnel.local() + "/");
                } catch (java.io.IOException | RuntimeException unavailable) {
                    status.getStyleClass().setAll("label", "card-problem");
                    status.setText(t("no browser answered: open http://{0} yourself", tunnel.local()));
                }
            }));
        }
        Button close = action(t("close"), "port-danger", event -> closeTunnel(tunnel));
        row.getChildren().add(close);
        row.getChildren().forEach(node -> {
            if (node instanceof Button button) {
                button.getStyleClass().add("apps-inline");
            }
        });
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** The ports a browser is the usual way to look at. */
    private static boolean looksLikeWeb(int port) {
        return port == 80 || port == 8080 || port == 8000 || port == 8888 || port == 5173 || port == 4200
                || port == 5000 || port == 9000 || port == 9090 || port == 3000 || port == 3001
                || (port >= 8000 && port <= 8099) || (port >= 3000 && port <= 3099);
    }

    private HBox step(String name, String value) {
        Label caption = label(name, "fetch-key");
        caption.setMinWidth(70);
        Label text = label(value, "fetch-value");
        text.setWrapText(true);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, caption, text);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    // Actions

    private void confirmOpen(Endpoint endpoint) {
        String expected = String.valueOf(endpoint.port());
        showOverlay(new PromptCard("FIREWALL", "OPEN PORT " + expected,
                "Type " + expected + " to confirm.", expected, "OPEN PORT", true, (typed, done) -> {
            if (!typed.strip().equals(expected)) {
                done.accept("Type " + expected + " exactly to confirm.");
                return;
            }
            runWithRoot(() -> worker.execute(() -> {
                CommandEntry result = network.allow(endpoint.port(), endpoint.socket().protocol());
                Platform.runLater(() -> finish(result, t("port {0} opened", expected), done));
            }));
        }, this::hideOverlay));
    }

    private void confirmClose(Endpoint endpoint) {
        String expected = String.valueOf(endpoint.port());
        boolean ssh = endpoint.port() == 22;
        showOverlay(new PromptCard("FIREWALL", "CLOSE PORT " + expected,
                (ssh ? "This can lock you out. " : "") + "Type " + expected + " to confirm.", expected, "CLOSE PORT", true, (typed, done) -> {
            if (!typed.strip().equals(expected)) {
                done.accept("Type " + expected + " exactly to confirm.");
                return;
            }
            runWithRoot(() -> worker.execute(() -> {
                CommandEntry result = network.closePort(endpoint.port(), endpoint.socket().protocol());
                Platform.runLater(() -> finish(result, t("port {0} closed", expected), done));
            }));
        }, this::hideOverlay));
    }

    private void confirmKill(Endpoint endpoint) {
        int pid = endpoint.socket().pid();
        String expected = String.valueOf(pid);
        showOverlay(new PromptCard("NETWORK", "KILL PID " + pid,
                "Type " + pid + " to confirm.", expected, "KILL", true, (typed, done) -> {
            if (!typed.strip().equals(expected)) {
                done.accept("Type " + expected + " exactly to confirm.");
                return;
            }
            runWithRoot(() -> worker.execute(() -> {
                CommandEntry result = network.kill(pid);
                Platform.runLater(() -> finish(result, t("pid {0} killed", String.valueOf(pid)), done));
            }));
        }, this::hideOverlay));
    }

    private void reloadNginx() {
        runWithRoot(() -> {
            status.getStyleClass().setAll("label", "card-note");
            status.setText(t("testing the configuration\u2026"));
            worker.execute(() -> {
                CommandEntry result = network.reloadNginx();
                Platform.runLater(() -> {
                    String text = result.output().isBlank() ? result.error() : result.output();
                    if (result.success()) {
                        status.getStyleClass().setAll("label", "card-success");
                        status.setText(t("nginx reloaded"));
                        reread();
                    } else {
                        status.getStyleClass().setAll("label", "card-problem");
                        status.setText(t("not reloaded: {0}", firstLine(text)));
                        showOverlay(PromptCard.output("NETWORK", "NGINX -T", text, this::hideOverlay));
                    }
                });
            });
        });
    }

    private void showAppLogs(String app) {
        runWithRoot(() -> {
            status.getStyleClass().setAll("label", "card-note");
            status.setText(t("reading logs\u2026"));
            worker.execute(() -> {
                CommandEntry result = network.appLogs(app, 200);
                String text = result.output().isBlank() ? result.error() : result.output();
                Platform.runLater(() -> {
                    status.setText("");
                    showOverlay(PromptCard.output("NETWORK", "PM2 LOGS · " + app.toUpperCase(Locale.ROOT),
                            text.isBlank() ? "No output." : text, this::hideOverlay));
                });
            });
        });
    }

    private void act(String done, java.util.function.Supplier<CommandEntry> action) {
        runWithRoot(() -> {
            status.getStyleClass().setAll("label", "card-note");
            status.setText(t("working\u2026"));
            worker.execute(() -> {
                CommandEntry result = action.get();
                Platform.runLater(() -> {
                    if (result.success()) {
                        status.getStyleClass().setAll("label", "card-success");
                        status.setText(done);
                    } else {
                        status.getStyleClass().setAll("label", "card-problem");
                        status.setText(firstLine(result.error().isBlank() ? result.output() : result.error()));
                    }
                    reread();
                });
            });
        });
    }

    private void finish(CommandEntry result, String success, java.util.function.Consumer<String> done) {
        if (result.success()) {
            hideOverlay();
            status.getStyleClass().setAll("label", "card-success");
            status.setText(success);
            reread();
        } else {
            done.accept(firstLine(result.error().isBlank() ? result.output() : result.error()));
        }
    }

    private static String firstLine(String text) {
        return text == null ? t("failed") : text.strip().lines().findFirst().orElse(t("failed"));
    }

    private void showMenu(Endpoint endpoint, double screenX, double screenY) {
        if (menu != null) {
            menu.hide();
        }
        List<MenuItem> items = new java.util.ArrayList<>();
        items.add(item(t("open"), event -> showEndpoint(endpoint)));
        if (canChangeFirewall()) {
            if (endpoint.isWideOpen() && !endpoint.pastTheFirewall()) {
                items.add(item(t("close port"), event -> confirmClose(endpoint)));
            } else if (endpoint.reach() == Endpoint.Reach.SHIELDED) {
                items.add(item(t("open port"), event -> confirmOpen(endpoint)));
            }
        }
        if (canChangeFirewall()) {
            items.add(item(t("a rule for this port\u2026"), event -> showPortCard(!endpoint.isWideOpen(),
                    endpoint.port(), endpoint.socket().protocol())));
        }
        if (endpoint.owner().kind() == ServiceOwner.Kind.PM2) {
            items.add(new SeparatorMenuItem());
            items.add(item(t("restart {0}", endpoint.owner().label()),
                    event -> act(com.kubo.i18n.Words.context("app", "restarted"), () -> network.restartApp(endpoint.owner().handle()))));
            items.add(item(t("stop {0}", endpoint.owner().label()),
                    event -> act(com.kubo.i18n.Words.context("app", "stopped"), () -> network.stopApp(endpoint.owner().handle()))));
            items.add(item(t("app logs"), event -> showAppLogs(endpoint.owner().handle())));
        }
        if (endsAlone(endpoint)) {
            items.add(new SeparatorMenuItem());
            MenuItem kill = item(t("kill {0}", String.valueOf(endpoint.socket().pid())), event -> confirmKill(endpoint));
            kill.getStyleClass().add("redis-menu-danger");
            items.add(kill);
        }
        menu = new ContextMenu(items.toArray(new MenuItem[0]));
        menu.getStyleClass().add("redis-context-menu");
        menu.show(this, screenX, screenY);
    }

    /**
     * A right-click anywhere on the map that is not a port: what can be done to the firewall from here.
     */
    private void showSpaceMenu(double screenX, double screenY) {
        if (menu != null) {
            menu.hide();
        }
        boolean writable = canChangeFirewall();
        MenuItem open = item(t("open a port\u2026"), event -> showPortCard(true, -1, Protocol.TCP));
        MenuItem block = item(t("block a port\u2026"), event -> showPortCard(false, -1, Protocol.TCP));
        open.setDisable(!writable);
        block.setDisable(!writable);
        List<MenuItem> items = new java.util.ArrayList<>(List.of(open, block));
        if (!writable) {
            MenuItem why = new MenuItem(map.firewall().isEnforcing() ? t("read only") : t("firewall off"));
            why.setDisable(true);
            items.add(why);
        }
        items.add(new SeparatorMenuItem());
        items.add(item(t("firewall rules"), event -> showFirewall()));
        items.add(item(t("re-read"), event -> reread(true)));
        menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.getStyleClass().add("redis-context-menu");
        menu.show(this, screenX, screenY);
    }

    /**
     * The form that opens or blocks a port. What it sends is one of the firewall's fixed commands, with the port
     * and the address checked before anything leaves.
     */
    private void showPortCard(boolean open, int port, Protocol protocol) {
        showOverlay(portCard(open, port, protocol));
    }

    private PortCard portCard(boolean open, int port, Protocol protocol) {
        String service = "";
        for (Endpoint endpoint : map.endpoints()) {
            if (endpoint.port() == port) {
                service = endpoint.owner().label();
                break;
            }
        }
        String host = connection == null ? "" : connection.target().host();
        boolean behind = map != null && map.edge().behind();
        return new PortCard(open, port, protocol, sshPort, service, host, behind, new PortCard.Hands() {
            @Override
            public void apply(PortCard.Mode mode, int number, Protocol proto, List<String> sources,
                              java.time.Instant until, java.util.function.Consumer<String> done) {
                send(trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                        String which = number + "/" + proto.name().toLowerCase(Locale.ROOT);
                        String who = sources.isEmpty() ? "" : " " + (sources.size() == 1 ? t("for {0}", sources.get(0))
                                : t("for {0} addresses", sources.size()));
                        status.getStyleClass().setAll("label", "card-success");
                        status.setText(switch (mode) {
                            case OPEN -> t("{0} opened", which);
                            case TRUSTED -> t("trusted {0}", which) + who;
                            case BLOCK -> t("blocked {0}", which) + who;
                        } + (until == null ? "" : ", " + com.kubo.i18n.Words.context("hour", "until {0}",
                                until.atZone(java.time.ZoneId.systemDefault())
                                .toLocalTime().withNano(0).withSecond(0))));
                    }
                }, () -> {
                    CommandEntry entry = switch (mode) {
                        case OPEN -> network.open(List.of(), number, proto, until);
                        case TRUSTED -> network.open(sources, number, proto, until);
                        case BLOCK -> network.block(sources, number, proto);
                    };
                    return entry;
                });
            }

            @Override
            public void clientAddress(java.util.function.Consumer<String> done) {
                if (network == null || worker.isShutdown()) {
                    return;
                }
                worker.execute(() -> {
                    String address = whoAsks(network);
                    javafx.application.Platform.runLater(() -> done.accept(address));
                });
            }
        }, this::hideOverlay);
    }

    private static MenuItem item(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(action);
        return item;
    }

    // Root

    private void runWithRoot(Runnable action) {
        runWithRoot(action, () -> { });
    }

    /**
     * Runs an action that needs root, asking for the password first when it is not known yet.
     *
     * <p>The prompt goes over whatever card asked for it rather than in its place. Replacing the card meant a BAN
     * clicked on the connections card closed the connections card, and the answer then went to a card nobody
     * could see.
     *
     * @param cancelled called when the password is not given, so whoever was waiting stops waiting
     */
    private void runWithRoot(Runnable action, Runnable cancelled) {
        if (network != null && network.needsPassword()) {
            showOverlayOnTop(new SudoPrompt(root.privilege(), verification(),
                    () -> {
                        root.refresh();
                        hideTopOverlay();
                        action.run();
                    },
                    () -> {
                        hideTopOverlay();
                        cancelled.run();
                    }));
        } else {
            action.run();
        }
    }

    /**
     * Checks a sudo password against this server, for the root button and the prompts.
     */
    private java.util.function.BiConsumer<com.kubo.privilege.Privilege.Command,
            java.util.function.Consumer<com.kubo.command.CommandEntry>> verification() {
        return (command, done) -> worker.execute(() -> {
            CommandEntry entry = network.verify(command);
            Platform.runLater(() -> done.accept(entry));
        });
    }

    /** The apps screen as a card over this one: what PM2 runs, without leaving the map. */
    private void showApps(String app) {
        if (connection != null) {
            showOverlay(com.kubo.ui.apps.AppsMini.open(connection, commands, root, app, () -> map, this::hideOverlay));
        }
    }

    /** Who can sign in to this server, as a card over the map: the ssh door is a port like the others. */
    private void showUsers() {
        if (connection != null) {
            showOverlay(com.kubo.ui.users.UsersMini.open(connection, commands, root, this::hideOverlay));
        }
    }

    private void showOverlay(Region card) {
        hideOverlay();
        if (menu != null) {
            menu.hide();
        }
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    /**
     * Who is connected right now. Banning is offered only when fail2ban answered, because a ban command sent to
     * a server that does not run fail2ban fails with a message nobody can act on.
     */
    private void showConnections() {
        boolean canBan = !map.jails().isEmpty();
        ConnectionsCard.Hands hands = new ConnectionsCard.Hands() {
            @Override
            public void ban(String address, java.util.function.Consumer<String> done) {
                banEverywhere(address, done);
            }

            @Override
            public void whois(String address, java.util.function.Consumer<String> done) {
                runProbe(() -> com.kubo.tools.ProbeCommands.whois(address), done);
            }
        };
        // No round trip to open a card. Whether whois is there was answered the last time anything looked.
        java.util.Set<String> held = new java.util.HashSet<>();
        map.jails().forEach(jail -> held.addAll(jail.banned()));
        ConnectionsCard card = new ConnectionsCard(map, ports.hostname(), hands, canBan,
                knownTools.contains(com.kubo.model.tools.Tool.WHOIS), root != null && root.rootOn(), held,
                this::hideOverlay);
        showOverlay(card);
        if (network == null || worker.isShutdown() || map.conversations().isEmpty()) {
            return;
        }
        // Which of them is this computer: an address alone does not say it.
        NetworkService asked = network;
        worker.execute(() -> {
            String you = whoAsks(asked);
            javafx.application.Platform.runLater(() -> card.know(you));
        });
    }

    /**
     * Every address the server has shut out, as a table.
     *
     * <p>Its own screen rather than a card, because two hundred rows sorted three ways is not something that
     * belongs over the top of a map.
     */
    private void showBlocked() {
        if (network == null) {
            return;
        }
        if (blockedScreen == null) {
            blockedScreen = new BlockedScreen(new BlockedScreen.Hands() {
                @Override
                public void whois(String address,
                                  java.util.function.Consumer<com.kubo.model.network.WhoisSummary> done) {
                    // Only if the server has whois; otherwise the column simply stays empty rather than
                    // filling with failures.
                    if (!knownTools.contains(com.kubo.model.tools.Tool.WHOIS)) {
                        return;
                    }
                    runProbe(() -> com.kubo.tools.ProbeCommands.whois(address),
                            said -> done.accept(com.kubo.model.network.WhoisSummary.parse(said)));
                }

                @Override
                public void release(com.kubo.model.network.BlockedAddress one,
                                    java.util.function.Consumer<String> done) {
                    // A fail2ban ban is lifted in its jail; a firewall rule is a rule and is removed where the
                    // firewall card removes rules, which is a different act and is not offered here.
                    if (one.source() != com.kubo.model.network.BlockedAddress.Source.FAIL2BAN) {
                        done.accept("a firewall rule, not a ban");
                        return;
                    }
                    String jail = one.jail().contains(",") ? one.jail().split(",")[0].strip() : one.jail();
                    send(trouble -> {
                        done.accept(trouble);
                        readBlocked();
                    }, () -> network.unban(jail, one.address()));
                }

                @Override
                public void export(java.util.List<com.kubo.model.network.BlockedAddress> blocked,
                                   java.util.function.BiConsumer<Boolean, String> done) {
                    exportBlocked(blocked, done);
                }

                @Override
                public void back() {
                    showMap();
                }

                @Override
                public void reread() {
                    network.forget();
                    readBlocked();
                }
            }, java.time.Instant.now());
        }
        screens.getChildren().setAll(blockedScreen);
        showActions(false);
        readBlocked();
    }

    private void readBlocked() {
        if (network == null || blockedScreen == null) {
            return;
        }
        BlockedScreen screen = blockedScreen;
        // The answers as they come back: the jails, the database, the firewall rules. A blank table for four
        // seconds looks exactly like a server with nothing to show.
        screen.reading(true);
        screenJournal.start(t("reading"), who());
        Runnable stopWatching = screenJournal.follow(commands, CommandService.Origin.NETWORK);
        runWithRoot(() -> worker.execute(() -> {
            java.util.List<String> notes = new java.util.ArrayList<>();
            java.util.List<com.kubo.model.network.BlockedAddress> found;
            try {
                found = network.blocked(notes);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the blocked addresses failed", e);
                String why = reason(e);
                javafx.application.Platform.runLater(() -> {
                    stopWatching.run();
                    screenJournal.finish(com.kubo.i18n.Words.context("journal", "read"), why);
                    screen.unread(why);
                    com.kubo.ui.Missed.in(screen, this::readBlocked);
                });
                return;
            }
            String problem = String.join("  ", notes);
            javafx.application.Platform.runLater(() -> {
                stopWatching.run();
                screen.reading(false);
                screenJournal.finish(com.kubo.i18n.Words.context("journal", "read"), null);
                screen.show(found, problem);
            });
        }));
    }

    /**
     * Writes the journal wherever the operator wants it, and says so.
     *
     * <p>Through the shared save card rather than a status line: a save that says nothing is a save nobody
     * trusts, and on a slow disk it looks exactly like one that failed.
     */
    private void exportBlocked(java.util.List<com.kubo.model.network.BlockedAddress> blocked,
                               java.util.function.BiConsumer<Boolean, String> done) {
        com.kubo.ui.SaveCard card = com.kubo.ui.SaveCard.ask(
                getScene() == null ? null : getScene().getWindow(),
                com.kubo.i18n.Words.t("the blocked addresses"), "kubo-blocked.json",
                file -> com.kubo.model.network.BlockedExport.write(target, blocked, file,
                        java.time.Instant.now()),
                worker, this::hideOverlay);
        if (card == null) {
            // Cancelling the chooser is an answer, not an error.
            return;
        }
        done.accept(true, "");
        showOverlay(card);
    }

    private void showEdge() {
        java.time.Instant now = java.time.Instant.now();
        guard = new GuardCard(map.jails(), now, new GuardCard.Hands() {
            @Override
            public void ban(String jail, String address) {
                sendGuard(() -> network.ban(jail, address), address + " banned in " + jail);
            }

            @Override
            public void unban(String jail, String address) {
                sendGuard(() -> network.unban(jail, address), "Ban lifted on " + address);
            }

            @Override
            public void whois(String address, java.util.function.Consumer<String> done) {
                runProbe(() -> com.kubo.tools.ProbeCommands.whois(address), done);
            }
        }, this::hideOverlay);
        guard.setCanWhois(knownTools.contains(com.kubo.model.tools.Tool.WHOIS));
        showOverlay(guard);

        if (network == null) {
            guard.showCertificates(java.util.List.of(), now);
            return;
        }
        readCertificates(guard, now);
    }

    private void readCertificates(GuardCard opened, java.time.Instant now) {
        java.util.List<com.kubo.model.network.Vhost> vhosts = map.vhosts();
        runWithRoot(() -> worker.execute(() -> {
            java.util.List<com.kubo.model.network.Certificate> read;
            try {
                read = network.certificates(vhosts);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading the certificates failed", e);
                String why = reason(e);
                javafx.application.Platform.runLater(() -> {
                    opened.unreadCertificates(why);
                    com.kubo.ui.Missed.in(opened, () -> readCertificates(opened, java.time.Instant.now()));
                });
                return;
            }
            javafx.application.Platform.runLater(() -> opened.showCertificates(read, now));
        }));
    }

    /**
     * Bans an address in the first jail there is.
     *
     * <p>fail2ban bans per jail, and from the connection list there is no way to know which jail a stranger
     * belongs in. The first one is used, which on nearly every server is sshd, and the edge card is where a
     * specific jail can be chosen.
     */
    /**
     * Bans an address in the first jail, and tells the card that asked, whichever card it is.
     *
     * <p>It used to report only into THE EDGE, so a ban from the connections card, with THE EDGE closed, said
     * nothing to anybody: not that it worked, not that it failed.
     */
    private void banEverywhere(String address, java.util.function.Consumer<String> done) {
        if (map.jails().isEmpty() || network == null) {
            done.accept("no fail2ban jail");
            return;
        }
        String jail = map.jails().get(0).name();
        sendGuard(() -> network.ban(jail, address), address + " banned in " + jail, done);
    }

    /**
     * Runs a ban or an unban and reports into the card it was asked from.
     */
    private void sendGuard(java.util.function.Supplier<CommandEntry> work, String done) {
        sendGuard(work, done, trouble -> { });
    }

    /**
     * @param answered also told how it went, with null for a success, for a card other than THE EDGE
     */
    private void sendGuard(java.util.function.Supplier<CommandEntry> work, String done,
                           java.util.function.Consumer<String> answered) {
        if (network == null) {
            answered.accept("No connection.");
            return;
        }
        runWithRoot(() -> worker.execute(() -> {
            String trouble;
            try {
                CommandEntry result = work.get();
                trouble = result.success() ? null
                        : firstLine(result.error().isBlank() ? result.output() : result.error());
            } catch (IllegalArgumentException e) {
                // Kubo refusing to send it: its own words, not the server's.
                trouble = e.getMessage();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "A fail2ban action failed", e);
                trouble = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String said = trouble;
            javafx.application.Platform.runLater(() -> {
                if (guard != null) {
                    guard.report(said, done);
                }
                answered.accept(said);
                if (said == null) {
                    reread();
                }
            });
        }), () -> answered.accept("cancelled"));
    }

    /**
     * Every firewall rule, with the two edits the screen could not make.
     */
    private void showFirewall() {
        firewallCard = new FirewallCard(map.firewall(), ports.hostname(), new FirewallCard.Hands() {
            @Override
            public void allowFrom(String source, int port, Protocol protocol) {
                send(result -> changed(result, t("Port {0} opened to {1}", port, source)),
                        () -> network.allowFrom(source, port, protocol));
            }

            @Override
            public void denyFrom(String source, int port, Protocol protocol) {
                send(result -> changed(result, source.isBlank() ? t("Port {0} refused to everyone", port)
                                : t("Port {0} refused to {1}", port, source)),
                        () -> network.denyFrom(source, port, protocol));
            }

            @Override
            public void delete(com.kubo.model.network.Firewall.RuleGroup group) {
                send(result -> changed(result, t("Rule deleted")), () -> network.deleteRules(group));
            }

            @Override
            public void setOn(boolean on) {
                com.kubo.model.network.Firewall.Kind kind = map.firewall().kind();
                send(result -> changed(result, on ? t("The firewall is on") : t("The firewall is off")),
                        () -> network.switchFirewall(kind, on));
            }
        }, sshPort, map.endpoints(), map.edge(), this::hideOverlay);
        showOverlay(firewallCard);
    }

    /**
     * After a firewall change: says how it went, and on success brings the card back with the rules read again.
     *
     * <p>The card used to close after a delete. Left open it would have shown numbers that had just moved, and a
     * second delete from that list would have removed the wrong rule. Closed, nobody saw the rule go. Reopened
     * on the next reading, it shows the list as it now is.
     */
    private void changed(String trouble, String done) {
        firewallCard.report(trouble, done);
        if (trouble == null) {
            reopenFirewall = true;
            firewallNote = done;
            reread();
        }
    }

    /**
     * Leaves the map and gives the window to Nginx.
     *
     * <p>Not a card over the map. What a domain does is a list of rules, a pool behind it, a certificate with a
     * date on it and a log, and none of that reads in a box floating over something else.
     */
    private void showNginx() {
        if (nginx == null) {
            nginx = new NginxScreen(new NginxScreen.Hands() {
                @Override
                public void enable(String site, java.util.function.Consumer<String> done) {
                    send(trouble -> {
                        done.accept(trouble);
                        readNginx();
                    }, () -> network.enableSite(site));
                }

                @Override
                public void disable(String site, java.util.function.Consumer<String> done) {
                    send(trouble -> {
                        done.accept(trouble);
                        readNginx();
                    }, () -> network.disableSite(site));
                }

                @Override
                public void test(java.util.function.Consumer<String> done) {
                    send(done, () -> network.testNginx());
                }

                @Override
                public void reload(java.util.function.Consumer<String> done) {
                    send(trouble -> {
                        done.accept(trouble);
                        readNginx();
                    }, () -> network.reloadNginx());
                }

                @Override
                public void readFile(String path, java.util.function.Consumer<String> done) {
                    read(path, done, () -> network.nginxFile(path));
                }

                @Override
                public void readLog(String path, java.util.function.Consumer<String> done) {
                    read(path, done, () -> network.nginxLog(path, 300));
                }

                @Override
                public void reread() {
                    network.forget();
                    readNginx();
                }

                @Override
                public void newSite() {
                    showNewSite();
                }

                @Override
                public void showPort(int port) {
                    showPortOnMap(port);
                }

                @Override
                public void browse(String path) {
                    openPathPicker("What is in this folder", com.kubo.model.files.PathKind.FOLDER, path,
                            null);
                }

                @Override
                public void edit(String path) {
                    com.kubo.ui.files.FilesWindow.edit(connection, commands, root, path, saved -> readNginx());
                }

                @Override
                public void back() {
                    showMap();
                }
            });
        }
        if (!"?".equals(target)) {
            nginx.setMachine(hostOf(target));
        }
        screens.getChildren().setAll(nginx);
        // The ports' own actions go with the ports. What stays is the bar, which belongs to the window.
        showActions(false);
        readNginx();
    }

    /** The networks are drawn again there: the server only changes once its new map was looked at and agreed to. */
    public void showWiring() {
        showWiring("", "");
    }

    /** The same on one network, or on one container, empty for all of it. */
    private void showWiring(String net, String container) {
        if (network == null || connection == null) {
            return;
        }
        if (wiring == null) {
            wiring = new com.kubo.ui.wiring.WiringScreen(new com.kubo.wiring.WiringService(connection, commands, root.privilege(), network),
                    connection.target().username(), new com.kubo.ui.wiring.WiringScreen.Hands() {
                @Override
                public boolean rooted() {
                    return root.isElevated();
                }

                @Override
                public String never() {
                    return root.isPossible() ? "" : root.unavailableReason();
                }

                @Override
                public void root() {
                    runWithRoot(() -> { });
                }

                @Override
                public void read(NetworkMap map) {
                    NetworkScope.this.apply(map);
                }

                @Override
                public void back() {
                    showMap();
                }
            });
        }
        screens.getChildren().setAll(wiring);
        showActions(false);
        wiring.open(map.endpoints().isEmpty() ? null : map, net, container);
    }

    /**
     * The form that writes a new site.
     *
     * <p>The one thing in Kubo that writes a configuration file, so it shows the file before it writes it,
     * refuses to write over one that is already there, and leaves a refused site switched off rather than
     * deleting the only thing that says why Nginx refused it.
     */
    private void showNewSite() {
        if (network == null || nginx == null) {
            return;
        }
        showOverlay(new NewSiteCard(new NewSiteCard.Hands() {
            @Override
            public void exists(String site, java.util.function.Consumer<Boolean> done,
                               java.util.function.Consumer<String> unread) {
                runWithRoot(() -> worker.execute(() -> {
                    boolean there;
                    try {
                        there = network.siteExists(site);
                    } catch (RuntimeException e) {
                        LOG.log(System.Logger.Level.ERROR, "Looking for the site file failed", e);
                        javafx.application.Platform.runLater(() -> unread.accept(reason(e)));
                        return;
                    }
                    javafx.application.Platform.runLater(() -> done.accept(there));
                }));
            }

            @Override
            public void create(com.kubo.model.network.SiteDraft draft,
                               java.util.function.Consumer<String> done) {
                send(trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                    }
                    readNginx();
                }, () -> network.createSite(draft));
            }

            @Override
            public void delete(String site, java.util.function.Consumer<String> done) {
                send(trouble -> {
                    done.accept(trouble);
                    readNginx();
                }, () -> network.deleteSite(site));
            }

            @Override
            public void pick(com.kubo.model.files.PathKind kind, String start,
                             java.util.function.Consumer<String> chosen) {
                openPathPicker(switch (kind) {
                    case FOLDER -> "Pick the site's folder";
                    case CERTIFICATE -> "Pick the certificate";
                    case PRIVATE_KEY -> "Pick its private key";
                    case SOCKET -> "Pick the PHP-FPM socket";
                    case SCRIPT -> "Pick the script";
                    case PROGRAM -> "Pick the program";
                }, kind, start, chosen);
            }
        }, nginx.pools(), map.endpoints(), this::readNginx, this::hideOverlay));
    }

    /**
     * Opens a path picker over whatever is already open, listing through this screen's connection.
     *
     * @param chosen called with the path, or null to only look
     */
    private void openPathPicker(String title, com.kubo.model.files.PathKind kind, String start,
                                java.util.function.Consumer<String> chosen) {
        if (network == null) {
            return;
        }
        com.kubo.ui.PathPicker picker = new com.kubo.ui.PathPicker(title, kind,
                (path, done) -> worker.execute(() -> {
                    com.kubo.model.files.DirectoryListing listing;
                    try {
                        listing = network.listFolder(path);
                    } catch (RuntimeException e) {
                        LOG.log(System.Logger.Level.ERROR, "Listing a folder failed", e);
                        listing = com.kubo.model.files.DirectoryListing.failed(path,
                                e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    }
                    com.kubo.model.files.DirectoryListing read = listing;
                    javafx.application.Platform.runLater(() -> done.accept(read));
                }),
                start,
                folder -> {
                    hideTopOverlay();
                    if (chosen != null) {
                        chosen.accept(folder);
                    }
                },
                this::hideTopOverlay);
        if (kind.readsFirstLine()) {
            picker.setPeeker((path, done) -> worker.execute(() -> {
                String armour;
                try {
                    armour = network.pemArmour(path);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.ERROR, "Reading the first line of a file failed", e);
                    armour = "";
                }
                String line = armour;
                javafx.application.Platform.runLater(() -> done.accept(line));
            }));
        }
        showOverlayOnTop(picker);
    }

    /** A second card over the first, closed on its own without closing the one under it. */
    private StackPane topOverlay;

    private void showOverlayOnTop(Region card) {
        hideTopOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        topOverlay = new StackPane(scrim, card);
        topOverlay.setMinSize(0, 0);
        getChildren().add(topOverlay);
    }

    private void hideTopOverlay() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    /** Shows this port on the map, now or as soon as it was read. */
    public void showPort(int port) {
        if (wiring != null && screens.getChildren().contains(wiring)) {
            // What is being drawn there is not left for a look at a port.
            return;
        }
        wanted = port;
        if (!onMap()) {
            showMap();
        }
        takeWanted();
    }

    private void takeWanted() {
        map.endpoints().stream().filter(one -> one.port() == wanted).findFirst().ifPresent(one -> {
            wanted = 0;
            showEndpoint(one);
        });
    }

    /** Leaves the Nginx screen for the map, with this port picked on it. */
    private void showPortOnMap(int port) {
        showMap();
        for (com.kubo.model.network.Endpoint endpoint : map.endpoints()) {
            if (endpoint.socket().port() == port) {
                showEndpoint(endpoint);
                return;
            }
        }
    }

    /** Puts the map back, with its own masthead. */
    private void showMap() {
        screens.getChildren().setAll(mapView);
        screenJournal.dismiss();
        showActions(true);
        refresh(true);
    }

    /** True while the ports are on screen rather than the Nginx or the blocked screen. */
    private boolean onMap() {
        return !screens.getChildren().isEmpty() && screens.getChildren().get(0) == mapView;
    }

    private void showActions(boolean shown) {
        actionsBar.setVisible(shown);
        actionsBar.setManaged(shown);
    }

    /**
     * Reads everything the Nginx screen shows, in one go on the worker: the site files, the configuration and
     * the certificates it points at.
     */
    /**
     * Reads everything the Nginx screen shows, in one go on the worker: the machine afresh, so the ports and
     * the programs behind them are today's; what Nginx reads; and every site file as it is written, so a site
     * that is switched off still shows what it would do.
     */
    private void readNginx() {
        if (network == null || nginx == null) {
            return;
        }
        NginxScreen screen = nginx;
        screen.reading();
        screenJournal.start(t("reading"), who());
        Runnable stopWatching = screenJournal.follow(commands, CommandService.Origin.NETWORK);
        Runnable work = () -> {
            try {
                NetworkMap fresh = step("the network for Nginx", network::read, null);
                NetworkMap base = fresh == null ? map : fresh;
                NginxSites sites = step("the Nginx sites",
                        () -> NetworkCommands.parseSites(network.nginxSites().answered().output()), NginxSites.none());
                // What Nginx reads first, then the files it does not: a switched-off site is only in its file.
                java.util.List<com.kubo.model.network.Vhost> blocks = new java.util.ArrayList<>(base.vhosts());
                java.util.List<com.kubo.model.network.Upstream> pools =
                        new java.util.ArrayList<>(network.upstreams());
                String files = step("the site files", () -> network.nginxSiteFiles().answered().output(), "");
                java.util.Set<String> known = new java.util.HashSet<>();
                for (com.kubo.model.network.Vhost block : blocks) {
                    known.add(block.fileName());
                }
                for (com.kubo.model.network.Vhost block : NetworkCommands.parseNginx(files)) {
                    if (!known.contains(block.fileName())) {
                        blocks.add(block);
                    }
                }
                for (com.kubo.model.network.Upstream upstream : NetworkCommands.parseUpstreams(files)) {
                    if (pools.stream().noneMatch(other -> other.name().equals(upstream.name()))) {
                        pools.add(upstream);
                    }
                }
                java.util.List<com.kubo.model.network.Certificate> found =
                        step("the certificates", () -> network.certificates(blocks), java.util.List.of());
                // What else serves the web here, so a screen with no sites on it can say why rather than look
                // broken.
                java.util.List<com.kubo.model.network.WebServer> servers = network.webServers();
                javafx.application.Platform.runLater(() -> {
                    stopWatching.run();
                    if (fresh != null) {
                        apply(fresh);
                    }
                    screenJournal.finish(com.kubo.i18n.Words.context("journal", "read"), null);
                    screen.setServers(servers);
                    screen.show(sites, blocks, pools, found, base.endpoints());
                });
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading Nginx failed", e);
                String why = reason(e);
                javafx.application.Platform.runLater(() -> {
                    stopWatching.run();
                    screenJournal.finish(com.kubo.i18n.Words.context("journal", "read"), why);
                    screen.unread(why);
                    com.kubo.ui.Missed.in(screen, this::readNginx);
                });
            }
        };
        // Without root, what can be read is still read: the files are usually anybody's to open.
        runWithRoot(() -> worker.execute(work), () -> worker.execute(work));
    }

    /**
     * One step of a longer reading. An answer Kubo cannot make sense of costs only that step; no answer at all ends
     * the reading, because a page made of what is left would show sites and certificates as gone.
     */
    private static <T> T step(String what, java.util.function.Supplier<T> work, T otherwise) {
        try {
            return work.get();
        } catch (com.kubo.command.NoAnswer unsaid) {
            throw unsaid;
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Reading " + what + " failed", e);
            return otherwise;
        }
    }

    /**
     * Runs one read and hands back what the server printed, whether the command succeeded or not.
     */
    private void read(String what, java.util.function.Consumer<String> done,
                      java.util.function.Supplier<CommandEntry> work) {
        if (network == null) {
            done.accept("No connection.");
            return;
        }
        runWithRoot(() -> worker.execute(() -> {
            String text;
            try {
                CommandEntry result = work.get();
                text = result.output().isBlank() ? result.error() : result.output();
            } catch (IllegalArgumentException e) {
                // Kubo refusing to send it, in its own words.
                text = e.getMessage();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Reading " + what + " failed", e);
                text = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String answer = text;
            javafx.application.Platform.runLater(() -> done.accept(answer));
        }));
    }

    /**
     * Runs one command for a card and hands it back the reason it failed, or null.
     */
    private void send(java.util.function.Consumer<String> done, java.util.function.Supplier<CommandEntry> work) {
        if (network == null) {
            return;
        }
        runWithRoot(() -> worker.execute(() -> {
            String trouble;
            try {
                CommandEntry result = work.get();
                trouble = result.success() ? null
                        : firstLine(result.error().isBlank() ? result.output() : result.error());
            } catch (IllegalArgumentException e) {
                // Kubo refusing to send it, in its own words.
                trouble = e.getMessage();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "A network action failed", e);
                trouble = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String said = trouble;
            javafx.application.Platform.runLater(() -> {
                done.accept(said);
                if (said == null) {
                    reread();
                }
            });
        }));
    }

    /**
     * The probes: does the gateway answer, do the resolvers resolve, who owns this address.
     *
     * <p>Which buttons work depends on what the server has, so the tools are read first. The card opens
     * straight away all the same, with everything disabled until the answer comes.
     */
    private void showDiagnostics() {
        // Opens with what is already known about this server's tools. Waiting for a fresh look first meant the
        // card did not appear at all while the connection was busy, which reads as a button that does nothing.
        DiagnosticsCard[] card = new DiagnosticsCard[1];
        java.util.function.Consumer<java.util.Set<com.kubo.model.tools.Tool>> open = present -> {
            card[0] = new DiagnosticsCard(map.identity(), present, new DiagnosticsCard.Hands() {
                @Override
                public void probe(String title, java.util.function.Supplier<String> command,
                                  java.util.function.Consumer<String> done) {
                    runProbe(command, done);
                }

                @Override
                public void openTools() {
                    showTools();
                }
            }, NetworkScope.this::hideOverlay);
            showOverlay(card[0]);
        };
        open.accept(knownTools);
        // Then look again, in the background, and redraw the card only if the answer changed something.
        lookAtTools(found -> {
            if (overlay != null) {
                open.accept(found);
            }
        });
    }

    /**
     * Runs one probe. What the server printed is shown whether the command succeeded or not: a ping that gets
     * no reply fails, and its output is exactly the answer somebody clicked for.
     */
    private void runProbe(java.util.function.Supplier<String> command,
                          java.util.function.Consumer<String> done) {
        if (tools == null) {
            done.accept("No connection.");
            return;
        }
        String built;
        try {
            built = command.get();
        } catch (IllegalArgumentException e) {
            // Kubo refusing to send it, in its own words, before anything leaves.
            done.accept(e.getMessage());
            return;
        }
        worker.execute(() -> {
            String answer;
            try {
                CommandEntry result = tools.probe(built);
                String text = result.output().isBlank() ? result.error() : result.output();
                answer = text.isBlank() ? "(no output)" : text.strip();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "A probe failed", e);
                answer = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String said = answer;
            javafx.application.Platform.runLater(() -> done.accept(said));
        });
    }

    /** The programs Kubo works with; the picture is read again when some of them came, for it may show more. */
    private void showTools() {
        if (connection == null) {
            return;
        }
        com.kubo.ui.tools.ToolBoard.open(connection, commands, root, "network", this::showOverlay, this::hideOverlay, () -> {
            lookAtTools(found -> { });
            reread();
        });
    }

    // Building

    /**
     * The bar every screen has, then the actions. On the Nginx and blocked screens only the bar stays.
     */
    private VBox buildMasthead() {
        Label window = label(t("network"), "term-window");
        Label host = label("?".equals(target) ? "" : target, "term-window-quiet");
        RootButton rootButton = new RootButton(root,
                network == null ? RootButton.noVerification() : verification(), this::showOverlay, this::hideOverlay);
        // Beside root, because installing needs root and the two questions are asked in the same breath.
        Button toolbox = bar(t("tools"), event -> showTools());
        HBox identity = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("network"), window, host, toolbox, rootButton);

        actionsBar = buildRail();
        return new VBox(identity, actionsBar);
    }

    private HBox buildRail() {
        Button refresh = bar(t("re-read"), event -> reread(true));
        Button connections = bar(t("connections"), event -> showConnections());
        Button blocked = bar(com.kubo.i18n.Words.context("addresses", "blocked"), event -> showBlocked());
        Button rules = bar(t("firewall"), event -> showFirewall());
        Button sites = bar("nginx", event -> showNginx());
        Button editor = bar(t("network editor"), event -> showWiring());
        Button apps = bar(t("apps"), event -> showApps(null));
        Button users = bar(t("users"), event -> showUsers());
        Button edge = bar(t("bans & certificates"), event -> showEdge());
        Button diagnose = bar(t("diagnose"), event -> showDiagnostics());
        Button log = bar(t("log"), event -> toggleConsole(false));
        Button shell = bar(t("shell"), event -> toggleConsole(true));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox rail = new HBox(18, refresh, editor, connections, blocked, rules, sites, apps, users, edge, diagnose, spacer, log, shell);
        rail.setAlignment(Pos.CENTER_LEFT);
        rail.getStyleClass().addAll("home-nav", "redis-actions");
        return rail;
    }

    /**
     * Shows the log, or the shell, under the other frames; the same button again puts it away.
     */
    private void toggleConsole(boolean shell) {
        boolean shown = consoleTile.isVisible();
        boolean onShell = console.showingShell();
        if (shown && onShell == shell) {
            consoleTile.setVisible(false);
            consoleTile.setManaged(false);
            return;
        }
        if (shell) {
            console.showShell();
        } else {
            console.showLogs();
        }
        consoleTile.setVisible(true);
        consoleTile.setManaged(true);
    }

    private VBox buildInspector() {
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setHgap(16);
        actions.setVgap(8);
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        for (Region drawing : List.of(picture, whole)) {
            VBox.setVgrow(drawing, Priority.ALWAYS);
            drawing.setMinHeight(LEAST_PICTURE);
            drawing.setPrefHeight(LEAST_PICTURE);
        }
        VBox column = new VBox(14, portBox, picture, whole, here, actions, status);
        ScrollPane scroll = new ScrollPane(column);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        VBox holder = new VBox(scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        return holder;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().add("status-mode-live");
        statusMessage.setMinWidth(0);
        tunnelFact.setVisible(false);
        tunnelFact.setManaged(false);
        return new com.kubo.ui.FootBar(statusMode, statusMessage, tunnelFact, firewallFact, listeningFact, readFact);
    }

    private static Button bar(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(action);
        return button;
    }

    private static Button action(String text, String styleClass,
                                 javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add(styleClass);
        if (styleClass.equals("port-danger")) {
            button.getStyleClass().add("ghost-button");
        }
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(handler);
        return button;
    }

    private static String web(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    // Previews reach in through these.

    MachinePanel machineForPreview() {
        return machine;
    }

    NetworkTree ports() {
        return ports;
    }

    /** Only for the previews: a reading somebody asked for, part way through. */
    void readingForPreview(List<CommandEntry> answered) {
        watched = true;
        showReading();
        readingOverlay.showForPreview("reading", who(), answered);
        if (!answered.isEmpty()) {
            statusMessage.setText("$ " + answered.getLast().command());
        }
    }

    /** Only for the previews: the Nginx screen part way through its reading. */
    void screenReadingForPreview(List<CommandEntry> answered) {
        screenJournal.showForPreview("reading", who(), answered);
    }

    /** Only for the previews: the card that opens a port. */
    void portCardForPreview() {
        showPortCard(true, 8080, Protocol.TCP);
    }

    /** Only for the previews: the card that trusts addresses with a port, for a time. */
    void trustedCardForPreview() {
        PortCard card = portCard(true, 5432, Protocol.TCP);
        card.fillForPreview(List.of("198.51.100.7", "203.0.113.9"), 2, List.<String[]>of(
                new String[]{"this computer", "198.51.100.7"}, new String[]{"shop.example.com", "203.0.113.9"},
                new String[]{"backup-01", "198.51.100.40"}));
        showOverlay(card);
    }

    /** Only for the previews: the log open under the frames. */
    void showLogForPreview(List<CommandService.Logged> sent) {
        toggleConsole(false);
        console.showForPreview(sent);
    }

    /** Only for the previews: the shell open under the frames, part way through a command. */
    void showShellForPreview(List<String> printed) {
        toggleConsole(true);
        console.showShellForPreview(printed);
    }

    void showForPreview(NetworkMap read, int selectRow) {
        apply(read);
        if (selectRow >= 0 && selectRow < read.endpoints().size()) {
            showEndpoint(read.endpoints().get(selectRow));
        }
    }

    /** Only for the previews: puts the Nginx screen in the window, filled, without a server. */
    void showNginxForPreview(NginxScreen screen) {
        nginx = screen;
        screens.getChildren().setAll(screen);
        showActions(false);
    }

    /** Words of the shell itself, which say nothing of what is read. */
    private static final java.util.Set<String> SHELL = java.util.Set.of("echo", "printf", "for", "if", "while", "sh", "command", "cat", "{", "(");

    /** What a command reads, in a few words, for somebody who did not write it. */
    static String words(String command) {
        String text = command == null ? "" : command;
        if (text.startsWith("echo '@@links'")) {
            return t("interfaces");
        }
        if (text.contains("@@present")) {
            return "fail2ban";
        }
        if (text.contains("fail2ban.sqlite3")) {
            return t("ban history");
        }
        if (text.startsWith("for T in ufw")) {
            return t("which firewall");
        }
        if (text.contains("ufw status")) {
            return t("ufw rules");
        }
        if (text.contains("firewall-cmd")) {
            return t("firewalld rules");
        }
        if (text.contains("nft list")) {
            return t("nftables rules");
        }
        if (text.contains("iptables")) {
            return t("iptables rules");
        }
        if (text.contains("is-active")) {
            return t("firewall state");
        }
        if (text.contains("nginx -T")) {
            return t("nginx configuration");
        }
        if (text.contains("sites-enabled") || text.contains("/etc/nginx")) {
            return t("nginx files");
        }
        if (text.contains("caddy") || text.contains("apache2")) {
            return t("web servers");
        }
        if (text.contains("pm2")) {
            return t("pm2 apps");
        }
        if (text.contains("state established")) {
            return t("open connections");
        }
        if (text.contains("docker")) {
            return t("containers");
        }
        if (text.contains("openssl")) {
            return t("certificates");
        }
        if (text.contains("ss -") && text.contains("l")) {
            return t("listening sockets");
        }
        if (text.contains("ip -j -o addr") || text.contains("ip -j addr") || text.contains("ip addr")) {
            return t("addresses");
        }
        if (text.contains("ip -j route") || text.contains("ip route")) {
            return t("routes");
        }
        if (text.contains("resolv.conf") || text.contains("resolvectl")) {
            return t("dns resolvers");
        }
        // Otherwise the program's own name, past any VAR=value in front of it.
        for (String part : text.strip().split("\\s+")) {
            if (!part.contains("=") && !part.equals("sudo")) {
                return SHELL.contains(part) ? t("command") : part;
            }
        }
        return t("command");
    }
}
