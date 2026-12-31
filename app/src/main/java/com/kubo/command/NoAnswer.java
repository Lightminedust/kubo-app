package com.kubo.command;

/**
 * The server did not answer a reading: the line was cut, or its time was up. What it would have said stays unknown, which
 * is not the same as nothing, so what needed it fails with the reason rather than conclude anything.
 */
public final class NoAnswer extends IllegalStateException {

    private final boolean stopped = Thread.currentThread().isInterrupted();

    public NoAnswer(String why) {
        super(why);
    }

    /** Kubo stopped it itself, because what asked for it was closed: nothing is wrong. */
    public boolean stopped() {
        return stopped;
    }
}
