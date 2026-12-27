package com.kubo.connection.ssh;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import net.schmizz.sshj.connection.channel.direct.DirectConnection;
import net.schmizz.sshj.connection.channel.direct.Session;

/** The two ways to a program through a server: its port, or a command that passes on what it is given. */
final class Pipes {

    private Pipes() {
    }

    /** What {@code ssh -W} does: nothing runs on the server, nothing is opened on this computer. */
    static Pipe port(SshConnection connection, String host, int port, Duration within) throws IOException, InterruptedException {
        DirectConnection way = connection.opened(System.nanoTime() + within.toNanos(), line -> {
            DirectConnection one = new DirectConnection(line.client.getConnection(), host, port);
            one.open();
            return one;
        });
        return new Pipe() {
            @Override
            public InputStream in() {
                return way.getInputStream();
            }

            @Override
            public OutputStream out() {
                return way.getOutputStream();
            }

            @Override
            public boolean open() {
                return way.isOpen();
            }

            @Override
            public void close() {
                SshConnection.POOL.execute(() -> quietly(way));
            }
        };
    }

    /** A command that stays, with nothing but its two streams. It is stopped on the server when the pipe is closed. */
    static Pipe command(SshConnection connection, String command, byte[] first, Duration within) throws IOException, InterruptedException {
        long end = System.nanoTime() + within.toNanos();
        HeldSession held = connection.opened(end, line -> HeldSession.open(line, false, true, end));
        try {
            Session.Command running = held.channel.exec(command);
            OutputStream out = running.getOutputStream();
            if (first != null && first.length > 0) {
                out.write(first);
                out.flush();
            }
            return new Pipe() {
                @Override
                public InputStream in() {
                    return running.getInputStream();
                }

                @Override
                public OutputStream out() {
                    return out;
                }

                @Override
                public boolean open() {
                    return held.channel.isOpen() && held.line.holds();
                }

                @Override
                public void close() {
                    held.stop();
                }
            };
        } catch (IOException | RuntimeException refused) {
            held.stop();
            throw refused;
        }
    }

    private static void quietly(DirectConnection way) {
        try {
            way.close();
        } catch (IOException | RuntimeException gone) {
            // The line went with it.
        }
    }
}
