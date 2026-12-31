package com.kubo.model.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.FirewallDoors.Entry;
import com.kubo.network.FirewallCommands;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A rule bound to one interface is about those who come by it, and says nothing of the others. */
class FirewallRuleTest {

    private static Firewall ufw(String... rules) {
        return FirewallCommands.parseUfw("default via 203.0.113.1 dev eth0 proto dhcp src 203.0.113.10 metric 100\nStatus: active\n"
                + "Default: deny (incoming), allow (outgoing), disabled (routed)\n\n" + String.join("\n", rules) + "\n");
    }

    private static Entry entry(Firewall wall, int port) {
        return FirewallDoors.of(wall, wall.rules(), true, List.of()).doors().stream().filter(door -> door.port() == port).findFirst().orElseThrow()
                .entry();
    }

    @Test
    @DisplayName("5432 on wg0 opens nothing to the internet, 443 on eth0 does: it is by eth0 that everybody comes")
    void bound() {
        Firewall wall = ufw("[ 1] 5432/tcp on wg0             ALLOW IN    Anywhere", "[ 2] 443/tcp on eth0             ALLOW IN    Anywhere",
                "[ 3] 5432/tcp (v6) on wg0        ALLOW IN    Anywhere (v6)");

        assertTrue(wall.blocks(5432));
        assertEquals(List.of("wg0"), wall.trusted(5432).stream().map(FirewallRule::whom).toList());
        assertEquals(Entry.SOME, entry(wall, 5432));
        assertFalse(wall.blocks(443));
        assertTrue(wall.trusted(443).isEmpty());
        assertEquals(List.of(5432), wall.rules().get(0).ports(), "the 0 of wg0 is no port");
        assertEquals(List.of(443), wall.rules().get(1).ports());
        assertEquals(List.of(443), new NetworkMap(wall, List.of(), List.of(), List.of(), List.of(), List.of()).openPorts(),
                "what is counted as open is open to everybody");
    }

    @Test
    @DisplayName("when the server does not say by where one comes, the name of the interface tells")
    void named() {
        assertTrue(new FirewallRule(1, "5432/tcp on tailscale0", FirewallRule.Action.ALLOW, "Anywhere", false, List.of(5432)).trusts(5432));
        assertTrue(new FirewallRule(1, "5432/tcp on ens3", FirewallRule.Action.ALLOW, "Anywhere", false, List.of(5432)).opensToTheWorld(5432));
    }

    @Test
    @DisplayName("a rule for some does not hide the one for everybody that comes after it")
    void hidden() {
        Firewall wall = ufw("[ 1] 22/tcp                      ALLOW IN    203.0.113.9", "[ 2] 22/tcp                      ALLOW IN    Anywhere",
                "[ 3] 8080/tcp on docker0         ALLOW IN    Anywhere", "[ 4] 8080/tcp                    DENY IN     Anywhere",
                "[ 5] 8080/tcp                    ALLOW IN    Anywhere");
        assertFalse(wall.blocks(22));
        assertTrue(wall.blocks(8080), "the first one about everybody decides");
        assertEquals(2, wall.ruleFor(22).orElseThrow().index());
        assertEquals(Entry.OPEN, entry(wall, 22));
        assertEquals(Entry.SOME, entry(wall, 8080));
    }

    @Test
    @DisplayName("what goes out, or through, opens no port")
    void ways() {
        Firewall wall = ufw("[ 1] 53/udp                      ALLOW OUT   Anywhere (out)",
                "[ 2] 80/tcp on wg0               ALLOW FWD   Anywhere on eth0",
                "[ 3] 22/tcp                      ALLOW IN    Anywhere");
        assertTrue(wall.blocks(53));
        assertTrue(wall.blocks(80));
        assertEquals(List.of(22), FirewallDoors.of(wall, wall.rules(), true, List.of()).doors().stream().map(FirewallDoors.Door::port).toList());
    }

    @Test
    @DisplayName("a rule about every port opens them all, one Kubo does not know the ports of opens none")
    void everything() {
        assertFalse(ufw("[ 1] Anywhere                    ALLOW IN    Anywhere").blocks(9999));
        assertTrue(ufw("[ 1] Plex                        ALLOW IN    Anywhere").blocks(9999));
        Firewall some = ufw("[ 1] Anywhere                    ALLOW IN    192.168.1.0/24", "[ 2] Anywhere on wg0             ALLOW IN    Anywhere");
        assertTrue(some.blocks(9999));
        assertEquals(List.of("192.168.1.0/24", "wg0"), FirewallDoors.of(some, some.rules(), true, List.of()).rest().from());
        assertFalse(ufw("[ 1] 30000:40000/tcp             ALLOW IN    Anywhere").blocks(32400), "a range too wide to be listed still holds it");
    }

    @Test
    @DisplayName("deleting the rule of ssh leaves it to nobody when what is left is bound to an interface")
    void lockout() {
        Firewall wall = ufw("[ 1] 22/tcp                      ALLOW IN    Anywhere", "[ 2] 22/tcp on wg0               ALLOW IN    Anywhere");
        assertTrue(wall.ifDeleted(wall.grouped().get(0), 22).risky());
        assertFalse(wall.ifDeleted(wall.grouped().get(1), 22).risky());
    }

    @Test
    @DisplayName("the same for raw iptables and nftables: an address, or an interface, is not everybody")
    void raw() {
        Firewall old = FirewallCommands.parseIptables("default via 203.0.113.1 dev eth0\n-P INPUT DROP\n-A INPUT -i wg0 -p tcp -m tcp --dport 5432 -j ACCEPT\n"
                + "-A INPUT -s 10.0.0.0/8 -p tcp -m tcp --dport 6379 -j ACCEPT\n-A INPUT -i eth0 -p tcp -m tcp --dport 443 -j ACCEPT\n");
        assertTrue(old.blocks(5432) && old.blocks(6379));
        assertFalse(old.blocks(443));
        assertEquals(List.of("10.0.0.0/8"), old.trusted(6379).stream().map(FirewallRule::whom).toList());
        Firewall raw = FirewallCommands.parseNftables("""
                default via 203.0.113.1 dev eth0
                table inet filter {
                	chain input {
                		type filter hook input priority filter; policy drop;
                		iifname "wg0" tcp dport 5432 accept
                		ip saddr 10.0.0.0/8 tcp dport 6379 accept
                		tcp dport { 80, 443 } accept
                	}
                }
                """);
        assertTrue(raw.blocks(5432) && raw.blocks(6379));
        assertFalse(raw.blocks(443));
        assertEquals(List.of("wg0"), raw.trusted(5432).stream().map(FirewallRule::whom).toList());
    }
}
