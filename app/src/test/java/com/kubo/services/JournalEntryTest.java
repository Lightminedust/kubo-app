package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.JournalEntry;
import com.kubo.model.shell.LogLine;
import org.junit.jupiter.api.Test;

import java.util.List;

/** How a journal is read. */
class JournalEntryTest {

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
    void whatJournalctlAddsIsNotALineOfTheJournal() {
        JournalEntry.Read read = JournalEntry.read("""
                -- Logs begin at Mon 2026-11-02 08:00:00 CET, end at Tue 2026-11-24 09:23:46 CET. --
                2026-11-23T09:23:46+0100 vmi web[7]: ready
                -- Reboot --
                2026-11-24T09:23:46+0100 vmi web[7]: ready
                2026-11-24T09:23:47+0100 vmi web[7]: -- done --
                """);
        assertEquals(List.of(1, 0, 1, 1), read.entries().stream().map(JournalEntry::times).toList(),
                "a start of the server is told apart from the same line written twice");
        assertEquals("-- done --", read.entries().get(3).message());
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
