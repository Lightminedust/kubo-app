package com.kubo.ui.network;

import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Link;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Vhost;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Mark;
import com.kubo.ui.network.ServerLines.Out;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * One thing of the map and whatever has to do with it, in the order of its picture: where people come from and what the
 * firewall does to them, who calls it on the server, the thing itself, what it calls there, then outside.
 *
 * @param what    a port of the server, or anything else that is clicked on the map
 * @param program who it is, null for what is not a program of the server
 * @param port    the port it is known by, 0 for none
 * @param visits  who is there from outside now, those of the internet first
 * @param callers what calls it on the server, or leads to it: a name of a tunnel does
 * @param called  what it calls on the server
 * @param away    what it calls outside, the nearest first
 * @param others  the other ports of the same program
 */
record PortLines(Object what, Program program, int port, Sky sky, Wall wall, List<Talks.Visit> visits,
                 List<Row> callers, List<Row> called, List<Row> away, List<Other> others) {

    /** Where people come from to get there, before anything of the server. */
    enum From { NOBODY, INTERNET, HOUSE, MEMBERS, CONTAINERS, PRIVATE }

    /**
     * @param way    what a click on it leads to, null when there is nothing more to see
     * @param name   what it is called, empty when its kind says it all
     * @param router whether a router is on the way
     */
    record Sky(From from, Object way, String name, boolean router) {

        private static final Sky NOBODY = new Sky(From.NOBODY, null, "", false);
    }

    /** What the firewall does to them: it is not on the way of everything. */
    enum Wall { ABSENT, THROUGH, SOME, SHUT, UNREAD, AROUND }

    /**
     * Something that calls or is called.
     *
     * @param what  where a click leads
     * @param who   the programs it stands for, nobody when that is not known
     * @param port  the port it is known by, 0 for none
     * @param names what people type that goes from one to the other
     * @param count how many connections are open between them now
     */
    record Row(Object what, List<Program> who, int port, List<Name> names, int count) {

        Row {
            who = List.copyOf(who);
            names = List.copyOf(names);
        }
    }

    /** A name people type, and where it opens: nowhere when it is not a whole one. */
    record Name(String host, String url) {
    }

    /** Another port of the same program, or many that follow each other. */
    record Other(String words, Endpoint port) {
    }

    PortLines {
        visits = List.copyOf(visits);
        callers = List.copyOf(callers);
        called = List.copyOf(called);
        away = List.copyOf(away);
        others = List.copyOf(others);
    }

    /**
     * The way there from outside, followed back for as long as it does not fork: who calls it, who calls that one, up to
     * the door they come in by.
     *
     * @param first what is first on that way, with where people come from to get to it and who calls it; the thing
     *              itself when it is called by several, or straight from outside
     * @param steps from that one to the one that calls the thing itself
     */
    record Path(PortLines first, List<Step> steps) {

        Path {
            steps = List.copyOf(steps);
        }

        /** Where people come from, nobody when the firewall lets none of them get to it. */
        Sky sky() {
            return shut() ? Sky.NOBODY : first.sky();
        }

        Wall wall() {
            return shut() ? Wall.ABSENT : first.wall();
        }

        /** Of the thing itself it is told; of what is on the way there, what comes in counts and nothing else. */
        private boolean shut() {
            return !steps.isEmpty() && first.wall() == Wall.SHUT;
        }
    }

    /**
     * @param row as what it calls sees it
     * @param its the same by itself
     */
    record Step(Row row, PortLines its) {
    }

    /** @param lines the same server as it is on the map */
    static PortLines of(Object what, NetworkMap map, ServerLines lines) {
        return new Making(map, lines).of(what);
    }

    Path path(NetworkMap map, ServerLines lines) {
        return new Making(map, lines).path(this);
    }

    /** How it is drawn: the colour of a port of the server says how far it reaches. */
    Endpoint endpoint() {
        return what instanceof Endpoint one ? one : null;
    }

    private static final class Making {

        private final NetworkMap map;
        private final ServerLines lines;
        private final Programs programs;

        Making(NetworkMap map, ServerLines lines) {
            this.map = map;
            this.lines = lines;
            this.programs = new Programs(map.endpoints(), new Kin(Map.of(), List.of()));
        }

        PortLines of(Object what) {
            if (what instanceof Endpoint port) {
                return port(port);
            }
            if (what instanceof ServerLines.Within within) {
                return new PortLines(what, within.program(), within.port(), Sky.NOBODY, Wall.ABSENT, List.of(),
                        callers(within.program(), within.port(), null), called(by(within.program()), within.program(), null),
                        away(by(within.program()), within.program(), null), others(within.program(), null));
            }
            if (what instanceof Program program) {
                return new PortLines(what, program, 0, Sky.NOBODY, Wall.ABSENT, List.of(), List.of(),
                        called(by(program), program, null), away(by(program), program, null), List.of());
            }
            if (what instanceof Out out) {
                return new PortLines(what, null, out.port(), Sky.NOBODY, Wall.ABSENT, List.of(), callers(out), List.of(),
                        List.of(), List.of());
            }
            if (what instanceof DockerNetwork network) {
                return new PortLines(what, null, 0, Sky.NOBODY, Wall.ABSENT, List.of(), List.of(), on(network), List.of(),
                        List.of());
            }
            Predicate<ServerLines.Link> its = link -> its(link, what);
            Sky sky = what instanceof Edge.Private network ? members(network) : what instanceof ServerLines.Several
                    ? Sky.NOBODY : what instanceof Edge.Passage passage ? of(passage) : new Sky(From.INTERNET, null, "", false);
            List<Row> away = inOrder(away(its, null, null), what);
            List<Row> called = new ArrayList<>(inOrder(called(its, null, null), what));
            called.addAll(besides(what, called, away));
            return new PortLines(what, null, 0, sky, sky.from() == From.INTERNET && stands() ? Wall.AROUND : Wall.ABSENT,
                    List.of(), List.of(), called, away, List.of());
        }

        /** Everybody on a network, by the port that answers there: the one they are drawn with, or the first they have. */
        private List<Row> on(DockerNetwork network) {
            return network.containers().stream().sorted().map(name -> {
                Program program = Program.container(name);
                Line line = lines.of(program);
                Endpoint door = line == null ? null : line.endpoint();
                List<PortMapping> tcp = map.naming().portsOf(name).stream().filter(one -> !one.protocol()
                        .equalsIgnoreCase("udp")).sorted(Comparator.comparingInt(PortMapping::containerPort)).toList();
                int port = door != null ? tcp.stream().filter(one -> one.hostPort() == door.port()).findFirst()
                        .map(PortMapping::containerPort).orElse(door.port()) : line != null && line.port() > 0 ? line.port()
                        : tcp.isEmpty() ? 0 : tcp.get(0).containerPort();
                return new Row(door != null ? door : line != null ? line.what() : port > 0 ? new ServerLines.Within(program, port)
                        : program, List.of(program), port, List.of(), 0);
            }).toList();
        }

        /** What only the members of a private network reach, and the names that lead to something nobody saw. */
        private List<Row> besides(Object way, List<Row> called, List<Row> away) {
            List<Row> besides = new ArrayList<>();
            if (way instanceof Edge.Private network) {
                map.listening().stream().filter(port -> port.socket().bindAddress().equals(network.address())
                        && called.stream().noneMatch(row -> port.equals(row.what())))
                        .forEach(port -> besides.add(new Row(port, List.of(programs.of(port)), port.port(), List.of(), 0)));
            }
            Set<String> found = new LinkedHashSet<>();
            Stream.concat(called.stream(), away.stream()).flatMap(row -> row.names().stream())
                    .forEach(name -> found.add(name.host()));
            (way instanceof Edge.Passage one ? List.of(one) : ServerLines.passagesOf(way)).stream()
                    .filter(passage -> passage.port() > 0 && !found.contains(passage.host()))
                    .forEach(passage -> besides.add(new Row(passage, List.of(), passage.port(),
                            List.of(new Name(passage.host(), passage.url())), 0)));
            return besides;
        }

        /** The names of a tunnel as it lists them, whichever somebody came by last. */
        private static List<Row> inOrder(List<Row> rows, Object way) {
            List<String> order = ServerLines.passagesOf(way).stream().map(Edge.Passage::host).toList();
            return rows.stream().map(row -> new Row(row.what(), row.who(), row.port(), row.names().stream()
                    .sorted(Comparator.comparingInt(name -> order.indexOf(name.host()))).toList(), row.count())).toList();
        }

        /** A name of a private network is for its members, a name of a tunnel for everybody. */
        private Sky of(Edge.Passage passage) {
            return map.edge().privates().stream().filter(one -> one.serves().contains(passage)).findFirst()
                    .map(Making::members).orElse(new Sky(From.INTERNET, null, "", false));
        }

        private static Sky members(Edge.Private network) {
            return new Sky(From.MEMBERS, network, "", false);
        }

        /** Whether a call starts from a name, a tunnel, a private network, or programs drawn together. */
        private boolean its(ServerLines.Link link, Object what) {
            Line from = lines.at(link.from());
            Object group = lines.groups().get(link.from().group()).of();
            return from != null && from.what().equals(what) || group != null && group.equals(what)
                    || from == null && what instanceof Edge.Passage passage && ServerLines.passagesOf(group).contains(passage);
        }

        private Predicate<ServerLines.Link> by(Program program) {
            return link -> lines.at(link.from()) != null && program.equals(lines.at(link.from()).program());
        }

        // The way there

        Path path(PortLines self) {
            List<Step> steps = new ArrayList<>();
            Set<Program> passed = new LinkedHashSet<>();
            PortLines first = self;
            while (first.callers.size() == 1 && !(first.callers.get(0).what() instanceof ServerLines.Several)
                    && (first.sky.from() == From.NOBODY || first != self && first.wall == Wall.SHUT)) {
                passed.add(first.program);
                Row caller = first.callers.get(0);
                PortLines its = of(caller.what());
                if (its.program != null && passed.contains(its.program)) {
                    break;
                }
                steps.add(0, new Step(caller, its));
                first = its;
            }
            return new Path(first, steps);
        }

        // A port of the server

        private PortLines port(Endpoint port) {
            Program program = programs.of(port);
            boolean tcp = port.socket().protocol() == Protocol.TCP;
            List<Talks.Visit> visits = !tcp ? List.of() : map.talks().visits().stream()
                    .filter(visit -> visit.port() == port.port() && visit.to().equals(program)).toList();
            return new PortLines(port, program, port.port(), sky(port), wall(port), visits,
                    tcp ? callers(program, port.port(), port) : List.of(), called(by(program), program, port),
                    away(by(program), program, port), others(program, port));
        }

        private Sky sky(Endpoint port) {
            Edge edge = map.edge();
            return switch (port.reach()) {
                case ISOLATED -> Sky.NOBODY;
                case PRIVATE -> bound(port.socket().bindAddress());
                case OPEN -> new Sky(From.INTERNET, null, "", edge.behind());
                case LAN, TRUSTED, SHIELDED, UNKNOWN -> edge.behind() ? new Sky(From.HOUSE, edge, edge.lan(), true)
                        : new Sky(From.INTERNET, null, "", false);
            };
        }

        /** Who a private address of the server is for: that of the network it is on. */
        private Sky bound(String address) {
            Edge edge = map.edge();
            for (Edge.Private network : edge.privates()) {
                if (network.address().equals(address)) {
                    return members(network);
                }
            }
            String link = map.identity().links().stream().filter(one -> one.addresses().stream()
                    .anyMatch(at -> at.address().equals(address))).map(Link::name).findFirst().orElse("");
            if (map.naming().bridge(link)) {
                return new Sky(From.CONTAINERS, null, map.naming().networkName(link), false);
            }
            boolean house = edge.behind() && map.identity().defaultRoute().map(route -> route.device().equals(link))
                    .orElse(false);
            return house ? new Sky(From.HOUSE, edge, edge.lan(), true) : new Sky(From.PRIVATE, null, link, false);
        }

        /** Whether there is a firewall to go round, whatever its rules are. */
        private boolean stands() {
            return map.firewall().isEnforcing() || map.firewall().unread();
        }

        private Wall wall(Endpoint port) {
            return switch (port.reach()) {
                case ISOLATED, PRIVATE -> Wall.ABSENT;
                case TRUSTED -> Wall.SOME;
                case SHIELDED -> Wall.SHUT;
                case UNKNOWN -> Wall.UNREAD;
                case LAN, OPEN -> stands() && port.pastTheFirewall() ? Wall.AROUND : Wall.THROUGH;
            };
        }

        /** The ones the program is found on besides, in their order. */
        private List<Other> others(Program program, Endpoint port) {
            if (!program.known()) {
                return List.of();
            }
            List<Endpoint> all = map.listening().stream().filter(one -> !one.equals(port) && programs.of(one)
                    .equals(program)).toList();
            List<Other> others = new ArrayList<>();
            for (Mark mark : new Line(program, program, 0, all).marks()) {
                boolean udp = mark.ports().stream().allMatch(one -> one.socket().protocol() == Protocol.UDP);
                boolean twin = port != null && mark.from() == mark.to() && mark.from() == port.port();
                others.add(new Other(mark.words() + (udp ? " udp" : twin && !same(mark.ports().get(0), port) ? " tcp" : ""),
                        mark.ports().get(0)));
            }
            return others;
        }

        private static boolean same(Endpoint one, Endpoint other) {
            return one.socket().protocol() == other.socket().protocol();
        }

        // Who calls

        /** @param port the port they come to, null when only its network reaches it */
        private List<Row> callers(Program program, int number, Endpoint port) {
            List<Row> rows = new ArrayList<>();
            List<ServerLines.Link> links = lines.links().stream().filter(link -> link.to() != null
                    && lines.at(link.to()).port() == number && program.equals(lines.at(link.to()).program())
                    && (lines.at(link.to()).what() instanceof ServerLines.Within) == (port == null)).toList();
            Set<Program> known = new LinkedHashSet<>();
            links.forEach(link -> known.addAll(who(lines.at(link.from()))));
            // What a tunnel asks is asked by whoever comes through one of its names.
            List<Program> carriers = map.talks().calls().stream().filter(call -> call.port() == number
                    && call.to().equals(program) && !known.contains(call.from())).map(Talks.Call::from).toList();
            for (ServerLines.Link link : links) {
                Line line = lines.real(lines.at(link.from()));
                if (line == null || line.program() == null && !(line.what() instanceof ServerLines.Several)) {
                    rows.add(new Row(line == null ? lines.groups().get(link.from().group()).of() : line.what(), carriers, 0,
                            List.of(), link.count()));
                    continue;
                }
                Endpoint door = line.endpoint() == null ? null : door(line, port);
                rows.add(new Row(door == null ? line.what() : door, who(line), door == null ? line.port() : door.port(),
                        line.program() == null ? List.of() : names(line.program(), program, port), link.count()));
            }
            return rows.stream().sorted(Comparator.comparingInt(Making::rank)).toList();
        }

        /** Something outside: whoever calls it. */
        private List<Row> callers(Out out) {
            List<Row> rows = new ArrayList<>();
            for (ServerLines.Link link : lines.links()) {
                Out to = link.out() < 0 ? null : lines.outs().get(link.out());
                Line line = lines.real(lines.at(link.from()));
                if (to != null && to.where() == out.where() && to.port() == out.port()) {
                    Endpoint door = line == null || line.endpoint() == null ? null : door(line, null);
                    rows.add(new Row(door != null ? door : line == null ? lines.groups().get(link.from().group()).of()
                            : line.what(), who(line), door != null ? door.port() : line == null ? 0 : line.port(), List.of(),
                            link.count()));
                }
            }
            return rows.stream().sorted(Comparator.comparingInt(Making::rank)).toList();
        }

        private static List<Program> who(Line line) {
            return line == null ? List.of() : line.what() instanceof ServerLines.Several several ? several.programs()
                    : line.program() == null ? List.of() : List.of(line.program());
        }

        /** Names first, then the programs that have a port, then those that only call. */
        private static int rank(Row row) {
            return !row.names().isEmpty() ? 0 : row.what() instanceof Edge.Passage || row.what() instanceof Edge.Tunnel
                    || row.what() instanceof Edge.Private ? 1 : row.port() > 0 ? 2
                    : row.what() instanceof ServerLines.Several ? 4 : 3;
        }

        /**
         * The port of a program that calls: for a proxy the one its names come by, the secure one first. For any other
         * the one somebody comes to, then the one something calls, then the one it is drawn on.
         */
        private Endpoint door(Line line, Endpoint to) {
            List<Endpoint> doors = map.listening().stream().filter(port -> programs.of(port).equals(line.program())
                    && port.socket().protocol() == Protocol.TCP).toList();
            Comparator<Endpoint> secure = Comparator.comparing((Endpoint port) -> port.port() == 443);
            return doors.stream().filter(port -> to != null && map.leads(port, to))
                    .max(secure.thenComparingInt(Endpoint::port))
                    .or(() -> doors.stream().filter(port -> map.talks().visits().stream().anyMatch(visit -> visit.port()
                            == port.port() && visit.to().equals(line.program()))).max(secure))
                    .or(() -> doors.stream().filter(port -> map.talks().calls().stream().anyMatch(call -> !call.within()
                            && call.port() == port.port() && call.to().equals(line.program()))).findFirst())
                    .orElse(line.endpoint());
        }

        // What is called

        /** @param door the port of a proxy that is looked at, for the names that come by it only; null for any */
        private List<Row> called(Predicate<ServerLines.Link> its, Program from, Endpoint door) {
            Map<ServerLines.Place, Row> rows = new LinkedHashMap<>();
            for (ServerLines.Link link : lines.links()) {
                if (link.to() == null || !its.test(link)) {
                    continue;
                }
                Line to = lines.at(link.to());
                List<Name> names = from != null ? names(from, to.program(), to.endpoint(), door) : hosts(link, to);
                rows.merge(link.to(), new Row(to.endpoint() == null ? to.what() : to.endpoint(), who(to), to.port(), names,
                        link.count()), Making::both);
            }
            return rows.entrySet().stream().sorted(Comparator.comparing((Map.Entry<ServerLines.Place, Row> one) ->
                    lines.groups().get(one.getKey().group()).kind()).reversed()
                    .thenComparingInt(one -> one.getValue().port())).map(Map.Entry::getValue).toList();
        }

        private static Row both(Row one, Row other) {
            return new Row(one.what(), one.who(), one.port(), Stream.concat(one.names().stream(), other.names().stream())
                    .distinct().toList(), one.count() + other.count());
        }

        private List<Row> away(Predicate<ServerLines.Link> its, Program from, Endpoint door) {
            Map<Integer, Row> rows = new LinkedHashMap<>();
            for (ServerLines.Link link : lines.links()) {
                if (link.out() >= 0 && its.test(link)) {
                    Out out = lines.outs().get(link.out());
                    rows.merge(link.out(), new Row(out, List.of(), out.port(), from == null ? hosts(link, null)
                            : names(from, out, door), link.count()), Making::both);
                }
            }
            return rows.values().stream().sorted(Comparator.comparing((Row row) -> ((Out) row.what()).where())
                    .thenComparing(Comparator.comparingInt(Row::count).reversed()).thenComparingInt(Row::port)).toList();
        }

        // What people type

        /** The names a proxy sends from here to there, each once, over https when it can be. */
        private List<Name> names(Program proxy, Program to, Endpoint port) {
            return names(proxy, to, port, null);
        }

        private List<Name> names(Program proxy, Program to, Endpoint port, Endpoint door) {
            Stream<Name> sites = port == null || !proxy.name().equals("nginx") ? Stream.of() : port.servedBy().stream()
                    .filter(site -> door == null || site.listenPorts().contains(door.port())).map(Making::name);
            List<Way> through = door == null ? map.ways() : map.waysThrough(door);
            Stream<Name> ways = (port != null ? map.waysTo(port) : map.ways().stream().filter(way -> !way.container()
                    .isEmpty() && way.container().equals(to.name())).toList()).stream()
                    .filter(way -> through.contains(way) && proxy.equals(by(way))).map(Making::name);
            return once(Stream.concat(sites, ways));
        }

        /** The same to another machine, by its address. */
        private List<Name> names(Program proxy, Out out, Endpoint door) {
            Set<String> addresses = new LinkedHashSet<>();
            out.spots().forEach(spot -> addresses.add(spot.address()));
            Stream<Name> sites = !proxy.name().equals("nginx") ? Stream.of() : map.vhosts().stream()
                    .filter(site -> door == null || site.listenPorts().contains(door.port())).filter(site -> site
                    .proxyTargets().stream().anyMatch(to -> to.port() == out.port() && addresses.contains(to.host())))
                    .map(Making::name);
            List<Way> through = door == null ? map.ways() : map.waysThrough(door);
            Stream<Name> ways = through.stream().filter(way -> way.port() == out.port() && proxy.equals(by(way))
                    && addresses.contains(way.target().replaceFirst(":\\d+$", ""))).map(Making::name);
            return once(Stream.concat(sites, ways));
        }

        private Program by(Way way) {
            return way.through().isEmpty() ? programs.named(way.by()).orElse(null) : Program.container(way.through());
        }

        /** What a tunnel or a private network calls it by, when that is what is looked at. */
        private List<Name> hosts(ServerLines.Link link, Line to) {
            Line from = lines.at(link.from());
            if (from != null) {
                return from.what() instanceof Edge.Passage passage ? List.of(new Name(passage.host(), passage.url()))
                        : List.of();
            }
            return ServerLines.passagesOf(lines.groups().get(link.from().group()).of()).stream().filter(passage ->
                    to != null && passage.target().isEmpty() && passage.port() == to.port())
                    .map(passage -> new Name(passage.host(), passage.url())).toList();
        }

        private static Name name(Vhost site) {
            return new Name(site.title(), site.url().contains("://") ? site.url() : "");
        }

        private static Name name(Way way) {
            return new Name(way.host(), way.opens() ? way.url() : "");
        }

        private static List<Name> once(Stream<Name> names) {
            Map<String, Name> by = new LinkedHashMap<>();
            names.forEach(name -> by.merge(name.host(), name, (one, other) -> one.url().startsWith("https") ? one : other));
            return List.copyOf(by.values());
        }
    }

    /** Whether nobody of the server calls it as far as anybody can see, and it can be seen: UDP keeps no list. */
    boolean uncalled() {
        return callers.isEmpty() && visits.isEmpty() && port > 0 && (endpoint() == null || endpoint().socket().protocol()
                == Protocol.TCP);
    }
}
