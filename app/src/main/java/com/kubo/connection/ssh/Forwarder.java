package com.kubo.connection.ssh;

import net.schmizz.sshj.connection.channel.direct.DirectConnection;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Serves a port of this computer from one of the server, for as long as it is open. A program that is not listening
 * there refuses one visitor, not the ones after; and when the line breaks the port stays, for the next line to serve.
 */
final class Forwarder {

    /** How long a visitor waits for the line to be there again. */
    private static final Duration PATIENCE = Duration.ofSeconds(10);

    private final SshConnection connection;
    private final ServerSocket socket;
    private final String host;
    private final int port;
    private final Set<Socket> visitors = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    Forwarder(SshConnection connection, ServerSocket socket, String host, int port) {
        this.connection = connection;
        this.socket = socket;
        this.host = host;
        this.port = port;
    }

    void start() {
        Thread listener = new Thread(() -> {
            while (!closed) {
                try {
                    Socket visitor = socket.accept();
                    visitors.add(visitor);
                    SshConnection.POOL.execute(() -> serve(visitor));
                } catch (IOException ended) {
                    if (socket.isClosed()) {
                        return;
                    }
                }
            }
        }, "kubo-tunnel-" + socket.getLocalPort());
        listener.setDaemon(true);
        listener.start();
    }

    private void serve(Socket visitor) {
        DirectConnection there = null;
        try {
            visitor.setTcpNoDelay(true);
            there = connection.opened(System.nanoTime() + PATIENCE.toNanos(), line -> {
                DirectConnection way = new DirectConnection(line.client.getConnection(), host, port);
                way.open();
                return way;
            });
            DirectConnection channel = there;
            InputStream from = visitor.getInputStream();
            OutputStream to = channel.getOutputStream();
            SshConnection.POOL.execute(() -> {
                try {
                    from.transferTo(new Flushing(to));
                    to.close();
                } catch (IOException | RuntimeException ended) {
                    // One side has left: the other is told below.
                }
            });
            channel.getInputStream().transferTo(visitor.getOutputStream());
            visitor.shutdownOutput();
        } catch (IOException | RuntimeException refused) {
            // Nobody there, or the line broke: this visitor is let go, the port stays.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            visitors.remove(visitor);
            quietly(visitor);
            if (there != null && there.isOpen()) {
                try {
                    there.close();
                } catch (IOException | RuntimeException gone) {
                    // The line went with it.
                }
            }
        }
    }

    boolean closed() {
        return closed;
    }

    void close() {
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
            // Already closed.
        }
        visitors.forEach(Forwarder::quietly);
    }

    private static void quietly(Socket visitor) {
        try {
            visitor.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    /** The library keeps what is written until it is told to send it. */
    private static final class Flushing extends java.io.FilterOutputStream {

        Flushing(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] bytes, int from, int length) throws IOException {
            out.write(bytes, from, length);
            out.flush();
        }
    }
}
