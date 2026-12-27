package com.kubo.command;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Predicate;

/**
 * How often a screen may read a server again by itself. A reading is followed by a rest of four times what it took, so
 * that a screen left open never takes more than a fifth of the time of a server that struggles, however short its
 * period is; on one that answers at once the rest is over long before the next reading is due. The time a line was away
 * is not the server's: nothing rests for it.
 *
 * <p>What somebody asks for by hand never waits for it.
 */
public final class Pace {

    private static final int SHARE = 4;
    private static final long MOST = Duration.ofMinutes(1).toNanos();

    private final Predicate<Instant> lineBroke;
    private volatile Instant since = Instant.EPOCH;
    private volatile long begun;
    private volatile long rested = System.nanoTime();

    /** For what is read where nothing is known of the line. */
    public Pace() {
        this(moment -> false);
    }

    /** @param lineBroke whether the line to the server broke since a moment, were it already open again */
    public Pace(Predicate<Instant> lineBroke) {
        this.lineBroke = lineBroke;
    }

    public void begins() {
        since = Instant.now();
        begun = System.nanoTime();
    }

    public void ends() {
        ends(System.nanoTime() - begun);
    }

    /** @param took what the reading took of the server, when it waited behind others that somebody asked for */
    public void ends(long took) {
        long now = System.nanoTime();
        rested = lineBroke.test(since) ? now : now + rest(took);
    }

    /** The line is back, and a reading is asked for again at once, whatever was left of the rest. */
    public void lineBack() {
        rested = System.nanoTime();
    }

    /** True when the server may be read again without anybody asking. */
    public boolean rested() {
        return System.nanoTime() - rested >= 0;
    }

    /** How long is left of the rest, at least {@code least}. */
    public long restMillis(long least) {
        return Math.max(least, (rested - System.nanoTime()) / 1_000_000L);
    }

    static long rest(long took) {
        return Math.min(MOST, Math.max(0, took) * SHARE);
    }
}
