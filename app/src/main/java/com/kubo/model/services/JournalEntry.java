package com.kubo.model.services;

import com.kubo.model.shell.LogLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One line of a journal, taken apart: the day and the time, the process that wrote it, how bad it is, and what it
 * says. What every line repeats (the machine's name, a second clock written by the program itself) is left out.
 *
 * @param day     2026-11-24, empty when the line carries no date
 * @param time    09:23:46, empty when the line carries none
 * @param process who wrote it, without its pid; empty for a line that says nothing of it
 * @param times   how many times in a row it was written; 0 for the mark of a start of the server, which nobody wrote
 */
public record JournalEntry(String day, String time, String process, LogLine.Level level, String message, int times) {

    /** What a journal answered. */
    public record Read(List<JournalEntry> entries, boolean closed) {

        public Read {
            entries = List.copyOf(entries);
        }
    }

    /** {@code 2026-11-24T09:23:46+0100 host process[721]: message}. */
    private static final Pattern LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2}:\\d{2})\\S*\\s+\\S+\\s+([^\\s:\\[]+)(?:\\[\\d+])?:\\s?(.*)$");

    /** What journalctl puts between what was written before the server started again and what was written after. */
    private static final Pattern START = Pattern.compile("-- (?:Boot [0-9a-f]+|Reboot) --");

    /** The fields of a line written the way Go programs write them. */
    private static final Pattern FIELD = Pattern.compile("([A-Za-z_][\\w.]*)=(\"(?:[^\"\\\\]|\\\\.)*\"|\\S*)");

    /**
     * Reads what journalctl printed, in short-iso.
     *
     * <p>Run by an account outside the adm and systemd-journal groups it shows that account's own lines after a
     * hint saying so. The hint is not a line of the journal: it is told apart, as {@code closed}.
     */
    public static Read read(String text) {
        boolean closed = text.contains("not seeing messages from other users")
                || text.contains("insufficient permissions") || text.contains("No journal files were opened");
        List<JournalEntry> entries = new ArrayList<>();
        boolean hint = false;
        for (String row : text.split("\\R")) {
            String trimmed = row.strip();
            if (trimmed.startsWith("Hint:") || trimmed.startsWith("No journal files were")) {
                hint = true;
                continue;
            }
            if (hint && (row.startsWith(" ") || row.startsWith("\t"))) {
                continue;
            }
            hint = false;
            if (starts(trimmed)) {
                entries.add(new JournalEntry("", "", "", LogLine.Level.PLAIN, "", 0));
                continue;
            }
            // "-- No entries --", and on an older server "-- Logs begin at Mon 2026-11-02 …, end at … --".
            if (trimmed.isEmpty() || trimmed.startsWith("-- ") && trimmed.endsWith(" --") && row.startsWith("-- ")) {
                continue;
            }
            add(entries, of(row, entries));
        }
        return new Read(entries, closed);
    }

    /** Whether this line of a journal says that the server started again there. */
    public static boolean starts(String row) {
        return START.matcher(row).matches();
    }

    /** {@code 2026-11-12T09:58:01: message}, the way PM2 writes when it is asked for times; or anything else. */
    private static final Pattern DATED = Pattern.compile(
            "^\\[?(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2}:\\d{2})(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?]?:?\\s?(.*)$");

    /** The colours a program writes for a terminal. */
    private static final Pattern PAINT = Pattern.compile("\\x1B\\[[;\\d]*[A-Za-z]");

    /** Reads what a program wrote to a file of its own: a line an entry, with its time when it carries one. */
    public static List<JournalEntry> lines(String text) {
        List<JournalEntry> entries = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            String row = PAINT.matcher(raw).replaceAll("");
            if (row.isBlank()) {
                continue;
            }
            Matcher dated = DATED.matcher(row);
            JournalEntry above = entries.isEmpty() ? null : entries.get(entries.size() - 1);
            add(entries, dated.matches() ? new JournalEntry(dated.group(1), dated.group(2), "", level(dated.group(3)),
                    readable(dated.group(3)), 1) : new JournalEntry(above == null ? "" : above.day, "", "", level(row),
                    readable(row.stripTrailing()), 1));
        }
        return entries;
    }

    private static void add(List<JournalEntry> entries, JournalEntry entry) {
        JournalEntry last = entries.isEmpty() ? null : entries.get(entries.size() - 1);
        if (last != null && last.message.equals(entry.message) && last.process.equals(entry.process)
                && last.day.equals(entry.day)) {
            entries.set(entries.size() - 1, new JournalEntry(last.day, entry.time.isEmpty() ? last.time : entry.time,
                    last.process, last.level, last.message, last.times + 1));
            return;
        }
        entries.add(entry);
    }

    private static JournalEntry of(String row, List<JournalEntry> before) {
        Matcher line = LINE.matcher(row);
        if (line.matches()) {
            String message = line.group(4).strip();
            return new JournalEntry(line.group(1), line.group(2), line.group(3), level(message), readable(message), 1);
        }
        // The rest of a message written over several lines: it belongs to the moment above it.
        JournalEntry above = before.isEmpty() ? null : before.get(before.size() - 1);
        return new JournalEntry(above == null ? "" : above.day, "", above == null ? "" : above.process,
                level(row), row.stripTrailing(), 1);
    }

    /** {@code time="…" level=info msg="loading plugin" id=x} is "loading plugin  id=x". */
    static String readable(String message) {
        if (!message.contains("msg=")) {
            return message;
        }
        Matcher fields = FIELD.matcher(message);
        String said = null;
        StringBuilder rest = new StringBuilder();
        while (fields.find()) {
            String value = fields.group(2);
            switch (fields.group(1)) {
                case "msg" -> said = value.startsWith("\"") && value.length() >= 2
                        ? value.substring(1, value.length() - 1).replace("\\\"", "\"") : value;
                case "time", "ts", "level", "lvl" -> { }
                default -> rest.append("  ").append(fields.group());
            }
        }
        return said == null ? message : said + rest;
    }

    private static LogLine.Level level(String message) {
        Matcher fields = FIELD.matcher(message);
        while (fields.find()) {
            if (fields.group(1).equals("level") || fields.group(1).equals("lvl")) {
                return switch (fields.group(2).replace("\"", "").toLowerCase(Locale.ROOT)) {
                    case "error", "fatal", "panic", "critical" -> LogLine.Level.ERROR;
                    case "warn", "warning" -> LogLine.Level.WARN;
                    default -> LogLine.Level.PLAIN;
                };
            }
        }
        LogLine.Level level = LogLine.of(message).level();
        return level == LogLine.Level.INFO ? LogLine.Level.PLAIN : level;
    }
}
