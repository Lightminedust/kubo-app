package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.Crontab;
import com.kubo.ui.tasks.When.Pace;
import com.kubo.ui.tasks.When.Row;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a click on the drawing of the hours makes of a schedule. */
class WhenTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static String click(String schedule, Row row, int value) {
        return When.click(CronSchedule.parse(schedule), row, value, false).expression();
    }

    private static String more(String schedule, Row row, int value) {
        return When.click(CronSchedule.parse(schedule), row, value, true).expression();
    }

    private static String at(Pace pace, String from) {
        return When.at(pace, CronSchedule.parse(from), TODAY).expression();
    }

    @Test
    void anHourGoesWhereTheClickIs() {
        assertEquals("0 5 * * *", click("0 3 * * *", Row.HOUR, 5));
        assertEquals("30 3 * * *", click("0 3 * * *", Row.MINUTE, 30));
        assertEquals("0 3,15 * * *", more("0 3 * * *", Row.HOUR, 15));
        assertEquals("0 15 * * *", click("0 3,15 * * *", Row.HOUR, 3), "among several, a click takes one away");
        assertEquals("0 3 * * *", more("0 3 * * *", Row.HOUR, 3), "the last hour stays");
    }

    @Test
    void anHourPickedAmongAllOfThemStandsAlone() {
        assertEquals("0 9 * * *", click("0 * * * *", Row.HOUR, 9));
        assertEquals("10 * * * *", click("*/5 * * * *", Row.MINUTE, 10));
        assertEquals("0 8 * * *", click("0 */2 * * *", Row.HOUR, 8));
    }

    @Test
    void daysComeAndGoOneByOne() {
        assertEquals("0 3 * * 1", click("0 3 * * *", Row.DAY, 1), "the first one picked is the only one");
        assertEquals("0 3 * * 1,5", click("0 3 * * 1", Row.DAY, 5));
        assertEquals("0 3 * * 1,7", click("0 3 * * 1", Row.DAY, 7), "sunday comes last");
        assertEquals("0 3 * * 5", click("0 3 * * 1,5", Row.DAY, 1));
        assertEquals("0 3 * * *", click("0 3 * * 1", Row.DAY, 1), "without any, it is every day again");
        assertEquals("0 3 15 * *", click("0 3 * * *", Row.DATE, 15));
        assertEquals("0 3 1 1,7 *", click("0 3 1 1 *", Row.MONTH, 7));
    }

    @Test
    void aWholeStretchIsDrawnAtOnce() {
        assertEquals("0 9-17 * * *", When.range(CronSchedule.parse("0 3 * * *"), Row.HOUR, 17, 9).expression());
        assertEquals("0 3 * * 1-5", When.range(CronSchedule.parse("0 3 * * *"), Row.DAY, 1, 5).expression());
        assertEquals("0 * * * *", When.range(CronSchedule.parse("0 3 * * *"), Row.HOUR, 0, 23).expression());
    }

    @Test
    void aWordKeepsTheHourThereWas() {
        assertEquals("30 4 * * 1", at(Pace.WEEK, "30 4 * * *"));
        assertEquals("30 4 1 * *", at(Pace.MONTH, "30 4 * * 1"));
        assertEquals("30 4 * * *", at(Pace.DAY, "30 4 1 * *"));
        assertEquals("30 4 1 1 *", at(Pace.YEAR, "30 4 * * *"), "next month");
        assertEquals("30 * * * *", at(Pace.HOUR, "30 4 * * *"));
        assertEquals("*/15 * * * *", at(Pace.MINUTES_15, "30 4 * * *"));
        assertEquals("30 */6 * * *", at(Pace.HOURS_6, "30 4 * * *"));
        assertEquals("@reboot", at(Pace.BOOT, "30 4 * * *"));
        assertEquals("0 3 * * *", at(Pace.DAY, "@reboot"));
        assertEquals("0 3 * * *", at(Pace.DAY, "*/5 * * * *"), "it had no hour of its own");
    }

    @Test
    void theWordThatSaysItIsLit() {
        for (Pace pace : Pace.values()) {
            assertEquals(pace, When.pace(When.at(pace, CronSchedule.parse("30 4 * * *"), TODAY)), pace.name());
        }
        assertEquals(Pace.DAY, When.pace(CronSchedule.parse("0 3,15 * * *")).minutes == 720 ? Pace.DAY : null, "twelve hours apart");
        assertNull(When.pace(CronSchedule.parse("0 3 1 * 1")), "either day: no word says it");
        assertNull(When.pace(CronSchedule.parse("0 3 * 1,7 *")));
    }

    @Test
    void aNewTaskIsOfferedAnHourWhenTheOthersAreDone() {
        assertEquals("0 3 * * *", When.quiet(List.of()).expression());
        assertEquals("0 4 * * *", When.quiet(tasks("0 3 * * * a", "10 3 * * * b", "20 3 * * 1 c")).expression());
        assertEquals("0 3 * * *", When.quiet(tasks("*/5 * * * * a", "#kubo-off 0 3 * * * b", "@reboot c")).expression(),
                "what runs all day is everywhere, and what is paused is nowhere");
        assertTrue(CronSchedule.valid(When.quiet(tasks("0 1-6 * * * a")).expression()));
    }

    private static List<Task> tasks(String... lines) {
        CronSource source = new CronSource(CronSource.Kind.USER, "nell", String.join("\n", lines) + "\n");
        return Task.of(new TasksReport(Instant.parse("2026-12-24T08:41:00Z"), ZoneOffset.UTC, "nell", TasksReport.Host.UNKNOWN,
                List.of(source), Crontab.jobs(source), List.of(), List.of(), Findings.NONE, List.of()));
    }
}
