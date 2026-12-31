package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.path;
import static com.kubo.wiring.Drawn.refused;
import static com.kubo.wiring.Drawn.shop;
import static com.kubo.wiring.Drawn.way;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Wiring;
import com.kubo.wiring.Draft.Tie;
import com.kubo.wiring.Paths.Way;
import com.kubo.wiring.Refusal.Why;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Each gesture on the drawing, and what it is refused for. */
class DraftTest {

    private final Draft draft = new Draft(shop());

    private Wiring now() {
        return draft.now();
    }

    private List<String> nets(String node) {
        return now().node(node).nets();
    }

    // Networks

    @Test
    void aNewNetworkGetsAddressesNobodyUses() throws Refusal {
        Net one = draft.make("private", true);
        Net two = draft.make("public", false);
        assertEquals("10.201.0.0/24", one.range());
        assertEquals("10.201.0.1", one.gate());
        assertEquals("10.201.1.0/24", two.range());
        assertTrue(one.closed() && !two.closed() && one.fresh());
        assertNull(draft.was().net("private"), "what the server has does not move");
    }

    @Test
    void itsNameIsOneDockerTakes() {
        for (String wrong : List.of("", " ", "a b", "-a", "bridge", "host", "none", "default", "a/b", "x".repeat(64))) {
            assertEquals(Why.NAME, refused(() -> draft.make(wrong, true)), wrong);
        }
        assertEquals(Why.TAKEN, refused(() -> draft.make("shop_back", true)));
    }

    @Test
    void onlyANewOneIsCalledOtherwise() throws Refusal {
        draft.gather("one", true, List.of("web", "adminer"));
        draft.name("one", "two");
        assertNull(now().net("one"));
        assertTrue(now().node("web").on("two") && now().node("adminer").on("two"));
        assertEquals(Why.NOT_OURS, refused(() -> draft.name("shop_back", "back")));
        assertEquals(Why.TAKEN, refused(() -> draft.name("two", "shop_back")));
    }

    @Test
    void itsAddressesAreChosenAmongTheFreeOnes() throws Refusal {
        draft.make("private", true);
        draft.range("private", "10.44.0.9/24");
        assertEquals("10.44.0.0/24", now().net("private").range());
        assertEquals("10.44.0.1", now().net("private").gate());
        assertEquals(Why.TAKEN, refused(() -> draft.range("private", "172.20.5.0/24")));
        assertEquals(Why.TAKEN, refused(() -> draft.range("private", "203.0.113.0/28")), "the server itself is there");
        assertEquals(Why.ADDRESS, refused(() -> draft.range("private", "10.44.0.0/30")), "too small for anybody");
        assertEquals(Why.ADDRESS, refused(() -> draft.range("private", "my network")));
        assertEquals(Why.NOT_OURS, refused(() -> draft.range("shop_back", "10.45.0.0/24")));
    }

    @Test
    void theUsualNetworkOfDockerIsLeftAlone() {
        assertEquals(Why.NOT_OURS, refused(() -> draft.turn("bridge", true)));
        assertEquals(Why.NOT_OURS, refused(() -> draft.drop("bridge")));
    }

    @Test
    void whatWasTakenAwayComesBackWithThoseThatWereOnIt() throws Refusal {
        draft.let("cockpit", door(now(), "cockpit", 9091), "shop_back", true);
        draft.drop("shop_back");
        assertTrue(nets("db").isEmpty());
        assertEquals(List.of("shop_front"), nets("api"));
        assertTrue(door(now(), "cockpit", 9091).nets().isEmpty(), "a port is no longer opened to what is gone");
        draft.back("shop_back");
        assertEquals(List.of("shop_back"), nets("db"));
        assertEquals(draft.was().node("api").nets(), nets("api"));
        assertFalse(draft.touched(), "all is as the server has it");
    }

    // Who is on them

    @Test
    void oneIsPluggedMovedAndTakenOff() throws Refusal {
        draft.plug("web", "shop_back");
        assertEquals(List.of("shop_front", "shop_back"), nets("web"));
        draft.move("web", "shop_back", "metrics_default");
        assertEquals(List.of("shop_front", "metrics_default"), nets("web"));
        draft.unplug("web", "shop_front");
        assertEquals(List.of("metrics_default"), nets("web"));
    }

    @Test
    void aProgramOfTheServerIsOnNoNetworkOfDocker() {
        assertEquals(Why.BORROWED, refused(() -> draft.plug("nginx", "shop_back")));
        assertEquals(Why.BORROWED, refused(() -> draft.unplug("nginx", "shop_back")));
        assertEquals(Why.BORROWED, refused(() -> draft.plug("web", "nowhere")));
    }

    @Test
    void aContainerThatUsesTheNetworkOfAnotherCannotBeMoved() {
        Wiring all = shop();
        Wiring vpn = all.node("adminer", one -> new com.kubo.model.wiring.Node(one.name(), one.kind(), one.what(), one.stack(), one.called(),
                one.bodies(), "container:web", one.nets(), one.doors(), true));
        assertEquals(Why.BORROWED, refused(() -> new Draft(vpn).plug("adminer", "shop_back")));
        assertEquals(Why.BORROWED, refused(() -> new Draft(vpn).open("adminer", door(vpn, "adminer", 8080), Who.SERVER, List.of(), 0)));
    }

    @Test
    void severalAreGatheredAndOneIsLeftAlone() throws Refusal {
        Net net = draft.gather("work", true, List.of("web", "grafana"));
        assertTrue(net.closed() && now().on("work").size() == 2);
        assertEquals(List.of("shop_front", "work"), nets("web"), "it keeps those it had");
        draft.seclude("adminer", "adminer-alone", true);
        assertEquals(List.of("adminer-alone"), nets("adminer"));
        assertEquals(1, now().on("adminer-alone").size());
    }

    // Who calls whom

    @Test
    void oneThatIsTiedToAnotherJoinsItOnItsClosedNetwork() throws Refusal {
        draft.link("web", "db", 5432, "tcp", null);
        assertEquals("db:5432", way(now(), "web", "db", 5432));
        assertEquals(List.of("shop_front", "shop_back"), nets("web"));
        assertEquals(draft.was().nets(), now().nets(), "no network had to be made");
    }

    @Test
    void theyMayHaveANetworkOfTheirOwn() throws Refusal {
        draft.link("web", "db", 5432, "tcp", Tie.APART);
        Net pair = now().net("web-db");
        assertTrue(pair.closed());
        assertEquals(List.of("web", "db"), now().on("web-db").stream().map(one -> one.name()).toList());
        assertFalse(now().node("web").on("shop_back"));
    }

    @Test
    void orAPortOfTheServer() throws Refusal {
        draft.link("web", "db", 5432, "tcp", Tie.PORT);
        assertEquals(Way.PORT, path(now(), "web", "db", 5432).way());
        assertFalse(now().net("db-out").closed(), "the ports of the server lead to nobody whose networks are all closed");
        assertEquals(Who.WORLD, door(now(), "db", 5432).who());
    }

    @Test
    void aProgramOfTheServerGetsAPortThatIsForItAlone() throws Refusal {
        draft.link("nginx", "db", 5432, "tcp", null);
        assertEquals("127.0.0.1:5432", way(now(), "nginx", "db", 5432));
        assertEquals(Who.SERVER, door(now(), "db", 5432).who());
    }

    @Test
    void thePortIsTheSameWhenNobodyHoldsIt() throws Refusal {
        draft.link("nginx", "prometheus", 9090, "tcp", null);
        assertEquals(9090, door(now(), "prometheus", 9090).outside());
        draft.link("nginx", "api", 3000, "tcp", Tie.PORT);
        assertEquals(3000, door(now(), "api", 3000).outside(), "it had it already");
        assertEquals(8444, Draft.port(now(), Door.inside(8443, "tcp")), "nginx answers on 8443");
        assertEquals(8444, Draft.port(now(), Door.inside(443, "tcp")), "443 is taken, and so is 8443");
    }

    @Test
    void aContainerIsLetInByTheFirewallToCallAProgram() throws Refusal {
        draft.link("web", "cockpit", 9091, "tcp", null);
        assertEquals(List.of("shop_front"), door(now(), "cockpit", 9091).nets());
        assertEquals("172.20.0.1:9091", way(now(), "web", "cockpit", 9091));
        assertEquals(Who.SHUT, door(now(), "cockpit", 9091).who(), "nobody else comes in");
        draft.link("sandbox", "cockpit", 9091, "tcp", null);
        assertTrue(now().net("sandbox-cockpit").closed(), "it was on no network");
        assertTrue(path(now(), "sandbox", "cockpit", 9091).there());
    }

    @Test
    void whatIsThereAlreadyIsOnlyDrawn() throws Refusal {
        draft.link("web", "adminer", 8080, "tcp", null);
        assertEquals(draft.was().nodes(), now().nodes());
        assertTrue(now().calls().stream().anyMatch(call -> call.drawn() && call.from().equals("web") && call.to().equals("adminer")));
    }

    @Test
    void aTieGoesAnotherWayInOneGesture() throws Refusal {
        draft.link("web", "db", 5432, "tcp", null);
        Call call = new Call("web", "db", 5432, 0, true);
        draft.tie(call, "tcp", Tie.APART);
        assertFalse(now().node("web").on("shop_back"), "the way there was is gone");
        assertEquals("web-db", path(now(), "web", "db", 5432).net());
        draft.undo();
        assertEquals("shop_back", path(now(), "web", "db", 5432).net(), "one step back is one gesture back");
    }

    @Test
    void oneThatIsCutKeepsTheInternet() throws Refusal {
        draft.cut(new Call("web", "api", 3000, 8, false));
        assertFalse(path(now(), "web", "api", 3000).there());
        assertTrue(Paths.outside(now(), now().node("web")), "its two ports are open to the internet");
        assertEquals(List.of("web-net"), nets("web"));
    }

    @Test
    void thoseThatStillNeedOneAnotherKeepIt() throws Refusal {
        draft.cut(new Call("api", "db", 5432, 5, false));
        assertFalse(path(now(), "api", "db", 5432).there());
        assertEquals("db:5432", way(now(), "worker", "db", 5432));
        assertEquals("cache:6379", way(now(), "api", "cache", 6379));
        assertEquals("cache:6379", way(now(), "worker", "cache", 6379));
    }

    @Test
    void aProgramIsClosedToTheOneThatIsCut() throws Refusal {
        draft.link("web", "cockpit", 9091, "tcp", null);
        draft.cut(new Call("web", "cockpit", 9091, 0, true));
        assertTrue(door(now(), "cockpit", 9091).nets().isEmpty());
        assertFalse(draft.touched());
        draft.cut(new Call("nginx", "grafana", 3000, 1, false));
        assertFalse(door(now(), "grafana", 3000).published(), "the server no longer has a port for it");
    }

    // Doors

    @Test
    void aPortOfAContainerIsGivenToOthers() throws Refusal {
        draft.open("prometheus", door(now(), "prometheus", 9090), Who.SERVER, List.of(), 0);
        assertEquals(9090, door(now(), "prometheus", 9090).outside());
        draft.open("prometheus", door(now(), "prometheus", 9090), Who.WORLD, List.of(), 9999);
        assertEquals(9999, door(now(), "prometheus", 9090).outside());
        assertEquals(Why.PORT, refused(() -> draft.open("prometheus", door(now(), "prometheus", 9090), Who.WORLD, List.of(), 443)));
        assertEquals(Why.PORT, refused(() -> draft.open("prometheus", door(now(), "prometheus", 9090), Who.WORLD, List.of(), 70000)));
        assertEquals(Why.WALL, refused(() -> draft.open("prometheus", door(now(), "prometheus", 9090), Who.SOME, List.of("10.0.0.1"), 0)),
                "the firewall is not asked for what Docker publishes");
        draft.open("prometheus", door(now(), "prometheus", 9090), Who.NETS, List.of(), 0);
        assertFalse(draft.touched());
    }

    @Test
    void aPortOfTheServerIsForThoseTheFirewallNames() throws Refusal {
        draft.open("nginx", door(now(), "nginx", 8443), Who.SOME, List.of(" 10.8.0.0/24 ", "", "10.8.0.0/24", "2001:db8::/32"), 0);
        assertEquals(List.of("10.8.0.0/24", "2001:db8::/32"), door(now(), "nginx", 8443).from());
        draft.open("nginx", door(now(), "nginx", 8443), Who.SOME, List.of(), 0);
        assertEquals(Who.SHUT, door(now(), "nginx", 8443).who(), "for nobody is closed");
        assertEquals(Why.ADDRESS, refused(() -> draft.open("nginx", door(now(), "nginx", 8443), Who.SOME, List.of("office"), 0)));
        assertEquals(Why.WITHIN, refused(() -> draft.open("mariadb", door(now(), "mariadb", 3306), Who.WORLD, List.of(), 0)),
                "no rule opens what answers to the server alone");
    }

    @Test
    void theWayOneComesInByIsNotClosed() throws Refusal {
        assertEquals(Why.SSH, refused(() -> draft.open("sshd", door(now(), "sshd", 22), Who.SHUT, List.of(), 0)));
        assertEquals(Why.SSH, refused(() -> draft.open("sshd", door(now(), "sshd", 22), Who.SOME, List.of("198.51.100.1"), 0)));
        assertEquals(Why.SSH, refused(() -> draft.open("sshd", door(now(), "sshd", 22), Who.SOME, List.of(), 0)));
        draft.open("sshd", door(now(), "sshd", 22), Who.SOME, List.of("198.51.100.1", "203.0.113.0/24"), 0);
        assertEquals(Who.SOME, door(now(), "sshd", 22).who(), "this computer comes from 203.0.113.50");
    }

    @Test
    void withNoFirewallNothingKeepsTheOthersOut() {
        Draft bare = new Draft(com.kubo.ui.wiring.WiringSample.bare());
        assertEquals(Why.NO_WALL, refused(() -> bare.open("nginx", door(bare.now(), "nginx", 8443), Who.SHUT, List.of(), 0)));
        assertEquals(Why.NO_WALL, refused(() -> bare.let("nginx", door(bare.now(), "nginx", 8443), "shop_back", true)));
    }

    @Test
    void aPortNobodySpokeOfIsAdded() throws Refusal {
        Door door = draft.add("worker", 9100, "tcp");
        assertEquals(Who.NETS, door.who());
        assertSame(door, draft.add("worker", 9100, "tcp"));
        assertEquals(1, now().node("worker").doors().size());
        assertEquals(Why.PORT, refused(() -> draft.add("worker", 0, "tcp")));
        assertEquals(Why.PORT, refused(() -> draft.add("nginx", 9100, "tcp")), "a program answers where it answers");
    }

    // Back

    @Test
    void eachGestureIsUndone() throws Refusal {
        assertFalse(draft.undoes());
        draft.make("one", true);
        draft.plug("web", "one");
        draft.turn("one", false);
        draft.again();
        assertFalse(draft.touched());
        draft.undo();
        assertFalse(now().net("one").closed(), "starting over is undone too");
        draft.undo();
        assertTrue(now().net("one").closed());
        draft.undo();
        assertFalse(now().node("web").on("one"));
        draft.undo();
        assertNull(now().net("one"));
        assertFalse(draft.undoes());
    }

    @Test
    void aGestureThatChangesNothingIsNoStepBack() throws Refusal {
        draft.plug("db", "shop_back");
        draft.turn("shop_back", true);
        assertFalse(draft.undoes());
    }
}
