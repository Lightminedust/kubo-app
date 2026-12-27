package com.kubo.tasks;

import com.kubo.model.tasks.CronRun;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A run of cron in a log file, for a server whose journal has none: the older way to write a date, or the newer one. */
final class Syslog {

    private static final Pattern CMD = Pattern.compile("\\[(\\d+)]: \\((\\S+)\\) CMD \\((.*)\\)\\s*$");
    private static final Pattern OLDER = Pattern.compile("^([A-Z][a-z]{2})\\s+(\\d{1,2}) (\\d{2}):(\\d{2}):(\\d{2}) ");
    private static final List<String> MONTHS = List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
            "Nov", "Dec");

    private Syslog() {
    }

    /** The run this line says, null when it says none. */
    static CronRun run(String line, Instant now, ZoneId zone) {
        Matcher cmd = CMD.matcher(line);
        Instant at = cmd.find() ? when(line, now, zone) : null;
        return at == null ? null : new CronRun(cmd.group(2), cmd.group(3).strip(), at, null, Integer.parseInt(cmd.group(1)));
    }

    private static Instant when(String line, Instant now, ZoneId zone) {
        try {
            Matcher older = OLDER.matcher(line);
            if (!older.find()) {
                return OffsetDateTime.parse(line.substring(0, line.indexOf(' '))).toInstant();
            }
            LocalDateTime here = LocalDateTime.ofInstant(now, zone);
            LocalDateTime at = LocalDateTime.of(here.getYear(), MONTHS.indexOf(older.group(1)) + 1,
                    Integer.parseInt(older.group(2)), Integer.parseInt(older.group(3)), Integer.parseInt(older.group(4)),
                    Integer.parseInt(older.group(5)));
            // The year is not written: a date to come is last year's.
            return (at.isAfter(here.plusDays(1)) ? at.minusYears(1) : at).atZone(zone).toInstant();
        } catch (DateTimeException | IndexOutOfBoundsException e) {
            return null;
        }
    }
}
