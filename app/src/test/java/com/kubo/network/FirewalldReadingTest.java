package com.kubo.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallDoors;
import com.kubo.model.network.FirewallDoors.Entry;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.FirewallRule.Action;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The texts are those of firewalld 0.9, 1.3, 2.3 and 2.4, on Rocky and on Debian. */
class FirewalldReadingTest {

    /** A zone as firewalld prints it, with what the test is about. */
    static String zone(String title, String target, String links, String sources, String services, String ports, String... rich) {
        return title + "\n  target: " + target + "\n  ingress-priority: 0\n  icmp-block-inversion: no\n  interfaces: " + links + "\n  sources: "
                + sources
                + "\n  services: " + services + "\n  ports: " + ports + "\n  protocols: \n  forward: yes\n  masquerade: no\n  forward-ports: \n"
                + "  source-ports: \n  icmp-blocks: \n  rich rules: \n" + String.join("",
                List.of(rich).stream().map(one -> "\t" + one + "\n").toList()) + "\n";
    }

    static final String SERVICES = """
            @service ssh
            <port protocol="tcp" port="22"/>
            @service http3
            <port protocol="udp" port="443"/>
            @service dhcpv6-client
            <port protocol="udp" port="546"/>
            <destination ipv6="fe80::/64"/>
            @service samba-client
            <include service="netbios-ns"/>
            <port protocol="udp" port="138"/>
            @service netbios-ns
            <port protocol="udp" port="137"/>
            """;

    static Firewall read(String links, String... zones) {
        return FirewallCommands.parseFirewalld("default via 203.0.113.1 dev eth0 proto dhcp metric 100\n@links " + links
                + "\n@default public\nrunning\n---\n" + String.join("", zones) + SERVICES);
    }

    /** What Docker makes of it: a zone of its own that accepts everything, with a bridge for each of its networks. */
    static final String DOCKER = zone("docker (active)", "ACCEPT", "docker0 br-0ab4b6cfc742", "", "", "");

    private static Entry entry(Firewall wall, int port) {
        return FirewallDoors.of(wall, wall.rules(), true, List.of()).doors().stream().filter(door -> door.port() == port).findFirst().orElseThrow()
                .entry();
    }

    private static FirewallRule rule(Firewall wall, String to) {
        return wall.rules().stream().filter(one -> one.to().equals(to)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("what the zone of the internet lets in is open to everybody, what another one does is not")
    void zones() {
        Firewall wall = read("docker0 eth0 lo wg0", zone("internal (active)", "default", "wg0", "", "", "5432/tcp"),
                zone("public (default, active)", "default", "eth0", "", "ssh dhcpv6-client", "443/tcp"));

        assertTrue(wall.isEnforcing());
        assertFalse(wall.blocks(443));
        assertFalse(wall.blocks(22), "the ssh service stands for 22");
        assertTrue(wall.blocks(5432), "only those who come by wg0 are in this zone");
        assertEquals(List.of("wg0"), wall.trusted(5432).stream().map(FirewallRule::whom).toList());
        assertEquals(Entry.SOME, entry(wall, 5432));
        assertEquals("reject", wall.defaults().incoming());
        assertTrue(rule(wall, "dhcpv6-client").ports().isEmpty(), "nobody comes to it from further than the cable");
    }

    @Test
    @DisplayName("the zone of Docker lets its containers in everywhere, and nobody else")
    void docker() {
        Firewall wall = read("br-0ab4b6cfc742 docker0 eth0 lo veth12", DOCKER, zone("public (default, active)", "default", "", "", "ssh", ""));

        assertTrue(wall.blocks(5000));
        assertTrue(wall.trusted(5000).isEmpty(), "it does not name the port");
        FirewallDoors doors = FirewallDoors.of(wall, wall.rules(), true, List.of());
        assertFalse(doors.rest().open());
        assertEquals(List.of("docker"), doors.rest().from());
        assertEquals(List.of("eth0"), wall.zones().stream().filter(Firewall.Zone::outside).findFirst().orElseThrow().links(),
                "an interface nobody put in a zone is in the default one");
    }

    @Test
    @DisplayName("a zone that is for an address lets in this address alone")
    void sources() {
        Firewall wall = read("eth0 lo", zone("internal (active)", "default", "", "10.8.0.0/24", "ssh samba-client", "5432/tcp"),
                zone("trusted (active)", "ACCEPT", "", "192.168.1.4", "", ""), zone("public (active)", "default", "eth0", "", "", ""));

        assertTrue(wall.blocks(5432));
        assertTrue(wall.blocks(22));
        assertEquals(List.of("10.8.0.0/24"), wall.trusted(5432).stream().map(FirewallRule::whom).toList());
        assertEquals(List.of(137, 138), rule(wall, "samba-client").ports(), "with those of the service it is made of");
        assertEquals(List.of("192.168.1.4"), FirewallDoors.of(wall, wall.rules(), true, List.of()).rest().from());
    }

    @Test
    @DisplayName("when the internet comes by another zone than the default one, it is this one that counts")
    void facing() {
        Firewall wall = read("eth0 eth1 lo", zone("external (active)", "DROP", "eth0", "", "http3", "80/tcp"),
                zone("public (default)", "default", "", "", "ssh", "3306/tcp"));

        assertFalse(wall.blocks(80));
        assertTrue(wall.blocks(3306), "eth1 is in the default zone, the internet is not");
        assertEquals(List.of("eth1"), wall.trusted(3306).stream().map(FirewallRule::whom).toList());
        assertEquals("drop", wall.defaults().incoming());
        assertEquals("udp", rule(wall, "http3").place().protocol());
    }

    @Test
    @DisplayName("rich rules are read in the order firewalld asks them: their priority, what refuses, what lets in")
    void rich() {
        Firewall wall = read("eth0 lo", zone("public (default, active)", "default", "eth0", "", "ssh", "5000/tcp",
                "rule family=\"ipv4\" source address=\"203.0.113.9\" port port=\"6379\" protocol=\"tcp\" accept",
                "rule port port=\"5000\" protocol=\"tcp\" drop",
                "rule family=\"ipv4\" source address=\"198.51.100.7\" reject",
                "rule priority=\"-10\" family=\"ipv4\" source address=\"203.0.113.9\" port port=\"5000\" protocol=\"tcp\" accept",
                "rule service name=\"http3\" log prefix=\"h3\" level=\"info\" limit value=\"1/m\" accept limit value=\"5/m\"",
                "rule priority=\"5\" port port=\"7000\" protocol=\"tcp\" accept", "rule protocol value=\"esp\" accept",
                "rule family=\"ipv4\" masquerade",
                "rule family=\"ipv6\" port port=\"7001\" protocol=\"tcp\" accept"));

        assertTrue(wall.blocks(5000), "what refuses is asked before the port of the zone");
        assertEquals(Entry.SOME, entry(wall, 5000), "the address was given a priority");
        assertEquals(List.of("203.0.113.9"), wall.trusted(6379).stream().map(FirewallRule::whom).toList());
        assertEquals(Action.LIMIT, rule(wall, "http3").action());
        assertFalse(wall.blocks(7000));
        assertFalse(wall.blocks(7001));
        assertTrue(rule(wall, "7001/tcp").v6());
        FirewallRule shut = wall.rules().stream().filter(one -> one.source().equals("198.51.100.7")).findFirst().orElseThrow();
        assertTrue(shut.everything() && shut.action() == Action.REJECT);
        assertEquals(9, wall.rules().stream().filter(one -> !one.to().equals("ssh")).count(),
                "one that changes addresses says nothing of who comes in");
        assertEquals("rich-rule=rule port port=\"5000\" protocol=\"tcp\" drop", wall.ruleFor(5000).orElseThrow().place().element());
    }

    @Test
    @DisplayName("a port that leads elsewhere, a wide range, and a zone that accepts everything")
    void others() {
        String zone = zone("public (default, active)", "default", "eth0", "", "", "9000-9002/udp 20000-30000/tcp").replace("  forward-ports: \n",
                "  forward-ports: \n\tport=80:proto=tcp:toport=8080:toaddr=\n");
        Firewall wall = read("eth0 lo", zone);
        assertFalse(wall.blocks(80));
        assertEquals("80/tcp → 8080", wall.ruleFor(80).orElseThrow().to());
        assertEquals("forward-port=port=80:proto=tcp:toport=8080:toaddr=", wall.ruleFor(80).orElseThrow().place().element());
        assertFalse(wall.blocks(9001));
        assertFalse(wall.blocks(25565), "a range too wide to be listed still holds it");
        assertTrue(wall.blocks(30001));

        assertFalse(read("eth0", zone("public (default, active)", "ACCEPT", "eth0", "", "", "")).blocks(1234));
    }

    @Test
    @DisplayName("a policy somebody made for whoever comes is asked before the zones when it comes first")
    void policies() {
        String all = "default via 203.0.113.1 dev eth0\n@links eth0 lo\n@default public\nrunning\n---\n"
                + zone("public (default, active)", "default", "eth0", "", "ssh", "8080/tcp")
                + "@policies\nmine (active)\n  priority: -1\n  target: CONTINUE\n"
                + "  ingress-zones: ANY\n  egress-zones: HOST\n  services: \n  ports: 8443/tcp\n  rich rules: \n\trule port port=\"8080\" protocol=\"tcp\" reject\n\n"
                + "between (active)\n  priority: -1\n  target: ACCEPT\n  ingress-zones: ANY\n  egress-zones: docker\n  ports: 9999/tcp\n" + SERVICES;
        Firewall wall = FirewallCommands.parseFirewalld(all);
        assertFalse(wall.blocks(8443));
        assertTrue(wall.blocks(8080));
        assertTrue(wall.blocks(9999), "that one is about what goes to the containers");
    }

    @Test
    @DisplayName("without what is read around the zones, the default one is the one everybody comes by")
    void bare() {
        Firewall wall = FirewallCommands.parseFirewalld("running\n---\npublic\n  services: ssh wireguard\n  ports: 443/tcp\n");
        assertFalse(wall.blocks(443));
        assertFalse(wall.blocks(22));
        assertEquals("public", wall.zones().get(0).name());
    }
}
