package com.kubo.wiring;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.Link;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.ZoneOrders;
import com.kubo.wiring.Cabling.Ear;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Puts together what the server says of its ports, of its containers and of its networks: one drawing of who is where. */
public final class WiringBook {

    private final NetworkMap map;
    private final Yard yard;
    private final Cabling cabling;
    private final Map<String, String> byBox = new HashMap<>();
    private final Map<String, String> byProgram = new HashMap<>();

    private WiringBook(NetworkMap map, Yard yard, Cabling cabling) {
        this.map = map;
        this.yard = yard;
        this.cabling = cabling;
    }

    /**
     * @param from the address this computer comes from, empty when the server does not say
     * @param ssh  the port it came in by
     */
    public static Wiring of(NetworkMap map, Yard yard, Cabling cabling, String from, int ssh, Availability docker) {
        return new WiringBook(map, yard, cabling).read(from, ssh, docker);
    }

    private Wiring read(String from, int ssh, Availability docker) {
        List<Node> nodes = new ArrayList<>(containers());
        nodes.addAll(programs(nodes));
        Set<String> taken = new TreeSet<>(cabling.routes());
        Set<String> addresses = new LinkedHashSet<>();
        for (Link link : map.identity().links()) {
            boolean ours = cabling.nets().stream().anyMatch(net -> net.made().bridge().equals(link.name())) || link.name().equals("docker0")
                    || link.name().startsWith("veth");
            for (Link.Address address : link.addresses()) {
                if (!address.ipv6()) {
                    taken.add(Ranges.of(address.cidr()));
                }
                if (!ours && !link.loopback() && !address.ipv6() && address.exposure() == Exposure.INTERNAL) {
                    addresses.add(address.cidr());
                }
            }
        }
        Set<String> ports = new TreeSet<>();
        map.endpoints().forEach(one -> ports.add(one.port() + "/" + word(one.socket().protocol())));
        Site site = new Site(map.firewall(), from, ssh, List.copyOf(addresses), List.copyOf(taken), List.copyOf(ports), docker,
                !cabling.relay().isEmpty(), cabling.guarded());
        return new Wiring(cabling.nets(), nodes, calls(nodes), site);
    }

    private static String word(Protocol protocol) {
        return protocol == Protocol.UDP ? "udp" : "tcp";
    }

    // Containers

    private List<Node> containers() {
        Map<String, List<Box>> groups = new LinkedHashMap<>();
        for (Box box : yard.boxes()) {
            boolean service = !box.stack().isEmpty() && !box.container().service().isEmpty() && !box.facts().place().job();
            groups.computeIfAbsent(service ? box.stack() + "\n" + box.container().service() : box.id(), any -> new ArrayList<>()).add(box);
        }
        Map<String, Integer> names = new HashMap<>();
        groups.values().forEach(boxes -> names.merge(called(boxes.get(0)), 1, Integer::sum));
        List<Node> all = new ArrayList<>();
        Set<String> given = new LinkedHashSet<>();
        for (List<Box> boxes : groups.values()) {
            Box first = boxes.stream().filter(Box::runs).findFirst().orElse(boxes.get(0));
            String name = names.get(called(first)) == 1 ? called(first) : first.stack().isEmpty() ? first.name()
                    : first.stack() + "-" + called(first);
            while (!given.add(name)) {
                name += "'";
            }
            for (Box box : boxes) {
                byBox.put(box.name(), name);
            }
            all.add(node(name, first, boxes));
        }
        return all;
    }

    private static String called(Box box) {
        return box.stack().isEmpty() || box.facts().place().job() ? box.name() : box.container().service();
    }

    private Node node(String name, Box first, List<Box> boxes) {
        String mode = first.facts().rights().mode();
        String lender = mode.startsWith("container:") ? mode.substring(10) : "";
        List<Node.Body> bodies = new ArrayList<>();
        Set<String> nets = new LinkedHashSet<>();
        for (Box box : boxes) {
            List<Node.Seat> seats = seats(box);
            bodies.add(new Node.Body(box.id(), box.name(), box.facts().pid(), seats, cabling.homes().getOrDefault(box.id(), "")));
            seats.forEach(seat -> nets.add(seat.net()));
        }
        if (!lender.isEmpty()) {
            yard.boxes().stream().filter(box -> box.id().startsWith(lender) || box.name().equals(lender)).findFirst()
                    .ifPresent(box -> seats(box).forEach(seat -> nets.add(seat.net())));
        }
        boolean host = mode.equals("host");
        return new Node(name, host ? Node.Kind.PROGRAM : Node.Kind.CONTAINER, first.program(), first.stack(), called(first), bodies,
                host || mode.equals("none") || !lender.isEmpty() ? mode : "", List.copyOf(nets), host ? List.of() : doors(first), first.runs());
    }

    private List<Node.Seat> seats(Box box) {
        List<Node.Seat> told = cabling.seats().get(box.id());
        if (told == null) {
            told = box.facts().plugs().stream().map(plug -> new Node.Seat(plug.network(), plug.address(), plug.six(), false, List.of())).toList();
        }
        return told.stream().filter(seat -> cabling.nets().stream().anyMatch(net -> net.name().equals(seat.net()))).toList();
    }

    private List<Door> doors(Box box) {
        List<Ear> ears = cabling.ears().get(box.facts().pid());
        Map<String, Door> doors = new LinkedHashMap<>();
        for (PortMapping port : box.facts().ports()) {
            if (!port.isPublished()) {
                continue;
            }
            String ip = port.hostIp();
            Who who = ip.isEmpty() || ip.equals("0.0.0.0") || ip.equals("::") ? Who.WORLD : ip.startsWith("127.") || ip.equals("::1")
                    ? Who.SERVER : Who.AT;
            String key = port.containerPort() + "/" + port.protocol() + "/" + port.hostPort();
            Door old = doors.get(key);
            if (old == null || old.who() != Who.WORLD) {
                doors.put(key, new Door(port.containerPort(), port.protocol(), port.hostPort(), who, who == Who.AT ? List.of(ip) : List.of(),
                        List.of(), port.protocol().equals("tcp") ? ear(ears, port.containerPort()) : Door.Ear.ANY));
            }
        }
        List<Door> all = new ArrayList<>(doors.values());
        if (ears != null) {
            ears.stream().filter(ear -> !ear.within() && all.stream().noneMatch(door -> door.port() == ear.port()))
                    .sorted(java.util.Comparator.comparingInt(Ear::port)).forEach(ear -> all.add(Door.inside(ear.port(), "tcp")));
        }
        for (PortMapping port : box.facts().ports()) {
            boolean there = all.stream().anyMatch(door -> door.port() == port.containerPort() && door.protocol().equals(port.protocol()));
            Door.Ear its = port.protocol().equals("tcp") ? ear(ears, port.containerPort()) : Door.Ear.ANY;
            // What its image says it may answer on, and does not, is nothing to show.
            if (!there && its != Door.Ear.NOBODY) {
                all.add(new Door(port.containerPort(), port.protocol(), 0, Who.NETS, List.of(), List.of(), its));
            }
        }
        return all;
    }

    private static Door.Ear ear(List<Ear> ears, int port) {
        if (ears == null || ears.isEmpty()) {
            return Door.Ear.ANY;
        }
        return ears.stream().filter(one -> one.port() == port).findFirst().map(one -> one.within() ? Door.Ear.WITHIN : Door.Ear.ANY)
                .orElse(Door.Ear.NOBODY);
    }

    // Programs of the server

    private List<Node> programs(List<Node> containers) {
        Map<String, List<Endpoint>> groups = new LinkedHashMap<>();
        for (Endpoint one : map.endpoints()) {
            String address = one.socket().bindAddress();
            if (one.socket().processName().equals("docker-proxy") || address.startsWith("127.0.0.5") && one.port() == 53
                    || one.socket().processName().startsWith("systemd-resolve") || relay(one)
                    || one.socket().protocol() == Protocol.UDP && (one.reach() == Endpoint.Reach.ISOLATED || one.port() == 68 || one.port() == 546)) {
                continue;
            }
            if (one.owner().kind() == ServiceOwner.Kind.DOCKER) {
                String box = byBox.get(one.owner().label());
                Node node = containers.stream().filter(its -> its.name().equals(box) && its.mode().equals("host")).findFirst().orElse(null);
                if (node == null) {
                    continue;
                }
            }
            groups.computeIfAbsent(one.owner().kind() + "\n" + (one.owner().kind() == ServiceOwner.Kind.UNKNOWN ? one.port() + ""
                    : one.owner().label()), any -> new ArrayList<>()).add(one);
        }
        List<Node> all = new ArrayList<>();
        Set<String> given = new LinkedHashSet<>();
        containers.forEach(node -> given.add(node.name()));
        groups.forEach((key, endpoints) -> {
            ServiceOwner owner = endpoints.get(0).owner();
            List<Door> doors = doors(endpoints);
            if (owner.kind() == ServiceOwner.Kind.DOCKER) {
                String box = byBox.get(owner.label());
                containers.replaceAll(node -> node.name().equals(box) ? node.with(doors) : node);
                return;
            }
            String name = owner.kind() == ServiceOwner.Kind.UNKNOWN ? "" + endpoints.get(0).port() : owner.label();
            while (!given.add(name)) {
                name += "@server";
            }
            byProgram.put(owner.kind() + "\n" + owner.label(), name);
            all.add(new Node(name, Node.Kind.PROGRAM, owner.label(), "", name, List.of(), "", List.of(), doors, true));
        });
        return all;
    }

    /** What systemd holds for a relay Kubo made: it is the port of the program behind. */
    private boolean relay(Endpoint one) {
        return cabling.links().stream().anyMatch(link -> link.port() == one.port() && cabling.nets().stream()
                .anyMatch(net -> net.name().equals(link.net()) && net.gate().equals(one.socket().bindAddress())));
    }

    private List<Door> doors(List<Endpoint> endpoints) {
        Map<String, List<Endpoint>> ports = new LinkedHashMap<>();
        endpoints.forEach(one -> ports.computeIfAbsent(one.port() + "/" + word(one.socket().protocol()), any -> new ArrayList<>()).add(one));
        List<Door> doors = new ArrayList<>();
        ports.values().forEach(its -> doors.add(door(its)));
        doors.sort(java.util.Comparator.comparingInt(Door::port).thenComparing(Door::protocol));
        return doors;
    }

    private Door door(List<Endpoint> its) {
        int port = its.get(0).port();
        String protocol = word(its.get(0).socket().protocol());
        Endpoint wide = its.stream().filter(one -> one.socket().exposure() == Exposure.PUBLIC).findFirst().orElse(null);
        Set<String> nets = new LinkedHashSet<>();
        cabling.links().stream().filter(link -> link.port() == port).forEach(link -> nets.add(link.net()));
        if (wide == null) {
            List<String> at = its.stream().filter(one -> one.socket().exposure() == Exposure.INTERNAL).map(one -> one.socket().bindAddress())
                    .toList();
            if (at.isEmpty()) {
                return new Door(port, protocol, port, Who.SERVER, List.of(), List.copyOf(nets), Door.Ear.WITHIN);
            }
            // On the address the server has on one of these networks: it is for those that are on it.
            cabling.nets().stream().filter(net -> at.contains(net.gate())).forEach(net -> nets.add(net.name()));
            List<String> others = at.stream().filter(one -> cabling.nets().stream().noneMatch(net -> net.gate().equals(one))).toList();
            return others.isEmpty() ? new Door(port, protocol, port, Who.SERVER, List.of(), List.copyOf(nets), Door.Ear.WITHIN)
                    : new Door(port, protocol, port, Who.AT, others, List.copyOf(nets), Door.Ear.ANY);
        }
        Firewall wall = map.firewall();
        if (wall.unread()) {
            return new Door(port, protocol, port, Who.UNKNOWN, List.of(), List.copyOf(nets), Door.Ear.ANY);
        }
        if (!wall.isEnforcing()) {
            return new Door(port, protocol, port, Who.WORLD, List.of(), List.copyOf(nets), Door.Ear.ANY);
        }
        cabling.nets().stream().filter(net -> lets(wall, net, port, protocol)).forEach(net -> nets.add(net.name()));
        List<String> from = new ArrayList<>();
        Boolean world = null;
        for (FirewallRule rule : wall.rules()) {
            if (rule.v6() || !rule.covers(port) || !rule.speaks(protocol) || world != null) {
                continue;
            }
            if (rule.anybody()) {
                world = rule.action().letsThrough();
            } else if (rule.action().letsThrough() && (rule.anySource() ? !rule.place().links().stream().allMatch(this::ours)
                    : cabling.nets().stream().noneMatch(net -> net.range().equals(rule.source())))) {
                from.add(rule.whom());
            }
        }
        if (world == null) {
            world = wall.defaults().letsEverythingIn();
        }
        return new Door(port, protocol, port, world ? Who.WORLD : from.isEmpty() ? Who.SHUT : Who.SOME, world ? List.of()
                : from.stream().distinct().toList(), List.copyOf(nets), Door.Ear.ANY);
    }

    /** Whether the firewall lets those on a network in by itself: what is said of whoever comes is another matter. */
    private static boolean lets(Firewall wall, Net net, int port, String protocol) {
        String bridge = bridge(net);
        boolean zoned = wall.kind() == Firewall.Kind.FIREWALLD;
        String zone = zoned ? new ZoneOrders(wall).by(bridge) : "";
        for (FirewallRule rule : wall.rules()) {
            if (rule.v6() || !rule.covers(port) || !rule.speaks(protocol) || !rule.anySource() && !Ranges.holds(rule.source(), net.range())) {
                continue;
            }
            if (zoned ? rule.place().zone().equals(zone) : rule.place().links().isEmpty() || rule.place().links().contains(bridge)) {
                return rule.action().letsThrough() && (zoned || !rule.anybody());
            }
        }
        return false;
    }

    /** The interface of a network, empty for one that is not made yet. */
    static String bridge(Net net) {
        return net.usual() ? "docker0" : net.made() == null ? "" : net.made().bridge();
    }

    /** Whether an interface is that of a network of Docker. */
    private boolean ours(String link) {
        return link.startsWith("docker") || link.startsWith("br-") || cabling.nets().stream().anyMatch(net -> bridge(net).equals(link));
    }

    // Who calls whom

    private List<Call> calls(Collection<Node> nodes) {
        Map<String, Node> byName = new HashMap<>();
        nodes.forEach(node -> byName.put(node.name(), node));
        Map<String, Call> all = new LinkedHashMap<>();
        for (BoxTalks.Call call : yard.talks().calls()) {
            add(all, byBox.get(call.from()), byBox.get(call.to()), call.port(), call.open());
        }
        for (Talks.Call call : map.talks().calls()) {
            String from = name(call.from());
            String to = name(call.to());
            Node its = to == null ? null : byName.get(to);
            if (its == null || from == null || yard.boxes().stream().anyMatch(box -> box.name().equals(call.from().name()))
                    && its.container()) {
                // Between two containers it is Docker's own look that says it, with the port inside.
                continue;
            }
            int port = call.port();
            if (its.container() && !call.within()) {
                port = its.doors().stream().filter(door -> door.outside() == call.port()).map(Door::port).findFirst().orElse(port);
            }
            add(all, from, to, port, call.count());
        }
        // One that is known with its port says more than the file of the stack.
        return all.values().stream().filter(call -> call.port() > 0 || all.values().stream().noneMatch(one -> one.port() > 0
                && one.from().equals(call.from()) && one.to().equals(call.to()))).toList();
    }

    private String name(Program program) {
        return program.kind() == ServiceOwner.Kind.DOCKER ? byBox.get(program.name()) : byProgram.get(program.kind() + "\n" + program.name());
    }

    private static void add(Map<String, Call> all, String from, String to, int port, int open) {
        if (from != null && to != null && !from.equals(to)) {
            all.merge(from + "\n" + to + "\n" + port, new Call(from, to, port, open, false),
                    (one, two) -> new Call(from, to, port, Math.max(one.open(), two.open()), false));
        }
    }
}
