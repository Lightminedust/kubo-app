package com.kubo.connection.ssh;

import org.apache.sshd.server.Environment;
import org.apache.sshd.server.ExitCallback;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.Arrays;

/**
 * An SSH server living inside the test. It does not run a real shell: a few fake commands are enough to check
 * what Kubo sends and how it reads the answers.
 *
 * <ul>
 *     <li>{@code echo TEXT}: prints TEXT and a line break</li>
 *     <li>{@code fail CODE MESSAGE}: prints MESSAGE on stderr and exits with CODE</li>
 *     <li>{@code cat}: copies its input to its output</li>
 *     <li>{@code count}: reads its input to the end and prints how many bytes arrived</li>
 *     <li>{@code flood BYTES}: prints BYTES times the letter x</li>
 *     <li>{@code hang}: never ends</li>
 *     <li>{@code sleep MS}: waits that long, then says so</li>
 *     <li>{@code ask SECRET}: prints a prompt with no line break, reads one line, says whether it matched</li>
 * </ul>
 */
final class TestServer implements AutoCloseable {

    static final String USER = "xana";
    static final String PASSWORD = "correct horse";

    private final SshServer server;
    private final String account;
    /** The passwords it was given, whoever for. */
    final java.util.List<String> offered = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Sessions open now, and how many may be: beyond it a new one is refused, politely, as sshd does. */
    private final java.util.concurrent.atomic.AtomicInteger openSessions = new java.util.concurrent.atomic.AtomicInteger();
    private volatile int sessionLimit = Integer.MAX_VALUE;
    /** How the session too many is refused: a real sshd says "connect failed", others "prohibited". */
    volatile int refusal = org.apache.sshd.common.SshConstants.SSH_OPEN_ADMINISTRATIVELY_PROHIBITED;
    /** Every command line the server was asked to run, so a test can check what Kubo actually sends. */
    private static final java.util.List<String> RECEIVED =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    /** What the account's shell says it is, to the question asked once a connection. It is not counted in {@link #received}. */
    volatile String shell = "bash ";
    final java.util.concurrent.atomic.AtomicInteger shellAsked = new java.util.concurrent.atomic.AtomicInteger();
    /** What it answers to a whole command, word for word. */
    static final java.util.Map<String, String> ANSWERS = new java.util.concurrent.ConcurrentHashMap<>();
    /** What this server answers to the vault's machine id command; empty for a system that has none. */
    static volatile String machineId = "8f1c3a5e9b2d4f60a7c8e1d2b3f4a5c6\n";

    /**
     * @param hostKey where the server keeps its own key; another file means another server identity
     * @param port    0 for any free port
     * @param allowedKey the only public key accepted, or null to refuse key authentication
     */
    TestServer(Path hostKey, int port, PublicKey allowedKey) throws IOException {
        this(hostKey, port, allowedKey, USER, PASSWORD);
    }

    /** @param password the only one accepted, or null to refuse them all */
    TestServer(Path hostKey, int port, PublicKey allowedKey, String account, String password) throws IOException {
        this.account = account;
        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(port);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(hostKey));
        server.setPasswordAuthenticator((user, given, session) -> {
            offered.add(user + ":" + given);
            return account.equals(user) && given.equals(password);
        });
        server.setPublickeyAuthenticator((user, key, session) -> allowedKey != null && account.equals(user)
                && Arrays.equals(key.getEncoded(), allowedKey.getEncoded()));
        server.setCommandFactory((channel, command) -> {
            if (!command.equals(LoginShell.QUESTION)) {
                return new FakeCommand(command);
            }
            shellAsked.incrementAndGet();
            return new FakeCommand("shell " + shell);
        });
        // sshd answers a session beyond MaxSessions with "administratively prohibited: open failed" and keeps the
        // connection; this server does the same.
        server.setChannelFactories(java.util.List.of(new org.apache.sshd.common.channel.ChannelFactory() {
            @Override
            public String getName() {
                return "session";
            }

            @Override
            public org.apache.sshd.common.channel.Channel createChannel(org.apache.sshd.common.session.Session session) {
                return new org.apache.sshd.server.channel.ChannelSession() {
                    @Override
                    public org.apache.sshd.client.future.OpenFuture open(long recipient, long rwSize, long packetSize,
                                                                         org.apache.sshd.common.util.buffer.Buffer buffer) {
                        if (openSessions.incrementAndGet() > sessionLimit) {
                            openSessions.decrementAndGet();
                            org.apache.sshd.client.future.DefaultOpenFuture refused =
                                    new org.apache.sshd.client.future.DefaultOpenFuture(this, new Object());
                            refused.setException(new org.apache.sshd.common.channel.exception.SshChannelOpenException(
                                    getChannelId(), refusal,
                                    "open failed"));
                            return refused;
                        }
                        addCloseFutureListener(closed -> openSessions.decrementAndGet());
                        return super.open(recipient, rwSize, packetSize, buffer);
                    }
                };
            }
        }, org.apache.sshd.server.forward.DirectTcpipFactory.INSTANCE));
        // What ssh -L asks for: the tunnels test opens one to a port on this machine.
        server.setForwardingFilter(org.apache.sshd.server.forward.AcceptAllForwardingFilter.INSTANCE);
        server.start();
    }

    int port() {
        return server.getPort();
    }

    /**
     * Refuses a channel beyond this many open at once on one connection, the way sshd refuses a session beyond
     * its MaxSessions.
     */
    void limitChannels(int max) throws InterruptedException {
        // Not under the question asked as the connection opens.
        for (int i = 0; i < 100 && openSessions.get() > 0; i++) {
            Thread.sleep(20);
        }
        sessionLimit = max;
    }

    /**
     * What the server has been asked to run since {@link #forgetReceived()}.
     */
    static java.util.List<String> received() {
        synchronized (RECEIVED) {
            return java.util.List.copyOf(RECEIVED);
        }
    }

    static void forgetReceived() {
        RECEIVED.clear();
    }

    /** Closes the door by itself on whoever has not signed in after that long, as sshd does after two minutes. */
    void patience(java.time.Duration most) {
        org.apache.sshd.core.CoreModuleProperties.AUTH_TIMEOUT.set(server, most);
    }

    SshTarget target() {
        return new SshTarget(account, "127.0.0.1", port());
    }

    @Override
    public void close() throws IOException {
        server.stop(true);
    }

    private static final class FakeCommand implements Command {

        private final String line;
        private InputStream in;
        private OutputStream out;
        private OutputStream err;
        private ExitCallback exit;
        private Thread thread;

        FakeCommand(String line) {
            this.line = line;
        }

        @Override
        public void setInputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public void setOutputStream(OutputStream out) {
            this.out = out;
        }

        @Override
        public void setErrorStream(OutputStream err) {
            this.err = err;
        }

        @Override
        public void setExitCallback(ExitCallback exit) {
            this.exit = exit;
        }

        @Override
        public void start(ChannelSession channel, Environment environment) {
            thread = new Thread(this::run, "fake-command");
            thread.setDaemon(true);
            thread.start();
        }

        @Override
        public void destroy(ChannelSession channel) {
            if (thread != null) {
                thread.interrupt();
            }
        }

        private void run() {
            if (!line.startsWith("shell ")) {
                RECEIVED.add(line);
            }
            String[] parts = line.split(" ", 3);
            int code = 0;
            try {
                if (line.equals(com.kubo.vault.Vault.MACHINE_ID)) {
                    // What /etc/machine-id holds, or the empty answer of a system without one.
                    write(out, machineId);
                    out.flush();
                    exit.onExit(machineId.isEmpty() ? 1 : 0);
                    return;
                }
                String known = ANSWERS.get(line);
                switch (known != null ? "known" : parts[0]) {
                    case "known" -> write(out, known);
                    case "echo", "shell" -> write(out, line.substring(parts[0].length() + 1) + "\n");
                    case "fail" -> {
                        write(err, parts.length > 2 ? parts[2] + "\n" : "");
                        code = Integer.parseInt(parts[1]);
                    }
                    case "cat" -> in.transferTo(out);
                    case "sleep" -> {
                        Thread.sleep(Long.parseLong(parts[1]));
                        write(out, "slept\n");
                    }
                    case "count" -> write(out, String.valueOf(in.transferTo(OutputStream.nullOutputStream())));
                    case "flood" -> {
                        byte[] chunk = new byte[64 * 1024];
                        Arrays.fill(chunk, (byte) 'x');
                        long left = Long.parseLong(parts[1]);
                        while (left > 0) {
                            int size = (int) Math.min(chunk.length, left);
                            out.write(chunk, 0, size);
                            left -= size;
                        }
                    }
                    // On a real server a terminal driver turns the interrupt character into SIGINT. This
                    // server has no terminal driver, so it watches for the character itself: what the test is
                    // really checking is that Kubo sends it.
                    case "hang" -> {
                        int read;
                        while ((read = in.read()) >= 0) {
                            if (read == 3) {
                                code = 130;
                                break;
                            }
                        }
                        if (read < 0) {
                            Thread.sleep(Long.MAX_VALUE);
                        }
                    }
                    // Behaves the way anything asking for a secret behaves: a prompt with no newline after
                    // it, then a line read from the input, then a verdict. Exactly the shape the console has
                    // to be able to answer.
                    case "ask" -> {
                        write(out, "Passphrase: ");
                        out.flush();
                        java.io.BufferedReader reader = new java.io.BufferedReader(
                                new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                        String answer = reader.readLine();
                        boolean right = parts.length > 1 && parts[1].equals(answer);
                        write(out, (right ? "unlocked" : "wrong passphrase") + "\n");
                        code = right ? 0 : 1;
                    }
                    default -> {
                        write(err, "unknown command: " + line + "\n");
                        code = 127;
                    }
                }
                out.flush();
                err.flush();
            } catch (InterruptedException e) {
                return;
            } catch (IOException e) {
                code = 1;
            }
            exit.onExit(code);
        }

        private static void write(OutputStream stream, String text) throws IOException {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
