package com.kubo.here.tool;

import com.kubo.here.sh.Call;
import com.kubo.here.sh.Facts;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code date}: moments, written and read. */
final class Dates {

    record When(long seconds, int nanos) {
    }

    private static final String MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec";
    private static final Pattern DAY = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})(?::(\\d{2})(?:[.,](\\d{1,9}))?)?");
    private static final Pattern NAMED = Pattern.compile("(?:(\\d{1,2})[ -])?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?(?:[ -]+(\\d{1,2})(?![\\d:]))?,?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STEP = Pattern.compile("([+-]?)\\s*(\\d+|last|next|this)?\\s*(sec|second|min|minute|hour|day|week|fortnight|month|year)s?(\\s+ago)?\\b",
            Pattern.CASE_INSENSITIVE);

    private Dates() {
    }

    static int run(Call call) throws IOException {
        Options options = Options.of(call, "d:r:s:uRI::f:", "date>d", "reference>r", "set>s", "utc>u", "universal>u", "rfc-email>R", "iso-8601=?",
                "rfc-3339=");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        if (options.has("s")) {
            return call.fail("cannot set date: Operation not permitted");
        }
        ZoneId zone = options.has("u") ? ZoneOffset.UTC : zone(call.variable("TZ"));
        long millis = System.currentTimeMillis();
        Instant now = Instant.now();
        When when = new When(now.getEpochSecond(), now.getNano());
        if (options.get("r") != null) {
            Facts facts = call.disk().facts(call.path(options.get("r")), true);
            if (facts == null) {
                return call.fail(options.get("r") + ": No such file or directory");
            }
            when = new When(Math.floorDiv(facts.modified(), 1_000_000_000L), (int) Math.floorMod(facts.modified(), 1_000_000_000L));
        } else if (options.get("d") != null) {
            when = read(options.get("d"), zone);
            if (when == null) {
                return call.fail("invalid date '" + options.get("d") + "'");
            }
        }
        String how = "%a %b %e %H:%M:%S %Z %Y";
        String iso = options.get("I") != null ? options.get("I") : options.get("iso-8601");
        if (options.has("R")) {
            how = "%a, %d %b %Y %H:%M:%S %z";
        } else if (iso != null) {
            how = switch (iso) {
                case "s", "seconds" -> "%Y-%m-%dT%H:%M:%S%:z";
                case "ns" -> "%Y-%m-%dT%H:%M:%S,%N%:z";
                case "m", "minutes" -> "%Y-%m-%dT%H:%M%:z";
                case "h", "hours" -> "%Y-%m-%dT%H%:z";
                default -> "%Y-%m-%d";
            };
        } else if (options.get("rfc-3339") != null) {
            how = options.get("rfc-3339").startsWith("d") ? "%Y-%m-%d" : options.get("rfc-3339").startsWith("n") ? "%Y-%m-%d %H:%M:%S.%N%:z" : "%Y-%m-%d %H:%M:%S%:z";
        }
        for (String one : options.rest()) {
            if (!one.startsWith("+")) {
                return call.fail(millis > 0 && one.matches("\\d+") ? "cannot set date: Operation not permitted" : "invalid date '" + one + "'");
            }
            how = one.substring(1);
        }
        call.line(format(how, when.seconds(), when.nanos(), zone));
        return 0;
    }

    static ZoneId zone(String name) {
        if (name == null || name.isEmpty()) {
            return ZoneId.systemDefault();
        }
        try {
            return name.startsWith("UTC") && name.length() <= 4 ? ZoneOffset.UTC : ZoneId.of(name.startsWith(":") ? name.substring(1) : name);
        } catch (DateTimeException unknown) {
            return ZoneOffset.UTC;
        }
    }

    static String format(String how, long seconds, int nanos, ZoneId zone) {
        ZonedDateTime at = Instant.ofEpochSecond(seconds, nanos).atZone(zone);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < how.length(); i++) {
            char c = how.charAt(i);
            if (c != '%' || i + 1 >= how.length()) {
                out.append(c);
                continue;
            }
            int from = i++;
            char flag = 0;
            while (i < how.length() - 1 && "-_0^#".indexOf(how.charAt(i)) >= 0) {
                flag = how.charAt(i++);
            }
            int width = 0;
            while (i < how.length() - 1 && Character.isDigit(how.charAt(i))) {
                width = width * 10 + how.charAt(i++) - '0';
            }
            int colons = 0;
            while (i < how.length() - 1 && how.charAt(i) == ':') {
                colons++;
                i++;
            }
            char kind = how.charAt(i);
            String said = switch (kind) {
                case 'Y' -> String.valueOf(at.getYear());
                case 'C' -> two(at.getYear() / 100, flag, '0');
                case 'y' -> two(at.getYear() % 100, flag, '0');
                case 'm' -> two(at.getMonthValue(), flag, '0');
                case 'd' -> two(at.getDayOfMonth(), flag, '0');
                case 'e' -> two(at.getDayOfMonth(), flag, ' ');
                case 'H' -> two(at.getHour(), flag, '0');
                case 'k' -> two(at.getHour(), flag, ' ');
                case 'I' -> two((at.getHour() + 11) % 12 + 1, flag, '0');
                case 'l' -> two((at.getHour() + 11) % 12 + 1, flag, ' ');
                case 'M' -> two(at.getMinute(), flag, '0');
                case 'S' -> two(at.getSecond(), flag, '0');
                case 's' -> String.valueOf(seconds);
                case 'N' -> String.format("%09d", nanos).substring(0, width > 0 && width < 9 ? width : 9);
                case 'j' -> String.format("%03d", at.getDayOfYear());
                case 'u' -> String.valueOf(at.getDayOfWeek().getValue());
                case 'w' -> String.valueOf(at.getDayOfWeek().getValue() % 7);
                case 'a' -> at.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
                case 'A' -> at.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
                case 'b', 'h' -> at.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
                case 'B' -> at.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
                case 'p' -> at.getHour() < 12 ? "AM" : "PM";
                case 'P' -> at.getHour() < 12 ? "am" : "pm";
                case 'F' -> format("%Y-%m-%d", seconds, nanos, zone);
                case 'T', 'X' -> format("%H:%M:%S", seconds, nanos, zone);
                case 'D', 'x' -> format("%m/%d/%y", seconds, nanos, zone);
                case 'R' -> format("%H:%M", seconds, nanos, zone);
                case 'r' -> format("%I:%M:%S %p", seconds, nanos, zone);
                case 'c' -> format("%a %b %e %H:%M:%S %Y", seconds, nanos, zone);
                case 'G' -> String.valueOf(at.get(IsoFields.WEEK_BASED_YEAR));
                case 'V' -> two(at.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), flag, '0');
                case 'U' -> two((at.getDayOfYear() + 6 - at.getDayOfWeek().getValue() % 7) / 7, flag, '0');
                case 'W' -> two((at.getDayOfYear() + 6 - (at.getDayOfWeek().getValue() + 6) % 7) / 7, flag, '0');
                case 'z' -> {
                    int offset = at.getOffset().getTotalSeconds();
                    yield (offset < 0 ? "-" : "+") + String.format("%02d", Math.abs(offset) / 3600) + (colons > 0 ? ":" : "")
                            + String.format("%02d", Math.abs(offset) / 60 % 60);
                }
                case 'Z' -> zone.equals(ZoneOffset.UTC) ? "UTC" : java.util.TimeZone.getTimeZone(zone)
                        .getDisplayName(zone.getRules().isDaylightSavings(at.toInstant()), java.util.TimeZone.SHORT, Locale.ENGLISH);
                case 'n' -> "\n";
                case 't' -> "\t";
                case '%' -> "%";
                default -> how.substring(from, i + 1);
            };
            out.append(flag == '^' ? said.toUpperCase(Locale.ROOT) : said);
        }
        return out.toString();
    }

    private static String two(int value, char flag, char usual) {
        char fill = flag == '-' ? 0 : flag == '_' ? ' ' : flag == '0' ? '0' : usual;
        return value < 10 && fill != 0 ? String.valueOf(fill) + value : String.valueOf(value);
    }

    /** A moment as people write it, or null when it is none. */
    static When read(String text, ZoneId zone) {
        String said = text.strip();
        if (said.matches("@-?\\d+(\\.\\d+)?")) {
            int point = said.indexOf('.');
            String part = point < 0 ? "" : (said.substring(point + 1) + "000000000").substring(0, 9);
            return new When(Long.parseLong(said.substring(1, point < 0 ? said.length() : point)), part.isEmpty() ? 0 : Integer.parseInt(part));
        }
        ZonedDateTime now = ZonedDateTime.now(zone);
        try {
            StringBuilder rest = new StringBuilder(said.replaceAll("\\([^)]*\\)", " ").replace("UTC", " Z ").replace("GMT", " Z ") + " ");
            ZoneId its = zone;
            Matcher offset = Pattern.compile("(?<=[\\d ])(?:Z|([+-])(\\d{2}):?(\\d{2}))(?= |$)").matcher(rest);
            if (offset.find() && rest.indexOf(":") >= 0 && offset.start() > rest.indexOf(":")) {
                its = offset.group(1) == null ? ZoneOffset.UTC : ZoneOffset.of(offset.group(1) + offset.group(2) + ":" + offset.group(3));
                rest.replace(offset.start(), offset.end(), " ");
            }
            LocalDateTime at = null;
            Matcher day = DAY.matcher(rest);
            if (day.find()) {
                at = LocalDateTime.of(Integer.parseInt(day.group(1)), Integer.parseInt(day.group(2)), Integer.parseInt(day.group(3)), 0, 0);
                rest.replace(day.start(), day.end(), " ");
            }
            LocalTime time = null;
            Matcher clock = TIME.matcher(rest);
            if (clock.find()) {
                String part = clock.group(4) == null ? "0" : (clock.group(4) + "000000000").substring(0, 9);
                time = LocalTime.of(Integer.parseInt(clock.group(1)), Integer.parseInt(clock.group(2)),
                        clock.group(3) == null ? 0 : Integer.parseInt(clock.group(3)), Integer.parseInt(part));
                rest.replace(clock.start(), clock.end(), " ");
            }
            if (at == null) {
                Matcher named = NAMED.matcher(rest);
                if (named.find()) {
                    int month = MONTHS.indexOf(named.group(2).toLowerCase(Locale.ROOT)) / 3 + 1;
                    String number = named.group(1) != null ? named.group(1) : named.group(3) == null ? "1" : named.group(3);
                    rest.replace(named.start(), named.end(), " ");
                    Matcher year = Pattern.compile("\\b(\\d{4})\\b").matcher(rest);
                    int its4 = now.getYear();
                    if (year.find()) {
                        its4 = Integer.parseInt(year.group(1));
                        rest.replace(year.start(), year.end(), " ");
                    }
                    at = LocalDateTime.of(its4, month, Integer.parseInt(number), 0, 0);
                }
            }
            boolean moved = at != null || time != null;
            ZonedDateTime when = at == null ? time == null ? now : now.with(time) : at.with(time == null ? LocalTime.MIN : time).atZone(its);
            if (at == null && time != null) {
                when = when.withZoneSameLocal(its);
            }
            String left = rest.toString().replaceAll("(?i)\\b(mon|tue|wed|thu|fri|sat|sun)[a-z]*\\b,?", " ").replaceAll("(?i)\\b(at|on|and|t)\\b", " ").strip();
            if (left.toLowerCase(Locale.ROOT).matches("(?s).*\\b(now|today|midnight|noon|yesterday|tomorrow)\\b.*")) {
                String low = left.toLowerCase(Locale.ROOT);
                when = low.contains("yesterday") ? when.minusDays(1) : low.contains("tomorrow") ? when.plusDays(1) : when;
                when = low.contains("midnight") ? when.truncatedTo(ChronoUnit.DAYS) : when;
                left = left.replaceAll("(?i)\\b(now|today|midnight|noon|yesterday|tomorrow)\\b", " ").strip();
                moved = true;
            }
            Matcher step = STEP.matcher(left);
            StringBuilder unread = new StringBuilder();
            int from = 0;
            while (step.find()) {
                unread.append(left, from, step.start());
                from = step.end();
                String many = step.group(2) == null ? "1" : step.group(2).toLowerCase(Locale.ROOT);
                long by = many.equals("last") ? -1 : many.equals("next") ? 1 : many.equals("this") ? 0 : Long.parseLong(many);
                by = "-".equals(step.group(1)) != (step.group(4) != null) ? -by : by;
                when = switch (step.group(3).toLowerCase(Locale.ROOT)) {
                    case "sec", "second" -> when.plusSeconds(by);
                    case "min", "minute" -> when.plusMinutes(by);
                    case "hour" -> when.plusHours(by);
                    case "day" -> when.plusDays(by);
                    case "week" -> when.plusWeeks(by);
                    case "fortnight" -> when.plusWeeks(2 * by);
                    case "month" -> when.plusMonths(by);
                    default -> when.plusYears(by);
                };
                moved = true;
            }
            unread.append(left.substring(from));
            return !unread.toString().isBlank() || !moved && !said.isEmpty() ? null : new When(when.toEpochSecond(), when.getNano());
        } catch (DateTimeException | NumberFormatException odd) {
            return null;
        }
    }
}
