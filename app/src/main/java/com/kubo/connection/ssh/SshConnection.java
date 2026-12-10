package com.kubo.connection.ssh;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import net.schmizz.keepalive.KeepAliveProvider;
import net.schmizz.sshj.DefaultConfig;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.connection.ConnectionException;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.common.DisconnectReason;
import net.schmizz.sshj.common.KeyType;
import net.schmizz.sshj.transport.TransportException;
import net.schmizz.sshj.transport.verification.OpenSSHKnownHosts;
import net.schmizz.sshj.userauth.UserAuthException;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;
import net.schmizz.sshj.userauth.method.AuthKeyboardInteractive;
import net.schmizz.sshj.userauth.method.AuthPassword;
import net.schmizz.sshj.userauth.method.PasswordResponseProvider;
import net.schmizz.sshj.userauth.password.PasswordFinder;
import net.schmizz.sshj.userauth.password.Resource;

import java.io.ByteArrayInputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.nio.CharBuffer;
import java.nio.ByteBuffer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * An authenticated SSH session to one server.
 */
public final class SshConnection implements AutoCloseable {

    /**
     * Servers trusted by Kubo, in OpenSSH known_hosts format.
     */
    public static final Path KNOWN_HOSTS = Path.of(System.getProperty("user.home"), ".kubo", "known_hosts");

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    // Long enough for the user to compare the fingerprint before the key exchange gives up.
    private static final int HANDSHAKE_TIMEOUT_MS = 180_000;
    private static final int KEEP_ALIVE_SECONDS = 15;
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(15);
    // Output left to read once the command has exited.
    private static final long STREAM_TIMEOUT_MS = 5_000;
    // Output kept per stream; the largest needed are folder listings, well below this.
    static final int MAX_KEPT_BYTES = 8 * 1024 * 1024;

    private static final ExecutorService STREAM_READERS = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh-stream");
        thread.setDaemon(true);
        return thread;
    });
    // Looks at streamed commands for a cancel while they are silent, as reading them only sees one between chunks.
    private static final ScheduledExecutorService CANCEL_WATCH = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh-cancel");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * The identity a server presents during the handshake.
     */
    public record HostKey(String host, String algorithm, String fingerprint) {
    }

    @FunctionalInterface
    public interface HostKeyPrompt {

        /**
         * Asks whether to trust a server seen for the first time. Called from a background thread;
         * it may block until the user decides.
         */
        boolean trust(HostKey hostKey);
    }

    private final SSHClient client;
    private final SshTarget target;
    private final String hostKeyWarning;
    /** The fingerprint of the key this session signed in with, or null when it signed in with a password. */
    private final String keyFingerprint;
    /**
     * How many commands run at once on this connection: few enough for the server to accept them all. A
     * server refusing one more teaches it the real number; see {@link SessionGate}.
     */
    private final SessionGate gate = new SessionGate(MAX_AT_ONCE);
    /** The server this connection goes through, or null when it goes straight; closed with it. */
    private SSHClient hop;
    /**
     * The open connection this one goes through, kept open by its own screen and never closed from here; null when
     * this one goes straight or through a hop of its own.
     */
    private SshConnection via;
    /** The ports of the server opened on this computer, closed with the connection. */
    private final java.util.List<Tunnel> tunnels = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** What the private key that signed in adds to the vault's key ({@link KeySecret}); null after a password. */
    private byte[] keySecret;

    /** Why the transport went down, as sshj reported it: its reason, then its message. Null while it is up. */
    private volatile String[] drop;

    private SshConnection(SSHClient client, SshTarget target, String hostKeyWarning, String keyFingerprint) {
        this.client = client;
        this.target = target;
        this.hostKeyWarning = hostKeyWarning;
        this.keyFingerprint = keyFingerprint;
        // Kept so the screen can say where the line broke rather than only that it did.
        client.getTransport().setDisconnectListener((reason, message) -> {
            if (drop == null) {
                drop = new String[]{reason == null ? null : reason.name(), message == null ? "" : message};
            }
        });
    }

    /**
     * Where the connection broke, from what sshj reported as it went down, or from {@code fallback} when it reported
     * nothing.
     *
     * @param fallback the error a command met, used when the transport itself said nothing
     */
    public LinkLoss.Cause dropCause(String fallback) {
        String[] seen = drop;
        return seen == null ? LinkLoss.classify(null, fallback) : LinkLoss.classify(seen[0], seen[1]);
    }

    /** What the transport said as it went down, or empty. */
    public String dropMessage() {
        String[] seen = drop;
        return seen == null ? "" : seen[1];
    }

    /**
     * The SHA256 fingerprint of the key this session signed in with, as {@code ssh-keygen -l} writes it, or
     * empty when it signed in with a password. Screens use it to refuse taking away the way in being used.
     */
    public Optional<String> keyFingerprint() {
        return Optional.ofNullable(keyFingerprint);
    }

    /**
     * What the private key this session signed in with adds to the key of the server's vault: a copy, for the
     * caller to wipe once used. Empty after a password, or once the connection is closed.
     */
    public synchronized Optional<byte[]> keySecret() {
        return keySecret == null ? Optional.empty() : Optional.of(keySecret.clone());
    }

    /**
     * Opens a port of the server on this computer, through this connection, on 127.0.0.1 only.
     *
     * @param remoteHost where the server sends the traffic, as the server sees it
     * @param wanted     the port wanted here; when it is taken, the system picks a free one
     * @throws IOException when no port could be opened here, or the connection is gone
     */
    public Tunnel openTunnel(String remoteHost, int remotePort, int wanted) throws IOException {
        Objects.requireNonNull(remoteHost, "remoteHost");
        if (remotePort < 1 || remotePort > 65_535) {
            throw new IllegalArgumentException("Not a port: " + remotePort);
        }
        if (!isConnected()) {
            throw new IOException("The connection to the server is closed");
        }
        java.net.InetAddress loopback = java.net.InetAddress.getLoopbackAddress();
        java.net.ServerSocket socket = null;
        if (wanted >= 1024 && wanted <= 65_535) {
            try {
                socket = new java.net.ServerSocket(wanted, 50, loopback);
            } catch (IOException taken) {
                socket = null;
            }
        }
        if (socket == null) {
            socket = new java.net.ServerSocket(0, 50, loopback);
        }
        socket.setReuseAddress(true);
        net.schmizz.sshj.connection.channel.direct.LocalPortForwarder forwarder = client.newLocalPortForwarder(
                new net.schmizz.sshj.connection.channel.direct.Parameters(loopback.getHostAddress(),
                        socket.getLocalPort(), remoteHost, remotePort), socket);
        Tunnel tunnel = new Tunnel(socket.getLocalPort(), remoteHost, remotePort,
                new Tunnel.Handle(socket, forwarder));
        Thread listener = new Thread(() -> {
            try {
                forwarder.listen();
            } catch (IOException ended) {
                // Closed here or by the server: either way the tunnel is over.
            } finally {
                closeTunnel(tunnel);
            }
        }, "kubo-tunnel-" + tunnel.localPort());
        listener.setDaemon(true);
        listener.start();
        tunnels.add(tunnel);
        return tunnel;
    }

    /** Closes one tunnel. Nothing happens when it is already closed. */
    public void closeTunnel(Tunnel tunnel) {
        if (tunnel == null) {
            return;
        }
        tunnels.remove(tunnel);
        tunnel.handle().close();
    }

    /** The tunnels open now, oldest first. */
    public java.util.List<Tunnel> tunnels() {
        return java.util.List.copyOf(tunnels);
    }

    /**
     * Why the server's key, trusted during this connection, was not remembered; empty when it was or was known.
     */
    public Optional<String> hostKeyWarning() {
        return Optional.ofNullable(hostKeyWarning);
    }

    /**
     * Connects and authenticates. The secrets inside {@code credentials} are wiped before this returns.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt)
            throws SshConnectionException {
        return open(target, credentials, prompt, KNOWN_HOSTS);
    }

    /**
     * Connects and authenticates, saying which step it is on. This is the one the screen uses.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     java.util.function.Consumer<Step> onStep) throws SshConnectionException {
        return open(target, credentials, prompt, KNOWN_HOSTS, onStep);
    }

    /**
     * Where an attempt has got to. Opening a connection is three separate waits, and on a slow server or a
     * wrong address they are very different lengths: a screen that says only "please wait" for all three
     * leaves the user with nothing to do but press the button again.
     */
    public enum Step {

        READING_THE_KEY("READING THE KEY"),
        REACHING_THE_SERVER("REACHING THE SERVER"),
        AUTHENTICATING("AUTHENTICATING");

        private final String label;

        Step(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * Connects and authenticates, trusting the servers listed in another known_hosts file, e.g. for tests.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     Path knownHosts) throws SshConnectionException {
        return open(target, credentials, prompt, knownHosts, step -> { });
    }

    /**
     * Connects and authenticates, telling the caller which step is being waited on as each one begins.
     *
     * @param onStep called off the UI thread, once per step, before that step is waited on
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     Path knownHosts, java.util.function.Consumer<Step> onStep)
            throws SshConnectionException {
        return open(target, credentials, prompt, knownHosts, onStep, null);
    }

    /**
     * Opens a connection through another server first, the way {@code ssh -J jump target} does: the jump is
     * signed in to with the same key or password, and the target is reached from it. Each server's host key is
     * checked on its own, against its own name.
     *
     * @param jump the server in between, or null to go straight to the target
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     java.util.function.Consumer<Step> onStep, SshTarget jump)
            throws SshConnectionException {
        return open(target, credentials, prompt, KNOWN_HOSTS, onStep, jump);
    }

    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     Path knownHosts, java.util.function.Consumer<Step> onStep, SshTarget jump)
            throws SshConnectionException {
        Objects.requireNonNull(knownHosts, "knownHosts");
        Objects.requireNonNull(onStep, "onStep");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(credentials, "credentials");
        Objects.requireNonNull(prompt, "prompt");

        DefaultConfig config = new DefaultConfig();
        config.setKeepAliveProvider(KeepAliveProvider.KEEP_ALIVE);
        SSHClient client = new SSHClient(config);
        client.setConnectTimeout(CONNECT_TIMEOUT_MS);
        client.getTransport().setTimeoutMs(HANDSHAKE_TIMEOUT_MS);
        SSHClient hop = null;

        try {
            // Read the key first: a wrong passphrase is reported without touching the network.
            KeyProvider key = null;
            if (credentials instanceof SshCredentials.KeyFile keyFile) {
                onStep.accept(Step.READING_THE_KEY);
                key = loadKey(client, keyFile);
            }

            TrustOnFirstUse verifier = createVerifier(prompt, knownHosts);
            client.addHostKeyVerifier(verifier);
            onStep.accept(Step.REACHING_THE_SERVER);
            if (jump == null) {
                connect(client, target, verifier);
            } else {
                hop = new SSHClient(config);
                hop.setConnectTimeout(CONNECT_TIMEOUT_MS);
                hop.getTransport().setTimeoutMs(HANDSHAKE_TIMEOUT_MS);
                TrustOnFirstUse hopVerifier = createVerifier(prompt, knownHosts);
                hop.addHostKeyVerifier(hopVerifier);
                connect(hop, jump, hopVerifier);
                authenticate(hop, jump, credentials, key);
                hop.getConnection().getKeepAlive().setKeepAliveInterval(KEEP_ALIVE_SECONDS);
                try {
                    net.schmizz.sshj.connection.channel.direct.DirectConnection through =
                            hop.newDirectConnection(target.host(), target.port());
                    client.connectVia(through, target.host(), target.port());
                } catch (IOException e) {
                    if (verifier.keyChanged()) {
                        throw new SshConnectionException(Reason.HOST_KEY_CHANGED,
                                "The server's host key changed since the last connection.", e, verifier.changedHost());
                    }
                    throw new SshConnectionException(Reason.UNREACHABLE, jump.host() + " could not reach "
                            + target.host() + ":" + target.port() + " (" + e.getMessage() + ")", e);
                }
            }
            onStep.accept(Step.AUTHENTICATING);
            authenticate(client, target, credentials, key);

            client.getConnection().getKeepAlive().setKeepAliveInterval(KEEP_ALIVE_SECONDS);
            String used = null;
            byte[] secret = null;
            if (key != null) {
                try {
                    used = fingerprint(key.getPublic());
                } catch (IOException | RuntimeException unreadable) {
                    used = null;
                }
                try {
                    secret = KeySecret.of(key.getPrivate());
                } catch (IOException | RuntimeException unreadable) {
                    secret = null;
                }
            }
            SshConnection opened = new SshConnection(client, target, verifier.notSaved(), used);
            opened.hop = hop;
            synchronized (opened) {
                opened.keySecret = secret;
            }
            return opened;
        } catch (SshConnectionException e) {
            disconnectQuietly(client);
            if (hop != null) {
                disconnectQuietly(hop);
            }
            throw e;
        } finally {
            credentials.wipe();
        }
    }

    /**
     * Opens a connection to a server through one already open, the way {@code ssh -J} does, without a second
     * sign in to the first: the target is reached from it over the same session.
     *
     * @param pinned the target's host keys as recorded when a link was made ("type base64" or known_hosts lines):
     *               the target must present one of them. Empty to check it against this computer's trusted servers,
     *               asking the user the first time.
     */
    public static SshConnection openThrough(SshConnection via, SshTarget target, SshCredentials credentials,
                                            HostKeyPrompt prompt, java.util.List<String> pinned)
            throws SshConnectionException {
        Objects.requireNonNull(via, "via");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(credentials, "credentials");
        Objects.requireNonNull(prompt, "prompt");
        DefaultConfig config = new DefaultConfig();
        config.setKeepAliveProvider(KeepAliveProvider.KEEP_ALIVE);
        SSHClient client = new SSHClient(config);
        client.setConnectTimeout(CONNECT_TIMEOUT_MS);
        client.getTransport().setTimeoutMs(HANDSHAKE_TIMEOUT_MS);
        try {
            KeyProvider key = null;
            if (credentials instanceof SshCredentials.KeyFile keyFile) {
                key = loadKey(client, keyFile);
            } else if (credentials instanceof SshCredentials.KeyText keyText) {
                key = loadText(config, keyText);
            }
            TrustOnFirstUse verifier = null;
            Pinned pins = null;
            if (pinned == null || pinned.isEmpty()) {
                verifier = createVerifier(prompt, KNOWN_HOSTS);
                client.addHostKeyVerifier(verifier);
            } else {
                pins = new Pinned(pinned);
                client.addHostKeyVerifier(pins);
            }
            if (!via.isConnected()) {
                throw new SshConnectionException(Reason.UNREACHABLE, via.target().host() + " is not connected");
            }
            try {
                net.schmizz.sshj.connection.channel.direct.DirectConnection through =
                        via.client.newDirectConnection(target.host(), target.port());
                client.connectVia(through, target.host(), target.port());
            } catch (IOException e) {
                if (verifier != null && verifier.keyChanged()) {
                    throw new SshConnectionException(Reason.HOST_KEY_CHANGED,
                            "The server's host key changed since the last connection.", e, verifier.changedHost());
                }
                if (pins != null && pins.refused()) {
                    throw new SshConnectionException(Reason.HOST_KEY_CHANGED,
                            "The server's host key is not the one recorded when the link was made.", e,
                            target.host());
                }
                throw new SshConnectionException(Reason.UNREACHABLE, via.target().host() + " could not reach "
                        + target.host() + ":" + target.port() + " (" + e.getMessage() + ")", e);
            }
            authenticate(client, target, credentials, key);
            client.getConnection().getKeepAlive().setKeepAliveInterval(KEEP_ALIVE_SECONDS);
            String used = null;
            byte[] secret = null;
            if (key != null) {
                try {
                    used = fingerprint(key.getPublic());
                } catch (IOException | RuntimeException unreadable) {
                    used = null;
                }
                try {
                    secret = KeySecret.of(key.getPrivate());
                } catch (IOException | RuntimeException unreadable) {
                    secret = null;
                }
            }
            SshConnection opened = new SshConnection(client, target, verifier == null ? null : verifier.notSaved(),
                    used);
            opened.via = via;
            synchronized (opened) {
                opened.keySecret = secret;
            }
            return opened;
        } catch (SshConnectionException e) {
            disconnectQuietly(client);
            throw e;
        } finally {
            credentials.wipe();
        }
    }

    /** The connection this one goes through, when it was opened through one. */
    public Optional<SshConnection> via() {
        return Optional.ofNullable(via);
    }

    public SshTarget target() {
        return target;
    }

    public boolean isConnected() {
        return client.isConnected() && client.isAuthenticated();
    }

    /**
     * Runs a command on the server and waits for it to finish. Never throws: a command that cannot run
     * comes back with {@link CommandEntry#NOT_RUN} and the reason in {@code error}.
     */
    public CommandEntry exec(String command) {
        return exec(command, null, COMMAND_TIMEOUT);
    }

    /**
     * Runs a command with bytes on its standard input and its own time limit, e.g. to save a file or copy
     * a large folder. The input is not part of the command, so it never appears in the history.
     *
     * @param input sent then closed; null to send nothing
     */
    public CommandEntry exec(String command, byte[] input, Duration timeout) {
        return exec(command, input == null ? null : new ByteArrayInputStream(input), sent -> {
        }, () -> false, timeout);
    }

    /**
     * Runs a command fed with a stream, such as a file being uploaded, reporting the bytes sent as they go.
     * Cancelling stops the stream early: the command sees its input end and must notice it is incomplete.
     *
     * @param input     sent then closed; null to send nothing
     * @param onSent    receives the total of bytes sent so far
     * @param cancelled checked between chunks
     * @param timeout   how long the command may run once its whole input is sent
     */
    public CommandEntry exec(String command, InputStream input, LongConsumer onSent, BooleanSupplier cancelled,
                             Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onSent, "onSent");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        Session opened;
        try {
            opened = openSession(true);
        } catch (IOException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
        try (Session session = opened) {
            Session.Command running = session.exec(command);

            // Both streams are drained at the same time: a command filling one of them
            // would otherwise block while we wait on the other.
            Future<String> output = STREAM_READERS.submit(() -> readText(running.getInputStream()));
            Future<String> error = STREAM_READERS.submit(() -> readText(running.getErrorStream()));

            boolean stopped = false;
            // Closing the input tells the command nothing more is coming, so one reading it does not wait forever.
            try (OutputStream stdin = running.getOutputStream()) {
                if (input != null) {
                    stopped = pump(input, stdin, onSent, cancelled);
                }
            } catch (IOException commandStoppedReading) {
                // The command exited before reading everything, e.g. a refused upload: its exit status says why.
            }

            // Throws once the timeout is reached, so a command that never ends cannot block Kubo.
            if (!finished(running, timeout)) {
                return notRun(executedAt, command, describe(new TimeoutException(), timeout));
            }
            Integer exitStatus = running.getExitStatus();
            String out = output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            String err = error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (stopped) {
                return notRun(executedAt, command, "Cancelled");
            }
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus, out, err,
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        } finally {
            release();
        }
    }

    /**
     * Runs a command with bytes on its standard input, handing every line it prints to {@code onLine} as it
     * arrives instead of only at the end.
     *
     * <p>For the one command in Kubo whose progress is worth watching: a package manager fetching and unpacking
     * takes a minute on a slow mirror, and it says what it is doing the whole time. Its output is still kept and
     * still returned, so the history keeps what it always kept.
     *
     * <p>{@code onLine} is called on a reader thread, not the UI thread, and a carriage return ends a line as
     * well as a newline: that is how a package manager redraws a progress line in place.
     *
     * @param input sent then closed; null to send nothing, which is what a command needing no password does
     */
    /**
     * A command that is still running and can be answered.
     *
     * <p>Handed to the caller once the command has started, and useless afterwards.
     */
    /** What a terminal sends when somebody presses Control-C. */
    private static final int INTERRUPT = 3;

    /**
     * One line from a command that has a terminal.
     *
     * <p>{@code waiting} is the whole reason this is a record rather than a string. A command that is asking
     * for something does not end the line it asks on: the cursor stays there. So a line handed over because
     * the far end went quiet without finishing it is, by that fact alone, a command waiting to be answered.
     * That is knowing rather than guessing, and no reading of the words could do as well: "Password:" is a
     * question and "root@vmi:~#" is a question, and they have nothing in common to match on.
     *
     * @param text    the line as it arrived, escape sequences and all
     * @param waiting true when the line never ended and the command stopped there
     */
    public record Line(String text, boolean waiting) {
    }

    public interface Live {

        /**
         * Sends one line of input, with the newline the waiting program expects.
         *
         * <p>The array is wiped once written. Kubo holds answers as characters rather than as strings for the
         * same reason it holds passwords that way: a string stays in memory until something else needs the
         * space, and there is no way to ask for it back.
         */
        void answer(char[] text);

        /** Control-C, for a command that will not end on its own. */
        void interrupt();

        /** False once the command has finished, whatever it finished as. */
        boolean running();

        /**
         * Stops it and lets the channel go.
         *
         * <p>Control-C first, which is what a program following a log is waiting to be told. Then the channel
         * itself, because a few of them catch the interrupt and carry on, and something closed here must not
         * be left running on the server until the timeout remembers it.
         */
        void stop();
    }

    /**
     * Runs one command with a terminal, so that anything it asks can be answered.
     *
     * <p>This is the only place in Kubo that allocates a pseudo-terminal, and only the typed console uses it.
     * A terminal is exactly what a person needs and exactly what a parser does not: it merges standard error
     * into standard output and sprinkles escape sequences through both, which would quietly ruin every reading
     * the other screens depend on. They keep {@link #exec} and {@link #execWatching}.
     *
     * <p>What it buys is the thing the console could not do at all. {@code sudo}, {@code ssh} and {@code git}
     * refuse to read a password from a pipe; they open the terminal directly. Without one they hang until the
     * timeout, which is what somebody trying to clone a private repository ran into.
     *
     * <p>Still one command, one session, one entry in the log. A terminal and a persistent shell are separate
     * things, and only the second would cost Kubo its promise that the log lists the commands it sent.
     *
     * @param onLine  called on a reader thread as output arrives, never on the UI thread
     * @param started called once, with the handle for answering, once the output is being read
     * @param timeout how long the command may run in total; Control-C is the way out before then
     */
    public CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started,
                                        Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onLine, "onLine");
        Objects.requireNonNull(started, "started");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        Session opened;
        try {
            opened = openSession(false);
        } catch (IOException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
        try (Session session = opened) {
            // Before exec, and for this command alone.
            session.allocateDefaultPTY();
            Session.Command running = session.exec(command);
            OutputStream stdin = running.getOutputStream();
            AtomicBoolean alive = new AtomicBoolean(true);

            Live handle = new Live() {
                @Override
                public void answer(char[] text) {
                    if (text == null || !alive.get()) {
                        return;
                    }
                    try {
                        ByteBuffer bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(text));
                        byte[] line = new byte[bytes.remaining() + 1];
                        bytes.get(line, 0, line.length - 1);
                        line[line.length - 1] = '\n';
                        stdin.write(line);
                        stdin.flush();
                        java.util.Arrays.fill(line, (byte) 0);
                    } catch (IOException gone) {
                        // The command stopped reading; its exit status is what says why.
                    } finally {
                        java.util.Arrays.fill(text, '\0');
                    }
                }

                /**
                 * Control-C, sent the way a terminal sends it: the interrupt character on the input, which the
                 * server's terminal driver turns into SIGINT for whatever is in the foreground.
                 *
                 * <p>Not the SSH "signal" request. Plenty of servers, OpenSSH included for most of its life,
                 * ignore that request outright, so a command would sit there until the timeout took it while
                 * Kubo believed it had asked politely. The character is what actually works, and having a
                 * terminal is what makes it possible.
                 */
                @Override
                public void interrupt() {
                    if (!alive.get()) {
                        return;
                    }
                    try {
                        stdin.write(INTERRUPT);
                        stdin.flush();
                    } catch (IOException gone) {
                        // The command already stopped reading.
                    }
                }

                @Override
                public boolean running() {
                    return alive.get();
                }

                @Override
                public void stop() {
                    interrupt();
                    try {
                        session.close();
                    } catch (Exception alreadyGone) {
                        // Closing twice, or closing one the server has already dropped.
                    }
                }
            };

            // A terminal merges the two streams, so there is only one to read.
            // Reading starts before the handle is handed over, not after. The other way round, nothing was
            // being read while the caller decided what to do with the handle, so the first thing the command
            // said, which is usually the question it is waiting on, sat unread until that returned.
            Future<String> output = STREAM_READERS.submit(() -> readInteractive(running.getInputStream(), onLine));
            started.accept(handle);
            boolean ended = finished(running, timeout);
            alive.set(false);
            try {
                stdin.close();
            } catch (IOException alreadyGone) {
                // The command closed it first.
            }
            if (!ended) {
                return notRun(executedAt, command, describe(new TimeoutException(), timeout));
            }
            Integer exitStatus = running.getExitStatus();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus,
                    output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS), "",
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
    }

    public CommandEntry execWatching(String command, byte[] input, Consumer<String> onLine, Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onLine, "onLine");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        Session opened;
        try {
            opened = openSession(false);
        } catch (IOException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
        try (Session session = opened) {
            Session.Command running = session.exec(command);

            // Both streams are drained at the same time, as everywhere else here: a command filling one of them
            // would block while we waited on the other.
            // Both streams are handed over line by line, not just the first. A package manager says the most
            // interesting things on standard error: that it is waiting for another apt to release the lock,
            // that a repository would not answer, that a key has expired. Watching only standard output showed
            // a card that sat there for minutes with nothing on it while apt was explaining itself the whole
            // time. They are still kept apart in the entry; only the watching is shared.
            Future<String> output = STREAM_READERS.submit(() -> readLines(running.getInputStream(), onLine));
            Future<String> error = STREAM_READERS.submit(() -> readLines(running.getErrorStream(), onLine));

            try (OutputStream stdin = running.getOutputStream()) {
                if (input != null) {
                    stdin.write(input);
                    stdin.flush();
                }
            } catch (IOException commandStoppedReading) {
                // The command exited before reading its input; its exit status says why.
            }

            if (!finished(running, timeout)) {
                return notRun(executedAt, command, describe(new TimeoutException(), timeout));
            }
            Integer exitStatus = running.getExitStatus();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus,
                    output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
    }

    /**
     * Runs a command whose output is streamed into {@code sink} instead of being kept, such as a file being
     * downloaded, reporting the bytes received as they come. The entry's output stays empty.
     * A failure of the sink stops the command and comes back as {@link CommandEntry#NOT_RUN} with "Local: …".
     *
     * @param cancelled checked between chunks; cancelling closes the session and comes back as "Cancelled"
     * @param timeout   how long the command may run once its output has ended
     */
    public CommandEntry execInto(String command, OutputStream sink, LongConsumer onReceived,
                                 BooleanSupplier cancelled, Duration timeout) {
        return execInto(command, null, sink, onReceived, cancelled, timeout);
    }

    /**
     * The same, for a command that has something to be told before it will produce anything.
     *
     * <p>Which is what sudo is. Without this, the only way to run a streaming command as root was to wrap it
     * in sudo and then close its input, and sudo answered what it always answers: a password is required. So
     * downloading a file only root could read failed, every time, with root mode on.
     *
     * @param input written to the command's input, then the input is closed; null for nothing
     */
    public CommandEntry execInto(String command, byte[] input, OutputStream sink, LongConsumer onReceived,
                                 BooleanSupplier cancelled, Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(onReceived, "onReceived");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        Session opened;
        try {
            opened = openSession(true);
        } catch (IOException e) {
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        }
        ScheduledFuture<?> watch = null;
        try (Session session = opened) {
            Session.Command running = session.exec(command);
            // A command may say nothing for minutes, a large file being packed or a slow server: closing the channel
            // as soon as the user cancels ends the read at once instead of at the next chunk.
            AtomicBoolean closed = new AtomicBoolean();
            watch = CANCEL_WATCH.scheduleWithFixedDelay(() -> {
                if (cancelled.getAsBoolean() && closed.compareAndSet(false, true)) {
                    try {
                        running.close();
                    } catch (IOException alreadyClosed) {
                        // Ending is all that was wanted.
                    }
                }
            }, 200, 200, TimeUnit.MILLISECONDS);
            Future<String> error = STREAM_READERS.submit(() -> readText(running.getErrorStream()));
            try (OutputStream stdin = running.getOutputStream()) {
                if (input != null && input.length > 0) {
                    stdin.write(input);
                    stdin.flush();
                }
            } catch (IOException commandStoppedReading) {
                // The command exited before reading its input; its exit status says why.
            }

            InputStream stdout = running.getInputStream();
            byte[] buffer = new byte[64 * 1024];
            long received = 0;
            int read;
            while ((read = stdout.read(buffer)) >= 0) {
                if (cancelled.getAsBoolean()) {
                    running.close();
                    return notRun(executedAt, command, "Cancelled");
                }
                try {
                    sink.write(buffer, 0, read);
                } catch (IOException localFailure) {
                    running.close();
                    return notRun(executedAt, command, "Local: " + describe(localFailure, timeout));
                }
                received += read;
                onReceived.accept(received);
            }
            if (cancelled.getAsBoolean()) {
                return notRun(executedAt, command, "Cancelled");
            }
            sink.flush();

            if (!finished(running, timeout)) {
                return notRun(executedAt, command, describe(new TimeoutException(), timeout));
            }
            Integer exitStatus = running.getExitStatus();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus, "",
                    error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return notRun(executedAt, command, cancelled.getAsBoolean() ? "Cancelled" : describe(e, timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        } finally {
            if (watch != null) {
                watch.cancel(false);
            }
            release();
        }
    }

    /** Commands at once on one connection, at most; sshd allows ten sessions by default, shells included. */
    private static final int MAX_AT_ONCE = 6;
    /** How long a command waits for the server to take it, refusals and queue included. */
    private static final long OPEN_PATIENCE_MS = 45_000;

    /**
     * Opens a session for one command, waiting in the queue for a place, and trying again when the server
     * refuses because it has as many open as it allows. A shell or a followed log holds its session for long:
     * it does not take a place, but its open is tried again the same way.
     *
     * @param counted true for a command that holds a place until {@link #release} is called
     */
    private Session openSession(boolean counted) throws IOException, InterruptedException {
        long end = System.currentTimeMillis() + OPEN_PATIENCE_MS;
        int attempt = 0;
        while (true) {
            if (counted && !gate.enter(Math.max(1, end - System.currentTimeMillis()))) {
                throw new ConnectionException("Server busy: no free session after " + OPEN_PATIENCE_MS / 1000 + " s");
            }
            try {
                Session session = client.startSession();
                if (counted) {
                    gate.opened();
                }
                return session;
            } catch (net.schmizz.sshj.connection.channel.OpenFailException refused) {
                if (counted) {
                    gate.leave();
                }
                boolean full = refused.getReason() == net.schmizz.sshj.connection.channel.OpenFailException.Reason
                        .ADMINISTRATIVELY_PROHIBITED || refused.getReason() == net.schmizz.sshj.connection.channel
                        .OpenFailException.Reason.RESOURCE_SHORTAGE;
                if (!full) {
                    throw refused;
                }
                if (counted) {
                    gate.refused();
                }
                attempt++;
                long pause = Math.min(2_000, 150L * attempt);
                if (System.currentTimeMillis() + pause > end) {
                    throw new ConnectionException("No free session (sshd MaxSessions)", refused);
                }
                Thread.sleep(pause);
            } catch (IllegalStateException gone) {
                // What sshj throws once the link has dropped (a keepalive unanswered, the server gone). Turned into
                // the IOException every caller already handles: exec then answers NOT_RUN, as it promises, and the
                // monitor sees the connection is lost and says so once, instead of failing every ten seconds.
                if (counted) {
                    gate.leave();
                }
                throw new ConnectionException("The connection to the server is closed", gone);
            } catch (IOException | RuntimeException other) {
                if (counted) {
                    gate.leave();
                }
                throw other;
            }
        }
    }

    /** Gives back the place a counted session held. */
    private void release() {
        gate.leave();
    }

    /**
     * Waits for a command to end.
     *
     * @return false when it is still running after {@code timeout}
     */
    private static boolean finished(Session.Command running, Duration timeout) throws ConnectionException {
        try {
            running.join(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (ConnectionException e) {
            // sshj reports an expired wait as a connection problem; the connection itself is fine.
            if (running.isOpen() && running.getExitStatus() == null) {
                return false;
            }
            throw e;
        }
    }

    /**
     * Copies the input to the command in chunks.
     *
     * @return true when cancelled before the end
     */
    private static boolean pump(InputStream input, OutputStream stdin, LongConsumer onSent, BooleanSupplier cancelled)
            throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long sent = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            if (cancelled.getAsBoolean()) {
                return true;
            }
            stdin.write(buffer, 0, read);
            sent += read;
            onSent.accept(sent);
        }
        stdin.flush();
        return false;
    }

    @Override
    public void close() {
        synchronized (this) {
            if (keySecret != null) {
                java.util.Arrays.fill(keySecret, (byte) 0);
                keySecret = null;
            }
        }
        for (Tunnel tunnel : tunnels) {
            closeTunnel(tunnel);
        }
        disconnectQuietly(client);
        if (hop != null) {
            disconnectQuietly(hop);
        }
    }

    private static CommandEntry notRun(Instant executedAt, String command, String reason) {
        return new CommandEntry(executedAt, command, false, CommandEntry.NOT_RUN, "", reason,
                Duration.between(executedAt, Instant.now()));
    }

    private static String readText(InputStream stream) throws IOException {
        return readLimited(stream, MAX_KEPT_BYTES);
    }

    /**
     * Reads a stream to its end, handing over each line as it completes and returning the whole text.
     *
     * <p>Lines are cut out of the bytes before anything is decoded, so a character split across two reads is
     * never turned into two broken ones. A carriage return ends a line as well as a newline, because that is how
     * a package manager redraws its progress in place, and those redraws are exactly what is worth showing.
     */
    private static String readLines(InputStream stream, Consumer<String> onLine) throws IOException {
        StringBuilder kept = new StringBuilder();
        java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream(256);
        byte[] buffer = new byte[8 * 1024];
        int read;
        while ((read = stream.read(buffer)) >= 0) {
            for (int i = 0; i < read; i++) {
                byte b = buffer[i];
                if (b == '\n' || b == '\r') {
                    emit(kept, line, onLine);
                } else {
                    line.write(b);
                }
            }
        }
        emit(kept, line, onLine);
        return kept.toString();
    }

    /** How long the far end has to stay silent before an unfinished line is taken for a question. */
    private static final long QUIET_MS = 200;

    /**
     * Reads a stream the way a terminal does, where the last line may never end.
     *
     * <p>{@link #readLines} hands over a line when a newline arrives, which is right for a command that talks
     * and stops. It is wrong for one that asks. "[sudo] password for xana: " carries no newline: the cursor
     * stays on that line waiting for somebody to type. So the question sat in the buffer, unshown, and the only
     * thing that ever flushed it was the terminal echoing what the person had already typed blind. The question
     * appeared after the answer.
     *
     * <p>Here a line is also handed over when the stream goes quiet with something unfinished in it. Silence is
     * the only signal there is that the far end has said its piece and is waiting. The wait is there so a long
     * line arriving in pieces is not cut at every packet boundary.
     */
    private static String readInteractive(InputStream stream, Consumer<Line> onLine) throws IOException {
        StringBuilder kept = new StringBuilder();
        java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream(256);
        byte[] buffer = new byte[8 * 1024];
        while (true) {
            if (line.size() > 0 && stream.available() == 0) {
                try {
                    Thread.sleep(QUIET_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                if (stream.available() == 0) {
                    // Still nothing. Whatever is in there is all there is going to be until somebody answers.
                    emitTerminal(kept, line, onLine, true);
                }
                continue;
            }
            int read = stream.read(buffer);
            if (read < 0) {
                break;
            }
            for (int i = 0; i < read; i++) {
                byte b = buffer[i];
                if (b == '\n' || b == '\r') {
                    emitTerminal(kept, line, onLine, false);
                } else {
                    line.write(b);
                }
            }
        }
        emitTerminal(kept, line, onLine, false);
        return kept.toString();
    }

    private static void emitTerminal(StringBuilder kept, java.io.ByteArrayOutputStream line,
                                     Consumer<Line> onLine, boolean waiting) {
        if (line.size() == 0) {
            return;
        }
        String text = line.toString(StandardCharsets.UTF_8);
        line.reset();
        if (kept.length() < MAX_KEPT_BYTES) {
            kept.append(text).append('\n');
        }
        onLine.accept(new Line(text, waiting));
    }

    private static void emit(StringBuilder kept, java.io.ByteArrayOutputStream line, Consumer<String> onLine) {
        if (line.size() == 0) {
            return;
        }
        String text = line.toString(StandardCharsets.UTF_8);
        line.reset();
        if (kept.length() < MAX_KEPT_BYTES) {
            kept.append(text).append('\n');
        }
        onLine.accept(text);
    }

    /**
     * Reads a stream to its end but keeps only its first {@code limit} bytes, so a command printing without end
     * cannot fill Kubo's memory. What was left out is said at the end of the text.
     */
    static String readLimited(InputStream stream, int limit) throws IOException {
        byte[] kept = new byte[Math.min(limit, 64 * 1024)];
        int size = 0;
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = stream.read(buffer)) >= 0) {
            total += read;
            int room = limit - size;
            if (room > 0) {
                int take = Math.min(room, read);
                if (size + take > kept.length) {
                    kept = java.util.Arrays.copyOf(kept, Math.min(limit, Math.max(size + take, kept.length * 2)));
                }
                System.arraycopy(buffer, 0, kept, size, take);
                size += take;
            }
        }
        String text = new String(kept, 0, size, StandardCharsets.UTF_8);
        if (total > size) {
            text += "\n[Kubo kept the first " + size / (1024 * 1024) + " MiB of " + total + " bytes]";
        }
        return text;
    }

    private static String describe(Exception e, Duration timeout) {
        Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
        if (cause instanceof TimeoutException) {
            return "No complete answer within " + timeout.toSeconds() + " s";
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    /** Reads a key held in memory, without turning it into a String or writing it anywhere. */
    private static KeyProvider loadText(DefaultConfig config, SshCredentials.KeyText keyText)
            throws SshConnectionException {
        try {
            net.schmizz.sshj.userauth.keyprovider.KeyFormat format =
                    net.schmizz.sshj.userauth.keyprovider.KeyProviderUtil.detectKeyFileFormat(
                            new java.io.CharArrayReader(keyText.key()), false);
            net.schmizz.sshj.userauth.keyprovider.FileKeyProvider provider =
                    net.schmizz.sshj.common.Factory.Named.Util.create(config.getFileKeyProviderFactories(),
                            format.toString());
            if (provider == null) {
                throw new SshConnectionException(Reason.KEY_UNREADABLE, "Unsupported key format: " + format);
            }
            char[] passphrase = keyText.passphrase().clone();
            provider.init(new java.io.CharArrayReader(keyText.key().clone()), null,
                    passphrase.length == 0 ? null : secretFinder(passphrase));
            provider.getPrivate();
            return provider;
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, "Cannot read the link's key: " + e.getMessage(), e);
        }
    }

    private static KeyProvider loadKey(SSHClient client, SshCredentials.KeyFile keyFile) throws SshConnectionException {
        if (!Files.isRegularFile(keyFile.file())) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, "Key file not found: " + keyFile.file());
        }
        if (com.kubo.keys.KeptKeys.holds(keyFile.file())) {
            return loadKept(keyFile);
        }
        String location = keyFile.file().toString();
        try {
            // The format (PuTTY .ppk, OpenSSH, PEM) is detected from the file content.
            KeyProvider key = keyFile.passphrase().length == 0
                    ? client.loadKeys(location)
                    : client.loadKeys(location, secretFinder(keyFile.passphrase()));
            key.getPrivate();
            return key;
        } catch (IOException e) {
            if (keyFile.passphrase().length == 0) {
                // Nothing was given for a key that is locked: not a wrong passphrase, a missing one.
                throw new SshConnectionException(Reason.KEY_UNREADABLE,
                        "Passphrase needed (" + e.getMessage() + ")", e);
            }
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Cannot read the private key (wrong passphrase or unsupported format): " + e.getMessage(), e);
        }
    }

    /**
     * A key Kubo keeps sealed: opened in memory, read by the SSH library from there, and the opened copy wiped as
     * soon as it has been read. It is never written in clear.
     */
    private static KeyProvider loadKept(SshCredentials.KeyFile keyFile) throws SshConnectionException {
        char[] text;
        try {
            text = com.kubo.keys.KeptKeys.standard().open(keyFile.file());
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Kubo's sealed key does not open on this computer: " + e.getMessage(), e);
        }
        try {
            boolean putty = new String(text, 0, Math.min(text.length, 20)).startsWith("PuTTY-User-Key-File");
            net.schmizz.sshj.userauth.keyprovider.FileKeyProvider key = putty
                    ? new net.schmizz.sshj.userauth.keyprovider.PuTTYKeyFile()
                    : new com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile();
            if (keyFile.passphrase().length == 0) {
                key.init(new java.io.CharArrayReader(text));
            } else {
                key.init(new java.io.CharArrayReader(text), secretFinder(keyFile.passphrase()));
            }
            // Read now, while the text is in hand: the provider keeps what it read.
            key.getPrivate();
            key.getPublic();
            return key;
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Cannot read Kubo's sealed key: " + e.getMessage(), e);
        } finally {
            java.util.Arrays.fill(text, '\0');
        }
    }

    private static TrustOnFirstUse createVerifier(HostKeyPrompt prompt, Path knownHosts) throws SshConnectionException {
        try {
            return new TrustOnFirstUse(prompt, knownHosts);
        } catch (IOException e) {
            throw new SshConnectionException(Reason.HOST_KEY_REJECTED,
                    "Cannot read the trusted servers file " + knownHosts + ": " + e.getMessage(), e);
        }
    }

    private static void connect(SSHClient client, SshTarget target, TrustOnFirstUse verifier)
            throws SshConnectionException {
        try {
            client.connect(target.host(), target.port());
        } catch (TransportException e) {
            if (verifier.keyChanged()) {
                throw new SshConnectionException(Reason.HOST_KEY_CHANGED,
                        "The server's host key changed since the last connection.", e, verifier.changedHost());
            }
            if (e.getDisconnectReason() == DisconnectReason.HOST_KEY_NOT_VERIFIABLE) {
                throw new SshConnectionException(Reason.HOST_KEY_REJECTED, "The server's host key was not trusted.", e);
            }
            throw new SshConnectionException(Reason.UNREACHABLE, "Connection interrupted: " + e.getMessage(), e);
        } catch (UnknownHostException e) {
            throw new SshConnectionException(Reason.UNREACHABLE, "Unknown host: " + target.host(), e);
        } catch (IOException e) {
            throw new SshConnectionException(Reason.UNREACHABLE,
                    "No answer from " + target.host() + ":" + target.port() + " (" + e.getMessage() + ")", e);
        }
    }

    private static void authenticate(SSHClient client, SshTarget target, SshCredentials credentials, KeyProvider key)
            throws SshConnectionException {
        try {
            if (credentials instanceof SshCredentials.Password password) {
                // Servers take a password through "password" or "keyboard-interactive"; try both.
                PasswordFinder finder = secretFinder(password.password());
                client.auth(target.username(),
                        new AuthPassword(finder),
                        new AuthKeyboardInteractive(new PasswordResponseProvider(finder)));
            } else {
                client.authPublickey(target.username(), key);
            }
        } catch (UserAuthException e) {
            throw new SshConnectionException(Reason.AUTH_FAILED,
                    "Methods accepted by the server: "
                            + String.join(", ", client.getUserAuth().getAllowedMethods()), e);
        } catch (TransportException e) {
            throw new SshConnectionException(Reason.UNREACHABLE,
                    "Connection lost during authentication: " + e.getMessage(), e);
        }
    }

    private static PasswordFinder secretFinder(char[] secret) {
        return new PasswordFinder() {
            @Override
            public char[] reqPassword(Resource<?> resource) {
                return secret.clone();
            }

            @Override
            public boolean shouldRetry(Resource<?> resource) {
                return false;
            }
        };
    }

    private static void disconnectQuietly(SSHClient client) {
        try {
            client.disconnect();
        } catch (IOException ignored) {
            // The connection is already gone; nothing left to release.
        }
    }

    /**
     * SHA-256 fingerprint in the format printed by OpenSSH and PuTTY.
     */
    static String fingerprint(PublicKey key) {
        byte[] encoded = new Buffer.PlainBuffer().putPublicKey(key).getCompactData();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(encoded);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    /**
     * Known servers pass silently, new servers go through the prompt and are remembered,
     * servers whose key changed are refused.
     */
    /** One change at a time to the trusted keys, so two servers trusted at once both stay. */
    private static final Object KNOWN_HOSTS_CHANGES = new Object();

    /**
     * Forgets the key kept for a server whose key changed, so the next connection shows the new one to be checked
     * and trusted like a server never seen. Only for a server that was reinstalled: otherwise the changed key is
     * somebody between this computer and it.
     *
     * @param host as {@link SshConnectionException#host()} names it
     * @return how many keys were forgotten
     */
    public static int forgetHostKey(String host) throws IOException {
        return forgetHostKey(KNOWN_HOSTS, host);
    }

    static int forgetHostKey(Path knownHosts, String host) throws IOException {
        Objects.requireNonNull(host, "host");
        if (host.isBlank()) {
            return 0;
        }
        com.kubo.vault.LocalSeal seal = com.kubo.vault.LocalSeal.forFile(knownHosts);
        synchronized (KNOWN_HOSTS_CHANGES) {
            OpenSSHKnownHosts known = new OpenSSHKnownHosts(new java.io.StringReader(knownHostsText(seal, knownHosts)));
            StringBuilder kept = new StringBuilder();
            int forgotten = 0;
            for (OpenSSHKnownHosts.KnownHostEntry entry : known.entries()) {
                if (entry.appliesTo(host)) {
                    forgotten++;
                } else {
                    kept.append(entry.getLine()).append('\n');
                }
            }
            if (forgotten > 0) {
                seal.write(knownHosts, kept.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return forgotten;
        }
    }

    /** The trusted keys as text, opened if they are sealed; empty when there are none yet. */
    private static String knownHostsText(com.kubo.vault.LocalSeal seal, Path knownHosts) throws IOException {
        byte[] bytes = seal.read(knownHosts);
        return bytes == null ? "" : new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Accepts only a host key recorded beforehand, whatever name the server is reached by: the keys a link wrote down
     * when it was made.
     */
    private static final class Pinned implements net.schmizz.sshj.transport.verification.HostKeyVerifier {

        private final java.util.Set<String> keys = new java.util.HashSet<>();
        private final java.util.List<String> algorithms = new java.util.ArrayList<>();
        private volatile boolean refused;

        Pinned(java.util.List<String> lines) {
            for (String line : lines) {
                String[] parts = line.strip().split("\\s+");
                // "type base64", or a known_hosts line "host type base64".
                int at = parts.length >= 3 && !parts[0].startsWith("ssh-") && !parts[0].startsWith("ecdsa-") ? 1 : 0;
                if (parts.length >= at + 2) {
                    keys.add(parts[at] + " " + parts[at + 1]);
                    if (!algorithms.contains(parts[at])) {
                        algorithms.add(parts[at]);
                    }
                }
            }
        }

        boolean refused() {
            return refused;
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            String type = KeyType.fromKey(key).toString();
            String blob = Base64.getEncoder().encodeToString(new Buffer.PlainBuffer().putPublicKey(key)
                    .getCompactData());
            boolean known = keys.contains(type + " " + blob);
            if (!known) {
                refused = true;
            }
            return known;
        }

        @Override
        public java.util.List<String> findExistingAlgorithms(String hostname, int port) {
            return java.util.List.copyOf(algorithms);
        }
    }

    private static final class TrustOnFirstUse extends OpenSSHKnownHosts {

        private final HostKeyPrompt prompt;
        private final Path knownHosts;
        private final com.kubo.vault.LocalSeal seal;
        private volatile boolean keyChanged;
        private volatile String changedHost = "";
        private volatile String notSaved;

        TrustOnFirstUse(HostKeyPrompt prompt, Path knownHosts) throws IOException {
            this(prompt, knownHosts, com.kubo.vault.LocalSeal.forFile(knownHosts));
        }

        private TrustOnFirstUse(HostKeyPrompt prompt, Path knownHosts, com.kubo.vault.LocalSeal seal)
                throws IOException {
            // Read from the opened text: sealed on disk, the file itself is nothing sshj could read.
            super(new java.io.StringReader(knownHostsText(seal, knownHosts)));
            this.prompt = prompt;
            this.knownHosts = knownHosts;
            this.seal = seal;
        }

        boolean keyChanged() {
            return keyChanged;
        }

        String changedHost() {
            return changedHost;
        }

        @Override
        protected boolean hostKeyUnverifiableAction(String hostname, PublicKey key) {
            KeyType type = KeyType.fromKey(key);
            if (!prompt.trust(new HostKey(hostname, type.toString(), fingerprint(key)))) {
                return false;
            }
            try {
                HostEntry entry = new HostEntry(null, hostname, type, key);
                synchronized (KNOWN_HOSTS_CHANGES) {
                    // What is there now, not what this verifier read: another server may have been trusted since.
                    String current = knownHostsText(seal, knownHosts);
                    String separator = current.isEmpty() || current.endsWith("\n") ? "" : "\n";
                    seal.write(knownHosts, (current + separator + entry.getLine() + "\n")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                // Trusted for this session only; the connection reports it so the user knows why they are asked again.
                notSaved = "Trusted for this session only (" + e.getMessage() + ")";
            }
            return true;
        }

        String notSaved() {
            return notSaved;
        }

        @Override
        protected boolean hostKeyChangedAction(String hostname, PublicKey key) {
            keyChanged = true;
            changedHost = hostname;
            return false;
        }
    }
}
