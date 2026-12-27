package com.kubo.model.tasks;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When a cron line runs, as cron reads its five fields: minute, hour, day of month, month, day of week.
 *
 * <p>The usual shapes are all understood: lists, ranges, steps, month and day names, Sunday as 0 or 7, and the
 * shortcuts {@code @hourly}, {@code @daily}, {@code @weekly}, {@code @monthly}, {@code @yearly}. Cron's own rule
 * for the two day fields is kept: when both are restricted, either one matching is enough, unless one of them starts
 * with a star, such as every other day, and then both have to.
 *
 * <p>{@code @reboot} is a schedule too, with no time: it has no next run on a clock. What a systemd timer has for a
 * calendar is read into the same fields when it has nothing more than them, see {@link #calendar}.
 */
public final class CronSchedule {

    private static final Map<String, String> SHORTCUTS = Map.of(
            "@yearly", "0 0 1 1 *", "@annually", "0 0 1 1 *", "@monthly", "0 0 1 * *",
            "@weekly", "0 0 * * 0", "@daily", "0 0 * * *", "@midnight", "0 0 * * *", "@hourly", "0 * * * *");
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
        "nov", "dec"};
    private static final String[] DAYS = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};

    private final String expression;
    private final boolean reboot;
    private final BitSet minutes;
    private final BitSet hours;
    private final BitSet days;
    private final BitSet months;
    /** Sunday is 0. */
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
        return read(text) != null;
    }

    /** The schedule, or null when cron would not take it. */
    public static CronSchedule read(String text) {
        try {
            return text == null ? null : parse(text);
        } catch (IllegalArgumentException e) {
            return null;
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

    // A systemd calendar

    private static final Pattern CALENDAR = Pattern.compile("^(?:([A-Za-z][A-Za-z.,]*)\\s+)?(?:(?:\\*|\\d{4})-)?([\\d*,./]+)-"
            + "([\\d*,./]+)\\s+([\\d*,./]+):([\\d*,./]+)(?::\\d{1,2})?$");
    private static final Map<String, String> CALENDAR_WORDS = Map.of("minutely", "* * * * *", "hourly", "0 * * * *",
            "daily", "0 0 * * *", "weekly", "0 0 * * 1", "monthly", "0 0 1 * *", "yearly", "0 0 1 1 *",
            "annually", "0 0 1 1 *", "quarterly", "0 0 1 1,4,7,10 *", "semiannually", "0 0 1 1,7 *");

    /**
     * The calendar of a systemd timer, the way systemctl prints it back: {@code Mon..Fri *-*-* 09,12:00:00}. Null when
     * it says something five fields do not: several times in a minute, a year, the last day of the month, another time
     * zone. The second it starts at is not kept.
     */
    public static CronSchedule calendar(String text) {
        String asked = text == null ? "" : text.strip();
        String known = CALENDAR_WORDS.get(asked.toLowerCase(Locale.ROOT));
        if (known != null) {
            return parse(known);
        }
        Matcher match = CALENDAR.matcher(asked);
        if (!match.matches() || asked.matches(".*\\b\\d{4}-.*")) {
            return null;
        }
        String weekdays = match.group(1) == null ? "*" : match.group(1).replace("..", "-");
        // Unlike cron, systemd wants both days right when both are asked for: five fields cannot say that.
        if (!weekdays.equals("*") && !match.group(3).equals("*")) {
            return null;
        }
        // A week that goes from Friday to Monday, which cron does not write.
        if (weekdays.matches("(?i).*\\b(?:sat|sun|fri|thu|wed|tue)-.*")) {
            weekdays = spelled(weekdays);
        }
        return read(String.join(" ", steps(match.group(5)), steps(match.group(4)), steps(match.group(3)),
                steps(match.group(2)), weekdays));
    }

    /** {@code 00/15} is every fifteen from 0, {@code 9..17} a range. */
    private static String steps(String field) {
        return field.replace("..", "-").replaceAll("\\b0+(\\d)", "$1");
    }

    private static String spelled(String weekdays) {
        List<String> each = new ArrayList<>();
        for (String part : weekdays.toLowerCase(Locale.ROOT).split(",")) {
            String[] ends = part.split("-");
            int from = number(ends[0].substring(0, Math.min(3, ends[0].length())), "weekday", DAYS);
            int to = number(ends[ends.length - 1].substring(0, Math.min(3, ends[ends.length - 1].length())), "weekday", DAYS);
            for (int day = from; ; day = (day + 1) % 7) {
                each.add(String.valueOf(day));
                if (day == to) {
                    break;
                }
            }
        }
        return String.join(",", each);
    }

    /** The same moments as systemd writes them, for a timer: {@code Mon,Thu *-*-* 03,15:00:00}. */
    public String toCalendar() {
        if (reboot || eitherDay()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        if (weekdays() != null) {
            List<String> names = new ArrayList<>();
            for (int day : new int[]{1, 2, 3, 4, 5, 6, 0}) {
                if (weekdays.get(day)) {
                    names.add(DAYS[day].substring(0, 1).toUpperCase(Locale.ROOT) + DAYS[day].substring(1));
                }
            }
            text.append(String.join(",", names)).append(' ');
        }
        return text.append("*-").append(months.cardinality() == 12 ? "*" : listed(months, true)).append('-')
                .append(days() == null ? "*" : listed(days, true)).append(' ')
                .append(hours.cardinality() == 24 ? "*" : listed(hours, true)).append(':')
                .append(minutes.cardinality() == 60 ? "*" : listed(minutes, true)).append(":00").toString();
    }

    private static String listed(BitSet set, boolean padded) {
        List<String> each = new ArrayList<>();
        set.stream().forEach(value -> each.add(padded ? two(value) : String.valueOf(value)));
        return String.join(",", each);
    }

    // Made from its cells

    /**
     * The schedule of these minutes, hours and days, written the way a person would write it.
     *
     * @param days     the days of the month, or null for any
     * @param months   the months, or null for any
     * @param weekdays the days of the week, Sunday being 0, or null for any
     */
    public static CronSchedule of(BitSet minutes, BitSet hours, BitSet days, BitSet months, BitSet weekdays) {
        return parse(String.join(" ", written(minutes, 0, 59), written(hours, 0, 23), written(days, 1, 31),
                written(months, 1, 12), weekdays == null || weekdays.cardinality() == 7 ? "*" : week(weekdays)));
    }

    /** One field: a star, a step, ranges and single values, the shortest there is. */
    private static String written(BitSet set, int low, int high) {
        if (set == null || set.cardinality() == high - low + 1) {
            return "*";
        }
        if (set.cardinality() >= 3) {
            int first = set.nextSetBit(0);
            int step = set.nextSetBit(first + 1) - first;
            boolean even = step > 1 && (high + 1 - low) % step == 0 && first < low + step;
            for (int value = first; even && value <= high; value++) {
                even = set.get(value) == ((value - first) % step == 0);
            }
            if (even) {
                return first == low ? "*/" + step : first + "-" + high + "/" + step;
            }
        }
        return ranges(set);
    }

    private static String ranges(BitSet set) {
        List<String> parts = new ArrayList<>();
        for (int from = set.nextSetBit(0); from >= 0; ) {
            int to = set.nextClearBit(from) - 1;
            if (to - from >= 2) {
                parts.add(from + "-" + to);
            } else {
                parts.add(String.valueOf(from));
                if (to > from) {
                    parts.add(String.valueOf(to));
                }
            }
            from = set.nextSetBit(to + 1);
        }
        return String.join(",", parts);
    }

    /** From Monday on, Sunday last. */
    private static String week(BitSet weekdays) {
        BitSet days = new BitSet(8);
        weekdays.stream().forEach(day -> days.set(day == 0 ? 7 : day));
        String text = ranges(days);
        return text.equals("7") ? "0" : text;
    }

    // What it says

    public String expression() {
        return expression;
    }

    public boolean atReboot() {
        return reboot;
    }

    public BitSet minutes() {
        return copy(minutes);
    }

    public BitSet hours() {
        return copy(hours);
    }

    /** The days of the month it is for, null when it is for any. */
    public BitSet days() {
        return days == null || days.cardinality() == 31 ? null : copy(days);
    }

    /** The months it is for, null when it is for all of them. */
    public BitSet months() {
        return months == null || months.cardinality() == 12 ? null : copy(months);
    }

    /** The days of the week it is for, Sunday being 0, null when it is for any. */
    public BitSet weekdays() {
        return weekdays == null || weekdays.cardinality() == 7 ? null : copy(weekdays);
    }

    /** True when a day is enough by its number or by its name; otherwise it has to be right by both. */
    public boolean eitherDay() {
        return !reboot && !anyDay && !anyWeekday;
    }

    private static BitSet copy(BitSet set) {
        return set == null ? new BitSet() : (BitSet) set.clone();
    }

    /** How many times it runs on a day it runs. */
    public int perDay() {
        return reboot ? 0 : minutes.cardinality() * hours.cardinality();
    }

    /** The minutes between two of its runs when they are always as far apart, all day long; 0 when they are not. */
    public int every() {
        if (reboot || hours.cardinality() != 24 && minutes.cardinality() != 1) {
            return 0;
        }
        if (hours.cardinality() == 24) {
            return apart(minutes, 60);
        }
        return apart(hours, 24) * 60;
    }

    private static int apart(BitSet set, int around) {
        int count = set.cardinality();
        if (count == 0 || around % count != 0) {
            return 0;
        }
        int step = around / count;
        int first = set.nextSetBit(0);
        for (int i = 0; i < count; i++) {
            if (!set.get(first + i * step)) {
                return 0;
            }
        }
        return step;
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
        return eitherDay() ? day || weekday : day && weekday;
    }

    /** The runs between two instants, in order, at most {@code limit} of them, on the clock of this zone. */
    public List<Instant> between(Instant from, Instant to, ZoneId zone, int limit) {
        List<Instant> found = new ArrayList<>();
        if (reboot || !from.isBefore(to)) {
            return found;
        }
        LocalDateTime cursor = LocalDateTime.ofInstant(from, zone).truncatedTo(ChronoUnit.MINUTES);
        if (instant(cursor, zone).isBefore(from)) {
            cursor = cursor.plusMinutes(1);
        }
        LocalDateTime end = LocalDateTime.ofInstant(to, zone);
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
                Instant at = instant(cursor, zone);
                // The hour a clock skips in spring starts what it had an hour later, once.
                if (found.isEmpty() || found.get(found.size() - 1).isBefore(at)) {
                    found.add(at);
                }
            }
            cursor = cursor.plusMinutes(1);
        }
        return found;
    }

    private static Instant instant(LocalDateTime time, ZoneId zone) {
        return time.atZone(zone).toInstant();
    }

    /** The next run after this instant, or null for {@code @reboot} or a date that never comes. */
    public Instant next(Instant after, ZoneId zone) {
        List<Instant> runs = next(after, zone, 1);
        return runs.isEmpty() ? null : runs.get(0);
    }

    /** The next runs after this instant, as many as asked for when there are. */
    public List<Instant> next(Instant after, ZoneId zone, int count) {
        return between(after.plusSeconds(1), after.plus(1500, ChronoUnit.DAYS), zone, count);
    }

    /** The last run before this instant, looking back at most this many days, or null. */
    public Instant previous(Instant before, ZoneId zone, int back) {
        Instant last = null;
        // Day by day backwards, so a schedule that runs every minute does not walk a whole week of minutes.
        for (int day = 0; day <= back && last == null; day++) {
            Instant dayStart = before.minus(day + 1L, ChronoUnit.DAYS);
            Instant dayEnd = before.minus(day, ChronoUnit.DAYS);
            List<Instant> runs = between(dayStart, dayEnd.minusSeconds(1), zone, 2000);
            if (!runs.isEmpty()) {
                last = runs.get(runs.size() - 1);
            }
        }
        return last;
    }

    /** The shortest time there is between two of its runs in a row, or null when it runs once or never. */
    public Duration shortest(Instant from, ZoneId zone) {
        if (reboot) {
            return null;
        }
        int even = every();
        if (even > 0) {
            return Duration.ofMinutes(even);
        }
        List<Instant> runs = next(from, zone, Math.min(200, perDay() + 1));
        Duration least = null;
        for (int i = 1; i < runs.size(); i++) {
            Duration gap = Duration.between(runs.get(i - 1), runs.get(i));
            least = least == null || gap.compareTo(least) < 0 ? gap : least;
        }
        return least;
    }

    static String two(int number) {
        return number < 10 ? "0" + number : String.valueOf(number);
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

    @Override
    public boolean equals(Object other) {
        return other instanceof CronSchedule one && reboot == one.reboot && (reboot || minutes.equals(one.minutes)
                && hours.equals(one.hours) && eitherDay() == one.eitherDay() && Objects.equals(days(), one.days())
                && Objects.equals(months(), one.months()) && Objects.equals(weekdays(), one.weekdays()));
    }

    @Override
    public int hashCode() {
        return Objects.hash(reboot, minutes, hours);
    }

    @Override
    public String toString() {
        return expression;
    }
}
