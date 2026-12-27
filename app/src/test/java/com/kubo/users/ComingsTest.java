package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.kubo.model.users.Comings;
import com.kubo.model.users.RootAct;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** What is said of two weeks when the logs held more than is read. */
class ComingsTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:24:30Z");

    private static String log(int lines) {
        return IntStream.range(0, lines).mapToObj(i -> (NOW.getEpochSecond() - (lines - i) * 60L)
                + ".000000 shop-1 sshd[" + (1000 + i) + "]: Invalid user admin from 192.0.2.9 port " + (20000 + i % 40000)).collect(Collectors
                .joining("\n"));
    }

    @Test
    @DisplayName("a log with as many lines as are read may have had more: it is told from when it was")
    void cutLogsSayFromWhen() {
        assertNull(UserCommands.since(log(UserCommands.MOST_SIGN_INS - 1), NOW, ZoneOffset.UTC));
        assertEquals(NOW.minusSeconds(UserCommands.MOST_SIGN_INS * 60L), UserCommands.since(log(UserCommands.MOST_SIGN_INS), NOW, ZoneOffset.UTC));
        assertNull(UserCommands.since("", NOW, ZoneOffset.UTC));
    }

    @Test
    void soIsWhatWasAskedOfRoot() {
        assertNull(asked(Comings.MOST_ACTS - 1).actsSince());
        assertEquals(NOW.minusSeconds(Comings.MOST_ACTS - 1), asked(Comings.MOST_ACTS).actsSince());
    }

    private static Comings asked(int times) {
        List<RootAct> acts = IntStream.range(0, times).mapToObj(i -> new RootAct(NOW.minusSeconds(i), "alex", "root", "/usr/bin/id", "/", RootAct
                .Outcome.RAN, false)).toList();
        return new Comings(List.of(), acts, true, Map.of(), 1000);
    }
}
