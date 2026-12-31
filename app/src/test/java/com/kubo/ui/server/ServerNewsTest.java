package com.kubo.ui.server;

import com.kubo.connection.Visits;
import com.kubo.health.Moment;
import com.kubo.health.Moment.Kind;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What happened to a server since the last visit. */
class ServerNewsTest {

    private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
    private static final Visits.Visit TWO_DAYS_AGO = new Visits.Visit(NOW.minus(Duration.ofHours(48)).toEpochMilli(), Map.of());

    private static Moment changed(int hoursAgo, String said) {
        return new Moment(NOW.minus(Duration.ofHours(hoursAgo)), Kind.CHANGED, said, "", "packages", "");
    }

    private static Moment came(int hoursAgo, String user, String from) {
        return new Moment(NOW.minus(Duration.ofHours(hoursAgo)), Kind.SIGNED_IN, user, "", "users", user, from);
    }

    private static List<String> said(List<Moment> all) {
        return all.stream().map(Moment::said).toList();
    }

    @Test
    void onlyWhatHappenedSinceIsNewsTheLatestFirst() {
        List<Moment> all = List.of(changed(60, "old"), changed(20, "curl updated"), changed(5, "sudo updated"));
        assertEquals(List.of("sudo updated", "curl updated"), said(ServerNews.of(all, TWO_DAYS_AGO, Duration.ofDays(9), NOW, Set.of())));
        assertEquals(List.of("sudo updated", "the machine restarted", "curl updated"),
                said(ServerNews.of(all, TWO_DAYS_AGO, Duration.ofHours(10), NOW, Set.of())));
    }

    @Test
    void withoutAFormerVisitNobodyCanSayWhatIsNew() {
        assertEquals(List.of(), ServerNews.of(List.of(changed(5, "sudo updated")), null, Duration.ofHours(1), NOW, Set.of()));
    }

    @Test
    void whoLooksIsNoNews() {
        List<Moment> all = List.of(came(5, "nell", "203.0.113.5"), came(6, "deploy", "198.51.100.24"));
        assertEquals(List.of("deploy"), said(ServerNews.of(all, TWO_DAYS_AGO, null, NOW, Set.of("203.0.113.5"))));
    }

    @Test
    void whenTheyAreManyWhoCameIsToldBeforeWhatWasUpdated() {
        List<Moment> all = List.of(changed(1, "a"), changed(2, "b"), changed(3, "c"), came(30, "deploy", "198.51.100.24"));
        assertEquals(List.of("a", "b", "deploy"), said(ServerNews.told(all, 3)));
        assertEquals(all, ServerNews.told(all, 9));
    }
}
