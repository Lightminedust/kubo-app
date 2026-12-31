package com.kubo.ui.home;

import com.kubo.health.Finding;
import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Severity;
import com.kubo.health.HealthService.Aside;
import com.kubo.health.HealthService.Start;
import com.kubo.health.Moment;
import com.kubo.i18n.Words.Language;
import com.kubo.i18n.Words;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.Pulse;
import com.kubo.monitor.PulseWatch.News;
import com.kubo.monitor.PulseWatch.What;
import com.kubo.monitor.Usage;
import com.kubo.ui.look.Saying;
import com.kubo.ui.look.Saying.Mood;
import com.kubo.ui.server.ServerPage.Known;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the picture behind the home says, and where a click on it goes. */
class SayingsTest {

    private static final Instant NOW = Instant.parse("2026-12-30T13:00:00Z");
    private static final LocalTime AT = LocalTime.of(14, 32);
    private final List<String> opened = new ArrayList<>();
    private final Sayings.Acts acts = new Sayings.Acts() {
        @Override
        public void open(String key) {
            opened.add(key);
        }

        @Override
        public void pick(Finding finding) {
            opened.add(finding == null ? "the page" : "cure " + finding.title());
        }
    };

    private static Known known(Aside tasks, List<Usage.Share> shares) {
        return new Known(Map.of(), Map.of(), tasks == null ? Map.of() : Map.of("tasks", tasks), null, Map.of(), Map.of(), false, shares, true, null, "", false);
    }

    private static Usage.Share share(String name, Usage.What what, double cpu, long bytes) {
        return new Usage.Share(name, what, name, cpu, bytes);
    }

    private static Health health(Severity severity, String title) {
        Finding its = new Finding(severity, "services", title, "nginx, cron", "nginx", Fix.NONE);
        return new Health(List.of(new Health.Line(title, severity, its), new Health.Line("needs root  ·  users", Severity.UNSEEN, null)), 0, 0, "checked at 14:30", false);
    }

    private static ServerMetrics figures(int second, double processor, double memory) {
        return new ServerMetrics(NOW.plusSeconds(second), processor, 0, new ServerMetrics.LoadAverage(1, 1, 1), new ServerMetrics.MemoryMetrics(1000, 1000 - (long) (memory * 10), 0, 0),
                new ServerMetrics.NetworkMetrics(0, 0), 100, 10);
    }

    private String click(Saying one) {
        opened.clear();
        one.act().run();
        return String.join(", ", opened);
    }

    private static List<String> keys(List<Saying> all) {
        return all.stream().map(Saying::key).toList();
    }

    @Test
    void whatIsWrongIsSaidAsTheChecksSayItAndOpensItsCure() {
        List<Saying> all = Sayings.wrong(known(null, List.of()), health(Severity.FIX, "2 services failed"), new Strain(), acts);
        assertEquals(1, all.size(), "what could not be read is not wrong");
        assertEquals(Mood.FIX, all.get(0).mood());
        assertEquals("nginx, cron", all.get(0).more());
        assertEquals("cure 2 services failed", click(all.get(0)));
        // One more of them is still the same trouble, and is not told as a new one.
        assertEquals(all.get(0).key(), Sayings.wrong(known(null, List.of()), health(Severity.FIX, "3 services failed"), new Strain(), acts).get(0).key());
        assertEquals(List.of(), Sayings.wrong(known(null, List.of()), health(Severity.FINE, "every service as it should be"), new Strain(), acts));
    }

    @Test
    void aMachineAtItsLimitForAWhileIsWrong() {
        Strain strain = new Strain();
        Known known = known(null, List.of(share("postgres", Usage.What.CONTAINER, 0.31, 100), share("nginx", Usage.What.SERVICE, 0.6, 2_000_000_000L)));
        for (int second = 0; second <= 40; second += 2) {
            strain.read(figures(second, 99, 50));
        }
        assertNull(strain.busy());
        assertEquals(List.of(), Sayings.wrong(known, Health.NONE, strain, acts), "for a moment it may be");
        for (int second = 42; second <= 90; second += 2) {
            strain.read(figures(second, second == 60 ? 91 : 98, 96));
        }
        assertEquals(Duration.ofSeconds(90), strain.busy());
        List<Saying> all = Sayings.wrong(known, Health.NONE, strain, acts);
        assertEquals(List.of("memory at 96%", "processor at 98%"), all.stream().map(Saying::words).toList());
        assertEquals("for 1 min, nginx 60%", all.get(1).more());
        assertEquals("nginx has 1.9 GB of it", all.get(0).more());
        assertEquals("services:nginx", click(all.get(1)));
        strain.read(figures(92, 40, 60));
        assertNull(strain.busy());
        assertEquals(0, strain.memory());
        // Nobody looked for a while: what it did in between is not known.
        strain.read(figures(94, 99, 50));
        strain.read(figures(600, 99, 50));
        assertNull(strain.busy());
    }

    @Test
    void howThingsAreIsSaidWithoutWhatWasNotRead() {
        assertEquals(List.of(), Sayings.calm(known(null, List.of()), Machine.NONE, Health.NONE, null, false, ZoneOffset.UTC, NOW, acts));
        Aside tasks = new Aside(3, List.of(), List.of(new Start("logrotate", NOW.plusSeconds(60), "logrotate.timer", true),
                new Start("backup.sh", NOW.plusSeconds(12_480), "cron:backup", false), new Start("sync.sh", NOW.plusSeconds(90_000), "cron:sync", false)), ZoneId.of("Europe/Paris"), "", null);
        Pulse pulse = new Pulse(List.of(), null, -1, List.of(new Pulse.Entry(1, "nell", "", true), new Pulse.Entry(2, "nell", "", false), new Pulse.Entry(3, "lea", "203.0.113.7", false)),
                Set.of(), "192.0.2.10");
        Machine machine = new Machine(null, "shop-1", List.of("Debian 13", "up 41 d 6 h"), List.of(), "1.2 MB/s", "300 KB/s", List.of());
        Known known = known(tasks, List.of(share("postgres", Usage.What.CONTAINER, 0.4, 1L << 30)));
        List<Saying> all = Sayings.calm(known, machine, health(Severity.FINE, "every service as it should be"), pulse, false, ZoneOffset.UTC, NOW, acts);
        assertEquals(List.of("task", "others", "network", "most", "up", "clock"), keys(all), "with something unread it does not say that all is well");
        assertEquals("next task in 3 h 28 min", all.get(0).words());
        assertEquals("backup.sh, at 17:28", all.get(0).more());
        assertEquals("tasks:cron:backup", click(all.get(0)));
        assertEquals("lea is signed in too", all.get(1).words());
        assertEquals("postgres takes 40% of the processor", all.get(3).words());
        assertEquals("docker:postgres", click(all.get(3)));
        assertEquals("up 41 d 6 h", all.get(4).words());
        assertEquals("14:00 on the server", all.get(5).words());
        // What the picture has written on it is not said a second time.
        assertEquals(List.of("task", "others", "network"), keys(Sayings.calm(known, machine, Health.NONE, pulse, true, ZoneId.of("Europe/Berlin"), NOW, acts)));
        Health fine = new Health(List.of(new Health.Line("the disks have room", Severity.FINE, null)), 0, 0, "checked at 14:30", false);
        assertEquals("all is well", Sayings.calm(known, machine, fine, pulse, true, ZoneOffset.UTC, NOW, acts).get(0).words());
    }

    @Test
    void whatHappenedSaysWhenAndOpensItsScreen() {
        Saying failed = Sayings.happened(new News(What.FAILED, List.of("nginx.service"), -1, ""), AT, acts);
        assertEquals("nginx failed", failed.words());
        assertEquals("at 14:32", failed.more());
        assertEquals(Mood.FIX, failed.mood());
        assertEquals("services:nginx", click(failed));
        Saying fell = Sayings.happened(new News(What.FELL, List.of("shop-api"), 1, ""), AT, acts);
        assertEquals("ended on code 1, at 14:32", fell.more());
        assertEquals("docker:shop-api", click(fell));
        Saying many = Sayings.happened(new News(What.ENDED, List.of("a", "b", "c"), -1, ""), AT, acts);
        assertEquals("3 containers stopped", many.words());
        assertEquals("a, b, c, at 14:32", many.more());
        assertEquals("docker", click(many));
        Saying came = Sayings.happened(new News(What.CAME, List.of("lea"), -1, "203.0.113.7"), AT, acts);
        assertEquals("from 203.0.113.7, at 14:32", came.more());
        assertEquals("users:lea", click(came));
        assertEquals("at 14:32", Sayings.happened(new News(What.CAME, List.of("lea"), -1, ""), AT, acts).more());
        assertEquals(Set.of("services"), Sayings.areas(List.of(new News(What.FAILED, List.of("x"), -1, ""))));
        assertEquals(Set.of("machine", "docker"), Sayings.areas(List.of(new News(What.SICK, List.of("x"), -1, ""))));
        assertEquals(Set.of(), Sayings.areas(List.of(new News(What.CAME, List.of("x"), -1, ""))));
    }

    @Test
    void whatHappenedSinceTheLastVisitOpensItsScreenToo() {
        Saying one = Sayings.since(new Moment(NOW, Moment.Kind.SIGNED_IN, "lea signed in", "from 203.0.113.7", "users", "lea"), LocalDateTime.of(2027, 1, 4, 9, 0), acts);
        assertTrue(one.more().startsWith("from 203.0.113.7, 30 Dec "), one.more());
        assertEquals("users:lea", click(one));
        assertEquals("the page", click(Sayings.since(new Moment(NOW, Moment.Kind.STARTED, "the machine restarted", "", "", ""), LocalDateTime.of(2027, 1, 4, 9, 0), acts)));
    }

    @Test
    void everyNewsHasItsWordsInBothLanguages() {
        for (Language language : Language.values()) {
            Words.use(language);
            try {
                for (What what : What.values()) {
                    Set<String> words = new java.util.HashSet<>();
                    for (List<String> names : List.of(List.of("shop-api"), List.of("shop-api", "shop-db"))) {
                        Saying one = Sayings.happened(new News(what, what == What.MEMORY ? List.of() : names, names.size(), ""), AT, acts);
                        assertFalse(one.words().isBlank());
                        assertFalse(one.words().contains("{") || one.more().contains("{"), one.words());
                        words.add(one.words());
                    }
                    if (what != What.CAME) {
                        assertNotEquals(1, words.size(), what + " is said the same of one and of several");
                    }
                }
            } finally {
                Words.use(Language.ENGLISH);
            }
        }
    }
}
