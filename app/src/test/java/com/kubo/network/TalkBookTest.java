package com.kubo.network;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Connection;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Link;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Naming.Place;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Program;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Route;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.ServiceOwner.Kind;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Upstream;
import com.kubo.model.network.Vhost;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.network.TalkCommands.Box;
import com.kubo.network.TalkCommands.Line;
import com.kubo.network.TalkCommands.Read;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who talks to whom, put together from what the server and each container say of their own connections. */
class TalkBookTest {

    private static final Program NGINX = new Program(Kind.SYSTEM, "nginx", 0);
    private static final Program POSTGRES = new Program(Kind.SYSTEM, "postgres", 0);
    private static final Program API = new Program(Kind.PM2, "shop-api", 0);
    private static final Program REDIS = Program.container("shop-redis");
    private static final Program MONGO = Program.container("shop-mongo");
    private static final Program WORKER = Program.container("shop-worker");

    private static final Naming PLACES = Naming.of(new Identity(
            List.of(new Link("lo", "UNKNOWN", "", 65536, List.of(new Link.Address("127.0.0.1", 8, false))),
                    new Link("eth0", "UP", "", 1500, List.of(new Link.Address("203.0.113.10", 24, false))),
                    new Link("br-41317674355a", "UP", "", 1500, List.of(new Link.Address("172.19.0.1", 16, false)))),
            List.of(new Route("default", "203.0.113.1", "eth0", "", 100)), Resolvers.none(), "203.0.113.10"),
            List.of(new DockerNetwork("41317674355ab9", "shop_default", "bridge", "local", List.of())),
            Set.of("shop-redis", "shop-mongo", "shop-worker"), Map.of(
            "shop-redis", List.of(PortMapping.published("127.0.0.1", 6380, 6379, "tcp")),
            "shop-mongo", List.of(PortMapping.exposedOnly(27017, "tcp")),
            "shop-worker", List.of()));

    private static final PmApp APP = new PmApp("shop-api", 0, 2201, "online", 1, 1024, 0, 0);
    private static final Kin KIN = new Kin(Map.of(), List.of(APP));

    private static final List<Endpoint> LISTENING = List.of(
            port("0.0.0.0", 443, new ServiceOwner(Kind.SYSTEM, "nginx", "", "", 700)),
            port("127.0.0.1", 3000, new ServiceOwner(Kind.PM2, "shop-api", "", "shop-api", 2201)),
            port("127.0.0.1", 5432, new ServiceOwner(Kind.SYSTEM, "postgres", "", "", 800)),
            port("127.0.0.1", 6380, new ServiceOwner(Kind.DOCKER, "shop-redis", "", "r1", 1487)));

    private static final Box REDIS_BOX = new Box("shop-redis", List.of("172.19.0.2"), List.of());
    private static final Box MONGO_BOX = new Box("shop-mongo", List.of("172.19.0.3"), List.of());

    private static Endpoint port(String address, int port, ServiceOwner owner) {
        return new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, address, port, owner.label()),
                owner.pid()), owner, List.of(), Endpoint.Reach.ISOLATED);
    }

    private static Connection out(String from, String to, int port, String process, int pid) {
        return new Connection(Protocol.TCP, from, 50000 + pid % 1000, to, port, process, pid, false);
    }

    private static Connection in(String from, int port, String process, int pid) {
        return new Connection(Protocol.TCP, "203.0.113.10", port, from, 51234, process, pid, true);
    }

    private static Read read(List<Connection> connections, Box... boxes) {
        return new Read(connections, Map.of(), List.of(boxes));
    }

    private static Talks once(Read read) {
        return TalkBook.once(read, LISTENING, PLACES, KIN, List.of(), List.of());
    }

    @Test
    void aPoolOfConnectionsToOnePortIsOneCall() {
        List<Connection> pool = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            pool.add(out("172.19.0.1", "172.19.0.3", 27017, "node", 2201));
        }
        assertEquals(List.of(new Talks.Call(API, MONGO, 27017, true, 14)), once(read(pool, MONGO_BOX)).calls());
    }

    @Test
    void aPublishedPortOfAContainerIsOneCallAlthoughDockerStandsBetweenThem() {
        Talks talks = once(read(List.of(
                out("127.0.0.1", "127.0.0.1", 6380, "node", 2201),
                new Connection(Protocol.TCP, "127.0.0.1", 6380, "127.0.0.1", 50201, "docker-proxy", 1487, true),
                out("172.19.0.1", "172.19.0.2", 6379, "docker-proxy", 1487)), new Box("shop-redis",
                List.of("172.19.0.2"), List.of(new Line(true, 6379, "172.19.0.1", 1)))));
        assertEquals(List.of(new Talks.Call(API, REDIS, 6380, false, 1)), talks.calls(),
                "by the port the server publishes it on");
        assertEquals(List.of(), talks.visits());
    }

    @Test
    void aContainerCalledByItsOwnAddressIsStillThePortTheServerKnowsItBy() {
        assertEquals(List.of(new Talks.Call(API, REDIS, 6380, false, 1)), once(read(List.of(
                out("172.19.0.1", "172.19.0.2", 6379, "node", 2201)), REDIS_BOX)).calls());
    }

    @Test
    void withoutRootWhoCallsIsUnknownAndDockersOwnHalfIsNotCountedAsSomebody() {
        Talks talks = once(read(List.of(
                out("127.0.0.1", "127.0.0.1", 6380, "", -1),
                out("172.19.0.1", "172.19.0.2", 6379, "", -1)), REDIS_BOX));
        assertEquals(List.of(new Talks.Call(Program.UNKNOWN, REDIS, 6380, false, 1)), talks.calls());
    }

    /** Without the right to ask Docker, a container is an address: of a network the server itself carries. */
    @Test
    void aContainerDockerSaysNothingOfIsStillInsideTheServer() {
        Program unnamed = Program.container("172.19.0.7");
        Naming alone = Naming.of(new Identity(List.of(new Link("br-41317674355a", "UP", "", 1500,
                List.of(new Link.Address("172.19.0.1", 16, false)))), List.of(), Resolvers.none(), ""), List.of());
        Read read = read(List.of(out("172.19.0.1", "172.19.0.7", 6379, "node", 2201),
                out("192.168.1.10", "192.168.1.20", 5432, "node", 2201)));
        TalkBook book = new TalkBook();
        Instant now = Instant.parse("2026-12-23T12:00:00Z");
        for (Read one : List.of(read, read(List.of()))) {
            Talks talks = book.read(one, LISTENING, alone, KIN, List.of(APP), List.of(), List.of(), now);
            assertEquals(List.of(new Talks.Call(API, unnamed, 6379, true, one == read ? 1 : 0)), talks.calls(),
                    "still there when nobody talks to it for a moment");
            assertEquals(List.of(5432), talks.away().stream().map(Talks.Away::port).toList(),
                    "another machine of the house is outside");
            now = now.plusSeconds(5);
        }
        Talks routed = TalkBook.once(read(List.of()), LISTENING, alone, KIN, List.of(site(443,
                "172.19.0.7", 6379)), List.of());
        assertEquals(List.of(new Talks.Call(NGINX, unnamed, 6379, true, 0)), routed.calls());
        assertEquals(List.of(), routed.away());
    }

    /** Docker was read, and this address is none of its containers: it is there while somebody talks to it. */
    @Test
    void anAddressDockerDoesNotKnowIsForgottenAsSoonAsNobodyTalksToIt() {
        TalkBook book = new TalkBook();
        Instant now = Instant.parse("2026-12-23T12:00:00Z");
        Read read = read(List.of(out("172.19.0.1", "172.19.0.7", 9000, "node", 2201)), REDIS_BOX);
        assertEquals(List.of(new Talks.Call(API, Program.container("172.19.0.7"), 9000, true, 1)), book.read(read,
                LISTENING, PLACES, KIN, List.of(APP), List.of(), List.of(), now).calls());
        assertEquals(List.of(), book.read(read(List.of(), REDIS_BOX), LISTENING, PLACES, KIN, List.of(APP), List.of(),
                List.of(), now.plusSeconds(5)).calls());
    }

    @Test
    void whoComesFromOutsideIsCountedByAddressWithThePortItCameBy() {
        Talks talks = once(read(List.of(in("192.168.1.9", 443, "nginx", 700), in("192.0.2.17", 443, "nginx", 700),
                in("192.0.2.17", 443, "nginx", 701), in("192.0.2.40", 443, "nginx", 700))));
        assertEquals(List.of("192.0.2.17", "192.0.2.40", "192.168.1.9"),
                talks.visits().stream().map(Talks.Visit::address).toList(), "off the internet first, the busiest first");
        assertEquals(new Talks.Visit("192.0.2.17", "", Place.INTERNET, NGINX, 443, 2), talks.visits().get(0));
        assertFalse(talks.visits().get(2).far());
        assertEquals("private network", talks.visits().get(2).place());
    }

    @Test
    void whoComesStraightToAContainerIsOnThePortTheServerPublishes() {
        // Docker hands it over without its proxy: only the container has it in its list.
        Talks talks = once(read(List.of(), new Box("shop-redis", List.of("172.19.0.2"),
                List.of(new Line(true, 6379, "192.0.2.17", 3)))));
        assertEquals(List.of(new Talks.Visit("192.0.2.17", "", Place.INTERNET, REDIS, 6380, 3)), talks.visits());
    }

    @Test
    void containersCallOneAnotherOnceThoughBothOfThemSayIt() {
        Talks talks = once(read(List.of(),
                new Box("shop-worker", List.of("172.19.0.4"), List.of(new Line(false, 27017, "172.19.0.3", 5))),
                new Box("shop-mongo", List.of("172.19.0.3"), List.of(new Line(true, 27017, "172.19.0.4", 5)))));
        assertEquals(List.of(new Talks.Call(WORKER, MONGO, 27017, true, 5)), talks.calls());
        assertEquals(List.of(), talks.visits());
    }

    /** Most calls are over in no time: the end that closed first remembers it for a minute, and the other does not. */
    @Test
    void aCallThatIsJustOverIsKnownFromEitherOfItsEnds() {
        for (Read read : List.of(
                read(List.of(), new Box("shop-worker", List.of("172.19.0.4"), List.of(new Line(false, 27017, "172.19.0.3", 0))),
                        MONGO_BOX),
                read(List.of(), new Box("shop-worker", List.of("172.19.0.4"), List.of()), new Box("shop-mongo",
                        List.of("172.19.0.3"), List.of(new Line(true, 27017, "172.19.0.4", 0)))))) {
            assertEquals(List.of(new Talks.Call(WORKER, MONGO, 27017, true, 0)), once(read).calls());
        }
        assertEquals(List.of(), once(read(List.of(), new Box("shop-redis", List.of("172.19.0.2"),
                List.of(new Line(true, 6379, "192.0.2.17", 0))))).visits(), "whoever left is not there");
    }

    /** A container that is taken off a network can leave those that called it with a line that stays open for a while. */
    @Test
    void anAddressGivenToAnotherSinceIsNotCalledForIt() {
        Line left = new Line(false, 6379, "172.19.0.3", 1);
        Box worker = new Box("shop-worker", List.of("172.19.0.4"), List.of(left));
        Connection its = out("172.19.0.1", "172.19.0.3", 6379, "node", 2201);
        assertEquals(List.of(), once(read(List.of(its), worker,
                new Box("shop-mongo", 7, List.of("172.19.0.3"), List.of(), Set.of(27017)))).calls(), "it does not listen there");
        assertEquals(2, once(read(List.of(its), worker, MONGO_BOX)).calls().size(), "what it listens on was not said");
        assertEquals(2, once(read(List.of(its), worker,
                new Box("shop-mongo", 7, List.of("172.19.0.3"), List.of(), Set.of(27017, 6379)))).calls().size());
    }

    @Test
    void aContainerThatCallsTheServerReachesTheServiceOnThatPort() {
        Talks talks = once(read(List.of(
                new Connection(Protocol.TCP, "172.19.0.1", 5432, "172.19.0.4", 44000, "postgres", 800, true)),
                new Box("shop-worker", List.of("172.19.0.4"), List.of(new Line(false, 5432, "172.19.0.1", 1)))));
        assertEquals(List.of(new Talks.Call(WORKER, POSTGRES, 5432, false, 1)), talks.calls());
        assertEquals(List.of(), talks.visits(), "it is not somebody from outside");
    }

    @Test
    void whatIsCalledOutsideIsGatheredByPortAndByKindOfPlace() {
        Talks talks = once(read(List.of(
                out("203.0.113.10", "192.0.2.80", 443, "node", 2201),
                out("203.0.113.10", "192.0.2.81", 443, "node", 2201),
                out("203.0.113.10", "192.0.2.81", 443, "node", 2201),
                out("203.0.113.10", "10.0.0.8", 443, "node", 2201)),
                new Box("shop-worker", List.of("172.19.0.4"), List.of(new Line(false, 443, "192.0.2.80", 2)))));
        assertEquals(List.of(), talks.calls());
        assertEquals(3, talks.away().size());
        Talks.Away internet = talks.away().stream().filter(one -> one.from().equals(API)
                && one.where() == Place.INTERNET).findFirst().orElseThrow();
        assertEquals(List.of(new Talks.Spot("192.0.2.81", "", 2), new Talks.Spot("192.0.2.80", "", 1)),
                internet.spots(), "the busiest first");
        assertEquals(3, internet.count());
        assertTrue(talks.away().stream().anyMatch(one -> one.from().equals(WORKER) && one.count() == 2));
    }

    @Test
    void namesTheTimeAndAddressesAreAskedByEverybodyAndSayNothing() {
        Talks talks = once(read(List.of(out("203.0.113.10", "192.0.2.53", 53, "node", 2201),
                new Connection(Protocol.UDP, "203.0.113.10", 123, "192.0.2.123", 123, "chronyd", 600, false)),
                new Box("shop-worker", List.of("172.19.0.4"), List.of(new Line(false, 53, "192.0.2.53", 1)))));
        assertEquals(Talks.NONE, talks);
    }

    @Test
    void aProgramThatCallsItselfIsNotACall() {
        assertEquals(List.of(), once(read(List.of(out("127.0.0.1", "127.0.0.1", 3000, "node", 2201)))).calls());
    }

    private static Vhost site(int door, String host, int port) {
        return new Vhost(List.of("shop.example.com"), List.of(80, door), true,
                List.of(new Vhost.ProxyTarget("http://" + host + ":" + port, host, port)), "", "");
    }

    @Test
    void whereNginxSendsItsVisitorsIsKnownWithoutAnybodyThere() {
        assertEquals(List.of(new Talks.Call(NGINX, API, 3000, false, 0)), TalkBook.once(read(List.of()), LISTENING,
                PLACES, KIN, List.of(site(443, "localhost", 3000)), List.of()).calls());
        assertEquals(List.of(new Talks.Call(NGINX, MONGO, 8081, true, 0)), TalkBook.once(read(List.of(), MONGO_BOX),
                LISTENING, PLACES, KIN, List.of(site(443, "172.19.0.3", 8081)), List.of()).calls());
        assertEquals(List.of(), TalkBook.once(read(List.of()), LISTENING, PLACES, KIN,
                List.of(site(443, "127.0.0.1", 9999)), List.of()).calls(), "nothing answers there");
        assertEquals(List.of(), TalkBook.once(read(List.of()), LISTENING, PLACES, KIN,
                List.of(site(8443, "127.0.0.1", 3000)), List.of()).calls(), "nothing listens for that site");
    }

    @Test
    void aSiteThatSendsToAnotherMachineCallsIt() {
        Talks talks = TalkBook.once(read(List.of()), LISTENING, PLACES, KIN, List.of(site(443, "10.0.0.8", 8080)),
                List.of());
        assertEquals(List.of(new Talks.Away(NGINX, 8080, Place.PRIVATE, List.of(new Talks.Spot("10.0.0.8",
                "private network", 0)))), talks.away());
        assertEquals(Talks.NONE, TalkBook.once(read(List.of()), LISTENING, PLACES, KIN,
                List.of(site(443, "backend.internal", 8080)), List.of()), "a name says nothing of where it is");
    }

    @Test
    void aSiteThatSendsToAPoolSendsToEachOfItsServersInUse() {
        List<Upstream> pools = List.of(new Upstream("backend", "", List.of(new Upstream.Member("127.0.0.1:3000", 1,
                false, false), new Upstream.Member("[::1]:3001", 1, false, true), new Upstream.Member("127.0.0.1:3002", 1,
                true, false), new Upstream.Member("unix:/run/shop.sock", 1, false, false))));
        Vhost site = new Vhost(List.of("shop.example.com"), List.of(443), true,
                List.of(new Vhost.ProxyTarget("http://backend", "backend", -1)), "", "");
        assertEquals(List.of("127.0.0.1:3000", "::1:3001"), TalkBook.routes(List.of(site), pools).stream()
                .map(route -> route.host() + ":" + route.port()).toList());
        assertTrue(TalkBook.serves(site, 3000, pools) && TalkBook.serves(site, 3001, pools));
        assertFalse(TalkBook.serves(site, 3002, pools), "it is out of service");
        assertFalse(TalkBook.serves(site, 3000, List.of()));
        assertFalse(TalkBook.serves(site(443, "10.0.0.8", 3000), 3000, List.of()), "that one is on another machine");
    }

    @Test
    void aProxyInAContainerCallsTheContainerItLeadsToByTheOnlyPortItHas() {
        Way way = new Way("shop.example.com", "traefik", "shop-worker", "shop-mongo", "shop-mongo", 0, true, 0);
        assertEquals(List.of(new Talks.Call(WORKER, MONGO, 27017, true, 0)), TalkBook.once(read(List.of(), MONGO_BOX),
                LISTENING, PLACES, KIN, List.of(), List.of(way)).calls());
        Way own = new Way("api.example.com", "nginx", "", "", "127.0.0.1:3000", 3000, true, 0);
        assertEquals(List.of(new Talks.Call(NGINX, API, 3000, false, 0)), TalkBook.once(read(List.of()), LISTENING,
                PLACES, KIN, List.of(), List.of(own)).calls());
    }

    // What is remembered

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private static Talks at(TalkBook book, Instant when, List<PmApp> apps, List<Endpoint> listening, Read read) {
        return book.read(read, listening, PLACES, new Kin(Map.of(), apps), apps, List.of(), List.of(), when);
    }

    @Test
    void aCallSeenEarlierIsStillThereAsLongAsBothAre() {
        TalkBook book = new TalkBook();
        Read calling = read(List.of(out("172.19.0.1", "172.19.0.3", 27017, "node", 2201),
                out("203.0.113.10", "192.0.2.80", 443, "node", 2201)), MONGO_BOX);
        assertEquals(1, at(book, NOW, List.of(APP), LISTENING, calling).calls().get(0).count());

        Talks later = at(book, NOW.plusSeconds(3600), List.of(APP), LISTENING, read(List.of(), MONGO_BOX));
        assertEquals(List.of(new Talks.Call(API, MONGO, 27017, true, 0)), later.calls());
        assertEquals(0, later.away().get(0).count());
        assertEquals(Talks.NONE, later.now(), "nobody is connected now");

        PmApp stopped = new PmApp("shop-api", 0, 0, "stopped", 0, 0, 0, 0);
        assertEquals(Talks.NONE, at(book, NOW.plusSeconds(3605), List.of(stopped), LISTENING,
                read(List.of(), MONGO_BOX)), "it was stopped");
    }

    @Test
    void aProgramNobodyKeepsRunningIsForgottenAfterAWhile() {
        TalkBook book = new TalkBook();
        at(book, NOW, List.of(), LISTENING, read(List.of(out("127.0.0.1", "127.0.0.1", 5432, "pg_dump", 9001))));
        assertEquals(1, at(book, NOW.plusSeconds(60), List.of(), LISTENING, read(List.of())).calls().size());
        assertEquals(0, at(book, NOW.plusSeconds(200), List.of(), LISTENING, read(List.of())).calls().size());
    }

    @Test
    void aCallToWhatDoesNotAnswerAnyMoreIsForgottenAtOnce() {
        TalkBook book = new TalkBook();
        at(book, NOW, List.of(APP), LISTENING, read(List.of(out("127.0.0.1", "127.0.0.1", 5432, "node", 2201))));
        List<Endpoint> without = LISTENING.stream().filter(one -> one.port() != 5432).toList();
        assertEquals(List.of(), at(book, NOW.plusSeconds(3), List.of(APP), without, read(List.of())).calls());
    }

    @Test
    void askedToForgetItKnowsOnlyWhatIsThere() {
        TalkBook book = new TalkBook();
        at(book, NOW, List.of(APP), LISTENING, read(List.of(out("127.0.0.1", "127.0.0.1", 5432, "node", 2201))));
        book.forget();
        assertEquals(Talks.NONE, at(book, NOW.plusSeconds(3), List.of(APP), LISTENING, read(List.of())));
    }

    @Test
    void onlySoManyAddressesOfOneThingAreRemembered() {
        List<Connection> many = new ArrayList<>();
        for (int i = 0; i < 900; i++) {
            many.add(out("203.0.113.10", "198.51." + i / 250 + "." + i % 250, 443, "node", 2201));
        }
        assertTrue(once(read(many)).away().get(0).spots().size() <= 200);
    }

    /** What the containers of a compose project are called stays whole here: the picture shortens it. */
    @Test
    void aContainerIsKnownByItsWholeName() {
        DockerContainer one = new DockerContainer("id", "shop-mongo-1", "mongo:7", ContainerState.RUNNING, null, "",
                "shop", "mongo", List.of(), null);
        Naming called = PLACES.calling(List.of(one));
        assertEquals("mongo", called.called("shop-mongo-1"));
        assertEquals(Program.container("shop-mongo-1"), TalkBook.once(read(List.of(
                out("172.19.0.1", "172.19.0.9", 27017, "node", 2201)), new Box("shop-mongo-1", List.of("172.19.0.9"),
                List.of())), LISTENING, called, KIN, List.of(), List.of()).calls().get(0).to());
    }
}
