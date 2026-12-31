package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Endpoint.Reach;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Identity;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.network.ServerLines.Also;
import com.kubo.ui.network.ServerLines.Group;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Place;
import com.kubo.ui.network.ServerLines.Several;
import com.kubo.ui.network.ServerLines.Within;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the picture of a server has a line for, and which line each call goes from and to. */
class ServerLinesTest {

    private static final Program SSHD = service("sshd");
    private static final Program NGINX = service("nginx");
    private static final Program POSTGRES = service("postgres");
    private static final Program API = new Program(ServiceOwner.Kind.PM2, "shop-api", 0);
    private static final Program JOBS = new Program(ServiceOwner.Kind.PM2, "shop-jobs", 0);
    private static final Program MONGO = Program.container("shop-mongo");

    private static final Endpoint SSH = port(22, SSHD, Reach.OPEN);
    private static final Endpoint HTTPS = port(443, NGINX, Reach.OPEN);
    private static final Endpoint APP = port(3000, API, Reach.ISOLATED);
    private static final Endpoint BASE = port(5432, POSTGRES, Reach.ISOLATED);

    private static Program service(String name) {
        return new Program(ServiceOwner.Kind.SYSTEM, name, 0);
    }

    private static Endpoint port(Protocol protocol, int port, Program program, Reach reach) {
        ServiceOwner owner = new ServiceOwner(program.kind(), program.name(), "", program.name(), 700);
        return new Endpoint(new ListeningSocket(new ListeningPort(protocol, reach == Reach.ISOLATED ? "127.0.0.1"
                : "0.0.0.0", port, program.name()), 700), owner, List.of(), reach);
    }

    private static Endpoint port(int port, Program program, Reach reach) {
        return port(Protocol.TCP, port, program, reach);
    }

    private static Talks.Call call(Program from, Program to, int port, int count) {
        return new Talks.Call(from, to, port, false, count);
    }

    private static Talks.Visit visit(Program to, int port) {
        return new Talks.Visit("192.0.2.17", "", Naming.Place.INTERNET, to, port, 1);
    }

    private static Talks.Away away(Program from, int port, Naming.Place where, Object... addressesAndCounts) {
        List<Talks.Spot> spots = new ArrayList<>();
        for (int i = 0; i < addressesAndCounts.length; i += 2) {
            spots.add(new Talks.Spot((String) addressesAndCounts[i], "", (Integer) addressesAndCounts[i + 1]));
        }
        return new Talks.Away(from, port, where, spots);
    }

    private static NetworkMap map(Edge edge, Naming naming, Talks talks, Endpoint... endpoints) {
        return new NetworkMap(Firewall.absent(), List.of(), List.of(endpoints), List.of(), List.of(), List.of(),
                Identity.empty(), Map.of(), List.of(), List.of(), naming, edge).withTalks(talks);
    }

    private static ServerLines of(Talks talks, Endpoint... endpoints) {
        return ServerLines.of(map(Edge.OPEN, Naming.none(), talks, endpoints));
    }

    private static ServerLines now(Talks talks, Endpoint... endpoints) {
        return ServerLines.now(map(Edge.OPEN, Naming.none(), talks, endpoints));
    }

    private static Talks calls(Talks.Call... calls) {
        return new Talks(List.of(), List.of(calls), List.of());
    }

    /** The headings, and what is under each: a program with its port, or what else it is about. */
    private static List<String> told(ServerLines lines) {
        List<String> said = new ArrayList<>();
        for (Group group : lines.groups()) {
            said.add(group.kind().toString());
            for (Line line : group.lines()) {
                said.add(line.program() == null ? line.what().getClass().getSimpleName()
                        : line.program().name() + (line.port() > 0 ? ":" + line.port() : ""));
            }
        }
        return said;
    }

    /** Each call as "who:port > who:port ×count", what is outside by its port. */
    private static List<String> linked(ServerLines lines) {
        List<String> said = new ArrayList<>();
        for (Link link : lines.links()) {
            Line from = lines.at(link.from());
            String to = link.to() == null ? "out:" + lines.outs().get(link.out()).port()
                    : lines.at(link.to()).program().name() + ":" + lines.at(link.to()).port();
            said.add((from == null ? "heading" : from.program() == null ? from.what().getClass().getSimpleName()
                    : from.program().name()) + " > " + to + " x" + link.count());
        }
        return said;
    }

    @Test
    void whatPeopleReachIsOnTheLeftAndWhatTheServerAloneReachesOnTheRight() {
        ServerLines lines = of(new Talks(List.of(), List.of(call(NGINX, API, 3000, 2), call(API, POSTGRES, 5432, 4),
                new Talks.Call(API, MONGO, 27017, true, 1)), List.of()), SSH, HTTPS, APP, BASE);

        assertEquals(List.of("OPEN", "sshd:22", "nginx:443", "LOCAL", "shop-api:3000", "postgres:5432", "DOCKER",
                "shop-mongo:27017"), told(lines));
        assertEquals(List.of(false, true, true), lines.groups().stream().map(Group::right).toList());
        assertEquals(List.of("nginx > shop-api:3000 x2", "shop-api > postgres:5432 x4", "shop-api > shop-mongo:27017 x1"),
                linked(lines));
        assertTrue(lines.at(new Place(2, 0)).what() instanceof Within);
        assertNull(lines.at(new Place(0, -1)), "a heading is no line");
    }

    @Test
    void aPortOnlyItsNetworkReachesHasALineOnlyWhenSomebodyCallsIt() {
        assertEquals(List.of("OPEN", "sshd:22"), told(of(Talks.NONE, SSH)));
    }

    @Test
    void whatIsConnectedFollowsTheOrderItIsCalledIn() {
        // By their ports they would be the other way round, and their lines would cross.
        Talks talks = calls(call(SSHD, POSTGRES, 5432, 1), call(NGINX, API, 3000, 1));
        assertEquals(List.of("OPEN", "sshd:22", "nginx:443", "LOCAL", "postgres:5432", "shop-api:3000"),
                told(now(talks, SSH, HTTPS, APP, BASE)));
        assertEquals(List.of("OPEN", "sshd:22", "nginx:443", "LOCAL", "shop-api:3000", "postgres:5432"),
                told(of(talks, SSH, HTTPS, APP, BASE)), "the map keeps them by their ports");
    }

    @Test
    void whatListensOnNothingAndCallsHasALineOfItsOwn() {
        ServerLines lines = of(new Talks(List.of(), List.of(call(JOBS, POSTGRES, 5432, 1)), List.of(away(service("curl"),
                443, Naming.Place.INTERNET, "192.0.2.80", 9))), SSH, BASE);
        assertEquals(List.of("OPEN", "sshd:22", "CALLERS", "shop-jobs", "curl", "LOCAL", "postgres:5432"), told(lines),
                "who calls inside first, however much the other one calls");
        assertEquals(List.of("shop-jobs > postgres:5432 x1", "curl > out:443 x9"), linked(lines));
    }

    @Test
    void whenTooManyOnlyCallTheOthersStandTogether() {
        List<Talks.Call> calls = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            calls.add(call(service("job-" + (char) ('a' + i)), POSTGRES, 5432, 1));
        }
        ServerLines lines = of(new Talks(List.of(), calls, List.of()), BASE);
        List<Line> callers = lines.groups().get(0).lines();
        assertEquals(8, callers.size());
        assertEquals(5, ((Several) callers.get(7).what()).programs().size());
        assertEquals(8, lines.links().size());
        assertEquals(5, lines.links().stream().filter(link -> link.from().line() == 7).findFirst().orElseThrow()
                .count(), "their calls are counted together");
    }

    @Test
    void thePortsNobodyCallsStandBesideTheOneThatIsCalled() {
        Endpoint second = port(5433, POSTGRES, Reach.ISOLATED);
        Endpoint third = port(5434, POSTGRES, Reach.ISOLATED);
        Line one = of(calls(call(API, POSTGRES, 5433, 1)), BASE, second, third).groups().get(1).lines().get(0);
        assertEquals(5433, one.port());
        assertEquals(List.of(BASE, third), one.others());

        ServerLines two = of(calls(call(API, POSTGRES, 5433, 1), call(API, POSTGRES, 5432, 1)), BASE, second, third);
        assertEquals(List.of("CALLERS", "shop-api", "LOCAL", "postgres:5432", "postgres:5433"), told(two),
                "one line for each that is called");
        assertEquals(List.of(third), two.groups().get(1).lines().get(0).others());
    }

    /** What answers over TCP and over UDP on one number is one line, the first being what most people mean by it. */
    @Test
    void aNumberHeldOverBothProtocolsIsOneLine() {
        Program dns = service("systemd-resolve");
        Endpoint udp = port(Protocol.UDP, 53, dns, Reach.ISOLATED);
        Endpoint tcp = port(Protocol.TCP, 53, dns, Reach.ISOLATED);
        for (Endpoint[] listed : new Endpoint[][]{{udp, tcp}, {tcp, udp}}) {
            Line line = of(Talks.NONE, listed).groups().get(0).lines().get(0);
            assertEquals(tcp, line.endpoint());
            assertEquals(List.of(udp), line.others());
        }
    }

    @Test
    void aPortOfTheHouseWorthALookIsFirst() {
        assertEquals(List.of("LAN", "redis:6379", "sshd:22", "nginx:443"), told(of(Talks.NONE,
                port(22, SSHD, Reach.LAN), port(443, NGINX, Reach.LAN), port(6379, service("redis"), Reach.LAN))));
    }

    @Test
    void eachPortIsUnderWhatReachesIt() {
        ServerLines lines = of(Talks.NONE, port(6379, service("redis"), Reach.OPEN), HTTPS,
                port(9090, service("prometheus"), Reach.TRUSTED), port(8080, service("java"), Reach.SHIELDED),
                port(7000, service("x"), Reach.UNKNOWN), port(8000, service("y"), Reach.PRIVATE), BASE);
        assertEquals(List.of(Kind.EXPOSED, Kind.OPEN, Kind.TRUSTED, Kind.UNREAD, Kind.SHIELDED, Kind.PRIVATE, Kind.LOCAL),
                lines.groups().stream().map(Group::kind).toList());
    }

    @Test
    void thePortsOfOneProgramThatFollowEachOtherCallTogether() {
        Endpoint http = port(80, NGINX, Reach.OPEN);
        ServerLines lines = now(new Talks(List.of(visit(NGINX, 80), visit(NGINX, 443), visit(SSHD, 8443)),
                List.of(call(NGINX, API, 3000, 1)), List.of()), http, HTTPS, port(8443, SSHD, Reach.OPEN), APP);
        assertEquals(2, lines.joined(new Place(0, 0)));
        assertEquals(1, lines.joined(new Place(0, 1)), "it is the second of them");
        assertEquals(1, lines.joined(new Place(0, 2)), "that one calls nobody");
        assertEquals(new Place(0, 1), lines.at(NGINX, 443));
        assertNull(lines.at(NGINX, 8080));
    }

    /** A program people reach by two ports is one program: one line with both, wherever it stands on the server. */
    @Test
    void thePortsOfOneProgramUnderOneHeadingAreOneLine() {
        Endpoint http = port(80, NGINX, Reach.OPEN);
        ServerLines lines = of(Talks.NONE, HTTPS, SSH, http);
        assertEquals(List.of("OPEN", "sshd:22", "nginx:80"), told(lines));
        assertEquals(List.of(HTTPS), lines.groups().get(0).lines().get(1).others());
        assertEquals(List.of("OPEN", "sshd:22", "nginx:443", "SHIELDED", "nginx:80"), told(of(Talks.NONE, HTTPS, SSH,
                port(80, NGINX, Reach.SHIELDED))), "the firewall does not stand in front of both the same way");
    }

    @Test
    void aCallNeverGoesToThePortOfAnotherProtocol() {
        Program names = service("systemd-resolve");
        ServerLines lines = of(calls(call(API, names, 5355, 1)), port(Protocol.UDP, 5355, names, Reach.OPEN),
                port(Protocol.TCP, 5355, names, Reach.ISOLATED));
        assertEquals(1, lines.links().size());
        assertTrue(lines.groups().get(lines.links().get(0).to().group()).right());
    }

    // The ways in that are not ports

    private static final Edge.Tunnel TUNNEL = new Edge.Tunnel("cloudflare", List.of(
            new Edge.Passage("shop.example.com", "", 3000), new Edge.Passage("photos.example.com", "shop-mongo", 27017)),
            true, false);
    private static final Edge BEHIND = new Edge(true, "192.168.1.0/24", "192.168.1.1", Set.of(), List.of(),
            List.of(TUNNEL));

    @Test
    void aNameATunnelPublishesLeadsToThePortItIsFor() {
        Naming naming = Naming.of(Identity.empty(), List.of(), Set.of("shop-mongo"), Map.of("shop-mongo",
                List.of(PortMapping.exposedOnly(27017, "tcp"))));
        Program cloudflared = service("cloudflared");
        ServerLines lines = ServerLines.of(map(BEHIND, naming, new Talks(List.of(),
                List.of(call(cloudflared, API, 3000, 3)), List.of(away(cloudflared, 7844, Naming.Place.INTERNET,
                "192.0.2.80", 4))), APP));
        assertEquals(List.of("TUNNEL", "Passage", "Passage", "LOCAL", "shop-api:3000", "DOCKER", "shop-mongo:27017"),
                told(lines), "the program that makes the tunnel is the tunnel");
        assertEquals(Set.of("Passage > shop-api:3000 x3", "Passage > shop-mongo:27017 x0"), Set.copyOf(linked(lines)));
        assertEquals(List.of(), lines.outs(), "what it calls outside is how it works");
    }

    @Test
    void aTunnelNobodyIsAtTheOtherEndOfLeadsNowhere() {
        Edge cut = new Edge(true, "", "", Set.of(), List.of(), List.of(new Edge.Tunnel("cloudflare", TUNNEL.passages(),
                true, true)));
        assertEquals(List.of(), ServerLines.of(map(cut, Naming.none(), Talks.NONE, APP)).links());
    }

    @Test
    void aPrivateNetworkHasItsOwnLineAndWhatItPublishes() {
        Edge edge = new Edge(false, "", "", Set.of(), List.of(new Edge.Private(Edge.Maker.TAILSCALE, "tailscale0",
                "100.101.7.4", "shop", List.of(new Edge.Passage("shop.tail0.ts.net", "", 3000)))), List.of());
        ServerLines lines = ServerLines.of(map(edge, Naming.none(), Talks.NONE, SSH, APP));
        assertEquals(List.of("MEMBERS", "Private", "Passage", "OPEN", "sshd:22", "LOCAL", "shop-api:3000"), told(lines),
                "what goes round the firewall comes before what goes through it");
        assertEquals(List.of("Passage > shop-api:3000 x0"), linked(lines));
    }

    // The networks somebody set apart

    private static final Program WEB = Program.container("shop-web");
    private static final Program BOX = Program.container("shop-api");
    private static final Program DB = Program.container("shop-db");
    private static final Program WORKER = Program.container("shop-worker");
    private static final Endpoint FRONT = port(443, WEB, Reach.OPEN);

    private static DockerNetwork net(String name, boolean closed, String... on) {
        return new DockerNetwork("id-" + name, name, "bridge", "local", List.of(on), "10.201.0.0/24", "10.201.0.1", closed, Map.of());
    }

    private static ServerLines on(Talks talks, List<DockerNetwork> nets, Map<String, List<PortMapping>> ports, Endpoint... endpoints) {
        return ServerLines.of(map(Edge.OPEN, Naming.of(Identity.empty(), nets, null, ports), talks, endpoints));
    }

    private static List<PortMapping> has(int port) {
        return List.of(PortMapping.exposedOnly(port, "tcp"));
    }

    private static Talks.Call within(Program from, Program to, int port) {
        return new Talks.Call(from, to, port, true, 1);
    }

    /** Who is only named there, by its name. */
    private static List<String> named(ServerLines lines) {
        return lines.groups().stream().flatMap(group -> group.lines().stream()).filter(line -> line.what() instanceof Also)
                .flatMap(line -> ((Also) line.what()).programs().stream()).map(Program::name).toList();
    }

    @Test
    void aNetworkHasWhoIsOnItUnderItAndItsCallsStayThere() {
        ServerLines lines = on(calls(within(WEB, BOX, 3000), within(BOX, DB, 5432), within(WORKER, DB, 5432)),
                List.of(net("back", true, "shop-api", "shop-db", "shop-worker"), net("front", false, "shop-web", "shop-api")),
                Map.of("shop-web", List.of(PortMapping.published("0.0.0.0", 443, 443, "tcp")), "shop-api", has(3000), "shop-db",
                        has(5432)), FRONT);
        assertEquals(List.of("OPEN", "shop-web:443", "NETWORK", "shop-api:3000", "shop-web", "NETWORK", "shop-api",
                "shop-db:5432", "shop-worker"), told(lines), "the open one first, and each port under the network it is called by");
        assertEquals(List.of("shop-web", "shop-api"), named(lines));
        assertEquals(Set.of("shop-web > shop-api:3000 x1", "shop-api > shop-db:5432 x1", "shop-worker > shop-db:5432 x1"),
                Set.copyOf(linked(lines)));
        for (Link link : lines.links()) {
            assertTrue(link.from().group() == link.to().group() || lines.at(link.from()).endpoint() != null,
                    "from the network it goes by, or from a port of the server");
        }
        assertEquals("front", ((DockerNetwork) lines.groups().get(1).of()).name());
        assertNull(lines.groups().get(1).way(), "nobody comes in from outside by it");
        assertEquals(3000, lines.real(lines.at(new Place(2, 0))).port(), "it leads to where it is drawn");
    }

    @Test
    void whoIsOnNoNetworkOfTheirOwnStaysWithTheOthers() {
        ServerLines lines = on(calls(within(API, DB, 5432), within(API, MONGO, 27017)), List.of(net("shop_default", false,
                "shop-db", "shop-worker"), net("blog_default", true, "shop-mongo")), Map.of("shop-db", has(5432), "shop-mongo",
                has(27017)), APP);
        assertEquals(List.of("LOCAL", "shop-api:3000", "NETWORK", "shop-mongo:27017", "DOCKER", "shop-db:5432"), told(lines),
                "Compose makes one for each stack: only a closed one says something");
    }

    @Test
    void whoTalksToNobodyIsNamedWithItsPort() {
        ServerLines lines = on(Talks.NONE, List.of(net("back", true, "shop-db", "shop-worker", "shop-web")), Map.of("shop-db",
                List.of(PortMapping.exposedOnly(33060, "tcp"), PortMapping.exposedOnly(53, "udp"), PortMapping.exposedOnly(3306,
                        "tcp")), "shop-worker", List.of(PortMapping.exposedOnly(53, "udp"))), FRONT);
        assertEquals(List.of("OPEN", "shop-web:443", "NETWORK", "shop-db:3306", "shop-worker", "shop-web"), told(lines));
        assertEquals(List.of("shop-web"), named(lines), "it is drawn by its port of the server");
    }

    @Test
    void aLongNetworkNamesTheFirstAndCountsTheOthers() {
        String[] many = java.util.stream.IntStream.range(10, 40).mapToObj(i -> "box-" + i).toArray(String[]::new);
        ServerLines lines = on(calls(within(Program.container("box-39"), Program.container("box-38"), 80)), List.of(net("big",
                false, many)), Map.of("box-38", has(80)), FRONT);
        List<Line> all = lines.groups().get(1).lines();
        assertEquals(12, all.size(), "the two that talk, nine others and the rest");
        assertEquals(19, ((Also) all.get(11).what()).programs().size());
        assertEquals(1, lines.links().size());
    }

    @Test
    void aNetworkNobodyRunsOnIsNotDrawn() {
        Naming naming = Naming.of(Identity.empty(), List.of(net("back", true, "shop-db")), Set.of(), Map.of());
        assertEquals(List.of(), told(ServerLines.of(map(Edge.OPEN, naming, Talks.NONE))));
    }

    // What is called outside

    @Test
    void whatIsCalledOutsideIsOneLineForEachPortWhoeverCallsIt() {
        ServerLines lines = of(new Talks(List.of(), List.of(), List.of(
                away(API, 443, Naming.Place.INTERNET, "192.0.2.80", 1, "192.0.2.81", 2),
                away(JOBS, 443, Naming.Place.INTERNET, "192.0.2.80", 1),
                away(JOBS, 587, Naming.Place.INTERNET, "192.0.2.25", 5),
                away(API, 5432, Naming.Place.PRIVATE, "10.0.0.8", 1))), APP);
        assertEquals(List.of(443, 587, 5432), lines.outs().stream().map(ServerLines.Out::port).toList(),
                "what most of them call first, the internet before what is nearer");
        ServerLines.Out https = lines.outs().get(0);
        assertEquals(List.of(new Talks.Spot("192.0.2.80", "", 2), new Talks.Spot("192.0.2.81", "", 2)), https.spots());
        assertEquals(Set.of(API, JOBS), Set.copyOf(https.callers()));
        assertEquals(4, lines.links().size());
    }

    @Test
    void whenTooMuchIsCalledOutsideTheOthersStandTogether() {
        List<Talks.Away> all = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            all.add(away(API, 8001 + i, Naming.Place.INTERNET, "192.0.2." + i, 20 - i));
        }
        ServerLines lines = of(new Talks(List.of(), List.of(), all), APP);
        assertEquals(List.of(8001, 8002, 8003, 8004, 0), lines.outs().stream().map(ServerLines.Out::port).toList());
        assertEquals(5, lines.outs().get(4).ports());
        assertEquals(5, lines.links().size(), "one line to all of those");
        assertEquals(16 + 15 + 14 + 13 + 12, lines.links().stream().filter(link -> link.out() == 4).findFirst()
                .orElseThrow().count());
    }

    // Only who is connected

    @Test
    void nowOnlyWhoTakesPartHasALine() {
        ServerLines lines = now(new Talks(List.of(visit(NGINX, 443)), List.of(call(NGINX, API, 3000, 2),
                call(API, POSTGRES, 5432, 0)), List.of(away(API, 443, Naming.Place.INTERNET, "192.0.2.80", 0))),
                SSH, HTTPS, APP, BASE);
        assertEquals(List.of("OPEN", "nginx:443", "LOCAL", "shop-api:3000"), told(lines));
        assertEquals(List.of("nginx > shop-api:3000 x2"), linked(lines), "neither what was seen earlier");
        assertEquals(List.of(), lines.outs());
        assertEquals(List.of(), now(Talks.NONE, SSH, HTTPS).groups());
    }

    @Test
    void aPortSomebodyIsOnStandsInTheWallWhereverItIsBound() {
        ServerLines lines = now(new Talks(List.of(visit(POSTGRES, 5432)), List.of(), List.of()), BASE);
        assertFalse(lines.groups().get(0).right());
        assertEquals(new Place(0, 0), lines.at(POSTGRES, 5432));
    }

    @Test
    void whoCallsStandsWhereItsOwnPortIs() {
        Endpoint open = port(3080, JOBS, Reach.OPEN);
        ServerLines lines = now(calls(call(JOBS, POSTGRES, 5432, 1), call(API, POSTGRES, 5432, 1),
                call(service("pg_dump"), POSTGRES, 5432, 1)), open, APP, BASE);
        assertEquals(List.of("OPEN", "shop-jobs:3080", "CALLERS", "pg_dump", "LOCAL", "postgres:5432", "shop-api:3000"),
                told(lines), "in the wall, inside, or on a line without any");
        assertEquals(3, lines.links().size());
    }

    @Test
    void aContainerNobodySeesListenIsInsideAllTheSame() {
        ServerLines lines = now(new Talks(List.of(), List.of(new Talks.Call(API, MONGO, 27017, true, 7)), List.of()),
                APP);
        assertNotNull(lines.at(MONGO, 27017));
        assertEquals(List.of("shop-api > shop-mongo:27017 x7"), linked(lines));
    }

    @Test
    void everyCallOfAMapHasBothItsEnds() {
        Program[] who = {SSHD, NGINX, API, JOBS, POSTGRES, MONGO, service("curl")};
        Endpoint[] ports = {SSH, HTTPS, APP, BASE, port(3080, JOBS, Reach.LAN), port(80, NGINX, Reach.OPEN)};
        List<Talks.Call> all = new ArrayList<>();
        for (Program from : who) {
            for (Endpoint to : ports) {
                Program answers = new Program(to.owner().kind(), to.owner().label(), 0);
                if (!answers.equals(from)) {
                    all.add(call(from, answers, to.port(), 1));
                }
            }
            if (!from.equals(MONGO)) {
                all.add(new Talks.Call(from, MONGO, 27017, true, 1));
            }
        }
        Talks talks = new Talks(List.of(visit(NGINX, 80)), all, List.of());
        assertEquals(all.size(), of(talks, ports).links().size());
        assertEquals(all.size(), now(talks, ports).links().size());
    }
}
