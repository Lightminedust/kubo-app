package com.kubo.health;

import java.time.Instant;
import java.util.Objects;

/**
 * Something that happened to the server, as one of its screens keeps it.
 *
 * @param said  what happened, in a few words
 * @param why   what else is to be said of it, empty for nothing
 * @param area  the screen that tells more of it, and {@code focus} what to pick there
 * @param from  the address of who did it, empty when it is nobody's or not known
 */
public record Moment(Instant at, Kind kind, String said, String why, String area, String focus, String from) {

    public enum Kind { STARTED, CHANGED, SIGNED_IN }

    public Moment(Instant at, Kind kind, String said, String why, String area, String focus) {
        this(at, kind, said, why, area, focus, "");
    }

    public Moment {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(kind, "kind");
        why = why == null ? "" : why;
        area = area == null ? "" : area;
        focus = focus == null ? "" : focus;
        from = from == null ? "" : from;
    }
}
