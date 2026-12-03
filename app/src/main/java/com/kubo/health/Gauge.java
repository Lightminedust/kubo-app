package com.kubo.health;

import java.util.List;

/**
 * What a check measured, to be drawn beside its verdict: a bar for what fills up, a mark for each thing counted.
 *
 * @param bars  what fills up, such as each disk
 * @param marks each thing the check looked at, such as each service or each open port, in its tone
 * @param words what the marks are, counted, such as "25 running"; empty when the marks say it
 * @param named true when each mark is drawn with its name, as ports are; false for a dot per thing
 */
public record Gauge(List<Bar> bars, List<Mark> marks, String words, boolean named) {

    /** How a thing measured is doing. */
    public enum Tone { GOOD, WARN, BAD, UNKNOWN }

    /** What fills up, and how far. */
    public record Bar(String label, double share, Tone tone) {
    }

    /** One thing, and how it is doing. */
    public record Mark(String label, Tone tone) {
    }

    public static final Gauge NONE = new Gauge(List.of(), List.of(), "", false);

    public Gauge {
        bars = List.copyOf(bars == null ? List.of() : bars);
        marks = List.copyOf(marks == null ? List.of() : marks);
        words = words == null ? "" : words;
    }

    public static Gauge bars(List<Bar> bars) {
        return new Gauge(bars, List.of(), "", false);
    }

    public static Gauge dots(List<Mark> marks, String words) {
        return new Gauge(List.of(), marks, words, false);
    }

    public static Gauge named(List<Mark> marks, String words) {
        return new Gauge(List.of(), marks, words, true);
    }
}
