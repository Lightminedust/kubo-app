package com.kubo.connection.ssh;

import javax.net.SocketFactory;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;

/**
 * The socket under a line. It sends what it is given at once, where the system would hold a small packet back to fill
 * a larger one, and it knows when something was last heard on it: the one sign that a line still works, whatever the
 * server is busy with.
 */
final class LineSocket extends SocketFactory {

    /** How long a server that took the connection has to say its first word. A frozen one takes it and says nothing. */
    private static final int FIRST_WORD_MS = 20_000;

    private volatile Socket socket;
    private volatile long heard = System.nanoTime();

    /** When something was last heard, in {@link System#nanoTime()}. */
    long heard() {
        return heard;
    }

    /** Ends it from here, at once: whoever is reading or writing on it is let go. */
    void cut() {
        Socket now = socket;
        if (now != null) {
            try {
                now.close();
            } catch (IOException alreadyClosed) {
                // Closed is what was wanted.
            }
        }
    }

    /** Whether the address it leaves from is gone from this computer: another network, or none. May take a moment. */
    boolean stranded() {
        Socket now = socket;
        try {
            return now != null && now.isConnected() && !now.isClosed() && !now.getLocalAddress().isAnyLocalAddress()
                    && NetworkInterface.getByInetAddress(now.getLocalAddress()) == null;
        } catch (SocketException cannotTell) {
            return false;
        }
    }

    @Override
    public Socket createSocket() {
        Socket made = new Heard();
        socket = made;
        return made;
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket made = createSocket();
        made.connect(new InetSocketAddress(host, port));
        return made;
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress from, int fromPort) throws IOException {
        Socket made = createSocket();
        made.bind(new InetSocketAddress(from, fromPort));
        made.connect(new InetSocketAddress(host, port));
        return made;
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        Socket made = createSocket();
        made.connect(new InetSocketAddress(host, port));
        return made;
    }

    @Override
    public Socket createSocket(InetAddress host, int port, InetAddress from, int fromPort) throws IOException {
        Socket made = createSocket();
        made.bind(new InetSocketAddress(from, fromPort));
        made.connect(new InetSocketAddress(host, port));
        return made;
    }

    private final class Heard extends Socket {

        @Override
        public void connect(SocketAddress place, int timeout) throws IOException {
            super.connect(place, timeout);
            setTcpNoDelay(true);
            setKeepAlive(true);
            heard = System.nanoTime();
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new Ear(super.getInputStream());
        }

        private final class Ear extends FilterInputStream {

            private boolean begun;

            Ear(InputStream in) {
                super(in);
            }

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
            }

            @Override
            public int read(byte[] into, int from, int most) throws IOException {
                int read;
                if (begun) {
                    read = in.read(into, from, most);
                } else {
                    setSoTimeout(FIRST_WORD_MS);
                    try {
                        read = in.read(into, from, most);
                    } catch (SocketTimeoutException nothing) {
                        throw new IOException("it takes the connection and says nothing", nothing);
                    }
                    setSoTimeout(0);
                    begun = true;
                }
                if (read > 0) {
                    heard = System.nanoTime();
                }
                return read;
            }
        }
    }
}
