package com.kubo.connection.ssh;

import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.connection.ConnectionException;
import net.schmizz.sshj.connection.channel.direct.DirectConnection;
import net.schmizz.sshj.transport.TransportException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * One line to a server, for as long as it holds: the client signed in on it, the server it goes through if there is
 * one, the commands it takes at once, and when something was last heard on it. When it breaks another takes its place;
 * this one is never mended.
 */
final class LiveLine {

    /** Commands at once on one connection, at most; sshd allows ten sessions by default, shells included. */
    private static final int MAX_AT_ONCE = 6;
    /** Runs nothing on the server: one that does not know the question answers no, and a no took the same road. */
    private static final String ARE_YOU_THERE = "keepalive@openssh.com";

    /** A channel to the target through another server, which knows when something was last heard on it. */
    static final class Through extends DirectConnection {

        private volatile long heard = System.nanoTime();

        Through(SSHClient from, SshTarget target) {
            super(from.getConnection(), target.host(), target.port());
        }

        long heard() {
            return heard;
        }

        @Override
        public InputStream getInputStream() {
            return new FilterInputStream(super.getInputStream()) {
                @Override
                public int read() throws IOException {
                    int read = in.read();
                    heard = System.nanoTime();
                    return read;
                }

                @Override
                public int read(byte[] into, int from, int most) throws IOException {
                    int read = in.read(into, from, most);
                    if (read > 0) {
                        heard = System.nanoTime();
                    }
                    return read;
                }

                /** The channel is closed instead: what still arrives for a stream closed here ends the line it is on. */
                @Override
                public void close() {
                }
            };
        }

        /**
         * A packet stopped halfway leaves the library's buffer unusable, and what is written or closed after it fails
         * on an index: for the line above it is a line that broke, and nothing else.
         */
        @Override
        public OutputStream getOutputStream() {
            OutputStream out = super.getOutputStream();
            return new OutputStream() {
                @Override
                public void write(int one) throws IOException {
                    write(new byte[]{(byte) one}, 0, 1);
                }

                @Override
                public void write(byte[] from, int at, int many) throws IOException {
                    try {
                        out.write(from, at, many);
                    } catch (RuntimeException broken) {
                        throw new IOException("the way through broke", broken);
                    }
                }

                @Override
                public void flush() throws IOException {
                    try {
                        out.flush();
                    } catch (RuntimeException broken) {
                        throw new IOException("the way through broke", broken);
                    }
                }

                @Override
                public void close() throws IOException {
                    try {
                        out.close();
                    } catch (RuntimeException broken) {
                        throw new IOException("the way through broke", broken);
                    }
                }
            };
        }
    }

    final SSHClient client;
    /**
     * How many commands run at once on this line: few enough for the server to accept them all. A server refusing one
     * more teaches it the real number; see {@link SessionGate}.
     */
    final SessionGate gate = new SessionGate(MAX_AT_ONCE);
    private final List<SSHClient> between;
    private final LineSocket socket;
    private final Through through;

    /** Why the transport went down, as sshj reported it: its reason, then its message. Null while it is up. */
    private volatile String[] drop;
    /** When the question that waits for its answer went out; 0 when none does. */
    private volatile long asked;
    private volatile long askedLast;
    private volatile boolean answers;
    private volatile Duration trip;

    /**
     * @param between the servers in between, the nearest first, signed in to for this line only and closed with it
     * @param socket  null through a connection that is somebody else's
     * @param through the channel it goes through on another server, null when it goes straight
     */
    LiveLine(SSHClient client, List<SSHClient> between, LineSocket socket, Through through) {
        this.client = client;
        this.between = List.copyOf(between);
        this.socket = socket;
        this.through = through;
    }

    private long heard() {
        return through == null ? socket.heard() : through.heard();
    }

    /** Tells when it breaks, once, from whatever thread noticed. */
    void onBreak(Runnable broken) {
        client.getTransport().setDisconnectListener((reason, message) -> {
            if (drop == null) {
                drop = new String[]{reason == null ? null : reason.name(), message == null ? "" : message};
            }
            broken.run();
        });
    }

    /** False as soon as it is known to be broken: the library still says it is there while it tells everybody. */
    boolean holds() {
        return drop == null && client.isConnected() && client.isAuthenticated();
    }

    /**
     * Whether it is broken, given what a command met on it. A write that failed says so before anybody else knows; and
     * nothing can be sent after half a packet. One that was stopped while it waited for its turn sent nothing.
     */
    boolean broken(Exception met) {
        if (met instanceof TransportException && !(met.getCause() instanceof InterruptedException) && holds()) {
            cut(met.getMessage() == null ? "" : met.getMessage());
        }
        return !holds();
    }

    /** What the transport said as it went down: its reason, which may be null, and its message. Null while it is up. */
    String[] drop() {
        return drop;
    }

    /** How long ago something was last heard on it. */
    Duration silence() {
        return Duration.ofNanos(System.nanoTime() - heard());
    }

    /**
     * For how long nothing at all has come, since something was asked: zero while no answer is waited for. A server
     * sending a large file answers behind it, and is not silent.
     */
    Duration unanswered() {
        long since = asked;
        return since == 0 ? Duration.ZERO : Duration.ofNanos(Math.max(0, System.nanoTime() - Math.max(since, heard())));
    }

    /** How long the server takes to answer, there and back; null until it is known. */
    Duration trip() {
        return trip;
    }

    /** How long ago it was last asked whether it is there. */
    Duration sinceAsked() {
        return askedLast == 0 ? Duration.ofDays(1) : Duration.ofNanos(System.nanoTime() - askedLast);
    }

    /** Asks the server whether it is there and waits for what it says: not for the thread that watches. */
    Duration ask(Duration patience) {
        long now = System.nanoTime();
        askedLast = now;
        asked = now;
        try {
            if (client.getConnection().sendGlobalRequest(ARE_YOU_THERE, true, new byte[0])
                    .tryRetrieve(patience.toMillis(), TimeUnit.MILLISECONDS) == null) {
                return null;
            }
        } catch (ConnectionException answeredNo) {
            if (!holds()) {
                return null;
            }
        } catch (TransportException lost) {
            return null;
        }
        answers = true;
        Duration took = Duration.ofNanos(System.nanoTime() - now);
        if (asked == now) {
            asked = 0;
        }
        trip = took;
        return took;
    }

    /** Whether it has ever answered: a server may not know the question. */
    boolean answers() {
        return answers;
    }

    boolean asking() {
        return asked != 0;
    }

    /** Whether the address this line leaves from is gone from this computer: another network, or none. */
    boolean stranded() {
        return socket != null && socket.stranded();
    }

    /** Breaks it from here, at once, without waiting for a server that says nothing. */
    void cut(String why) {
        if (socket != null) {
            socket.cut();
        }
        client.getTransport().die(new TransportException(why));
        for (SSHClient one : between) {
            one.getTransport().die(new TransportException(why));
        }
    }

    /** Leaves the server properly when it listens, and without it when it does not. May take a moment. */
    void close() {
        if (unanswered().toMillis() < 2_000) {
            quietly(client);
            for (int i = between.size() - 1; i >= 0; i--) {
                quietly(between.get(i));
            }
            if (between.isEmpty() && through != null) {
                try {
                    through.close();
                } catch (IOException | RuntimeException ignored) {
                    // The server in between is gone, or closes it when it can.
                }
            }
        }
        if (socket != null) {
            socket.cut();
        }
        if (holds()) {
            cut("closed");
        }
    }

    static void quietly(SSHClient client) {
        try {
            client.disconnect();
        } catch (IOException | RuntimeException ignored) {
            // The connection is already gone; nothing left to release.
        }
    }
}
