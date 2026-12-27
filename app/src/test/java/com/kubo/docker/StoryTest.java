package com.kubo.docker;

import static com.kubo.docker.Looks.NOW;
import static com.kubo.docker.Looks.around;
import static com.kubo.docker.Looks.box;
import static com.kubo.docker.Looks.yard;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Moment.What;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import com.kubo.vault.LocalSeal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What happened, told once and in the order it is of use. */
class StoryTest {

    private static final Firewall NONE = Firewall.of(Firewall.Kind.NONE, Firewall.State.ABSENT);

    private static List<What> whats(List<Moment> all) {
        return all.stream().map(Moment::what).toList();
    }

    private static Instant ago(long seconds) {
        return NOW.minusSeconds(seconds);
    }

    @Test
    void theLastComesFirstAndWhatIsOldIsNoNews() {
        List<Moment> told = Story.of(yard(box("one", 1).of("kuma:1.23").created(ago(7_200)).started(ago(3_600)),
                box("old", 2).created(ago(90 * 86_400L))
                .started(ago(90 * 86_400L)), box("gone", 0).state("exited", "Exited (3)").created(ago(9_000)).started(ago(9_000)).ended(ago(60), 3)),
                List.of());
        assertEquals(List.of(What.ENDED, What.STARTED, What.MADE, What.MADE), whats(told));
        assertEquals(3, told.get(0).count());
        assertEquals("1.23", told.get(2).said());
    }

    @Test
    void aServerThatStartedWakesThemAllAndThatIsOneThing() {
        Instant booted = ago(4_000);
        List<Moment> told = Story.of(yard(around(NONE, Map.of(), booted, List.of()),
                box("a", 1).created(ago(40 * 86_400L)).started(booted.plusSeconds(20)),
                box("b", 2).created(ago(40 * 86_400L)).started(booted.plusSeconds(25))), List.of());
        assertEquals(List.of(What.SERVER), whats(told));
        assertEquals(2, told.get(0).count());
    }

    @Test
    void anUpdateSaysWhatMadeItStartAgain() {
        Moment updated = new Moment(ago(300), What.UPDATED, "db", "shop", "16.3 → 16.4", 4);
        List<Moment> told = Story.of(yard(box("shop-db-1", 1).in("shop", "db").created(ago(310)).started(ago(309))), List.of(updated));
        assertEquals(List.of(updated), told);
    }

    /** Each one still knows when it was made. */
    @Test
    void aStackThatStartsIsTheStack() {
        Yard shop = yard(box("shop-a-1", 1).in("shop", "a").created(ago(3_000)).started(ago(3_000)), box("shop-b-1", 2).in("shop", "b").created(
                ago(3_000)).started(ago(3_000)), box("shop-c-1", 3).in("shop", "c").created(ago(3_000)).started(ago(3_000)));
        List<Moment> told = Story.of(shop, List.of());
        assertEquals(List.of("a", "b", "c"), Story.each(shop, List.of()).stream().map(Moment::name).sorted().toList());
        assertEquals(1, told.size());
        assertEquals("shop", told.get(0).stack());
        assertEquals("", told.get(0).name());
        assertEquals(3, told.get(0).count());
    }

    @Test
    void whatDockerRemembersIsAdded() {
        List<Around.Event> events = List.of(new Around.Event(ago(5_000), Around.What.GONE, "spare", "redis:7", 0), new Around.Event(ago(4_000),
                Around.What.UNWELL, "blog", "ghost:5", 0), new Around.Event(ago(300), Around.What.ENDED, "worker", "shop/worker:1", 1),
                new Around.Event(ago(200),
                Around.What.ENDED, "worker", "shop/worker:1", 1));
        List<Moment> told = Story.of(yard(around(NONE, Map.of(), null, events), box("blog", 1).created(ago(40 * 86_400L)).started(ago(40 * 86_400L)),
                box("worker", 2).created(ago(40 * 86_400L)).started(ago(40 * 86_400L)).state("restarting", "Restarting (1)")), List.of());
        assertEquals(List.of(What.ENDED, What.UNWELL, What.GONE), whats(told), "one that ends again and again ended once, the last time");
        assertEquals(ago(200), told.get(0).at());
        assertEquals("spare", told.get(2).name());
    }

    @Test
    void whatWasDoneFromHereIsWrittenDownSealed(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("docker.json");
        Ledger ledger = new Ledger(file, LocalSeal.PLAIN);
        Moment one = new Moment(Instant.ofEpochMilli(NOW.toEpochMilli()), What.UPDATED, "db", "shop", "16.3 → 16.4", 4);
        ledger.note("shop-1:22", one);
        ledger.note("shop-2:22", new Moment(one.at(), What.COPIED, "db", "blog", "", 7));
        assertEquals(List.of(one), new Ledger(file, LocalSeal.PLAIN).of("shop-1:22"));
        assertEquals(List.of(), ledger.of("elsewhere"));
        for (int i = 0; i < 230; i++) {
            ledger.note("shop-1:22", new Moment(one.at(), What.STARTED, "one" + i, "", "", 0));
        }
        List<Moment> kept = ledger.of("shop-1:22");
        assertEquals(200, kept.size());
        assertEquals("one229", kept.get(199).name());
        Files.write(file, new byte[] {1, 2, 3});
        assertTrue(ledger.of("shop-1:22").isEmpty(), "a file that cannot be read stops nothing");
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(file));
    }
}
