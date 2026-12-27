package com.kubo.tasks;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskHistoryTest {

    private static final long NOW = 1_798_100_000L;
    private static final String BOOT = "5b6a1f0c-aaaa-bbbb-cccc-0123456789ab";
    private static final List<String> NAMES = List.of("cron-backup", "cron-stock");
    private static final List<String> UNITS = List.of("restic.service");

    private final TaskHistory history = new TaskHistory();

    private Map<String, String> read(String answer) {
        return history.with(TaskReading.sections(answer), NAMES, UNITS);
    }

    private static String look(long at, String log, String own, String units) {
        return "@@answers\n@@at\n" + at + "\n@@alive\n@@since\n0\n@@boot\n" + BOOT + "\n@@log\n" + log + "@@syslog\n@@own\n" + own
                + "@@units\n" + units + "@@boots\n@@end\n";
    }

    private static String run(long at, Object end, int pid) {
        return "C\t" + at + "\t" + end + "\t" + pid + "\tnell\t/opt/stock.sh\n";
    }

    @Test
    void allThereIsIsAskedOnceThenOnlyWhatIsNew() {
        assertEquals("0 '-' '-'", history.next(NAMES, UNITS));
        read(look(NOW, run(NOW - 600, NOW - 590, 40), "", ""));
        assertEquals(NOW - 60 + " '-' '-'", history.next(NAMES, UNITS), "the starts of the machine are asked for once more");
        read(look(NOW + 60, "", "", ""));
        assertEquals(NOW + " '-' '" + BOOT + "'", history.next(List.of("cron-stock"), List.of()), "and then no more");
        assertTrue(history.next(List.of("cron-new"), UNITS).startsWith("0 "), "nothing is known of a new name");
        assertTrue(history.next(NAMES, List.of("other.service")).startsWith("0 "));
    }

    @Test
    void whatWasReadStaysAndAnEndIsAddedToItsRun() {
        read(look(NOW, run(NOW - 30, "", 52) + run(NOW - 600, NOW - 590, 40) + "F\t" + (NOW - 9_000) + "\n", "", ""));
        Map<String, String> all = read(look(NOW + 60, run(NOW + 30, NOW + 31, 60) + run(NOW - 30, NOW + 12, 52) + "F\t" + (NOW - 30)
                + "\n", "", ""));
        String log = all.get("log");
        assertTrue(log.contains(run(NOW - 30, NOW + 12, 52)), log);
        assertFalse(log.contains(run(NOW - 30, "", 52)), "a run is there once: " + log);
        assertTrue(log.contains(run(NOW - 600, NOW - 590, 40)) && log.contains(run(NOW + 30, NOW + 31, 60)), log);
        assertTrue(log.contains("F\t" + (NOW - 9_000) + "\n"), "how far back it goes does not change");
        // An answer that comes after a later one takes nothing back.
        log = read(look(NOW + 5, run(NOW - 30, "", 52), "", "")).get("log");
        assertTrue(log.contains(run(NOW - 30, NOW + 12, 52)) && log.contains(run(NOW + 30, NOW + 31, 60)), log);
    }

    @Test
    void whatRanAtTheLastLookIsAskedForFromItsStart() {
        read("@@answers\n@@at\n" + NOW + "\n@@alive\n 4210  4209  4210 nell   7200 /bin/sh -c /opt/backup.sh\n@@boot\n" + BOOT
                + "\n@@log\n@@boots\n[{\"first_entry\":1,\"last_entry\":2}]\n@@end\n");
        assertEquals(NOW - 60 + " '4210:" + (NOW - 7_205) + "' '" + BOOT + "'", history.next(NAMES, UNITS));
    }

    @Test
    void anAnswerCutShortIsKeptAndAskedForAgain() {
        read(look(NOW, "", "", ""));
        String cut = "@@answers\n@@at\n" + (NOW + 60) + "\n@@alive\n@@log\n" + run(NOW + 20, NOW + 21, 70) + "C\t" + (NOW + 10) + "\t\t6";
        String log = read(cut).get("log");
        assertEquals(run(NOW + 20, NOW + 21, 70), log, "half a line is no run");
        assertTrue(history.next(NAMES, UNITS).startsWith(NOW - 60 + " "), "from the last whole one");
        Map<String, String> silent = read("");
        assertEquals(log, silent.get("log"), "no answer takes nothing away");
        assertEquals(String.valueOf(NOW), silent.get("at"));
    }

    @Test
    void theLastWordsAreThoseOfTheLastRun() {
        String failed = "K\tcron-backup\t" + (NOW - 90) + "000000\ta1\texit 2\nK\tcron-backup\t" + (NOW - 95) + "000000\ta1\tstart\n";
        assertTrue(read(look(NOW, "", failed + "L\tcron-backup\tno space left\n", "")).get("own").contains("no space left"));
        assertTrue(read(look(NOW + 60, "", failed, "")).get("own").contains("no space left"), "read again, nothing new");
        String again = "K\tcron-backup\t" + (NOW + 70) + "000000\tb2\texit 1\nK\tcron-backup\t" + (NOW + 65) + "000000\tb2\tstart\n";
        String own = read(look(NOW + 120, "", again, "")).get("own");
        assertFalse(own.contains("no space left"), own);
        assertEquals(again + failed, own.strip() + "\n", "the newest first");
    }

    @Test
    void onlyTheNewestRunsAreKept() {
        StringBuilder log = new StringBuilder();
        IntStream.range(0, 90).forEach(i -> log.append(run(NOW - 60L * i, NOW - 60L * i + 1, i + 1)));
        String all = read(look(NOW, log.toString(), "", "")).get("log");
        assertEquals(60, all.lines().count());
        assertTrue(all.contains(run(NOW, NOW + 1, 1)) && !all.contains(run(NOW - 60L * 60, NOW - 60L * 60 + 1, 61)));
    }

    @Test
    void theStartsOfTheMachineAreReadAgainWhenItStartsAgain() {
        String boots = "[{\"first_entry\":1,\"last_entry\":2}]";
        String first = "@@answers\n@@at\n" + NOW + "\n@@alive\n@@boot\n" + BOOT + "\n@@log\nclosed\n@@boots\n" + boots + "\n@@end\n";
        assertEquals(boots, read(first).get("boots"));
        assertEquals("closed\n", read(look(NOW + 60, "closed\n", "", "")).get("log"));
        assertEquals(boots, read(look(NOW + 120, "", "", "")).get("boots"), "the same start: nothing to say again");
        assertEquals("", read(look(NOW + 180, "", "", "").replace(BOOT, "other")).get("boots"), "another one: not known yet");
    }
}
