package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.Manager;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.services.Door;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.PortLines.Row;
import com.kubo.ui.network.PortLines.Sky;
import com.kubo.ui.network.ServerLines.Out;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The way to a program of the server and what it calls from there, in the words and the colours of the network screen:
 * what the screens of the applications and of the services draw.
 *
 * @param wall  the firewall people meet on their way
 * @param ways  the ways in, one for each place or program they come by and each port of the program
 * @param calls what the program calls, on the server first
 * @param ports the colour of each of its ports: how far it reaches
 * @param told  whether what it calls could be told: a program of supervisor is only known by its port
 */
public record AppRoad(Wall wall, List<In> ways, List<Stop> calls, Map<Integer, Color> ports, boolean told) {

    /** Where people come from: SERVER is a program that runs beside the application. */
    public enum From { INTERNET, HOUSE, MEMBERS, CONTAINERS, PRIVATE, SERVER }

    /** What the firewall does to them: NONE when it is not on their way. */
    public enum Gate { NONE, PASSES, SOME, SHUT, UNREAD }

    /** @param state what is to be said of it when it lets everything in or was not read; empty when it does its work */
    public record Wall(String name, String state, Color colour, boolean enforcing, boolean known) {
    }

    /**
     * A program or a place on the way, or at its end.
     *
     * @param name  empty for a program that the account may not name
     * @param port  the port it answers on, 0 for none
     * @param under what else is said of it
     * @param key   the application of PM2 or the service it is, as {@link #app} and {@link #service} write them, empty when
     *              it is neither
     * @param count how many connections are open with it now
     */
    public record Stop(String name, int port, String under, Color colour, String key, int count) {
    }

    private static final String SERVICE = "service:";

    /** The key of an application of PM2. */
    public static String app(String name) {
        return Manager.PM2.word() + ":" + name;
    }

    /** The key of a service. */
    public static String service(String unit) {
        return SERVICE + unit;
    }

    /** The service of this key, empty when it is one of something else. */
    public static String service(Stop stop) {
        return stop.key().startsWith(SERVICE) ? stop.key().substring(SERVICE.length()) : "";
    }

    /** A name people type, and where it opens: nowhere when it is not a whole one. */
    public record Site(String host, String url) {
    }

    /**
     * One way in.
     *
     * @param place what the place they come from is called, empty on the server itself
     * @param says  what the firewall does to them, in the words of its rule; empty when no rule is about them
     * @param by    what they go through, from the outside in: nothing when they come straight to the application
     * @param sites what they type to come that way
     * @param port  the port of the application it leads to
     * @param count how many connections are open that way now
     */
    public record In(From from, String place, Color colour, Gate gate, String says, List<Stop> by, List<Site> sites,
                     int port, int count) {

        public In {
            by = List.copyOf(by);
            sites = List.copyOf(sites);
        }

        /** The same for every way from one place. */
        public String origin() {
            return from + " " + place;
        }
    }

    public AppRoad {
        ways = List.copyOf(ways);
        calls = List.copyOf(calls);
        ports = Map.copyOf(ports);
    }

    /** Whether somebody outside of the server gets to it. */
    public boolean open() {
        return ways.stream().anyMatch(way -> way.from() != From.SERVER && way.gate() != Gate.SHUT);
    }

    /** Whether the application listened already when the network was read: an older reading says nothing of it. */
    public boolean knows(App app) {
        return app.ports().isEmpty() || app.ports().stream().anyMatch(port -> ports.containsKey(port.port()));
    }

    /** The colour of every port the server listens on, which says how far each reaches: the farthest it does. */
    public static Map<Integer, Color> colours(NetworkMap map) {
        Map<Integer, Color> colours = new LinkedHashMap<>();
        map.listening().stream().filter(port -> port.socket().protocol() == Protocol.TCP)
                .sorted(Comparator.comparing(Endpoint::reach).reversed())
                .forEach(port -> colours.putIfAbsent(port.port(), NetworkTree.colourOf(port)));
        return colours;
    }

    /** Who listens on this port: null when nobody does, empty when only root sees who. */
    public static String holder(NetworkMap map, int port) {
        return map.listening().stream().filter(one -> one.port() == port && one.socket().protocol() == Protocol.TCP).findFirst()
                .map(one -> one.owner().kind() == ServiceOwner.Kind.UNKNOWN ? "" : NetworkTree.name(new Program(
                        one.owner().kind(), one.owner().label(), 0), map.naming())).orElse(null);
    }

    /** The way to one application of a server that was read. */
    public static AppRoad of(NetworkMap map, App app) {
        Making making = new Making(map);
        List<Endpoint> doors = making.doors(app);
        Program program = app.manager() == Manager.PM2 ? new Program(ServiceOwner.Kind.PM2, app.name(), 0)
                : doors.isEmpty() ? Program.UNKNOWN : making.programs.of(doors.get(0));
        return making.road(doors, Set.of(program), program.known());
    }

    /**
     * The way to one of its services.
     *
     * @param units the service and the sockets that start it, as the server counts its connections
     * @param ports those it was seen to answer on
     */
    public static AppRoad of(NetworkMap map, Collection<String> units, List<Door> ports) {
        Making making = new Making(map);
        List<Endpoint> doors = map.listening().stream().filter(one -> ports.stream().anyMatch(port -> port.port() == one.port()
                && port.udp() == (one.socket().protocol() == Protocol.UDP))).sorted(Comparator.comparingInt(Endpoint::port)).toList();
        Set<Program> all = new LinkedHashSet<>();
        doors.forEach(door -> all.add(making.programs.of(door)));
        units.forEach(unit -> all.addAll(map.talks().units().getOrDefault(unit, Set.of())));
        Set<Program> known = all.stream().filter(Program::known).collect(Collectors.toCollection(LinkedHashSet::new));
        // One that has no connection and no port calls nothing: that is known where the server says whose each one is.
        boolean told = !known.isEmpty() || map.endpoints().stream().anyMatch(one -> !one.socket().unit().isEmpty());
        return making.road(doors, known, told);
    }

    private static final class Making {

        private final NetworkMap map;
        private final ServerLines lines;
        private final Programs programs;

        private Making(NetworkMap map) {
            this.map = map;
            this.lines = ServerLines.of(map);
            this.programs = new Programs(map.endpoints(), new Kin(Map.of(), List.of()));
        }

        /**
         * @param its the programs it is: what one of them asks another is nobody's business but its own
         */
        private AppRoad road(List<Endpoint> doors, Set<Program> its, boolean told) {
            List<In> ways = new ArrayList<>();
            Map<Integer, Color> ports = new LinkedHashMap<>();
            for (Endpoint door : doors) {
                PortLines way = PortLines.of(door, map, lines);
                ports.putIfAbsent(door.port(), NetworkTree.colourOf(door));
                for (Row caller : way.callers()) {
                    if (caller.who().isEmpty() || !its.containsAll(caller.who())) {
                        add(ways, in(caller, door.port()));
                    }
                }
                if (way.sky().from() != PortLines.From.NOBODY) {
                    add(ways, new In(from(way.sky()), PortMap.nameOf(way.sky(), true), PortMap.skyOf(way.sky()),
                            gate(way.wall()), says(way.wall(), door.port()), List.of(), List.of(), door.port(),
                            way.visits().stream().mapToInt(visit -> visit.count()).sum()));
                }
            }
            // What a person types comes first, then who comes straight to it, then the programs beside it; all the ways from
            // one place stay together, whose sign is drawn once in front of them.
            ways.sort(Comparator.comparingInt((In way) -> !way.sites().isEmpty() ? 0 : way.from() != From.SERVER ? 1 : 2));
            List<String> places = ways.stream().filter(way -> way.from() != From.SERVER).map(In::origin).distinct().toList();
            ways.sort(Comparator.comparingInt(way -> way.from() == From.SERVER ? places.size() : places.indexOf(way.origin())));
            // Several programs of one service can call the same thing.
            Set<Stop> calls = new LinkedHashSet<>();
            Set<Stop> away = new LinkedHashSet<>();
            for (Program program : its) {
                if (program.known()) {
                    PortLines way = PortLines.of(program, map, lines);
                    way.called().stream().filter(row -> row.who().isEmpty() || !its.containsAll(row.who()))
                            .forEach(row -> calls.add(stop(row)));
                    way.away().forEach(row -> away.add(stop(row)));
                }
            }
            calls.addAll(away);
            return new AppRoad(wall(), ways, List.copyOf(calls), ports, told);
        }

        /** A port that answers over TCP and over UDP has one way in from each place. */
        private static void add(List<In> ways, In way) {
            for (int i = 0; i < ways.size(); i++) {
                In same = ways.get(i);
                if (same.port() == way.port() && same.origin().equals(way.origin()) && same.gate() == way.gate()
                        && same.by().stream().map(Stop::name).toList().equals(way.by().stream().map(Stop::name).toList())
                        && same.sites().equals(way.sites())) {
                    ways.set(i, same.count() >= way.count() ? same : way);
                    return;
                }
            }
            ways.add(way);
        }

        /**
         * The ports the application answers on: those of its processes, which only root sees when they run as another
         * account, and those PM2's daemon holds for a cluster.
         */
        private List<Endpoint> doors(App app) {
            Set<Integer> numbers = new LinkedHashSet<>();
            app.ports().forEach(port -> numbers.add(port.port()));
            Set<Integer> its = app.processes().stream().map(AppProcess::pid).filter(pid -> pid > 0).collect(Collectors.toSet());
            return map.listening().stream().filter(port -> port.socket().protocol() == Protocol.TCP)
                    .filter(port -> numbers.contains(port.port()) || its.contains(port.socket().pid())
                            || app.manager() == Manager.PM2 && port.owner().kind() == ServiceOwner.Kind.PM2
                            && port.owner().label().equals(app.name()))
                    .sorted(Comparator.comparingInt(Endpoint::port)).toList();
        }

        private In in(Row caller, int port) {
            List<Site> sites = new ArrayList<>(caller.names().stream().map(name -> new Site(name.host(), name.url())).toList());
            boolean named = caller.what() instanceof Edge.Passage || caller.what() instanceof Edge.Tunnel
                    || caller.what() instanceof Edge.Private;
            if (sites.isEmpty() && !named) {
                return new In(From.SERVER, "", MapSigns.DIM, Gate.NONE, "", List.of(stop(caller)), List.of(), port,
                        caller.count());
            }
            if (caller.what() instanceof Edge.Passage passage) {
                sites.add(new Site(passage.host(), passage.url()));
            }
            PortLines its = PortLines.of(caller.what(), map, lines);
            PortLines.Path path = its.path(map, lines);
            Sky sky = path.sky().from() == PortLines.From.NOBODY ? its.sky() : path.sky();
            List<Stop> by = new ArrayList<>(path.steps().stream().map(step -> stop(step.row())).toList());
            by.add(stop(caller));
            return new In(from(sky), PortMap.nameOf(sky, path.first().port() > 0), PortMap.skyOf(sky), gate(path.wall()),
                    says(path.wall(), path.first().port()), by, sites, port, caller.count());
        }

        private Stop stop(Row row) {
            String under = row.what() instanceof Out out ? !ServerMap.many(out).isEmpty() ? ServerMap.many(out)
                    : out.where() == Naming.Place.INTERNET ? t("internet") : t("private network") : "";
            // A name of a tunnel is written with the names: here is who publishes it.
            String name = row.what() instanceof Edge.Passage passage ? publisher(passage) : unnamed(row) ? ""
                    : PortMap.nameOf(row, map);
            return new Stop(name, row.port(), under, PortMap.colourOf(row.what(), map), row.who().size() == 1
                    ? key(row.who().get(0)) : "", row.count());
        }

        /** What a program is known by on the screens that have one page for each: the service it runs in when it is in one. */
        private String key(Program program) {
            if (program.kind() == ServiceOwner.Kind.PM2) {
                return app(program.name());
            }
            List<String> units = program.kind() != ServiceOwner.Kind.SYSTEM ? List.of() : map.talks().units().entrySet().stream()
                    .filter(one -> one.getValue().contains(program)).map(Map.Entry::getKey).toList();
            return units.size() == 1 ? service(units.get(0)) : "";
        }

        /** A program of the server, and nobody said which. */
        private static boolean unnamed(Row row) {
            return !(row.what() instanceof Out || row.what() instanceof ServerLines.Several || row.what() instanceof Edge.Tunnel
                    || row.what() instanceof Edge.Private) && (row.who().isEmpty() || !row.who().get(0).known());
        }

        private String publisher(Edge.Passage passage) {
            return map.edge().privates().stream().filter(one -> one.serves().contains(passage)).map(NetworkTree::makerOf)
                    .findFirst().orElseGet(() -> map.edge().tunnels().stream().filter(one -> one.passages().contains(passage))
                    .map(one -> t("{0} tunnel", one.by())).findFirst().orElse(passage.host()));
        }

        private Wall wall() {
            Firewall firewall = map.firewall();
            return new Wall(ServerMap.calledAs(firewall), switch (firewall.state()) {
                case ACTIVE -> "";
                case INACTIVE -> Words.context("firewall", "off");
                case ABSENT -> t("none");
                case UNREADABLE -> t("needs root");
                case UNRECOGNISED, UNCHECKED -> Words.context("firewall", "not checked");
            }, NetworkTree.colourOfFirewall(firewall), firewall.isEnforcing(), firewall.isKnown());
        }

        /** What a rule does to this port. What is true of every port, as when it is off, is said once, of the firewall. */
        private String says(PortLines.Wall wall, int port) {
            return wall == PortLines.Wall.ABSENT || !map.firewall().isEnforcing() ? ""
                    : PortMap.says(map.firewall(), wall, port);
        }

        private static From from(Sky sky) {
            return switch (sky.from()) {
                case INTERNET -> From.INTERNET;
                case HOUSE -> From.HOUSE;
                case MEMBERS -> From.MEMBERS;
                case CONTAINERS -> From.CONTAINERS;
                case PRIVATE -> From.PRIVATE;
                case NOBODY -> From.SERVER;
            };
        }

        private static Gate gate(PortLines.Wall wall) {
            return switch (wall) {
                case ABSENT, AROUND -> Gate.NONE;
                case THROUGH -> Gate.PASSES;
                case SOME -> Gate.SOME;
                case SHUT -> Gate.SHUT;
                case UNREAD -> Gate.UNREAD;
            };
        }
    }
}
