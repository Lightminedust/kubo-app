package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The small words and figures of the Docker screen, and how its logs are put together. */
class BoxWordsTest {

    @BeforeEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    @Test
    void aPasswordInACommandIsHidden() {
        assertEquals("redis-server --requirepass ••••••  --port 6379", BoxWords.masked("redis-server --requirepass s3cr3t  --port 6379"));
        assertEquals("run --token=••••••", BoxWords.masked("run --token=abc"));
        assertEquals("serve --token-file /run/x --verbose", BoxWords.masked("serve --token-file /run/x --verbose"));
        assertEquals("node server.js", BoxWords.masked("node server.js"));
    }

    @Test
    void aNameIsSaidOnce() {
        assertEquals("shop web", BoxWords.whole("shop", "web"));
        assertEquals("kuma", BoxWords.whole("kuma", "kuma"));
        assertEquals("portainer", BoxWords.whole("", "portainer"));
    }

    @Test
    void sizesAreReadAsPeopleWriteThem() {
        Map.of("512 MB", 512.0 * 1048576, "1.5g", 1.5 * 1073741824, "2 Go", 2.0 * 1073741824, "300", 300.0 * 1048576, "0,5 g", 536870912.0, "64k",
                65536.0)
                .forEach((said, bytes) -> assertEquals(bytes, LimitSheet.size(said), said));
        for (String other : List.of("", "a lot", "0", "-5", "12 apples", "9999999 t")) {
            assertNull(LimitSheet.size(other), other);
        }
    }

    @Test
    void theLinesOfSeveralAreInTheOrderTheyWereWritten() {
        List<JournalEntry> all = StackLog.merge("""
                web 2026-12-20T10:00:03.000000000Z GET / 200
                web 2026-12-20T10:00:05.000000000Z GET /a 200
                db 2026-12-20T10:00:04.000000000Z ready to accept connections
                db 2026-12-20T10:00:06.000000000Z
                something else
                """);
        assertEquals(List.of("web", "db", "web"), all.stream().map(JournalEntry::process).toList());
        assertEquals("ready to accept connections", all.get(1).message());
        assertEquals(Instant.parse("2026-12-20T10:00:03Z"),
                StackLog.first("web 2026-12-20T10:00:03.000000000Z a\ndb 2026-12-20T10:00:04.000000000Z b"));
        assertNull(StackLog.first("Error response from daemon"));
        String here = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.parse("2026-12-20T10:00:03Z"));
        assertEquals(here, StackLog.alone("2026-12-20T10:00:03.000000000Z GET / 200\n").get(0).time());
    }

    @Test
    void anErrorIsLookedForByItsOwnWords() {
        assertEquals("error: connect ECONNREFUSED", LogSearch.steady("error: connect ECONNREFUSED 172.21.0.4:5432"));
        assertEquals("of user", LogSearch.steady("a12 of user 8812"));
        assertEquals("42 7", LogSearch.steady(" 42 7 "));
    }
}
