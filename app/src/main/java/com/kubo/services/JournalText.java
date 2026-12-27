package com.kubo.services;

import static com.kubo.i18n.Words.t;

import com.kubo.command.NoAnswer;
import com.kubo.model.services.JournalEntry;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The last lines of one service's journal, and how far back they were looked for. The newest files are read first, and
 * reading stops once there is what was asked for or the disk has been kept busy long enough: what was not looked at is
 * told apart from what is not there.
 */
public final class JournalText {

    /** One entry with all the lines of its message, or the mark between two starts of the server. */
    private record Entry(long at, String text) {
    }

    private static final Pattern DATED = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:[+-]\\d{2}:?\\d{2}|Z))\\s.*");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[XXX][XX]");
    private static final Pattern ZONED = Pattern.compile("(\\d+) ([+-]\\d{4})");

    private final List<Entry> entries;
    private final String plain;
    private final long at;
    private final ZoneOffset zone;
    private final long from;

    private JournalText(List<Entry> entries, String plain, long at, ZoneOffset zone, long from) {
        this.entries = List.copyOf(entries);
        this.plain = plain;
        this.at = at;
        this.zone = zone;
        this.from = from;
    }

    /**
     * Reads what {@code journal.sh} printed.
     *
     * @throws NoAnswer when not even the newest files were read
     */
    public static JournalText read(String output) {
        long at = 0;
        long from = 0;
        ZoneOffset zone = ZoneOffset.UTC;
        List<Entry> found = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        String plain = null;
        boolean alone = false;
        boolean ended = false;
        String trouble = null;
        int parts = 0;
        for (String row : output.split("\\R")) {
            if (!row.startsWith("@@")) {
                rows.add(row);
                continue;
            }
            int space = row.indexOf(' ');
            String rest = space < 0 ? "" : row.substring(space + 1).strip();
            switch (space < 0 ? row : row.substring(0, space)) {
                case "@@at" -> {
                    Matcher zoned = ZONED.matcher(rest);
                    if (zoned.matches()) {
                        at = Long.parseLong(zoned.group(1));
                        zone = ZoneOffset.of(zoned.group(2));
                    }
                }
                case "@@plain" -> {
                    alone = true;
                    rows.clear();
                }
                case "@@part" -> {
                    parts++;
                    rows.clear();
                }
                case "@@code" -> {
                    if (alone) {
                        plain = String.join("\n", rows);
                        trouble = late(rest) && rows.isEmpty() ? tooLate() : null;
                        break;
                    }
                    List<Entry> part = entries(rows);
                    if (late(rest) && !part.isEmpty()) {
                        // Its last entry may be cut in the middle, and others of the same second may be missing.
                        long reached = part.get(part.size() - 1).at();
                        part.removeIf(entry -> entry.at() <= reached);
                        from = reached + 1;
                    } else if (!rest.equals("0") && parts == 1) {
                        trouble = late(rest) ? tooLate() : t("the server did not answer");
                    }
                    found.addAll(part);
                }
                case "@@why" -> trouble = parts == 1 ? rest : trouble;
                case "@@from" -> from = from == 0 ? number(rest) : from;
                case "@@end" -> ended = true;
                default -> { }
            }
        }
        if (trouble != null || !ended) {
            throw new NoAnswer(trouble == null ? t("the server did not answer") : trouble);
        }
        Collections.reverse(found);
        return new JournalText(found, plain, at, zone, from);
    }

    private static String tooLate() {
        return t("the journal was not read in {0} s", ServiceJournal.FIRST);
    }

    /** How {@code timeout} says that it ended what it was given. */
    private static boolean late(String code) {
        return code.equals("124") || code.equals("137");
    }

    /** The entries of a part, in the order it has them: the newest first. */
    private static List<Entry> entries(List<String> rows) {
        List<Entry> entries = new ArrayList<>();
        for (String row : rows) {
            Matcher dated = DATED.matcher(row);
            if (dated.matches()) {
                entries.add(new Entry(seconds(dated.group(1)), row));
            } else if (JournalEntry.starts(row) && !entries.isEmpty()) {
                entries.add(new Entry(entries.get(entries.size() - 1).at(), row));
            } else if (!row.startsWith("-- ") && !entries.isEmpty()) {
                Entry last = entries.remove(entries.size() - 1);
                entries.add(new Entry(last.at(), last.text() + "\n" + row));
            }
        }
        return entries;
    }

    private static long seconds(String stamp) {
        try {
            return OffsetDateTime.parse(stamp, STAMP).toEpochSecond();
        } catch (DateTimeException e) {
            return 0;
        }
    }

    private static long number(String text) {
        return text.matches("\\d{1,12}") ? Long.parseLong(text) : 0;
    }

    /** These lines with the ones written since {@code since}, the last {@code most} of them. */
    JournalText then(JournalText newer, long since, int most) {
        if (plain != null || newer.plain != null || newer.entries.size() >= most) {
            return newer;
        }
        // No line since, not even those that are held from then: no file of the journal was written to at all.
        List<Entry> all = entries.stream().filter(entry -> newer.entries.isEmpty() || entry.at() < since)
                .collect(Collectors.toList());
        all.addAll(newer.entries);
        int over = Math.max(0, all.size() - most);
        return new JournalText(all.subList(over, all.size()), null, newer.at, newer.zone, over > 0 ? 0 : from);
    }

    /** These lines after the ones that were read further back. */
    JournalText after(JournalText older) {
        if (older.plain != null) {
            return older;
        }
        List<Entry> all = new ArrayList<>(older.entries);
        all.addAll(entries);
        return new JournalText(all, null, at, zone, older.from);
    }

    /** What was written, the oldest first, as journalctl prints it, with what it says when the journal is closed. */
    public String text() {
        return plain != null ? plain : entries.stream().map(Entry::text).collect(Collectors.joining("\n"));
    }

    public int size() {
        return entries.size();
    }

    /** The server's clock when it was read, in seconds. */
    long at() {
        return at;
    }

    /** Before this nothing was looked at, in seconds; 0 when nothing was left out. */
    long from() {
        return from;
    }

    /** Before this moment, on the server's clock, nothing was looked at; null when nothing was left out. */
    public OffsetDateTime unreadBefore() {
        return from == 0 ? null : OffsetDateTime.ofInstant(Instant.ofEpochSecond(from), zone);
    }

    /** When it was read, on the server's clock. */
    public OffsetDateTime readAt() {
        return OffsetDateTime.ofInstant(Instant.ofEpochSecond(at), zone);
    }

    /** Whether journalctl was left to find what this account may see: it is read whole each time. */
    boolean alone() {
        return plain != null;
    }
}
