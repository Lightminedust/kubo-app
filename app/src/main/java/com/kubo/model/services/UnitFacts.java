package com.kubo.model.services;

import java.util.Map;

/**
 * What one reading of every unit at once says about each: where its file is, and what memory it holds.
 *
 * @param file   the unit file systemd reads, empty when it has none
 * @param memory in bytes, or -1 when systemd does not count it
 */
public record UnitFacts(String file, long memory) {

    public static final UnitFacts UNKNOWN = new UnitFacts("", -1);

    public UnitFacts {
        file = file == null ? "" : file;
    }

    /** True for a unit written on this machine rather than brought by a package. */
    public boolean written(String unit) {
        // snapd writes its units in the same folder: they are its own, not somebody's.
        return file.startsWith(Removal.LOCAL) && !unit.startsWith("snap.") && !unit.startsWith("snap-");
    }

    /** The facts of one unit in a reading. */
    public static UnitFacts of(Map<String, UnitFacts> facts, String unit) {
        return facts.getOrDefault(unit, UNKNOWN);
    }
}
