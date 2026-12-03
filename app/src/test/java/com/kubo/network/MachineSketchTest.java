package com.kubo.network;

import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Counter;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.network.MachineSketch;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Route;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.network.ListeningSocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The machine as the network screen draws it: the veths counted under the bridge they name, the containers Docker
 * names on each, and nothing drawn that was not read.
 */
class MachineSketchTest {

    /** The plain and the JSON reading of the same server: eth0, docker0 empty, two networks, four veths. */
    private static final String ADDR_JSON = """
            [{"ifindex":1,"ifname":"lo","mtu":65536,"operstate":"UNKNOWN","address":"00:00:00:00:00:00",
              "addr_info":[{"family":"inet","local":"127.0.0.1","prefixlen":8}]},
             {"ifindex":2,"ifname":"eth0","mtu":1500,"operstate":"UP","address":"96:00:02:d1:4f:aa",
              "addr_info":[{"family":"inet","local":"203.0.113.10","prefixlen":24},
                           {"family":"inet6","local":"2001:db8:2307:3638::1","prefixlen":64},
                           {"family":"inet6","local":"fe80::250:56ff:fe61:1","prefixlen":64}]},
             {"ifindex":3,"ifname":"docker0","mtu":1500,"operstate":"DOWN","address":"02:42:1b:9c:11:02",
              "addr_info":[{"family":"inet","local":"172.17.0.1","prefixlen":16}]},
             {"ifindex":4,"ifname":"br-41317674355a","mtu":1500,"operstate":"UP","address":"02:42:aa:bb:cc:dd",
              "addr_info":[{"family":"inet","local":"172.18.0.1","prefixlen":16}]},
             {"ifindex":5,"ifname":"br-6c0ba91b6845","mtu":1500,"operstate":"UP","address":"02:42:aa:bb:cc:de",
              "addr_info":[{"family":"inet","local":"172.19.0.1","prefixlen":16}]},
             {"ifindex":6,"link_index":2,"ifname":"veth7896bfa","mtu":1500,"master":"br-6c0ba91b6845",
              "operstate":"UP","address":"9a:11:02:aa:bb:01","link_netnsid":0,
              "addr_info":[{"family":"inet6","local":"fe80::3024:51ff:fe9a:1","prefixlen":64}]},
             {"ifindex":7,"link_index":2,"ifname":"veth1dce5ad","mtu":1500,"master":"br-6c0ba91b6845",
              "operstate":"UP","address":"9a:11:02:aa:bb:02","link_netnsid":1,"addr_info":[]},
             {"ifindex":8,"link_index":2,"ifname":"veth81f266e","mtu":1500,"master":"br-6c0ba91b6845",
              "operstate":"UP","address":"9a:11:02:aa:bb:03","link_netnsid":2,"addr_info":[]},
             {"ifindex":9,"link_index":2,"ifname":"veth6a1351a","mtu":1500,"master":"br-41317674355a",
              "operstate":"UP","address":"9a:11:02:aa:bb:04","link_netnsid":3,"addr_info":[]}]
            """;

    private static final List<DockerNetwork> NETWORKS = List.of(
            new DockerNetwork("41317674355ab9", "app-frontend_default", "bridge", "local", List.of()),
            new DockerNetwork("6c0ba91b6845e1", "gemmie_default", "bridge", "local",
                    List.of("gemmie-redis", "mongodb_gemmie", "gemmie-old")),
            new DockerNetwork("9f00aa11bb22", "bridge", "bridge", "local", List.of()));

    private static Identity machine(List<Link> links) {
        return new Identity(links, List.of(new Route("default", "203.0.113.1", "eth0", "", 100)),
                new Resolvers(List.of("192.0.2.53", "192.0.2.54"), List.of(), Resolvers.RESOLVECTL),
                "203.0.113.10");
    }

    private static MachineSketch sketch(Set<String> running) {
        Identity identity = machine(LinkCommands.parseLinksJson(ADDR_JSON));
        return MachineSketch.of(identity, Naming.of(identity, NETWORKS, running),
                Map.of("eth0", new Counter.Rate(3_100, 2_900)));
    }

    @Test
    @DisplayName("a veth says which bridge it is plugged into, in both shapes of the reading")
    void readsTheBridgeOfEachCable() {
        Link json = LinkCommands.parseLinksJson(ADDR_JSON).stream()
                .filter(link -> link.name().equals("veth7896bfa")).findFirst().orElseThrow();
        assertEquals("br-6c0ba91b6845", json.master());

        List<Link> plain = LinkCommands.parseLinksText(String.join("\n",
                "2: eth0    inet 203.0.113.10/24 brd 203.0.113.255 scope global eth0",
                "6: veth7896bfa    inet6 fe80::3024:51ff:fe9a:1/64 scope link",
                "2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc fq state UP mode DEFAULT"
                        + " link/ether 96:00:02:d1:4f:aa brd ff:ff:ff:ff:ff:ff",
                "6: veth7896bfa@if5: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc noqueue"
                        + " master br-6c0ba91b6845 state UP mode DEFAULT link/ether 9a:11:02:aa:bb:01"));
        assertEquals(2, plain.size(), "veth7896bfa@if5 is the same link as veth7896bfa, not a second one");
        Link veth = plain.stream().filter(link -> link.name().equals("veth7896bfa")).findFirst().orElseThrow();
        assertEquals("br-6c0ba91b6845", veth.master());
        assertEquals("UP", veth.state());
        assertEquals("", plain.get(0).master());
    }

    @Test
    @DisplayName("the cables are counted under their bridge, named by Docker, running ones only")
    void containersHangOffTheirNetwork() {
        MachineSketch sketch = sketch(Set.of("gemmie-redis", "mongodb_gemmie"));

        MachineSketch.Network gemmie = sketch.networks().get(1);
        assertEquals("gemmie_default", gemmie.name());
        assertEquals(List.of("gemmie-redis", "mongodb_gemmie"), gemmie.containers(),
                "gemmie-old is stopped: it has no cable");
        assertEquals(1, gemmie.unnamed(), "three cables, two of them named");
        assertEquals(3, gemmie.plugged());
        assertEquals("172.19.0.0/16", gemmie.subnet());

        MachineSketch.Network front = sketch.networks().get(0);
        assertEquals("app-frontend_default", front.name());
        assertEquals(List.of(), front.containers());
        assertEquals(1, front.unnamed());
        assertEquals(0, sketch.loose());
    }

    @Test
    @DisplayName("networks in the kernel's order, empty bridges last, and docker0 keeps its own name")
    void idleNetworksLast() {
        List<String> order = sketch(null).networks().stream().map(MachineSketch.Network::name).toList();
        assertEquals(List.of("app-frontend_default", "gemmie_default", "docker0"), order);
        MachineSketch.Network docker0 = sketch(null).networks().get(2);
        assertFalse(docker0.up());
        assertEquals(0, docker0.plugged());
    }

    @Test
    @DisplayName("without the running containers read, every name Docker gives is kept")
    void unknownRunningKeepsTheNames() {
        assertEquals(List.of("gemmie-redis", "mongodb_gemmie", "gemmie-old"),
                sketch(null).networks().get(1).containers());
        assertEquals(0, sketch(null).networks().get(1).unnamed());
    }

    @Test
    @DisplayName("the way out: its addresses without link-local, this session's own marked, the gateway and rate")
    void theWayOut() {
        MachineSketch sketch = sketch(null);
        MachineSketch.Door way = sketch.way();
        assertEquals("eth0", way.name());
        assertEquals(List.of("203.0.113.10/24", "2001:db8:2307:3638::1/64"),
                way.spots().stream().map(MachineSketch.Spot::cidr).toList(), "fe80:: is never drawn");
        assertTrue(way.spots().get(0).open());
        assertTrue(way.spots().get(0).you());
        assertFalse(way.spots().get(1).you());
        assertTrue(sketch.youFound());
        assertTrue(sketch.routed());
        assertEquals("203.0.113.1", sketch.gateway());
        assertEquals(3_100, way.rate().received());
        assertEquals(List.of("192.0.2.53", "192.0.2.54"), sketch.resolvers());
        assertTrue(sketch.others().isEmpty(), "Docker's links are not other ways out");
    }

    @Test
    @DisplayName("an address the session came in on that no interface holds is not marked on one")
    void reachedFromInFront() {
        Identity identity = new Identity(List.of(new Link("ens3", "UP", "", 1450,
                List.of(new Link.Address("10.0.0.5", 24, false)))),
                List.of(new Route("default", "10.0.0.1", "ens3", "", 100)), Resolvers.none(), "198.51.100.7");
        MachineSketch sketch = MachineSketch.of(identity, Naming.of(identity, List.of()), Map.of());
        assertFalse(sketch.youFound());
        assertEquals("198.51.100.7", sketch.reachedAt());
        assertFalse(sketch.way().spots().get(0).open());
        assertNull(sketch.way().rate(), "no rate before two readings");
    }

    @Test
    @DisplayName("a tunnel is another way, a veth naming no bridge is counted alone, no default route is said")
    void othersAndLooseCables() {
        Identity identity = new Identity(List.of(
                new Link("eth0", "UP", "", 1500, List.of(new Link.Address("203.0.113.10", 24, false))),
                new Link("wg0", "UNKNOWN", "", 1420, List.of(new Link.Address("10.8.0.1", 24, false))),
                new Link("veth0001", "UP", "", 1500, List.of())),
                List.of(), Resolvers.none(), "");
        MachineSketch sketch = MachineSketch.of(identity, Naming.of(identity, List.of()), Map.of());
        assertFalse(sketch.routed());
        assertEquals("eth0", sketch.way().name(), "with no route, the link with a public address is the way");
        assertEquals(List.of("wg0"), sketch.others().stream().map(MachineSketch.Door::name).toList());
        assertEquals(1, sketch.loose());
        assertTrue(sketch.read());
    }

    @Test
    @DisplayName("nothing read draws nothing, rather than a machine with no way out")
    void nothingRead() {
        MachineSketch sketch = MachineSketch.of(Identity.empty(), Naming.none(), Map.of());
        assertFalse(sketch.read());
        assertNull(sketch.way());
    }

    @Test
    @DisplayName("each container port says how far it goes: the world, the server, or its network")
    void containerPorts() {
        ServiceOwner mongo = new ServiceOwner(ServiceOwner.Kind.DOCKER, "mongodb_gemmie", "mongo:7", "d4e5f6", 0);
        ServiceOwner shop = new ServiceOwner(ServiceOwner.Kind.DOCKER, "shop-web", "nginx", "a1", 0);
        Endpoint local = endpoint("127.0.0.1", 27017, mongo, Endpoint.Reach.ISOLATED);
        Endpoint v4 = endpoint("0.0.0.0", 8080, shop, Endpoint.Reach.OPEN);
        Endpoint v6 = endpoint("[::]", 8080, shop, Endpoint.Reach.OPEN);
        Naming naming = Naming.of(Identity.empty(), List.of(), Set.of("mongodb_gemmie", "shop-web", "postgres"),
                Map.of("mongodb_gemmie", List.of(PortMapping.published("127.0.0.1", 27017, 27017, "tcp")),
                        "shop-web", List.of(PortMapping.published("0.0.0.0", 8080, 80, "tcp"),
                                PortMapping.published("::", 8080, 80, "tcp"), PortMapping.exposedOnly(9000, "tcp")),
                        "postgres", List.of(PortMapping.exposedOnly(5432, "tcp"))));

        MachineSketch sketch = MachineSketch.of(Identity.empty(), naming, Map.of(), List.of(local, v4, v6));

        MachineSketch.Port mongoPort = sketch.portsOf("mongodb_gemmie").get(0);
        assertEquals(MachineSketch.Out.SERVER, mongoPort.out(), "published on loopback stays on the server");
        assertTrue(mongoPort.sensitive());
        assertFalse(mongoPort.atTheWall());
        assertEquals(local, mongoPort.endpoint(), "a click on it picks its socket");

        List<MachineSketch.Port> shopPorts = sketch.portsOf("shop-web");
        assertEquals(List.of(9000, 8080), shopPorts.stream().map(MachineSketch.Port::number).toList(),
                "once each, the furthest last");
        assertEquals(MachineSketch.Out.NETWORK, shopPorts.get(0).out());
        assertEquals(MachineSketch.Out.WORLD, shopPorts.get(1).out(), "Docker publishes it past the firewall");
        assertTrue(shopPorts.get(1).atTheWall());

        assertEquals(MachineSketch.Out.NETWORK, sketch.portsOf("postgres").get(0).out());
    }

    @Test
    @DisplayName("the server's own programs on its public addresses are its doors, loopback and containers aside")
    void programs() {
        Endpoint ssh = endpoint("0.0.0.0", 22, ServiceOwner.system("sshd", 812), Endpoint.Reach.OPEN);
        Endpoint ssh6 = endpoint("[::]", 22, ServiceOwner.system("sshd", 812), Endpoint.Reach.OPEN);
        Endpoint web = endpoint("0.0.0.0", 443, ServiceOwner.system("nginx", 900), Endpoint.Reach.OPEN);
        Endpoint http = endpoint("0.0.0.0", 80, ServiceOwner.system("nginx", 900), Endpoint.Reach.OPEN);
        Endpoint walled = endpoint("0.0.0.0", 5432, ServiceOwner.system("postgres", 700), Endpoint.Reach.SHIELDED);
        Endpoint node = endpoint("127.0.0.1", 3000, ServiceOwner.system("node", 1), Endpoint.Reach.ISOLATED);
        Endpoint container = endpoint("0.0.0.0", 8080, new ServiceOwner(ServiceOwner.Kind.DOCKER, "shop", "", "", 0),
                Endpoint.Reach.OPEN);
        Endpoint unnamed = endpoint("0.0.0.0", 9999, ServiceOwner.unknown(), Endpoint.Reach.UNKNOWN);

        List<MachineSketch.Program> programs = MachineSketch.of(Identity.empty(), Naming.none(), Map.of(),
                List.of(ssh, ssh6, web, http, walled, node, container, unnamed)).programs();

        assertEquals(List.of("sshd", "nginx", "postgres", ""), programs.stream().map(MachineSketch.Program::name)
                .toList(), "by their lowest port, the unnamed one without a name");
        assertEquals(1, programs.get(0).ports().size(), "IPv4 and IPv6 are one door");
        assertEquals(List.of(80, 443), programs.get(1).ports().stream().map(MachineSketch.Port::number).toList());
        assertEquals(MachineSketch.Out.WALLED, programs.get(2).ports().get(0).out());
        assertTrue(programs.get(2).ports().get(0).atTheWall(), "the firewall is what stops it");
        assertEquals(MachineSketch.Out.UNREAD, programs.get(3).ports().get(0).out());
    }

    private static Endpoint endpoint(String bind, int port, ServiceOwner owner, Endpoint.Reach reach) {
        return new Endpoint(new ListeningSocket(new ListeningPort(ListeningPort.Protocol.TCP, bind, port, ""),
                ListeningSocket.UNKNOWN_PID), owner, List.of(), reach);
    }
}
