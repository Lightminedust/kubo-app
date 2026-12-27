package com.kubo.connection;

import com.kubo.connection.Visits.Visit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** When a server was last looked at. */
class VisitsTest {

    private static final long HOUR = 3_600_000;

    @TempDir
    Path folder;

    @Test
    void theOneBeforeIsTheLastOneThatWasAWhileAgo() throws IOException {
        Visits visits = new Visits(folder.resolve("a/visits.json"));
        assertNull(visits.before("shop:22", 0));
        Visit first = new Visit(10 * HOUR, Map.of("/", 5L));
        visits.note("shop:22", first, "203.0.113.5");
        // Still the same visit, or opened again a moment later.
        assertNull(visits.before("shop:22", 10 * HOUR + 1000));
        visits.note("shop:22", new Visit(10 * HOUR + 2000, Map.of("/", 6L)), "203.0.113.5");
        assertNull(visits.before("shop:22", 10 * HOUR + 3000));
        // The next day.
        assertEquals(new Visit(10 * HOUR + 2000, Map.of("/", 6L)), visits.before("shop:22", 34 * HOUR));
        visits.note("shop:22", new Visit(34 * HOUR, Map.of("/", 9L)), "203.0.113.5");
        assertEquals(6L, visits.before("shop:22", 34 * HOUR + 1000).disks().get("/"));
        assertNull(visits.before("other:22", 34 * HOUR));
    }

    @Test
    void theAddressesTheVisitsCameFromAreKept() throws IOException {
        Path file = folder.resolve("visits.json");
        Files.writeString(file, "{\"servers\":{\"shop:22\":{\"last\":{\"at\":1,\"disks\":{}},\"before\":null}}}");
        Visits visits = new Visits(file);
        assertEquals(Set.of(), visits.from("shop:22"));
        visits.note("shop:22", new Visit(2, Map.of()), "203.0.113.5");
        visits.note("shop:22", new Visit(3, Map.of()), "198.51.100.7");
        visits.note("shop:22", new Visit(4, Map.of()), "203.0.113.5");
        visits.note("shop:22", new Visit(5, Map.of()), "");
        assertEquals(Set.of("203.0.113.5", "198.51.100.7"), visits.from("shop:22"));
        assertEquals(Set.of(), visits.from("other:22"));
    }

    @Test
    void howItWasLeftIsKeptAndAnOlderFileSaysLess() throws IOException {
        Path file = folder.resolve("visits.json");
        Files.writeString(file, "{\"servers\":{\"shop:22\":{\"last\":{\"at\":1,\"disks\":{\"/\":5}},\"before\":null}}}");
        Visits visits = new Visits(file);
        assertNull(visits.last("other:22"));
        assertNull(visits.last("shop:22").faults());
        assertEquals("", visits.last("shop:22").system());
        assertEquals(Map.of(), visits.last("shop:22").sizes());
        Visit left = new Visit(2, Map.of("/", 5L), Map.of("/", 9L), 3, "Debian GNU/Linux 12");
        visits.note("shop:22", left, "");
        assertEquals(left, visits.last("shop:22"));
    }

    @Test
    void whatCannotBeReadIsNoVisit() throws IOException {
        Path file = folder.resolve("visits.json");
        Files.writeString(file, "{ not json");
        Visits visits = new Visits(file);
        assertNull(visits.before("shop:22", 0));
        visits.note("shop:22", new Visit(HOUR, Map.of()), "203.0.113.5");
        assertEquals(HOUR, visits.before("shop:22", 9 * HOUR).at());
    }
}
