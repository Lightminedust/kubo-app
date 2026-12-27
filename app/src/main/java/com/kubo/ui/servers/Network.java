package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.bridge.Bridge;
import com.kubo.bridge.BridgeRead;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.links.Link;
import com.kubo.links.Links;
import com.kubo.links.Peer;
import com.kubo.session.Server;
import com.kubo.ui.KuboCard;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The session as one network, made from what was read, around the server this screen belongs to: this computer,
 * every server of the session, the accounts other servers come in with, the WireGuard bridges, and the connections
 * open now between servers of the session. A server known only by what points at it is a ghost.
 *
 * <p>Each machine carries its terminals: the ports it listens on and the interfaces lines leave from, so a line
 * arrives where it really arrives, an SSH link on port 22, a bridge on its wg-kubo interface, a database client on
 * 5432.
 */
final class Network {

    static final String PC = "pc";

    enum Kind { CENTRE, SERVER, PC, GHOST }

    /** What a line is: this computer's own SSH, a Kubo link, an account coming in, a bridge, or traffic open now. */
    enum Way { SSH, LINK, PEER, BRIDGE, FLOW }

    /** A short word on a machine, in its colour. */
    record Tag(String words, Color colour) {
    }

    /** A port or an interface of a machine, where lines arrive and leave. */
    record Terminal(String id, String label, String sub, Color colour, ServersMap.Item item) {
    }

    /**
     * @param under who Kubo is there and where
     */
    record Node(String id, Kind kind, String name, String under, Color state, String stateWord,
                List<Tag> tags, List<Terminal> terminals, ServersMap.Item item) {

        Terminal terminal(String id) {
            return terminals.stream().filter(one -> one.id().equals(id)).findFirst().orElse(null);
        }
    }

    /**
     * @param fromEnd the terminal it leaves from, or null for the machine itself
     * @param toEnd   the terminal it arrives at, or null for the machine itself
     * @param live    true when something goes through it now: light runs along it
     * @param both    true when light runs both ways
     */
    record Edge(Way way, String from, String fromEnd, String to, String toEnd, Color colour, String label,
                boolean live, boolean dashed, boolean both, int count, ServersMap.Item item) {
    }

    /**
     * A bridge as its two servers tell it. A side that was not read, not open or not in the session is null; a side
     * not in the session has a ghost's name.
     */
    record Joined(String iface, String idA, Server a, Bridge onA, long nowA, String idB, Server b, Bridge onB,
                  long nowB, String ghost) {

        /** The side that was read; there is always one. */
        Bridge any() {
            return onA != null ? onA : onB;
        }

        /** The worst of what each side says. */
        Bridge.State state() {
            Bridge.State one = onA == null ? null : onA.state(nowA);
            Bridge.State other = onB == null ? null : onB.state(nowB);
            if (one == Bridge.State.DOWN || other == Bridge.State.DOWN) {
                return Bridge.State.DOWN;
            }
            if (one == Bridge.State.SILENT || other == Bridge.State.SILENT) {
                return Bridge.State.SILENT;
            }
            return Bridge.State.LIVE;
        }

        String nameA() {
            return a == null ? onB == null ? "?" : onB.peer() : a.name();
        }

        String nameB() {
            return b == null ? ghost : b.name();
        }

        ServersMap.Bridged item() {
            return new ServersMap.Bridged(iface, idA, idB);
        }
    }

    /** Connections open now from one machine of the map to a port of another, as the receiving side read them. */
    record Flowing(String from, String to, int port, List<BridgeRead.Connection> connections) {
    }

    static final Color TRAFFIC = KuboCard.CYAN;

    final List<Node> nodes = new ArrayList<>();
    final List<Edge> edges = new ArrayList<>();
    final List<Joined> bridges = new ArrayList<>();
    final List<Flowing> flows = new ArrayList<>();
    /** The session's servers by their id on the map. */
    final Map<String, Server> servers = new LinkedHashMap<>();
    /** What each server said of itself, by its id on the map. */
    final Map<String, BridgeRead> reads = new LinkedHashMap<>();
    /** The server whose links hold each link and each account coming in, found by identity. */
    final Map<Object, Server> owners = new java.util.IdentityHashMap<>();
    String centre = PC;
    /** Where the servers see this computer come from, when only one address can be it; else empty. */
    String pcSeen = "";
    int links;

    private Network() {
    }

    /** A machine while it is being made: its terminals are added as lines need them. */
    private static final class Spot {
        final String id;
        Kind kind;
        String name;
        String under = "";
        Color state = KuboCard.GREY;
        String word = "";
        final List<Tag> tags = new ArrayList<>();
        final Map<String, Terminal> terminals = new LinkedHashMap<>();
        ServersMap.Item item;

        Spot(String id, Kind kind, String name) {
            this.id = id;
            this.kind = kind;
            this.name = name;
            this.item = new ServersMap.Machine(id);
        }
    }

    /**
     * @param centre   the server this screen belongs to, drawn in the middle
     * @param all      every server, in their order
     * @param idOf     what each is called on the map, the same from one drawing to the next
     * @param reads    what each open server said of itself
     * @param state    how each server stands, for the colour of its name
     * @param elevated whether root is in force on a server
     */
    static Network of(Server centre, List<Server> all, Function<Server, String> idOf, Map<Server, BridgeRead> reads,
                      Function<Server, ServersMap.State> state, Predicate<Server> elevated) {
        Network network = new Network();
        Map<Server, String> ids = new LinkedHashMap<>();
        for (Server one : all) {
            String id = idOf.apply(one);
            ids.put(one, id);
            network.servers.put(id, one);
            BridgeRead read = reads.get(one);
            if (read != null) {
                network.reads.put(id, read);
            }
        }
        if (ids.containsKey(centre)) {
            network.centre = ids.get(centre);
        }
        Map<String, Spot> spots = new LinkedHashMap<>();
        Spot pc = new Spot(PC, Kind.PC, t("this PC"));
        pc.state = KuboCard.LIGHT;
        spots.put(PC, pc);

        for (Server one : all) {
            String id = ids.get(one);
            ServersMap.State now = state.apply(one);
            Spot spot = new Spot(id, id.equals(network.centre) ? Kind.CENTRE : Kind.SERVER, one.name());
            spot.under = under(one);
            spot.state = ServersMap.colour(now);
            spot.word = ServersMap.word(now);
            BridgeRead read = reads.get(one);
            boolean root = elevated.test(one);
            if (root) {
                spot.tags.add(new Tag("root", KuboCard.terminal(KuboCard.RED)));
            }
            if (read != null) {
                fill(spot, read);
                if (read.bridgesKnown()) {
                    spot.tags.add(new Tag("ufw " + ufwWord(read.ufw()), read.ufwActive()
                            ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.terminal(KuboCard.AMBER)));
                    if (!read.bridges().isEmpty()) {
                        spot.tags.add(new Tag("wg " + read.bridges().size(), KuboCard.CYAN));
                    }
                } else {
                    spot.tags.add(new Tag(t("needs root"), KuboCard.terminal(KuboCard.AMBER)));
                }
            }
            spots.put(id, spot);
            Links held = one.links();
            if (held != null) {
                held.out().forEach(link -> network.owners.put(link, one));
                held.in().forEach(peer -> network.owners.put(peer, one));
            }
        }

        // This computer's own sessions, and the links the session went through.
        for (Server one : all) {
            String id = ids.get(one);
            Spot spot = spots.get(id);
            ServersMap.State now = state.apply(one);
            if (one.via() == null) {
                int port = portOf(one);
                String end = port(spot, reads.get(one), port);
                boolean open = now == ServersMap.State.OPEN || now == ServersMap.State.WATCHED;
                network.edges.add(new Edge(Way.SSH, PC, null, id, end, open ? KuboCard.terminal(KuboCard.GREEN)
                        : KuboCard.GREY, "ssh", open, false, false, 1, new ServersMap.Machine(id)));
            } else if (one.link() != null && ids.containsKey(one.via())) {
                Link link = one.link();
                String from = ids.get(one.via());
                String leaves = leaving(spots.get(from), reads.get(one.via()), link.host());
                String end = port(spot, reads.get(one), link.port());
                // The account is written under the server it opens: the line says what it may do there.
                network.edges.add(new Edge(Way.LINK, from, leaves, id, end, ServersMap.colour(link.access()),
                        ServersMap.access(link.access()),
                        now == ServersMap.State.OPEN, false, false, 1, new ServersMap.Out(link)));
                network.links++;
            }
        }

        // The accounts other servers come in with, unless a link of the session already draws the way.
        for (Server one : all) {
            Links read = one.links();
            if (read == null) {
                continue;
            }
            String to = ids.get(one);
            for (Peer peer : read.in()) {
                Server from = find(all, reads, peer.from());
                String known = from == null ? null : ids.get(from);
                if (known != null && network.edges.stream().anyMatch(edge -> edge.way() == Way.LINK
                        && edge.from().equals(known) && edge.to().equals(to))) {
                    continue;
                }
                ServersMap.In item = new ServersMap.In(peer);
                String fromId = known;
                if (fromId == null) {
                    String name = peer.from().isBlank() ? peer.account() : peer.from();
                    fromId = "g:" + name;
                    Spot ghost = spots.get(fromId);
                    if (ghost == null) {
                        ghost = new Spot(fromId, Kind.GHOST, name);
                        ghost.under = peer.address().isBlank() ? peer.account() : peer.address();
                        ghost.state = peer.in() ? KuboCard.terminal(KuboCard.GREEN) : KuboCard.GREY;
                        ghost.word = peer.in() ? t("in now") : "";
                        ghost.item = item;
                        spots.put(fromId, ghost);
                    }
                }
                int port = portOf(one);
                String end = port(spots.get(to), reads.get(one), port);
                network.edges.add(new Edge(Way.PEER, fromId, null, to, end, peer.closed() ? KuboCard.GREY
                        : ServersMap.colour(peer.access()), peer.account(), peer.in(), !peer.in(), false, 1,
                        item));
                network.links++;
            }
        }

        // The bridges, each once though both its servers tell it.
        Set<String> seen = new HashSet<>();
        for (Server one : all) {
            BridgeRead read = reads.get(one);
            if (read == null) {
                continue;
            }
            for (Bridge bridge : read.bridges()) {
                Server other = peerOf(all, reads, one, bridge);
                String idA = ids.get(one);
                String idB;
                String ghost = "";
                if (other != null) {
                    idB = ids.get(other);
                } else {
                    ghost = bridge.peer().isBlank() ? bridge.endpointHost() : bridge.peer();
                    idB = "g:" + ghost;
                    if (!spots.containsKey(idB)) {
                        Spot far = new Spot(idB, Kind.GHOST, ghost);
                        far.under = bridge.endpointHost();
                        far.item = new ServersMap.Bridged(bridge.iface(), idA, idB);
                        spots.put(idB, far);
                    }
                }
                String key = bridge.iface() + "|" + (idA.compareTo(idB) < 0 ? idA + "|" + idB : idB + "|" + idA);
                if (!seen.add(key)) {
                    continue;
                }
                BridgeRead otherRead = other == null ? null : reads.get(other);
                Bridge onB = otherRead == null ? null : otherRead.bridge(bridge.iface());
                Joined joined = new Joined(bridge.iface(), idA, one, bridge, read.now(), idB, other, onB,
                        otherRead == null ? 0 : otherRead.now(), ghost);
                network.bridges.add(joined);
                String endA = wire(spots.get(idA), bridge.iface(), bridge.tunnel());
                String endB = wire(spots.get(idB), bridge.iface(), onB != null ? onB.tunnel() : bridge.peerTunnel());
                Bridge.State now = joined.state();
                network.edges.add(new Edge(Way.BRIDGE, idA, endA, idB, endB, colour(now), bridge.iface(),
                        now == Bridge.State.LIVE, now == Bridge.State.SILENT, true, 1, joined.item()));
            }
        }

        // What goes from one server of the session to another right now, as the receiving side read it.
        network.traffic(all, ids, spots, reads);

        if (!network.pcSeen.isEmpty()) {
            pc.under = t("seen as {0}", network.pcSeen);
        }

        for (Spot spot : spots.values()) {
            network.nodes.add(new Node(spot.id, spot.kind, spot.name, spot.under, spot.state,
                    spot.word, List.copyOf(spot.tags), List.copyOf(spot.terminals.values()),
                    spot.item));
        }
        return network;
    }

    /**
     * Connections open now between servers of the session: each server says who is connected to the ports it
     * listens on, and an address one of the session's servers owns names the other end. An SSH session already drawn
     * is only lit by it; anything else is a line of its own.
     */
    private void traffic(List<Server> all, Map<Server, String> ids, Map<String, Spot> spots,
                         Map<Server, BridgeRead> reads) {
        Set<String> strangers = new HashSet<>();
        for (Server one : all) {
            BridgeRead read = reads.get(one);
            if (read == null) {
                continue;
            }
            String to = ids.get(one);
            Set<Integer> listening = new HashSet<>();
            read.tcp().forEach(port -> listening.add(port.port()));
            int ssh = portOf(one);
            Map<String, List<BridgeRead.Connection>> grouped = new TreeMap<>();
            for (BridgeRead.Connection connection : read.established()) {
                if (!listening.contains(connection.localPort()) || read.owns(connection.peerAddress())) {
                    continue;
                }
                Server from = owner(all, reads, connection.peerAddress());
                if (from == null || from == one) {
                    if (from == null && connection.localPort() == ssh && one.via() == null) {
                        strangers.add(connection.peerAddress());
                    }
                    continue;
                }
                grouped.computeIfAbsent(ids.get(from) + "|" + connection.localPort(), key -> new ArrayList<>())
                        .add(connection);
            }
            for (Map.Entry<String, List<BridgeRead.Connection>> group : grouped.entrySet()) {
                String from = group.getKey().substring(0, group.getKey().indexOf('|'));
                int port = group.getValue().get(0).localPort();
                flows.add(new Flowing(from, to, port, List.copyOf(group.getValue())));
                boolean drawn = false;
                for (int i = 0; i < edges.size(); i++) {
                    Edge edge = edges.get(i);
                    if ((edge.way() == Way.LINK || edge.way() == Way.SSH) && edge.from().equals(from)
                            && edge.to().equals(to) && port == ssh) {
                        edges.set(i, new Edge(edge.way(), edge.from(), edge.fromEnd(), edge.to(), edge.toEnd(),
                                edge.colour(), edge.label(), true, false, false, group.getValue().size(),
                                edge.item()));
                        drawn = true;
                    }
                }
                if (drawn) {
                    continue;
                }
                Spot target = spots.get(to);
                String end = port(target, read, port);
                String leaves = null;
                BridgeRead fromRead = readOf(from, ids, reads);
                if (fromRead != null) {
                    BridgeRead.Address address = fromRead.addresses().stream().filter(mine -> group.getValue()
                            .stream().anyMatch(c -> c.peerAddress().equals(mine.ip()))).findFirst().orElse(null);
                    if (address != null && !address.device().equals("lo")) {
                        leaves = interfaceOf(spots.get(from), address);
                    }
                }
                int count = group.getValue().size();
                // The port is the dendrite it lands on: the line says how many go through it.
                edges.add(new Edge(Way.FLOW, from, leaves, to, end, TRAFFIC,
                        count > 1 ? "×" + count : "", true, false, false, count,
                        new ServersMap.Traffic(from, to, port)));
            }
        }
        if (strangers.size() == 1) {
            pcSeen = strangers.iterator().next();
        }
    }

    private static BridgeRead readOf(String id, Map<Server, String> ids, Map<Server, BridgeRead> reads) {
        for (Map.Entry<Server, String> entry : ids.entrySet()) {
            if (entry.getValue().equals(id)) {
                return reads.get(entry.getKey());
            }
        }
        return null;
    }

    /** The session's server that owns an address: one of its own, or the address Kubo reaches it at. */
    private static Server owner(List<Server> all, Map<Server, BridgeRead> reads, String address) {
        for (Server one : all) {
            BridgeRead read = reads.get(one);
            if (read != null && read.owns(address)) {
                return one;
            }
        }
        for (Server one : all) {
            if (address.equals(hostOf(one))) {
                return one;
            }
            if (one.link() != null && one.link().host().equals(address)) {
                return one;
            }
        }
        return null;
    }

    /** Every port a server listens on beyond itself becomes a terminal. */
    private static void fill(Spot spot, BridgeRead read) {
        Map<Integer, BridgeRead.Listening> open = new TreeMap<>();
        for (BridgeRead.Listening one : read.tcp()) {
            if (!one.local()) {
                BridgeRead.Listening known = open.get(one.port());
                if (known == null || known.program().isEmpty() && !one.program().isEmpty()) {
                    open.put(one.port(), one);
                }
            }
        }
        for (BridgeRead.Listening one : open.values()) {
            port(spot, read, one.port());
        }
        for (Bridge bridge : read.bridges()) {
            wire(spot, bridge.iface(), bridge.tunnel());
        }
    }

    /** The terminal of a port, made if the machine has none yet. */
    private static String port(Spot spot, BridgeRead read, int port) {
        String id = "tcp:" + port;
        if (!spot.terminals.containsKey(id)) {
            String program = read == null ? port == 22 ? "ssh" : "" : read.program(port);
            if (program.isEmpty() && read != null && !read.root() && port == 22) {
                program = "ssh";
            }
            spot.terminals.put(id, new Terminal(id, ":" + port, program, KuboCard.LIGHT,
                    new ServersMap.Port(spot.id, port)));
        }
        return id;
    }

    /** The terminal of a bridge's interface, with its address inside the bridge. */
    private static String wire(Spot spot, String iface, String tunnel) {
        String id = "if:" + iface;
        if (!spot.terminals.containsKey(id)) {
            spot.terminals.put(id, new Terminal(id, iface, tunnel == null ? "" : tunnel, KuboCard.CYAN,
                    new ServersMap.Machine(spot.id)));
        }
        return id;
    }

    /** The terminal of the interface a server reaches this host from: the one whose network holds it. */
    private static String leaving(Spot spot, BridgeRead read, String host) {
        if (spot == null || read == null) {
            return null;
        }
        BridgeRead.Address address = read.toward(host);
        if (address == null && !read.routeDevice().isEmpty()) {
            address = read.addresses().stream().filter(one -> one.device().equals(read.routeDevice())).findFirst()
                    .orElse(null);
        }
        return address == null ? null : interfaceOf(spot, address);
    }

    private static String interfaceOf(Spot spot, BridgeRead.Address address) {
        String id = "if:" + address.device();
        if (!spot.terminals.containsKey(id)) {
            boolean wireguard = address.device().startsWith("wg");
            spot.terminals.put(id, new Terminal(id, address.device(), address.ip(), wireguard ? KuboCard.CYAN
                    : KuboCard.GREY, new ServersMap.Machine(spot.id)));
        }
        return id;
    }

    static String uptime(long seconds) {
        if (seconds < 3600) {
            return seconds / 60 + " min";
        }
        if (seconds < 86400) {
            return seconds / 3600 + " h " + seconds % 3600 / 60 + " min";
        }
        return t("{0} d {1} h", String.valueOf(seconds / 86400), String.valueOf(seconds % 86400 / 3600));
    }

    static String ufwWord(String ufw) {
        return switch (ufw) {
            case "active" -> com.kubo.i18n.Words.context("ufw", "active");
            case "inactive" -> com.kubo.i18n.Words.context("ufw", "inactive");
            case "unknown" -> t("needs root");
            default -> t("none");
        };
    }

    static Color colour(Bridge.State state) {
        return KuboCard.terminal(switch (state) {
            case LIVE -> KuboCard.GREEN;
            case SILENT -> KuboCard.AMBER;
            case DOWN -> KuboCard.RED;
        });
    }

    static String word(Bridge.State state) {
        return switch (state) {
            case LIVE -> t("live");
            case SILENT -> t("silent");
            case DOWN -> com.kubo.i18n.Words.context("state", "down");
        };
    }

    Node node(String id) {
        return nodes.stream().filter(one -> one.id().equals(id)).findFirst().orElse(null);
    }

    Joined bridge(ServersMap.Bridged item) {
        return bridges.stream().filter(one -> one.iface().equals(item.iface())
                && (one.idA().equals(item.a()) && one.idB().equals(item.b())
                || one.idA().equals(item.b()) && one.idB().equals(item.a()))).findFirst().orElse(null);
    }

    Flowing flow(ServersMap.Traffic item) {
        return flows.stream().filter(one -> one.from().equals(item.from()) && one.to().equals(item.to())
                && one.port() == item.port()).findFirst().orElse(null);
    }

    String idOf(Server server) {
        for (Map.Entry<String, Server> entry : servers.entrySet()) {
            if (entry.getValue() == server) {
                return entry.getKey();
            }
        }
        return "";
    }

    /** What a machine of the map is called, its own name or the ghost's. */
    String nameOf(String id) {
        Node node = node(id);
        return node == null ? id : node.name();
    }

    /** How far a server is from this computer: 1 for the ones it reaches itself, one more per link. */
    static int depth(Server server) {
        int depth = 1;
        Server via = server.via();
        while (via != null && depth < 8) {
            depth++;
            via = via.via();
        }
        return depth;
    }

    /** Who Kubo is on a server and where: the session's own account, or the link's. */
    static String under(Server server) {
        if (server.connection() != null) {
            return at(server.connection().target());
        }
        if (server.link() != null) {
            return server.link().account() + "@" + server.link().address();
        }
        return server.saved() == null ? "" : at(server.saved().target());
    }

    /** The account and the address; the port too when it is not the usual one, which tells two apart. */
    private static String at(SshTarget target) {
        return target.username() + "@" + target.host() + (target.port() == 22 ? "" : ":" + target.port());
    }

    /** The address this computer reaches a server at, open or saved; empty for one only a link reaches. */
    private static String hostOf(Server server) {
        return server.connection() != null ? server.connection().target().host()
                : server.saved() != null ? server.saved().host() : "";
    }

    /** Who Kubo is, or would be, on a server. */
    static String accountOf(Server server) {
        return server.connection() != null ? server.connection().target().username()
                : server.link() != null ? server.link().account()
                : server.saved() != null ? server.saved().username() : "";
    }

    /** Where it is reached, by this computer or by the server that leads to it. */
    static String addressOf(Server server) {
        return server.connection() == null && server.link() != null ? server.link().host() : hostOf(server);
    }

    /** The server this computer jumps through to reach it, or empty. */
    static String jumpOf(Server server) {
        if (server.via() != null) {
            return "";
        }
        if (server.connection() != null) {
            return server.connection().via().map(through -> through.target().host()).orElse("");
        }
        SshTarget through = server.saved() == null ? null : server.saved().through();
        return through == null ? "" : through.host();
    }

    static int portOf(Server server) {
        return server.connection() != null ? server.connection().target().port()
                : server.link() != null ? server.link().port()
                : server.saved() != null ? server.saved().port() : 22;
    }

    /**
     * The other server of a bridge: the one with the same interface whose key it holds; failing that, the one of the
     * name it was made with.
     */
    private static Server peerOf(List<Server> all, Map<Server, BridgeRead> reads, Server on, Bridge bridge) {
        for (Server one : all) {
            BridgeRead read = reads.get(one);
            if (one == on || read == null) {
                continue;
            }
            Bridge there = read.bridge(bridge.iface());
            if (there != null && there.publicKey().equals(bridge.peerKey())) {
                return one;
            }
        }
        Server named = find(all, reads, bridge.peer());
        if (named != null && named != on) {
            return named;
        }
        for (Server one : all) {
            if (one != on && !bridge.endpointHost().isEmpty() && bridge.endpointHost().equals(hostOf(one))) {
                return one;
            }
        }
        return null;
    }

    /** The session's server known by this name: its own, its host name, or the address Kubo reached it at. */
    static Server find(List<Server> all, Map<Server, BridgeRead> reads, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (Server one : all) {
            BridgeRead read = reads.get(one);
            if (one.name().equalsIgnoreCase(name)
                    || one.links() != null && one.links().hostname().equalsIgnoreCase(name)
                    || read != null && read.hostname().equalsIgnoreCase(name)
                    || hostOf(one).equalsIgnoreCase(name)) {
                return one;
            }
        }
        return null;
    }
}
