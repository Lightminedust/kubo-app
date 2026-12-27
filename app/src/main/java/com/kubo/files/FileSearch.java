package com.kubo.files;

import com.kubo.command.Script;
import com.kubo.shell.ShellSecrets;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Finding files under a folder by what they hold, what they weigh or when they changed. By name, see NameSearch. */
public final class FileSearch {

    public enum Ask { TEXT, LARGEST, RECENT }

    /** Files given at most for the heaviest and the last changed, and lines for a text. */
    public static final int FILES = 100;
    public static final int LINES = 300;

    /**
     * One file found.
     *
     * @param size     its bytes, or -1
     * @param modified when it changed, or null
     * @param line     the line holding the text, from 1; 0 when no text was asked for
     * @param text     that line, its secrets hidden
     */
    public record Found(String path, long size, Instant modified, int line, String text) {
    }

    /** What was found; {@code more} when there was more than is given. */
    public record Result(List<Found> found, boolean more, String error) {

        public boolean failed() {
            return !error.isEmpty();
        }
    }

    private static final String SCRIPT = Script.of(FileSearch.class, "search.sh");

    private FileSearch() {
    }

    static String command(Ask ask, String folder, String text) {
        // A capital typed is a capital looked for; without one, they do not matter.
        String wanted = text == null ? "" : text;
        boolean capitals = wanted.chars().anyMatch(Character::isUpperCase);
        int most = ask == Ask.TEXT ? LINES + 1 : FILES + 1;
        return "set -- " + ask.name().toLowerCase(java.util.Locale.ROOT) + " " + ShellQuote.quote(folder) + " " + most + " "
                + ShellQuote.quote(wanted) + " " + (capitals ? "''" : "-i") + "\n" + SCRIPT;
    }

    static String said(Ask ask, String folder, String text) {
        String where = ShellQuote.quote(folder);
        return switch (ask) {
            case TEXT -> "grep -rnIF -- " + ShellQuote.quote(text) + " " + where;
            case LARGEST -> "find " + where + " -type f -printf '%s %p' | sort -rn | head -n " + FILES;
            case RECENT -> "find " + where + " -type f -printf '%T@ %p' | sort -rn | head -n " + FILES;
        };
    }

    public static Result parse(Ask ask, String output, String error, boolean ran) {
        if (!ran) {
            return new Result(List.of(), false, error.isBlank() ? "No answer" : error.strip());
        }
        if (output.isEmpty() && error.contains("No such folder")) {
            return new Result(List.of(), false, com.kubo.i18n.Words.t("No such folder"));
        }
        List<Found> found = new ArrayList<>();
        if (ask == Ask.TEXT) {
            for (String line : output.split("\n")) {
                // The name of the file ends with a NUL, the number of the line with a colon.
                int name = line.indexOf('\0');
                int number = line.indexOf(':', name + 1);
                if (name <= 0 || number < 0) {
                    continue;
                }
                try {
                    found.add(new Found(line.substring(0, name), -1, null,
                            Integer.parseInt(line.substring(name + 1, number)),
                            ShellSecrets.mask(line.substring(number + 1).replace('\t', ' ').strip())));
                } catch (NumberFormatException notALine) {
                    // Cut in its middle: left out.
                }
            }
            return cut(found, LINES);
        }
        for (String one : output.split("\0")) {
            String[] parts = one.split("\t", 3);
            if (parts.length < 3 || !parts[2].startsWith("/")) {
                continue;
            }
            try {
                String size = ask == Ask.LARGEST ? parts[0] : parts[1];
                String when = ask == Ask.LARGEST ? parts[1] : parts[0];
                found.add(new Found(parts[2], Long.parseLong(size),
                        Instant.ofEpochMilli(Math.round(Double.parseDouble(when) * 1000)), 0, ""));
            } catch (NumberFormatException notAFile) {
                // Not a line of ours.
            }
        }
        return cut(found, FILES);
    }

    private static Result cut(List<Found> found, int most) {
        return new Result(List.copyOf(found.subList(0, Math.min(most, found.size()))), found.size() > most, "");
    }
}
