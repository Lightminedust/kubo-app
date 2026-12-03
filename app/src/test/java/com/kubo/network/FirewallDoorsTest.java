package com.kubo.network;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallDoors;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.server.ListeningPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The firewall as doors: one per port, how the internet meets it, and what answers behind it.
 */
class FirewallDoorsTest {

    /** A real server's rules: SSH let in twice, the web three times, 3080 refused, each rule written per family. */
    private static final String UFW = String.join("\n",
            "Default: deny (incoming), allow (outgoing), disabled (routed)",
            "Status: active",
            "[ 1] OpenSSH                    ALLOW IN    Anywhere",
            "[ 2] 80                         ALLOW IN    Anywhere",
            "[ 3] 443                        ALLOW IN    Anywhere",
            "[ 4] Nginx Full                 ALLOW IN    Anywhere",
            "[ 5] 3080                       DENY IN     Anywhere",
            "[ 6] 22/tcp                     ALLOW IN    Anywhere",
            "[ 7] OpenSSH (v6)               ALLOW IN    Anywhere (v6)",
            "[ 8] 80 (v6)                    ALLOW IN    Anywhere (v6)",
            "[ 9] 443 (v6)                   ALLOW IN    Anywhere (v6)",
            "[10] Nginx Full (v6)            ALLOW IN    Anywhere (v6)",
            "[11] 3080 (v6)                  DENY IN     Anywhere (v6)");

    private static ListeningSocket socket(String address, int port, String process) {
        return new ListeningSocket(new ListeningPort(ListeningPort.Protocol.TCP, address, port, process), 100);
    }

    private static List<Endpoint> listening(Firewall firewall) {
        DockerContainer mongo = new DockerContainer("m1", "mongodb_gemmie", "mongo:7", ContainerState.RUNNING,
                Health.NONE, "Up", "", "", List.of(PortMapping.published("0.0.0.0", 27017, 27017, "tcp")), null);
        return NetworkService.correlate(List.of(
                socket("0.0.0.0", 22, "sshd"), socket("[::]", 22, "sshd"),
                socket("0.0.0.0", 80, "nginx"), socket("0.0.0.0", 443, "nginx"),
                socket("0.0.0.0", 27017, "docker-proxy"),
                socket("0.0.0.0", 5432, "postgres"),
                socket("127.0.0.1", 3000, "node")), List.of(), List.of(mongo), List.of(), firewall);
    }

    private static FirewallDoors.Door door(FirewallDoors doors, int port) {
        return doors.doors().stream().filter(door -> door.port() == port).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("eleven rules and seven sockets are six doors, each with what answers behind it")
    void doors() {
        Firewall firewall = FirewallCommands.parseUfw(UFW);
        FirewallDoors doors = FirewallDoors.of(firewall, firewall.rules(), true, listening(firewall));

        assertEquals(List.of(22, 80, 443, 3080, 5432, 27017),
                doors.doors().stream().map(FirewallDoors.Door::port).toList(), "loopback is no door");

        FirewallDoors.Door ssh = door(doors, 22);
        assertEquals(FirewallDoors.Entry.OPEN, ssh.entry());
        assertEquals(List.of("OpenSSH", "22/tcp"), ssh.rules(), "both rules that let it in, once each");
        assertEquals("sshd", ssh.holder());
        assertEquals(List.of("80", "Nginx Full"), door(doors, 80).rules());

        FirewallDoors.Door refused = door(doors, 3080);
        assertEquals(FirewallDoors.Entry.REFUSED, refused.entry());
        assertFalse(refused.listens(), "nothing answers behind it");

        assertEquals(FirewallDoors.Entry.WALLED, door(doors, 5432).entry(), "no rule: the default keeps it out");

        FirewallDoors.Door mongo = door(doors, 27017);
        assertEquals(FirewallDoors.Entry.AROUND, mongo.entry(), "Docker publishes it past the wall");
        assertTrue(mongo.container());
        assertTrue(mongo.sensitive());
        assertTrue(mongo.letsIn());

        assertFalse(doors.rest().open());
    }

    @Test
    @DisplayName("a door for some addresses, the first rule deciding, and loopback behind an open door")
    void someAndFirstMatch() {
        Firewall firewall = FirewallCommands.parseUfw(String.join("\n",
                "Status: active",
                "[ 1] 5432/tcp                   ALLOW IN    203.0.113.9",
                "[ 2] 22/tcp                     DENY IN     198.51.100.4",
                "[ 3] 22/tcp                     ALLOW IN    Anywhere",
                "[ 4] 8080/tcp                   ALLOW IN    Anywhere",
                "[ 5] Anywhere                   ALLOW IN    10.8.0.0/24"));
        List<Endpoint> endpoints = NetworkService.correlate(List.of(socket("127.0.0.1", 8080, "node")), List.of(),
                List.of(), List.of(), firewall);

        FirewallDoors doors = FirewallDoors.of(firewall, firewall.rules(), true, endpoints);

        FirewallDoors.Door postgres = door(doors, 5432);
        assertEquals(FirewallDoors.Entry.SOME, postgres.entry());
        assertEquals(List.of("203.0.113.9"), postgres.from());
        assertEquals(FirewallDoors.Entry.OPEN, door(doors, 22).entry());
        FirewallDoors.Door local = door(doors, 8080);
        assertTrue(local.listens());
        assertTrue(local.localOnly(), "the door is open, but only loopback answers");
        assertEquals(List.of("10.8.0.0/24"), doors.rest().from(), "a rule naming no port lets one network in");
    }

    @Test
    @DisplayName("switched off, every door is open")
    void off() {
        Firewall firewall = FirewallCommands.parseUfw(UFW);
        FirewallDoors doors = FirewallDoors.of(firewall, firewall.rules(), false, listening(firewall));

        assertTrue(doors.doors().stream().allMatch(door -> door.entry() == FirewallDoors.Entry.OPEN));
        assertTrue(doors.rest().open());
    }
}
