package com.kubo.model.services;

import java.time.Instant;

/** A file a service runs on that was written since it started: what runs is not what is written any more. */
public record Change(Kind kind, String path, Instant at) {

    public enum Kind {
        /** Its program was replaced, by an update most of the time. */
        PROGRAM,
        /** What its program runs. */
        CODE,
        /** What its program reads when it starts. */
        SETTINGS,
        /** What systemd starts it with. */
        UNIT
    }

    public String name() {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
