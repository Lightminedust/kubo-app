package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Endpoint.Reach;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Route;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Vhost;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.network.PortLines.From;
import com.kubo.ui.network.PortLines.Name;
import com.kubo.ui.network.PortLines.Row;
import com.kubo.ui.network.PortLines.Wall;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** What the picture of one port says: who comes to it, who calls it, what it calls. */
class PortLinesTest {

    private static final Program NGINX = service("nginx");
    private static final Program REDIS = service("redis-server");
    private static final Program SHOP = new Program(ServiceOwner.Kind.PM2, "shop", 0);
    private static final Program JOBS = new Program(ServiceOwner.Kind.PM2, "shop-jobs", 0);
    private static final Program MONGO = Program.container("shop-mongo");

    private static final Vhost SITE = new Vhost(List.of("shop.example.com"), List.of(443), true,
            List.of(new Vhost.ProxyTarget("http://127.0.0.1:3080", "127.0.0.1", 3080)), "", "");
    private static final Vhost PLAIN = new Vhost(List.of("shop.example.com", "www.example.com"), List.of(80), false,
            List.of(new Vhost.ProxyTarget("http://127.0.0.1:3080", "127.0.0.1", 3080)), "", "");

    private static final Endpoint HTTP = port(Protocol.TCP, "0.0.0.0", 80, NGINX, Reach.OPEN);
    private static final Endpoint HTTPS = port(Protocol.TCP, "0.0.0.0", 443, NGINX, Reach.OPEN);
    private static final Endpoint APP = port(Protocol.TCP, "0.0.0.0", 3080, SHOP, Reach.SHIELDED, PLAIN, SITE);
    private static final Endpoint CACHE = port(Protocol.TCP, "127.0.0.1", 6379, REDIS, Reach.ISOLATED);

    private static Program service(String name) {
        return new Program(ServiceOwner.Kind.SYSTEM, name, 0);
    }

    private static Endpoint port(Protocol protocol, String bind, int port, Program program, Reach reach, Vhost... sites) {
        ServiceOwner owner = new ServiceOwner(program.kind(), program.name(), "", program.name(), 700);
        return new Endpoint(new ListeningSocket(new ListeningPort(protocol, bind, port, program.name()), 700), owner,
                List.of(sites), reach);
    }

    private static NetworkMap map(Firewall firewall, Edge edge, Identity identity, List<Way> ways, Talks talks,
                                  Endpoint... endpoints) {
        return new NetworkMap(firewall, List.of(SITE, PLAIN), List.of(endpoints), List.of(), List.of(), List.of(), identity,
                Map.of(), List.of(), List.of(), Naming.of(identity, List.of()), edge, ways, talks);
    }

    private static NetworkMap map(Talks talks, Endpoint... endpoints) {
        return map(Firewall.of(Firewall.Kind.UFW, Firewall.State.ACTIVE), Edge.OPEN, Identity.empty(), List.of(), talks,
                endpoints);
    }

    private static PortLines of(Object what, NetworkMap map) {
        return PortLines.of(what, map, ServerLines.of(map));
    }

    private static Talks.Call call(Program from, Program to, int port, int count) {
        return new Talks.Call(from, to, port, false, count);
    }

    private static final Talks TALKS = new Talks(
            List.of(new Talks.Visit("192.0.2.17", "", Naming.Place.INTERNET, NGINX, 443, 2)),
            List.of(call(NGINX, SHOP, 3080, 0), call(JOBS, REDIS, 6379, 1), call(SHOP, REDIS, 6379, 4),
                    new Talks.Call(SHOP, MONGO, 27017, true, 3)),
            List.of(new Talks.Away(SHOP, 443, Naming.Place.INTERNET, List.of(new Talks.Spot("192.0.2.80", "", 2))),
                    new Talks.Away(SHOP, 5432, Naming.Place.PRIVATE, List.of(new Talks.Spot("10.0.0.8", "", 1)))));
    private static final NetworkMap MAP = map(TALKS, HTTP, HTTPS, APP, CACHE);

    /** Each as "443 nginx", or what else it is. */
    private static List<String> said(List<Row> rows) {
        return rows.stream().map(row -> (row.port() > 0 ? row.port() + " " : "") + (row.who().isEmpty()
                ? row.what().getClass().getSimpleName() : row.who().get(0).name())).toList();
    }

    @Test
    void aPortBehindAProxySaysWhoLeadsToItAndWhatItCalls() {
        PortLines lines = of(APP, MAP);
        assertEquals(From.INTERNET, lines.sky().from());
        assertEquals(Wall.SHUT, lines.wall());
        assertEquals(List.of("443 nginx"), said(lines.callers()), "the port its names come by, not the first of its ports");
        assertEquals(HTTPS, lines.callers().get(0).what());
        assertEquals(List.of(new Name("shop.example.com", "https://shop.example.com")), lines.callers().get(0).names(),
                "each name once, the secure one");
        assertEquals(List.of("27017 shop-mongo", "6379 redis-server"), said(lines.called()));
        assertEquals(List.of(3, 4), lines.called().stream().map(Row::count).toList());
        assertEquals(List.of("5432 Out", "443 Out"), said(lines.away()), "what is near before the internet");
    }

    @Test
    void theNamesOfAProxyAreThoseOfTheDoorThatIsLookedAt() {
        PortLines secure = of(HTTPS, MAP);
        assertEquals(Wall.THROUGH, secure.wall());
        assertEquals(List.of("192.0.2.17"), secure.visits().stream().map(Talks.Visit::address).toList());
        assertEquals(List.of(), secure.callers());
        assertEquals(List.of("https://shop.example.com"), secure.called().get(0).names().stream().map(Name::url).toList());
        assertEquals(List.of("80"), secure.others().stream().map(PortLines.Other::words).toList());
        PortLines plain = of(HTTP, MAP);
        assertEquals(List.of(), plain.visits(), "nobody is on that one");
        assertEquals(List.of("http://shop.example.com"), plain.called().get(0).names().stream().map(Name::url).toList());
    }

    @Test
    void whoeverCallsABaseIsThereAndTheFirewallIsNot() {
        PortLines lines = of(CACHE, MAP);
        assertEquals(From.NOBODY, lines.sky().from());
        assertEquals(Wall.ABSENT, lines.wall());
        assertEquals(List.of("3080 shop", "shop-jobs"), said(lines.callers()), "who has a port before who has none");
        assertEquals(List.of(), lines.called());
        assertFalse(lines.uncalled());
    }

    @Test
    void theNamesOfAnyOtherProxyAreFoundToo() {
        Program traefik = Program.container("traefik");
        Endpoint door = port(Protocol.TCP, "0.0.0.0", 443, traefik, Reach.OPEN);
        Way way = new Way("films.example.com", "traefik", "traefik", "shop-mongo", "", 27017, true, 0);
        NetworkMap map = map(Firewall.absent(), Edge.OPEN, Identity.empty(), List.of(way), new Talks(List.of(),
                List.of(new Talks.Call(traefik, MONGO, 27017, true, 0)), List.of()), door);
        PortLines lines = of(door, map);
        assertEquals(Wall.THROUGH, lines.wall(), "there is no firewall to go round");
        assertEquals(List.of("https://films.example.com"), lines.called().get(0).names().stream().map(Name::url).toList());
        PortLines inner = of(new ServerLines.Within(MONGO, 27017), map);
        assertEquals(List.of("443 traefik"), said(inner.callers()));
        assertEquals(List.of("films.example.com"), inner.callers().get(0).names().stream().map(Name::host).toList());
    }

    @Test
    void whatDockerPublishesGoesRoundAFirewallThatStands() {
        Endpoint port = port(Protocol.TCP, "0.0.0.0", 8080, Program.container("shop-web"), Reach.OPEN);
        assertEquals(Wall.AROUND, of(port, map(Talks.NONE, port)).wall());
        assertEquals(Wall.AROUND, of(port, map(Firewall.of(Firewall.Kind.UFW, Firewall.State.UNREADABLE), Edge.OPEN,
                Identity.empty(), List.of(), Talks.NONE, port)).wall(), "whatever its rules are");
        assertEquals(Wall.THROUGH, of(port, map(Firewall.of(Firewall.Kind.UFW, Firewall.State.INACTIVE), Edge.OPEN,
                Identity.empty(), List.of(), Talks.NONE, port)).wall());
    }

    // Where people come from

    private static final Edge.Private MEMBERS = new Edge.Private(Edge.Maker.TAILSCALE, "tailscale0", "100.101.7.4", "shop",
            List.of(new Edge.Passage("shop.tail0.example.net", "", 3080)));
    private static final Edge.Tunnel TUNNEL = new Edge.Tunnel("cloudflare", List.of(
            new Edge.Passage("shop.example.com", "", 3080), new Edge.Passage("admin.example.com", "", 3080)), true);
    private static final Edge HOME = new Edge(true, "192.168.1.0/24", "192.168.1.1", Set.of(), List.of(MEMBERS),
            List.of(TUNNEL));
    private static final Identity HOUSE = new Identity(List.of(link("eth0", "192.168.1.20"), link("docker0", "172.17.0.1"),
            link("eth1", "10.0.0.5")), List.of(new Route("default", "192.168.1.1", "eth0", "", 0)),
            Resolvers.none(), "");

    private static Link link(String name, String address) {
        return new Link(name, "UP", "", 1500, List.of(new Link.Address(address, 24, false)), "");
    }

    private static PortLines atHome(Endpoint port) {
        return of(port, map(Firewall.absent(), HOME, HOUSE, List.of(), Talks.NONE, port));
    }

    @Test
    void whereAPortIsBoundSaysWhoItIsFor() {
        assertEquals(new PortLines.Sky(From.HOUSE, HOME, "192.168.1.0/24", true), atHome(port(Protocol.TCP, "0.0.0.0", 32400,
                service("plex"), Reach.LAN)).sky());
        assertEquals(From.HOUSE, atHome(port(Protocol.TCP, "192.168.1.20", 139, service("smbd"), Reach.PRIVATE)).sky().from());
        assertEquals(MEMBERS, atHome(port(Protocol.TCP, "100.101.7.4", 8080, SHOP, Reach.PRIVATE)).sky().way());
        assertEquals(From.CONTAINERS, atHome(port(Protocol.TCP, "172.17.0.1", 53, SHOP, Reach.PRIVATE)).sky().from());
        assertEquals("eth1", atHome(port(Protocol.TCP, "10.0.0.5", 5432, SHOP, Reach.PRIVATE)).sky().name());
        assertTrue(atHome(port(Protocol.TCP, "0.0.0.0", 443, NGINX, Reach.OPEN)).sky().router(),
                "somebody came through the router: it is still there");
    }

    @Test
    void theNamesOfATunnelLeadToThePortAndCarryWhatItsProgramAsks() {
        Program cloudflared = service("cloudflared");
        NetworkMap map = map(Firewall.absent(), HOME, HOUSE, List.of(), new Talks(List.of(), List.of(call(cloudflared,
                SHOP, 3080, 2)), List.of()), APP);
        PortLines lines = of(APP, map);
        assertEquals(3, lines.callers().size(), "two names of the tunnel, one of the private network");
        assertEquals(Set.of(List.of(cloudflared)), Set.copyOf(lines.callers().stream().map(Row::who).toList()));

        PortLines tunnel = of(TUNNEL, map);
        assertEquals(From.INTERNET, tunnel.sky().from());
        assertEquals(Wall.ABSENT, tunnel.wall(), "there is none to go round");
        assertEquals(Wall.AROUND, of(TUNNEL, map(Firewall.of(Firewall.Kind.UFW, Firewall.State.ACTIVE), HOME, HOUSE,
                List.of(), Talks.NONE, APP)).wall());
        assertEquals(List.of("3080 shop"), said(tunnel.called()), "one line for the port, however many names lead there");
        assertEquals(List.of("shop.example.com", "admin.example.com"), tunnel.called().get(0).names().stream()
                .map(Name::host).toList());
        assertEquals(List.of("shop.example.com"), of(TUNNEL.passages().get(0), map).called().get(0).names().stream()
                .map(Name::host).toList());

        PortLines members = of(MEMBERS, map);
        assertEquals(From.MEMBERS, members.sky().from());
        assertEquals(List.of("3080 shop"), said(members.called()));
        assertEquals(From.MEMBERS, of(MEMBERS.serves().get(0), map).sky().from());
    }

    @Test
    void whatOnlyTheMembersReachAndWhatNobodySawBehindANameAreThereToo() {
        Endpoint own = port(Protocol.TCP, "100.101.7.4", 9100, service("exporter"), Reach.PRIVATE);
        NetworkMap map = map(Firewall.absent(), HOME, HOUSE, List.of(), Talks.NONE, own);
        List<Row> members = of(MEMBERS, map).called();
        assertEquals(List.of("9100 exporter", "3080 Passage"), said(members));
        assertEquals(List.of("shop.tail0.example.net"), members.get(1).names().stream().map(Name::host).toList());
        assertEquals(List.of("3080 Passage", "3080 Passage"), said(of(TUNNEL, map).called()), "nothing listens there");
    }

    // The way there

    private static PortLines.Path path(Object what, NetworkMap map) {
        ServerLines lines = ServerLines.of(map);
        return PortLines.of(what, map, lines).path(map, lines);
    }

    private static List<String> steps(PortLines.Path path) {
        return said(path.steps().stream().map(PortLines.Step::row).toList());
    }

    private static NetworkMap talking(Endpoint[] ports, Talks.Call... calls) {
        return map(new Talks(List.of(), List.of(calls), List.of()), ports);
    }

    @Test
    void aBaseIsFollowedBackToWhereItsVisitorsComeFrom() {
        PortLines.Path path = path(CACHE, talking(new Endpoint[]{HTTP, HTTPS, APP, CACHE}, call(NGINX, SHOP, 3080, 0),
                call(SHOP, REDIS, 6379, 4)));
        assertEquals(List.of("443 nginx", "3080 shop"), steps(path));
        assertEquals(HTTPS, path.first().what());
        assertEquals(From.INTERNET, path.sky().from());
        assertEquals(Wall.THROUGH, path.wall());
        assertEquals(List.of("shop.example.com"), path.steps().get(0).row().names().stream().map(Name::host).toList());
    }

    @Test
    void theWayStopsWhereItForksAndWhereItComesBack() {
        PortLines.Path fork = path(CACHE, MAP);
        assertEquals(List.of(), fork.steps(), "two of them call it");
        assertEquals(CACHE, fork.first().what());

        Program one = service("one");
        Program two = service("two");
        Endpoint first = port(Protocol.TCP, "127.0.0.1", 7001, one, Reach.ISOLATED);
        Endpoint second = port(Protocol.TCP, "127.0.0.1", 7002, two, Reach.ISOLATED);
        assertEquals(List.of("7002 two"), steps(path(first, talking(new Endpoint[]{first, second}, call(one, two, 7002, 1),
                call(two, one, 7001, 1)))), "each calls the other: once is enough");
    }

    @Test
    void nobodyComesByADoorTheFirewallShuts() {
        PortLines.Path behind = path(CACHE, talking(new Endpoint[]{APP, CACHE}, call(SHOP, REDIS, 6379, 4)));
        assertEquals(List.of("3080 shop"), steps(behind));
        assertEquals(From.NOBODY, behind.sky().from());
        assertEquals(Wall.ABSENT, behind.wall());
        PortLines.Path itself = path(APP, talking(new Endpoint[]{APP}));
        assertEquals(Wall.SHUT, itself.wall(), "of the port that is looked at, it is said");
        assertEquals(From.INTERNET, itself.sky().from());
        assertEquals(List.of(), path(APP, MAP).steps(), "and who calls it joins from beside");
    }

    @Test
    void whoCallsIsShownByThePortTheirOwnVisitorsUse() {
        Program api = service("api");
        Endpoint metrics = port(Protocol.TCP, "0.0.0.0", 9000, api, Reach.OPEN);
        Endpoint door = port(Protocol.TCP, "0.0.0.0", 9443, api, Reach.OPEN);
        Endpoint[] ports = {metrics, door, CACHE, HTTPS};
        assertEquals(List.of("9443 api"), said(of(CACHE, map(new Talks(List.of(new Talks.Visit("192.0.2.17", "",
                Naming.Place.INTERNET, api, 9443, 1)), List.of(call(api, REDIS, 6379, 1)), List.of()), ports)).callers()));
        assertEquals(List.of("9443 api"), said(of(CACHE, talking(ports, call(NGINX, api, 9443, 1), call(api, REDIS, 6379,
                1))).callers()));
        assertEquals(List.of("9000 api"), said(of(CACHE, talking(ports, call(api, REDIS, 6379, 1))).callers()),
                "nobody comes by any of them");
    }

    // The program itself

    @Test
    void theOtherPortsOfAProgramAreSaidInTheirOrder() {
        Program dns = service("systemd-resolve");
        Endpoint udp = port(Protocol.UDP, "0.0.0.0", 5355, dns, Reach.SHIELDED);
        List<Endpoint> all = new ArrayList<>(List.of(udp, port(Protocol.TCP, "0.0.0.0", 5355, dns, Reach.SHIELDED),
                port(Protocol.UDP, "127.0.0.53", 53, dns, Reach.ISOLATED), port(Protocol.TCP, "127.0.0.53", 53, dns,
                Reach.ISOLATED), port(Protocol.UDP, "127.0.0.53", 54, dns, Reach.ISOLATED)));
        PortLines lines = of(udp, map(Talks.NONE, all.toArray(Endpoint[]::new)));
        assertEquals(List.of("53", "54 udp", "5355 tcp"), lines.others().stream().map(PortLines.Other::words).toList());
        assertFalse(lines.uncalled(), "nobody can tell: UDP keeps no list of who talks");
        assertTrue(of(all.get(1), map(Talks.NONE, all.toArray(Endpoint[]::new))).uncalled());
    }

    @Test
    void whoeverCallsSomethingOutsideIsAboveIt() {
        ServerLines lines = ServerLines.of(MAP);
        ServerLines.Out out = lines.outs().stream().filter(one -> one.port() == 443).findFirst().orElseThrow();
        assertEquals(List.of("3080 shop"), said(PortLines.of(out, MAP, lines).callers()));
    }

    /** From one end or from the other, a call of the map is always told, and it is the same one. */
    @Test
    void everyCallIsInThePicturesOfBothItsEnds() {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            List<Endpoint> ports = new ArrayList<>();
            List<Program> programs = new ArrayList<>();
            for (int i = 0; i < 2 + random.nextInt(9); i++) {
                Program program = random.nextInt(4) == 0 ? Program.container("box-" + i) : service("program-" + i);
                programs.add(program);
                for (int j = random.nextInt(4); j > 0; j--) {
                    Reach reach = Reach.values()[random.nextInt(Reach.values().length)];
                    ports.add(port(random.nextInt(6) == 0 ? Protocol.UDP : Protocol.TCP, reach == Reach.ISOLATED
                            ? "127.0.0.1" : "0.0.0.0", 1000 + ports.size(), program, reach));
                }
            }
            List<Talks.Call> calls = new ArrayList<>();
            for (int i = random.nextInt(14); i > 0 && !ports.isEmpty(); i--) {
                Endpoint to = ports.get(random.nextInt(ports.size()));
                Program from = programs.get(random.nextInt(programs.size()));
                Program answers = new Program(to.owner().kind(), to.owner().label(), 0);
                if (to.socket().protocol() == Protocol.TCP && !from.equals(answers) && calls.stream().noneMatch(one ->
                        one.from().equals(from) && one.port() == to.port())) {
                    calls.add(call(from, answers, to.port(), random.nextInt(3)));
                }
            }
            NetworkMap map = map(new Talks(List.of(), calls, List.of()), ports.toArray(Endpoint[]::new));
            ServerLines lines = ServerLines.of(map);
            for (Talks.Call call : calls) {
                Endpoint to = ports.stream().filter(port -> port.port() == call.port()).findFirst().orElseThrow();
                Row caller = PortLines.of(to, map, lines).callers().stream().filter(row -> row.who().contains(call.from()))
                        .findFirst().orElseThrow();
                assertEquals(call.count(), caller.count(), "server " + seed);
                PortLines other = PortLines.of(caller.what(), map, lines);
                assertTrue(other.called().stream().anyMatch(row -> to.equals(row.what()) && row.count() == call.count()),
                        "server " + seed + ": " + call);
            }
            for (Endpoint port : ports) {
                long asked = calls.stream().filter(call -> call.port() == port.port()).count();
                assertEquals(asked, PortLines.of(port, map, lines).callers().size(), "server " + seed + ": " + port.port());
            }
        }
    }
}
