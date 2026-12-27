package com.kubo.ui.files;

import com.kubo.model.files.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RowWordsTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");

    private static RemoteEntry file(String name) {
        return new RemoteEntry(name, "/srv/" + name, RemoteEntry.Type.FILE, 1, Instant.EPOCH, "", "", "", "",
                RemoteEntry.UNKNOWN, true);
    }

    @Test
    void anAgeIsSaidInTheFewestLetters() {
        assertEquals("now", RowWords.age(NOW.minusSeconds(20), NOW));
        assertEquals("12 min", RowWords.age(NOW.minus(Duration.ofMinutes(12)), NOW));
        assertEquals("5 h", RowWords.age(NOW.minus(Duration.ofHours(5)), NOW));
        assertEquals("3 d", RowWords.age(NOW.minus(Duration.ofDays(3)), NOW));
        assertEquals("25 Nov", RowWords.age(NOW.minus(Duration.ofDays(30)), NOW));
        assertEquals("Dec 2024", RowWords.age(NOW.minus(Duration.ofDays(730)), NOW));
        assertEquals("", RowWords.age(Instant.EPOCH, NOW), "a date that was not read is not said");
    }

    @Test
    void theEndingOfANameKeepsItsHalvesTogether() {
        assertEquals("notes".length(), RowWords.ending(file("notes.md")));
        assertEquals("site-2026".length(), RowWords.ending(file("site-2026.tar.gz")));
        assertEquals("dump.sql".length(), RowWords.ending(file("dump.sql.gz")));
        assertEquals(".bashrc".length(), RowWords.ending(file(".bashrc")), "a hidden file has no ending");
        assertEquals("Dockerfile".length(), RowWords.ending(file("Dockerfile")));
        assertEquals("app.d".length(), RowWords.ending(RemoteEntry.folder("/srv/app.d")), "nor has a folder");
    }
}
