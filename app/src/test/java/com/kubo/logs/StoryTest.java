package com.kubo.logs;

import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.logs.Story.Did;
import com.kubo.logs.Story.Head;
import com.kubo.logs.Story.Reads;
import com.kubo.logs.Story.Row;
import com.kubo.logs.Story.Silent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StoryTest {

    private static final Instant START = Instant.parse("2026-12-20T09:00:00Z");

    @TempDir
    Path temp;

    private static Command run(int second, String origin, String command, int exit) {
        return new Command(START.plusSeconds(second), origin, command, exit, 40, 10, exit == 0 ? "" : "no", false, false);
    }

    @Test
    void readingsAreFoldedBetweenWhatWasDone() {
        List<Row> rows = Story.of(List.of(run(1, "MONITOR", "cat /proc/stat", 0), run(2, "MONITOR", "cat /proc/stat", 0),
                run(3, "SERVICES", "systemctl restart nginx.service", 0), run(4, "MONITOR", "cat /proc/stat", 0)));
        assertEquals(3, rows.size());
        assertEquals(2, assertInstanceOf(Reads.class, rows.get(0)).runs().size());
        assertEquals("nginx.service", assertInstanceOf(Did.class, rows.get(1)).deed().object());
        assertEquals(1, assertInstanceOf(Reads.class, rows.get(2)).runs().size());
    }

    @Test
    void theSameThingDoneTwiceInARowIsOneLineUntilItEndsAnotherWay() {
        List<Row> rows = Story.of(List.of(run(1, "DOCKER", "docker restart shop-api", 0), run(2, "MONITOR", "cat /proc/stat", 0),
                run(3, "DOCKER", "docker restart shop-api", 0), run(4, "DOCKER", "docker restart shop-api", 1),
                run(1000, "DOCKER", "docker restart shop-api", 1)));
        List<Did> dids = rows.stream().filter(Did.class::isInstance).map(Did.class::cast).toList();
        assertEquals(List.of(2, 1, 1), dids.stream().map(one -> one.runs().size()).toList(), "failed is another line, and so is much later");
        assertEquals(1, dids.get(1).failures());
        assertEquals(5, rows.stream().mapToInt(row -> switch (row) {
            case Did did -> did.runs().size();
            case Reads reads -> reads.runs().size();
            case Silent silent -> silent.runs().size();
            case Head head -> 0;
        }).sum(), "nothing is lost");
    }

    @Test
    void noAnswerIsNeitherAReadingNorAFailure() {
        Command mute = run(5, "MONITOR", "cat /proc/stat", -1);
        List<Row> rows = Story.of(List.of(run(1, "MONITOR", "cat /proc/stat", 0), mute, run(9, "MONITOR", "cat /proc/stat", -1)));
        Silent silent = assertInstanceOf(Silent.class, rows.stream().filter(Silent.class::isInstance).findFirst().orElseThrow());
        assertEquals(Duration.ofMillis(4040), silent.length());
        assertFalse(Story.failed(mute));
        assertTrue(Story.failed(run(1, "SERVICES", "systemctl restart nginx", -1)), "what may not have been done is told");
        assertFalse(Story.failed(run(1, "FILES", "grep x y", 1)), "a reading that finds nothing did not fail");
    }

    @Test
    void whatWasTypedAlwaysHasItsLine() {
        Command typed = new Command(START, "USER", "ls -la", 0, 5, 5, "", false, true);
        assertInstanceOf(Did.class, Story.of(List.of(typed)).getFirst());
    }

    @Test
    void thingsAreCountedWithTheirFailures() {
        List<Story.Thing> things = Story.things(List.of(run(1, "SERVICES", "systemctl restart nginx.service", 0),
                run(2, "SERVICES", "systemctl reload nginx.service", 1), run(3, "DOCKER", "docker restart shop-api", 0)));
        assertEquals("nginx.service", things.getFirst().object());
        assertEquals(2, things.getFirst().runs().size());
        assertEquals(1, things.getFirst().failures());
        assertEquals(2, things.size());
    }

    @Test
    void theBookKnowsEverySessionAndLetsGoOfThem() throws IOException {
        var vault = SessionLogTest.vault(temp);
        List<Path> made = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Path file = vault.directory().resolve("00" + i + SessionLog.SUFFIX);
            Files.createDirectories(file.getParent());
            Instant start = START.minus(i * 20L, ChronoUnit.DAYS);
            try (SessionLog log = new SessionLog(file, vault, "alex@203.0.113.42:22", start)) {
                log.append(new com.kubo.command.CommandEntry(start.plusSeconds(1), "cat /proc/stat", false, 0, "", "", Duration.ofMillis(3)),
                        com.kubo.command.CommandService.Origin.MONITOR);
                log.append(new com.kubo.command.CommandEntry(start.plusSeconds(2), "systemctl restart nginx.service", true, i == 1 ? 1 : 0, "", "",
                        Duration.ofMillis(9)), com.kubo.command.CommandService.Origin.SERVICES);
            }
            made.add(file);
        }
        LogBook book = new LogBook(vault);
        book.list();
        assertEquals(made, book.listed().stream().map(SessionHistory.Listed::path).toList(), "the latest first");
        assertNull(book.digest(made.getFirst()), "not read yet");
        List<Integer> told = new ArrayList<>();
        book.read(told::add, () -> false);
        assertEquals(4, told.getLast());
        LogBook.Digest second = book.digest(made.get(1));
        assertEquals(2, second.commands());
        assertEquals(1, second.reads());
        assertEquals(1, second.failed());
        assertTrue(second.acts().getFirst().asRoot());
        assertEquals(made.subList(2, 4), book.before(START.minus(30, ChronoUnit.DAYS)));
        assertTrue(book.bytes(made) > 100);
        assertEquals(2, book.delete(book.before(START.minus(30, ChronoUnit.DAYS))));
        assertEquals(2, book.listed().size());
        assertFalse(Files.exists(made.get(3)));
        assertEquals(2, book.digests().size());
    }

    @Test
    void sessionsGivenAreToldLikeTheSealedOnes() throws IOException {
        LogBook book = LogBook.of(List.of(new Session(Path.of("a"), "t", START, List.of(run(1, "DOCKER", "docker restart shop-api", 0))),
                new Session(Path.of("b"), "t", START.plusSeconds(60), List.of())));
        book.list();
        book.read(any -> { }, () -> false);
        assertEquals(Path.of("b"), book.listed().getFirst().path());
        assertEquals(1, book.digest(Path.of("a")).acts().size());
    }
}
