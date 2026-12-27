package com.kubo.model.services;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * The machine the services share, when they were read.
 *
 * @param now     its own clock
 * @param boot    tells this start of the server from the others, empty when it does not say
 * @param cores   0 when it does not say
 * @param memory  in bytes, 0 when it does not say
 * @param started how long after its kernel the server was up, in microseconds, 0 when it is still starting
 * @param up      for how long it has been running, in milliseconds, 0 when it does not say
 * @param busy    how long its processors worked since then, in a unit of its own, and {@code all} how long they could have
 */
public record Host(Instant now, ZoneOffset zone, String boot, int cores, long memory, long free, long started, long up,
                   long busy, long all) {

    public static final Host UNKNOWN = new Host(null, ZoneOffset.UTC, "", 0, 0, 0, 0, 0, 0, 0);

    /** How much of its memory is taken, 0 when it does not say. */
    public long used() {
        return memory <= 0 || free <= 0 ? 0 : memory - free;
    }
}
