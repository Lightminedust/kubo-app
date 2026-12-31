package com.kubo.monitor;

import com.kubo.monitor.Pulse.Box;
import com.kubo.monitor.Pulse.Entry;
import com.kubo.monitor.Pulse.State;
import com.kubo.monitor.PulseWatch.News;
import com.kubo.monitor.PulseWatch.What;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is read every few seconds, and what is told of it: only what changed, once. */
class PulseTest {

    private static final long MINUTE = 60_000_000_000L;

    private static final String ANSWER = String.join("\n",
            "@@failed", "nginx.service loaded failed failed A high performance web server", "● mnt-data.mount loaded failed failed /mnt/data",
            "@@boxes", "shop-api\tUp 3 hours (healthy)", "shop-db\tUp About a minute", "shop-worker\tExited (137) 2 minutes ago", "shop-cache,shop-api/cache\tRestarting (1) 4 seconds ago",
            "shop-search\tUp 5 weeks (unhealthy)", "shop-mail\tUp 2 seconds (health: starting)", "shop-old\tCreated",
            "@@killed", "oom_kill 3",
            "@@in", "4101\tnell@pts/0\t1", "4200\tdeploy@notty\t0", "4300\tlea@pts/2,pts/3\t0",
            "@@who", "nell     pts/0        2026-12-30 14:02 (192.0.2.10)", "lea      pts/3        2026-12-30 14:05 (203.0.113.7)",
            "@@lines", "0      0         10.0.0.5:22      192.0.2.10:51234", "0      36   [::ffff:10.0.0.5]:22   [::ffff:203.0.113.7]:40000",
            "@@here", "192.0.2.10", "@@over");

    @Test
    void theAnswerIsReadPartByPart() {
        Pulse read = Pulse.parse(ANSWER);
        assertEquals(List.of("nginx.service", "mnt-data.mount"), read.failed());
        assertEquals(new Box(State.RUNS, -1, true), read.boxes().get("shop-api"));
        assertEquals(new Box(State.ENDED, 137, false), read.boxes().get("shop-worker"));
        assertEquals(new Box(State.RESTARTS, 1, false), read.boxes().get("shop-cache"), "it goes by its own name");
        assertEquals(State.SICK, read.boxes().get("shop-search").state());
        assertEquals(State.STARTS, read.boxes().get("shop-mail").state());
        assertEquals(State.OTHER, read.boxes().get("shop-old").state());
        assertEquals(3, read.killed());
        assertEquals("192.0.2.10", read.here());
        assertEquals(List.of(new Entry(4101, "nell", "192.0.2.10", true), new Entry(4200, "deploy", "", false), new Entry(4300, "lea", "203.0.113.7", false)), read.in());
        assertEquals(2, read.lines().size());
        assertEquals("203.0.113.7", Pulse.address("[::ffff:203.0.113.7]:40000"));
        assertEquals("fe80::1", Pulse.address("[fe80::1%eth0]:40000"));
    }

    @Test
    void whatWasNotAnsweredIsNotTakenForNothing() {
        Pulse none = Pulse.parse("@@failed\n!\n@@boxes\n!\n@@killed\n@@in\n@@who\n@@lines\n@@here\n\n@@over");
        assertNull(none.failed());
        assertNull(none.boxes());
        assertEquals(-1, none.killed());
        assertEquals("", none.here());
        assertEquals(List.of(), Pulse.parse("@@failed\n@@boxes\n@@over").failed(), "asked, and none failed");
        assertThrows(IllegalArgumentException.class, () -> Pulse.parse("@@failed\n@@boxes\nshop-api\tUp 3 ho"));
        assertThrows(IllegalArgumentException.class, () -> Pulse.parse(null));
    }

    @Test
    void whatRunsForAMomentHoldsLater() {
        for (String status : List.of("Up Less than a second", "Up 1 second", "Up 59 seconds", "Up About a minute", "Up 5 minutes (health: starting)".replace("5 minutes", "20 seconds"))) {
            assertFalse(Box.of(status).settled(), status);
        }
        for (String status : List.of("Up 2 minutes", "Up 59 minutes", "Up About an hour", "Up 12 hours", "Up 3 days", "Up 5 weeks", "Up 4 months", "Up 2 years", "Up 3 seconds (healthy)")) {
            assertTrue(Box.of(status).settled(), status);
        }
        assertEquals(State.PAUSED, Box.of("Up 3 hours (Paused)").state());
    }

    // From one to the next

    private static Pulse pulse(List<String> failed, Map<String, String> boxes, long killed, List<Entry> in, Set<String> lines) {
        Map<String, Box> its = boxes == null ? null : new LinkedHashMap<>();
        if (boxes != null) {
            boxes.forEach((name, status) -> its.put(name, Box.of(status)));
        }
        return new Pulse(failed, its, killed, in, lines, "192.0.2.10");
    }

    private static Pulse boxes(String... namesAndStatus) {
        Map<String, String> all = new HashMap<>();
        for (int i = 0; i < namesAndStatus.length; i += 2) {
            all.put(namesAndStatus[i], namesAndStatus[i + 1]);
        }
        return pulse(List.of(), all, 0, List.of(), Set.of());
    }

    private static Pulse failed(String... units) {
        return pulse(List.of(units), null, 0, List.of(), Set.of());
    }

    private static List<What> what(List<News> news) {
        return news.stream().map(News::what).toList();
    }

    @Test
    void theFirstOneTellsNothing() {
        assertEquals(List.of(), new PulseWatch().read(Pulse.parse(ANSWER), false, 0));
    }

    @Test
    void aServiceThatFailsIsToldOnceAndSoIsItsReturn() {
        PulseWatch watch = new PulseWatch();
        watch.read(failed(), false, 0);
        assertEquals(List.of(new News(What.FAILED, List.of("nginx.service"), -1, "")), watch.read(failed("nginx.service"), false, 1));
        assertEquals(List.of(), watch.read(failed("nginx.service"), false, 2));
        assertEquals(List.of(What.RECOVERED), what(watch.read(failed(), false, 3)));
        assertEquals(List.of(), watch.read(failed("nginx.service"), false, 4), "it comes and goes: told already");
        assertEquals(List.of(), watch.read(failed(), false, 5));
        assertEquals(List.of(What.FAILED), what(watch.read(failed("nginx.service"), false, 31 * MINUTE)));
    }

    @Test
    void whatHadNoAnswerIsComparedTheNextTime() {
        PulseWatch watch = new PulseWatch();
        watch.read(pulse(List.of(), Map.of("shop-api", "Up 3 hours"), 0, List.of(), Set.of()), false, 0);
        assertEquals(List.of(), watch.read(pulse(null, null, -1, List.of(), Set.of()), false, 1));
        assertEquals(List.of(What.FAILED, What.FELL, What.MEMORY), what(watch.read(pulse(List.of("cron.service"), Map.of("shop-api", "Exited (1) 3 seconds ago"), 2, List.of(),
                Set.of()), false, 2)));
    }

    @Test
    void howAContainerEndedSaysWhatIsTold() {
        for (Map.Entry<String, What> one : Map.of("Exited (0) 1 second ago", What.ENDED, "Exited (143) 1 second ago", What.ENDED, "Exited (137) 1 second ago", What.KILLED,
                "Exited (1) 1 second ago", What.FELL, "Restarting (1) 1 second ago", What.RESTARTS, "Up 3 hours (unhealthy)", What.SICK).entrySet()) {
            PulseWatch watch = new PulseWatch();
            watch.read(boxes("shop-api", "Up 3 hours"), false, 0);
            assertEquals(List.of(one.getValue()), what(watch.read(boxes("shop-api", one.getKey()), false, 1)), one.getKey());
        }
    }

    @Test
    void aContainerThatDoesItsWorkAndEndsIsNoNews() {
        PulseWatch watch = new PulseWatch();
        watch.read(boxes("shop-backup", "Up 4 seconds"), false, 0);
        assertEquals(List.of(), watch.read(boxes("shop-backup", "Exited (0) 2 seconds ago"), false, 1));
        assertEquals(List.of(), watch.read(boxes(), false, 2), "and none that is removed");
        assertEquals(List.of(), watch.read(boxes("shop-new", "Exited (1) 2 seconds ago"), false, 3), "it was never seen running");
    }

    @Test
    void itRunsAgainOnceItHolds() {
        PulseWatch watch = new PulseWatch();
        watch.read(boxes("shop-api", "Up 3 hours"), false, 0);
        assertEquals(List.of(What.RESTARTS), what(watch.read(boxes("shop-api", "Restarting (1) 2 seconds ago"), false, 1)));
        assertEquals(List.of(), watch.read(boxes("shop-api", "Up 3 seconds"), false, 2), "it may fall again");
        assertEquals(List.of(), watch.read(boxes("shop-api", "Restarting (1) 1 second ago"), false, 3));
        assertEquals(List.of(What.RUNS), what(watch.read(boxes("shop-api", "Up 2 minutes"), false, 4)));
        assertEquals(List.of(), watch.read(boxes("shop-api", "Up 3 minutes"), false, 5));
    }

    @Test
    void whatIsDoneFromHereIsNoNews() {
        PulseWatch watch = new PulseWatch();
        watch.read(boxes("shop-api", "Up 3 hours", "shop-db", "Up 3 hours"), false, 0);
        assertEquals(List.of(), watch.read(boxes("shop-api", "Exited (137) 1 second ago", "shop-db", "Up 3 hours"), true, 1));
        assertEquals(List.of(), watch.read(boxes("shop-api", "Up 2 minutes", "shop-db", "Up 3 hours"), true, 2));
        assertEquals(List.of(What.RESTARTS), what(watch.read(boxes("shop-api", "Restarting (2) 1 second ago", "shop-db", "Up 3 hours"), true, 3)), "what does not hold is told all the same");
    }

    @Test
    void manyAtOnceAreOneNews() {
        PulseWatch watch = new PulseWatch();
        watch.read(boxes("a", "Up 3 hours", "b", "Up 3 hours", "c", "Up 3 hours"), false, 0);
        List<News> news = watch.read(boxes("a", "Exited (0) 1 second ago", "b", "Exited (143) 1 second ago", "c", "Exited (2) 1 second ago"), false, 1);
        assertEquals(List.of(What.FELL, What.ENDED), what(news));
        assertEquals(Set.of("a", "b"), Set.copyOf(news.get(1).names()));
        assertEquals(2, news.get(0).code());
    }

    @Test
    void programsStoppedForTheirMemoryAreCounted() {
        PulseWatch watch = new PulseWatch();
        watch.read(pulse(null, null, 4, List.of(), Set.of()), false, 0);
        assertEquals(List.of(new News(What.MEMORY, List.of(), 2, "")), watch.read(pulse(null, null, 6, List.of(), Set.of()), false, 1));
        assertEquals(List.of(), watch.read(pulse(null, null, 0, List.of(), Set.of()), false, 2), "the machine started again");
    }

    // Who came in

    private static final Entry SELF = new Entry(10, "nell", "", true);
    private static final String LINE = "192.0.2.10:50000";

    private static Pulse in(Set<String> lines, Entry... entries) {
        return pulse(null, null, -1, List.of(entries), lines);
    }

    @Test
    void whoComesInIsToldWithWhereFromWhenThatIsKnown() {
        PulseWatch watch = new PulseWatch();
        watch.read(in(Set.of(LINE), SELF), false, 0);
        Entry lea = new Entry(20, "lea", "203.0.113.7", false);
        assertEquals(List.of(new News(What.CAME, List.of("lea"), -1, "203.0.113.7")), watch.read(in(Set.of(LINE, "203.0.113.7:4000"), SELF, lea), false, 1));
        // Without a terminal the system does not say which line is whose: with one new line there is no doubt.
        Entry deploy = new Entry(30, "deploy", "", false);
        assertEquals(List.of(new News(What.CAME, List.of("deploy"), -1, "198.51.100.4")), watch.read(in(Set.of(LINE, "203.0.113.7:4000", "198.51.100.4:41000"), SELF, lea, deploy),
                false, 2));
        assertEquals(List.of(), watch.read(in(Set.of(LINE, "198.51.100.4:41000"), SELF, deploy), false, 3), "who leaves is no news");
        assertEquals(List.of(), watch.read(in(Set.of(LINE, "203.0.113.7:4999"), SELF, new Entry(40, "lea", "203.0.113.7", false)), false, 4), "nor who comes back from the same place");
    }

    @Test
    void withSeveralNewLinesNobodySaysWhichIsWhose() {
        PulseWatch watch = new PulseWatch();
        watch.read(in(Set.of(LINE), SELF), false, 0);
        List<News> news = watch.read(in(Set.of(LINE, "203.0.113.7:4000", "198.51.100.4:41000"), SELF, new Entry(20, "lea", "", false), new Entry(21, "deploy", "", false)), false, 1);
        assertEquals(List.of("", ""), news.stream().map(News::from).toList());
    }

    @Test
    void theOtherLinesOfWhoLooksAreNoNews() {
        PulseWatch watch = new PulseWatch();
        watch.read(in(Set.of(LINE), SELF), false, 0);
        assertEquals(List.of(), watch.read(in(Set.of(LINE, "192.0.2.10:50001"), SELF, new Entry(11, "nell", "", false)), false, 1));
        assertEquals(List.of(), watch.read(in(Set.of(LINE, "192.0.2.10:50002"), SELF, new Entry(12, "nell", "192.0.2.10", false)), false, 2));
        assertEquals(List.of(), watch.read(in(Set.of(LINE), SELF, new Entry(13, "nell", "", false)), false, 3), "no line was seen: it may be this program's own");
        // Another account from the same place is somebody else's, or is worth knowing.
        assertEquals(List.of(new News(What.CAME, List.of("root"), -1, "192.0.2.10")), watch.read(in(Set.of(LINE, "192.0.2.10:50003"), SELF, new Entry(14, "root", "", false)), false, 4));
    }
}
