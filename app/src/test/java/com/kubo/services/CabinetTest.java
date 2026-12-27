package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.BootState;
import com.kubo.model.services.Cabinet;
import com.kubo.model.services.Cabinet.Kind;
import com.kubo.model.services.Change;
import com.kubo.model.services.Host;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Where a service is looked for. */
class CabinetTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");
    private static final Map<String, String> OURS = Map.of("FragmentPath", "/etc/systemd/system/x.service");

    private final Map<ServiceUnit, Map<String, String>> all = new LinkedHashMap<>();

    private CabinetTest up(String name, Map<String, String> said) {
        all.put(ServiceUnit.of(name + ".service", "", "loaded", "active", "running").withBoot(BootState.ENABLED), said);
        return this;
    }

    private CabinetTest idle(String name, String load, String sub, BootState boot, Map<String, String> said) {
        all.put(ServiceUnit.of(name + ".service", "", load, sub.equals("exited") ? "active" : sub.equals("failed") ? "failed"
                : "inactive", sub).withBoot(boot).withType(said.getOrDefault("Type", "")), said);
        return this;
    }

    private List<Cabinet> cabinets(Map<String, List<Change>> changes) {
        Map<String, UnitFacts> facts = new LinkedHashMap<>();
        all.forEach((unit, said) -> facts.put(unit.name(), new UnitFacts(said)));
        return Cabinet.of(new ServicesReport(List.copyOf(all.keySet()), facts, Map.of(), List.of(), null, new Host(NOW,
                ZoneOffset.UTC, "", 1, 0, 0, 0, 0, 0, 0), List.of()), changes);
    }

    private static List<String> names(Cabinet cabinet) {
        return cabinet.units().stream().map(ServiceUnit::shortName).toList();
    }

    @Test
    void whatRunsIsSortedByWhatItIsFor() {
        up("dbus", Map.of()).up("nginx", Map.of()).up("shop-stats", OURS).up("ssh", Map.of()).up("postgresql@16-main", Map.of())
                .up("grafana-server", Map.of()).up("smbd", Map.of());
        List<Cabinet> cabinets = cabinets(Map.of());
        assertEquals(List.of(Kind.WRITTEN, Kind.SERVERS, Kind.DOORS, Kind.OTHERS, Kind.SYSTEM), cabinets.stream().map(Cabinet::kind)
                .toList());
        assertEquals(List.of("nginx", "postgresql@16-main"), names(cabinets.get(1)), "by name");
        assertEquals(List.of("grafana-server", "smbd"), names(cabinets.get(3)));
    }

    @Test
    void whatSomethingIsToBeDoneAboutComesFirstTheWorstBeforeTheOthers() {
        up("shop-web", OURS);
        idle("docs", "loaded", "dead", BootState.ENABLED, Map.of());
        all.put(ServiceUnit.of("shop-sync.service", "", "loaded", "active", "running").withBoot(BootState.DISABLED), OURS);
        idle("shop-mailer", "loaded", "failed", BootState.ENABLED, OURS);
        up("shop-feed", Map.of("NRestarts", "412", "ActiveEnterTimestamp", "Thu 2026-12-24 11:59:57 UTC"));
        up("nginx", Map.of()).up("dbus", Map.of());
        Change change = new Change(Change.Kind.PROGRAM, "/usr/sbin/nginx", NOW);
        List<Cabinet> cabinets = cabinets(Map.of("nginx.service", List.of(change), "dbus.service", List.of(change)));

        assertEquals(Kind.LOOK, cabinets.get(0).kind());
        assertEquals(List.of("shop-mailer", "shop-feed", "docs", "shop-sync", "nginx"), names(cabinets.get(0)));
        assertEquals(Kind.SYSTEM, cabinets.get(cabinets.size() - 1).kind(), "an update of the system is told with the updates");
    }

    @Test
    void whatIsAtRestSaysWhy() {
        idle("certbot", "loaded", "dead", BootState.STATIC, Map.of());
        idle("apache2", "loaded", "dead", BootState.DISABLED, Map.of());
        idle("ufw", "loaded", "exited", BootState.ENABLED, Map.of("Type", "oneshot"));
        idle("firewalld", "not-found", "dead", BootState.UNKNOWN, Map.of());
        idle("rc-local", "masked", "dead", BootState.MASKED, Map.of());
        List<Cabinet> cabinets = cabinets(Map.of());
        assertEquals(List.of(Kind.OFF, Kind.FINISHED, Kind.ON_DEMAND, Kind.MASKED, Kind.MISSING), cabinets.stream()
                .map(Cabinet::kind).toList());
        assertTrue(cabinets.stream().allMatch(cabinet -> cabinet.kind().rest()));
        assertFalse(Kind.SYSTEM.rest());
    }

    @Test
    void oneWrittenHereStaysThereWhileItWaitsForItsHour() {
        idle("shop-backup", "loaded", "dead", BootState.STATIC, Map.of("Type", "oneshot", "FragmentPath",
                "/etc/systemd/system/shop-backup.service")).up("shop-web", OURS);
        assertEquals(List.of("shop-web", "shop-backup"), names(cabinets(Map.of()).get(0)), "after those that run");
    }

    @Test
    void snapUnitsAreNotSomebodysEvenInTheSameFolder() {
        assertFalse(new UnitFacts(Map.of("FragmentPath", "/etc/systemd/system/snap.lxd.daemon.service"))
                .written("snap.lxd.daemon.service"));
        assertTrue(new UnitFacts(Map.of("FragmentPath", "/etc/systemd/system/backup.service")).written("backup.service"));
    }

    @Test
    void theLargestNumberIsNotASize() {
        assertEquals(48234496, new UnitFacts(Map.of("MemoryCurrent", "48234496")).memory());
        assertEquals(-1, new UnitFacts(Map.of("MemoryCurrent", "[not set]")).memory());
        assertEquals(-1, new UnitFacts(Map.of("MemoryCurrent", "18446744073709551615")).memory());
        assertEquals(-1, new UnitFacts(Map.of("MemoryMax", "infinity")).memoryLimit());
    }

    @Test
    void kindsAreToldByName() {
        assertEquals(ServiceKind.WEB, ServiceKind.of("php8.2-fpm.service"));
        assertEquals(ServiceKind.DATA, ServiceKind.of("postgresql@17-main.service"));
        assertEquals(ServiceKind.APP, ServiceKind.of("pm2-nell.service"));
        assertEquals(ServiceKind.WAY_IN, ServiceKind.of("ssh.service"));
        assertEquals(ServiceKind.SYSTEM, ServiceKind.of("systemd-resolved.service"));
        assertEquals(ServiceKind.OTHER, ServiceKind.of("shop-stats.service"));
        assertEquals(ServiceKind.FILES, ServiceKind.of("smbd.service"));
        assertEquals(ServiceKind.NETWORK, ServiceKind.of("unbound.service"));
        assertEquals(ServiceKind.WATCH, ServiceKind.of("grafana-server.service"));
        assertEquals(ServiceKind.GAUGE, ServiceKind.of("node_exporter.service"));
        assertEquals(ServiceKind.GAUGE, ServiceKind.of("prometheus-postgres-exporter.service"));
        assertEquals(ServiceKind.OTHER, ServiceKind.of(null));
    }

    @Test
    void whatIsInAContainerIsToldByItsImage() {
        assertEquals(ServiceKind.DATA, ServiceKind.ofImage("postgres"));
        assertEquals(ServiceKind.DATA, ServiceKind.ofImage("docker.io/library/postgres:16-alpine"));
        assertEquals(ServiceKind.WEB, ServiceKind.ofImage("registry.example.com:5000/base/nginx:1.27"));
        assertEquals(ServiceKind.GAUGE, ServiceKind.ofImage("prom/node-exporter@sha256:" + "a".repeat(64)));
        assertEquals(ServiceKind.OTHER, ServiceKind.ofImage("ghcr.io/example/shop:2.1"));
        assertEquals(ServiceKind.OTHER, ServiceKind.ofImage(null));
    }
}
