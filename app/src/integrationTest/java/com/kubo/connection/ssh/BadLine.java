package com.kubo.connection.ssh;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** What lies between a computer and its server on a bad day: it can be cut, it can go silent, it can take nobody. */
public final class BadLine implements AutoCloseable {

    private final ServerSocket door;
    private volatile InetAddress host;
    private final int to;
    private final List<Socket> open = new CopyOnWriteArrayList<>();
    private final AtomicInteger taken = new AtomicInteger();
    private volatile boolean frozen;
    private volatile boolean refusing;
    private volatile int kilobytes;

    public BadLine(int to) throws IOException {
        this(InetAddress.getLoopbackAddress(), to);
    }

    public BadLine(InetAddress host, int to) throws IOException {
        this.host = host;
        this.to = to;
        this.door = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(() -> {
            while (!door.isClosed()) {
                try {
                    Socket one = door.accept();
                    if (refusing) {
                        reset(one);
                        continue;
                    }
                    taken.incrementAndGet();
                    open.add(one);
                    Socket other;
                    try {
                        other = new Socket(this.host, to);
                    } catch (IOException nobody) {
                        reset(one);
                        continue;
                    }
                    open.add(other);
                    carry(one, other);
                    carry(other, one);
                } catch (IOException ended) {
                    // Closed, or nobody at the other end.
                }
            }
        });
    }

    public int port() {
        return door.getLocalPort();
    }

    /** The server is at another address from now on: a machine started again may have been given a new one. */
    public void lead(InetAddress there) {
        host = there;
    }

    /** How many lines were opened through it. */
    public int taken() {
        return taken.get();
    }

    /** Nothing passes any more, and nobody is told. */
    public void freeze(boolean on) {
        frozen = on;
    }

    /** Carries no more than so many KB a second each way; 0 to carry all it is given. */
    public void slow(int kilobytesPerSecond) {
        kilobytes = kilobytesPerSecond;
    }

    public void refuse(boolean on) {
        refusing = on;
    }

    /** Breaks what is open. */
    public void cut() {
        for (Socket one : open) {
            reset(one);
        }
        open.clear();
    }

    private void carry(Socket from, Socket into) {
        Thread.ofVirtual().start(() -> {
            byte[] some = new byte[16 * 1024];
            try {
                InputStream in = from.getInputStream();
                OutputStream out = into.getOutputStream();
                int read;
                while ((read = in.read(some)) >= 0) {
                    while (frozen) {
                        Thread.sleep(20);
                    }
                    out.write(some, 0, read);
                    int pace = kilobytes;
                    if (pace > 0) {
                        Thread.sleep(Duration.ofNanos(read * 1_000_000_000L / 1024 / pace));
                    }
                }
            } catch (IOException | InterruptedException ended) {
                // Cut.
            }
            quietly(from);
            quietly(into);
        });
    }

    private static void reset(Socket one) {
        try {
            one.setSoLinger(true, 0);
        } catch (IOException gone) {
            // Already closed.
        }
        quietly(one);
    }

    private static void quietly(Socket one) {
        try {
            one.close();
        } catch (IOException gone) {
            // Already closed.
        }
    }

    @Override
    public void close() throws IOException {
        frozen = false;
        door.close();
        cut();
    }
}
