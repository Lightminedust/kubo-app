package com.kubo.model.network;

import com.kubo.model.docker.PortMapping;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.services.ServiceKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The machine as the network screen draws it: the way out to the internet, the Docker networks inside with the
 * containers plugged into each, and anything else with an address.
 *
 * <p>A list of interfaces says eth0, br-41317674355a, docker0, veth7896bfa, veth1dce5ad… and leaves the reader to
 * know that the veths are cables, that each one is a container, and which bridge it is plugged into. All of that
 * is in what was read: a veth names its bridge ({@link Link#master()}), and Docker names the network on a bridge
 * and the containers on it. So the cables are counted under their bridge rather than listed, and the names are
 * Docker's.
 *
 * <p>Nothing is guessed: a cable whose container Docker did not name stays a cable, and a veth that names no bridge
 * is counted on its own.
 *
 * @param way       the link the default route leaves by, null when the machine reported none
 * @param routed    true when a default route was read: the machine has a way out
 * @param gateway   where that route hands packets to, empty when it names no gateway
 * @param resolvers who answers the names this machine asks for
 * @param networks  the Docker bridges, the ones with containers first
 * @param others    every other link with a purpose of its own: a second card, a VPN
 * @param loose     veths that named no bridge, so cannot be put under one
 * @param reachedAt the address this session came in on
 * @param youFound  true when that address is one of the machine's own, so it is marked where it is
 * @param programs  the server's own programs that listen on its public addresses: its doors
 * @param ports     the ports of each running container, by name, the ones reaching furthest last
 * @param called    the short name of each container on those networks
 * @param uses      what each of them is for
 */
public record MachineSketch(Door way, boolean routed, String gateway, List<String> resolvers,
                            List<Network> networks, List<Door> others, int loose, String reachedAt,
                            boolean youFound, List<Program> programs, Map<String, List<Port>> ports,
                            Map<String, String> called, Map<String, ServiceKind> uses) {

    /** How far out of the server a port is let, nearest first. */
    public enum Out {
        /** Only exposed on its Docker network: nothing else reaches it. */
        NETWORK,
        /** On loopback or a private address: the server itself reaches it, the internet does not. */
        SERVER,
        /** On every address, but the firewall stops the internet at the wall. */
        WALLED,
        /** On every address, the firewall letting in only the addresses it names. */
        SOME,
        /** On every address, behind a firewall that was not read. */
        UNREAD,
        /** Out to the local network, behind a router. */
        LAN,
        /** Out to the internet. */
        WORLD
    }

    /**
     * One port as drawn beside what holds it.
     *
     * @param sensitive a port whose service is never meant to face the internet
     * @param endpoint  the listening socket behind it, null when the server did not show one
     */
    public record Port(int number, Out out, boolean sensitive, Endpoint endpoint) {

        /** True when it goes as far as the server's wall: through it, or stopped only by the firewall. */
        public boolean atTheWall() {
            return out.ordinal() >= Out.WALLED.ordinal();
        }
    }

    /**
     * A program of the server itself, listening on its public addresses.
     *
     * @param name what holds the ports, empty when the server would not say
     */
    public record Program(String name, List<Port> ports) {

        public Program {
            ports = List.copyOf(ports);
        }
    }

    /**
     * One address as drawn.
     *
     * @param open true for an address the internet can reach
     * @param you  true for the address this session came in on
     */
    public record Spot(String address, String cidr, boolean open, boolean you) {
    }

    /**
     * A way in and out that is not Docker's.
     *
     * @param rate null until two readings gave one
     */
    public record Door(String name, boolean up, String role, List<Spot> spots, Counter.Rate rate) {

        public Door {
            spots = List.copyOf(spots);
        }
    }

    /**
     * A Docker network: its bridge, and the containers plugged into it.
     *
     * @param name       what Docker calls it, or the bridge's own name when Docker was not read
     * @param subnet     the network it carries, such as 172.18.0.0/16, empty when the bridge has no IPv4 address
     * @param containers the running containers Docker names on it
     * @param unnamed    cables plugged into the bridge beyond the containers named
     * @param rate       null until two readings gave one
     */
    public record Network(String link, String name, boolean up, String subnet, List<String> containers,
                          int unnamed, Counter.Rate rate) {

        public Network {
            containers = List.copyOf(containers);
        }

        /** How many things are plugged in. */
        public int plugged() {
            return containers.size() + unnamed;
        }
    }

    public MachineSketch {
        resolvers = List.copyOf(resolvers);
        networks = List.copyOf(networks);
        others = List.copyOf(others);
        reachedAt = reachedAt == null ? "" : reachedAt;
        programs = programs == null ? List.of() : List.copyOf(programs);
        ports = ports == null ? Map.of() : Map.copyOf(ports);
        called = called == null ? Map.of() : Map.copyOf(called);
        uses = uses == null ? Map.of() : Map.copyOf(uses);
    }

    public static MachineSketch empty() {
        return new MachineSketch(null, false, "", List.of(), List.of(), List.of(), 0, "", false, List.of(),
                Map.of(), Map.of(), Map.of());
    }

    /** What to call a container here, where there is little room for a name. */
    public String called(String container) {
        return called.getOrDefault(container, container);
    }

    /** What a container is for; {@link ServiceKind#OTHER} when its image does not say. */
    public ServiceKind use(String container) {
        return uses.getOrDefault(container, ServiceKind.OTHER);
    }

    /** The ports a container has, the ones reaching furthest last; empty when none were read. */
    public List<Port> portsOf(String container) {
        return ports.getOrDefault(container, List.of());
    }

    public static MachineSketch of(Identity identity, Naming naming, Map<String, Counter.Rate> rates) {
        return of(identity, naming, rates, List.of());
    }

    /**
     * @param endpoints every listening socket, with who holds it and how far it reaches
     */
    public static MachineSketch of(Identity identity, Naming naming, Map<String, Counter.Rate> rates,
                                   List<Endpoint> endpoints) {
        Map<String, Counter.Rate> known = rates == null ? Map.of() : rates;
        Naming names = naming == null ? Naming.none() : naming;
        String reached = identity.reachedAt();

        List<Link> real = identity.realLinks();
        String mainName = identity.defaultRoute().map(Route::device).orElse("");
        Link main = real.stream().filter(link -> link.name().equals(mainName)).findFirst()
                .orElseGet(() -> real.stream().filter(link -> !names.virtual(link) && !link.reachable().isEmpty())
                        .findFirst().orElse(null));

        // The cables, counted under the bridge they say they are plugged into.
        Map<String, Integer> cables = new LinkedHashMap<>();
        int loose = 0;
        for (Link link : real) {
            if (!link.name().startsWith("veth")) {
                continue;
            }
            if (!link.master().isEmpty() && names.bridge(link.master())) {
                cables.merge(link.master(), 1, Integer::sum);
            } else {
                loose++;
            }
        }

        List<Network> busy = new ArrayList<>();
        List<Network> idle = new ArrayList<>();
        List<Door> others = new ArrayList<>();
        boolean youFound = false;
        for (Link link : real) {
            if (names.bridge(link.name())) {
                List<String> named = names.containersOn(link.name());
                int plugged = cables.getOrDefault(link.name(), 0);
                // docker0 carries the network Docker calls "bridge", a word that says less than its own name.
                String called = link.name().equals("docker0") ? "" : names.networkName(link.name());
                Network network = new Network(link.name(), called.isEmpty() ? link.name() : called, link.up(),
                        subnet(link), named, Math.max(0, plugged - named.size()), known.get(link.name()));
                (network.plugged() > 0 ? busy : idle).add(network);
            } else if (!names.virtual(link) && link != main) {
                Door door = door(link, names, reached, known);
                youFound |= door.spots().stream().anyMatch(Spot::you);
                others.add(door);
            }
        }
        List<Network> networks = new ArrayList<>(busy);
        networks.addAll(idle);

        Door way = main == null ? null : door(main, names, reached, known);
        if (way != null) {
            youFound |= way.spots().stream().anyMatch(Spot::you);
        }
        String gateway = identity.defaultRoute().map(Route::gateway).orElse("");
        List<Endpoint> listening = endpoints == null ? List.of() : endpoints;
        Map<String, String> called = new LinkedHashMap<>();
        Map<String, ServiceKind> uses = new LinkedHashMap<>();
        networks.forEach(network -> network.containers().forEach(one -> {
            called.put(one, names.called(one));
            uses.put(one, names.use(one));
        }));
        return new MachineSketch(way, identity.defaultRoute().isPresent(), gateway, identity.resolvers().servers(),
                networks, others, loose, reached, youFound, programs(listening), containerPorts(names, listening),
                called, uses);
    }

    /**
     * The server's own programs on its public addresses, each with its ports: what its door lets the internet
     * knock on. Containers are left to their networks, and loopback to the programs that use it.
     */
    static List<Program> programs(List<Endpoint> endpoints) {
        Map<String, Map<Integer, Port>> byName = new LinkedHashMap<>();
        endpoints.stream().sorted(java.util.Comparator.comparingInt(Endpoint::port)).forEach(endpoint -> {
            if (endpoint.owner().kind() == ServiceOwner.Kind.DOCKER
                    || endpoint.socket().exposure() != ListeningPort.Exposure.PUBLIC) {
                return;
            }
            String name = endpoint.owner().kind() == ServiceOwner.Kind.UNKNOWN ? "" : endpoint.owner().label();
            Port port = new Port(endpoint.port(), outOf(endpoint.reach()), Risk.alarming(endpoint),
                    endpoint);
            byName.computeIfAbsent(name, key -> new java.util.TreeMap<>())
                    .merge(port.number(), port, MachineSketch::wider);
        });
        List<Program> programs = new ArrayList<>();
        byName.forEach((name, ports) -> programs.add(new Program(name, nearestFirst(ports.values()))));
        return programs;
    }

    /**
     * The ports of each container: Docker's list first, which also names the ones only its network reaches, then
     * any socket the server showed for a container Docker's list left out.
     */
    static Map<String, List<Port>> containerPorts(Naming names, List<Endpoint> endpoints) {
        Map<String, Map<Integer, Port>> byName = new LinkedHashMap<>();
        for (String container : names.withPorts()) {
            Map<Integer, Port> ports = byName.computeIfAbsent(container, key -> new java.util.TreeMap<>());
            for (PortMapping mapping : names.portsOf(container)) {
                Port port;
                if (mapping.isPublished()) {
                    Endpoint socket = endpoints.stream().filter(endpoint -> endpoint.port() == mapping.hostPort()
                            && endpoint.owner().kind() == ServiceOwner.Kind.DOCKER).findFirst().orElse(null);
                    // Docker puts its own rules before the firewall's: published everywhere is out in the world.
                    Out out = mapping.exposure() != ListeningPort.Exposure.PUBLIC ? Out.SERVER
                            : socket != null && socket.reach() == Endpoint.Reach.LAN ? Out.LAN : Out.WORLD;
                    port = new Port(mapping.hostPort(), out, Risk.isSensitive(mapping.hostPort())
                            || Risk.isSensitive(mapping.containerPort()), socket);
                } else {
                    port = new Port(mapping.containerPort(), Out.NETWORK, Risk.isSensitive(mapping.containerPort()),
                            null);
                }
                ports.merge(port.number(), port, MachineSketch::wider);
            }
        }
        for (Endpoint endpoint : endpoints) {
            String name = endpoint.owner().label();
            if (endpoint.owner().kind() != ServiceOwner.Kind.DOCKER || name.isBlank()
                    || names.withPorts().contains(name)) {
                continue;
            }
            Port port = new Port(endpoint.port(), outOf(endpoint.reach()), Risk.alarming(endpoint),
                    endpoint);
            byName.computeIfAbsent(name, key -> new java.util.TreeMap<>())
                    .merge(port.number(), port, MachineSketch::wider);
        }
        Map<String, List<Port>> ports = new LinkedHashMap<>();
        byName.forEach((name, held) -> ports.put(name, nearestFirst(held.values())));
        return ports;
    }

    private static Out outOf(Endpoint.Reach reach) {
        return switch (reach) {
            case ISOLATED, PRIVATE -> Out.SERVER;
            case SHIELDED -> Out.WALLED;
            case TRUSTED -> Out.SOME;
            case UNKNOWN -> Out.UNREAD;
            case LAN -> Out.LAN;
            case OPEN -> Out.WORLD;
        };
    }

    /** The same port twice, on IPv4 and IPv6: the wider reach is the one kept. */
    private static Port wider(Port kept, Port other) {
        Port widest = other.out().ordinal() > kept.out().ordinal() ? other : kept;
        Endpoint socket = widest.endpoint() != null ? widest.endpoint()
                : kept.endpoint() != null ? kept.endpoint() : other.endpoint();
        return new Port(widest.number(), widest.out(), kept.sensitive() || other.sensitive(), socket);
    }

    /** Ordered so the ones reaching furthest come last, nearest the server's wall. */
    private static List<Port> nearestFirst(java.util.Collection<Port> ports) {
        return ports.stream().sorted(java.util.Comparator.comparing(Port::out)
                .thenComparingInt(Port::number)).toList();
    }

    /** False before anything was read, so nothing is drawn as missing that was only not asked yet. */
    public boolean read() {
        return way != null || !networks.isEmpty() || !others.isEmpty();
    }

    private static Door door(Link link, Naming names, String reached, Map<String, Counter.Rate> rates) {
        List<Spot> spots = new ArrayList<>();
        for (Link.Address address : link.addresses()) {
            if (linkLocal(address)) {
                continue;
            }
            spots.add(new Spot(address.address(), address.cidr(),
                    address.exposure() == ListeningPort.Exposure.PUBLIC, address.address().equals(reached)));
        }
        return new Door(link.name(), link.up(), names.role(link), spots, rates.get(link.name()));
    }

    /**
     * fe80:: and 169.254.: an address every interface gives itself, that nothing outside the cable can reach.
     * Drawing it on every link is what made the old list unreadable.
     */
    static boolean linkLocal(Link.Address address) {
        String value = address.address().toLowerCase(java.util.Locale.ROOT);
        if (address.ipv6()) {
            return value.startsWith("fe8") || value.startsWith("fe9") || value.startsWith("fea")
                    || value.startsWith("feb");
        }
        return value.startsWith("169.254.");
    }

    /** The IPv4 network a bridge carries, from its own address and mask: 172.18.0.1/16 is 172.18.0.0/16. */
    static String subnet(Link link) {
        for (Link.Address address : link.addresses()) {
            if (address.ipv6()) {
                continue;
            }
            String[] parts = address.address().split("\\.");
            if (parts.length != 4) {
                continue;
            }
            long value = 0;
            try {
                for (String part : parts) {
                    value = (value << 8) | (Integer.parseInt(part) & 0xFF);
                }
            } catch (NumberFormatException notANumber) {
                continue;
            }
            int prefix = address.prefix();
            long mask = prefix == 0 ? 0 : (-1L << (32 - prefix)) & 0xFFFFFFFFL;
            long network = value & mask;
            return ((network >> 24) & 0xFF) + "." + ((network >> 16) & 0xFF) + "." + ((network >> 8) & 0xFF) + "."
                    + (network & 0xFF) + "/" + prefix;
        }
        return "";
    }
}
