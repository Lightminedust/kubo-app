package com.kubo.databases.redis;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How long somebody writes that something still has: "90", "15 min", "2 h 30", "3 j". */
public final class Ends {

    private static final Pattern ONE = Pattern.compile("(\\d{1,9})\\s*([a-z]*)\\s*");

    private Ends() {
    }

    /** @return in seconds, -1 for what is no time */
    public static long read(String typed) {
        String text = typed.strip().toLowerCase(Locale.ROOT);
        Matcher its = ONE.matcher(text);
        long all = 0;
        int at = 0;
        long before = 0;
        while (its.find() && its.start() == at) {
            long unit = switch (its.group(2)) {
                case "s", "sec", "second", "seconds", "seconde", "secondes" -> 1;
                case "m", "mn", "min", "minute", "minutes" -> 60;
                case "h", "hour", "hours", "heure", "heures" -> 3_600;
                case "d", "j", "day", "days", "jour", "jours" -> 86_400;
                case "w", "week", "weeks", "semaine", "semaines" -> 604_800;
                // What follows an hour without its word is minutes.
                case "" -> before == 3_600 ? 60 : before == 0 ? 1 : -1;
                default -> -1;
            };
            if (unit < 0) {
                return -1;
            }
            all += Long.parseLong(its.group(1)) * unit;
            before = unit;
            at = its.end();
        }
        return at == text.length() && all > 0 && all < 100L * 365 * 86_400 ? all : -1;
    }
}
