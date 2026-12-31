package com.kubo.network;

import com.kubo.model.network.Connection;
import com.kubo.network.TalkCommands.Box;
import com.kubo.network.TalkCommands.Line;
import com.kubo.network.TalkCommands.Read;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who talks to whom, as the server prints it: its connections, its processes, then each container. */
class TalkCommandsTest {

    @Test
    void readsTheConnectionsTheProcessesAndTheContainers() {
        Read read = TalkCommands.parse("""
                tcp   0  0  10.0.0.5:22       192.0.2.9:51234  users:(("sshd",pid=8213,fd=5))
                tcp   0  0  127.0.0.1:48212   127.0.0.1:6379   users:(("node",pid=2201,fd=23))
                @@kin
                   2201    900
                   8213    812
                @@boxes
                @/shop-mongo#5369|172.18.0.2|172.19.0.5
                held 6989 A1B2
                in 6989 030012AC 4
                @/shop-worker#5561|172.18.0.3
                out 6989 020012AC 4
                out 01BB 500200C0 0
                @/shop-idle|172.18.0.4
                held
                """, Set.of(22, 6379));

        assertEquals(List.of(22, 6379), read.connections().stream().map(Connection::servicePort).toList());
        assertTrue(read.connections().get(0).inbound());
        assertEquals(Map.of(2201, 900, 8213, 812), read.parents());
        assertEquals(List.of(
                new Box("shop-mongo", 5369, List.of("172.18.0.2", "172.19.0.5"),
                        List.of(new Line(true, 27017, "172.18.0.3", 4)), Set.of(27017, 41394)),
                new Box("shop-worker", 5561, List.of("172.18.0.3"), List.of(new Line(false, 27017, "172.18.0.2", 4),
                        new Line(false, 443, "192.0.2.80", 0))),
                new Box("shop-idle", 0, List.of("172.18.0.4"), List.of(), Set.of())), read.boxes());
    }

    @Test
    void withoutTheLeaveOfDockerOrRootThereIsLessAndNothingBreaks() {
        Read read = TalkCommands.parse("""
                tcp   0  0  10.0.0.5:443   192.0.2.9:51234
                @@kin
                2201 900
                @@boxes
                """, Set.of(443));
        assertEquals(1, read.connections().size());
        assertEquals("", read.connections().get(0).process());
        assertEquals(List.of(), read.boxes());

        assertEquals(new Read(List.of(), Map.of(), List.of()), TalkCommands.parse(null, Set.of()));
        assertEquals(new Read(List.of(), Map.of(), List.of()), TalkCommands.parse("", Set.of()));
        assertEquals(1, TalkCommands.parse("tcp 0 0 10.0.0.5:443 192.0.2.9:51234", Set.of(443)).connections().size(),
                "a server whose shell stopped there");
    }

    @Test
    void aContainerOnNoNetworkYetHasNoAddress() {
        // Newer versions of Docker print these words where older ones print nothing.
        Read read = TalkCommands.parse("""
                @@kin
                @@boxes
                @/shop-new|invalid IP
                @/shop-old|
                @/shop-six|172.18.0.9|fd00:db8::9
                not a line this reads
                in zz 030012AC 1
                """, Set.of());
        assertEquals(List.of(new Box("shop-new", List.of(), List.of()), new Box("shop-old", List.of(), List.of()),
                new Box("shop-six", List.of("172.18.0.9", "fd00:db8::9"), List.of())), read.boxes());
    }

    @Test
    void addressesAreReadTheWayTheKernelWritesThem() {
        assertEquals("127.0.0.1", TalkCommands.address("0100007F"));
        assertEquals("172.18.0.3", TalkCommands.address("030012AC"));
        assertEquals("172.18.0.3", TalkCommands.address("0000000000000000FFFF0000030012AC"),
                "IPv4 on a socket that takes both");
        assertEquals("2001:db8::1", TalkCommands.address("B80D0120000000000000000001000000"));
        assertEquals("::1", TalkCommands.address("00000000000000000000000001000000"));
        assertEquals("2001:db8:0:1:1:1:1:1", TalkCommands.address("B80D0120010000000100010001000100"),
                "one group of zeros alone is written");
        assertThrows(NumberFormatException.class, () -> TalkCommands.address("0100"));
        assertThrows(NumberFormatException.class, () -> TalkCommands.address("not an address"));
    }

    @Test
    void theScriptOnlyReads() {
        for (String word : List.of("rm ", "kill", "docker exec", "docker stop", "sudo", "apt", "> /", ">> ")) {
            assertTrue(!TalkCommands.READ.contains(word), word);
        }
    }
}
