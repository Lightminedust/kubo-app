package com.kubo.network;

import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Connection;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Naming.Place;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Upstream;
import com.kubo.model.network.Vhost;
import com.kubo.model.network.Voice.Between;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort.Protocol;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Puts together who talks to whom, from the connections of the server, those of its containers and what its proxies
 * are told to do, and remembers it for the session: a page is asked for and answered between two readings, and the
 * program that answered still talks to its database.
 */
public final class TalkBook {

    /** How long a program with no port, that nobody keeps running, is remembered after it was seen. */
    private static final Duration PASSING = Duration.ofMinutes(2);
    /** How many addresses are remembered of one thing called outside. */
    private static final int MOST = 200;
    /** What every program asks of every server: names, the time, an address. It says nothing of any of them. */
    private static final Set<Integer> CHORES = Set.of(53, 67, 68, 123, 546, 547, 5353);

    private record Line(Program from, Program to, int port, boolean within) {
    }

    private record Out(Program from, int port, Place where) {
    }

    private record Came(String address, Program to, int port) {
    }

    private record Asked(Out way, String address) {
    }

    /**
     * Where a site of nginx sends its visitors.
     *
     * @param doors the ports the site answers on
     */
    record Route(List<Integer> doors, String host, int port) {
    }

    /** What a program of the server is known by: which one it is, and the port it is reached on. */
    private record Port(Program program, int port, boolean within) {
    }

    /** One reading, before it is told. */
    private final class Reading {

        private final TalkCommands.Read read;
        private final Naming naming;
        private final Programs programs;
        private final List<Endpoint> endpoints;
        private final Map<String, TalkCommands.Box> byAddress = new HashMap<>();
        private final Map<Came, Integer> visits = new LinkedHashMap<>();
        private final Map<Line, Integer> calls = new LinkedHashMap<>();
        private final Map<Out, Map<String, Integer>> away = new LinkedHashMap<>();

        Reading(TalkCommands.Read read, List<Endpoint> endpoints, Naming naming, Kin kin) {
            this.read = read;
            this.naming = naming;
            this.endpoints = endpoints;
            this.programs = new Programs(endpoints, kin);
            read.boxes().forEach(box -> box.addresses().forEach(address -> byAddress.put(address, box)));
        }

        /** What the server says of its own sockets. */
        private void server() {
            Map<Line, Integer> seen = new LinkedHashMap<>();
            for (Connection one : read.connections()) {
                Object part = part(one);
                if (part instanceof Line line) {
                    seen.merge(line, 1, Integer::sum);
                } else if (part instanceof Came came) {
                    visits.merge(came, 1, Integer::sum);
                } else if (part instanceof Asked asked && one.protocol() == Protocol.TCP) {
                    away.computeIfAbsent(asked.way(), any -> new LinkedHashMap<>()).merge(asked.address(), 1, Integer::sum);
                }
            }
            seen.forEach((line, count) -> calls.merge(line, count, Math::max));
        }

        /**
         * What a connection of the server is: a {@link Line} of one of its programs to another, somebody who
         * {@link Came}, something {@link Asked} outside. Null when it says nothing, or when its other half says it.
         */
        private Object part(Connection one) {
            if (CHORES.contains(one.servicePort())) {
                return null;
            }
            String other = one.remoteAddress();
            TalkCommands.Box box = byAddress.get(other);
            if (one.inbound()) {
                return here(other) ? null : came(other, at(one.localPort(), one), one.localPort());
            }
            // Docker's own proxy: what it is asked is asked of the container, what it asks is the second half.
            if (one.process().equals("docker-proxy") || box != null && one.process().isEmpty()
                    && published(box, one.remotePort()).isPresent()) {
                return null;
            }
            return gone(other, one.remotePort()) ? null : asked(programs.of(one.pid(), one.process(), one.unit()), other, one.remotePort());
        }

        /**
         * Whether the one that answered there is gone: a container that is taken off a network can leave those that called it with
         * an open line to an address that another one, which does not listen on that port, was given since.
         */
        private boolean gone(String address, int port) {
            TalkCommands.Box box = byAddress.get(address);
            return box != null && box.held() != null && !box.held().contains(port);
        }

        /** The programs at work in each service, by the ports they hold and by the connections they have. */
        private Map<String, Set<Program>> units() {
            Map<String, Set<Program>> units = new HashMap<>();
            for (Endpoint endpoint : endpoints) {
                add(units, endpoint.socket().unit(), programs.of(endpoint));
            }
            for (Connection one : read.connections()) {
                add(units, one.unit(), one.inbound() ? at(one.localPort(), one)
                        : programs.of(one.pid(), one.process(), one.unit()));
            }
            return units;
        }

        private static void add(Map<String, Set<Program>> units, String unit, Program program) {
            if (!unit.isEmpty() && program.known()) {
                units.computeIfAbsent(unit, any -> new LinkedHashSet<>()).add(program);
            }
        }

        private boolean here(String address) {
            Place where = naming.kindOf(address);
            return where == Place.LOOPBACK || where == Place.THIS_SERVER;
        }

        private Object came(String from, Program to, int port) {
            TalkCommands.Box box = byAddress.get(from);
            return box != null || naming.kindOf(from) == Place.DOCKER
                    ? new Line(Program.container(box == null ? from : box.name()), to, port, false)
                    : new Came(from, to, port);
        }

        private Object asked(Program from, String address, int port) {
            Port to = answering(address, port);
            return to != null ? new Line(from, to.program(), to.port(), to.within())
                    : new Asked(new Out(from, port, naming.kindOf(address)), address);
        }

        /** What each container says of its own. */
        private void containers() {
            for (TalkCommands.Box box : read.boxes()) {
                Program self = Program.container(box.name());
                for (TalkCommands.Line line : box.lines()) {
                    Place where = naming.kindOf(line.address());
                    TalkCommands.Box other = byAddress.get(line.address());
                    if (where == Place.LOOPBACK || CHORES.contains(line.port()) || !line.in() && gone(line.address(), line.port())) {
                        continue;
                    }
                    if (line.in()) {
                        // Whoever is on this server said it already, unless it is over: one end alone remembers it.
                        Port port = port(box, line.port());
                        if (other != null && line.count() == 0) {
                            calls.putIfAbsent(new Line(Program.container(other.name()), self, port.port(), port.within()),
                                    0);
                        } else if (other == null && line.count() > 0 && where != Place.THIS_SERVER
                                && where != Place.DOCKER) {
                            visits.merge(new Came(line.address(), self, port.port()), line.count(), Math::max);
                        }
                        continue;
                    }
                    Port to = answering(line.address(), line.port());
                    if (to != null) {
                        calls.merge(new Line(self, to.program(), to.port(), to.within()), line.count(), Math::max);
                    } else {
                        away.computeIfAbsent(new Out(self, line.port(), where), any -> new LinkedHashMap<>())
                                .merge(line.address(), line.count(), Math::max);
                    }
                }
            }
        }

        /** What the proxies are told to do: they call for each visitor, and most of the time nobody is there. */
        private void routes(List<Route> sites, List<Way> ways) {
            for (Route site : sites) {
                Program from = site.doors().stream().sorted(Comparator.reverseOrder()).map(programs::at)
                        .flatMap(Optional::stream).findFirst().orElse(null);
                if (from != null) {
                    sends(from, site.host(), site.port());
                }
            }
            for (Way way : ways) {
                Program from = way.through().isEmpty() ? programs.named(way.by()).orElse(null)
                        : Program.container(way.through());
                if (from == null) {
                    continue;
                }
                if (way.container().isEmpty()) {
                    if (way.port() > 0) {
                        sends(from, way.target().replaceFirst(":\\d+$", "").replaceAll("[\\[\\]]", ""), way.port());
                    }
                } else {
                    int port = way.port() > 0 ? way.port() : only(way.container());
                    if (port > 0) {
                        route(from, port(way.container(), port));
                    }
                }
            }
        }

        /** Where a proxy sends, as it is written: a port of this server, one of its containers, another machine. */
        private void sends(Program from, String host, int port) {
            TalkCommands.Box box = byAddress.get(host);
            Place where = naming.kindOf(host.matches("localhost|host\\.docker\\.internal") ? "127.0.0.1" : host);
            if (box == null && (where == Place.LOOPBACK || where == Place.THIS_SERVER)) {
                programs.at(port).ifPresent(to -> route(from, new Port(to, port, false)));
            } else if (box != null || where == Place.DOCKER) {
                route(from, answering(host, port));
            } else if (host.matches("[0-9.]+|[0-9a-fA-F:]*:[0-9a-fA-F:.]*")) {
                away.computeIfAbsent(new Out(from, port, where), any -> new LinkedHashMap<>()).putIfAbsent(host, 0);
            }
        }

        private void route(Program from, Port to) {
            calls.putIfAbsent(new Line(from, to.program(), to.port(), to.within()), 0);
        }

        /** The one port a container has, which is where a proxy that was told none sends; 0 when it has several. */
        private int only(String container) {
            List<Integer> ports = naming.portsOf(container).stream().map(PortMapping::containerPort).distinct()
                    .toList();
            return ports.size() == 1 ? ports.get(0) : 0;
        }

        /**
         * What answers at an address of the server, null when it is not one of its own. A container Docker says
         * nothing of is known by its address: the network it is on is a bridge of the server, so it is in it.
         */
        private Port answering(String address, int port) {
            TalkCommands.Box box = byAddress.get(address);
            return box != null ? port(box, port) : switch (naming.kindOf(address)) {
                case LOOPBACK, THIS_SERVER -> new Port(at(port, null), port, false);
                case DOCKER -> new Port(Program.container(address), port, true);
                case PRIVATE, INTERNET -> null;
            };
        }

        /**
         * What answers on a port of the server.
         *
         * @param held the connection it holds there, when there is one: its process says who, should nothing listen
         */
        private Program at(int port, Connection held) {
            Optional<Program> program = programs.at(port);
            if (program.isPresent()) {
                return program.get();
            }
            // Docker can publish a port without anything listening on it.
            for (String container : naming.withPorts()) {
                if (naming.portsOf(container).stream().anyMatch(one -> one.isPublished() && one.hostPort() == port)) {
                    return Program.container(container);
                }
            }
            return held == null ? Program.UNKNOWN : programs.of(held.pid(), held.process(), held.unit());
        }

        /** A port of a container as the server knows it: by the one it is published on, or by its own. */
        private Port port(TalkCommands.Box box, int port) {
            return port(box.name(), port);
        }

        private Port port(String container, int port) {
            Optional<Integer> published = naming.portsOf(container).stream()
                    .filter(one -> one.isPublished() && one.containerPort() == port).map(PortMapping::hostPort)
                    .min(Comparator.naturalOrder());
            return new Port(Program.container(container), published.orElse(port), published.isEmpty());
        }

        private Optional<Integer> published(TalkCommands.Box box, int port) {
            Port as = port(box, port);
            return as.within() ? Optional.empty() : Optional.of(as.port());
        }

        /** Whether what answered there still does: what is talked to right now does. */
        private boolean answers(Line line) {
            return calls.getOrDefault(line, 0) > 0 || (line.within() ? runs(line.to().name())
                    : programs.at(line.port()).map(line.to()::equals)
                    .orElse(line.to().kind() == ServiceOwner.Kind.DOCKER && runs(line.to().name())));
        }

        /**
         * Whether this container is there, by the list Docker gave or by what it said itself since. One known by its
         * address is, as long as Docker says nothing of any.
         */
        private boolean runs(String container) {
            return naming.withPorts().contains(container)
                    || byAddress.values().stream().anyMatch(box -> box.name().equals(container))
                    || naming.withPorts().isEmpty() && byAddress.isEmpty()
                    && naming.kindOf(container) == Place.DOCKER;
        }
    }

    /**
     * Who is who on the server as the last reading found them: enough to tell whose a connection is without asking the
     * server for the name of every process again.
     */
    static final class Ears {

        private final Reading reading;
        private final Talks talks;
        private final Set<Integer> listening = new HashSet<>();
        private final Map<List<Object>, Connection> known = new HashMap<>();
        /** The containers that can be listened to, those whose process is known. */
        private final Map<Program, TalkCommands.Box> boxes = new LinkedHashMap<>();

        private Ears(Reading reading, Talks talks) {
            this.reading = reading;
            this.talks = talks;
            reading.endpoints.forEach(endpoint -> listening.add(endpoint.port()));
            reading.read.connections().forEach(one -> known.put(List.of(one.localAddress(), one.localPort(),
                    one.remoteAddress(), one.remotePort()), one));
            reading.read.boxes().stream().filter(box -> box.pid() > 0)
                    .forEach(box -> boxes.put(Program.container(box.name()), box));
        }

        // Where to listen

        /** Whether its connections are among those of the server itself, seen from one end or from the other. */
        boolean onServer(Between one) {
            return ends(one).anyMatch(who -> who.kind() != ServiceOwner.Kind.DOCKER || !boxes.containsKey(who)
                    && shares(who));
        }

        /** Whether one of the two is a container that can be listened to. */
        boolean inside(Between one) {
            return ends(one).anyMatch(boxes::containsKey);
        }

        /** The containers among the two that can be listened to, by their process. */
        List<Integer> of(Between one) {
            return ends(one).map(boxes::get).filter(Objects::nonNull).map(TalkCommands.Box::pid).toList();
        }

        private static Stream<Program> ends(Between one) {
            return Stream.of(Optional.ofNullable(one.from()), Optional.ofNullable(one.to())).flatMap(Optional::stream);
        }

        /** A container that is on the network of the server: Docker publishes nothing for it, and yet it listens. */
        private boolean shares(Program container) {
            return reading.naming.portsOf(container.name()).stream().noneMatch(PortMapping::isPublished)
                    && reading.endpoints.stream().map(reading.programs::of).anyMatch(container::equals);
        }

        /** The ports to listen to on the server for these to be heard. */
        Set<Integer> ports(Collection<Between> wanted) {
            return wanted.stream().filter(one -> one.port() > 0 && (onServer(one) || one.to() != null
                    && listening.contains(one.port()))).map(Between::port).collect(Collectors.toSet());
        }

        /** The containers to listen to, by their process: theirs, and whoever those talk to. */
        Set<Integer> boxes(Collection<Between> wanted) {
            Set<Program> all = wanted.stream().flatMap(Ears::ends).filter(boxes::containsKey)
                    .collect(Collectors.toCollection(HashSet::new));
            List<Talks.Call> between = talks.calls().stream().filter(call -> boxes.containsKey(call.from())
                    && boxes.containsKey(call.to())).toList();
            for (int before = -1; before != all.size(); ) {
                before = all.size();
                between.stream().filter(call -> all.contains(call.from()) || all.contains(call.to()))
                        .forEach(call -> all.addAll(List.of(call.from(), call.to())));
            }
            return all.stream().map(one -> boxes.get(one).pid()).collect(Collectors.toSet());
        }

        // Whose it is

        /** Whether the other end called, rather than answered. */
        boolean came(VoiceCommands.Line line) {
            return listening.contains(line.herePort()) && !listening.contains(line.therePort());
        }

        /** The conversation it is part of; none when its other half says it. */
        Optional<Between> of(VoiceCommands.Line line) {
            Connection one = known.get(List.<Object>of(line.here(), line.herePort(), line.there(), line.therePort()));
            return between(reading.part(one != null ? one : new Connection(Protocol.TCP, line.here(), line.herePort(),
                    line.there(), line.therePort(), "", Connection.UNKNOWN_PID, came(line))), one != null);
        }

        /** The same of those that are over: only one half of them is left, and it does not say who held it. */
        Optional<Between> of(VoiceCommands.Over over) {
            if (CHORES.contains(over.port())) {
                return Optional.empty();
            }
            if (over.in()) {
                Program at = reading.at(over.port(), null);
                return between(over.there().equals("*") ? new Came("", at, over.port()) : reading.here(over.there())
                        ? new Line(Program.UNKNOWN, at, over.port(), false) : reading.came(over.there(), at, over.port()),
                        false);
            }
            // What Docker's own proxy asks of a container is the second half of what it is asked itself.
            TalkCommands.Box box = reading.byAddress.get(over.there());
            return over.there().equals("*") || box != null && reading.published(box, over.port()).isPresent()
                    ? Optional.empty() : between(reading.asked(Program.UNKNOWN, over.there(), over.port()), false);
        }

        /** The container that runs as this process, null when it is not known. */
        Program box(int pid) {
            return boxes.entrySet().stream().filter(one -> one.getValue().pid() == pid).map(Map.Entry::getKey).findFirst()
                    .orElse(null);
        }

        /** A port of a container as the server knows it. */
        int port(Program box, int port) {
            return reading.port(boxes.get(box), port).port();
        }

        /** Whether a container talks to itself there. */
        boolean itself(String there) {
            return !there.equals("*") && reading.naming.kindOf(there) == Place.LOOPBACK;
        }

        /** Whether that is the server, which has its half of the connection among its own. */
        boolean server(String there) {
            return !there.equals("*") && reading.naming.kindOf(there) == Place.THIS_SERVER;
        }

        /** What a connection of a container is part of, seen from inside. */
        Optional<Between> of(Program box, boolean in, int port, String there) {
            if (CHORES.contains(port) || there.equals("*") && !in) {
                return Optional.empty();
            }
            return between(!in ? reading.asked(box, there, port) : there.equals("*") ? new Came("", box, port(box, port))
                    : reading.came(there, box, port(box, port)), true);
        }

        /**
         * @param named whether who called is known. The only program of the server that ever does is taken for them
         *              otherwise, and nobody when there are several: a container is always known by its address
         */
        private Optional<Between> between(Object part, boolean named) {
            if (part instanceof Came came) {
                return Optional.of(Between.visits(came.to(), came.port()));
            }
            if (part instanceof Line line) {
                return Optional.of(Between.programs(named || line.from().known() ? line.from() : only(talks.calls()
                        .stream().filter(call -> call.port() == line.port() && call.to().equals(line.to()))
                        .map(Talks.Call::from)), line.to(), line.port()));
            }
            if (part instanceof Asked asked) {
                Out way = asked.way();
                return Optional.of(Between.away(named ? way.from() : only(talks.away().stream().filter(one -> one.port()
                        == way.port() && one.where() == way.where()).map(Talks.Away::from)), way.port(), way.where()));
            }
            return Optional.empty();
        }

        private Program only(Stream<Program> who) {
            List<Program> all = who.filter(one -> !boxes.containsKey(one)).distinct().toList();
            return all.size() == 1 ? all.get(0) : Program.UNKNOWN;
        }
    }

    private final Map<Line, Instant> calls = new LinkedHashMap<>();
    private final Map<Out, Map<String, Instant>> away = new LinkedHashMap<>();
    private final Map<String, Set<Program>> units = new HashMap<>();
    private volatile Ears ears;

    /** Who talks to whom at one moment, for a server that is not followed. */
    public static Talks once(TalkCommands.Read read, List<Endpoint> endpoints, Naming naming, Kin kin,
                             List<Vhost> sites, List<Way> ways) {
        return new TalkBook().read(read, endpoints, naming, kin, List.of(), routes(sites, List.of()), ways,
                Instant.EPOCH);
    }

    /** Where the sites send, a name that stands for several servers being each of them. */
    static List<Route> routes(List<Vhost> sites, List<Upstream> pools) {
        List<Route> routes = new ArrayList<>();
        for (Vhost site : sites) {
            for (Vhost.ProxyTarget target : site.proxyTargets()) {
                List<String> members = pools.stream().filter(pool -> pool.name().equals(target.host()))
                        .flatMap(pool -> pool.servers().stream()).filter(one -> !one.down())
                        .map(Upstream.Member::address).toList();
                if (members.isEmpty()) {
                    routes.add(new Route(site.listenPorts(), target.host().replaceAll("[\\[\\]]", ""), target.port()));
                }
                for (String member : members) {
                    int colon = member.lastIndexOf(':');
                    if (colon > 0 && member.substring(colon + 1).matches("\\d{1,5}")) {
                        routes.add(new Route(site.listenPorts(), member.substring(0, colon).replaceAll("[\\[\\]]", ""),
                                Integer.parseInt(member.substring(colon + 1))));
                    }
                }
            }
        }
        return routes;
    }

    /** Whether a site sends its visitors to this port of the server itself. */
    static boolean serves(Vhost site, int port, List<Upstream> pools) {
        return routes(List.of(site), pools).stream().anyMatch(route -> route.port() == port
                && (route.host().equals("127.0.0.1") || route.host().equals("localhost") || route.host().equals("::1")));
    }

    /** Lets go of everything seen before: whoever could not be named then may be now. */
    void forget() {
        calls.clear();
        away.clear();
        units.clear();
    }

    /**
     * Who talks to whom now, and who did since the session began as long as both are still there.
     *
     * @param apps  the applications PM2 keeps
     * @param sites where nginx is told to send
     * @param ways  where the other proxies are
     */
    Talks read(TalkCommands.Read read, List<Endpoint> endpoints, Naming naming, Kin kin, List<PmApp> apps,
               List<Route> sites, List<Way> ways, Instant now) {
        Reading reading = new Reading(read, endpoints, naming, kin);
        reading.server();
        reading.containers();
        reading.routes(sites, ways);
        reading.calls.keySet().removeIf(line -> line.from().equals(line.to()));
        reading.calls.keySet().forEach(line -> calls.put(line, now));
        reading.away.forEach((way, spots) -> {
            Map<String, Instant> known = away.computeIfAbsent(way, any -> new LinkedHashMap<>());
            spots.keySet().forEach(address -> {
                known.remove(address);
                known.put(address, now);
            });
            while (known.size() > MOST) {
                known.remove(known.keySet().iterator().next());
            }
        });
        calls.entrySet().removeIf(one -> !reading.answers(one.getKey())
                || gone(one.getKey().from(), one.getValue(), now, reading, apps));
        away.entrySet().removeIf(one -> gone(one.getKey().from(), one.getValue().values().stream()
                .max(Comparator.naturalOrder()).orElse(Instant.MIN), now, reading, apps));
        reading.units().forEach((unit, programs) -> units.computeIfAbsent(unit, any -> new LinkedHashSet<>())
                .addAll(programs));
        Talks told = told(reading);
        ears = new Ears(reading, told);
        return told;
    }

    /** What the last reading says of who is who, null before the first. */
    Ears ears() {
        return ears;
    }

    /** Whether a program that calls is not there any more, as far as anybody can tell. */
    private static boolean gone(Program from, Instant seen, Instant now, Reading reading, List<PmApp> apps) {
        if (!seen.isBefore(now)) {
            return false;
        }
        return switch (from.kind()) {
            case PM2 -> apps.stream().noneMatch(app -> app.name().equals(from.name()) && app.isOnline());
            case DOCKER -> !reading.runs(from.name());
            case SYSTEM, UNKNOWN -> reading.endpoints.stream().map(reading.programs::of).noneMatch(from::equals)
                    && seen.isBefore(now.minus(PASSING));
        };
    }

    private Talks told(Reading reading) {
        Naming naming = reading.naming;
        List<Talks.Visit> visits = new ArrayList<>();
        reading.visits.forEach((came, count) -> visits.add(new Talks.Visit(came.address(),
                naming.place(came.address()), naming.kindOf(came.address()), came.to(), came.port(), count)));
        visits.sort(Comparator.comparing(Talks.Visit::far).reversed().thenComparingInt(Talks.Visit::port)
                .thenComparing(Comparator.comparingInt(Talks.Visit::count).reversed())
                .thenComparing(Talks.Visit::address));
        List<Talks.Call> told = new ArrayList<>();
        calls.keySet().forEach(line -> told.add(new Talks.Call(line.from(), line.to(), line.port(), line.within(),
                reading.calls.getOrDefault(line, 0))));
        told.sort(Comparator.comparing((Talks.Call call) -> call.from().name())
                .thenComparing(call -> call.to().name()).thenComparingInt(Talks.Call::port));
        List<Talks.Away> out = new ArrayList<>();
        away.forEach((way, addresses) -> {
            Map<String, Integer> open = reading.away.getOrDefault(way, Map.of());
            out.add(new Talks.Away(way.from(), way.port(), way.where(), addresses.keySet().stream()
                    .map(address -> new Talks.Spot(address, naming.place(address), open.getOrDefault(address, 0)))
                    .sorted(Comparator.comparingInt(Talks.Spot::count).reversed()
                            .thenComparing(Talks.Spot::address)).toList()));
        });
        out.sort(Comparator.comparing((Talks.Away one) -> one.from().name()).thenComparingInt(Talks.Away::port));
        // A worker that called something a minute ago is remembered with its service; one that is gone is not.
        Set<Program> there = Stream.of(told.stream().map(Talks.Call::from), out.stream().map(Talks.Away::from),
                reading.endpoints.stream().map(reading.programs::of)).flatMap(one -> one).collect(Collectors.toSet());
        Map<String, Set<Program>> work = new HashMap<>();
        units.forEach((unit, programs) -> {
            Set<Program> still = programs.stream().filter(there::contains).collect(Collectors.toCollection(
                    LinkedHashSet::new));
            if (!still.isEmpty()) {
                work.put(unit, still);
            }
        });
        return new Talks(visits, told, out, work);
    }
}
