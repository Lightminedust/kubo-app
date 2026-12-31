package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * What a backdrop may tell of the machine: only what was read of it.
 *
 * @param lines its system, how long it has been up
 */
public record Facts(String name, List<String> lines, List<Gauge> gauges, List<Taker> takers) {

    /** @param share from 0 to 1, negative while nobody knows */
    public record Gauge(String name, double share, String said) {
    }

    /** What takes the most of the machine now. */
    public record Taker(String name, String cpu, String memory) {
    }

    public static final Facts NONE = new Facts("", List.of(), List.of(), List.of());

    /** The colour of what is this full, everywhere the same: the one of the theme until it has to be looked at. */
    public static Color tint(double share, Color ink) {
        return share >= 0.95 ? FineSigns.FAULT : share >= 0.85 ? MapSigns.AMBER : ink;
    }

    public Facts {
        lines = List.copyOf(lines);
        gauges = List.copyOf(gauges);
        takers = List.copyOf(takers);
    }
}
