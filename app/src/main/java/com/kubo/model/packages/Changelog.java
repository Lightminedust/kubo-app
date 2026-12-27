package com.kubo.model.packages;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What those who keep a package wrote of the versions that came after the one that is here.
 *
 * @param entries the latest first
 */
public record Changelog(List<Entry> entries) {

    /** {@code curl (8.5.0-2ubuntu10.6) noble-security; urgency=medium} */
    private static final Pattern HEAD = Pattern.compile("^([a-z0-9][a-z0-9+.-]*) \\(([^)]+)\\) ([^;]*);.*$");
    private static final Pattern FLAW = Pattern.compile("CVE-\\d{4}-\\d{4,}");
    /** {@code  -- Alex Martin <alex@example.org>  Tue, 08 Dec 2026 10:11:12 +0000} */
    private static final Pattern SIGNED = Pattern.compile("^ -- .*>  ?(.*)$");
    private static final Pattern POINT = Pattern.compile("^ {2}\\* (.*)$");

    /**
     * @param points what changed, a line for each
     * @param flaws  the names of the flaws it closes
     * @param signed when it was signed, as it is written
     */
    public record Entry(String version, String suite, List<String> points, List<String> flaws, String signed) {

        public Entry {
            points = List.copyOf(points);
            flaws = List.copyOf(flaws);
        }
    }

    public Changelog {
        entries = List.copyOf(entries);
    }

    /** @param after the version that is here: only what came since is kept */
    public static Changelog read(String text, String after) {
        List<Entry> entries = new ArrayList<>();
        String version = null;
        String suite = "";
        String signed = "";
        List<String> points = new ArrayList<>();
        Set<String> flaws = new LinkedHashSet<>();
        for (String line : text.lines().toList()) {
            Matcher head = HEAD.matcher(line);
            if (head.matches()) {
                if (version != null) {
                    entries.add(new Entry(version, suite, points, List.copyOf(flaws), signed));
                }
                version = head.group(2);
                suite = head.group(3);
                signed = "";
                points = new ArrayList<>();
                flaws = new LinkedHashSet<>();
                if (!after.isEmpty() && DebVersion.compare(version, after) <= 0) {
                    version = null;
                    break;
                }
                continue;
            }
            if (version == null) {
                continue;
            }
            Matcher sign = SIGNED.matcher(line);
            Matcher point = POINT.matcher(line);
            if (sign.matches()) {
                signed = sign.group(1).strip();
            } else if (point.matches()) {
                points.add(point.group(1).strip());
            } else if (!points.isEmpty() && line.matches("^ {4}[^\\s*+-].*")) {
                // What does not fit on a line goes on, a little further from the edge.
                points.set(points.size() - 1, points.get(points.size() - 1) + " " + line.strip());
            }
            Matcher flaw = FLAW.matcher(line);
            while (flaw.find()) {
                flaws.add(flaw.group());
            }
        }
        if (version != null) {
            entries.add(new Entry(version, suite, points, List.copyOf(flaws), signed));
        }
        return new Changelog(entries);
    }

    /** All the flaws that are closed since the version that is here. */
    public List<String> flaws() {
        return entries.stream().flatMap(entry -> entry.flaws().stream()).distinct().toList();
    }
}
