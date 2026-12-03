package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.BootState;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.Shelf;
import com.kubo.model.services.Standing;
import com.kubo.model.services.UnitFacts;
import com.kubo.model.shell.LogLine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/** Where a service is looked for, and how its journal is read. */
class ServiceShelvesTest {

    private static ServiceUnit running(String name) {
        return ServiceUnit.of(name, "", "loaded", "active", "running").withBoot(BootState.ENABLED);
    }

    private static ServiceUnit idle(String name, String load, String sub, BootState boot) {
        return ServiceUnit.of(name, "", load, sub.equals("exited") ? "active" : "inactive", sub).withBoot(boot);
    }

    @Test
    void whatWasWrittenHereComesFirstAndTheSystemIsPutAway() {
        Map<String, UnitFacts> facts = ServiceCommands.parseFacts("""
                Id=gemme-stats.service
                FragmentPath=/etc/systemd/system/gemme-stats.service
                MemoryCurrent=48234496

                Id=nginx.service
                FragmentPath=/usr/lib/systemd/system/nginx.service
                MemoryCurrent=[not set]

                Id=dbus.service
                FragmentPath=/usr/lib/systemd/system/dbus.service
                MemoryCurrent=18446744073709551615
                """);
        assertEquals(48234496, facts.get("gemme-stats.service").memory());
        assertEquals(-1, facts.get("nginx.service").memory());
        assertEquals(-1, facts.get("dbus.service").memory(), "the largest number is not a size");

        List<Shelf> shelves = Shelf.of(Standing.RUNNING, List.of(running("dbus.service"), running("nginx.service"),
                running("gemme-stats.service"), running("ssh.service"), running("postgresql@16-main.service")), facts);
        assertEquals(List.of(Shelf.Kind.WRITTEN, Shelf.Kind.SERVERS, Shelf.Kind.DOORS, Shelf.Kind.SYSTEM),
                shelves.stream().map(Shelf::kind).toList());
        assertEquals(2, shelves.get(1).units().size());
        assertTrue(shelves.get(3).away());
        assertFalse(shelves.get(0).away());
    }

    @Test
    void snapUnitsAreNotSomebodysEvenInTheSameFolder() {
        UnitFacts facts = new UnitFacts("/etc/systemd/system/snap.lxd.daemon.service", -1);
        assertFalse(facts.written("snap.lxd.daemon.service"));
        assertTrue(new UnitFacts("/etc/systemd/system/backup.service", -1).written("backup.service"));
    }

    @Test
    void idleServicesSayWhy() {
        List<Shelf> shelves = Shelf.of(Standing.IDLE, List.of(
                idle("certbot.service", "loaded", "dead", BootState.STATIC),
                idle("apache2.service", "loaded", "dead", BootState.DISABLED),
                idle("ufw.service", "loaded", "exited", BootState.ENABLED),
                idle("firewalld.service", "not-found", "dead", BootState.UNKNOWN),
                idle("rc-local.service", "masked", "dead", BootState.MASKED)), Map.of());
        assertEquals(List.of(Shelf.Kind.OFF, Shelf.Kind.FINISHED, Shelf.Kind.ON_DEMAND, Shelf.Kind.MASKED,
                Shelf.Kind.MISSING), shelves.stream().map(Shelf::kind).toList());
    }

    @Test
    void oneShelfAloneIsNeverPutAway() {
        List<Shelf> shelves = Shelf.of(Standing.RUNNING, List.of(running("dbus.service")), Map.of());
        assertFalse(shelves.get(0).away());
        assertEquals(Shelf.Kind.ALL, Shelf.of(Standing.FAILED, List.of(running("x.service")), Map.of()).get(0).kind());
    }

    @Test
    void kindsAreToldByName() {
        assertEquals(ServiceKind.WEB, ServiceKind.of("php8.2-fpm.service"));
        assertEquals(ServiceKind.DATA, ServiceKind.of("postgresql@17-main.service"));
        assertEquals(ServiceKind.APP, ServiceKind.of("pm2-xana.service"));
        assertEquals(ServiceKind.WAY_IN, ServiceKind.of("ssh.service"));
        assertEquals(ServiceKind.SYSTEM, ServiceKind.of("systemd-resolved.service"));
        assertEquals(ServiceKind.OTHER, ServiceKind.of("gemme-stats.service"));
    }

    @Test
    void aJournalIsReadForItsTimesAndItsMessages() {
        JournalEntry.Read read = JournalEntry.read("""
                2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.1+01:00" level=info msg="loading plugin" id=io.a
                2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.2+01:00" level=warning msg="failed to load" id=io.b
                2026-11-24T09:23:46+0100 vmi systemd[1]: Started containerd.service.
                2026-11-25T09:23:47+01:00 vmi containerd[721]: cleaning up
                2026-11-25T09:23:48+01:00 vmi containerd[721]: cleaning up
                  a second line of it
                """);
        assertFalse(read.closed());
        assertEquals(5, read.entries().size());
        JournalEntry first = read.entries().get(0);
        assertEquals("2026-11-24", first.day());
        assertEquals("09:23:46", first.time());
        assertEquals("containerd", first.process());
        assertEquals("loading plugin  id=io.a", first.message());
        assertEquals(LogLine.Level.PLAIN, first.level());
        assertEquals(LogLine.Level.WARN, read.entries().get(1).level(), "its own level, not the word failed");
        assertEquals("systemd", read.entries().get(2).process());
        assertEquals(2, read.entries().get(3).times());
        assertEquals("09:23:48", read.entries().get(3).time());
        assertEquals("", read.entries().get(4).time());
    }

    @Test
    void aProgramsOwnLogIsReadWithOrWithoutTimes() {
        List<JournalEntry> dated = JournalEntry.lines("""
                2026-11-12T09:58:01: listening on 127.0.0.1:3000
                2026-11-12 09:59:40.120 +00:00: warn: slow query
                    at somewhere
                """);
        assertEquals(3, dated.size());
        assertEquals("09:58:01", dated.get(0).time());
        assertEquals("listening on 127.0.0.1:3000", dated.get(0).message());
        assertEquals(LogLine.Level.WARN, dated.get(1).level());
        assertEquals("", dated.get(2).time());
        assertEquals("2026-11-12", dated.get(2).day());

        List<JournalEntry> bare = JournalEntry.lines("\u001B[32mready\u001B[0m\n\nready\n");
        assertEquals(1, bare.size());
        assertEquals("ready", bare.get(0).message(), "the colours are for a terminal");
        assertEquals(2, bare.get(0).times());
        assertEquals("", bare.get(0).time());
    }

    @Test
    void aClosedJournalIsNotItsHint() {
        JournalEntry.Read read = JournalEntry.read("""
                Hint: You are currently not seeing messages from other users and the system.
                      Users in groups 'adm', 'systemd-journal' can see all messages.
                      Pass -q to turn off this notice.
                -- No entries --
                """);
        assertTrue(read.closed());
        assertTrue(read.entries().isEmpty());
    }
}
