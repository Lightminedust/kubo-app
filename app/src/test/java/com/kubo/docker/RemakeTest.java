package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Remake.Close;
import com.kubo.docker.Remake.Comes;
import com.kubo.docker.Remake.Give;
import com.kubo.docker.Remake.Limit;
import com.kubo.docker.Remake.Open;
import com.kubo.docker.Remake.Reach;
import com.kubo.docker.Remake.Version;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Yard;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RemakeTest {

    private static final Jobs.Text BASE = new Jobs.Text("/srv/shop/compose.yml", """
            services:
              api:
                image: shop/api:1.4
                restart: always
                ports:
                  - "3000:3000"
              worker:
                image: shop/api:1.4
            """);
    private static final Jobs.Text OVER = new Jobs.Text("/srv/shop/compose.override.yml", """
            services:
              api:
                image: shop/api:1.4-debug
            """);

    @Test
    void theFileWithTheLastWordIsTheOneThatChanges() throws ComposeEdit.Refused {
        List<Jobs.Text> changed = Remake.written(List.of(BASE, OVER), List.of("api"), List.of(new Version("shop/api:1.5")));
        assertEquals(List.of(new Jobs.Text(OVER.path(), OVER.content().replace("1.4-debug", "1.5"))), changed);
    }

    @Test
    void severalServicesGoToTheSameVersionTogether() throws ComposeEdit.Refused {
        List<Jobs.Text> changed = Remake.written(List.of(BASE), List.of("api", "worker"), List.of(new Version("shop/api:1.5")));
        assertEquals(BASE.content().replace("1.4", "1.5"), changed.get(0).content());
    }

    @Test
    void whatIsAlreadySoChangesNothing() throws ComposeEdit.Refused {
        assertEquals(List.of(), Remake.written(List.of(BASE), List.of("api"), List.of(new Version("shop/api:1.4"), new Comes("always"))));
    }

    /** YAML reads a bare no as "false", which Compose refuses. */
    @Test
    void neverComingBackIsAWord() throws ComposeEdit.Refused {
        assertTrue(Remake.written(List.of(BASE), List.of("api"), List.of(new Comes("no"))).get(0).content().contains("    restart: \"no\"\n"));
        Jobs.Text marked = new Jobs.Text(BASE.path(), BASE.content().replace("restart: always", "restart: 'always'"));
        assertTrue(Remake.written(List.of(marked), List.of("api"), List.of(new Comes("no"))).get(0).content().contains("    restart: 'no'\n"));
    }

    @Test
    void portsAndLimitsAreWrittenAsPeopleWriteThem() throws ComposeEdit.Refused {
        String now = Remake.written(List.of(BASE), List.of("api"), List.of(new Open("127.0.0.1", 9000, 90, "udp"),
                new Reach("127.0.0.1", 3000, 3000, "tcp"),
                new Limit(268_435_456, 0.5))).get(0).content();
        assertTrue(now.contains("      - \"127.0.0.1:3000:3000\"\n      - \"127.0.0.1:9000:90/udp\"\n"), now);
        assertTrue(now.contains("    mem_limit: 256m\n") && now.contains("    cpus: 0.5\n"), now);
        assertTrue(!Remake.written(List.of(BASE), List.of("api"), List.of(new Close(3000, "tcp"))).get(0).content().contains("ports"));
    }

    @Test
    void twoThingsAreNeverGivenAtOnePlace() throws ComposeEdit.Refused {
        String now = Remake.written(List.of(BASE), List.of("api"), List.of(new Give("/srv/in", "/in", true))).get(0).content();
        assertTrue(now.contains("      - /srv/in:/in:ro\n"), now);
        assertThrows(ComposeEdit.Refused.class, () -> Remake.written(List.of(new Jobs.Text(BASE.path(), now)), List.of("api"),
                List.of(new Give("/srv/other", "/in", false))));
        assertThrows(ComposeEdit.Refused.class, () -> Remake.written(List.of(BASE), List.of("cache"), List.of(new Version("redis:7"))));
    }

    /** Docker deletes the network one was made on once it is off it, and starts it no more. */
    @Test
    void thoseThatWereMadeOnANetworkAreKnownOnceTheyAreOnAnother() {
        Yard yard = Looks.yard(Looks.box("api", 10).mode("tools").plug("front", "10.9.0.2", "10.9.0.1"),
                Looks.box("cache", 11).mode("4f1c22aa90bb").plug("front", "10.9.0.3", "10.9.0.1"),
                Looks.box("alone", 12).mode("tools"),
                Looks.box("web", 13).mode("front").plug("front", "10.9.0.4", "10.9.0.1"));
        assertEquals(List.of("api", "cache"), Remake.madeOn(yard, "4f1c22aa90bb7702", "tools").stream().map(Box::name).toList(),
                "by its name or by its number; one that is on none starts all the same");
    }

    @Test
    void aCopyIsNeverCalledAsOneThatIsThere() {
        Set<String> taken = new HashSet<>(Set.of("shop_pg-data-before-16.4"));
        assertEquals("shop_pg-data-before-16.4-2", Remake.copyName("shop_pg-data", null, "16.4", taken));
        assertEquals("shop_pg-data-before-16.4-3", Remake.copyName("shop_pg-data", null, "16.4", taken));
    }
}
