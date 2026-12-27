package com.kubo.ui.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.BootState;
import com.kubo.model.services.Cabinet;
import com.kubo.model.services.Change;
import com.kubo.model.services.Fault;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import com.kubo.services.ServiceHistory;
import com.kubo.ui.MapSigns;
import com.kubo.ui.services.ServiceWords.Said;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** What the list of services says of each, and in which words a service is told. */
class ServicesListTest {

    private final ServicesSample.Server shop = ServicesSample.shop();
    private final ServicesReport report = shop.report();

    private Said said(String name) {
        return ServiceWords.said(report.unit(name + ".service"), report, shop.changes().getOrDefault(name + ".service", List.of()));
    }

    @Test
    void theOneThatIsWorstIsPickedWhenTheScreenOpens() {
        ServicesList list = new ServicesList();
        list.show(report, shop.changes(), Map.of(), new ServiceHistory());
        assertEquals("shop-mailer", list.first().shortName(), "it failed");
        assertEquals("shop-feed", list.toLookAt().get(1).shortName(), "it falls again and again");
        assertTrue(list.toLookAt().stream().map(ServiceUnit::shortName).toList().containsAll(List.of("nginx", "shop-queue",
                "shop-sync", "docs")));
        assertTrue(list.toLookAt().stream().noneMatch(unit -> unit.shortName().equals("shop-web")), "nothing is to be said of it");
    }

    @Test
    void oneThingIsSaidOfEach() {
        assertEquals(new Said("does not start", MapSigns.ALERT), said("shop-mailer"));
        assertEquals(new Said("falls again and again", MapSigns.ALERT), said("shop-feed"));
        assertEquals(new Said("down for 2 d", MapSigns.AMBER), said("docs"));
        assertEquals(new Said("lost at reboot", MapSigns.AMBER), said("shop-sync"));
        assertEquals(new Said("shop.conf changed", MapSigns.AMBER), said("nginx"));
        assertEquals(new Said("its code changed", MapSigns.AMBER), said("shop-queue"));
        assertEquals(new Said("updated since it started", MapSigns.AMBER), said("docker"));
        assertEquals(new Said("memory nearly full", MapSigns.AMBER), said("redis-server"));
        assertEquals("", said("shop-web").words());
        assertTrue(said("shop-backup").words().startsWith("next "), said("shop-backup").words());
    }

    @Test
    void howItStandsIsOneWord() {
        Map<String, String> states = report.units().stream().collect(Collectors.toMap(ServiceUnit::shortName,
                unit -> ServiceWords.state(unit, report)));
        assertEquals("failed", states.get("shop-mailer"));
        assertEquals("running", states.get("nginx"));
        assertEquals("in place", states.get("wg-quick@wg0"), "what it did holds until it is stopped");
        assertEquals("done", states.get("shop-backup"));
        assertEquals("stopped", states.get("docs"));
        assertEquals("masked", states.get("apache2"));
        assertEquals("not for this machine", states.get("open-vm-tools"));
        assertEquals("not on this server", states.get("auditd"));
    }

    @Test
    void whatChangedIsToldWithHowManyOthers() {
        Change shopConf = new Change(Change.Kind.SETTINGS, "/etc/nginx/sites-enabled/shop.conf", null);
        Change tls = new Change(Change.Kind.SETTINGS, "/etc/nginx/snippets/tls.conf", null);
        Change gzip = new Change(Change.Kind.SETTINGS, "/etc/nginx/conf.d/gzip.conf", null);
        assertEquals("shop.conf changed since it started", ServiceWords.since(List.of(shopConf), report));
        assertEquals("shop.conf and 1 more changed since it started", ServiceWords.since(List.of(shopConf, tls), report));
        assertEquals("shop.conf and 2 more changed since it started", ServiceWords.since(List.of(shopConf, tls, gzip), report));
    }

    @Test
    void everyReasonIsSaidShortAndWhole() {
        UnitFacts facts = new UnitFacts(Map.of("WorkingDirectory", "/srv/shop", "TimeoutStartUSec", "30s", "MemoryMax", "536870912"));
        for (Fault.Kind kind : Fault.Kind.values()) {
            Fault fault = new Fault(kind, "/srv/shop/run", "shop", 8000);
            assertFalse(ServiceWords.brief(fault).isBlank(), kind + " in the list");
            assertTrue(ServiceWords.brief(fault).length() <= 32, kind + " is short in the list: " + ServiceWords.brief(fault));
            assertFalse(ServiceWords.whole(fault, facts, "nginx").isBlank(), kind + " in its picture");
        }
        assertEquals("port 8000 is taken by nginx", ServiceWords.whole(new Fault(Fault.Kind.PORT_TAKEN, "", "", 8000), facts, "nginx"));
        assertEquals("not ready after 30 s", ServiceWords.whole(new Fault(Fault.Kind.TOO_SLOW, "", "", 0), facts, ""));
        assertEquals("command not found", ServiceWords.brief(new Fault(Fault.Kind.CODE, "", "", 127)));
        assertEquals("killed", ServiceWords.brief(new Fault(Fault.Kind.SIGNAL, "", "", 9)));
    }

    @Test
    void eachCabinetHasAName() {
        assertEquals(Cabinet.Kind.values().length, Arrays.stream(Cabinet.Kind.values()).map(ServicesList::word).distinct().count());
    }

    @Test
    void oneThatFellDuringTheDayIsToldOnlyWhenThatIsKnown() {
        assertEquals("", fell("always").words(), "a clean end is started again too: nobody knows whether it failed");
        assertTrue(fell("on-failure").words().startsWith("fell "), fell("on-failure").words());
    }

    private Said fell(String policy) {
        ServiceUnit unit = ServiceUnit.of("a.service", "", "loaded", "active", "running").withBoot(BootState.ENABLED);
        java.time.format.DateTimeFormatter stamp = java.time.format.DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm:ss 'UTC'",
                java.util.Locale.ENGLISH).withZone(java.time.ZoneOffset.UTC);
        ServicesReport one = new ServicesReport(List.of(unit), Map.of(unit.name(), new UnitFacts(Map.of("NRestarts", "1", "Restart",
                policy, "ActiveEnterTimestamp", stamp.format(report.host().now().minusSeconds(7200))))), Map.of(), List.of(), null,
                report.host(), List.of());
        return ServiceWords.said(unit, one, List.of());
    }
}
