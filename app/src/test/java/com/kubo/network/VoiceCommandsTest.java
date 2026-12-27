package com.kubo.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.network.VoiceCommands.Box;
import com.kubo.network.VoiceCommands.Heard;
import com.kubo.network.VoiceCommands.Inner;
import com.kubo.network.VoiceCommands.Line;
import com.kubo.network.VoiceCommands.Over;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Listening to a few ports: one command, and what it prints. */
class VoiceCommandsTest {

    @Test
    void whatTheServerSaysOfItsOwnConnections() {
        Heard heard = VoiceCommands.parse("""
                @ 5123.42
                = 10.0.0.5:443 192.0.2.17:51234 48210 1200 350
                = 127.0.0.1:50112 127.0.0.1:6379 512 4096 0
                = [::ffff:10.0.0.5]:443 [2001:db8::17]:40000 - - -
                + 80 1312
                ~ in 443 192.0.2.17 0:2 14:1
                ~ in 80 * 3:400
                ~ out 5432 10.0.0.8 29:1
                """);
        assertEquals(5123.42, heard.at());
        assertEquals(List.of(new Line("10.0.0.5", 443, "192.0.2.17", 51234, 48210, 1200, 0.35),
                new Line("127.0.0.1", 50112, "127.0.0.1", 6379, 512, 4096, 0),
                new Line("10.0.0.5", 443, "2001:db8::17", 40000, -1, -1, -1)), heard.open());
        assertEquals(Map.of(80, 1312), heard.crowd());
        assertEquals(List.of(new Over(true, 443, "192.0.2.17", Map.of(0, 2, 14, 1)),
                new Over(true, 80, "*", Map.of(3, 400)), new Over(false, 5432, "10.0.0.8", Map.of(29, 1))), heard.over());
        assertEquals(List.of(), heard.boxes());
    }

    @Test
    void whatIsReadOfEachContainer() {
        Heard heard = VoiceCommands.parse("""
                @ 60.00
                & 5369 + 141822 9120
                * 5369 in 020012AC:18EB 040012AC:C1A2
                & 5561 - 90 -12
                * 5561 out 040012AC:C1A2 020012AC:18EB
                # 5561 443 900
                - 5561 out 6379 030012AC 0:5 1:5
                - 5561 in 6379 * 2:300
                """);
        assertEquals(Set.of(new Box(5369, true, 141822, 9120, List.of(new Inner(true, "172.18.0.2", 6379, "172.18.0.4",
                        49570)), Map.of(), List.of()),
                new Box(5561, false, 90, -12, List.of(new Inner(false, "172.18.0.4", 49570, "172.18.0.2", 6379)),
                        Map.of(443, 900), List.of(new Over(false, 6379, "172.18.0.3", Map.of(0, 5, 1, 5)),
                        new Over(true, 6379, "*", Map.of(2, 300))))), Set.copyOf(heard.boxes()));
        assertEquals(List.of(6379, 6379), heard.boxes().stream().flatMap(box -> box.open().stream()).map(Inner::port)
                .toList(), "the port of whichever answers, from either end");
    }

    @Test
    void aLineInAnotherShapeIsLeftOutAndTheOthersAreNot() {
        Heard heard = VoiceCommands.parse("""
                @
                = 10.0.0.5:443
                = nonsense 192.0.2.17:51234 1 2 3
                & five + 1 2
                * 5369 in 020012AC 040012AC:C1A2
                ~ in 443 192.0.2.17 often
                = 10.0.0.5:22 192.0.2.17:51234 1 2 3000
                """);
        assertEquals(-1, heard.at());
        assertEquals(List.of(new Line("10.0.0.5", 22, "192.0.2.17", 51234, 1, 2, 3)), heard.open());
        assertEquals(List.of(), heard.over());
        assertEquals(new Heard(-1, List.of(), Map.of(), List.of(), List.of()), VoiceCommands.parse(null));
        assertEquals(new Heard(-1, List.of(), Map.of(), List.of(), List.of()), VoiceCommands.parse(""));
    }

    @Test
    void onlyWhatIsListenedToIsAskedFor() {
        String server = VoiceCommands.listen(Set.of(443, 80), Set.of());
        assertTrue(server.contains("'( sport = :80 or dport = :80 or sport = :443 or dport = :443 )'"));
        assertFalse(server.contains("/proc/$p"));
        String boxes = VoiceCommands.listen(Set.of(), Set.of(5561, 5369));
        assertFalse(boxes.contains("ss -"));
        assertTrue(boxes.contains("for p in 5369 5561;"));
        for (String command : List.of(server, boxes)) {
            assertFalse(command.contains("sudo"), "any account may");
            assertTrue(command.lines().noneMatch(line -> line.stripTrailing().endsWith("&")), "nothing is left running");
        }
    }
}
