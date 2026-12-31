package com.kubo.databases.line;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.Pipe;
import com.kubo.files.ShellQuote;
import com.kubo.privilege.Privilege;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.function.Supplier;
import net.schmizz.sshj.connection.channel.OpenFailException;

/**
 * How Kubo comes to a database: through the server, by the port the server itself reaches, or from this computer. Nothing is installed
 * and nothing is opened on the way. A server that lets no port through is asked to pass the two streams on instead, with whichever of
 * its programs can.
 */
@FunctionalInterface
public interface Road {

    Duration PATIENCE = Duration.ofSeconds(8);

    Pipe open() throws IOException;

    /** A port of the server, or one only the server reaches. */
    static Road from(ServerConnection server, String host, int port) {
        return () -> {
            try {
                return server.reach(host, port, PATIENCE);
            } catch (OpenFailException refused) {
                if (refused.getReason() != OpenFailException.Reason.ADMINISTRATIVELY_PROHIBITED) {
                    throw new IOException(t("nobody answers on port {0}", String.valueOf(port)), refused);
                }
                return server.pipe(relay(host, port), null, PATIENCE);
            }
        };
    }

    /**
     * A port inside a container, whether it is published or not.
     *
     * @param address its own address on its network, empty when it has none
     * @param root    what makes a command one of root's; it gives null as long as nobody is root
     */
    static Road inside(ServerConnection server, String container, String address, int port, Supplier<Privilege> root) {
        return () -> {
            if (!address.isEmpty()) {
                try {
                    return server.reach(address, port, PATIENCE);
                } catch (OpenFailException refused) {
                    // Docker without root keeps its networks to itself, and some servers let no port through: it is asked from inside.
                }
            }
            String command = "docker exec -i " + ShellQuote.quote(container) + " sh -c " + ShellQuote.quote(relay("127.0.0.1", port));
            Privilege right = root.get();
            if (right == null) {
                return server.pipe(command, null, PATIENCE);
            }
            Privilege.Command wrapped = right.asRootReadingInput(command);
            return server.pipe(wrapped.command(), wrapped.input(), PATIENCE);
        };
    }

    /** From this computer, without any server. */
    static Road direct(String host, int port) {
        return () -> {
            Socket socket = new Socket();
            try {
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                socket.connect(new InetSocketAddress(host, port), (int) PATIENCE.toMillis());
            } catch (IOException refused) {
                socket.close();
                throw new IOException(t("{0} does not answer from this computer", host + ":" + port), refused);
            }
            return of(socket);
        };
    }

    /** The same road, with everything on it encrypted, as the ones who host databases ask for. */
    default Road encrypted(String host, boolean trusting) {
        return () -> Shut.around(open(), host, trusting);
    }

    /** Whether that is what was said, whichever machine it was about. */
    static boolean unvouchedFor(String why) {
        String[] around = unvouched("\n").split("\n", -1);
        return why.startsWith(around[0]) && why.endsWith(around[1]) && why.length() > around[0].length() + around[1].length();
    }

    /** What is said of an encrypted line whose other end shows a certificate that proves nothing. */
    static String unvouched(String host) {
        return t("nobody known vouches for the certificate of {0}", host);
    }

    static Pipe of(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();
        return new Pipe() {
            @Override
            public InputStream in() {
                return in;
            }

            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public boolean open() {
                return !socket.isClosed();
            }

            @Override
            public void close() {
                try {
                    socket.close();
                } catch (IOException gone) {
                    // Closed is what was wanted.
                }
            }
        };
    }

    /** What passes two streams on: whichever of these the place has. */
    private static String relay(String host, int port) {
        String there = ShellQuote.quote(host) + " " + port;
        return "if command -v bash >/dev/null 2>&1; then exec bash -c 'exec 3<>/dev/tcp/$0/$1 || exit 1; cat <&3 & cat >&3; kill $! 2>/dev/null' "
                + there + "; elif command -v nc >/dev/null 2>&1; then exec nc " + there + "; else exec socat - TCP:"
                + host.replaceAll("[^A-Za-z0-9.:-]", "")
                + ":" + port + "; fi";
    }
}
