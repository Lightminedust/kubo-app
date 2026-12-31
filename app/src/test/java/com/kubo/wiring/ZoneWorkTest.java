package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.refused;
import static com.kubo.wiring.Drawn.way;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.ZoneOrders.Order;
import com.kubo.ui.wiring.WiringSample;
import com.kubo.wiring.Plan.What;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What firewalld is told, zone by zone: whoever comes is in one of them, and those on the networks of Docker in another. */
class ZoneWorkTest {

    private final Draft draft = new Draft(WiringSample.zoned());

    private List<String> orders() {
        return ZoneWork.orders(draft.was(), draft.now(), Shift.between(draft.was(), draft.now())).stream().map(Order::arguments).toList();
    }

    private void open(String node, int port, Who who, String... from) throws Refusal {
        draft.open(node, door(draft.now(), node, port), who, List.of(from), 0);
    }

    private static String accept(String from, int port) {
        return "--zone=public --add-rich-rule='rule family=\"ipv4\" source address=\"" + from + "\" port port=\"" + port
                + "\" protocol=\"tcp\" accept'";
    }

    private static String drop(String range, int port) {
        return "rule family=\"ipv4\" source address=\"" + range + "\" port port=\"" + port + "\" protocol=\"tcp\" drop";
    }

    /** The same server, whose firewall says these rules in the zone of Docker. */
    private static Wiring told(Wiring all, List<String> rules) {
        Site site = all.site();
        String bridges = String.join(" ", all.nets().stream().map(WiringBook::bridge).toList());
        Firewall wall = com.kubo.network.FirewallCommands.parseFirewalld("default via 203.0.113.1 dev eth0\n@links " + bridges
                + " eth0 lo\n@default public\nrunning\n---\ndocker (active)\n  target: ACCEPT\n  interfaces: " + bridges
                + "\n  sources: \n  rich rules: \n"
                + String.join("", rules.stream().map(rule -> "\t" + rule + "\n").toList())
                + "\npublic (default, active)\n  target: default\n  interfaces: eth0\n  sources: \n  ports: 22/tcp\n");
        return new Wiring(all.nets(), all.nodes(), all.calls(), new Site(wall, site.from(), site.ssh(), site.addresses(), site.taken(), site.ports(),
                site.docker(), site.relays(), site.guarded()));
    }

    @Test
    void aPortIsOpenedOrShutInTheZoneOfTheInternet() throws Refusal {
        open("cockpit", 9091, Who.WORLD);
        assertEquals(List.of("--zone=public --add-port=9091/tcp"), orders());
        draft.undo();
        open("nginx", 8443, Who.SHUT);
        assertEquals(List.of("--zone=public --remove-port=8443/tcp"), orders());
    }

    @Test
    void whoIsNamedIsLetInBeforeTheOthersAreKeptOut() throws Refusal {
        open("nginx", 8443, Who.SOME, "10.8.0.0/24");
        assertEquals(List.of(accept("10.8.0.0/24", 8443), "--zone=public --remove-port=8443/tcp"), orders());
    }

    @Test
    void anAddressIsAddedOrTakenOutAlone() throws Refusal {
        open("postgres", 5433, Who.SOME, "203.0.113.7", "203.0.113.8");
        assertEquals(List.of(accept("203.0.113.8", 5433)), orders());
        open("postgres", 5433, Who.SOME, "203.0.113.8");
        assertEquals(List.of(accept("203.0.113.8", 5433), accept("203.0.113.7", 5433).replace("--add-", "--remove-")), orders());
        open("postgres", 5433, Who.WORLD);
        assertEquals(List.of("--zone=public --add-port=5433/tcp", accept("203.0.113.7", 5433).replace("--add-", "--remove-")), orders());
    }

    @Test
    void theNetworksOfDockerComeToEveryPort() {
        assertTrue(draft.now().site().apart() && draft.now().site().welcomes());
        assertEquals("172.20.0.1:9091", way(draft.now(), "web", "cockpit", 9091), "shut to the internet, not to them");
    }

    @Test
    void oneIsKeptOutByARuleOfItsOwnAndLetInAgain() throws Refusal {
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "shop_front", false);
        assertEquals("", way(draft.now(), "web", "cockpit", 9091));
        assertEquals("172.19.0.1:9091", way(draft.now(), "grafana", "cockpit", 9091), "the others see nothing of it");
        assertEquals(List.of("--zone=docker --add-rich-rule='" + drop("172.20.0.0/16", 9091) + "'"), orders());
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "shop_front", true);
        assertEquals(List.of(), orders());
    }

    @Test
    void whatKeptItOutIsAllThatGoes() throws Refusal {
        Wiring all = told(WiringSample.zoned(), List.of(drop("172.20.0.0/16", 9091)));
        Draft its = new Draft(all.node("cockpit", one -> one.with(one.doors().get(0), one.doors().get(0).nets(List.of("shop_back")))));
        its.let("cockpit", door(its.now(), "cockpit", 9091), "shop_front", true);
        assertEquals(List.of("--zone=docker --remove-rich-rule='" + drop("172.20.0.0/16", 9091) + "'"),
                ZoneWork.orders(its.was(), its.now(), Shift.between(its.was(), its.now())).stream().map(Order::arguments).toList());
    }

    @Test
    void aNewNetworkComesToThemAtOnceUnlessItIsKeptOut() throws Refusal {
        Net net = draft.make("payments", true);
        assertTrue(door(draft.now(), "cockpit", 9091).nets().contains("payments"));
        assertFalse(door(draft.now(), "mariadb", 3306).nets().contains("payments"), "this one answers on 127.0.0.1 alone");
        assertEquals(List.of(), orders(), "Docker puts it in its zone when it makes it");
        assertEquals(1, Shift.between(draft.was(), draft.now()).size(), "nobody opened anything");
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "payments", false);
        assertEquals(List.of("--zone=docker --add-rich-rule='" + drop(net.range(), 9091) + "'"), orders());
    }

    @Test
    void whatWasSaidOfANetworkGoesWithIt() throws Refusal {
        Wiring all = told(WiringSample.zoned(), List.of(drop("172.22.0.0/16", 9091), drop("172.20.0.0/16", 9091)));
        Draft its = new Draft(all);
        its.drop("old_default");
        assertEquals(List.of("--zone=docker --remove-rich-rule='" + drop("172.22.0.0/16", 9091) + "'"),
                ZoneWork.orders(its.was(), its.now(), Shift.between(its.was(), its.now())).stream().map(Order::arguments).toList(),
                "another network may be given its addresses");
    }

    @Test
    void theWayOneComesInByIsNotClosed() {
        assertEquals(Refusal.Why.SSH, refused(() -> open("sshd", 22, Who.SHUT)));
        assertEquals(Refusal.Why.SSH, refused(() -> open("sshd", 22, Who.SOME, "198.51.100.9")));
    }

    @Test
    void eachOrderIsGivenForNowAndForAfterARestart() throws Refusal {
        open("nginx", 8443, Who.SOME, "10.8.0.0/24");
        Plan plan = Plan.of(draft.was(), draft.now(), new Plan.Kit(com.kubo.model.docker.Yard.EMPTY, Map.of(), Map.of(), Map.of(), ""));
        assertEquals(List.of(What.WALL, What.LINE), plan.steps().stream().map(Plan.Step::what).toList());
        String rich = accept("10.8.0.0/24", 8443);
        assertEquals(List.of("firewall-cmd [--permanent] " + rich, "firewall-cmd [--permanent] --zone=public --remove-port=8443/tcp"),
                plan.steps().get(0).orders());
        assertEquals("firewall-cmd " + rich + " && firewall-cmd --permanent " + rich + " && firewall-cmd --zone=public --remove-port=8443/tcp"
                + " && firewall-cmd --permanent --zone=public --remove-port=8443/tcp", plan.plain(), "what the journal says can be typed");
        assertTrue(plan.script().contains("  zone 1 " + rich + " || return 1\n  zone 2 --zone=public --remove-port=8443/tcp || return 1\n"));
        assertTrue(plan.script().contains("2) firewall-cmd $p --zone=public --add-port=8443/tcp;;"), "what takes it back");
        assertTrue(plan.script().contains("1) firewall-cmd $p " + rich.replace("--add-", "--remove-") + ";;"));
    }

    @Test
    void aDoorKeepsTheNetworksItsZoneLetsIn() throws Refusal {
        open("nginx", 8443, Who.SHUT);
        Door shut = door(draft.now(), "nginx", 8443);
        assertEquals(5, shut.nets().size());
        assertEquals("172.20.0.1:8443", way(draft.now(), "web", "nginx", 8443));
    }
}
