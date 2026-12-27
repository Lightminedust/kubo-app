package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Road;
import com.kubo.links.Peer;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.servers.Cabinet.Stage;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The servers, and the way to each. On the left this computer, then the network it goes through: the internet, the
 * router of the house, a private one. Then each server, drawn as on the map of its own network: a cabinet with a
 * socket in its wall for what arrives, and inside it how it is doing, what it is for and what is wrong. A line
 * is lit when it goes through, dashed when it does not, and stopped where it stops. What one server uses on another
 * is a line from the first to the very port of the second.
 *
 * <p>When there are more servers than there is room for, the ones that do the same stand in one cabinet, and what goes
 * the same way between two cabinets is one line. What calls everybody, such as what measures them, is said in words:
 * its lines are drawn when it is looked at.
 */
final class FleetMap extends ClickMap {

    /**
     * One server.
     *
     * @param direct  true when this computer reaches it by itself, not through another server
     * @param road    the network it is reached through, or null while nobody looked
     * @param account who Kubo is there
     * @param address where it is reached, or empty when its name says it already
     * @param through the server it is jumped to from, or empty
     * @param root    true when root is in force there
     * @param answers how long it takes to answer, in milliseconds, or -1
     * @param vitals  its figures, or null when it is not read
     * @param busy    how busy its processor was at each reading
     * @param serving what answers on it, or null when it is not read
     * @param said    why there are no figures, in its colour, or empty
     * @param open    shows its screens
     */
    record Unit(Network.Node node, boolean direct, Road road, Stage stage, String account, String address,
                String through, boolean root, double answers, Vitals vitals, double[] busy, Serving serving,
                String said, Color saidColour, List<Cabinet.Verb> verbs, List<Cabinet.Notice> notices,
                Runnable open) {

        String id() {
            return node.id();
        }
    }

    /** A network servers are reached through. */
    private record Place(Road.Kind kind, String net, String name, String own, List<String> to) {
    }

    /**
     * Which servers stand together, and what goes between the cabinets once they do.
     *
     * @param stands what is in each cabinet, by the cabinet
     * @param homes  the cabinet each server stands in
     * @param ties   what goes between two cabinets: one line for all that goes the same way
     * @param words  the connections that are said in words, with no port at their end
     */
    private record Fold(Map<String, Folding.Stand> stands, Map<String, String> homes, List<FleetPlan.Tie> ties,
                        Set<Network.Edge> words) {

        String home(String id) {
            return homes.getOrDefault(id, id);
        }
    }

    /** Everything laid out for one size of the tile. */
    private record Look(double w, double h, List<Place> places, Fold fold, Map<String, Cabinet> cabinets,
                        FleetPlan plan) {
    }

    /** Whether a line of a server is picked, and whether the pointer is on it. */
    private record Lit(boolean on, boolean hot) {
        Color ink() {
            return on || hot ? TEXT : MapSigns.DIM;
        }
    }

    private static final Color COLD = Heart.ICE;
    /** How long the picture takes to draw itself, in seconds. */
    private static final double REVEAL_SECONDS = 1.4;
    /** How long to wait for a name to lead somewhere before the picture is drawn without it. */
    private static final double PATIENCE = 0.7;
    private static final double GHOST = 48;
    private static final int BARS = 24;
    /** A server that calls the same port of this many others is not a line to each. */
    static final int EVERYBODY = 4;
    /** A port this many cabinets call says how many they are. */
    private static final int CROWD = 7;

    private final Consumer<ServersMap.Item> pick;
    private final Map<String, Unit> units = new LinkedHashMap<>();
    private final Map<String, Network.Node> ghosts = new LinkedHashMap<>();
    private Network network;
    private ServersMap.Item picked;
    private Look look;
    /** How the servers were set out, and what for: it does not change from one reading to the next. */
    private int tried;
    private List<Object> triedFor = List.of();
    /** When the servers were first given, and when the picture began to draw itself; negative before. */
    private double given = -1;
    private double since = -1;

    FleetMap(Consumer<ServersMap.Item> pick) {
        super(true);
        this.pick = pick;
    }

    /** @param all every server, the ones of the session first */
    void show(Network network, List<Unit> all, ServersMap.Item picked) {
        this.network = network;
        this.picked = picked;
        units.clear();
        ghosts.clear();
        all.forEach(unit -> units.put(unit.id(), unit));
        Set<String> bridged = new HashSet<>();
        network.edges.stream().filter(edge -> edge.way() == Network.Way.BRIDGE).forEach(edge -> {
            bridged.add(edge.from());
            bridged.add(edge.to());
        });
        network.nodes.stream().filter(node -> node.kind() == Network.Kind.GHOST && bridged.contains(node.id()))
                .forEach(node -> ghosts.put(node.id(), node));
        look = null;
        if (given < 0) {
            given = System.nanoTime() / 1e9;
        }
        paint();
    }

    /** Draws once it is known where the servers are, rather than twice. */
    private boolean ready(double t) {
        if (since >= 0) {
            return true;
        }
        boolean known = units.values().stream().noneMatch(unit -> unit.direct() && unit.road() == null);
        if (known || t < given || t - given > PATIENCE) {
            since = t < given ? 0 : t;
            return true;
        }
        return false;
    }

    // What there is to draw

    private Look look(double w, double h) {
        if (look == null || look.w() != w || look.h() != h) {
            look = laidOut(w, h);
        }
        return look;
    }

    /** As much as there is room for, in as few columns as that takes. */
    private Look laidOut(double w, double h) {
        List<Place> places = places();
        boolean chained = places.size() > 1 && places.get(0).kind() == Road.Kind.INTERNET
                && places.get(1).kind() == Road.Kind.HOUSE && !places.get(0).own().isEmpty()
                && places.get(0).own().equals(places.get(1).own());
        boolean under = FleetPlan.fitsUnder(places.size(), chained);
        FleetPlan.Words words = new FleetPlan.Words(half(t("this PC"), own(places)), places.stream().mapToDouble(place ->
                half(name(place), said(place))).max().orElse(0));
        List<FleetPlan.Tie> ties = ties();
        List<Folding.Try> tries = Folding.tries(ones(places, ties), (int) Math.max(8, (h - 130) / Cabinet.MEMBER));
        // A figure that moves changes how tall a cabinet is: that is no reason to set them all out anew.
        List<Object> now = List.of(w, h, units.values().stream().map(unit -> unit.id() + unit.stage()
                + (unit.vitals() == null) + (unit.serving() == null)).toList(), ties.size());
        int first = now.equals(triedFor) ? Math.min(tried, tries.size() - 1) : 0;
        triedFor = now;
        Look least = null;
        for (tried = first; tried < tries.size(); tried++) {
            Folding.Try one = tries.get(tried);
            boolean tight = one.size() != Folding.Size.WHOLE;
            Fold fold = fold(one.stands(), ties);
            Map<String, Contents.Plugged> plugged = plugged(fold);
            List<FleetPlan.Across> all = across(fold, w, words, under);
            for (int level = Contents.first(one.size()); level <= Contents.last(one.size()); level++) {
                for (FleetPlan.Across at : all) {
                    Map<String, Cabinet> cabinets = cabinets(fold, plugged, level, at);
                    if (cabinets.values().stream().mapToDouble(Cabinet::tall).sum() > h * at.count()
                            || cabinets.values().stream().anyMatch(Cabinet::cut)) {
                        // However they are placed.
                        continue;
                    }
                    for (FleetPlan.Stack stack : FleetPlan.Stack.values()) {
                        Look look = laidOut(w, h, places, chained, fold, at, cabinets, tight, stack);
                        if (look.plan().tall() <= h + 0.5) {
                            return look;
                        }
                        least = least == null || look.plan().tall() < least.plan().tall() - 1 ? look : least;
                    }
                }
            }
        }
        // It scrolls whatever is left out, as little as it can.
        tried = first;
        if (least != null) {
            return least;
        }
        Fold fold = fold(tries.get(tries.size() - 1).stands(), ties);
        FleetPlan.Across at = across(fold, w, words, under).get(0);
        return laidOut(w, h, places, chained, fold, at, cabinets(fold, plugged(fold), Contents.last(Folding.Size.SMALL),
                at), true, FleetPlan.Stack.COLUMNS);
    }

    private List<FleetPlan.Across> across(Fold fold, double w, FleetPlan.Words words, boolean under) {
        List<String> ids = new ArrayList<>(fold.stands().keySet());
        ids.addAll(ghosts.keySet());
        return FleetPlan.Across.all(ids, ghosts.keySet(), fold.ties(), w, words, under);
    }

    /** The servers, as far as it decides which of them can stand together. */
    private List<Folding.One> ones(List<Place> places, List<FleetPlan.Tie> ties) {
        Set<String> alone = new HashSet<>();
        Set<String> use = new HashSet<>();
        Set<String> used = new HashSet<>();
        fold(units.keySet().stream().map(id -> new Folding.Stand(List.of(id), "", true)).toList(), ties).ties()
                .forEach(tie -> {
            if (edge(tie).way() != Network.Way.FLOW) {
                alone.addAll(List.of(tie.from(), tie.to()));
            } else if (!tie.quiet()) {
                use.add(tie.from());
                used.add(tie.to());
            }
        });
        return units.values().stream().map(unit -> new Folding.One(unit.id(), unit.node().name(), net(places, unit.id())
                + " " + unit.through() + " " + Network.portOf(network.servers.get(unit.id())),
                alone.contains(unit.id()) || !unit.direct(), use.contains(unit.id()), used.contains(unit.id()),
                unit.serving() == null ? null : Contents.programs(unit, List.of()).stream().map(Serving.Program::name)
                .collect(Collectors.toSet()))).toList();
    }

    /** What goes between the servers, once these stand together. */
    private Fold fold(List<Folding.Stand> all, List<FleetPlan.Tie> ties) {
        Map<String, Folding.Stand> stands = new LinkedHashMap<>();
        Map<String, String> homes = new HashMap<>();
        for (Folding.Stand stand : all) {
            stands.put(stand.id(), stand);
            stand.ids().forEach(id -> homes.put(id, stand.id()));
        }
        // The connections open now that go the same way are one line; anything else has its own.
        record Way(String from, String leaves, String to, String end, Network.Edge own) {
        }
        Map<Way, List<Network.Edge>> ways = new LinkedHashMap<>();
        for (FleetPlan.Tie tie : ties) {
            Network.Edge edge = edge(tie);
            String from = homes.getOrDefault(tie.from(), tie.from());
            String to = homes.getOrDefault(tie.to(), tie.to());
            if (!from.equals(to)) {
                ways.computeIfAbsent(new Way(from, tie.leaves(), to, own(stands.get(to), tie.to(), tie.end()),
                        edge.way() == Network.Way.FLOW ? null : edge), key -> new ArrayList<>()).add(edge);
            }
        }
        Map<String, Integer> called = new HashMap<>();
        Map<String, Integer> callers = new HashMap<>();
        ways.keySet().stream().filter(way -> way.own() == null).forEach(way -> {
            called.merge(way.from() + " " + port(way.end()), 1, Integer::sum);
            callers.merge(way.to() + " " + way.end(), 1, Integer::sum);
        });
        List<FleetPlan.Tie> drawn = new ArrayList<>();
        Set<Network.Edge> words = Collections.newSetFromMap(new IdentityHashMap<>());
        ways.forEach((way, edges) -> {
            boolean everybody = way.own() == null && (called.get(way.from() + " " + port(way.end())) >= EVERYBODY
                    || measures(edges.get(0)));
            boolean crowd = way.own() == null && callers.get(way.to() + " " + way.end()) >= CROWD;
            if (everybody) {
                words.addAll(edges);
                // The ones beside it in its own cabinet are of them too.
                edges.forEach(edge -> ties.stream().map(FleetMap::edge).filter(other -> other.from().equals(edge.from())
                        && edge.toEnd().equals(other.toEnd()) && way.from().equals(homes.get(other.to())))
                        .forEach(words::add));
            }
            drawn.add(new FleetPlan.Tie(edges, way.from(), everybody || crowd ? null : way.leaves(), way.to(),
                    everybody ? null : way.end(), everybody || crowd));
        });
        return new Fold(stands, homes, drawn, words);
    }

    /** The end a line arrives at: of servers that do not do the same, each has its own ports. */
    private static String own(Folding.Stand stand, String id, String end) {
        return stand == null || stand.same() ? end : end + "@" + id;
    }

    private boolean measures(Network.Edge edge) {
        Unit unit = units.get(edge.to());
        return unit != null && edge.toEnd() != null && measures(unit.serving(), port(edge.toEnd()));
    }

    /** Whether what answers on this port of a server only measures it. */
    static boolean measures(Serving serving, int port) {
        Serving.Program one = serving == null ? null : serving.on(port);
        return one != null && one.kind() == ServiceKind.GAUGE;
    }

    private static Network.Edge edge(FleetPlan.Tie tie) {
        return tie.what() instanceof Network.Edge edge ? edge : edges(tie).get(0);
    }

    /** All that goes along a line. */
    @SuppressWarnings("unchecked")
    private static List<Network.Edge> edges(FleetPlan.Tie tie) {
        return (List<Network.Edge>) tie.what();
    }

    private Map<String, Contents.Plugged> plugged(Fold fold) {
        Map<String, Contents.Plugged> all = new LinkedHashMap<>();
        fold.stands().forEach((home, stand) -> {
            Unit unit = units.get(stand.ids().get(0));
            List<Network.Edge> calls = fold.words().stream().filter(edge -> stand.ids().contains(edge.from())).toList();
            List<String> who = calls.stream().map(Network.Edge::from).distinct().toList();
            all.put(home, new Contents.Plugged(doors(stand, fold), stand.many() ? List.of() : guests(unit),
                    stand.many() ? List.of() : pipes(unit.id()), (int) calls.stream().map(Network.Edge::to).distinct()
                    .count(), stand.many() && who.size() == 1 ? network.nameOf(who.get(0)) : "",
                    new ServersMap.Calls(who)));
        });
        return all;
    }

    private Map<String, Cabinet> cabinets(Fold fold, Map<String, Contents.Plugged> plugged, int level,
                                          FleetPlan.Across at) {
        // A line that does not come from the left arrives at the other wall.
        Set<String> rights = fold.ties().stream().filter(tie -> !tie.quiet() && tie.end() != null
                && !FleetPlan.pipe(tie.end()) && at.column(tie.from()) >= at.column(tie.to())
                && (FleetPlan.SSH.equals(tie.end()) || fold.stands().containsKey(tie.to())
                && fold.stands().get(tie.to()).many())).map(FleetPlan.Tie::to).collect(Collectors.toSet());
        Map<String, Cabinet> all = new LinkedHashMap<>();
        fold.stands().forEach((home, stand) -> all.put(home, stand.many() ? Contents.of(units(stand), stand.title(),
                stand.same(), plugged.get(home), level, at.wide, rights.contains(home)) : Contents.of(units.get(home),
                plugged.get(home), level, at.wide, rights.contains(home))));
        return all;
    }

    private List<Unit> units(Folding.Stand stand) {
        return stand.ids().stream().map(units::get).toList();
    }

    /** Which network a server is reached through, or -1 when another server leads to it. */
    private static int net(List<Place> places, String id) {
        int net = places.size() - 1;
        while (net >= 0 && !places.get(net).to().contains(id)) {
            net--;
        }
        return net;
    }

    private Look laidOut(double w, double h, List<Place> places, boolean chained, Fold fold, FleetPlan.Across at,
                         Map<String, Cabinet> cabinets, boolean tight, FleetPlan.Stack stack) {
        List<FleetPlan.Item> items = new ArrayList<>();
        cabinets.forEach((home, cabinet) -> items.add(new FleetPlan.Item(home, net(places, fold.stands().get(home).ids()
                .get(0)), cabinet.tall(), cabinet.ends())));
        ghosts.keySet().forEach(id -> {
            Map<String, Double> ends = new LinkedHashMap<>();
            fold.ties().stream().filter(tie -> tie.to().equals(id)).forEach(tie -> ends.put(tie.end(), GHOST / 2));
            items.add(new FleetPlan.Item(id, -1, GHOST, ends));
        });
        double pc = MapSigns.laptopTall(at.pcWide) / 2;
        return new Look(w, h, places, fold, cabinets, new FleetPlan(at, places.stream().map(place -> size(place,
                at.globe)).toList(), chained, pc + 2, pc + 16 + MapSigns.WORDS + 5, items, fold.ties(), tight, stack, h));
    }

    /** The networks the servers are reached through, the internet first. */
    private List<Place> places() {
        Map<String, Place> all = new LinkedHashMap<>();
        for (Unit unit : units.values()) {
            if (!unit.direct()) {
                continue;
            }
            Road road = unit.road() == null ? Road.UNKNOWN : unit.road();
            boolean one = road.kind() == Road.Kind.INTERNET || road.kind() == Road.Kind.ELSEWHERE;
            String net = one ? "" : road.net();
            all.computeIfAbsent(road.kind() + " " + net + " " + road.name(), key -> new Place(road.kind(), net,
                    road.name(), road.own(), new ArrayList<>())).to().add(unit.id());
        }
        return all.values().stream().sorted(Comparator.comparing(Place::kind).thenComparing(Place::net)).toList();
    }

    private FleetPlan.Net size(Place place, double globe) {
        double words = 16 + MapSigns.WORDS * said(place).size() + 6;
        return switch (place.kind()) {
            case INTERNET -> new FleetPlan.Net(globe, globe, globe + words);
            case HOUSE -> new FleetPlan.Net(MapSigns.ROUTER_WIDE / 2, MapSigns.ROUTER_TALL / 2 + 13,
                    MapSigns.ROUTER_TALL / 2 + words);
            case MEMBERS, INSIDE -> new FleetPlan.Net(MapSigns.SIGN_WIDE / 2, MapSigns.SIGN_TALL / 2,
                    MapSigns.SIGN_TALL / 2 + words);
            case ELSEWHERE, UNKNOWN -> new FleetPlan.Net(13, 13, 13 + words);
        };
    }

    /** How far the words under a sign go sideways from its middle. */
    private static double half(String name, List<String> under) {
        return Math.max(width(name, HEADING), under.stream().mapToDouble(one -> width(one, SMALL)).max()
                .orElse(0)) / 2 + 3;
    }

    private static Color colour(Road.Kind kind) {
        return switch (kind) {
            case INTERNET -> MapSigns.MAGENTA;
            case HOUSE -> MapSigns.HOUSE;
            case MEMBERS -> MapSigns.SAPPHIRE;
            case INSIDE -> MapSigns.VIOLET;
            case ELSEWHERE, UNKNOWN -> MUTED;
        };
    }

    /** What the network a server is reached through is called. */
    static String name(Road road) {
        return name(road.kind(), road.name(), road.net());
    }

    private static String name(Place place) {
        return cut(name(place.kind(), place.name(), place.net()), HEADING, 112);
    }

    private static String name(Road.Kind kind, String called, String net) {
        return switch (kind) {
            case INTERNET -> t("internet");
            case HOUSE -> t("local network");
            case MEMBERS -> called;
            case INSIDE -> net.isEmpty() ? "localhost" : t("virtual network");
            case ELSEWHERE -> t("another network");
            case UNKNOWN -> t("no address");
        };
    }

    /** What is said under the sign of a network: where servers see this computer come from, or its addresses. */
    private List<String> said(Place place) {
        if (place.kind() == Road.Kind.INTERNET) {
            // Something in front of a server can hide where it is called from: a private address is not this one's.
            return network.pcSeen.isEmpty() || ListeningPort.exposureOf(network.pcSeen)
                    != ListeningPort.Exposure.PUBLIC ? List.of() : List.of(t("seen as"), network.pcSeen);
        }
        return place.net().isEmpty() ? List.of() : List.of(place.net());
    }

    private String ssh(Unit unit) {
        return "tcp:" + Network.portOf(network.servers.get(unit.id()));
    }

    /** The end a line of the network arrives at: the port Kubo enters by is not called by its number. */
    private String end(String id, String end) {
        Unit unit = units.get(id);
        return end != null && unit != null && end.equals(ssh(unit)) ? FleetPlan.SSH : end;
    }

    /** What goes between servers, from the one that uses the other. */
    private List<FleetPlan.Tie> ties() {
        List<FleetPlan.Tie> all = new ArrayList<>();
        for (Network.Edge edge : network.edges) {
            if (!there(edge.from()) || !there(edge.to())) {
                continue;
            }
            if (edge.way() == Network.Way.LINK || edge.way() == Network.Way.PEER) {
                all.add(new FleetPlan.Tie(edge, edge.from(), null, edge.to(), FleetPlan.SSH));
            } else if (edge.way() == Network.Way.FLOW) {
                // Through a bridge, it leaves by the bridge.
                boolean bridged = pipes(edge.from()).stream().anyMatch(pipe -> pipe.end().equals(edge.fromEnd()));
                all.add(new FleetPlan.Tie(edge, edge.from(), bridged ? edge.fromEnd() : null, edge.to(),
                        end(edge.to(), edge.toEnd())));
            } else if (edge.way() == Network.Way.BRIDGE) {
                // Both ways: it follows whatever else goes between the two.
                boolean back = network.edges.stream().anyMatch(one -> one.way() != Network.Way.BRIDGE
                        && one.from().equals(edge.to()) && one.to().equals(edge.from()));
                String end = end(edge);
                all.add(back ? new FleetPlan.Tie(edge, edge.to(), end, edge.from(), end)
                        : new FleetPlan.Tie(edge, edge.from(), end, edge.to(), end));
            }
        }
        return all;
    }

    /** The end of a bridge, in both its servers. */
    private static String end(Network.Edge bridge) {
        return "if:" + bridge.label();
    }

    private boolean there(String id) {
        return units.containsKey(id) || ghosts.containsKey(id);
    }

    /** The port a cabinet is entered by, then the ones other servers are connected to. */
    private List<Cabinet.Door> doors(Folding.Stand stand, Fold fold) {
        List<Cabinet.Door> all = new ArrayList<>();
        List<Unit> here = units(stand);
        Unit unit = here.get(0);
        String id = unit.id();
        Network.Edge link = stand.many() ? null : network.edges.stream().filter(edge -> edge.way() == Network.Way.LINK
                && edge.to().equals(id)).findFirst().orElse(null);
        boolean open = here.stream().anyMatch(one -> one.stage() == Stage.OPEN);
        Color colour = !open ? MUTED : link != null ? link.colour() : colour(unit.road() == null ? Road.Kind.UNKNOWN
                : unit.road().kind());
        String answers = Cabinet.answers(open ? unit.answers() : -1);
        ServersMap.Item group = stand.many() ? new ServersMap.Group(stand.ids()) : null;
        all.add(new Cabinet.Door(FleetPlan.SSH, Network.portOf(network.servers.get(id)), colour, unit.account(),
                unit.root(), unit.address(), link != null ? link.label() : "", link != null ? link.colour() : MUTED,
                answers, group != null ? group : link != null ? link.item() : new ServersMap.Machine(id)));
        Map<String, List<Network.Edge>> arriving = new LinkedHashMap<>();
        network.edges.stream().filter(edge -> edge.way() == Network.Way.FLOW && stand.ids().contains(edge.to())
                && !stand.ids().contains(edge.from()) && edge.toEnd() != null && !edge.toEnd().equals(ssh(unit))
                && !fold.words().contains(edge)).sorted(Comparator.comparingInt(edge -> port(edge.toEnd())))
                .forEach(edge -> arriving.computeIfAbsent(own(stand, edge.to(), edge.toEnd()), end -> new ArrayList<>())
                .add(edge));
        arriving.forEach((end, edges) -> {
            int port = port(end);
            Network.Edge first = edges.get(0);
            long callers = edges.stream().map(Network.Edge::from).distinct().count();
            int count = edges.stream().mapToInt(Network.Edge::count).sum();
            String who = callers > 1 ? t("{0} servers", callers) : network.nameOf(first.from())
                    + (count > 1 ? " ×" + count : "");
            all.add(new Cabinet.Door(end, port, first.colour(), program(units.get(first.to()), port), false, "", who,
                    MUTED, "", !stand.same() ? new ServersMap.Port(first.to(), port) : group != null ? group
                    : edges.size() > 1 ? new ServersMap.Port(id, port) : first.item()));
        });
        return all;
    }

    /** The port of an end: 5432 for "tcp:5432", whoever's it is. */
    private static int port(String end) {
        return Integer.parseInt(end.substring(end.indexOf(':') + 1).replaceFirst("@.*$", ""));
    }

    /** What answers on a port, as far as it was read. */
    private String program(Unit unit, int port) {
        Serving.Program one = unit.serving() == null ? null : unit.serving().on(port);
        Network.Terminal terminal = unit.node().terminal("tcp:" + port);
        String said = one != null && !one.name().isEmpty() ? one.name() : terminal == null ? "" : terminal.sub();
        return said.isEmpty() ? t("unknown") : Contents.brief(said);
    }

    /** The accounts other machines come in with. */
    private List<Cabinet.Guest> guests(Unit unit) {
        List<Cabinet.Guest> all = new ArrayList<>();
        for (Network.Edge edge : network.edges) {
            if (edge.way() == Network.Way.PEER && edge.to().equals(unit.id())
                    && edge.item() instanceof ServersMap.In in) {
                Peer peer = in.peer();
                all.add(new Cabinet.Guest(network.nameOf(edge.from()), peer.closed() ? t("needs root")
                        : ServersMap.access(peer.access()), peer.closed() ? MUTED : edge.colour(), 0, edge.item()));
            }
        }
        return all;
    }

    private List<Cabinet.Pipe> pipes(String id) {
        List<Cabinet.Pipe> all = new ArrayList<>();
        for (Network.Edge edge : network.edges) {
            if (edge.way() == Network.Way.BRIDGE && (edge.from().equals(id) || edge.to().equals(id))) {
                Network.Joined joined = edge.item() instanceof ServersMap.Bridged item ? network.bridge(item) : null;
                all.add(new Cabinet.Pipe(end(edge), edge.label(), joined == null ? "" : Network.word(joined.state()),
                        edge.colour(), edge.item()));
            }
        }
        return all;
    }

    // What belongs together

    /** The cabinets of the servers what is picked is about; empty when nothing is. */
    private Set<String> near(Fold fold) {
        Set<String> all = new HashSet<>();
        if (picked == null || picked instanceof ServersMap.Machine machine && machine.id().equals(Network.PC)) {
            return all;
        }
        if (picked instanceof ServersMap.Machine machine) {
            all.add(machine.id());
        } else if (picked instanceof ServersMap.Port port) {
            all.add(port.id());
        } else if (picked instanceof ServersMap.Works works) {
            all.add(works.id());
        } else if (picked instanceof ServersMap.Group group) {
            all.addAll(group.ids());
        } else if (picked instanceof ServersMap.Calls calls) {
            all.addAll(calls.from());
        }
        network.edges.stream().filter(edge -> lit(fold, edge)).forEach(edge -> {
            all.add(edge.from());
            all.add(edge.to());
        });
        return all.stream().map(fold::home).collect(Collectors.toSet());
    }

    private boolean lit(Fold fold, Network.Edge edge) {
        if (edge.way() == Network.Way.SSH) {
            return false;
        }
        if (edge.item().equals(picked)) {
            return true;
        }
        if (picked instanceof ServersMap.Group group) {
            return group.ids().contains(edge.from()) || group.ids().contains(edge.to());
        }
        if (picked instanceof ServersMap.Calls calls) {
            return calls.from().contains(edge.from()) && fold.words().contains(edge);
        }
        if (picked instanceof ServersMap.Machine machine) {
            return edge.from().equals(machine.id()) || edge.to().equals(machine.id());
        }
        return picked instanceof ServersMap.Port port && edge.to().equals(port.id())
                && ("tcp:" + port.port()).equals(edge.toEnd());
    }

    // Drawing

    @Override
    protected double content(double width) {
        return network == null ? 0 : look(width, getHeight()).plan().tall();
    }

    @Override
    protected double across(double width) {
        return network == null ? 0 : look(width, getHeight()).plan().at().total;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (network == null || !ready(t)) {
            return;
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        Look now = look(w, h);
        if (picked != null) {
            // The ground: a click on nothing lets go of what is picked.
            hit(0, 0, w, h, () -> pick.accept(null));
        }
        double done = t < since || since == 0 ? 1 : Math.min(1, (t - since) / REVEAL_SECONDS);
        double dx = -slide();
        double dy = -offset();
        Set<String> near = near(now.fold());
        String hot = null;
        for (FleetPlan.Box box : now.plan().boxes()) {
            hot = over(box.x + dx, box.y + dy, box.wide, box.item.tall()) ? box.item.id() : hot;
        }
        gc.save();
        gc.translate(dx, dy);
        out(gc, now, t, done);
        ways(gc, now, near, hot, t, done);
        between(gc, now, near, hot, t, done);
        gc.restore();
        for (FleetPlan.Box box : now.plan().boxes()) {
            double shown = MapSigns.share(done, 0.4, 1, box.column, now.plan().at().count(), 0.3);
            double alpha = shown * (near.isEmpty() || near.contains(box.item.id()) ? 1 : MapSigns.FAR);
            Folding.Stand stand = now.fold().stands().get(box.item.id());
            if (stand != null) {
                cabinet(gc, now, box, stand, dx, dy, alpha);
            } else {
                ghost(gc, now, box, ghosts.get(box.item.id()), dx, dy, alpha);
            }
        }
        marks(gc, now, near, dx, dy, done);
        signs(gc, now, dx, dy, t, done);
    }

    // Where it all starts

    private boolean any(Set<String> ids, Stage stage) {
        return ids.stream().anyMatch(id -> units.containsKey(id) && units.get(id).stage() == stage);
    }

    /** What stands for a line several servers have in common: it goes through if it does for one of them. */
    private Stage together(Set<String> ids) {
        for (Stage one : new Stage[]{Stage.OPEN, Stage.COMING, Stage.WAKING}) {
            if (any(ids, one)) {
                return one;
            }
        }
        return ids.size() == 1 && units.containsKey(ids.iterator().next()) ? units.get(ids.iterator().next()).stage()
                : Stage.REST;
    }

    /** From this computer to each network; to the internet through the router when they share it. */
    private void out(GraphicsContext gc, Look now, double t, double done) {
        FleetPlan plan = now.plan();
        FleetPlan.Across at = plan.at();
        double drawn = MapSigns.share(done, 0.08, 0.32, 0, 1, 0.24);
        double pcTall = MapSigns.laptopTall(at.pcWide);
        for (int i = 0; i < now.places().size(); i++) {
            Place place = now.places().get(i);
            double y = plan.sign(i);
            Set<String> to = new LinkedHashSet<>(place.to());
            FleetPlan.Net size = size(place, at.globe);
            Strand way;
            if (plan.chained() && i == 0) {
                way = Strand.line(at.net, plan.sign(1) - MapSigns.ROUTER_TALL / 2, at.net, y + size.below());
            } else if (at.under) {
                way = plan.pc() > y ? Strand.line(at.pc, plan.pc() - pcTall / 2, at.pc, y + size.below())
                        : Strand.line(at.pc, plan.pc() + pcTall / 2 + 16 + MapSigns.WORDS + 5, at.pc, y - size.above()
                        + (place.kind() == Road.Kind.HOUSE ? 13 : 0));
            } else {
                way = bend(at.pc + at.pcWide * 0.38, plan.pc(), at.net - size.half(), y);
            }
            if (plan.chained() && i == 1) {
                // What goes to the internet goes through the router too.
                to.addAll(now.places().get(0).to());
            }
            Stage stage = together(to);
            line(gc, way.upTo(drawn), stage == Stage.OPEN || stage == Stage.COMING || stage == Stage.WAKING ? stage
                    : Stage.REST, colour(place.kind()), false, drawn >= 1, t, i * 0.4);
        }
    }

    private static Strand bend(double x1, double y1, double x2, double y2) {
        double middle = (x1 + x2) / 2;
        return Strand.cubic(x1, y1, middle, y1, middle, y2, x2, y2);
    }

    private static void line(GraphicsContext gc, Strand strand, Stage stage, Color colour, boolean lit, boolean goes,
                             double t, double offset) {
        switch (stage) {
            case OPEN -> MapSigns.strand(gc, strand, colour, lit, goes, t, offset);
            case REACHES -> MapSigns.strand(gc, strand, colour, lit, false, t, offset);
            case COMING -> MapSigns.strand(gc, strand, MapSigns.AMBER, lit, goes, t * 1.6, offset);
            case WAKING -> MapSigns.strand(gc, strand, COLD, lit, goes, t * 0.6, offset);
            case REFUSED -> MapSigns.dashed(gc, strand, MapSigns.ALERT, true);
            case SILENT -> {
                // Nothing is known of what is after the place it is lost.
                double lost = goes ? 1 - stopped(strand, stage) / strand.length() : 1;
                MapSigns.dashed(gc, strand.between(0, lost), MapSigns.ALERT, true);
                if (lost < 1) {
                    MapSigns.dashed(gc, strand.between(lost, 1), MUTED, lit);
                }
            }
            case ASKS -> MapSigns.dashed(gc, strand, MapSigns.AMBER, true);
            case REST -> MapSigns.dashed(gc, strand, MUTED, lit);
        }
    }

    private void signs(GraphicsContext gc, Look now, double dx, double dy, double t, double done) {
        FleetPlan plan = now.plan();
        FleetPlan.Across at = plan.at();
        ServersMap.Item item = new ServersMap.Machine(Network.PC);
        double shown = MapSigns.share(done, 0.16, 0.4, 0, 1, 0.24);
        double x = at.net + dx;
        for (int i = 0; i < now.places().size(); i++) {
            Place place = now.places().get(i);
            double y = plan.sign(i) + dy;
            FleetPlan.Net size = size(place, at.globe);
            boolean hot = hit(x - size.half() - 6, y - size.above(), size.half() * 2 + 12, size.above() + size.below(),
                    () -> pick.accept(item));
            gc.setGlobalAlpha(shown);
            double words = y;
            switch (place.kind()) {
                case INTERNET -> {
                    gc.setGlobalAlpha(1);
                    Earth.draw(gc, x, y, at.globe * (0.7 + 0.3 * shown), t, MapSigns.faded(MapSigns.MAGENTA, shown));
                    words += at.globe;
                }
                case HOUSE -> {
                    MapSigns.router(gc, x, y, false, hot);
                    words += MapSigns.ROUTER_TALL / 2;
                }
                case MEMBERS -> {
                    MapSigns.members(gc, x, y, false, hot);
                    words += MapSigns.SIGN_TALL / 2;
                }
                case INSIDE -> {
                    MapSigns.inside(gc, x, y, false, hot);
                    words += MapSigns.SIGN_TALL / 2;
                }
                default -> {
                    MapSigns.apart(gc, x, y, place.kind() == Road.Kind.ELSEWHERE, false, hot);
                    words += 13;
                }
            }
            MapSigns.words(gc, x, words + 15, name(place), colour(place.kind()), said(place), shown);
        }
        double here = MapSigns.share(done, 0, 0.16, 0, 1, 0.16);
        double pc = plan.pc() + dy;
        double tall = MapSigns.laptopTall(at.pcWide);
        boolean hot = hit(at.pc + dx - at.pcWide / 2 - 4, pc - tall / 2 - 4, at.pcWide + 8, tall + 40,
                () -> pick.accept(item));
        gc.setGlobalAlpha(here);
        MapSigns.laptop(gc, at.pc + dx, pc, at.pcWide, item.equals(picked), hot);
        MapSigns.words(gc, at.pc + dx, pc + tall / 2 + 16, t("this PC"), MapSigns.HOUSE, own(now.places()), here);
    }

    /** This computer's own address, on its house's network when it is on one. */
    private static List<String> own(List<Place> places) {
        return places.stream().filter(place -> !place.own().isEmpty()).min(Comparator.comparing(place ->
                place.kind() != Road.Kind.HOUSE)).map(place -> List.of(place.own())).orElse(List.of());
    }

    // The lines

    private void ways(GraphicsContext gc, Look now, Set<String> near, String hot, double t, double done) {
        List<FleetPlan.Piece> all = now.plan().pieces();
        for (int i = 0; i < all.size(); i++) {
            FleetPlan.Piece piece = all.get(i);
            double drawn = piece.socket() == null ? MapSigns.share(done, 0.28, 0.5, 0, 1, 0.2)
                    : MapSigns.share(done, 0.4, 0.86, i, all.size(), 0.3);
            if (drawn <= 0) {
                continue;
            }
            boolean bright = near.isEmpty() || piece.to().stream().anyMatch(near::contains);
            boolean lit = bright && !near.isEmpty() || hot != null && piece.to().contains(hot);
            gc.setGlobalAlpha(bright ? 1 : MapSigns.FAR);
            line(gc, piece.strand().upTo(drawn), together(servers(now, piece.to())), colour(now.places()
                    .get(piece.net()).kind()), lit, drawn >= 1, t, i * 0.37 % 1);
            gc.setGlobalAlpha(1);
        }
    }

    private static Set<String> servers(Look now, Set<String> homes) {
        return homes.stream().flatMap(home -> now.fold().stands().get(home).ids().stream()).collect(Collectors.toSet());
    }

    /** What goes between the cabinets; what is only said in words shows its lines when it is looked at. */
    private void between(GraphicsContext gc, Look now, Set<String> near, String hot, double t, double done) {
        List<FleetPlan.Wire> all = new ArrayList<>(now.plan().wires());
        now.plan().quiets().stream().filter(wire -> wire.from.item.id().equals(hot) || wire.to.item.id().equals(hot)
                || edges(wire.tie).stream().anyMatch(edge -> lit(now.fold(), edge))).forEach(all::add);
        for (int i = 0; i < all.size(); i++) {
            FleetPlan.Wire wire = all.get(i);
            double drawn = MapSigns.share(done, 0.62, 1, i, all.size(), 0.26);
            if (drawn <= 0) {
                continue;
            }
            Network.Edge edge = edges(wire.tie).stream().filter(Network.Edge::live).findFirst()
                    .orElse(edge(wire.tie));
            boolean bright = near.isEmpty() || edges(wire.tie).stream().anyMatch(one -> lit(now.fold(), one));
            boolean lit = !near.isEmpty() && bright || wire.from.item.id().equals(hot)
                    || wire.to.item.id().equals(hot);
            gc.setGlobalAlpha(bright ? 1 : MapSigns.FAR);
            Strand strand = wire.strand.upTo(drawn);
            Color colour = edge.colour();
            double offset = i * 0.29 % 1;
            if (edge.way() == Network.Way.BRIDGE) {
                // Two walls, and what goes both ways between them.
                for (int side : new int[]{-1, 1}) {
                    Strand wall = strand.offset(side * 2.6);
                    if (edge.live()) {
                        MapSigns.strand(gc, side < 0 ? wall : wall.reversed(), colour, lit, drawn >= 1, t, offset
                                + side * 0.2);
                    } else {
                        MapSigns.dashed(gc, wall, colour, true);
                    }
                }
            } else if (edge.way() == Network.Way.LINK) {
                Unit to = units.get(edge.to());
                line(gc, strand, to == null ? Stage.REST : to.stage(), colour, lit, drawn >= 1, t, offset);
            } else if (edge.live()) {
                MapSigns.strand(gc, strand, colour, lit, drawn >= 1, t, offset);
            } else {
                MapSigns.dashed(gc, strand, colour, lit);
            }
            if (wire.tie.leaves() == null) {
                point(gc, strand.at(0), colour);
            }
            if (wire.tie.end() == null && drawn >= 1) {
                point(gc, strand.at(strand.length()), colour);
            }
            gc.setGlobalAlpha(1);
        }
    }

    private static void point(GraphicsContext gc, double[] at, Color colour) {
        gc.setFill(colour);
        gc.fillOval(at[0] - 2.5, at[1] - 2.5, 5, 5);
    }

    /** Where a line that does not go through is stopped, and by what. */
    private void marks(GraphicsContext gc, Look now, Set<String> near, double dx, double dy, double done) {
        if (done < 1) {
            return;
        }
        for (FleetPlan.Piece piece : now.plan().pieces()) {
            if (piece.socket() != null) {
                // Of servers that stand together, each says by itself what stops it.
                mark(gc, units.get(piece.socket().item.id()), piece.strand(), near, dx, dy);
            }
        }
        for (FleetPlan.Wire wire : now.plan().wires()) {
            if (edge(wire.tie).way() == Network.Way.LINK) {
                mark(gc, units.get(edge(wire.tie).to()), wire.strand, near, dx, dy);
            }
        }
    }

    /** How far from its end: on the way when nobody answers, at the door when the server says no or asks first. */
    private static double stopped(Strand strand, Stage stage) {
        return stage == Stage.SILENT ? Math.min(strand.length() / 2, 58) : 13;
    }

    private void mark(GraphicsContext gc, Unit unit, Strand strand, Set<String> near, double dx, double dy) {
        Stage stage = unit == null ? Stage.OPEN : unit.stage();
        if (stage != Stage.ASKS && stage != Stage.REFUSED && stage != Stage.SILENT) {
            return;
        }
        double[] at = strand.at(strand.length() - stopped(strand, stage));
        double x = at[0] + dx;
        double y = at[1] + dy;
        gc.setGlobalAlpha(near.isEmpty() || near.contains(unit.id()) ? 1 : MapSigns.FAR);
        gc.setFill(WELL);
        gc.fillOval(x - 9, y - 9, 18, 18);
        if (stage == Stage.ASKS) {
            sign(gc, Glyph.Kind.LOCK, x - 7, y - 7.5, 14, unit.saidColour());
        } else {
            stop(gc, x, y, MapSigns.ALERT);
        }
        gc.setGlobalAlpha(1);
    }

    // A server, or the ones that stand together

    private void cabinet(GraphicsContext gc, Look now, FleetPlan.Box box, Folding.Stand stand, double dx, double dy,
                         double alpha) {
        double x = box.x + dx;
        double y = box.y + dy;
        double wide = box.wide;
        double tall = box.item.tall();
        if (y > getHeight() + 20 || y + tall < -20 || alpha <= 0) {
            return;
        }
        List<Unit> here = units(stand);
        Unit unit = here.get(0);
        ServersMap.Item item = stand.many() ? new ServersMap.Group(stand.ids()) : new ServersMap.Machine(unit.id());
        boolean open = here.stream().anyMatch(one -> one.stage() == Stage.OPEN);
        boolean on = item.equals(picked);
        boolean hot = hit(x, y - 7, wide, tall + 7, () -> pick.accept(item), stand.many() ? null : unit.open());
        gc.setGlobalAlpha(alpha);
        MapSigns.cabinet(gc, x, y, wide, tall, open ? MapSigns.CYAN : MUTED, on ? 0.075 : hot ? 0.045
                : open ? 0.025 : 0.012, on ? 1 : open ? 0.75 : 0.55);
        Cabinet cabinet = now.cabinets().get(stand.id());
        if (stand.many()) {
            String title = Contents.title(here);
            title(gc, !title.isEmpty() ? title : here.size() == units.size() ? t("servers") : t("others"),
                    t("{0} servers", here.size()), open, x, y, wide);
        } else {
            edge(gc, unit, open, cabinet.small(), x, y, wide);
        }
        double from = y;
        double left = x + Cabinet.INSET;
        double room = cabinet.room();
        for (Cabinet.Placed one : cabinet.rows()) {
            double middle = y + one.y();
            Cabinet.Row row = one.row();
            if (row instanceof Cabinet.Beside beside) {
                row = beside.row();
                if (row instanceof Cabinet.Member member) {
                    // What it hangs from passes behind its port.
                    member(gc, member, x, wide, room, from, middle);
                    row = beside;
                }
                beside(gc, box, beside.door(), x, wide, middle, alpha);
                from = middle + 10;
            }
            if (row instanceof Cabinet.Door door) {
                door(gc, box, door, x, wide, middle, alpha);
                from = middle + 10;
            } else if (row instanceof Cabinet.Heads heads) {
                heads(gc, heads, left, room, middle);
            } else if (row instanceof Cabinet.Member member) {
                member(gc, member, x, wide, room, from, middle);
                from = middle;
            } else if (row instanceof Cabinet.Guest guest) {
                guest(gc, guest, x, wide, from, middle);
                from = middle;
            } else if (row instanceof Cabinet.Pipe pipe) {
                pipe(gc, box, pipe, x, wide, middle, alpha);
            } else if (row instanceof Cabinet.Figure figure) {
                figure(gc, cabinet, figure, left, room, middle);
            } else if (row instanceof Cabinet.Figures figures) {
                figures(gc, figures, left, room, middle);
            } else if (row instanceof Cabinet.Program program) {
                program(gc, program, x, wide, middle);
            } else if (row instanceof Cabinet.Programs programs) {
                Lit lit = row(gc, programs.item(), x, wide, middle, programs.tall(), 19);
                write(gc, programs.family(), left, middle, MUTED, SMALL);
                names(gc, programs.words(), programs.more(), lit, left + programs.from(), left + room, middle, LABEL);
            } else if (row instanceof Cabinet.Names names) {
                Lit lit = row(gc, names.item(), x, wide, middle, names.tall(), 19);
                names(gc, names.words(), names.more(), lit, left, left + room, middle, SMALL);
            } else if (row instanceof Cabinet.Trouble trouble) {
                trouble(gc, trouble, left, room, middle);
            } else if (row instanceof Cabinet.Words words) {
                write(gc, cut(words.words(), SMALL, room + 6), left, middle, words.ink(), SMALL);
            } else if (row instanceof Cabinet.Verbs verbs) {
                verbs(gc, verbs, left, room + 6, middle);
            }
        }
        gc.setGlobalAlpha(1);
    }

    /** Its name, and on the other side the system it runs, with its heat when it has a sensor. */
    private static void edge(GraphicsContext gc, Unit unit, boolean open, boolean small, double x, double y,
                             double wide) {
        String system = open && !small && unit.vitals() != null ? Cabinet.system(unit.vitals().os()) : "";
        String heat = open && !small ? Cabinet.heat(unit.vitals()) : "";
        String beside = heat + (heat.isEmpty() || system.isEmpty() ? "" : "  ") + system;
        if (width(unit.node().name(), NAME) + width(beside, SMALL) > wide - 54) {
            beside = heat;
        }
        title(gc, unit.node().name(), beside, open, x, y, wide);
    }

    private static void title(GraphicsContext gc, String name, String beside, boolean open, double x, double y,
                              double wide) {
        double room = wide - 32 - (beside.isEmpty() ? 0 : width(beside, SMALL) + 20);
        MapSigns.onEdge(gc, cut(name, NAME, room), x + 16, y, open ? MapSigns.CYAN : KuboCard.LIGHT, NAME);
        if (!beside.isEmpty()) {
            MapSigns.onEdge(gc, beside, x + wide - 14 - width(beside, SMALL), y, MUTED, SMALL);
        }
    }

    /** What the figures are: over each, or one after another in their colours when the figures are piled. */
    private static void heads(GraphicsContext gc, Cabinet.Heads heads, double x, double room, double y) {
        boolean piled = heads.at().piled();
        double end = x + room;
        for (int i = heads.all().size() - 1; i >= 0; i--) {
            Cabinet.Figure figure = heads.all().get(i);
            // A word longer than its figures ends with them, and leaves room for the one before it.
            double last = end - width(figure.label(), SMALL);
            double left = piled ? last : Math.min(x + heads.at().lefts()[i], last);
            write(gc, figure.label(), left, y, piled ? figure.colour() : MUTED, SMALL);
            end = left - 9;
        }
    }

    /** One of the servers that stand together: its name, and its figures or why there are none. */
    private void member(GraphicsContext gc, Cabinet.Member member, double x, double wide, double room, double from,
                        double y) {
        ServersMap.Item item = new ServersMap.Machine(member.unit().id());
        double tall = member.tall();
        boolean on = item.equals(picked);
        boolean hot = hit(x + 14, y - tall / 2, wide - 18, tall, () -> pick.accept(item), member.unit().open());
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(x + 26, y - tall / 2, wide - 32, tall);
        }
        MapSigns.branch(gc, x + 14, from, y, MapSigns.DIM);
        double left = x + Cabinet.INSET;
        double end = left + room;
        Cabinet.Columns at = member.at();
        Color ink = (on || hot) && member.ink().equals(MapSigns.DIM) ? TEXT : member.ink();
        if (!member.said().isEmpty()) {
            Color colour = member.unit().said().isEmpty() ? MUTED : member.unit().saidColour();
            double name = write(gc, member.name(), left, y, ink, at.font());
            String said = cut(member.said(), SMALL, end - left - name - 10);
            write(gc, said, at.piled() ? end - width(said, SMALL) : Math.min(left + at.lefts()[0], end - width(said,
                    SMALL)), y, colour, SMALL);
            return;
        }
        write(gc, cut(member.name(), at.font(), at.names()), left, y, ink, at.font());
        if (at.works() > 0) {
            write(gc, cut(member.work(), SMALL, at.lefts()[0] - at.works() - 8), left + at.works(), y, MUTED, SMALL);
        }
        if (at.piled()) {
            pile(gc, member.figures(), left + at.lefts()[0], y, at.wide());
            return;
        }
        for (int i = 0; i < member.figures().size(); i++) {
            Cabinet.Figure figure = member.figures().get(i);
            double start = left + at.lefts()[i];
            double each = at.wide();
            double value = width("100 %", SMALL) + 7;
            // A figure is a bar until there is little left of it: then it is a number.
            boolean both = each > value + 26;
            if (both || !figure.high()) {
                gauge(gc, figure, start, y, both ? each - value : each);
            }
            if (both || figure.high()) {
                writeTo(gc, figure.value(), both ? start + each : start + width(figure.value(), SMALL), y,
                        figure.share() < 0 ? MUTED : figure.high() ? figure.colour() : TEXT, SMALL);
            }
        }
    }

    /** The figures of a server one over another. */
    private static void pile(GraphicsContext gc, List<Cabinet.Figure> figures, double left, double y, double across) {
        double top = Math.round(y) - 5;
        for (Cabinet.Figure figure : figures) {
            bar(gc, figure, left, top, across, 2);
            top += 4;
        }
    }

    /** What is picked or pointed at is lit across the server, from its wall. */
    private Lit row(GraphicsContext gc, ServersMap.Item item, double x, double wide, double y, double tall,
                    double left) {
        return row(gc, item, itself(item), x, wide, y, tall, left);
    }

    /** Whether a line of a cabinet is what is picked, rather than the whole of it. */
    private boolean itself(ServersMap.Item item) {
        return item.equals(picked) && !(item instanceof ServersMap.Machine) && !(item instanceof ServersMap.Group);
    }

    private Lit row(GraphicsContext gc, ServersMap.Item item, boolean on, double x, double wide, double y, double tall,
                    double left) {
        boolean hot = hit(x + left, y - tall / 2, wide - left - 4, tall, () -> pick.accept(item));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(x + 19, y - tall / 2 + 1, wide - 25, tall - 2);
        }
        return new Lit(on, hot);
    }

    private void door(GraphicsContext gc, FleetPlan.Box box, Cabinet.Door door, double x, double wide, double y,
                      double alpha) {
        boolean right = box.rights.contains(door.end());
        boolean left = box.lefts.contains(door.end()) || !right;
        boolean on = itself(door.item()) || picked instanceof ServersMap.Port port && port.port() == door.port()
                && port.id().equals(box.item.id());
        Lit lit = row(gc, door.item(), on, x, wide, y, door.tall(), left ? -23 : 0);
        for (double wall : left && right ? new double[]{x, x + wide} : new double[]{left ? x : x + wide}) {
            socket(gc, door, wall, y, lit, alpha);
        }
        double from = x + Cabinet.INSET;
        double end = x + wide - (right ? Cabinet.PORT : Cabinet.RIGHT);
        double top = door.two() ? y - 7.5 : y;
        double low = door.two() ? y + 8 : y;
        // Where the first line ends, and the second.
        double below = end - (door.time().isEmpty() ? 0 : 9 + writeTo(gc, door.time(), end, low, MUTED, SMALL));
        double beside = door.two() ? end : below;
        if (door.low() && door.note().isEmpty()) {
            write(gc, cut(door.said(), SMALL, below - from), from, low, door.saidInk(), SMALL);
        } else if (door.low()) {
            below -= 9 + writeTo(gc, door.said(), below, low, door.saidInk(), SMALL);
        } else if (!door.said().isEmpty()) {
            beside -= 9 + writeTo(gc, door.said(), beside, top, door.saidInk(), SMALL);
        }
        double room = beside - from - (door.root() ? 8 + width("root", SMALL) : 0);
        double at = from + write(gc, cut(door.name(), LABEL, room), from, top, lit.ink(), LABEL);
        if (door.root()) {
            at += 8 + write(gc, "root", at + 8, top, MapSigns.ALERT, SMALL);
        }
        double note = door.two() ? from : at + 9;
        write(gc, cut(door.note(), SMALL, (door.two() ? below : beside) - note), note, low, MUTED, SMALL);
    }

    /** The port alone: what is level with it is not about it. */
    private void beside(GraphicsContext gc, FleetPlan.Box box, Cabinet.Door door, double x, double wide, double y,
                        double alpha) {
        boolean right = box.rights.contains(door.end()) && !box.lefts.contains(door.end());
        double wall = right ? x + wide : x;
        boolean on = itself(door.item());
        boolean hot = hit(wall - MapSigns.SOCKET / 2, y - 12, MapSigns.SOCKET, 24, () -> pick.accept(door.item()));
        socket(gc, door, wall, y, new Lit(on, hot), alpha);
    }

    private static void socket(GraphicsContext gc, Cabinet.Door door, double wall, double y, Lit lit, double alpha) {
        gc.setGlobalAlpha(1);
        MapSigns.socketWell(gc, wall, y);
        gc.setGlobalAlpha(alpha);
        MapSigns.socket(gc, String.valueOf(door.port()), wall, y, door.colour(), lit.on(), lit.hot());
    }

    private void guest(GraphicsContext gc, Cabinet.Guest guest, double x, double wide, double from, double y) {
        Lit lit = row(gc, guest.item(), x, wide, y, guest.tall(), 14);
        MapSigns.branch(gc, x + 14, from, y, MapSigns.DIM);
        double end = x + wide - Cabinet.RIGHT;
        if (guest.more() > 0) {
            end -= more(gc, guest.more(), end, y) + 8;
        }
        double said = writeTo(gc, guest.said(), end, y, guest.ink(), SMALL);
        double left = x + Cabinet.INSET;
        write(gc, cut(guest.name(), SMALL, end - said - 9 - left), left, y, lit.ink(), SMALL);
    }

    private void pipe(GraphicsContext gc, FleetPlan.Box box, Cabinet.Pipe pipe, double x, double wide, double y,
                      double alpha) {
        Lit lit = row(gc, pipe.item(), x, wide, y, pipe.tall(), 0);
        boolean right = box.rights.contains(pipe.end());
        double wall = right ? x + wide : x;
        gc.setGlobalAlpha(1);
        gc.setFill(WELL);
        gc.fillOval(wall - 6.5, y - 6.5, 13, 13);
        gc.setGlobalAlpha(alpha);
        MapSigns.mouth(gc, wall, y, pipe.colour(), lit.on() || lit.hot());
        double end = x + wide - (right ? 16 : Cabinet.RIGHT);
        double said = writeTo(gc, pipe.said(), end, y, pipe.colour(), SMALL);
        double from = x + Cabinet.INSET;
        write(gc, cut(pipe.name(), LABEL, end - said - 9 - from), from, y, lit.ink(), LABEL);
    }

    /** "+3": how many are not said. Gives back how wide it is, nothing when all are. */
    private static double more(GraphicsContext gc, int count, double right, double y) {
        return count == 0 ? 0 : writeTo(gc, "+" + count, right, y, MUTED, SMALL);
    }

    /** One figure: its name, how it was or how full it is, the figure, and out of how much when there is room. */
    private static void figure(GraphicsContext gc, Cabinet cabinet, Cabinet.Figure figure, double x, double room,
                               double y) {
        double of = 0;
        for (Cabinet.Placed one : cabinet.rows()) {
            if (one.row() instanceof Cabinet.Figure other) {
                of = Math.max(of, width(other.of(), SMALL));
            }
        }
        double value = width("100 %", SMALL);
        double graph = room - cabinet.margin() - 10 - value - (of == 0 ? 0 : of + 12);
        if (graph < 46) {
            graph += of == 0 ? 0 : of + 12;
            of = 0;
        }
        int bar = graph >= BARS * 4 ? 4 : 3;
        int bars = (int) Math.max(6, Math.min(BARS, Math.floor(graph / bar)));
        double left = Math.round(x + cabinet.margin());
        double across = bars * bar - 1;
        write(gc, figure.label(), x, y, MUTED, SMALL);
        if (figure.past() != null) {
            past(gc, figure, left, y, bars, bar);
        } else {
            gauge(gc, figure, left, y, across);
        }
        writeTo(gc, figure.value(), left + across + 10 + value, y, figure.share() < 0 ? MUTED
                : figure.high() ? figure.colour() : TEXT, SMALL);
        if (of > 0) {
            writeTo(gc, figure.of(), x + room, y, MUTED, SMALL);
        }
    }

    /** How it was at each of the last readings, the newest at the right. */
    private static void past(GraphicsContext gc, Cabinet.Figure figure, double left, double y, int bars, int bar) {
        double[] all = figure.past();
        double base = Math.round(y) + 5;
        for (int i = 0; i < bars; i++) {
            int at = all.length - bars + i;
            double x = left + i * bar;
            if (at < 0) {
                gc.setFill(RULE);
                gc.fillRect(x, base - 1, bar - 1, 1);
            } else {
                double tall = Math.max(1, Math.round(all[at] * 11));
                gc.setFill(MapSigns.faded(figure.colour(), i == bars - 1 ? 1 : 0.62));
                gc.fillRect(x, base - tall, bar - 1, tall);
            }
        }
    }

    private static void gauge(GraphicsContext gc, Cabinet.Figure figure, double left, double y, double across) {
        bar(gc, figure, left, Math.round(y) - 2, across, 4);
    }

    private static void bar(GraphicsContext gc, Cabinet.Figure figure, double left, double top, double across,
                            double tall) {
        gc.setFill(RULE);
        gc.fillRect(left, top, across, tall);
        if (figure.share() > 0) {
            gc.setFill(figure.colour());
            gc.fillRect(left, top, Math.max(1, across * figure.share()), tall);
        }
    }

    /** The three side by side, each over its own thread. */
    private static void figures(GraphicsContext gc, Cabinet.Figures figures, double x, double room, double y) {
        int count = figures.all().size();
        double even = (room - 10 * (count - 1)) / count;
        // One over the other they are as wide as each other, unless a word needs more than its share.
        boolean alike = figures.two() && figures.all().stream().allMatch(one -> words(one, true) <= even);
        double words = alike ? 0 : figures.all().stream().mapToDouble(one -> words(one, figures.two())).sum();
        double apart = figures.two() ? 10 : Math.min(16, Math.max(9, (room - words) / (count - 1)));
        double more = (room - words - apart * (count - 1)) / count;
        double thread = Math.round(figures.two() ? y + 13 : y + 6);
        double left = x;
        for (Cabinet.Figure figure : figures.all()) {
            double each = more + (alike ? 0 : words(figure, figures.two()));
            write(gc, figure.label(), left, figures.two() ? y - 9 : y - 3, MUTED, SMALL);
            if (figures.two()) {
                write(gc, figure.value(), left, y + 4, figure.colour(), SMALL);
            } else {
                writeTo(gc, figure.value(), left + each, y - 3, figure.colour(), SMALL);
            }
            gc.setFill(RULE);
            gc.fillRect(left, thread, each, 2);
            gc.setFill(figure.colour());
            gc.fillRect(left, thread, each * Math.max(0, figure.share()), 2);
            left += each + apart;
        }
    }

    /** How wide a figure is with what it is, beside it or over it. */
    private static double words(Cabinet.Figure figure, boolean two) {
        return two ? Math.max(width(figure.label(), SMALL), width(figure.value(), SMALL))
                : width(figure.label() + " " + figure.value(), SMALL);
    }

    /** What it is for, its name, then its ports: each leads to itself, the rest to what the program is about. */
    private void program(GraphicsContext gc, Cabinet.Program program, double x, double wide, double y) {
        Lit lit = row(gc, program.item(), x, wide, y, program.tall(), 19);
        double left = x + Cabinet.INSET;
        write(gc, program.family(), left, y, MUTED, SMALL);
        double name = left + program.from();
        write(gc, cut(program.name(), LABEL, program.ports() - 8), name, y, lit.ink(), LABEL);
        double at = name + program.ports();
        for (Serving.Run run : program.runs()) {
            double chip = MapSigns.chip(run.words());
            // Many ports that follow each other are one thing to look at.
            ServersMap.Item item = run.count() > 1 || program.on() == null ? program.item()
                    : new ServersMap.Port(program.on(), run.from());
            boolean on = picked instanceof ServersMap.Port port && port.id().equals(program.on())
                    && run.from() <= port.port() && port.port() <= run.to();
            boolean hot = hit(at - 2, y - 10, chip + 4, 20, () -> pick.accept(item));
            MapSigns.chip(gc, run.words(), at, y, chip, Cabinet.ink(run.local()), on, hot);
            at += chip + Cabinet.NEXT;
        }
        if (program.more() > 0) {
            write(gc, "+" + program.more(), at, y, MUTED, SMALL);
        }
    }

    /** Several programs by their names, and how many are not said at the end of the line. */
    private static void names(GraphicsContext gc, String words, int count, Lit lit, double from, double end, double y,
                              Font font) {
        double more = more(gc, count, end, y);
        write(gc, cut(words, font, end - from - (more == 0 ? 0 : more + 10)), from, y, lit.ink(), font);
    }

    private void trouble(GraphicsContext gc, Cabinet.Trouble trouble, double x, double room, double y) {
        Cabinet.Notice notice = trouble.notice();
        double more = more(gc, trouble.more(), x + room, y);
        double free = room - (more == 0 ? 0 : more + 9);
        String words = cut(width(notice.words(), SMALL) <= free ? notice.words() : notice.brief(), SMALL, free);
        double wide = width(words, SMALL);
        boolean hot = hit(x - 12, y - 8, wide + 18, 17, notice.act());
        gc.setFill(notice.colour());
        gc.fillRect(x - 12, y - 2, 4, 4);
        write(gc, words, x, y, hot ? TEXT : notice.colour(), SMALL);
        if (hot) {
            line(gc, x, y + 7, x + wide, y + 7, notice.colour());
        }
    }

    private void verbs(GraphicsContext gc, Cabinet.Verbs verbs, double x, double room, double y) {
        double words = verbs.all().stream().mapToDouble(verb -> width(verb.words(), SMALL)).sum();
        double gap = Math.max(6, Math.min(15, (room - words) / Math.max(1, verbs.all().size() - 1)));
        double left = x;
        for (Cabinet.Verb verb : verbs.all()) {
            if (left + width(verb.words(), SMALL) <= x + room + 1) {
                left += verb(gc, verb.words(), left, y, verb.colour(), verb.act()) + gap;
            }
        }
    }

    /** A machine Kubo holds nothing of: only the other end of a bridge is known. */
    private void ghost(GraphicsContext gc, Look now, FleetPlan.Box box, Network.Node node, double dx, double dy,
                       double alpha) {
        double x = box.x + dx;
        double y = box.y + dy;
        double tall = box.item.tall();
        boolean on = node.item().equals(picked);
        boolean hot = hit(x, y - 7, box.wide, tall + 7, () -> pick.accept(node.item()));
        gc.setGlobalAlpha(alpha);
        gc.setFill(WELL);
        gc.fillRoundRect(x, y, box.wide, tall, 8, 8);
        gc.setStroke(MapSigns.faded(MUTED, on || hot ? 1 : 0.6));
        gc.setLineWidth(1);
        gc.setLineDashes(4, 4);
        gc.strokeRoundRect(x + 0.5, y + 0.5, box.wide - 1, tall - 1, 8, 8);
        gc.setLineDashes();
        MapSigns.onEdge(gc, cut(node.name(), NAME, box.wide - 32), x + 16, y, KuboCard.LIGHT, NAME);
        write(gc, cut(node.under(), SMALL, box.wide - Cabinet.INSET - Cabinet.RIGHT), x + Cabinet.INSET, y + tall / 2,
                MUTED, SMALL);
        for (FleetPlan.Wire wire : now.plan().wires()) {
            if (wire.to == box) {
                MapSigns.mouth(gc, box.lefts.contains(wire.tie.end()) ? x : x + box.wide, wire.y2 + dy,
                        edge(wire.tie).colour(), on || hot);
            }
        }
        gc.setGlobalAlpha(1);
    }

    /** Brings a server in sight. */
    void reveal(String id) {
        FleetPlan.Box box = box(id);
        if (box != null) {
            reveal(box.y - 12, box.bottom() + 10);
            revealAcross(box.x - 30, box.right() + 10);
            paint();
        }
    }

    /** Where the cabinet of a server stands, as last laid out. */
    FleetPlan.Box box(String id) {
        return look == null ? null : look.plan().box(look.fold().home(id));
    }
}
