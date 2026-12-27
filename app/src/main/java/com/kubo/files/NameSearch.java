package com.kubo.files;

import java.util.ArrayList;
import java.util.List;

/**
 * Finding entries by name under a folder of the server, with find: a part of the name, case aside, every depth down
 * to a limit, never crossing into another disk. What it finds is shown as it is, the first ones only.
 */
public final class NameSearch {

    /** Entries shown at most. */
    public static final int MOST = 200;
    /** Folders deep at most. */
    static final int DEPTH = 12;

    /** One entry found. */
    public record Found(String path, Kind kind, long size) {
    }

    public enum Kind { FOLDER, FILE, LINK, OTHER, UNKNOWN }

    /** What find gave: the entries, and whether there were more. */
    public record Result(List<Found> found, boolean more, String error) {

        public boolean failed() {
            return !error.isEmpty();
        }
    }

    private NameSearch() {
    }

    /**
     * Finds entries whose name holds the text. GNU find says what each is and its size; another find, only where it
     * is.
     */
    public static String command(String folder, String text) {
        String where = ShellQuote.quote(folder);
        String pattern = ShellQuote.quote("*" + glob(text.strip()) + "*");
        String common = " -xdev -mindepth 1 -maxdepth " + DEPTH + " -iname " + pattern;
        return "if [ ! -d " + where + " ]; then echo 'No such folder' >&2; exit 2; fi; "
                + "if find --version 2>/dev/null | head -n 1 | grep -q GNU; then "
                + "find " + where + common + " -printf '%y\\t%s\\t%p\\n' 2>/dev/null | head -n " + (MOST + 1) + "; "
                + "else find " + where + common + " 2>/dev/null | head -n " + (MOST + 1)
                + " | awk '{print \"?\\t-1\\t\" $0}'; fi";
    }

    public static Result parse(String output, String error, boolean ran) {
        if (!ran) {
            return new Result(List.of(), false, error.isBlank() ? "No answer" : error.strip());
        }
        List<Found> found = new ArrayList<>();
        boolean more = false;
        for (String line : output.split("\n")) {
            String text = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            String[] parts = text.split("\t", 3);
            if (parts.length < 3 || !parts[2].startsWith("/")) {
                continue;
            }
            if (found.size() >= MOST) {
                more = true;
                break;
            }
            long size;
            try {
                size = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                size = -1;
            }
            Kind kind = switch (parts[0]) {
                case "d" -> Kind.FOLDER;
                case "f" -> Kind.FILE;
                case "l" -> Kind.LINK;
                case "?" -> Kind.UNKNOWN;
                default -> Kind.OTHER;
            };
            found.add(new Found(parts[2], kind, size));
        }
        if (found.isEmpty() && !error.isBlank() && error.contains("No such folder")) {
            return new Result(List.of(), false, com.kubo.i18n.Words.t("No such folder"));
        }
        return new Result(found, more, "");
    }

    /** The text as find matches it: its own *, ? and [ taken as they are. */
    static String glob(String text) {
        StringBuilder pattern = new StringBuilder(text.length() + 4);
        for (char c : text.toCharArray()) {
            if (c == '*' || c == '?' || c == '[' || c == ']' || c == '\\') {
                pattern.append('\\');
            }
            pattern.append(c);
        }
        return pattern.toString();
    }
}
