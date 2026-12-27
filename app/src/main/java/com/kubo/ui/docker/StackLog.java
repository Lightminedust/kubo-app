package com.kubo.ui.docker;

import com.kubo.model.services.JournalEntry;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The lines Docker gives of a log; those of several containers are put back in the order they were written, each with its name. */
final class StackLog {

    /** {@code web 2026-12-22T19:15:04.123456789Z message}, as {@code ComposeCommands.logs} sends them. */
    private static final Pattern LINE = Pattern.compile("^(\\S+) (\\d{4}-\\d{2}-\\d{2}T\\S+) ?(.*)$");

    private static final Pattern DATED = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}T\\S+Z) ?(.*)$");
    private static final Pattern WHEN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?Z");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private record Line(String service, String at, String said) {
    }

    private StackLog() {
    }

    static List<JournalEntry> merge(String text) {
        List<Line> lines = new ArrayList<>();
        for (String row : text.split("\\R")) {
            Matcher line = LINE.matcher(row);
            if (line.matches() && !line.group(3).isBlank()) {
                lines.add(new Line(line.group(1), line.group(2), line.group(3)));
            }
        }
        // Docker writes every moment with the same number of digits, so their order is the order of time.
        lines.sort(Comparator.comparing(Line::at));
        List<JournalEntry> entries = new ArrayList<>();
        for (Line line : lines) {
            for (JournalEntry one : JournalEntry.lines(here(line.at()) + " " + line.said())) {
                entries.add(new JournalEntry(one.day(), one.time(), line.service(), one.level(), one.message(),
                        one.times()));
            }
        }
        return List.copyOf(entries);
    }

    /** The lines of one container, as {@code docker logs --timestamps} gives them. */
    static List<JournalEntry> alone(String text) {
        StringBuilder told = new StringBuilder();
        for (String row : text.split("\\R")) {
            Matcher line = DATED.matcher(row);
            told.append(line.matches() ? here(line.group(1)) + " " + line.group(2) : row).append('\n');
        }
        return List.copyOf(JournalEntry.lines(told.toString()));
    }

    /** When the first of these lines was written, null when none says. */
    static Instant first(String text) {
        Instant first = null;
        for (String row : text.split("\\R")) {
            Matcher line = WHEN.matcher(row);
            if (line.find()) {
                try {
                    Instant at = Instant.parse(line.group());
                    first = first == null || at.isBefore(first) ? at : first;
                } catch (DateTimeParseException other) {
                    // Not Docker's own.
                }
            }
        }
        return first;
    }

    /** Docker dates what a container writes in universal time: told in the time of this computer, like all the rest. */
    private static String here(String at) {
        try {
            return SECOND.format(Instant.parse(at).atZone(ZoneId.systemDefault()));
        } catch (DateTimeParseException other) {
            return at;
        }
    }
}
