package com.kubo.ui.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.In;
import com.kubo.ui.network.AppRoad.Site;
import com.kubo.ui.network.AppRoad.Stop;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Who comes to a service and what it calls, with what systemd ties it to. */
class ServiceRoadTest {

    private final ServicesSample.Server shop = ServicesSample.shop();

    private AppRoad road(ServicesSample.Server server, String name) {
        return ServiceRoad.of(server.network(), server.report().unit(name + ".service"), server.report());
    }

    private static List<String> names(List<Stop> stops) {
        return stops.stream().map(Stop::name).toList();
    }

    @Test
    void peopleComeToAnApiThroughTheServerInFrontOfIt() {
        AppRoad api = road(shop, "shop-api");
        In first = api.ways().get(0);
        assertEquals(From.INTERNET, first.from());
        assertEquals(List.of("nginx"), names(first.by()));
        assertEquals("nginx.service", AppRoad.service(first.by().get(0)), "and it leads to its own page");
        assertEquals(List.of("api.example.com"), first.sites().stream().map(Site::host).toList());
        assertEquals(8000, first.port());
        assertTrue(api.ways().stream().anyMatch(way -> way.from() == From.SERVER && names(way.by()).equals(List.of("shop-web"))),
                "the site calls it too, from the server itself");
    }

    @Test
    void whatItDoesNotRunWithoutIsOnceAmongWhatItCalls() {
        AppRoad queue = road(shop, "shop-queue");
        List<Stop> redis = queue.calls().stream().filter(stop -> stop.port() == 6379).toList();
        assertEquals(1, redis.size());
        assertTrue(redis.get(0).under().endsWith("required"), redis.get(0).under());
        assertEquals(4, redis.get(0).count(), "the connections it has are still counted");
        assertEquals("redis-server.service", AppRoad.service(redis.get(0)));
    }

    @Test
    void whatStopsWithItIsOnItsLeft() {
        AppRoad redis = road(shop, "redis-server");
        In queue = redis.ways().stream().filter(way -> names(way.by()).contains("shop-queue")).findFirst().orElseThrow();
        assertTrue(queue.by().get(0).under().endsWith("stops with it"), queue.by().get(0).under());
        assertEquals(1, redis.ways().stream().filter(way -> names(way.by()).contains("shop-queue")).count(),
                "the one that calls it and stops with it is one");
    }

    @Test
    void itsTimerLeadsToTheTasks() {
        AppRoad backup = road(shop, "shop-backup");
        Stop timer = backup.ways().get(0).by().get(0);
        assertEquals("shop-backup.timer", ServiceRoad.timer(timer));
        assertEquals("", AppRoad.service(timer));
        assertTrue(timer.under().startsWith("next "), timer.under());
    }

    @Test
    void withoutTheNetworkOnlyWhatSystemdKnowsIsTold() {
        ServicesSample.Server unread = shop.unread();
        assertNull(road(unread, "shop-api"), "a port without the way to it would look closed");
        assertNull(road(unread, "shop-sync"), "nothing is known of it");
        assertEquals(List.of("shop-backup.timer"), names(road(unread, "shop-backup").ways().get(0).by()));
    }

    @Test
    void whoHasAPortIsAServiceOrAnApplication() {
        ServicesReport report = shop.report();
        ServiceUnit feed = report.unit("shop-feed.service");
        Stop holder = ServiceRoad.holder(shop.network(), report, feed, 8000);
        assertEquals("shop-api", holder.name());
        assertEquals("shop-api.service", AppRoad.service(holder));
        assertNull(ServiceRoad.holder(shop.network(), report, feed, 0));
        assertNull(ServiceRoad.holder(null, report, feed, 4321));
        assertNull(ServiceRoad.holder(shop.network(), report, report.unit("shop-api.service"), 8000), "not itself");
    }

    @Test
    void oneThatIsNeededAndStoppedSaysSo() {
        ServiceUnit api = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running");
        ServiceUnit cache = ServiceUnit.of("cache.service", "", "loaded", "inactive", "dead");
        ServiceUnit gone = ServiceUnit.of("gone.service", "", "not-found", "inactive", "dead");
        Map<String, UnitFacts> facts = new HashMap<>(Map.of(api.name(), new UnitFacts(Map.of("Requires",
                "cache.service gone.service other.service"))));
        ServicesReport report = new ServicesReport(List.of(api, cache, gone), facts, Map.of(), List.of(), null,
                com.kubo.model.services.Host.UNKNOWN, List.of());
        List<Stop> calls = ServiceRoad.of(shop.network(), api, report).calls();
        assertEquals("required · stopped", calls.stream().filter(stop -> stop.name().equals("cache")).findFirst().orElseThrow().under());
        assertTrue(calls.stream().noneMatch(stop -> stop.name().equals("gone") || stop.name().equals("other")),
                "a name systemd knows nothing of is not something it calls");
    }
}
