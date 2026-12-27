package com.kubo.ui.network;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.Manager;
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
import com.kubo.model.network.Vhost;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.Gate;
import com.kubo.ui.network.AppRoad.In;
import com.kubo.ui.network.AppRoad.Stop;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The way to an application: who comes, through what, and what it calls. */
class AppRoadTest {

    private static final Program NGINX = new Program(ServiceOwner.Kind.SYSTEM, "nginx", 0);
    private static final Program REDIS = new Program(ServiceOwner.Kind.SYSTEM, "redis-server", 0);
    private static final Program SHOP = new Program(ServiceOwner.Kind.PM2, "shop-api", 0);
    private static final Program JOBS = new Program(ServiceOwner.Kind.PM2, "shop-jobs", 0);

    private static final Vhost SITE = new Vhost(List.of("shop.example.com"), List.of(443), true,
            List.of(new Vhost.ProxyTarget("http://127.0.0.1:3000", "127.0.0.1", 3000)), "", "");
    private static final Endpoint HTTPS = port("0.0.0.0", 443, NGINX, Reach.OPEN);
    private static final Endpoint API = port("0.0.0.0", 3000, SHOP, Reach.SHIELDED, SITE);
    private static final Endpoint CACHE = port("127.0.0.1", 6379, REDIS, Reach.ISOLATED);

    private static final Talks TALKS = new Talks(
            List.of(new Talks.Visit("192.0.2.17", "", Naming.Place.INTERNET, NGINX, 443, 2)),
            List.of(new Talks.Call(NGINX, SHOP, 3000, false, 5), new Talks.Call(JOBS, REDIS, 6379, false, 1),
                    new Talks.Call(JOBS, SHOP, 3000, false, 1), new Talks.Call(SHOP, REDIS, 6379, false, 4)),
            List.of(new Talks.Away(SHOP, 443, Naming.Place.INTERNET, List.of(new Talks.Spot("192.0.2.80", "", 2)))));

    /** A port, whose process has the same number as it: each has its own. */
    private static Endpoint port(String bind, int port, Program program, Reach reach, Vhost... sites) {
        return new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, bind, port, program.name()), port),
                new ServiceOwner(program.kind(), program.name(), "", program.name(), port), List.of(sites), reach);
    }

    private static NetworkMap map(Edge edge, Talks talks, Endpoint... endpoints) {
        return behind(Firewall.of(Firewall.Kind.UFW, Firewall.State.ACTIVE), edge, talks, endpoints);
    }

    private static NetworkMap behind(Firewall firewall, Edge edge, Talks talks, Endpoint... endpoints) {
        return new NetworkMap(firewall, List.of(SITE), List.of(endpoints),
                List.of(), List.of(), List.of(), Identity.empty(), Map.of(), List.of(), List.of(),
                Naming.of(Identity.empty(), List.of()), edge, List.of(), talks);
    }

    private static App app(Manager manager, String name, int... ports) {
        return run(manager, name, 99_000, ports);
    }

    private static App run(Manager manager, String name, int pid, int... ports) {
        return new App(manager, name, List.of(new AppProcess(manager, name, 0, 0, "online", pid, 0, 0, null, 0, "fork", "", "",
                "", "", "", 0, "")), IntStream.of(ports).mapToObj(port -> new App.Listening("0.0.0.0", port)).toList(), true);
    }

    @Test
    void whatPeopleTypeComesFirstThenThePortItselfThenThePrograms() {
        AppRoad road = AppRoad.of(map(Edge.OPEN, TALKS, HTTPS, API, CACHE), app(Manager.PM2, "shop-api", 3000));
        assertEquals(List.of(From.INTERNET, From.INTERNET, From.SERVER), road.ways().stream().map(In::from).toList());
        In site = road.ways().get(0);
        assertEquals(List.of(new AppRoad.Site("shop.example.com", "https://shop.example.com")), site.sites());
        assertEquals("nginx", site.by().get(0).name());
        assertEquals(443, site.by().get(0).port());
        assertEquals(Gate.PASSES, site.gate());
        assertEquals(5, site.count());
        assertEquals(Gate.SHUT, road.ways().get(1).gate());
        assertTrue(road.ways().get(1).by().isEmpty());
        assertEquals("pm2:shop-jobs", road.ways().get(2).by().get(0).key());
        assertEquals(List.of("redis-server"), road.calls().stream().limit(1).map(Stop::name).toList());
        assertEquals(2, road.calls().size());
        assertEquals(MapSigns.CYAN, road.ports().get(3000));
        assertTrue(road.open());
        assertTrue(road.wall().enforcing());
    }

    @Test
    void theWaysFromOnePlaceStayTogether() {
        Edge members = new Edge(false, "", "", Set.of(), List.of(new Edge.Private(Edge.Maker.TAILSCALE, "tailscale0", "100.64.0.7",
                "shop", List.of(new Edge.Passage("shop.example.ts.net", "", 3000)))), List.of());
        AppRoad road = AppRoad.of(map(members, TALKS, HTTPS, API, CACHE), app(Manager.PM2, "shop-api", 3000));
        assertEquals(List.of(From.INTERNET, From.INTERNET, From.MEMBERS, From.SERVER), road.ways().stream().map(In::from).toList());
        assertEquals(List.of("shop.example.ts.net"), road.ways().get(2).sites().stream().map(AppRoad.Site::host).toList());
    }

    @Test
    void oneThatListensOnNothingOnlyCalls() {
        AppRoad road = AppRoad.of(map(Edge.OPEN, TALKS, HTTPS, API, CACHE), app(Manager.PM2, "shop-jobs"));
        assertTrue(road.ways().isEmpty());
        assertTrue(road.told());
        assertEquals(List.of(6379, 3000), road.calls().stream().map(Stop::port).sorted((a, b) -> b - a).toList());
    }

    @Test
    void whatSupervisorRunsIsKnownByItsPortOnly() {
        NetworkMap map = map(Edge.OPEN, TALKS, HTTPS, API, CACHE);
        AppRoad silent = AppRoad.of(map, app(Manager.SUPERVISOR, "queue"));
        assertFalse(silent.told());
        assertTrue(silent.calls().isEmpty());
        AppRoad cache = AppRoad.of(map, app(Manager.SUPERVISOR, "cache", 6379));
        assertTrue(cache.told());
        assertEquals(List.of(From.SERVER, From.SERVER), cache.ways().stream().map(In::from).toList());
        assertEquals(MapSigns.GREEN, cache.ports().get(6379));
        assertFalse(cache.open());
    }

    @Test
    void aPortThatOnlyRootSeesTheOwnerOfIsFoundByTheProcess() {
        // Supervisor says which process it started, and the account does not see on what that of another listens.
        NetworkMap map = map(Edge.OPEN, TALKS, HTTPS, API, CACHE);
        AppRoad road = AppRoad.of(map, run(Manager.SUPERVISOR, "queue", 6379));
        assertEquals(Set.of(6379), road.ports().keySet());
        assertTrue(road.told());
        assertTrue(AppRoad.of(map, run(Manager.SUPERVISOR, "queue", 0)).ports().isEmpty(), "a stopped one has no process");
    }

    @Test
    void anOlderReadingSaysNothingOfAPortThatIsNew() {
        NetworkMap map = map(Edge.OPEN, TALKS, HTTPS, API, CACHE);
        App known = app(Manager.PM2, "shop-api", 3000);
        assertTrue(AppRoad.of(map, known).knows(known));
        App silent = app(Manager.PM2, "shop-jobs");
        assertTrue(AppRoad.of(map, silent).knows(silent), "one that listens on nothing has nothing to be looked for");
        App started = app(Manager.PM2, "shop-new", 3999);
        assertFalse(AppRoad.of(map, started).knows(started));
    }

    @Test
    void whoHoldsAPortIsNamedOnlyWhenItIsKnown() {
        Endpoint unnamed = new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, "0.0.0.0", 8443, ""), 0),
                ServiceOwner.unknown(), List.of(), Reach.OPEN);
        NetworkMap map = map(Edge.OPEN, TALKS, HTTPS, API, CACHE, unnamed);
        assertEquals("shop-api", AppRoad.holder(map, 3000));
        assertEquals("redis-server", AppRoad.holder(map, 6379));
        assertEquals("", AppRoad.holder(map, 8443));
        assertNull(AppRoad.holder(map, 8080));
    }

    @Test
    void aProgramThatOnlyRootMayNameHasNoName() {
        Program nobody = new Program(ServiceOwner.Kind.UNKNOWN, "", 0);
        Endpoint web = new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, "0.0.0.0", 80, ""), 0),
                ServiceOwner.unknown(), List.of(SITE), Reach.OPEN);
        AppRoad road = AppRoad.of(map(Edge.OPEN, new Talks(List.of(), List.of(new Talks.Call(SHOP, nobody, 6379, false, 1)),
                List.of()), web, API), app(Manager.PM2, "shop-api", 3000));
        assertTrue(road.calls().stream().allMatch(stop -> stop.name().isEmpty()), "and none is invented: " + road.calls());
        assertTrue(road.ways().stream().flatMap(way -> way.by().stream()).allMatch(stop -> stop.name().isEmpty()));
    }

    @Test
    void aPortTakesTheColourOfTheFarthestItReaches() {
        // The same port on the loopback and on every address: what counts is who can come.
        Endpoint near = port("127.0.0.1", 3000, SHOP, Reach.ISOLATED);
        assertEquals(MapSigns.CYAN, AppRoad.colours(map(Edge.OPEN, TALKS, near, API)).get(3000));
        assertEquals(MapSigns.CYAN, AppRoad.colours(map(Edge.OPEN, TALKS, API, near)).get(3000));
        assertEquals(MapSigns.GREEN, AppRoad.colours(map(Edge.OPEN, TALKS, near)).get(3000));
    }

    @Test
    void whatIsTrueOfEveryPortIsSaidOnceOfTheFirewall() {
        assertEquals("", wall(Firewall.Kind.UFW, Firewall.State.ACTIVE).state());
        assertEquals("off", wall(Firewall.Kind.IPTABLES, Firewall.State.INACTIVE).state());
        assertEquals("none", wall(Firewall.Kind.NONE, Firewall.State.ABSENT).state());
        assertEquals("needs root", wall(Firewall.Kind.UFW, Firewall.State.UNREADABLE).state());
        assertEquals("not checked", wall(Firewall.Kind.NONE, Firewall.State.UNCHECKED).state(), "which is not to have none");
    }

    /** The firewall of a server, once it is sure that none of the ways says it again. */
    private static AppRoad.Wall wall(Firewall.Kind kind, Firewall.State state) {
        AppRoad road = AppRoad.of(behind(Firewall.of(kind, state), Edge.OPEN, TALKS, HTTPS, API, CACHE),
                app(Manager.PM2, "shop-api", 3000));
        assertEquals(state == Firewall.State.ACTIVE, road.ways().stream().anyMatch(way -> !way.says().isEmpty()));
        return road.wall();
    }

    @Test
    void aTunnelIsAWayRoundTheFirewall() {
        Edge edge = new Edge(false, "", "", Set.of(), List.of(), List.of(new Edge.Tunnel("cloudflare",
                List.of(new Edge.Passage("api.example.com", "", 3000)), true)));
        AppRoad road = AppRoad.of(map(edge, Talks.NONE, API), app(Manager.PM2, "shop-api", 3000));
        In first = road.ways().get(0);
        assertEquals(From.INTERNET, first.from());
        assertEquals(Gate.NONE, first.gate());
        assertEquals("api.example.com", first.sites().get(0).host());
    }
}
