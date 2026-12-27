package com.kubo.connection.ssh;

import com.kubo.i18n.Words;
import net.schmizz.sshj.connection.ConnectionException;
import net.schmizz.sshj.connection.channel.OpenFailException;
import net.schmizz.sshj.connection.channel.direct.SessionChannel;
import net.schmizz.sshj.connection.channel.direct.Signal;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One of the few sessions a server allows, in use by one command, and what becomes of it when nobody waits for the
 * command any more: a reading is stopped on the server too, a change goes on to its end. Its place is given back when
 * the server has really let it go, not before: a server refuses the session too many. Whoever asked is never kept
 * waiting for that.
 */
final class HeldSession {

    private static final Duration LATE = Duration.ofMinutes(5);
    private static final Duration LONG = Duration.ofHours(6);

    final LiveLine line;
    final SessionChannel channel;
    private final boolean counted;
    private final AtomicBoolean over = new AtomicBoolean();

    private HeldSession(LiveLine line, SessionChannel channel, boolean counted) {
        this.line = line;
        this.channel = channel;
        this.counted = counted;
    }

    /**
     * Opens a session for one command, waiting in the queue for a place, and trying again when the server refuses
     * because it has as many open as it allows. A shell or a followed log holds its session for long: it does not take
     * a place, but its open is tried again the same way.
     *
     * @param counted true for a command that holds a place
     * @param reading true for one that may wait behind a change
     * @param end     when to give up, in {@link System#nanoTime()}
     */
    static HeldSession open(LiveLine line, boolean counted, boolean reading, long end) throws IOException, InterruptedException {
        int attempt = 0;
        while (true) {
            if (counted && !line.gate.enter(Math.max(1, (end - System.nanoTime()) / 1_000_000L), reading)) {
                throw new ConnectionException(Words.t("the server is busy: no room for one more command"));
            }
            SessionChannel channel = new KeptChannel(line.client.getConnection(), line.client.getRemoteCharset());
            try {
                channel.open();
                if (counted) {
                    line.gate.opened(reading);
                }
                return new HeldSession(line, channel, counted);
            } catch (OpenFailException refused) {
                if (counted) {
                    line.gate.leave();
                }
                // OpenSSH says "connect failed" of the session too many, other servers "prohibited".
                boolean full = refused.getReason() != OpenFailException.Reason.UNKNOWN_CHANNEL_TYPE;
                if (!full) {
                    throw refused;
                }
                if (counted) {
                    line.gate.refused();
                }
                attempt++;
                long pause = Math.min(2_000, 150L * attempt);
                if (System.nanoTime() + pause * 1_000_000L > end) {
                    throw new ConnectionException("No free session (sshd MaxSessions)", refused);
                }
                Thread.sleep(pause);
            } catch (IOException | RuntimeException unanswered) {
                // The server may still open it, once it gets there: closed then, or it stays open for nobody.
                HeldSession late = new HeldSession(line, channel, counted);
                late.over.set(true);
                SshConnection.POOL.execute(late::closedWhenOpen);
                throw unanswered;
            }
        }
    }

    /** The command has ended: its place is free. */
    void done() {
        if (!over.compareAndSet(false, true)) {
            return;
        }
        if (!channel.isOpen()) {
            leave();
            return;
        }
        SshConnection.POOL.execute(() -> {
            close();
            leave();
        });
    }

    /**
     * Stops the command and lets it go, without waiting for it. Closing its session alone would leave it running on the
     * server, unseen, holding its place and the disk it reads.
     */
    void stop() {
        if (!over.compareAndSet(false, true)) {
            return;
        }
        SshConnection.POOL.execute(() -> {
            try {
                channel.signal(Signal.TERM);
                if (!ends(Duration.ofSeconds(2))) {
                    channel.signal(Signal.KILL);
                    ends(Duration.ofSeconds(1));
                }
            } catch (IOException | RuntimeException gone) {
                // The line went with it.
            }
            close();
            leave();
        });
    }

    /** Lets a change go on to its end: what it still says is read by whoever reads it, and its place is kept until then. */
    void goOn() {
        if (!over.compareAndSet(false, true)) {
            return;
        }
        SshConnection.POOL.execute(() -> {
            ends(LONG);
            close();
            leave();
        });
    }

    private void closedWhenOpen() {
        long end = System.nanoTime() + LATE.toNanos();
        try {
            while (line.holds() && !channel.isOpen() && System.nanoTime() < end) {
                Thread.sleep(250);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        close();
        leave();
    }

    private boolean ends(Duration within) {
        try {
            channel.join(within.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (ConnectionException stillThere) {
            return !line.holds();
        }
    }

    private void close() {
        if (!channel.isOpen() || !line.holds()) {
            return;
        }
        try {
            channel.close();
        } catch (IOException | RuntimeException notYet) {
            // A server lets a session go when its command has ended, and says so then.
            ends(LONG);
        }
    }

    private void leave() {
        if (counted) {
            line.gate.leave();
        }
    }
}
