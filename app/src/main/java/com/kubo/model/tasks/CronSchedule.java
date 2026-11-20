package com.kubo.model.tasks;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * When a cron line runs, as cron reads its five fields: minute, hour, day of month, month, day of week.
 *
 * <p>The usual shapes are all understood: lists, ranges, steps, month and day names, Sunday as 0 or 7, and the
 * shortcuts {@code @hourly}, {@code @daily}, {@code @weekly}, {@code @monthly}, {@code @yearly}. Cron's own rule
 * for the two day fields is kept: when both are restricted, either one matching is enough.
 *
 * <p>{@code @reboot} is a schedule too, with no time: it has no next run on a clock.
 */
public final class CronSchedule {

    private static final Map<String, String> SHORTCUTS = Map.of(
            "@yearly", "0 0 1 1 *", "@annually", "0 0 1 1 *", "@monthly", "0 0 1 * *",
            "@weekly", "0 0 * * 0", "@daily", "0 0 * * *", "@midnight", "0 0 * * *", "@hourly", "0 * * * *");
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
        "nov", "dec"};
    private static final String[] DAYS = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};
    private static final String[] DAY_WORDS = {"sunday", "monday", "tuesday", "wednesday", "thursday", "friday",
        "saturday"};

    private final String expression;
    private final boolean reboot;
    private final BitSet minutes;
    private final BitSet hours;
    private final BitSet days;
    private final BitSet months;
    private final BitSet weekdays;
    private final boolean anyDay;
    private final boolean anyWeekday;

    private CronSchedule(String expression, boolean reboot, BitSet minutes, BitSet hours, BitSet days,
                         BitSet months, BitSet weekdays, boolean anyDay, boolean anyWeekday) {
        this.expression = expression;
        this.reboot = reboot;
        this.minutes = minutes;
        this.hours = hours;
        this.days = days;
        this.months = months;
        this.weekdays = weekdays;
        this.anyDay = anyDay;
        this.anyWeekday = anyWeekday;
    }

    /**
     * Reads a schedule.
     *
     * @throws IllegalArgumentException when cron would not take it, with what is wrong in words
     */
    public static CronSchedule parse(String text) {
        String expression = Objects.requireNonNull(text, "text").strip().replaceAll("\\s+", " ");
        if (expression.equalsIgnoreCase("@reboot")) {
            return new CronSchedule("@reboot", true, null, null, null, null, null, true, true);
        }
        String fields = SHORTCUTS.getOrDefault(expression.toLowerCase(Locale.ROOT), expression);
        String[] parts = fields.split(" ");
        if (parts.length != 5) {
            throw new IllegalArgumentException("a schedule has five fields: minute hour day month weekday");
        }
        BitSet weekdays = field(parts[4], 0, 7, DAYS, "weekday");
        if (weekdays.get(7)) {
            weekdays.set(0);
            weekdays.clear(7);
        }
        return new CronSchedule(expression, false, field(parts[0], 0, 59, null, "minute"),
                field(parts[1], 0, 23, null, "hour"), field(parts[2], 1, 31, null, "day"),
                field(parts[3], 1, 12, MONTHS, "month"), weekdays, parts[2].startsWith("*"),
                parts[4].startsWith("*"));
    }

    /** True when cron would take this schedule. */
    public static boolean valid(String text) {
        try {
            parse(text);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static BitSet field(String text, int low, int high, String[] names, String what) {
        BitSet set = new BitSet(high + 1);
        for (String part : text.split(",", -1)) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException("an empty item in the " + what + " field");
            }
            int step = 1;
            String range = part;
            int slash = part.indexOf('/');
            if (slash >= 0) {
                step = number(part.substring(slash + 1), what, null);
                range = part.substring(0, slash);
                if (step < 1) {
                    throw new IllegalArgumentException("a step of 0 in the " + what + " field");
                }
            }
            int from;
            int to;
            if (range.equals("*")) {
                from = low;
                to = high;
            } else if (range.contains("-")) {
                String[] ends = range.split("-", 2);
                from = number(ends[0], what, names);
                to = number(ends[1], what, names);
            } else {
                from = number(range, what, names);
                to = slash >= 0 ? high : from;
            }
            if (from < low || to > high || from > to) {
                throw new IllegalArgumentException("the " + what + " field goes from " + low + " to " + high);
            }
            for (int value = from; value <= to; value += step) {
                set.set(value);
            }
        }
        return set;
    }

    private static int number(String text, String what, String[] names) {
        if (names != null) {
            for (int i = 0; i < names.length; i++) {
                if (names[i].equalsIgnoreCase(text)) {
                    return names == MONTHS ? i + 1 : i;
                }
            }
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("“" + text + "” is not a " + what);
        }
    }

    public String expression() {
        return expression;
    }

    public boolean atReboot() {
        return reboot;
    }

    /** True when cron starts it at this minute, read on the server's clock. */
    public boolean matches(LocalDateTime time) {
        if (reboot) {
            return false;
        }
        return minutes.get(time.getMinute()) && hours.get(time.getHour()) && months.get(time.getMonthValue())
                && dayMatches(time.toLocalDate());
    }

    private boolean dayMatches(LocalDate date) {
        boolean day = days.get(date.getDayOfMonth());
        boolean weekday = weekdays.get(date.getDayOfWeek().getValue() % 7);
        if (anyDay && anyWeekday) {
            return true;
        }
        if (anyDay) {
            return weekday;
        }
        if (anyWeekday) {
            return day;
        }
        return day || weekday;
    }

    /**
     * The runs between two instants, in order, at most {@code limit} of them. Read on the server's clock, with
     * the offset it gave.
     */
    public List<java.time.Instant> between(java.time.Instant from, java.time.Instant to, ZoneOffset offset,
                                           int limit) {
        List<java.time.Instant> found = new ArrayList<>();
        if (reboot || !from.isBefore(to)) {
            return found;
        }
        LocalDateTime cursor = LocalDateTime.ofInstant(from, offset).truncatedTo(ChronoUnit.MINUTES);
        if (cursor.toInstant(offset).isBefore(from)) {
            cursor = cursor.plusMinutes(1);
        }
        LocalDateTime end = LocalDateTime.ofInstant(to, offset);
        while (!cursor.isAfter(end) && found.size() < limit) {
            if (!months.get(cursor.getMonthValue())) {
                cursor = cursor.withDayOfMonth(1).toLocalDate().plusMonths(1).atStartOfDay();
                continue;
            }
            if (!dayMatches(cursor.toLocalDate())) {
                cursor = cursor.toLocalDate().plusDays(1).atStartOfDay();
                continue;
            }
            if (!hours.get(cursor.getHour())) {
                cursor = cursor.truncatedTo(ChronoUnit.HOURS).plusHours(1);
                continue;
            }
            if (minutes.get(cursor.getMinute())) {
                found.add(cursor.toInstant(offset));
            }
            cursor = cursor.plusMinutes(1);
        }
        return found;
    }

    /** The next run after this instant, or null for {@code @reboot} or a date that never comes. */
    public java.time.Instant next(java.time.Instant after, ZoneOffset offset) {
        List<java.time.Instant> runs = between(after.plusSeconds(1), after.plus(1500, ChronoUnit.DAYS), offset, 1);
        return runs.isEmpty() ? null : runs.get(0);
    }

    /** The last run before this instant, looking back at most this many days, or null. */
    public java.time.Instant previous(java.time.Instant before, ZoneOffset offset, int days) {
        java.time.Instant last = null;
        // Day by day backwards, so a schedule that runs every minute does not walk a whole week of minutes.
        for (int back = 0; back <= days && last == null; back++) {
            java.time.Instant dayStart = before.minus(back + 1, ChronoUnit.DAYS);
            java.time.Instant dayEnd = before.minus(back, ChronoUnit.DAYS);
            List<java.time.Instant> runs = between(dayStart, dayEnd.minusSeconds(1), offset, 2000);
            if (!runs.isEmpty()) {
                last = runs.get(runs.size() - 1);
            }
        }
        return last;
    }

    /**
     * The schedule in a few words, for the shapes people write most: every 5 minutes, every hour at :15, every
     * day at 03:00, mondays at 04:30, the 1st of the month at 00:00. Anything else is left as the expression,
     * which says it better than a paraphrase would.
     */
    public String words() {
        if (reboot) {
            return "at every boot";
        }
        String[] parts = SHORTCUTS.getOrDefault(expression.toLowerCase(Locale.ROOT), expression).split(" ");
        String minute = parts[0];
        String hour = parts[1];
        boolean everyMonth = parts[3].equals("*");
        if (!everyMonth) {
            return expression;
        }
        boolean plainDay = parts[2].equals("*");
        boolean plainWeekday = parts[4].equals("*");
        if (plainDay && plainWeekday) {
            if (minute.equals("*") && hour.equals("*")) {
                return "every minute";
            }
            if (minute.startsWith("*/") && hour.equals("*")) {
                return "every " + minute.substring(2) + " minutes";
            }
            if (isNumber(minute) && hour.equals("*")) {
                return minute.equals("0") ? "every hour" : "every hour at :" + two(minute);
            }
            if (isNumber(minute) && hour.startsWith("*/")) {
                return "every " + hour.substring(2) + " hours at :" + two(minute);
            }
        }
        if (!isNumber(minute) || !isNumbers(hour)) {
            return expression;
        }
        String times = times(hour, minute);
        if (plainDay && plainWeekday) {
            return "every day at " + times;
        }
        if (plainDay && isNumbers(parts[4])) {
            List<String> names = new ArrayList<>();
            for (String day : parts[4].split(",")) {
                int value = Integer.parseInt(day) % 7;
                names.add(DAY_WORDS[value] + "s");
            }
            return String.join(", ", names) + " at " + times;
        }
        if (plainWeekday && isNumber(parts[2])) {
            return "the " + ordinal(Integer.parseInt(parts[2])) + " of every month at " + times;
        }
        return expression;
    }

    private static String times(String hours, String minute) {
        List<String> all = new ArrayList<>();
        for (String hour : hours.split(",")) {
            all.add(two(hour) + ":" + two(minute));
        }
        return String.join(", ", all);
    }

    private static boolean isNumber(String text) {
        return text.matches("\\d{1,2}");
    }

    private static boolean isNumbers(String text) {
        return text.matches("\\d{1,2}(,\\d{1,2})*");
    }

    private static String two(String number) {
        return number.length() == 1 ? "0" + number : number;
    }

    private static String ordinal(int day) {
        if (day >= 11 && day <= 13) {
            return day + "th";
        }
        return day + switch (day % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
    }

    /** The five fields for a run every day at this time. */
    public static String daily(LocalTime time) {
        return time.getMinute() + " " + time.getHour() + " * * *";
    }

    /** The five fields for a run every week, on this day, at this time. */
    public static String weekly(DayOfWeek day, LocalTime time) {
        return time.getMinute() + " " + time.getHour() + " * * " + (day.getValue() % 7);
    }

    /** The five fields for a run every month, on this day, at this time. */
    public static String monthly(int day, LocalTime time) {
        return time.getMinute() + " " + time.getHour() + " " + day + " * *";
    }
}
