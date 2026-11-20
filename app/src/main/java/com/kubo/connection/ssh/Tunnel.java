package com.kubo.connection.ssh;

import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Objects;

/**
 * A port of the server opened on this computer, through the SSH connection already held: what {@code ssh -L}
 * does. Nothing is changed on the server and nothing is exposed there; the port answers on this computer only,
 * on 127.0.0.1, for as long as the tunnel is open.
 *
 * @param localPort  the port on this computer
 * @param remoteHost where the server sends what arrives, as seen from the server: usually 127.0.0.1
 * @param remotePort the port on the server
 */
public record Tunnel(int localPort, String remoteHost, int remotePort, Handle handle) {

    /** What closes a tunnel: the listening socket here and the forwarder that serves it. */
    public static final class Handle {
        private final ServerSocket socket;
        private final LocalPortForwarder forwarder;
        private volatile boolean closed;

        Handle(ServerSocket socket, LocalPortForwarder forwarder) {
            this.socket = socket;
            this.forwarder = forwarder;
        }

        boolean closed() {
            return closed;
        }

        void close() {
            closed = true;
            try {
                forwarder.close();
            } catch (IOException | RuntimeException ignored) {
                // Closing the socket below ends it either way.
            }
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }

    public Tunnel {
        Objects.requireNonNull(remoteHost, "remoteHost");
        Objects.requireNonNull(handle, "handle");
    }

    /** Where to point a client on this computer. */
    public String local() {
        return "localhost:" + localPort;
    }

    public boolean open() {
        return !handle.closed();
    }

    /** The command a terminal would have needed for the same thing, for the log. */
    public String command() {
        return "ssh -N -L " + localPort + ":" + (remoteHost.contains(":") ? "[" + remoteHost + "]" : remoteHost)
                + ":" + remotePort;
    }

    /**
     * Where the server should send a tunnel for a socket bound to this address. A socket on every address
     * answers on the loopback too, which is the one address certain to be there.
     */
    public static String targetFor(String bindAddress) {
        String address = bindAddress == null ? "" : bindAddress.strip();
        if (address.startsWith("[") && address.endsWith("]")) {
            address = address.substring(1, address.length() - 1);
        }
        int zone = address.indexOf('%');
        if (zone > 0) {
            address = address.substring(0, zone);
        }
        return switch (address) {
            case "", "*", "0.0.0.0", "::", "[::]" -> "127.0.0.1";
            default -> address;
        };
    }
}
