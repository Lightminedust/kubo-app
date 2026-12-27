package com.kubo.kubernetes;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What pods wrote, read from {@code kubectl logs --prefix --timestamps}. */
public final class KubeLog {

    private KubeLog() {
    }

    /**
     * One line.
     *
     * @param pod  the pod that wrote it, empty for what kubectl itself says
     * @param when null when it carries no time
     */
    public record Line(String pod, String container, Instant when, String text) {
    }

    private static final Pattern LINE =
            Pattern.compile("^\\[pod/([^/\\]]+)/([^\\]]+)] (\\d{4}-\\d\\d-\\d\\dT[0-9:.]+(?:Z|[+-]\\d\\d:\\d\\d)) ?(.*)$");

    /** @param after lines up to this moment are left out: they were read before */
    static List<Line> parse(String output, Instant after) {
        List<Line> lines = new ArrayList<>();
        Instant latest = null;
        for (String raw : (output == null ? "" : output).split("\\R")) {
            Matcher read = LINE.matcher(raw);
            if (read.matches()) {
                Instant when = moment(read.group(3));
                latest = when == null ? latest : when;
                if (after == null || when == null || when.isAfter(after)) {
                    lines.add(new Line(read.group(1), read.group(2), when, read.group(4)));
                }
            } else if (!raw.isBlank()) {
                lines.add(new Line("", "", latest, raw.strip()));
            }
        }
        // Sorted by time with every pod's own order kept: the sort is stable.
        lines.sort(Comparator.comparing(Line::when, Comparator.nullsFirst(Comparator.naturalOrder())));
        return List.copyOf(lines);
    }

    private static Instant moment(String text) {
        try {
            return java.time.OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
