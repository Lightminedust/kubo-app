package com.kubo.model.docker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a log comes down to over a day.
 *
 * @param from   the first line that was counted: later than a day ago when there are too many
 * @param slots  by ten minutes, the oldest first, without those in which nothing was written
 * @param echoes the errors that come back, the one that comes back most first
 * @param said   why there is nothing to count, in Docker's words; empty when it was counted
 */
public record LogDigest(Instant from, Instant to, long lines, long errors, List<Slot> slots, List<Echo> echoes, String said) {

    /** @param at the start of the ten minutes */
    public record Slot(Instant at, int lines, int errors) {
    }

    /** The same error, again and again: only its figures change. */
    public record Echo(long count, Instant first, Instant last, String sample) {
    }

    public static final LogDigest EMPTY = new LogDigest(null, null, 0, 0, List.of(), List.of(), "");

    /** How long ten minutes are, in seconds: what one slot holds. */
    public static final long SLOT = 600;

    public LogDigest {
        slots = List.copyOf(slots);
        echoes = List.copyOf(echoes);
    }

    /** Two logs of the same day told as one. */
    public LogDigest with(LogDigest other) {
        Map<Instant, Slot> all = new TreeMap<>();
        for (Slot one : slots) {
            all.put(one.at(), one);
        }
        for (Slot one : other.slots) {
            all.merge(one.at(), one, (a, b) -> new Slot(a.at(), a.lines() + b.lines(), a.errors() + b.errors()));
        }
        List<Echo> both = new ArrayList<>(echoes);
        both.addAll(other.echoes);
        both.sort(Comparator.comparingLong(Echo::count).reversed());
        return new LogDigest(first(from, other.from, true), first(to, other.to, false), lines + other.lines, errors + other.errors,
                List.copyOf(all.values()), both, said.isEmpty() ? other.said : said);
    }

    private static Instant first(Instant a, Instant b, boolean earlier) {
        return a == null ? b : b == null || a.isBefore(b) == earlier ? a : b;
    }

    /**
     * How much was written and how much of that was errors, over the day that ends there.
     *
     * @param bars in how many equal parts the day is told
     * @return the lines of each part, then its errors
     */
    public int[][] day(Instant end, int bars) {
        int[][] told = new int[2][bars];
        // The last ten minutes are not over: they are the last part all the same.
        double start = end.getEpochSecond() - 86_400;
        for (Slot one : slots) {
            double at = one.at().getEpochSecond() + SLOT / 2.0;
            int part = (int) Math.floor((Math.min(at, end.getEpochSecond() - 1) - start) / 86_400 * bars);
            if (part >= 0 && part < bars) {
                told[0][part] += one.lines();
                told[1][part] += one.errors();
            }
        }
        return told;
    }
}
