package com.kubo.here;

import java.io.IOException;
import java.time.Duration;

/** Something read from the system, kept for as long as it is worth: the questions of one script are answered by one reading. */
public final class Kept<T> {

    /** How it is read. */
    @FunctionalInterface
    public interface Reading<T> {
        T now() throws IOException, InterruptedException;
    }

    private final Reading<T> reading;
    private final long worth;
    private T held;
    private long at;

    public Kept(Duration worth, Reading<T> reading) {
        this.worth = worth.toNanos();
        this.reading = reading;
    }

    /** For what does not change while Kubo runs. */
    public static <T> Kept<T> always(Reading<T> reading) {
        return new Kept<>(Duration.ofDays(3650), reading);
    }

    public synchronized T get() throws IOException, InterruptedException {
        if (held == null || System.nanoTime() - at > worth) {
            held = reading.now();
            at = System.nanoTime();
        }
        return held;
    }

    /** What is read next is read again: something was changed. */
    public synchronized void forget() {
        held = null;
    }
}
