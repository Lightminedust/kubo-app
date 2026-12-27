package com.kubo.model.services;

/**
 * Where a service stands, read across the two things a terminal shows separately: what is running now, and
 * what will be running after a reboot. The two mismatches between them are the whole point of the screen.
 */
public enum Standing {

    /** It tried and it broke. */
    FAILED,

    /** Running, but nothing will start it again. */
    WILL_NOT_RETURN,

    /** Meant to be up, is not. */
    NOT_RUNNING,

    /** Running, and it will be again. */
    RUNNING,

    /** Everything else: finished one-shot tasks, units nothing asks for. */
    IDLE;

    /** True for the two that need looking at. */
    public boolean wrong() {
        return this == FAILED || this == WILL_NOT_RETURN || this == NOT_RUNNING;
    }
}
