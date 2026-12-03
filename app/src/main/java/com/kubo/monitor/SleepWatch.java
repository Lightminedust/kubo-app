package com.kubo.monitor;

import com.kubo.connection.ssh.LinkLoss;

import java.time.Instant;
import java.util.Optional;

/**
 * Notices when this computer has been asleep: a thread that looks at the clock every two seconds finds that far
 * more time went by. A lid closed for twenty minutes is the most common way a session dies without anybody leaving
 * it, and the one thing the server cannot tell anyone.
 */
public final class SleepWatch {

    private static final long TICK_MS = 2_000;
    /** Far more than any pause the computer takes while awake. */
    private static final long ASLEEP_MS = 30_000;

    private static volatile LinkLoss.Span last;
    private static boolean started;

    private SleepWatch() {
    }

    /** Starts watching, once for the whole application. */
    public static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        Thread thread = new Thread(() -> {
            long before = System.currentTimeMillis();
            while (true) {
                try {
                    Thread.sleep(TICK_MS);
                } catch (InterruptedException e) {
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - before > ASLEEP_MS) {
                    last = new LinkLoss.Span(Instant.ofEpochMilli(before), Instant.ofEpochMilli(now));
                }
                before = now;
            }
        }, "kubo-sleep-watch");
        thread.setDaemon(true);
        thread.start();
    }

    /** The last time this computer woke up after {@code from}, with how long it slept; empty when it did not. */
    public static Optional<LinkLoss.Span> since(Instant from) {
        LinkLoss.Span span = last;
        return span != null && (from == null || span.until().isAfter(from)) ? Optional.of(span) : Optional.empty();
    }
}
