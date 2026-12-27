package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.LogDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LogCommandsTest {

    private static final String ID = "ab".repeat(32);

    @Test
    void aDayIsReadFromItsCounts() {
        LogDigest day = LogCommands.parse("""
                n|120|7|2026-12-20T10:01:00Z|2026-12-20T11:59:00.5Z
                b|2026-12-20T10:0|100|2
                b|2026-12-20T11:5|20|5
                g|5|2026-12-20T11:50:00Z|2026-12-20T11:59:00Z|{"level":"error","msg":"no answer of \\"db\\""}
                nonsense|x
                """);
        assertEquals(120, day.lines());
        assertEquals(7, day.errors());
        assertEquals(Instant.parse("2026-12-20T10:01:00Z"), day.from());
        assertEquals(new LogDigest.Slot(Instant.parse("2026-12-20T11:50:00Z"), 20, 5), day.slots().get(1));
        assertEquals("no answer of \"db\"", day.echoes().get(0).sample());
        assertEquals("", day.said());
    }

    @Test
    void whatDockerRefusesIsSaid() {
        LogDigest none = LogCommands.parse("n|0|0||\nx|Error response from daemon: configured logging driver does not support reading\n");
        assertEquals("Error response from daemon: configured logging driver does not support reading", none.said());
        assertNull(none.from());
    }

    @Test
    void theLineThatTellsTheMostIsAnError() {
        assertEquals("Error: cannot find module", LogCommands.telling(List.of("starting", "Error: cannot find module", "bye", "")));
        assertEquals("bye", LogCommands.telling(List.of("starting", "bye", " ")));
        assertEquals("", LogCommands.telling(List.of()));
        assertEquals(Map.of("aa", "panic: no space", "bb", "ready"),
                LogCommands.parseWords("@@aa\nup\npanic: no space\ngoroutine 1\n@@bb\nready\n@@cc\n"));
    }

    @Test
    void coloursAndMachineLinesAreLeftOut() {
        assertEquals("listening on 80", LogCommands.said("\u001b[32mlistening on 80\u001b[0m"));
        assertEquals("cannot open", LogCommands.said("{\"level\":50,\"time\":1,\"msg\":\"cannot open\"}"));
        assertEquals("{\"level\":50}", LogCommands.said("{\"level\":50}"));
    }

    @Test
    void onlyALogOfDockersIsEmptied() {
        String path = "/var/lib/docker/containers/" + ID + "/" + ID + "-json.log";
        assertTrue(LogCommands.empty(path).contains(path));
        for (String other : List.of("/etc/passwd", "/var/lib/docker/containers/" + ID + "/config.v2.json", "", path + "; rm -rf /",
                "/var/lib/docker/containers/../" + ID + "/" + ID + "-json.log\n")) {
            assertThrows(IllegalArgumentException.class, () -> LogCommands.empty(other), other);
        }
    }

    @Test
    void tenMinutesOfSeveralAreAskedByName() {
        Map<String, String> one = Map.of(ID, "a'pi");
        String asked = LogCommands.between(one, Instant.parse("2026-12-20T10:00:00Z"), Instant.parse("2026-12-20T10:10:00Z"), 50);
        assertTrue(asked.contains("--since '2026-12-20T10:00:00Z'") || asked.contains("--since 2026-12-20T10:00:00Z"), asked);
        assertTrue(asked.contains("| head -n 50 ") && !asked.contains("a'pi"), asked);
        assertTrue(LogCommands.whole(one).endsWith(" 2>&1") && !LogCommands.whole(one).contains("sed"));
    }

    @Test
    void aDayIsToldInParts() {
        Instant noon = Instant.parse("2026-12-20T12:00:00Z");
        LogDigest day = new LogDigest(null, null, 12, 3, List.of(new LogDigest.Slot(noon.minusSeconds(86_400 - 600), 5, 0),
                new LogDigest.Slot(noon, 7, 3), new LogDigest.Slot(noon.minusSeconds(200_000), 9, 9)), List.of(), "");
        int[][] told = day.day(noon, 24);
        int[] lines = new int[24];
        lines[0] = 5;
        lines[23] = 7;
        int[] errors = new int[24];
        errors[23] = 3;
        assertArrayEquals(lines, told[0]);
        assertArrayEquals(errors, told[1]);
    }

    @Test
    void twoLogsAreToldAsOne() {
        Instant ten = Instant.parse("2026-12-20T10:00:00Z");
        LogDigest a = new LogDigest(ten, ten.plusSeconds(60), 2, 1, List.of(new LogDigest.Slot(ten, 2, 1)),
                List.of(new LogDigest.Echo(1, ten, ten, "a")), "");
        LogDigest b = new LogDigest(ten.minusSeconds(5), ten.plusSeconds(90), 4, 3, List.of(new LogDigest.Slot(ten, 4, 3)),
                List.of(new LogDigest.Echo(3, ten, ten, "b")), "not read");
        LogDigest both = a.with(b);
        assertEquals(6, both.lines());
        assertEquals(List.of(new LogDigest.Slot(ten, 6, 4)), both.slots());
        assertEquals("b", both.echoes().get(0).sample());
        assertEquals(ten.minusSeconds(5), both.from());
        assertEquals(ten.plusSeconds(90), both.to());
        assertEquals("not read", both.said());
        assertEquals(a, a.with(LogDigest.EMPTY));
    }
}
