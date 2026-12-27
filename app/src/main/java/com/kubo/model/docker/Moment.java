package com.kubo.model.docker;

import java.time.Instant;

/**
 * Something that happened to a container, or to the server they are on.
 *
 * @param name  the container, empty for the server, or for several of a stack at once
 * @param stack the stack, empty for one started by hand
 * @param said  the image, the versions it went from and to, the words of the one that writes
 * @param count how it ended, how many of them, how many times
 */
public record Moment(Instant at, What what, String name, String stack, String said, long count) {

    public enum What {
        /** The server started; {@code count} of them came back with it. */
        SERVER,
        MADE, STARTED,
        /** It ended with a code. */
        ENDED,
        /** Somebody stopped it. */
        STOPPED,
        KILLED, UNWELL, WELL, GONE,
        /** Kubo put another version in place: {@code said} is "16.3 → 16.4", {@code count} the seconds it was away. */
        UPDATED,
        /** The new version did not hold and the one before came back. */
        WENT_BACK,
        /** Its data were copied; {@code count} is how big they are. */
        COPIED,
        /** Its data were put back as they were in a copy. */
        PUT_BACK,
        /** It was changed from here: {@code said} says what. */
        CHANGED
    }

    /** Something that deserves a second look. */
    public boolean grave() {
        return what == What.ENDED && count != 0 || what == What.KILLED || what == What.UNWELL || what == What.WENT_BACK;
    }
}
