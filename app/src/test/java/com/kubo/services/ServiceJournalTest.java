package com.kubo.services;

import com.kubo.command.CommandEntry;
import com.kubo.command.NoAnswer;
import com.kubo.command.OnlyReading;
import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The journal of a service: its newest files first, then only what is new or what is older, never twice the same. */
class ServiceJournalTest {

    /** 2026-12-24T10:00:00Z. */
    private static final long TEN = 1_798_106_400L;

    private final List<String> asked = new ArrayList<>();
    private final List<String> noted = new ArrayList<>();
    private final Deque<CommandEntry> answers = new ArrayDeque<>();
    private final ServiceJournal journal = new ServiceJournal((script, said, told) -> {
        assertTrue(OnlyReading.here(), "a reading may be stopped on the server");
        asked.add(script.lines().findFirst().orElseThrow());
        CommandEntry answer = answers.remove();
        noted.add(said + "\n" + told.apply(answer.output()));
        return answer;
    });

    @BeforeEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    private void answers(String output) {
        answers.add(new CommandEntry(Instant.now(), "", false, 0, output, "", Duration.ZERO));
    }

    private static String at(long seconds) {
        return "@@at " + (TEN + seconds) + " +0100\n";
    }

    /** What the script prints of a part: the newest first. */
    private static String part(int code, String... rows) {
        return "@@part\n" + String.join("\n", rows) + (rows.length == 0 ? "" : "\n") + "@@code " + code + "\n";
    }

    private static List<String> said(JournalText text) {
        return JournalEntry.read(text.text()).entries().stream().map(one -> one.time() + " " + one.message()).toList();
    }

    @Test
    void theLinesOfSeveralPartsAreInTheirOrder() {
        answers(at(0) + part(0, "2026-12-24T10:59:58+0100 shop web[7]: third", "2026-12-24T10:59:57+0100 shop web[7]: second",
                "    on two lines") + part(0, "-- No entries --") + part(0, "2026-12-24T09:00:00+0100 shop web[7]: first") + "@@end\n");
        JournalText text = journal.last("web.service", 200);
        assertEquals(List.of("09:00:00 first", "10:59:57 second", " on two lines".strip(), "10:59:58 third"),
                said(text).stream().map(String::strip).toList());
        assertNull(text.unreadBefore(), "all of it was looked at");
        assertEquals("set -- 'web.service' 200 0 0 2", asked.get(0));
        assertTrue(noted.get(0).startsWith("LC_ALL=C journalctl --unit 'web.service' --lines 200"), noted.get(0));
        assertFalse(noted.get(0).contains("@@"), "the log has the lines, not the marks between them");
    }

    @Test
    void whatWasNotLookedAtIsSaid() {
        answers(at(0) + part(0) + "@@from " + (TEN - 7_200) + "\n@@end\n");
        JournalText text = journal.last("web.service", 200);
        assertEquals(0, text.size());
        assertEquals("2026-12-24T09:00+01:00", text.unreadBefore().toString(), "on the server's clock");
        assertEquals("2026-12-24T11:00+01:00", text.readAt().toString());
    }

    @Test
    void aPartCutByTheClockKeepsWhatIsWhole() {
        answers(at(0) + part(0, "2026-12-24T10:59:58+0100 shop web[7]: new") + part(124, "2026-12-24T10:20:00+0100 shop web[7]: old",
                "2026-12-24T10:10:00+0100 shop web[7]: same second", "2026-12-24T10:10:00+0100 shop we") + "@@from " + (TEN - 1_000) + "\n@@end\n");
        JournalText text = journal.last("web.service", 200);
        assertEquals(List.of("10:20:00 old", "10:59:58 new"), said(text));
        assertEquals("2026-12-24T10:10:01+01:00", text.unreadBefore().toString());
    }

    @Test
    void aJournalTooSlowForItsNewestFilesIsNotAnEmptyOne() {
        answers(at(0) + part(124) + "@@end\n");
        NoAnswer why = assertThrows(NoAnswer.class, () -> journal.last("web.service", 200));
        assertEquals("the journal was not read in 20 s", why.getMessage());

        answers(at(0) + part(1) + "@@why Failed to open files: Bad message\n@@end\n");
        assertEquals("Failed to open files: Bad message", assertThrows(NoAnswer.class, () -> journal.last("web.service", 200)).getMessage());

        answers(at(0) + "@@part\n2026-12-24T10:59:58+0100 shop web[7]: ne");
        assertThrows(NoAnswer.class, () -> journal.last("web.service", 200), "it did not get to its end");
    }

    @Test
    void aLineCutUnderTheReadingIsNotAnEmptyJournal() {
        answers.add(new CommandEntry(Instant.now(), "", false, CommandEntry.NOT_RUN, "", "connection cut", Duration.ZERO));
        assertEquals("connection cut", assertThrows(NoAnswer.class, () -> journal.last("web.service", 200)).getMessage());
    }

    @Test
    void onlyWhatIsNewIsAskedForThen() {
        answers(at(0) + part(0, "2026-12-24T10:59:58+0100 shop web[7]: late", "2026-12-24T10:59:00+0100 shop web[7]: early")
                + "@@from " + (TEN - 7_200) + "\n@@end\n");
        JournalText held = journal.last("web.service", 3);
        // Five seconds are read again: what was on its way when the first reading was made is in them.
        answers(at(4) + part(0, "2026-12-24T11:00:02+0100 shop web[7]: new", "2026-12-24T10:59:58+0100 shop web[7]: on its way",
                "2026-12-24T10:59:58+0100 shop web[7]: late") + "@@end\n");
        JournalText now = journal.newer("web.service", 5, held);
        assertEquals("set -- 'web.service' 5 " + (TEN - 5) + " 0 2", asked.get(1));
        assertEquals(List.of("10:59:00 early", "10:59:58 late", "10:59:58 on its way", "11:00:02 new"), said(now));
        assertEquals(held.unreadBefore(), now.unreadBefore());

        // Nothing written since: the script has no file to read.
        answers(at(8) + "@@end\n");
        assertEquals(said(now).size(), journal.newer("web.service", 5, now).size());

        // More than what is kept: the oldest go, and what is before them is no longer the question.
        answers(at(12) + part(0, "2026-12-24T11:00:11+0100 shop web[7]: b", "2026-12-24T11:00:10+0100 shop web[7]: a",
                "2026-12-24T11:00:02+0100 shop web[7]: new") + "@@end\n");
        JournalText most = journal.newer("web.service", 5, now);
        assertEquals(List.of("10:59:58 late", "10:59:58 on its way", "11:00:02 new", "11:00:10 a", "11:00:11 b"), said(most));
        assertNull(most.unreadBefore());
    }

    @Test
    void asManyNewLinesAsAreKeptReplaceThemAll() {
        answers(at(0) + part(0, "2026-12-24T10:59:00+0100 shop web[7]: early") + "@@end\n");
        JournalText held = journal.last("web.service", 2);
        answers(at(60) + part(0, "2026-12-24T11:00:59+0100 shop web[7]: b", "2026-12-24T11:00:58+0100 shop web[7]: a") + "@@end\n");
        assertEquals(List.of("11:00:58 a", "11:00:59 b"), said(journal.newer("web.service", 2, held)), "there may be others between");
    }

    @Test
    void aClockSetBackIsReadAnew() {
        answers(at(0) + part(0, "2026-12-24T10:59:00+0100 shop web[7]: before") + "@@end\n");
        JournalText held = journal.last("web.service", 200);
        answers(at(-3_600) + "@@end\n");
        answers(at(-3_599) + part(0, "2026-12-24T10:00:01+0100 shop web[7]: after") + "@@end\n");
        assertEquals(List.of("10:00:01 after"), said(journal.newer("web.service", 200, held)));
    }

    @Test
    void olderLinesAreLookedForFromWhereReadingStopped() {
        answers(at(0) + part(0, "2026-12-24T10:59:00+0100 shop web[7]: new") + "@@from " + (TEN - 600) + "\n@@end\n");
        JournalText held = journal.last("web.service", 200);
        answers(at(9) + part(0) + part(0, "2026-12-23T08:00:00+0100 shop web[7]: old") + "@@from " + (TEN - 90_000) + "\n@@end\n");
        JournalText further = journal.further("web.service", 200, held);
        assertEquals("set -- 'web.service' 199 0 " + (TEN - 600) + " 10", asked.get(1));
        assertEquals(List.of("08:00:00 old", "10:59:00 new"), said(further));
        assertEquals("2026-12-23T10:00+01:00", further.unreadBefore().toString());
        // It is still what was read at the first moment: what was written since is asked for from there.
        assertEquals(held.readAt(), further.readAt());

        answers(at(20) + part(0) + "@@end\n");
        JournalText whole = journal.further("web.service", 200, further);
        assertNull(whole.unreadBefore());
        assertSame(whole, journal.further("web.service", 200, whole), "there is nothing left to look for");
        assertEquals(3, asked.size());
    }

    @Test
    void aJournalClosedToTheAccountIsReadWholeEachTime() {
        String closed = """
                @@plain
                Hint: You are currently not seeing messages from other users and the system.
                      Users in groups 'adm', 'systemd-journal' can see all messages.
                      Pass -q to turn off this notice.
                -- No entries --
                @@code 0
                @@end
                """;
        answers(at(0) + closed);
        JournalText held = journal.last("web.service", 200);
        assertTrue(JournalEntry.read(held.text()).closed());
        answers(at(4) + closed);
        journal.newer("web.service", 200, held);
        assertEquals(asked.get(0), asked.get(1));
    }

    @Test
    void theMarkOfAStartStaysBetweenItsNeighbours() {
        answers(at(0) + part(0, "2026-12-24T10:59:00+0100 shop web[7]: after", "-- Boot 0123456789abcdef0123456789abcdef --",
                "2026-12-24T10:00:00+0100 shop web[7]: before") + "@@end\n");
        List<JournalEntry> entries = JournalEntry.read(journal.last("web.service", 200).text()).entries();
        assertEquals(List.of(1, 0, 1), entries.stream().map(JournalEntry::times).toList());
        assertEquals("before", entries.get(0).message());
    }
}
