package com.kubo.model.packages;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a change costs, in bytes, as apt says it before it does anything.
 *
 * @param fetch what is left to fetch, and {@code whole} with what was fetched already
 * @param disk  what the installed files take more, less than 0 when they take less
 */
public record AptCost(long fetch, long whole, long disk) {

    /** {@code Need to get 12.4 MB/40.1 MB of archives.} */
    private static final Pattern NEED = Pattern.compile("^\\s*Need to get ([\\d.,]+) ?([kKMGT]?B)(?:/([\\d.,]+) ?([kKMGT]?B))? of archives");
    /** {@code After this operation, 420 MB disk space will be freed.} */
    private static final Pattern AFTER = Pattern.compile("^\\s*After this operation, ([\\d.,]+) ?([kKMGT]?B) .*(freed|used)");

    public static AptCost read(Iterable<String> lines) {
        long fetch = 0;
        long whole = 0;
        long disk = 0;
        for (String line : lines) {
            Matcher need = NEED.matcher(line);
            Matcher after = AFTER.matcher(line);
            if (need.find()) {
                fetch = bytes(need.group(1), need.group(2));
                whole = need.group(3) == null ? fetch : bytes(need.group(3), need.group(4));
            } else if (after.find()) {
                disk = bytes(after.group(1), after.group(2)) * (after.group(3).equals("freed") ? -1 : 1);
            }
        }
        return new AptCost(fetch, whole, disk);
    }

    /** Apt counts by thousands: its MB is a million bytes. */
    static long bytes(String number, String unit) {
        try {
            return Math.round(Double.parseDouble(number.replace(",", "")) * switch (unit.toUpperCase(Locale.ROOT).charAt(0)) {
                case 'K' -> 1e3;
                case 'M' -> 1e6;
                case 'G' -> 1e9;
                case 'T' -> 1e12;
                default -> 1;
            });
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
