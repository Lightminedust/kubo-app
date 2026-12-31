package com.kubo.ui.network;

import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.Risk;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.server.ListeningPort.Protocol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * What runs on a server, as the lines of its picture, and the calls from one to the other. On the left what can be
 * reached from outside, and what only calls; on the right what the server alone reaches.
 *
 * @param groups the lines under each heading, in the order they are drawn
 * @param links  the calls, from line to line or to what is outside
 * @param outs   what is called outside, one line for each port of each kind of place
 */
record ServerLines(List<Group> groups, List<Link> links, List<Out> outs) {

    /**
     * What the lines are gathered under, from the top: the ways in that go round the firewall, the ports it stands
     * in front of from the most exposed to the least, what listens on nothing, what only the server reaches, each
     * network of Docker somebody set apart, then what is on the others.
     */
    enum Kind {
        MEMBERS, TUNNEL, EXPOSED, OPEN, LAN, TRUSTED, UNREAD, SHIELDED, CALLERS, PRIVATE, LOCAL, NETWORK, DOCKER;

        /** Its ports are reached through the firewall. */
        boolean ported() {
            return ordinal() > TUNNEL.ordinal() && ordinal() < CALLERS.ordinal();
        }

        /** Only what runs on the server reaches it. */
        boolean inside() {
            return ordinal() > CALLERS.ordinal();
        }
    }

    /**
     * One line of the server.
     *
     * @param what    what it is about: an {@link Endpoint}, a {@link Program} that listens on nothing, a
     *                {@link Within}, a name a tunnel or a private network publishes, or the network itself
     * @param program who it is, null for what is not a program of the server
     * @param port    the port it answers on, 0 for none
     * @param others  its other ports, which nobody was seen calling
     */
    record Line(Object what, Program program, int port, List<Endpoint> others) {

        Line {
            others = List.copyOf(others);
        }

        Endpoint endpoint() {
            return what instanceof Endpoint one ? one : null;
        }

        /** Its ports as they are written: the one it answers on, then the others in their order. */
        List<Mark> marks() {
            TreeMap<Integer, List<Endpoint>> by = new TreeMap<>();
            if (port > 0) {
                by.put(port, new ArrayList<>(endpoint() == null ? List.of() : List.of(endpoint())));
            }
            others.forEach(one -> by.computeIfAbsent(one.port(), any -> new ArrayList<>()).add(one));
            List<Mark> marks = new ArrayList<>();
            List<Integer> run = new ArrayList<>();
            for (int number : by.keySet()) {
                if (!run.isEmpty() && number > run.get(run.size() - 1) + 1) {
                    marks.addAll(Mark.of(run, by));
                    run.clear();
                }
                run.add(number);
            }
            marks.addAll(Mark.of(run, by));
            marks.sort(Comparator.comparing(mark -> port < mark.from() || port > mark.to()));
            return marks;
        }
    }

    /**
     * What is written for a port: its number, whether it answers over TCP, UDP or both, or the first and the last of
     * many that follow each other.
     *
     * @param ports what listens there, nothing for a port only its network reaches
     */
    record Mark(int from, int to, List<Endpoint> ports) {

        /** From this many on, ports that follow each other are written together. */
        private static final int RUN = 4;

        Mark {
            ports = List.copyOf(ports);
        }

        private static List<Mark> of(List<Integer> run, Map<Integer, List<Endpoint>> by) {
            if (run.size() < RUN) {
                return run.stream().map(number -> new Mark(number, number, by.get(number))).toList();
            }
            return List.of(new Mark(run.get(0), run.get(run.size() - 1), run.stream().flatMap(number -> by.get(number)
                    .stream()).toList()));
        }

        String words() {
            return from == to ? String.valueOf(from) : from + "-" + to;
        }
    }

    /** A port of a container the server does not publish: who is on the same Docker network reaches it. */
    record Within(Program program, int port) {
    }

    /** Several programs that only call, when there are too many for a line each. */
    record Several(List<Program> programs) {
    }

    /** Who is on a network too and stands elsewhere on the map: one of them, or the last of a long list together. */
    record Also(List<Program> programs) {

        Also {
            programs = List.copyOf(programs);
        }
    }

    /**
     * @param of    the tunnel, the private network or the network of Docker these lines are of, null for ports
     * @param right whether they are on the right: what nobody comes to from outside
     */
    record Group(Kind kind, Object of, boolean right, List<Line> lines) {

        Group {
            lines = List.copyOf(lines);
        }

        Group(Kind kind, Object of, List<Line> lines) {
            this(kind, of, kind.inside(), lines);
        }

        /** The way in from outside they are of, a tunnel or a private network, null for anything else. */
        Object way() {
            return kind == Kind.MEMBERS || kind == Kind.TUNNEL ? of : null;
        }
    }

    /** A line, by its group and its place there; -1 for the heading of the group. */
    record Place(int group, int line) {
    }

    /**
     * One call.
     *
     * @param to    who answers, null when it is outside
     * @param out   which of what is outside it calls, or -1
     * @param count how many connections are open now
     */
    record Link(Place from, Place to, int out, int count) {
    }

    /**
     * Something called outside of the server.
     *
     * @param port  the port that answers, 0 when several stand here together
     * @param ports how many they are
     */
    record Out(Naming.Place where, int port, int ports, List<Talks.Spot> spots, List<Program> callers) {

        int count() {
            return spots.stream().mapToInt(Talks.Spot::count).sum();
        }
    }

    /** The most lines of programs that only call, and of what is called at one kind of place. */
    private static final int MOST_CALLERS = 8;
    /** The most of those that talk to nobody, or stand elsewhere, that are named under a network. */
    private static final int MOST_ON = 10;
    private static final int MOST_OUT = 5;
    private static final int MOST_PASSAGES = 6;

    ServerLines {
        groups = List.copyOf(groups);
        links = List.copyOf(links);
        outs = List.copyOf(outs);
    }

    Line at(Place place) {
        return place.line() < 0 ? null : groups.get(place.group()).lines().get(place.line());
    }

    /** The first line of a program where it is drawn with its ports, null when it has none. */
    Line of(Program program) {
        return groups.stream().flatMap(group -> group.lines().stream()).filter(line -> !(line.what() instanceof Also)
                && program.equals(line.program())).findFirst().orElse(null);
    }

    /** The same for a line that may only name it. */
    Line real(Line line) {
        Line found = line != null && line.what() instanceof Also && line.program() != null ? of(line.program()) : null;
        return found == null ? line : found;
    }

    /** The line of what answers on a port, null when it has none. */
    Place at(Program program, int port) {
        for (int i = 0; i < groups.size(); i++) {
            for (int j = 0; j < groups.get(i).lines().size(); j++) {
                Line line = groups.get(i).lines().get(j);
                if (line.port() == port && program.equals(line.program()) && !(line.what() instanceof Also)) {
                    return new Place(i, j);
                }
            }
        }
        return null;
    }

    /** How many lines follow each other for one program from this one on, when it is the first of them and calls. */
    int joined(Place place) {
        List<Line> lines = groups.get(place.group()).lines();
        Program program = lines.get(place.line()).program();
        if (program == null || groups.get(place.group()).right()
                || links.stream().noneMatch(link -> link.from().equals(place))) {
            return 1;
        }
        int count = 1;
        while (place.line() + count < lines.size() && program.equals(lines.get(place.line() + count).program())) {
            count++;
        }
        return count;
    }

    static Kind kindOf(Endpoint endpoint) {
        if (endpoint.isOpenToTheWorld()) {
            return Risk.alarming(endpoint) ? Kind.EXPOSED : Kind.OPEN;
        }
        return switch (endpoint.reach()) {
            case LAN -> Kind.LAN;
            case TRUSTED -> Kind.TRUSTED;
            case SHIELDED -> Kind.SHIELDED;
            case UNKNOWN -> Kind.UNREAD;
            case PRIVATE -> Kind.PRIVATE;
            case ISOLATED, OPEN -> Kind.LOCAL;
        };
    }

    /** Everything that listens on this server, and everything that calls. */
    static ServerLines of(NetworkMap map) {
        return new Making(map).made();
    }

    /**
     * Only what is connected right now, in one group for what the wall holds, one for what only calls and one for what
     * is inside. A port somebody outside is on stands in the wall, wherever it is bound; the others stand where they
     * are on the map. A tunnel is the program it is, and what it calls like any other.
     */
    static ServerLines now(NetworkMap map) {
        return new Making(new NetworkMap(map.firewall(), List.of(), map.endpoints(), List.of(), List.of(), List.of(),
                map.identity(), Map.of(), List.of(), List.of(), map.naming()).withTalks(map.talks().now()))
                .connected();
    }

    /** The port a call comes to: which program, and whether only its Docker network reaches it. */
    private record Door(Program program, int port, boolean within) {
    }

    /** Who calls, and how much, before it has a place on the picture. */
    private record Ask(Object from, Door to, OutKey out, int count) {
    }

    private record OutKey(Naming.Place where, int port) {
    }

    private static final class Making {

        private final NetworkMap map;
        private final Programs programs;
        private final List<Ask> asks = new ArrayList<>();
        private final Map<OutKey, Map<String, Talks.Spot>> called = new LinkedHashMap<>();

        Making(NetworkMap map) {
            this.map = map;
            this.programs = new Programs(map.endpoints(), new Kin(Map.of(), List.of()));
        }

        ServerLines made() {
            passages();
            calls();
            return with(groups());
        }

        ServerLines connected() {
            calls();
            return with(taking());
        }

        private ServerLines with(List<Group> groups) {
            List<Out> outs = outs();
            return new ServerLines(groups, links(groups, outs), outs);
        }

        private void calls() {
            for (Talks.Call call : map.talks().calls()) {
                ask(call.from(), new Door(call.to(), call.port(), call.within()), call.count());
            }
            for (Talks.Away one : map.talks().away()) {
                if (!carrier(one.from())) {
                    one.spots().forEach(spot -> out(one.from(), one.where(), one.port(), spot));
                }
            }
        }

        // Who calls

        private void ask(Object from, Door to, int count) {
            Object who = from instanceof Program program ? tunnel(program).map(Object.class::cast).orElse(program)
                    : from;
            if (who instanceof Edge.Tunnel tunnel) {
                // One of its names leads there: it is that one, not the tunnel as a whole.
                who = asks.stream().filter(one -> to.equals(one.to()) && one.from() instanceof Edge.Passage passage
                        && tunnel.passages().contains(passage)).map(Ask::from).findFirst().orElse(who);
            }
            add(who, to, count);
        }

        private void add(Object who, Door to, int count) {
            asks.removeIf(one -> one.from().equals(who) && to.equals(one.to()) && one.count() <= count);
            if (asks.stream().noneMatch(one -> one.from().equals(who) && to.equals(one.to()))) {
                asks.add(new Ask(who, to, null, count));
            }
        }

        private void out(Object from, Naming.Place where, int port, Talks.Spot spot) {
            OutKey key = new OutKey(where, port);
            called.computeIfAbsent(key, any -> new LinkedHashMap<>()).merge(spot.address(), spot, (one, other) ->
                    new Talks.Spot(one.address(), one.place(), one.count() + other.count()));
            int before = asks.stream().filter(one -> one.from().equals(from) && key.equals(one.out()))
                    .mapToInt(Ask::count).sum();
            asks.removeIf(one -> one.from().equals(from) && key.equals(one.out()));
            asks.add(new Ask(from, null, key, before + spot.count()));
        }

        /** The names a tunnel or a private network publishes lead to a port like a proxy does. */
        private void passages() {
            Naming naming = map.naming();
            for (Edge.Passage passage : passagesOf(map.edge())) {
                if (passage.port() <= 0) {
                    continue;
                }
                if (passage.target().isEmpty()) {
                    programs.at(passage.port()).ifPresent(to -> ask(passage, new Door(to, passage.port(), false), 0));
                    continue;
                }
                Optional<String> container = naming.withPorts().stream().filter(one -> one.equals(passage.target())
                        || naming.called(one).equals(passage.target())).findFirst();
                if (container.isPresent()) {
                    int port = naming.portsOf(container.get()).stream().filter(one -> one.isPublished()
                            && one.containerPort() == passage.port()).mapToInt(PortMapping::hostPort).min().orElse(0);
                    ask(passage, new Door(Program.container(container.get()), port > 0 ? port : passage.port(),
                            port == 0), 0);
                } else if (passage.target().matches("[0-9.]+")) {
                    out(passage, naming.kindOf(passage.target()), passage.port(), new Talks.Spot(passage.target(),
                            naming.place(passage.target()), 0));
                }
            }
        }

        /** The tunnel this program is: what it asks of a port is asked by who comes through it. */
        private Optional<Edge.Tunnel> tunnel(Program program) {
            String name = program.name().toLowerCase(Locale.ROOT);
            return program.known() ? map.edge().tunnels().stream().filter(one -> name.contains(switch (one.by()) {
                case "cloudflare" -> "cloudflared";
                case "tailscale funnel" -> "tailscale";
                default -> one.by();
            })).findFirst() : Optional.empty();
        }

        /** Whether this program is what a tunnel or a private network is made with: its own line is there already. */
        private boolean carrier(Program program) {
            String name = program.name().toLowerCase(Locale.ROOT);
            return tunnel(program).isPresent() || program.known() && map.edge().privates().stream()
                    .anyMatch(one -> name.contains(one.maker().name().toLowerCase(Locale.ROOT)));
        }

        // The lines

        private List<Group> groups() {
            List<Group> groups = new ArrayList<>();
            for (Edge.Private network : map.edge().privates()) {
                List<Line> lines = new ArrayList<>(List.of(line(network)));
                network.serves().forEach(passage -> lines.add(line(passage)));
                groups.add(new Group(Kind.MEMBERS, network, lines));
            }
            for (Edge.Tunnel tunnel : map.edge().tunnels()) {
                int count = tunnel.passages().size();
                List<Line> lines = new ArrayList<>(tunnel.passages().subList(0, count > MOST_PASSAGES
                        ? MOST_PASSAGES - 1 : count).stream().map(Making::line).toList());
                if (lines.size() < count) {
                    lines.add(line(tunnel));
                }
                groups.add(new Group(Kind.TUNNEL, tunnel, lines));
            }
            Map<Kind, List<Endpoint>> ports = new EnumMap<>(Kind.class);
            for (Endpoint endpoint : map.listening()) {
                ports.computeIfAbsent(kindOf(endpoint), kind -> new ArrayList<>()).add(endpoint);
            }
            ports.forEach((kind, all) -> {
                if (kind.ported()) {
                    groups.add(new Group(kind, null, doors(all)));
                }
            });
            Set<Program> placed = new HashSet<>();
            map.listening().forEach(endpoint -> placed.add(programs.of(endpoint)));
            List<Line> within = new ArrayList<>(within(placed));
            within.forEach(line -> placed.add(line.program()));
            List<Group> networks = networks(placed, within);
            List<Line> callers = callers(placed);
            if (!callers.isEmpty()) {
                groups.add(new Group(Kind.CALLERS, null, callers));
            }
            ports.forEach((kind, all) -> {
                if (kind.inside()) {
                    groups.add(new Group(kind, null, together(all)));
                }
            });
            groups.addAll(networks);
            if (!within.isEmpty()) {
                groups.add(new Group(Kind.DOCKER, null, within));
            }
            return groups;
        }

        /**
         * The networks somebody set apart, each with everybody who is on it, those that lead out first. A port stands under
         * the network it is called by, who listens on nothing under the one it calls by, and under their other networks
         * they are named: a call never leaves the network it goes by.
         *
         * @param placed who has a line already, and then who gets one here
         * @param within the ports only their network reaches: those that stand here are taken from it
         */
        private List<Group> networks(Set<Program> placed, List<Line> within) {
            Set<Program> doors = new HashSet<>();
            map.listening().forEach(endpoint -> doors.add(programs.of(endpoint)));
            Map<DockerNetwork, List<Line>> under = new LinkedHashMap<>();
            Map<DockerNetwork, List<Line>> quiet = new LinkedHashMap<>();
            map.naming().apart().filter(network -> !network.containers().isEmpty()).sorted(Comparator.comparing(
                    DockerNetwork::internal)).forEach(network -> {
                        under.put(network, new ArrayList<>());
                        quiet.put(network, new ArrayList<>());
                    });
            for (Line line : List.copyOf(within)) {
                home(line.program(), line.port()).ifPresent(network -> {
                    under.get(network).add(line);
                    within.remove(line);
                });
            }
            under.keySet().stream().flatMap(network -> network.containers().stream()).distinct().sorted().map(Program::container)
                    .filter(placed::add).forEach(program -> home(program, 0).ifPresent(network -> {
                        boolean calls = asks.stream().anyMatch(ask -> ask.from().equals(program));
                        (calls ? under : quiet).get(network).add(alone(program));
                    }));
            List<Group> groups = new ArrayList<>();
            under.forEach((network, lines) -> {
                List<Line> others = quiet.get(network);
                Set<Program> here = new HashSet<>();
                lines.forEach(line -> here.add(line.program()));
                others.forEach(line -> here.add(line.program()));
                List<Line> named = network.containers().stream().sorted().map(Program::container).filter(one ->
                        !here.contains(one)).map(one -> new Line(new Also(List.of(one)), one, 0, List.of())).toList();
                // Who comes in by a port of the server calls from there: its way goes on.
                List<Line> calling = named.stream().filter(line -> !doors.contains(line.program()) && asks.stream().anyMatch(ask ->
                        ask.from().equals(line.program()) && ask.to() != null && lines.stream().anyMatch(to -> to.port() > 0
                                && to.port() == ask.to().port() && to.program().equals(ask.to().program())))).toList();
                named.stream().filter(line -> !calling.contains(line)).forEach(others::add);
                lines.addAll(0, calling);
                int shown = others.size() > MOST_ON ? MOST_ON - 1 : others.size();
                lines.addAll(others.subList(0, shown));
                if (shown < others.size()) {
                    lines.add(line(new Also(others.subList(shown, others.size()).stream().map(Line::program).toList())));
                }
                groups.add(new Group(Kind.NETWORK, network, lines));
            });
            return groups;
        }

        /** The network it stands under: one it shares with who it talks to, else the first it is on, the closed ones before. */
        private Optional<DockerNetwork> home(Program program, int port) {
            Set<String> with = new HashSet<>();
            for (Ask ask : asks) {
                Object other = port == 0 ? ask.from().equals(program) && ask.to() != null ? ask.to().program() : null
                        : ask.to() != null && ask.to().program().equals(program) && ask.to().port() == port ? ask.from() : null;
                if (other instanceof Program one && one.kind() == ServiceOwner.Kind.DOCKER) {
                    with.add(one.name());
                }
            }
            List<DockerNetwork> its = map.naming().apart(program.name());
            return its.stream().filter(network -> network.containers().stream().anyMatch(with::contains)).findFirst()
                    .or(() -> its.stream().findFirst());
        }

        /** Somebody whose ports nobody was seen calling: the first of them says what it is. */
        private Line alone(Program program) {
            int port = map.naming().portsOf(program.name()).stream().filter(one -> !one.protocol().equalsIgnoreCase("udp"))
                    .mapToInt(PortMapping::containerPort).min().orElse(0);
            return new Line(port == 0 ? program : new Within(program, port), program, port, List.of());
        }

        /** The lines of whoever takes part, and of nobody else: the ports people are on, and those of who calls. */
        private List<Group> taking() {
            Set<Door> visited = new LinkedHashSet<>();
            map.talks().visits().forEach(visit -> visited.add(new Door(visit.to(), visit.port(), false)));
            Set<Door> doors = new LinkedHashSet<>(visited);
            asks.stream().map(Ask::to).filter(java.util.Objects::nonNull).forEach(doors::add);
            Set<Program> placed = new HashSet<>();
            doors.forEach(door -> placed.add(door.program()));
            for (Ask ask : asks) {
                if (ask.from() instanceof Program caller && placed.add(caller)) {
                    // Nobody is on its ports, and it is known by them all the same.
                    List<Door> own = map.listening().stream().filter(port -> !udp(port) && programs.of(port)
                            .equals(caller)).map(port -> new Door(caller, port.port(), false)).toList();
                    List<Door> wall = own.stream().filter(door -> kindOf(endpoint(door)).ported()).toList();
                    doors.addAll(wall.isEmpty() ? own.subList(0, Math.min(1, own.size())) : wall);
                    if (own.isEmpty()) {
                        placed.remove(caller);
                    }
                }
            }
            Map<Kind, List<Line>> wall = new EnumMap<>(Kind.class);
            List<Line> inside = new ArrayList<>();
            for (Door door : doors) {
                Endpoint port = door.within() ? null : endpoint(door);
                Kind kind = port != null ? kindOf(port) : door.program().kind() == ServiceOwner.Kind.DOCKER ? Kind.DOCKER
                        : Kind.UNREAD;
                Line line = new Line(port != null ? port : new Within(door.program(), door.port()), door.program(),
                        door.port(), List.of());
                (visited.contains(door) || kind.ported() ? wall.computeIfAbsent(kind, any -> new ArrayList<>())
                        : inside).add(line);
            }
            List<Group> groups = new ArrayList<>();
            List<Line> held = wall.values().stream().flatMap(lines -> lines.stream()
                    .sorted(Comparator.comparingInt(Line::port))).toList();
            if (!held.isEmpty()) {
                groups.add(new Group(Kind.OPEN, null, false, held));
            }
            List<Line> callers = callers(placed);
            if (!callers.isEmpty()) {
                groups.add(new Group(Kind.CALLERS, null, false, callers));
            }
            if (!inside.isEmpty()) {
                List<Door> order = order(groups);
                groups.add(new Group(Kind.LOCAL, null, true, inside.stream()
                        .sorted(Comparator.comparingInt(line -> rank(order, line))).toList()));
            }
            return groups;
        }

        private static boolean udp(Endpoint port) {
            return port.socket().protocol() == Protocol.UDP;
        }

        /** What listens behind a door, null when nothing is seen to: Docker can publish a port without it. */
        private Endpoint endpoint(Door door) {
            return map.listening().stream().filter(port -> !udp(port) && port.port() == door.port()
                    && programs.of(port).equals(door.program()))
                    .min(Comparator.comparing(ServerLines::kindOf)).orElse(null);
        }

        private static Line line(Object way) {
            return new Line(way, null, 0, List.of());
        }

        /** The ports people reach, the ones to look at first when nothing but the house reaches them. */
        private List<Line> doors(List<Endpoint> all) {
            return together(all).stream().sorted(Comparator.comparing(line -> line.endpoint().reach()
                    != Endpoint.Reach.LAN || !Risk.alarming(line.endpoint()))).toList();
        }

        /**
         * The ports of one program on one line, in their order. Those that are called have a line each, for its call
         * to go to it, and the others stand beside the first of them.
         */
        private List<Line> together(List<Endpoint> all) {
            Map<Program, List<Endpoint>> by = new LinkedHashMap<>();
            all.stream().sorted(Comparator.comparingInt(Endpoint::port).thenComparing(port -> port.socket().protocol()))
                    .forEach(port -> by.computeIfAbsent(programs.of(port), any -> new ArrayList<>()).add(port));
            List<Line> lines = new ArrayList<>();
            by.forEach((program, ports) -> {
                Set<Integer> asked = new LinkedHashSet<>();
                List<Endpoint> own = ports.stream().filter(port -> asked(program, port) && asked.add(port.port()))
                        .toList();
                List<Endpoint> first = own.isEmpty() ? ports.subList(0, 1) : own;
                List<Endpoint> others = ports.stream().filter(port -> !first.contains(port)).toList();
                for (int i = 0; i < first.size(); i++) {
                    lines.add(new Line(first.get(i), program, first.get(i).port(), i == 0 ? others : List.of()));
                }
            });
            return lines;
        }

        private boolean asked(Program program, Endpoint port) {
            return !udp(port) && asks.stream().anyMatch(ask -> new Door(program, port.port(), false).equals(ask.to()));
        }

        /** The ports of containers only their network reaches, and those Docker publishes without listening. */
        private List<Line> within(Set<Program> placed) {
            Set<Door> doors = new LinkedHashSet<>();
            for (Ask ask : asks) {
                Door to = ask.to();
                if (to != null && to.program().kind() == ServiceOwner.Kind.DOCKER && (to.within()
                        || map.listening().stream().noneMatch(port -> port.port() == to.port()))) {
                    doors.add(to);
                }
            }
            return doors.stream().sorted(Comparator.comparing((Door door) -> door.program().name())
                    .thenComparingInt(Door::port)).map(door -> new Line(new Within(door.program(), door.port()),
                    door.program(), door.port(), List.of())).toList();
        }

        /** What listens on nothing and calls: those that call another program of the server first. */
        private List<Line> callers(Set<Program> placed) {
            Map<Program, Integer> found = new LinkedHashMap<>();
            for (Ask ask : asks) {
                if (ask.from() instanceof Program program && !placed.contains(program)) {
                    found.merge(program, ask.to() == null ? ask.count() : 1000 + ask.count(), Integer::sum);
                }
            }
            List<Program> all = found.entrySet().stream().sorted(Map.Entry.<Program, Integer>comparingByValue()
                    .reversed().thenComparing(one -> one.getKey().name())).map(Map.Entry::getKey).toList();
            int shown = all.size() > MOST_CALLERS ? MOST_CALLERS - 1 : all.size();
            List<Line> lines = new ArrayList<>(all.subList(0, shown).stream()
                    .map(program -> new Line(program, program, 0, List.of())).toList());
            if (shown < all.size()) {
                lines.add(line(new Several(all.subList(shown, all.size()))));
            }
            return lines;
        }

        /**
         * The ports inside in the order they are called: from the top of the left column, then from one another. The
         * lines to them cross as little as they can.
         */
        private List<Door> order(List<Group> left) {
            List<Object> who = new ArrayList<>();
            for (Group group : left) {
                group.lines().forEach(line -> who.add(line.program() == null ? line.what() : line.program()));
                if (group.of() != null) {
                    who.add(group.of());
                }
            }
            List<Door> order = new ArrayList<>();
            Set<Object> followed = new HashSet<>(who);
            who.forEach(one -> follow(one, followed, order));
            return order;
        }

        /** @param seen who was followed already, or is on the left and will be */
        private void follow(Object who, Set<Object> seen, List<Door> order) {
            List<Door> next = asks.stream().filter(ask -> ask.from().equals(who) && ask.to() != null).map(Ask::to)
                    .sorted(Comparator.comparingInt(Door::port)).toList();
            for (Door door : next) {
                if (!order.contains(door)) {
                    order.add(door);
                }
                if (seen.add(door.program())) {
                    follow(door.program(), seen, order);
                }
            }
        }

        private static int rank(List<Door> order, Line line) {
            for (int i = 0; i < order.size(); i++) {
                if (order.get(i).program().equals(line.program()) && order.get(i).port() == line.port()) {
                    return i;
                }
            }
            return order.size() + line.port();
        }

        // What is called outside

        /** What most programs call first; past a few, the others of the same place stand together. */
        private List<Out> outs() {
            // The internet first, then what is nearer.
            Map<Naming.Place, List<Out>> by = new TreeMap<>(Comparator.reverseOrder());
            called.forEach((key, spots) -> by.computeIfAbsent(key.where(), any -> new ArrayList<>()).add(new Out(
                    key.where(), key.port(), 1, sorted(spots.values()), callersOf(key))));
            List<Out> outs = new ArrayList<>();
            by.forEach((where, all) -> {
                all.sort(Comparator.comparingInt((Out one) -> one.callers().size()).reversed()
                        .thenComparing(Comparator.comparingInt(Out::count).reversed())
                        .thenComparingInt(Out::port));
                int shown = all.size() > MOST_OUT ? MOST_OUT - 1 : all.size();
                outs.addAll(all.subList(0, shown));
                if (shown < all.size()) {
                    List<Out> others = all.subList(shown, all.size());
                    Map<String, Talks.Spot> spots = new LinkedHashMap<>();
                    others.forEach(out -> out.spots().forEach(spot -> spots.merge(spot.address(), spot, (a, b) ->
                            new Talks.Spot(a.address(), a.place(), a.count() + b.count()))));
                    outs.add(new Out(where, 0, others.size(), sorted(spots.values()), others.stream()
                            .flatMap(out -> out.callers().stream()).distinct().toList()));
                }
            });
            return outs;
        }

        private List<Program> callersOf(OutKey key) {
            return asks.stream().filter(ask -> key.equals(ask.out()) && ask.from() instanceof Program)
                    .map(ask -> (Program) ask.from()).distinct().toList();
        }

        private static List<Talks.Spot> sorted(java.util.Collection<Talks.Spot> spots) {
            return spots.stream().sorted(Comparator.comparingInt(Talks.Spot::count).reversed()
                    .thenComparing(Talks.Spot::address)).toList();
        }

        // The calls, once every line has its place

        private List<Link> links(List<Group> groups, List<Out> outs) {
            Map<List<Object>, Link> links = new LinkedHashMap<>();
            for (Ask ask : asks) {
                Place to = ask.to() == null ? null : to(groups, ask.to());
                Place from = from(groups, ask.from(), to);
                int out = ask.out() == null ? -1 : out(outs, ask.out());
                if (from != null && (to != null && !to.equals(from) || out >= 0)) {
                    links.merge(java.util.Arrays.asList(from, to, out), new Link(from, to, out, ask.count()),
                            (one, other) -> new Link(from, to, out, one.count() + other.count()));
                }
            }
            return List.copyOf(links.values());
        }

        /** Where a call starts: on the network it goes by when that one names who makes it, else where they are drawn. */
        private Place from(List<Group> groups, Object who, Place to) {
            Group its = to == null ? null : groups.get(to.group());
            for (int i = 0; its != null && i < its.lines().size(); i++) {
                Line line = its.lines().get(i);
                if (line.what() instanceof Also && who.equals(line.program()) && map.listening().stream().noneMatch(port ->
                        programs.of(port).equals(who))) {
                    return new Place(to.group(), i);
                }
            }
            return from(groups, who);
        }

        /** The first line of who calls: what is reached from outside before what is not. */
        private Place from(List<Group> groups, Object who) {
            for (int i = 0; i < groups.size(); i++) {
                Group group = groups.get(i);
                for (int j = 0; j < group.lines().size(); j++) {
                    Line line = group.lines().get(j);
                    if (line.what() instanceof Also) {
                        continue;
                    }
                    if (who.equals(line.program()) || line.program() == null && who.equals(line.what())
                            && !who.equals(group.of()) || line.what() instanceof Several several
                            && who instanceof Program one && several.programs().contains(one)) {
                        return new Place(i, j);
                    }
                }
                if (who.equals(group.of()) || who instanceof Edge.Passage passage && group.of() != null
                        && passagesOf(group.of()).contains(passage)) {
                    return new Place(i, -1);
                }
            }
            return null;
        }

        /** Who answers there: from the server itself, what it alone reaches before what others do. */
        private Place to(List<Group> groups, Door door) {
            Place found = null;
            for (int i = 0; i < groups.size(); i++) {
                Group group = groups.get(i);
                for (int j = 0; j < group.lines().size(); j++) {
                    Line line = group.lines().get(j);
                    boolean here = line.port() == door.port() && door.program().equals(line.program())
                            && (line.what() instanceof Within || !door.within())
                            && (line.endpoint() == null || !udp(line.endpoint()));
                    if (here && (found == null || group.right())) {
                        found = new Place(i, j);
                    }
                }
            }
            return found;
        }

        private static int out(List<Out> outs, OutKey key) {
            int others = -1;
            for (int i = 0; i < outs.size(); i++) {
                if (outs.get(i).where() == key.where()) {
                    if (outs.get(i).port() == key.port()) {
                        return i;
                    }
                    others = outs.get(i).port() == 0 ? i : others;
                }
            }
            return others;
        }
    }

    private static List<Edge.Passage> passagesOf(Edge edge) {
        List<Edge.Passage> all = new ArrayList<>();
        edge.tunnels().stream().filter(tunnel -> !tunnel.cut()).forEach(tunnel -> all.addAll(tunnel.passages()));
        edge.privates().forEach(network -> all.addAll(network.serves()));
        return all;
    }

    static List<Edge.Passage> passagesOf(Object way) {
        return way instanceof Edge.Tunnel tunnel ? tunnel.passages()
                : way instanceof Edge.Private network ? network.serves() : List.of();
    }
}
