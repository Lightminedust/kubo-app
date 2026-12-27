package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Around;
import com.kubo.model.network.Firewall;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What stands around the containers, and the copies that were made of their data. */
class AroundTest {

    private static final String REST = """
            @@logs
            aa 4096
            bb not-a-number
            @@space
            /var/lib/docker
            /dev/sda1 100000 60000 40000 60% /
            @@here
            203.0.113.7 172.17.0.1
            btime 1766100000
            @@events
            1766200000|create|shop-api-1|shop/api:1.5|
            1766200001|die|shop-api-1|shop/api:1.5|137
            1766200002|health_status: unhealthy|blog-web-1|ghost:5|
            1766200003|exec_start|x|y|
            """;

    @Test
    void whatRootReads() {
        Around around = AroundCommands.parse("""
                @@who
                0
                @@tools
                ufw
                @@ufw
                Status: active
                Default: deny (incoming), allow (outgoing), deny (routed)

                To                         Action      From
                --                         ------      ----
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 443                        ALLOW IN    Anywhere
                @@guard
                """ + REST);
        assertTrue(around.root());
        assertEquals(Map.of("aa", 4096L), around.logs());
        assertEquals("/var/lib/docker", around.folder());
        assertEquals(100_000, around.size());
        assertEquals(40_000, around.free());
        assertTrue(around.onInternet());
        assertTrue(around.walled() && around.lets(443) && !around.lets(8080));
        assertEquals(List.of(22, 443), around.let());
        assertFalse(around.guarded());
        assertEquals(Instant.ofEpochSecond(1_766_100_000L), around.booted());
        assertEquals(List.of(new Around.Event(Instant.ofEpochSecond(1_766_200_000L), Around.What.MADE, "shop-api-1", "shop/api:1.5", 0),
                new Around.Event(Instant.ofEpochSecond(1_766_200_001L), Around.What.ENDED, "shop-api-1", "shop/api:1.5", 137),
                new Around.Event(Instant.ofEpochSecond(1_766_200_002L), Around.What.UNWELL, "blog-web-1", "ghost:5", 0)), around.events());
    }

    /** An account that is not root sees that there is a firewall, never whether it is on. */
    @Test
    void aFirewallIsNotToldOffByWhoeverCannotReadIt() {
        Around around = AroundCommands.parse("@@who\n1000\n@@tools\nufw\n" + REST);
        assertEquals(Firewall.State.UNREADABLE, around.wall().state());
        assertFalse(around.walled() || around.open());
        assertEquals(Firewall.State.UNCHECKED, AroundCommands.parse("@@who\n1000\n@@tools\n" + REST).wall().state());
        assertTrue(AroundCommands.parse("@@who\n0\n@@tools\n" + REST).open());
    }

    @Test
    void anAddressAtHomeIsNotTheInternet() {
        for (String home : List.of("192.168.1.10", "10.0.0.2", "172.20.0.1", "100.64.1.1", "fe80::1", "fd00::1")) {
            assertFalse(AroundCommands.parse("@@who\n0\n@@here\n" + home + "\n").onInternet(), home);
        }
        assertTrue(AroundCommands.parse("@@who\n0\n@@here\n2001:db8::1\n").onInternet());
    }

    @Test
    void theLastCopyComesFirst() {
        List<Volumes.Kept> all = Volumes.parse("""
                {"name":"shop_pg-data-before-16.4","labels":{"kubo.copy":"shop_pg-data","kubo.at":"1766200000","kubo.before":"16.4","kubo.of":"shop-db-1"}}
                WARNING: something
                {"name":"old","labels":{"kubo.copy":"shop_pg-data"}}
                {"name":"later","labels":{"kubo.copy":"/srv/kuma","kubo.at":"1766300000","kubo.of":"kuma"}}
                """);
        assertEquals(List.of("later", "shop_pg-data-before-16.4", "old"), all.stream().map(Volumes.Kept::copy).toList());
        assertEquals(new Volumes.Kept("shop_pg-data-before-16.4", "shop_pg-data", Instant.ofEpochSecond(1_766_200_000L), "16.4", "shop-db-1"),
                all.get(1));
        assertNull(all.get(2).at());
    }
}
