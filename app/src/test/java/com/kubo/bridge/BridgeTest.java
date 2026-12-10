package com.kubo.bridge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BridgeTest {

    private static final String KEY_A = "kL3wq9V2mN8xR5tY7uI0oP4aS6dF1gH2jK3lZ5xC7vE=";
    private static final String KEY_B = "BwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyAhIiMkJSY=";

    /** A server's reading, with its addresses and what it already uses. */
    private static String read(String name, String address, String... more) {
        StringBuilder out = new StringBuilder(String.join("\n",
                "NOW\t1000", "ME\t" + name, "WG\tyes", "NFT\tyes", "MODULE\tyes", "UFW\tactive", "PKG\tapt-get",
                "ADDR4\tlo\t127.0.0.1/8", "ADDR4\tdocker0\t172.17.0.1/16", "ADDR4\tens3\t" + address,
                "NET\tlo", "NET\tens3", "TCP\t22\t0.0.0.0\tsshd", "TCP\t5432\t0.0.0.0\tpostgres",
                "TCP\t5432\t[::]\tpostgres", "TCP\t6379\t127.0.0.1\tredis-server", "TCP\t53\t127.0.0.53%lo\t",
                "TCP\t8081\t0.0.0.0\t"));
        for (String line : more) {
            out.append('\n').append(line);
        }
        return out.append("\nEND\n").toString();
    }

    @Test
    void aReadingIsParsedWithItsBridges() {
        BridgeRead read = BridgeRead.parse(read("test2", "10.97.0.96/24",
                "BRIDGE\twg-kubo0", "META\twg-kubo0\tpeer\ttest1", "META\twg-kubo0\tpeer-tunnel\t10.200.0.1",
                "META\twg-kubo0\toffers\t5432", "META\twg-kubo0\tpeer-offers\t",
                "META\twg-kubo0\tmade\t2026-12-08T09:14:00Z", "ADDR\twg-kubo0\t10.200.0.2/30",
                "LISTEN\twg-kubo0\t51820", "ENDPOINT\twg-kubo0\t10.97.0.241:51820", "PEERKEY\twg-kubo0\t" + KEY_A,
                "ENABLED\twg-kubo0\tenabled", "ACTIVE\twg-kubo0\tactive", "UP\twg-kubo0",
                "PUBLIC\twg-kubo0\t" + KEY_B, "HANDSHAKE\twg-kubo0\t" + KEY_A + "\t950",
                "TRANSFER\twg-kubo0\t" + KEY_A + "\t2048\t1024", "GUARD\twg-kubo0",
                "UFWRULE\twg-kubo0\t51820/udp ALLOW 10.97.0.241 # kubo wg-kubo0"));
        assertTrue(read.complete());
        assertEquals("test2", read.hostname());
        assertTrue(read.ufwActive());
        Bridge bridge = read.bridge("wg-kubo0");
        assertNotNull(bridge);
        assertEquals("test1", bridge.peer());
        assertEquals("10.200.0.2", bridge.tunnel());
        assertEquals("10.200.0.1", bridge.peerTunnel());
        assertEquals(List.of(5432), bridge.offers());
        assertEquals(List.of(), bridge.peerOffers());
        assertEquals("10.97.0.241", bridge.endpointHost());
        assertEquals(51820, bridge.listen());
        assertEquals(2048, bridge.received());
        assertEquals(1024, bridge.sent());
        assertTrue(bridge.survivesReboot());
        assertTrue(bridge.guarded());
        assertEquals(1, bridge.ufwRules().size());
        assertEquals(Bridge.State.LIVE, bridge.state(1000));
        assertEquals(Bridge.State.SILENT, bridge.state(950 + Bridge.QUIET_SECONDS + 1));
    }

    @Test
    void aBridgeNotUpIsDownAndOneNeverHeardIsSilent() {
        BridgeRead read = BridgeRead.parse(read("a", "10.0.0.1/24", "BRIDGE\twg-kubo3", "ADDR\twg-kubo3\t10.200.3.1/30",
                "BRIDGE\twg-kubo4", "UP\twg-kubo4"));
        assertEquals(Bridge.State.DOWN, read.bridge("wg-kubo3").state(1000));
        assertEquals(Bridge.State.SILENT, read.bridge("wg-kubo4").state(1000));
        assertFalse(read.bridge("wg-kubo3").survivesReboot());
    }

    @Test
    void aCutReadingIsNotComplete() {
        assertFalse(BridgeRead.parse("NOW\t1\nME\tx\nWG\tyes").complete());
    }

    @Test
    void offerablePortsLeaveSshAndDnsOutAndCountEachPortOnce() {
        BridgeRead read = BridgeRead.parse(read("a", "10.0.0.1/24"));
        List<BridgeRead.Listening> ports = read.offerable();
        assertEquals(List.of(5432, 6379, 8081), ports.stream().map(BridgeRead.Listening::port).toList());
        assertEquals("postgres", ports.get(0).program());
        assertTrue(ports.get(1).local());
        assertFalse(ports.get(2).local());
    }

    @Test
    void thePlanTakesWhatIsFreeOnBoth() {
        BridgeRead a = BridgeRead.parse(read("a", "10.97.0.241/24", "NET\twg-kubo0", "UDP\t51820"));
        BridgeRead b = BridgeRead.parse(read("b", "10.97.0.96/24", "CONF\twg-kubo1", "ADDR4\tx\t10.200.2.5/24"));
        BridgePlan plan = BridgePlan.plan("a", a, "a.example", List.of(), "b", b, "b.example", List.of(5432));
        assertNotNull(plan);
        assertEquals(3, plan.index());
        assertEquals("wg-kubo3", plan.iface());
        assertEquals("10.200.3.1", plan.a().tunnel());
        assertEquals("10.200.3.2", plan.b().tunnel());
        assertEquals(51823, plan.a().listen());
        // Each reaches the other on the network they share, not by the fallback.
        assertEquals("10.97.0.241", plan.a().address());
        assertEquals("10.97.0.96", plan.b().address());
    }

    @Test
    void withoutASharedNetworkTheFallbackIsUsed() {
        BridgeRead a = BridgeRead.parse(read("a", "10.1.0.5/24"));
        BridgeRead b = BridgeRead.parse(read("b", "192.168.7.9/24"));
        BridgePlan plan = BridgePlan.plan("a", a, "203.0.113.10", List.of(), "b", b, "198.51.100.4", List.of());
        assertEquals("203.0.113.10", plan.a().address());
        assertEquals("198.51.100.4", plan.b().address());
    }

    @Test
    void theConfHoldsNoPrivateKeyAndItsFirewallKeepsToTheOffers() {
        BridgeRead a = BridgeRead.parse(read("a", "10.97.0.241/24"));
        BridgeRead b = BridgeRead.parse(read("b", "10.97.0.96/24"));
        BridgePlan plan = BridgePlan.plan("test1", a, "", List.of(), "test2", b, "", List.of(5432));
        String confB = plan.conf(false, KEY_A, "2026-12-08T09:14:00Z");
        assertFalse(confB.contains("PrivateKey"));
        assertTrue(confB.contains("PostUp = wg set %i private-key /etc/wireguard/%i.key"));
        assertTrue(confB.contains("# kubo peer=test1"));
        assertTrue(confB.contains("# kubo offers=5432"));
        assertTrue(confB.contains("Address = 10.200.0.2/30"));
        assertTrue(confB.contains("Endpoint = 10.97.0.241:51820"));
        assertTrue(confB.contains("AllowedIPs = 10.200.0.1/32"));
        String nftB = plan.nft(false);
        assertTrue(nftB.contains("udp dport 51820 ip saddr != 10.97.0.241 drop"));
        assertTrue(nftB.contains("iifname \"wg-kubo0\" tcp dport { 5432 } accept"));
        assertTrue(nftB.endsWith("iifname \"wg-kubo0\" drop; }; }"));
        // The other side offers nothing: only ping and replies come in there.
        assertFalse(plan.nft(true).contains("tcp dport"));
        assertTrue(plan.writeScript(false, KEY_A, "now").contains("nft -c '"));
    }

    @Test
    void namesAndKeysThatAreNotWhatTheySeemAreRefused() {
        BridgeRead a = BridgeRead.parse(read("a", "10.97.0.241/24"));
        BridgeRead b = BridgeRead.parse(read("b", "10.97.0.96/24"));
        BridgePlan plan = BridgePlan.plan("a; rm -rf /", a, "", List.of(), "b", b, "", List.of());
        assertThrows(IllegalArgumentException.class, () -> plan.conf(true, "not a key", "now"));
        assertFalse(plan.conf(true, KEY_B, "now").contains("; rm"));
        assertThrows(IllegalArgumentException.class, () -> BridgeService.checked("wg0; reboot"));
        assertThrows(IllegalArgumentException.class, () -> BridgeService.host("$(reboot)"));
        assertEquals("wg-kubo12", BridgeService.checked("wg-kubo12"));
    }

    @Test
    void nothingFreeGivesNoPlan() {
        StringBuilder taken = new StringBuilder();
        for (int n = 0; n < 200; n++) {
            taken.append("NET\twg-kubo").append(n).append('\n');
        }
        BridgeRead a = BridgeRead.parse(taken + read("a", "10.0.0.1/24"));
        BridgeRead b = BridgeRead.parse(read("b", "10.0.0.2/24"));
        assertNull(BridgePlan.plan("a", a, "", List.of(), "b", b, "", List.of()));
    }
}
