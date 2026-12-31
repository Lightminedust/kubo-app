package com.kubo.ui.home;

import com.kubo.hardware.Hardware;
import com.kubo.ui.Glyph;

import java.util.List;

/**
 * The machine as its figures last gave it.
 *
 * @param shape   what it looks like on a shelf, null while nobody knows
 * @param name    what it is called
 * @param facts   its system, how long it has been up
 * @param gauges  what fills up: the processor, the memory, the disk that is the fullest
 * @param down    what comes in a second, in words, and {@code up} what goes out
 * @param takers  who takes the most of it now, the greediest first
 */
public record Machine(Hardware.Shape shape, String name, List<String> facts, List<Gauge> gauges, String down, String up, List<Taker> takers) {

    /** @param share from 0 to 1, negative while nobody knows */
    public record Gauge(String name, double share, String said) {
    }

    /**
     * @param sign  what it is for
     * @param opens the screen a click opens, on that very thing; empty when it has none
     */
    public record Taker(Glyph.Kind sign, String name, String cpu, String memory, String opens) {
    }

    static final Machine NONE = new Machine(null, "", List.of(), List.of(), "", "", List.of());

    public Machine {
        facts = List.copyOf(facts);
        gauges = List.copyOf(gauges);
        takers = List.copyOf(takers);
    }
}
