package com.kubo.here.windows;

import com.kubo.model.tasks.CronSchedule;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tasks of Windows in the words of systemd, and lines of a crontab as tasks of Windows. */
class JobsTest {

    /** Type, first moment, repeated every, every so many days, every so many weeks, weekdays, days of the month, months, weeks, last day. */
    private static String rule(String... parts) {
        return Jobs.rule(String.join("|", parts));
    }

    @Test
    void saysWhenATaskRuns() {
        assertEquals("*-*-* 03:30:00", rule("2", "2025-12-01T03:30:00", "", "1", "", "", "", "", "", ""));
        assertEquals("OnUnitActiveUSec=3d", rule("2", "2025-12-01T03:30:00", "", "3", "", "", "", "", "", ""));
        assertEquals("Mon,Fri *-*-* 09:00:00", rule("3", "2025-12-01T09:00:00", "", "", "1", "34", "", "", "", ""));
        assertEquals("*-*-01,15 06:00:00", rule("4", "2025-12-01T06:00:00", "", "", "", "", "16385", "4095", "", "False"));
        assertEquals("OnUnitActiveUSec=1h 30min", rule("2", "2025-12-01T03:30:00", "PT1H30M", "1", "", "", "", "", "", ""));
        assertEquals("OnBootUSec=0", rule("8", "", "", "", "", "", "", "", "", ""));
        assertEquals("OnStartupUSec=0", rule("9", "", "", "", "", "", "", "", "", ""));
        assertEquals("", rule("1", "no moment", "", "", "", "", "", "", "", ""));
    }

    private static Document task(String when, String command, Map<String, String> sets) throws Exception {
        String said = Jobs.task(new Jobs.Entry(1, CronSchedule.parse(when), when, command, when + " " + command, sets));
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(said.getBytes(StandardCharsets.UTF_8)));
    }

    private static int count(Document task, String name) {
        return task.getElementsByTagName(name).getLength();
    }

    @Test
    void writesALineAsATask() throws Exception {
        Document night = task("30 3 * * *", "backup.cmd \"C:\\Shop & Co\" 100\\% %rest", Map.of("LEVEL", "it's 9", "PATH", "x"));
        assertEquals(1, count(night, "ScheduleByDay"));
        assertTrue(night.getElementsByTagName("StartBoundary").item(0).getTextContent().endsWith("T03:30:00"));
        assertTrue(night.getElementsByTagName("Description").item(0).getTextContent().startsWith("30 3 * * * backup.cmd"));
        String[] given = night.getElementsByTagName("Arguments").item(0).getTextContent().split(" ");
        assertEquals("$env:LEVEL = 'it''s 9'; backup.cmd \"C:\\Shop & Co\" 100%",
                new String(Base64.getDecoder().decode(given[given.length - 1]), StandardCharsets.UTF_16LE));
    }

    /** One whose runs are kept is read out of the words a Linux needs for it. */
    @Test
    void writesALineWhoseRunsAreKept() throws Exception {
        Document kept = task("30 3 * * *", com.kubo.model.tasks.Kept.wrap("cron-shop", "'/C:/Shop & Co/save.ps1' it''s"), Map.of("LEVEL", "9"));
        String[] given = kept.getElementsByTagName("Arguments").item(0).getTextContent().split(" ");
        String around = new String(Base64.getDecoder().decode(given[given.length - 1]), StandardCharsets.UTF_16LE);
        assertTrue(around.contains("$env:LEVEL = '9'; "));
        assertTrue(around.contains("\\cron-shop.$(now).$PID.log"));
        java.util.regex.Matcher inside = java.util.regex.Pattern.compile("-EncodedCommand (\\S+) 2>&1").matcher(around);
        assertTrue(inside.find());
        assertTrue(new String(Base64.getDecoder().decode(inside.group(1)), StandardCharsets.UTF_16LE).contains("\n& 'C:/Shop & Co/save.ps1' it''s\n"));
        assertTrue(kept.getElementsByTagName("Description").item(0).getTextContent().contains("systemd-cat -t cron-shop "));
    }

    @Test
    void readsTheLinesOfACrontab() {
        java.util.List<Jobs.Entry> all = Jobs.entries("A=\"1 2\"\n# 0 1 * * * no\n\n0 1 * * * one\nB=x\n@daily two 5\\%\n");
        assertEquals(java.util.List.of("one", "two 5%"), all.stream().map(Jobs.Entry::bare).toList());
        assertEquals(Map.of("A", "1 2"), all.get(0).sets());
        assertEquals(Map.of("A", "1 2", "B", "x"), all.get(1).sets());
        assertEquals(4, all.get(0).number());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Jobs.entries("0 1 * * * x\n0 99 * * * y\n")).getMessage().startsWith("\"-\":2: "));
    }

    @Test
    void writesEachKindOfMoment() throws Exception {
        Document often = task("*/15 * * * *", "x", Map.of());
        assertEquals("PT15M", often.getElementsByTagName("Interval").item(0).getTextContent());
        Document week = task("0 9,18 * * 1-5", "x", Map.of());
        assertEquals(2, count(week, "ScheduleByWeek"));
        assertEquals(2, count(week, "Monday"));
        assertEquals(0, count(week, "Sunday"));
        // Cron runs on either of the two when both are said.
        Document either = task("0 6 1 * 0", "x", Map.of());
        assertEquals(1, count(either, "ScheduleByMonth"));
        assertEquals(1, count(either, "ScheduleByWeek"));
        assertEquals(1, count(task("@reboot", "x", Map.of()), "LogonTrigger"));
    }

    @Test
    void refusesMoreMomentsThanWindowsTakes() {
        assertThrows(IllegalArgumentException.class, () -> task("1,2,5,9,14 0-23 * * *", "x", Map.of()));
    }

    @Test
    void readsAMask() {
        assertEquals(24, Wall.bits("255.255.255.0"));
        assertEquals(20, Wall.bits("255.255.240.0"));
    }
}
