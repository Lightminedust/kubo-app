package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.path;
import static com.kubo.wiring.Drawn.read;
import static com.kubo.wiring.Drawn.shop;
import static com.kubo.wiring.Drawn.way;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Wiring;
import com.kubo.wiring.Paths.Way;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Who reaches whom, and by what: each of these was tried on a real server first. */
class PathsTest {

    private final Wiring shop = shop();

    @Test
    void thoseOfOneNetworkCallEachOtherByTheirNames() {
        assertEquals("db:5432", way(shop, "api", "db", 5432));
        assertEquals("shop_back", path(shop, "api", "db", 5432).net());
        assertEquals("api:3000", way(shop, "web", "api", 3000));
        assertEquals("db", way(shop, "api", "db", 0), "the file of the stack says no port");
    }

    @Test
    void onTheUsualNetworkOfDockerNoNameWorks() {
        Wiring all = read("""
                net bridge open 172.17.0.0/16
                box page nginx - bridge 80
                box tool alpine - bridge -
                """);
        assertEquals("172.17.0.2:80", way(all, "tool", "page", 80));
    }

    @Test
    void withoutACommonNetworkNobodyIsReached() {
        assertFalse(path(shop, "web", "db", 5432).there());
        assertFalse(path(shop, "web", "db", 0).there());
        assertFalse(path(shop, "sandbox", "api", 3000).there());
    }

    @Test
    void exceptByAPortThatIsOpenOnEveryAddress() {
        assertEquals("172.20.0.1:8088", way(shop, "web", "adminer", 8080));
        assertEquals(Way.PORT, path(shop, "web", "adminer", 8080).way());
        assertFalse(path(shop, "worker", "adminer", 8080).there(), "a closed network does not go as far");
        assertFalse(path(shop, "web", "grafana", 3000).there(), "its port is for the server alone");
    }

    @Test
    void theServerReachesThemAll() {
        assertEquals("127.0.0.1:3300", way(shop, "nginx", "grafana", 3000));
        assertEquals(Way.PORT, path(shop, "nginx", "grafana", 3000).way());
        assertEquals(Way.BARE, path(shop, "nginx", "db", 5432).way(), "closed or not, by the address it has now");
        assertTrue(way(shop, "nginx", "db", 5432).matches("172\\.21\\.0\\.\\d+:5432"));
        assertEquals(Way.SELF, path(shop, "nginx", "mariadb", 3306).way());
    }

    @Test
    void aProgramOfTheServerIsReachedWhenItsFirewallLetsTheNetworkIn() {
        assertEquals("172.20.0.1:8443", way(shop, "web", "nginx", 8443));
        assertFalse(path(shop, "web", "cockpit", 9091).there());
        Door cockpit = door(shop, "cockpit", 9091);
        Wiring let = shop.node("cockpit", one -> one.with(cockpit, cockpit.nets(List.of("shop_front"))));
        assertEquals("172.20.0.1:9091", way(let, "web", "cockpit", 9091));
        assertFalse(path(let, "worker", "cockpit", 9091).there(), "the other network is not let in");
    }

    @Test
    void oneThatAnswersOnItsOwnAddressAloneIsReachedByNobody() {
        Door db = door(shop, "db", 5432);
        Wiring deaf = shop.node("db", one -> one.with(db, new Door(5432, "tcp", 0, Who.NETS, List.of(), List.of(), Door.Ear.WITHIN)));
        assertFalse(path(deaf, "api", "db", 5432).there());
    }

    @Test
    void aPortLeadsNowhereOnceAllItsNetworksAreClosed() {
        Wiring closed = shop.net("metrics_default", one -> one.closed(true));
        Door grafana = door(closed, "grafana", 3000);
        assertTrue(Paths.leads(shop, shop.node("grafana"), grafana));
        assertFalse(Paths.leads(closed, closed.node("grafana"), grafana));
        assertEquals(Who.NETS, Paths.who(closed, closed.node("grafana"), grafana));
        assertFalse(Paths.outside(closed, closed.node("grafana")));
        assertEquals(Way.BARE, path(closed, "nginx", "grafana", 3000).way());
    }

    @Test
    void withNoFirewallAProgramIsOpenToEveryNetwork() {
        Wiring bare = com.kubo.ui.wiring.WiringSample.bare();
        assertEquals("172.21.0.1:9091", way(bare, "worker", "cockpit", 9091));
    }
}
