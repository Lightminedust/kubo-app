package com.kubo.network;

import com.kubo.model.network.Connection;
import com.kubo.model.network.ConnectionSketch;
import com.kubo.model.network.Conversation;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.network.Naming;
import com.kubo.model.server.ListeningPort.Protocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The connections as drawn: callers on the left, calls on the right, and a call between two programs of the server
 * kept inside it, once.
 */
class ConnectionSketchTest {

    private static List<Conversation> conversations() {
        List<Connection> connections = new ArrayList<>();
        // Someone on SSH.
        connections.add(new Connection(Protocol.TCP, "203.0.113.10", 22, "198.51.100.7", 51234, "sshd-session",
                10, true));
        // node calling a database on the internet, ten sockets on one address and eight on another.
        for (int i = 0; i < 18; i++) {
            connections.add(new Connection(Protocol.TCP, "203.0.113.10", 47000 + i,
                    i < 10 ? "198.51.100.24" : "198.51.100.11", 27017, "node", 20, false));
        }
        // node calling Redis through Docker's proxy: each socket seen from both ends.
        for (int i = 0; i < 4; i++) {
            connections.add(new Connection(Protocol.TCP, "127.0.0.1", 44210 + i, "127.0.0.1", 6379, "node", 20,
                    false));
            connections.add(new Connection(Protocol.TCP, "127.0.0.1", 6379, "127.0.0.1", 44210 + i,
                    "docker-proxy", 30, true));
            connections.add(new Connection(Protocol.TCP, "172.19.0.1", 55000 + i, "172.19.0.2", 6379,
                    "docker-proxy", 30, false));
        }
        Identity identity = new Identity(List.of(
                new Link("eth0", "UP", "", 1500, List.of(new Link.Address("203.0.113.10", 24, false))),
                new Link("br-6c0ba91b6845", "UP", "", 1500, List.of(new Link.Address("172.19.0.1", 16, false)))),
                List.of(), null, "203.0.113.10");
        return Conversation.group(connections, Naming.of(identity, List.of()));
    }

    @Test
    @DisplayName("a call between two programs of the server is one link inside it, not two lines about itself")
    void localCallIsOneLink() {
        ConnectionSketch sketch = ConnectionSketch.of(conversations());

        assertEquals(1, sketch.locals().size());
        ConnectionSketch.Local local = sketch.locals().get(0);
        assertEquals("node", local.from());
        assertEquals("docker-proxy", local.to());
        assertEquals(6379, local.port());
        assertEquals(4, local.count());
        assertTrue(sketch.callers().stream().noneMatch(party -> party.address().equals("127.0.0.1")));
        assertTrue(sketch.called().stream().noneMatch(party -> party.address().equals("127.0.0.1")));
    }

    @Test
    @DisplayName("the internet's callers first, and a program drawn right under the one that calls it")
    void order() {
        ConnectionSketch sketch = ConnectionSketch.of(conversations());

        assertEquals(List.of("sshd-session", "node", "docker-proxy"), sketch.programs());
        assertEquals("198.51.100.7", sketch.callers().get(0).address());
        assertEquals(List.of(22), sketch.portsIn("sshd-session"));
        assertEquals(List.of(27017), sketch.portsOut("node"));
        assertEquals(List.of("198.51.100.24", "198.51.100.11"), sketch.called().stream()
                .filter(party -> party.program().equals("node")).map(ConnectionSketch.Party::address).toList(),
                "the busiest first");
        assertEquals(List.of(6379), sketch.portsOut("docker-proxy"), "the container it forwards to");
    }

    @Test
    @DisplayName("nothing to draw when nothing is connected")
    void empty() {
        assertTrue(ConnectionSketch.of(List.of()).empty());
    }
}
