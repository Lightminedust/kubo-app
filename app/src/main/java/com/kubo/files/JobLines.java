package com.kubo.files;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a long archive command prints, read as it comes: a line per entry packed or extracted, counted, the last one
 * kept to say what it is on; the lines telling something went wrong; Kubo's own "@@" lines, for after. Nothing else
 * is held, so extracting two hundred thousand files costs a counter.
 */
public final class JobLines extends OutputStream {

    private static final int MAX_PROBLEMS = 40;
    // "  inflating: site/a.css", "  adding: site/a.css (deflated 61%)", from unzip and zip.
    private static final Pattern ZIP_WORD = Pattern.compile(
            "^\\s*(?:inflating|creating|extracting|linking|adding|updating|freshening):\\s+(.*?)(?:\\s+\\((?:deflated|stored|in=).*\\))?$");
    private static final Pattern HEX = Pattern.compile("^(?:[0-9a-f]{2})+$");

    private final ByteArrayOutputStream line = new ByteArrayOutputStream(256);
    private final LongConsumer onCount;
    private final List<String> marks = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final boolean hexNames;
    private long count;
    private volatile String last = "";

    /**
     * @param onCount  told the entries counted so far, on the reading thread
     * @param hexNames the lines are names in hexadecimal, as Kubo's own Python prints them
     */
    public JobLines(LongConsumer onCount, boolean hexNames) {
        this.onCount = onCount == null ? count -> { } : onCount;
        this.hexNames = hexNames;
    }

    @Override
    public void write(int b) {
        if (b == '\n') {
            accept(line.toByteArray());
            line.reset();
        } else if (line.size() < 16 * 1024) {
            line.write(b);
        }
    }

    @Override
    public void write(byte[] bytes) {
        write(bytes, 0, bytes.length);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            write(bytes[i]);
        }
    }

    /** Takes in a last line the command did not end. */
    public void finish() {
        if (line.size() > 0) {
            accept(line.toByteArray());
            line.reset();
        }
    }

    private void accept(byte[] raw) {
        String text = new String(raw, StandardCharsets.UTF_8);
        if (text.endsWith("\r")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isBlank()) {
            return;
        }
        if (text.startsWith("@@")) {
            synchronized (marks) {
                marks.add(text);
            }
            return;
        }
        if (isProblem(text)) {
            synchronized (problems) {
                if (problems.size() < MAX_PROBLEMS) {
                    problems.add(text.strip());
                }
            }
            return;
        }
        if (text.startsWith("Archive:") || text.startsWith("tar: Removing leading")) {
            return;
        }
        count++;
        last = name(text, hexNames);
        onCount.accept(count);
    }

    /** Entries counted so far. */
    public long count() {
        return count;
    }

    /** The entry it is on, for the user. */
    public String last() {
        return last;
    }

    /** Kubo's own lines, such as the result, as they came. */
    public String marks() {
        synchronized (marks) {
            return String.join("\n", marks);
        }
    }

    /** What went wrong along the way, the first few. */
    public List<String> problems() {
        synchronized (problems) {
            return List.copyOf(problems);
        }
    }

    static boolean isProblem(String text) {
        String line = text.strip();
        String lower = line.toLowerCase(java.util.Locale.ROOT);
        return line.startsWith("tar: ") && !line.startsWith("tar: Removing leading")
                || lower.startsWith("zip warning") || lower.startsWith("zip error") || lower.startsWith("zip i/o")
                || lower.startsWith("error:") || lower.startsWith("warning:") || lower.startsWith("caution:")
                || lower.startsWith("unzip:") || lower.startsWith("gzip:") || lower.startsWith("xz:")
                || lower.startsWith("bzip2:") || lower.startsWith("zstd:") || lower.startsWith("traceback")
                || lower.startsWith("checkdir error") || lower.contains("permission denied")
                || lower.contains("no space left");
    }

    /** The entry a line names: unzip's and zip's words taken away, Kubo's Python names decoded. */
    static String name(String text, boolean hexNames) {
        Matcher word = ZIP_WORD.matcher(text);
        if (word.matches()) {
            return word.group(1).strip();
        }
        String stripped = text.strip();
        if (hexNames && stripped.length() >= 2 && HEX.matcher(stripped).matches()) {
            try {
                return new String(HexFormat.of().parseHex(stripped), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return stripped;
            }
        }
        return stripped;
    }
}
