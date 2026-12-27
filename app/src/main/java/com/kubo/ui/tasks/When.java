package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Task;
import com.kubo.tasks.TaskWords;

import java.util.BitSet;
import java.util.List;

/** The choices that make a schedule, each one giving the schedule it makes. Nothing here is drawn. */
final class When {

    /** What can be picked by hand, a cell for each value. */
    enum Row {
        /** By its name, Monday first: Sunday is 7 here. */
        DAY(1, 7),
        /** By its number in the month. */
        DATE(1, 31), HOUR(0, 23), MINUTE(0, 59), MONTH(1, 12);

        final int first;
        final int last;

        Row(int first, int last) {
            this.first = first;
            this.last = last;
        }

        int size() {
            return last - first + 1;
        }
    }

    /** How often, in one word: the start of most schedules, and the whole of many. */
    enum Pace {
        MINUTE(1), MINUTES_5(5), MINUTES_10(10), MINUTES_15(15), MINUTES_30(30), HOUR(60), HOURS_2(120), HOURS_6(360),
        HOURS_12(720), DAY(0), WEEK(0), MONTH(0), YEAR(0), BOOT(0);

        /** The minutes between two runs, 0 for the ones that go by the calendar. */
        final int minutes;

        Pace(int minutes) {
            this.minutes = minutes;
        }
    }

    /** Where a task goes when nothing says otherwise: most of the others are done, and nobody is up. */
    static final CronSchedule USUAL = CronSchedule.parse("0 3 * * *");

    private When() {
    }

    /** Every day, at the hour of the night when the fewest of these run. */
    static CronSchedule quiet(List<Task> others) {
        CronSchedule best = USUAL;
        long least = Long.MAX_VALUE;
        for (int minute : new int[]{180, 210, 240, 270, 150, 120, 300, 330, 90, 60}) {
            int at = minute;
            long near = others.stream().filter(task -> !task.off() && task.schedule() != null && !task.schedule().atReboot()
                    && TaskWords.pace(task.schedule()) == null && near(task.schedule(), at)).count();
            if (near < least) {
                least = near;
                best = CronSchedule.parse(at % 60 + " " + at / 60 + " * * *");
            }
        }
        return best;
    }

    /** Whether it runs less than half an hour before or after this minute of the day. */
    private static boolean near(CronSchedule schedule, int minute) {
        for (int at = Math.max(0, minute - 29); at <= minute + 29; at++) {
            if (schedule.hours().get(at / 60) && schedule.minutes().get(at % 60)) {
                return true;
            }
        }
        return false;
    }

    /** The values of a row that are lit, all of them when the schedule asks nothing of it. */
    static BitSet lit(CronSchedule schedule, Row row) {
        BitSet set = switch (row) {
            case DAY -> named(schedule.weekdays());
            case DATE -> schedule.days();
            case HOUR -> schedule.hours();
            case MINUTE -> schedule.minutes();
            case MONTH -> schedule.months();
        };
        return set == null ? all(row) : (BitSet) set.clone();
    }

    static boolean whole(CronSchedule schedule, Row row) {
        return lit(schedule, row).cardinality() == row.size();
    }

    private static BitSet named(BitSet weekdays) {
        if (weekdays == null) {
            return null;
        }
        BitSet set = new BitSet();
        weekdays.stream().forEach(day -> set.set(day == 0 ? 7 : day));
        return set;
    }

    private static BitSet all(Row row) {
        BitSet set = new BitSet();
        set.set(row.first, row.last + 1);
        return set;
    }

    private static BitSet one(int value) {
        BitSet set = new BitSet();
        set.set(value);
        return set;
    }

    /**
     * A click on one value. Alone, an hour or a minute goes where the click is; with others, it comes or goes by itself, as
     * days always do. The last one that goes leaves the row whole.
     *
     * @param more true when it is asked for besides the one there is
     */
    static CronSchedule click(CronSchedule schedule, Row row, int value, boolean more) {
        BitSet lit = lit(schedule, row);
        boolean clock = row == Row.HOUR || row == Row.MINUTE;
        boolean single = lit.cardinality() == row.size() || even(lit, row) || clock && lit.cardinality() == 1 && !more;
        if (single) {
            return with(schedule, row, one(value));
        }
        lit.flip(value);
        if (lit.isEmpty()) {
            return clock ? schedule : with(schedule, row, null);
        }
        return with(schedule, row, lit);
    }

    /** Whether they come at an even pace, as every five minutes does: one that is picked then stands alone. */
    private static boolean even(BitSet lit, Row row) {
        if (lit.cardinality() < 3 || row != Row.HOUR && row != Row.MINUTE) {
            return false;
        }
        int first = lit.nextSetBit(0);
        int step = lit.nextSetBit(first + 1) - first;
        return step > 1 && row.size() % step == 0 && lit.cardinality() == row.size() / step
                && lit.stream().allMatch(value -> (value - first) % step == 0);
    }

    /** From one value to another, both included: what is drawn by dragging over a row. */
    static CronSchedule range(CronSchedule schedule, Row row, int from, int to) {
        BitSet set = new BitSet();
        set.set(Math.min(from, to), Math.max(from, to) + 1);
        return with(schedule, row, set);
    }

    private static CronSchedule with(CronSchedule from, Row row, BitSet set) {
        CronSchedule schedule = from.atReboot() ? USUAL : from;
        BitSet whole = set == null || set.cardinality() == row.size() ? null : set;
        BitSet weekdays = null;
        if (row == Row.DAY && whole != null) {
            weekdays = new BitSet();
            for (int day = whole.nextSetBit(0); day >= 0; day = whole.nextSetBit(day + 1)) {
                weekdays.set(day % 7);
            }
        }
        return CronSchedule.of(row == Row.MINUTE ? whole == null ? all(row) : whole : schedule.minutes(),
                row == Row.HOUR ? whole == null ? all(row) : whole : schedule.hours(),
                row == Row.DATE ? whole : schedule.days(), row == Row.MONTH ? whole : schedule.months(),
                row == Row.DAY ? weekdays : schedule.weekdays());
    }

    // By one word

    /** The word that says it, null when none does alone. */
    static Pace pace(CronSchedule schedule) {
        if (schedule.atReboot()) {
            return Pace.BOOT;
        }
        boolean dated = !whole(schedule, Row.DATE);
        boolean named = !whole(schedule, Row.DAY);
        if (schedule.months() != null) {
            return dated && !named && schedule.months().cardinality() == 1 ? Pace.YEAR : null;
        }
        if (dated || named) {
            return dated && named ? null : dated ? Pace.MONTH : Pace.WEEK;
        }
        for (Pace pace : Pace.values()) {
            if (pace.minutes > 0 && pace.minutes == schedule.every()) {
                return pace;
            }
        }
        return schedule.every() == 0 || schedule.perDay() == 1 ? Pace.DAY : null;
    }

    /**
     * The schedule a word stands for. The hour, the minute and the day it had stay what they were, as long as there was
     * one of each.
     *
     * @param today the day of the month and the month it is, for the first time a date is asked for
     */
    static CronSchedule at(Pace pace, CronSchedule from, java.time.LocalDate today) {
        if (pace == Pace.BOOT) {
            return CronSchedule.parse("@reboot");
        }
        boolean timed = !from.atReboot() && from.perDay() <= 4 && from.minutes().cardinality() == 1;
        BitSet minute = from.atReboot() || from.minutes().cardinality() > 1 ? one(0) : from.minutes();
        if (pace.minutes > 0) {
            BitSet minutes = minute;
            BitSet hours = new BitSet();
            if (pace.minutes < 60) {
                minutes = new BitSet();
                for (int at = 0; at < 60; at += pace.minutes) {
                    minutes.set(at);
                }
            }
            for (int at = 0; at < 24; at += Math.max(1, pace.minutes / 60)) {
                hours.set(at);
            }
            return CronSchedule.of(minutes, hours, null, null, null);
        }
        BitSet hours = timed ? from.hours() : USUAL.hours();
        BitSet weekdays = pace != Pace.WEEK ? null : from.atReboot() || from.weekdays() == null ? one(1) : from.weekdays();
        BitSet days = pace != Pace.MONTH && pace != Pace.YEAR ? null : from.atReboot() || from.days() == null ? one(1)
                : from.days();
        BitSet months = pace != Pace.YEAR ? null : one(today.getMonthValue() % 12 + 1);
        return CronSchedule.of(minute, hours, days, months, weekdays);
    }
}
