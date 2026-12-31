package com.kubo.wiring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.FirewallCommands;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the server says of its networks, read: the answers are those of a real one, with other names. */
class WiringBookTest {

    private static final String SHOP = "9f1c2d3e4a5b6c7d8e9f0a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f";
    private static final String DB = "11aa22bb33cc44dd55ee66ff77aa88bb99cc00dd11ee22ff33aa44bb55cc66dd";

    private static final String READ = """
            @@who
            0
            @@nets
            [
             {"Name": "bridge", "Id": "aaaa1111bbbb2222", "Scope": "local", "Driver": "bridge", "EnableIPv6": false,
              "IPAM": {"Driver": "default", "Options": null, "Config": [{"Subnet": "172.17.0.0/16", "Gateway": "172.17.0.1"}]},
              "Internal": false, "Attachable": false, "Ingress": false, "Options": {"com.docker.network.bridge.name": "docker0"}, "Labels": {}},
             {"Name": "host", "Id": "bbbb", "Scope": "local", "Driver": "host", "IPAM": {"Config": null}, "Internal": false},
             {"Name": "none", "Id": "cccc", "Scope": "local", "Driver": "null", "IPAM": {"Config": null}, "Internal": false},
             {"Name": "shop_back", "Id": "ddddeeeeffff00001111", "Scope": "local", "Driver": "bridge", "EnableIPv6": true,
              "IPAM": {"Driver": "default", "Config": [{"Subnet": "fd00:1::/64"}, {"Subnet": "172.21.0.0/16", "Gateway": "172.21.0.1",
              "IPRange": "172.21.5.0/24", "AuxiliaryAddresses": {"printer": "172.21.0.9"}}]},
              "Internal": true, "Attachable": true, "Ingress": false, "Options": {},
              "Labels": {"com.docker.compose.network": "back", "com.docker.compose.project": "shop"}},
             {"Name": "ingress", "Id": "eeee", "Scope": "swarm", "Driver": "overlay", "Ingress": true, "IPAM": {"Config": null}}
            ]
            @@seats
            %s {"shop_back":{"IPAMConfig":{"IPv4Address":"172.21.0.44"},"Aliases":["shop-db-1","db","11aa22bb33cc"],"IPAddress":"172.21.0.44","GlobalIPv6Address":"fd00:1::2"}}
            @@ears
            812
            812 00000000:1538
            812 0100007F:1538
            812 0B00007F:9C41
            812 0100007F:0050
            812 00000000000000000000000001000000:0051
            @@routes
            172.17.0.0/16
            172.21.0.0/16
            10.8.0.0/24
            @@relay
            /usr/lib/systemd/systemd-socket-proxyd
            @@links
            shop_back 3306
            @@guard
            """.formatted(DB);

    private static final Cabling CABLING = WiringCommands.parse(READ);

    @Test
    void theNetworksAreReadWithAllThatMadeThem() {
        assertEquals(List.of("shop_back", "bridge"), CABLING.nets().stream().map(Net::name).toList(), "those of a stack first, Docker's own last");
        Net back = CABLING.nets().get(0);
        assertTrue(back.closed() && back.ours() && back.made().attachable() && back.made().six());
        assertEquals("172.21.0.0/16", back.range(), "the first of its ranges in IPv4");
        assertEquals("172.21.0.1", back.gate());
        assertEquals("br-ddddeeeeffff", back.made().bridge());
        assertEquals("shop", back.stack());
        assertEquals("back", back.key());
        assertEquals("172.21.5.0/24", back.made().ranges().get(1).part());
        assertEquals("docker0", CABLING.nets().get(1).made().bridge());
        assertTrue(CABLING.root());
        assertFalse(CABLING.guarded());
    }

    @Test
    void whoSitsWhereAndWhatItIsCalledThere() {
        var seat = CABLING.seats().get(DB).get(0);
        assertEquals("172.21.0.44", seat.address());
        assertTrue(seat.asked(), "this very address was asked for");
        assertEquals(List.of("shop-db-1", "db"), seat.aliases(), "without what Docker makes of its number");
    }

    @Test
    void theNetworkOneWasMadeOnIsRead() {
        var homes = WiringCommands.parse(READ + """
                @@homes
                1a false shop_back
                2b false ddddeeeeffff00
                3c true shop_back
                4d false default
                5e false container:11aa22bb33cc
                6f false old_front
                7a false none
                """).homes();
        assertEquals(java.util.Map.of("1a", "shop_back", "2b", "shop_back", "6f", "old_front"), homes,
                "by its name or by its number; one that goes when it ends is never started again, and one that is gone keeps its name");
    }

    @Test
    void whatAContainerListensOnIsReadFromTheKernel() {
        assertEquals(List.of(new Cabling.Ear(5432, false), new Cabling.Ear(80, true), new Cabling.Ear(81, true)), CABLING.ears().get(812),
                "on every address says more than on its own, and Docker's own answers for names are nobody's port");
    }

    @Test
    void whatIsNotAnAnswerIsNothing() {
        assertEquals(List.of(), WiringCommands.parse("").nets());
        assertEquals(List.of(), WiringCommands.parse("@@nets\npermission denied while trying to connect").nets());
        assertEquals(0, WiringCommands.parse("@@seats\n" + SHOP + " <no value>").seats().get(SHOP).size());
    }

    // The programs of the server

    private static Endpoint at(String address, int port, String program) {
        return new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, address, port, program), 700),
                new ServiceOwner(ServiceOwner.Kind.SYSTEM, program, "", program, 700), List.of(), Endpoint.Reach.OPEN);
    }

    private static Wiring read(String rules, Endpoint... all) {
        Firewall wall = FirewallCommands.parseUfw("Default: deny (incoming), allow (outgoing), disabled (routed)\nStatus: active\n\n"
                + "     To                         Action      From\n     --                         ------      ----\n" + rules);
        return WiringBook.of(new NetworkMap(wall, List.of(), List.of(all), List.of(), List.of(), List.of()), Yard.EMPTY, CABLING, "203.0.113.50",
                2222, Availability.USABLE);
    }

    private static Door only(String rules, String address, int port) {
        return read(rules, at(address, port, "one")).node("one").door(port, "tcp");
    }

    @Test
    void whoComesInIsWhatTheFirstRuleThatSpeaksOfItSays() {
        assertEquals(Who.WORLD, only("[ 1] 8443/tcp                   ALLOW IN    Anywhere\n", "0.0.0.0", 8443).who());
        assertEquals(Who.SHUT, only("[ 1] 22/tcp                     ALLOW IN    Anywhere\n", "0.0.0.0", 8443).who());
        assertEquals(Who.SHUT, only("[ 1] 8443/tcp                   DENY IN     Anywhere\n[ 2] 8443/tcp                   ALLOW IN    Anywhere\n",
                "0.0.0.0", 8443).who());
        assertEquals(Who.SHUT, only("[ 1] 8443/udp                   ALLOW IN    Anywhere\n", "0.0.0.0", 8443).who(), "the other protocol");
        Door some = only("[ 1] 5433/tcp                   ALLOW IN    10.8.0.0/24\n[ 2] 5433/tcp                   ALLOW IN    203.0.113.7\n",
                "0.0.0.0", 5433);
        assertEquals(Who.SOME, some.who());
        assertEquals(List.of("10.8.0.0/24", "203.0.113.7"), some.from());
    }

    @Test
    void aRuleForTheAddressesOfANetworkIsForThoseOnIt() {
        Door door = only("[ 1] 5433/tcp                   ALLOW IN    172.21.0.0/16              # kubo shop_back\n", "0.0.0.0", 5433);
        assertEquals(List.of("shop_back"), door.nets());
        assertEquals(Who.SHUT, door.who());
        Door wide = only("[ 1] 5433/tcp                   ALLOW IN    172.16.0.0/12\n", "0.0.0.0", 5433);
        assertEquals(List.of("shop_back", "bridge"), wide.nets());
        assertEquals(List.of("172.16.0.0/12"), wide.from());
        assertEquals(List.of("shop_back"), only("[ 1] 5433/tcp on br-ddddeeeeffff ALLOW IN    Anywhere\n", "0.0.0.0", 5433).nets());
    }

    /** Behind firewalld: a zone for Docker, one for those who come by a tunnel, and the one of the internet. */
    private static Door zoned(String docker, String ports, int port) {
        Firewall wall = FirewallCommands.parseFirewalld("default via 203.0.113.1 dev eth0\n@links br-ddddeeeeffff docker0 eth0 lo wg0\n@default public\n"
                + "running\n---\ndocker (active)\n  target: ACCEPT\n  interfaces: docker0 br-ddddeeeeffff\n  sources: \n  rich rules: \n" + docker
                + "\ninternal (active)\n  target: default\n  interfaces: wg0\n  sources: \n  ports: 5433/tcp\n"
                + "\npublic (default, active)\n  target: default\n  interfaces: eth0\n  sources: \n  ports: " + ports + "\n");
        return WiringBook.of(new NetworkMap(wall, List.of(), List.of(at("0.0.0.0", port, "one")), List.of(), List.of(), List.of()), Yard.EMPTY,
                CABLING,
                "203.0.113.50", 2222, Availability.USABLE).node("one").door(port, "tcp");
    }

    @Test
    void whoIsInTheZoneOfDockerIsNotTheInternet() {
        Door shut = zoned("", "2222/tcp", 8443);
        assertEquals(Who.SHUT, shut.who());
        assertEquals(List.of("shop_back", "bridge"), shut.nets(), "its zone accepts everything");
        assertEquals(List.of(), shut.from());
        Door kept = zoned("\trule family=\"ipv4\" source address=\"172.21.0.0/16\" port port=\"8443\" protocol=\"tcp\" drop\n", "8443/tcp", 8443);
        assertEquals(Who.WORLD, kept.who());
        assertEquals(List.of("bridge"), kept.nets(), "open to the internet, and shut to this one");
        Door tunnel = zoned("", "2222/tcp", 5433);
        assertEquals(Who.SOME, tunnel.who());
        assertEquals(List.of("wg0"), tunnel.from());
    }

    @Test
    void whatAnswersOnItsOwnAddressIsForTheServerAlone() {
        Door door = only("[ 1] 3307/tcp                   ALLOW IN    Anywhere\n", "127.0.0.1", 3307);
        assertEquals(Who.SERVER, door.who());
        assertTrue(door.within() && door.nets().isEmpty());
        assertEquals(List.of("shop_back"), only("", "127.0.0.1", 3306).nets(), "a relay of Kubo hands this one over");
        assertEquals(List.of("shop_back"), only("", "172.21.0.1", 9000).nets(), "on the address the server has there");
        Door lan = only("", "10.8.0.1", 9000);
        assertEquals(Who.AT, lan.who());
        assertEquals(List.of("10.8.0.1"), lan.from());
    }

    @Test
    void aRelayOfKuboIsNoProgram() {
        Wiring all = read("", at("127.0.0.1", 3306, "mariadb"), at("172.21.0.1", 3306, "systemd"));
        assertNull(all.node("systemd"));
        assertEquals(1, all.programs().size());
    }

    @Test
    void whatIsAroundIsKept() {
        Wiring all = read("", at("0.0.0.0", 2222, "sshd"));
        assertEquals(2222, all.site().ssh());
        assertEquals("203.0.113.50", all.site().from());
        assertTrue(all.site().taken().contains("10.8.0.0/24"), "a new network must not take the addresses of a tunnel");
        assertTrue(all.site().ports().contains("2222/tcp"));
        assertTrue(all.site().steers() && all.site().relays());
    }

    @Test
    void oneFirewallThatCannotBeReadSaysNothing() {
        Wiring all = WiringBook.of(new NetworkMap(Firewall.of(Firewall.Kind.UFW, Firewall.State.UNREADABLE), List.of(),
                List.of(at("0.0.0.0", 8443, "one"), at("127.0.0.1", 81, "two")), List.of(), List.of(), List.of()), Yard.EMPTY, CABLING, "", 22,
                Availability.USABLE);
        assertEquals(Who.UNKNOWN, all.node("one").door(8443, "tcp").who());
        assertEquals(Who.SERVER, all.node("two").door(81, "tcp").who(), "this one needs no rule to be known");
        assertFalse(all.site().steers());
        assertFalse(all.site().bare());
    }
}
