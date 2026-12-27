package com.kubo.model.tasks;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.BitSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CronScheduleTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(PARIS).toInstant();
    }

    private static List<String> next(String schedule, String from, int count) {
        return CronSchedule.parse(schedule).next(at(from), PARIS, count).stream()
                .map(one -> LocalDateTime.ofInstant(one, PARIS).toString()).toList();
    }

    private static BitSet set(int... values) {
        BitSet set = new BitSet();
        for (int value : values) {
            set.set(value);
        }
        return set;
    }

    // Its five fields

    @Test
    void theNextRunIsReadOnTheServersClock() {
        CronSchedule nightly = CronSchedule.parse("30 3 * * *");
        assertEquals(at("2026-11-18T03:30:00"), nightly.next(at("2026-11-17T12:00:00"), PARIS));
        assertEquals(at("2026-11-17T03:30:00"), nightly.previous(at("2026-11-17T12:00:00"), PARIS, 8));
        assertEquals(at("2026-11-18T03:30:00"), nightly.next(at("2026-11-17T03:30:00"), PARIS), "not the one that starts now");
    }

    @Test
    void stepsListsRangesAndNamesAreUnderstood() {
        assertEquals(List.of("2026-11-23T09:00", "2026-11-24T09:00"), next("0 9 * * mon-fri", "2026-11-21T10:00:00", 2),
                "after a saturday");
        assertEquals(List.of("2026-11-22T02:00", "2026-11-29T02:00"), next("0 2 * * 7", "2026-11-17T12:00:00", 2), "7 is sunday too");
        assertEquals(List.of("2027-03-01T00:00", "2027-09-01T00:00"), next("0 0 1 mar,sep *", "2026-11-17T12:00:00", 2));
        assertEquals(4, CronSchedule.parse("0 */6 * * *").between(at("2026-11-17T00:00:00"), at("2026-11-17T23:59:00"), PARIS,
                100).size());
        assertEquals(set(5, 15, 25, 35, 45, 55), CronSchedule.parse("5/10 * * * *").minutes(), "from 5 on, every ten");
        assertEquals(set(10, 20, 30), CronSchedule.parse("10-30/10 * * * *").minutes());
        assertEquals("@daily", CronSchedule.parse("@daily").expression());
        assertEquals(CronSchedule.parse("0 0 * * *"), CronSchedule.parse("@midnight"));
    }

    @Test
    void whenBothDaysAreAskedForEitherOneIsEnough() {
        CronSchedule either = CronSchedule.parse("0 6 1 * 1");
        assertTrue(either.eitherDay());
        assertTrue(either.matches(LocalDateTime.parse("2026-11-16T06:00:00")), "a monday");
        assertTrue(either.matches(LocalDateTime.parse("2026-12-01T06:00:00")), "the 1st");
        assertFalse(either.matches(LocalDateTime.parse("2026-11-17T06:00:00")));
    }

    @Test
    void aStarInADayFieldTakesTheOtherOneAtItsWord() {
        // Cron looks at the first letter of the field: "*/2" is a star, and both days have to be right.
        CronSchedule other = CronSchedule.parse("0 3 */2 * *");
        assertEquals(List.of("2026-11-19T03:00", "2026-11-21T03:00"), next("0 3 */2 * *", "2026-11-17T12:00:00", 2));
        assertFalse(other.eitherDay());
        CronSchedule both = CronSchedule.parse("0 3 */2 * 1");
        assertFalse(both.eitherDay());
        assertTrue(both.matches(LocalDateTime.parse("2026-11-23T03:00:00")), "a monday, and an odd day");
        assertFalse(both.matches(LocalDateTime.parse("2026-11-16T03:00:00")), "a monday, and an even day");
        assertNotEquals(CronSchedule.parse("0 3 1-31/2 * 1"), both, "without the star, either one is enough");
    }

    @Test
    void whatCronWouldRefuseIsSaidInWords() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("61 * * * *")).getMessage().contains("minute"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("0 25 * * *")).getMessage().contains("hour"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("* * *"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("*/0 * * * *"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("1,,2 * * * *"));
        assertThrows(IllegalArgumentException.class, () -> CronSchedule.parse("20-10 * * * *"));
        assertNull(CronSchedule.read("every night"));
        assertNull(CronSchedule.read(null));
        assertFalse(CronSchedule.valid("0 0 0 * *"), "there is no day 0");
    }

    @Test
    void atEveryBootHasNoTimeOfItsOwn() {
        CronSchedule boot = CronSchedule.parse("@reboot");
        assertTrue(boot.atReboot());
        assertNull(boot.next(Instant.now(), PARIS));
        assertNull(boot.shortest(Instant.now(), PARIS));
        assertEquals(0, boot.perDay());
        assertFalse(boot.matches(LocalDateTime.parse("2026-11-17T00:00:00")));
        assertEquals(boot, CronSchedule.parse("@REBOOT"));
        assertNotEquals(boot, CronSchedule.parse("@daily"));
    }

    // The clock that changes

    @Test
    void theHourASpringNightSkipsIsMadeUpForOnce() {
        // In Paris 02:00 becomes 03:00 on the 28th of March 2027.
        assertEquals(List.of("2027-03-27T02:30", "2027-03-28T03:30", "2027-03-29T02:30"),
                next("30 2 * * *", "2027-03-27T00:00:00", 3));
        List<String> all = next("*/30 * * * *", "2027-03-28T01:10:00", 4);
        assertEquals(List.of("2027-03-28T01:30", "2027-03-28T03:00", "2027-03-28T03:30", "2027-03-28T04:00"), all);
    }

    @Test
    void theHourAnAutumnNightHasTwiceIsNotCountedTwice() {
        // In Paris 03:00 becomes 02:00 on the 25th of October 2026.
        List<Instant> runs = CronSchedule.parse("30 2 * * *").next(at("2026-10-24T12:00:00"), PARIS, 2);
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), runs.get(0));
        assertEquals(Instant.parse("2026-10-26T01:30:00Z"), runs.get(1));
    }

    // How often

    @Test
    void anEvenPaceIsKnownAndAnUnevenOneIsNot() {
        assertEquals(5, CronSchedule.parse("*/5 * * * *").every());
        assertEquals(60, CronSchedule.parse("17 * * * *").every());
        assertEquals(360, CronSchedule.parse("0 */6 * * *").every());
        assertEquals(1440, CronSchedule.parse("0 3 * * *").every());
        assertEquals(0, CronSchedule.parse("*/7 * * * *").every(), "the last one of the hour is four minutes before the next");
        assertEquals(0, CronSchedule.parse("0,30 8-18 * * *").every());
        assertEquals(22, CronSchedule.parse("0,30 8-18 * * *").perDay());
        assertEquals(Duration.ofMinutes(30), CronSchedule.parse("0,30 8-18 * * *").shortest(at("2026-11-17T12:00:00"), PARIS));
        assertEquals(Duration.ofMinutes(4), CronSchedule.parse("*/7 * * * *").shortest(at("2026-11-17T12:00:00"), PARIS));
        assertNull(CronSchedule.parse("0 0 30 2 *").next(at("2026-11-17T12:00:00"), PARIS), "there is no 30th of February");
    }

    // Made from its cells

    @Test
    void whatIsPickedIsWrittenTheWayAPersonWould() {
        BitSet weekdays = set(1, 2, 3, 4, 5);
        assertEquals("30 2 * * *", CronSchedule.of(set(30), set(2), null, null, null).expression());
        assertEquals("0 2 * * 1-5", CronSchedule.of(set(0), set(2), null, null, weekdays).expression());
        assertEquals("0 2 * * 0", CronSchedule.of(set(0), set(2), null, null, set(0)).expression());
        assertEquals("0 2 * * 6,7", CronSchedule.of(set(0), set(2), null, null, set(0, 6)).expression());
        assertEquals("*/15 * * * *", CronSchedule.of(set(0, 15, 30, 45), null, null, null, null).expression());
        assertEquals("5-59/15 * * * *", CronSchedule.of(set(5, 20, 35, 50), null, null, null, null).expression());
        assertEquals("0 8-18 1 * *", CronSchedule.of(set(0), set(8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18), set(1), null,
                null).expression());
        assertEquals("0 3 1,15 1 *", CronSchedule.of(set(0), set(3), set(1, 15), set(1), null).expression());
        for (String one : List.of("*/5 * * * *", "0 */2 * * *", "7 4 1,15 * *", "0 9-17 * * 1-5", "30 6 * 1,7 *")) {
            CronSchedule read = CronSchedule.parse(one);
            assertEquals(read, CronSchedule.of(read.minutes(), read.hours(), read.days(), read.months(), read.weekdays()), one);
        }
    }

    // What systemd writes

    @Test
    void theCalendarOfATimerIsReadIntoTheSameFields() {
        assertEquals("0 3 * * *", CronSchedule.calendar("*-*-* 03:00:00").expression());
        assertEquals("0 9,12 * * Mon-Fri", CronSchedule.calendar("Mon..Fri *-*-* 09,12:00:00").expression());
        assertEquals(CronSchedule.parse("*/15 * * * *"), CronSchedule.calendar("*-*-* *:00/15:00"));
        assertEquals(CronSchedule.parse("0 0 1 1,4,7,10 *"), CronSchedule.calendar("quarterly"));
        assertEquals(CronSchedule.parse("0 0 * * 1"), CronSchedule.calendar("weekly"), "a week of systemd starts on monday");
        assertEquals(CronSchedule.parse("0 5 1 * *"), CronSchedule.calendar("*-*-01 05:00:00"));
        assertEquals(CronSchedule.parse("0 5 * * 5,6,0,1"), CronSchedule.calendar("Fri..Mon *-*-* 05:00:00"));
        assertEquals(CronSchedule.parse("30 4 * * 0"), CronSchedule.calendar("Sun *-*-* 04:30:12"), "its seconds are left out");
    }

    @Test
    void whatFiveFieldsCannotSayIsNotGuessed() {
        assertNull(CronSchedule.calendar("Mon *-*-01 05:00:00"), "both days have to be right there, and not in cron");
        assertNull(CronSchedule.calendar("*-*-* 05:00:00 UTC"));
        assertNull(CronSchedule.calendar("2027-01-01 00:00:00"));
        assertNull(CronSchedule.calendar("*-*~01 00:00:00"), "the last day of the month");
        assertNull(CronSchedule.calendar("*-*-* 03:00:00; *-*-* 15:30:00"));
        assertNull(CronSchedule.calendar(""));
        assertNull(CronSchedule.calendar(null));
    }

    @Test
    void aTimerIsGivenTheSameMoments() {
        assertEquals("*-*-* 03:00:00", CronSchedule.parse("0 3 * * *").toCalendar());
        assertEquals("Mon,Tue,Wed,Thu,Fri *-*-* 09,12:00:00", CronSchedule.parse("0 9,12 * * 1-5").toCalendar());
        assertEquals("*-*-01 05:30:00", CronSchedule.parse("30 5 1 * *").toCalendar());
        assertEquals("*-01-01 00:00:00", CronSchedule.parse("@yearly").toCalendar());
        assertEquals("*-*-* *:00,15,30,45:00", CronSchedule.parse("*/15 * * * *").toCalendar());
        assertNull(CronSchedule.parse("@reboot").toCalendar());
        assertNull(CronSchedule.parse("0 0 1 * 1").toCalendar(), "either day: systemd has no word for it");
        for (String one : List.of("*/5 * * * *", "0 */2 * * *", "7 4 1,15 * *", "0 9-17 * * 1-5", "30 6 * 1,7 *", "0 0 * * 0")) {
            CronSchedule read = CronSchedule.parse(one);
            assertEquals(read, CronSchedule.calendar(read.toCalendar()), one);
        }
    }

    @Test
    void aSimpleOffsetDoesForAServerWithoutAZone() {
        assertEquals(Instant.parse("2026-11-18T02:30:00Z"), CronSchedule.parse("30 3 * * *").next(
                Instant.parse("2026-11-17T12:00:00Z"), ZoneOffset.ofHours(1)));
    }
}
