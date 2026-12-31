package com.kubo.tasks;

import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.Kept;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What one run wrote, without the two words around it that say it started and how it ended: see
 * {@link com.kubo.model.tasks.Kept}.
 *
 * @param ended true when it said how it ended
 * @param code  what it ended with, -1 when it did not say
 * @param took  how long it lasted, null when that is not known
 */
public record Trace(List<JournalEntry> lines, boolean ended, int code, Duration took) {

    private static final Pattern ROW = Pattern.compile("^(\\S+)\\s+\\S+\\s+cron-[A-Za-z0-9_-]+(?:\\[\\d+])?:\\s?(.*)$");
    private static final String START = "start";
    private static final Pattern END = Pattern.compile("exit (\\d{1,10})");
    /** What a shell and runuser say of what they started, once it was stopped. */
    private static final Pattern STOPPED = Pattern.compile("\\s*(?:Session terminated, killing shell\\.\\.\\..*|\\.\\.\\.killed\\.|Terminated|Killed)");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSSSSS][XXX][XX]");

    public Trace {
        lines = List.copyOf(lines);
    }

    /** Lines that say nothing of how it went. */
    static Trace plain(List<JournalEntry> lines) {
        return new Trace(lines, false, -1, null);
    }

    /**
     * One run listened to from its first word to its last.
     *
     * @param code what the command around it ended with, for one that was stopped before it could say how it ended
     */
    static Trace heard(String text, int code, Duration took) {
        List<String> rows = new ArrayList<>(text.lines().filter(row -> !row.isBlank()).toList());
        if (!rows.isEmpty() && rows.get(0).equals(START)) {
            rows.remove(0);
        }
        int with = code;
        for (int i = rows.size() - 1; i >= Math.max(0, rows.size() - 4); i--) {
            Matcher end = END.matcher(rows.get(i));
            if (end.matches()) {
                // What comes after it is said by those who started it.
                with = (int) Long.parseLong(end.group(1));
                rows.subList(i, rows.size()).clear();
                break;
            }
        }
        return new Trace(JournalEntry.lines(String.join("\n", own(rows, with))), true, with, took);
    }

    /** Whether a line listened to is what the task wrote, as far as one line can say. */
    static boolean itsOwn(String line) {
        return !line.isBlank() && !line.equals(START) && !END.matcher(line).matches() && !STOPPED.matcher(line).matches();
    }

    /** What one that was stopped wrote, without what was said of it then. */
    private static List<String> own(List<String> rows, int code) {
        int last = rows.size();
        while (code == Kept.STOPPED && last > 0) {
            String row = rows.get(last - 1);
            Matcher match = ROW.matcher(row);
            if (!STOPPED.matcher(match.matches() ? match.group(2) : row).matches()) {
                break;
            }
            last--;
        }
        return rows.subList(0, last);
    }

    /** One run, as the journal has it. */
    public static Trace of(String text) {
        List<String> rows = new ArrayList<>(text.lines().filter(row -> !row.isBlank()).toList());
        Instant begun = null;
        Matcher first = rows.isEmpty() ? null : ROW.matcher(rows.get(0));
        if (first != null && first.matches() && first.group(2).equals(START)) {
            begun = time(first.group(1));
            rows.remove(0);
        }
        Matcher last = rows.isEmpty() ? null : ROW.matcher(rows.get(rows.size() - 1));
        Matcher end = last != null && last.matches() ? END.matcher(last.group(2)) : null;
        if (end == null || !end.matches()) {
            return plain(JournalEntry.read(String.join("\n", rows)).entries());
        }
        Instant ended = time(last.group(1));
        rows.remove(rows.size() - 1);
        int code = (int) Long.parseLong(end.group(1));
        return new Trace(JournalEntry.read(String.join("\n", own(rows, code))).entries(), true, code,
                begun == null || ended == null ? null : Duration.between(begun, ended));
    }

    private static Instant time(String text) {
        try {
            return OffsetDateTime.parse(text, TIME).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
