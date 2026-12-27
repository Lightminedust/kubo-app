package com.kubo.connection.ssh;

/**
 * How many commands Kubo runs at once on one connection, learned from the server.
 *
 * <p>An SSH server lets only so many sessions be open at once on one connection: sshd's MaxSessions, ten by
 * default, often fewer on a hardened server. Every Kubo screen sends its commands down the same connection, so
 * with five screens open the server can refuse the sixth command with "open failed", and the screen that sent
 * it shows an empty page.
 *
 * <p>So the commands queue here instead. Kubo starts by allowing a few at once. When the server refuses one
 * anyway, the number open at that moment is all it takes, and the limit drops to it; the refused command waits
 * and tries again. After a long run without refusals the limit grows back by one, in case the refusal came from
 * a moment when something else held the server's places.
 */
final class SessionGate {

    /** Successful opens at the limit before it is raised by one. */
    private static final int GROW_AFTER = 40;
    private final int ceiling;
    private int limit;
    private int inUse;
    private int calm;

    SessionGate(int ceiling) {
        this.ceiling = Math.max(1, ceiling);
        this.limit = this.ceiling;
    }

    /**
     * Waits for a place.
     *
     * @return false when none came free in time
     */
    boolean enter(long timeoutMillis) throws InterruptedException {
        return enter(timeoutMillis, false);
    }

    /** @param reading true for what may wait: it leaves the last places to changes */
    synchronized boolean enter(long timeoutMillis, boolean reading) throws InterruptedException {
        long end = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (inUse >= places(reading)) {
            long left = (end - System.nanoTime()) / 1_000_000L;
            if (left <= 0) {
                return false;
            }
            wait(left);
        }
        inUse++;
        return true;
    }

    /**
     * The places there are. Readings leave some free, two or the only one a small server can spare: what somebody
     * clicked does not wait behind what screens read by themselves.
     */
    private int places(boolean reading) {
        return reading ? Math.max(1, limit - (limit > 4 ? 2 : 1)) : limit;
    }

    /**
     * The session opened: one more without a refusal, with as many open as its kind may have. Counted for readings by
     * their own places: they never fill the others, and a line that only reads would stay slow for good.
     */
    synchronized void opened(boolean reading) {
        if (inUse >= places(reading) && limit < ceiling && ++calm >= GROW_AFTER) {
            limit++;
            calm = 0;
            notifyAll();
        }
    }

    /** Gives a place back, once its session is closed or could not open. */
    synchronized void leave() {
        inUse = Math.max(0, inUse - 1);
        notifyAll();
    }

    /**
     * The server refused a session while the others were open: it holds no more than those. Called after the
     * refused one gave its place back.
     */
    synchronized void refused() {
        limit = Math.max(1, Math.min(limit, inUse));
        calm = 0;
        notifyAll();
    }

    synchronized int limit() {
        return limit;
    }

    synchronized int inUse() {
        return inUse;
    }
}
