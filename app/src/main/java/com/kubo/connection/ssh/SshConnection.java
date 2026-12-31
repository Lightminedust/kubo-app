package com.kubo.connection.ssh;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.i18n.Words;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.connection.ConnectionException;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;

import java.io.ByteArrayInputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.nio.CharBuffer;
import java.nio.ByteBuffer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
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
import java.util.function.Supplier;

/**
 * An authenticated SSH session to one server, for as long as somebody wants it.
 *
 * <p>The line under it is asked every few seconds whether the server is still there, so that a silence is known to be
 * one. When it breaks, a connection that is {@link #keepOpen kept open} opens another by itself, and what uses it goes
 * on with the same object: what was waiting is sent on the new line, a reading that was cut is asked again, and a change
 * that was cut is never sent twice.
 */
public final class SshConnection implements ServerConnection {

    private static final System.Logger LOG = System.getLogger(SshConnection.class.getName());

    /**
     * Servers trusted by Kubo, in OpenSSH known_hosts format.
     */
    public static final Path KNOWN_HOSTS = Path.of(System.getProperty("user.home"), ".kubo", "known_hosts");

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(15);
    // Output left to read once the command has exited.
    private static final long STREAM_TIMEOUT_MS = 5_000;
    // Output kept per stream; the largest needed are folder listings, well below this.
    static final int MAX_KEPT_BYTES = 8 * 1024 * 1024;
    /** How long a command waits before the server takes it: the queue, refusals, a line being opened again. */
    private static final Duration PATIENCE = Duration.ofSeconds(45);
    /**
     * How long a line that broke is waited for, from the moment it did: most are back within a second or two. Asked
     * later, the answer is that it is cut, at once, as every window says by then.
     */
    private static final Duration LINE_PATIENCE = Duration.ofSeconds(12);
    /** How long an account's shell is given to say which it is. */
    private static final Duration SHELL_PATIENCE = Duration.ofSeconds(10);
    /** How long what a command left behind is waited for once it has ended itself. */
    private static final long LEFT_BEHIND_MS = 2_000;

    private static final Duration ASK_EVERY = Duration.ofSeconds(5);
    /** Nothing heard for that long, though asked: the line is said to be quiet. */
    private static final Duration QUIET_AFTER = Duration.ofSeconds(6);
    /**
     * And for that long, it is given up. A line that is really broken ends well before, by the system itself: this is
     * for a server too busy to say a word, which a new line would only burden more.
     */
    private static final Duration GIVE_UP_AFTER = Duration.ofSeconds(75);
    /** Once this computer has slept, the line it left is most often gone. */
    private static final Duration AFTER_SLEEP = Duration.ofSeconds(5);
    private static final long SLEPT_MS = 15_000;
    /** The wait before each new try, in seconds, then the last one again. */
    private static final int[] PAUSES = {1, 2, 3, 5, 8, 10};
    private static final int TRIES = 100;
    /** A server that starts refuses everybody for a moment; one that refuses more often means it. */
    private static final int REFUSALS = 3;

    /** What must not keep anybody waiting: reading a stream, letting a session go, opening a line again. */
    static final ExecutorService POOL = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh");
        thread.setDaemon(true);
        return thread;
    });
    /** Looks at every line, and at streamed commands for a cancel while they are silent. Never waits for anything. */
    private static final ScheduledExecutorService WATCH = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh-watch");
        thread.setDaemon(true);
        return thread;
    });
    /** Says what changed, in order. */
    private static final ExecutorService NEWS = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh-news");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * The identity a server presents during the handshake.
     *
     * @param host the server as the known hosts name it: {@code host}, or {@code [host]:port} off port 22
     * @param key  the key itself, in base64; empty when only its fingerprint is known
     */
    public record HostKey(String host, String algorithm, String fingerprint, String key) {

        public HostKey(String host, String algorithm, String fingerprint) {
            this(host, algorithm, fingerprint, "");
        }
    }

    /**
     * A server that shows another key than the ones it is known by.
     *
     * @param known  the keys it is known by, and where they are written
     * @param others other servers this computer knows by the key it shows
     * @param inSsh  true when ssh's own file of this account knows it by an old one that can be replaced there
     */
    public record Change(HostKey shown, List<KnownHosts.Kept> known, List<KnownHosts.Kept> others, boolean inSsh) {
    }

    /** What is decided of a key that changed. */
    public enum Answer {
        REFUSE,
        /** It is the server's from now on, for Kubo. */
        ACCEPT,
        /** And for ssh, in its own file. */
        ACCEPT_EVERYWHERE
    }

    @FunctionalInterface
    public interface HostKeyPrompt {

        /**
         * Asks whether to trust a server seen for the first time. Called from a background thread;
         * it may block until the user decides.
         */
        boolean trust(HostKey hostKey);

        /**
         * Asks what to do with a server that shows another key than the ones it is known by: it was reinstalled, or somebody
         * else answers in its place. Called the same way; refused unless somebody can be asked.
         */
        default Answer changed(Change change) {
            return Answer.REFUSE;
        }
    }

    private final SshTarget target;
    private final Dialer dialer;
    private final String hostKeyWarning;
    /** The fingerprint of the key this session signed in with, or null when it signed in with a password. */
    private final String keyFingerprint;
    /** The key of an agent it signed in with, or null. */
    private final com.kubo.keys.KeyAgent.Held agentKey;
    /** The ports of the server opened on this computer, closed with the connection. */
    private final List<Tunnel> tunnels = new CopyOnWriteArrayList<>();
    private final List<Consumer<LineState>> watchers = new CopyOnWriteArrayList<>();
    private final ScheduledFuture<?> watch;
    /** Stops following the line of the server in between. */
    private final Runnable offRoad;
    /** What the private key that signed in adds to the vault's key ({@link KeySecret}); null after a password. */
    private byte[] keySecret;

    /** The account's own shell, null as long as it has not said which it is. */
    private volatile LoginShell shell;
    private final java.util.concurrent.locks.ReentrantLock asking = new java.util.concurrent.locks.ReentrantLock();

    /** Held while the line or its state changes, for a moment; whoever waits for a line waits on it. */
    private final Object turn = new Object();
    private volatile LiveLine line;
    private volatile LineState state;
    /** When the line in place was opened. */
    private volatile Instant opened = Instant.now();
    private volatile boolean kept;
    private volatile boolean closed;
    private boolean hurry;
    /** When the line broke, or was asked for again after it was given up, in {@link System#nanoTime()}. */
    private long cutAt;
    private long ticked = System.currentTimeMillis();
    private long woke;

    private SshConnection(Dialer dialer, SshTarget target, LiveLine first, String hostKeyWarning) {
        this.dialer = dialer;
        this.target = target;
        this.hostKeyWarning = hostKeyWarning;
        KeyProvider key = dialer.key();
        com.kubo.keys.KeyAgent.Held held = dialer.agentKey();
        this.agentKey = held;
        this.keyFingerprint = key != null ? fingerprintOf(key) : held == null ? null : held.fingerprint();
        this.keySecret = key == null ? null : secretOf(key);
        take(first);
        this.watch = WATCH.scheduleWithFixedDelay(this::look, 1, 1, TimeUnit.SECONDS);
        SshConnection road = dialer.via();
        // Once the server in between is there again, so may this one be: its next try does not wait.
        this.offRoad = road == null ? () -> { } : road.onState(now -> {
            if (now.up()) {
                hurry();
            }
        });
        // Known by the time the first command is sent.
        POOL.execute(() -> {
            try {
                forSh("");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static String fingerprintOf(KeyProvider key) {
        try {
            return fingerprint(key.getPublic());
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    private static byte[] secretOf(KeyProvider key) {
        try {
            return KeySecret.of(key.getPrivate());
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    // The line

    /** From now on, a line that breaks is opened again by itself, until the connection is closed. */
    @Override
    public void keepOpen() {
        kept = true;
    }

    /** Where the line stands now. */
    @Override
    public LineState state() {
        LineState now = state;
        return now.stage() == LineState.Stage.UP || now.stage() == LineState.Stage.QUIET ? new LineState(now.stage(),
                now.cause(), now.said(), now.since(), now.attempt(), now.next(), line.trip()) : now;
    }

    /** Whether the line broke at least once since then, were it already open again. */
    @Override
    public boolean brokeSince(Instant moment) {
        LineState.Stage now = state.stage();
        return now == LineState.Stage.CUT || now == LineState.Stage.LOST || opened.isAfter(moment);
    }

    /**
     * Tells each time the line changes, off the UI thread.
     *
     * @return what ends it
     */
    @Override
    public Runnable onState(Consumer<LineState> watcher) {
        watchers.add(watcher);
        return () -> watchers.remove(watcher);
    }

    /**
     * Opens the line again without waiting any longer: the next try at once, a new line in the place of one that says
     * nothing, or of one that was given up.
     */
    @Override
    public void reconnect() {
        LiveLine silent = null;
        synchronized (turn) {
            if (closed) {
                return;
            }
            kept = true;
            LineState now = state;
            switch (now.stage()) {
                case CUT -> hurry();
                case QUIET -> silent = line;
                case LOST -> {
                    cutAt = System.nanoTime();
                    state = new LineState(LineState.Stage.CUT, now.cause(), "", now.since(), 1, null, null);
                    POOL.execute(this::reopen);
                }
                case UP -> {
                }
            }
        }
        if (silent != null) {
            LiveLine left = silent;
            POOL.execute(() -> left.cut("nothing was heard"));
        }
        tell();
    }

    /** The next try at once, when one is waited for. */
    private void hurry() {
        synchronized (turn) {
            hurry = true;
            turn.notifyAll();
        }
    }

    private void tell() {
        NEWS.execute(() -> {
            LineState now = state();
            watchers.forEach(watcher -> {
                try {
                    watcher.accept(now);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "A watcher of the line failed", e);
                }
            });
        });
    }

    /** Puts a line in place. */
    private void take(LiveLine fresh) {
        line = fresh;
        opened = Instant.now();
        state = LineState.up(null);
        fresh.onBreak(() -> broken(fresh));
        POOL.execute(() -> fresh.ask(GIVE_UP_AFTER));
    }

    private void broken(LiveLine which) {
        synchronized (turn) {
            LineState now = state;
            if (which != line || closed || now.stage() == LineState.Stage.CUT || now.stage() == LineState.Stage.LOST) {
                return;
            }
            String[] drop = which.drop();
            // What said nothing for a while before it broke was silent: the system only noticed later.
            LinkLoss.Cause cause = now.stage() == LineState.Stage.QUIET ? LinkLoss.Cause.SILENT
                    : drop == null ? LinkLoss.Cause.UNKNOWN : LinkLoss.classify(drop[0], drop[1]);
            Instant since = Instant.now().minus(which.silence());
            cutAt = System.nanoTime();
            state = new LineState(kept ? LineState.Stage.CUT : LineState.Stage.LOST, cause, drop == null ? "" : drop[1], since,
                    kept ? 1 : 0, null, null);
            if (kept) {
                POOL.execute(this::reopen);
            }
            turn.notifyAll();
        }
        tell();
    }

    /** Every second: whether something is heard, and when it was last asked. */
    private void look() {
        try {
            long clock = System.currentTimeMillis();
            boolean slept = clock - ticked > SLEPT_MS;
            ticked = clock;
            LiveLine now = line;
            LineState was = state;
            if (closed || was.stage() == LineState.Stage.LOST) {
                return;
            }
            if (was.stage() == LineState.Stage.CUT) {
                if (slept) {
                    reconnect();
                }
                return;
            }
            if (!now.holds()) {
                broken(now);
                return;
            }
            if (slept || !now.asking() && now.sinceAsked().compareTo(ASK_EVERY) >= 0) {
                POOL.execute(() -> now.ask(GIVE_UP_AFTER));
            }
            if (slept) {
                woke = System.nanoTime();
                return;
            }
            Duration silent = now.unanswered();
            boolean justWoke = woke != 0 && now.silence().toNanos() > System.nanoTime() - woke;
            if (!now.answers() && !justWoke) {
                // A server that never answers this question is not silent: it does not know it.
                return;
            }
            if (silent.compareTo(justWoke ? AFTER_SLEEP : GIVE_UP_AFTER) > 0) {
                POOL.execute(() -> now.cut("nothing was heard for " + silent.toSeconds() + " s"));
            } else if (silent.compareTo(QUIET_AFTER) >= 0) {
                become(now, LineState.Stage.QUIET);
                POOL.execute(() -> {
                    if (now.stranded()) {
                        now.cut("this computer is on another network");
                    }
                });
            } else {
                become(now, LineState.Stage.UP);
            }
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Looking at the line failed", e);
        }
    }

    private void become(LiveLine which, LineState.Stage stage) {
        synchronized (turn) {
            LineState now = state;
            if (which != line || closed || now.stage() == stage || now.stage() != LineState.Stage.UP
                    && now.stage() != LineState.Stage.QUIET) {
                return;
            }
            state = stage == LineState.Stage.UP ? LineState.up(null) : new LineState(stage, null, "",
                    Instant.now().minus(which.silence()), 0, null, null);
        }
        tell();
    }

    /**
     * Whether one can come in now, the way this session did: a line of its own is opened for it, has the server run something, and is
     * closed. The lines that are there say nothing of that: a firewall that lets nobody in any more lets them go on.
     */
    @Override
    public boolean opensAgain() {
        LiveLine fresh = null;
        try {
            fresh = dialer.again();
            try (Session session = fresh.client.startSession()) {
                Session.Command asked = session.exec("true");
                asked.join(10, TimeUnit.SECONDS);
                return true;
            }
        } catch (SshConnectionException | IOException e) {
            LOG.log(System.Logger.Level.INFO, "No new line opens", e);
            return false;
        } finally {
            if (fresh != null) {
                fresh.close();
            }
        }
    }

    /** Tries until a line is there again, more and more slowly. */
    private void reopen() {
        int refused = 0;
        for (int attempt = 1; ; attempt++) {
            synchronized (turn) {
                if (closed || state.stage() != LineState.Stage.CUT) {
                    return;
                }
                hurry = false;
                state = new LineState(LineState.Stage.CUT, state.cause(), state.said(), state.since(), attempt, null, null);
            }
            tell();
            String said;
            boolean hopeless = false;
            try {
                LiveLine fresh = dialer.again();
                synchronized (turn) {
                    if (!closed) {
                        take(fresh);
                        turn.notifyAll();
                        fresh = null;
                    }
                }
                if (fresh != null) {
                    fresh.close();
                    return;
                }
                tell();
                return;
            } catch (SshConnectionException e) {
                said = switch (e.reason()) {
                    case AUTH_FAILED -> Words.t("sign-in refused");
                    case HOST_KEY_CHANGED, HOST_KEY_REJECTED -> Words.t("its host key changed");
                    case HOST_KEY_REVOKED -> Words.t("its host key was revoked");
                    case KEY_UNREADABLE, AGENT_WITHOUT_KEY, AGENT_REFUSED -> e.getMessage();
                    case UNREACHABLE -> switch (e.met()) {
                        case NO_NAME -> Words.t("{0} is not found from here", target.host());
                        case REFUSAL -> Words.t("connection refused");
                        case BREAK -> Words.t("connection closed before the sign in");
                        case SILENCE -> Words.t("no answer");
                    };
                };
                refused += e.reason() == Reason.AUTH_FAILED ? 1 : 0;
                // Somebody told their agent no: they are not asked again and again.
                hopeless = refused >= REFUSALS || e.reason() == Reason.AGENT_REFUSED || e.reason() == Reason.HOST_KEY_CHANGED
                        || e.reason() == Reason.HOST_KEY_REJECTED
                        || e.reason() == Reason.HOST_KEY_REVOKED;
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Opening the line again failed", e);
                said = String.valueOf(e.getMessage());
            }
            boolean over = hopeless || attempt >= TRIES;
            long pause = refused > 0 ? 10_000 : PAUSES[Math.min(attempt, PAUSES.length) - 1] * 1_000L;
            synchronized (turn) {
                if (closed) {
                    return;
                }
                state = new LineState(over ? LineState.Stage.LOST : LineState.Stage.CUT, state.cause(), said, state.since(), attempt,
                        over ? null : Instant.now().plusMillis(pause), null);
                turn.notifyAll();
            }
            tell();
            if (over) {
                return;
            }
            long end = System.nanoTime() + pause * 1_000_000L;
            synchronized (turn) {
                // Counted once for each turn: what is left goes down between two looks, and to wait for 0 is to wait for ever.
                for (long left = pause; !hurry && !closed && left > 0; left = (end - System.nanoTime()) / 1_000_000L) {
                    try {
                        turn.wait(left);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    /** The line, null while there is none. */
    LiveLine line() {
        LiveLine now = line;
        return !closed && now.holds() ? now : null;
    }

    /** What is opened on a line: a session, a way to a port. */
    interface Opening<T> {
        T on(LiveLine line) throws IOException, InterruptedException;
    }

    /**
     * Opens something on the line there is, or on the next one when it breaks before that: nothing has gone through yet,
     * so nothing can be done twice.
     *
     * @param end until when a line is waited for, in {@link System#nanoTime()}
     */
    <T> T opened(long end, Opening<T> opening) throws IOException, InterruptedException {
        for (int time = 1; ; time++) {
            LiveLine on = ready(end);
            try {
                return opening.on(on);
            } catch (IOException e) {
                if (!on.broken(e) || !kept || time == 3) {
                    throw e;
                }
            }
        }
    }

    private LiveLine ready(long end) throws IOException, InterruptedException {
        while (true) {
            LiveLine now = line;
            if (!closed && now.holds()) {
                return now;
            }
            // Nobody had noticed yet.
            broken(now);
            synchronized (turn) {
                if (closed || state.stage() == LineState.Stage.LOST) {
                    throw new ConnectionException(Words.t("the connection to the server is closed"));
                }
                if (line == now) {
                    long clock = System.nanoTime();
                    long left = Math.min(end - clock, cutAt + LINE_PATIENCE.toNanos() - clock) / 1_000_000L;
                    if (left <= 0) {
                        throw new ConnectionException(Words.t("the line to the server is cut, it is being opened again"));
                    }
                    turn.wait(Math.min(left, 1_000));
                }
            }
        }
    }

    /**
     * Where the connection broke, from what sshj reported as it went down, or from {@code fallback} when it reported
     * nothing.
     *
     * @param fallback the error a command met, used when the transport itself said nothing
     */
    @Override
    public LinkLoss.Cause dropCause(String fallback) {
        LineState now = state;
        if (now.cause() != null && now.cause() != LinkLoss.Cause.UNKNOWN) {
            return now.cause();
        }
        String[] seen = line.drop();
        return seen == null ? LinkLoss.classify(null, fallback) : LinkLoss.classify(seen[0], seen[1]);
    }

    /** What the transport said as it went down, or why it could not be opened again; or empty. */
    @Override
    public String dropMessage() {
        String[] seen = line.drop();
        return !state.said().isEmpty() ? state.said() : seen == null ? "" : seen[1];
    }

    /**
     * The SHA256 fingerprint of the key this session signed in with, as {@code ssh-keygen -l} writes it, or
     * empty when it signed in with a password. Screens use it to refuse taking away the way in being used.
     */
    @Override
    public Optional<String> keyFingerprint() {
        return Optional.ofNullable(keyFingerprint);
    }

    /** The key of an agent of this computer that signed in; empty after a key file or a password. */
    @Override
    public Optional<com.kubo.keys.KeyAgent.Held> agentKey() {
        return Optional.ofNullable(agentKey);
    }

    /**
     * What the private key this session signed in with adds to the key of the server's vault: a copy, for the
     * caller to wipe once used. Empty after a password, or once the connection is closed.
     */
    @Override
    public synchronized Optional<byte[]> keySecret() {
        return keySecret == null ? Optional.empty() : Optional.of(keySecret.clone());
    }

    /**
     * Opens a port of the server on this computer, through this connection, on 127.0.0.1 only. It stays the same when the
     * line breaks and is opened again.
     *
     * @param remoteHost where the server sends the traffic, as the server sees it
     * @param wanted     the port wanted here; when it is taken, the system picks a free one
     * @throws IOException when no port could be opened here, or the connection is gone
     */
    @Override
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
        Forwarder forwarder = new Forwarder(this, socket, remoteHost, remotePort);
        Tunnel tunnel = new Tunnel(socket.getLocalPort(), remoteHost, remotePort, new Tunnel.Handle(forwarder));
        tunnels.add(tunnel);
        forwarder.start();
        return tunnel;
    }

    /**
     * A port as the server reaches it, without opening one here.
     *
     * @throws IOException when nobody answers there, when the server does not let ports through, or when the line is gone
     */
    @Override
    public Pipe reach(String host, int port, Duration within) throws IOException {
        try {
            return Pipes.port(this, host, port, within);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    /**
     * A command that stays open, talked to on its two streams. It is of no journal: whoever opens it says so there.
     *
     * @param first what it is given before anything else, null for nothing
     */
    @Override
    public Pipe pipe(String command, byte[] first, Duration within) throws IOException {
        try {
            return Pipes.command(this, forSh(command), first, within);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    /** Closes one tunnel. Nothing happens when it is already closed. */
    @Override
    public void closeTunnel(Tunnel tunnel) {
        if (tunnel == null) {
            return;
        }
        tunnels.remove(tunnel);
        tunnel.handle().close();
    }

    /** The tunnels open now, oldest first. */
    @Override
    public java.util.List<Tunnel> tunnels() {
        return java.util.List.copyOf(tunnels);
    }

    /**
     * Why the server's key, trusted during this connection, was not remembered; empty when it was or was known.
     */
    @Override
    public Optional<String> hostKeyWarning() {
        return Optional.ofNullable(hostKeyWarning);
    }

    /**
     * Connects and authenticates. The secrets inside {@code credentials} are wiped before this returns.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt)
            throws SshConnectionException {
        return open(target, credentials, prompt, step -> { });
    }

    /**
     * Connects and authenticates, saying which step it is on. This is the one the screen uses.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     java.util.function.Consumer<Step> onStep) throws SshConnectionException {
        return open(target, credentials, prompt, onStep, Route.STRAIGHT);
    }

    /**
     * Where an attempt has got to. Opening a connection is three separate waits, and on a slow server or a
     * wrong address they are very different lengths: a screen that says only "please wait" for all three
     * leaves the user with nothing to do but press the button again.
     */
    public enum Step {

        READING_THE_KEY("READING THE KEY"),
        REACHING_THE_SERVER("REACHING THE SERVER"),
        AUTHENTICATING("AUTHENTICATING"),
        /** The server knows the key: the agent signs, and may ask somebody first. */
        AGENT_SIGNING("THE AGENT SIGNS");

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
        return open(target, credentials, prompt, knownHosts, onStep, Route.STRAIGHT);
    }

    /**
     * Opens a connection through other servers first, the way {@code ssh -J a,b target} does: each is reached from the
     * one before it and signed in to with its own key or password, or with those of the target when it has none of its
     * own. Each server's host key is checked on its own, against its own name.
     */
    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     java.util.function.Consumer<Step> onStep, Route route)
            throws SshConnectionException {
        return open(target, credentials, prompt, KnownHosts.standard(), onStep, route);
    }

    public static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt,
                                     Path knownHosts, java.util.function.Consumer<Step> onStep, Route route)
            throws SshConnectionException {
        return open(target, credentials, prompt, KnownHosts.only(Objects.requireNonNull(knownHosts, "knownHosts")), onStep, route);
    }

    static SshConnection open(SshTarget target, SshCredentials credentials, HostKeyPrompt prompt, KnownHosts knownHosts,
                              java.util.function.Consumer<Step> onStep, Route route) throws SshConnectionException {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(knownHosts, "knownHosts");
        Objects.requireNonNull(onStep, "onStep");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(credentials, "credentials");
        Objects.requireNonNull(prompt, "prompt");

        Dialer dialer = new Dialer(target, route, null);
        try {
            // Read the key first: a wrong passphrase is reported without touching the network.
            if (credentials instanceof SshCredentials.KeyFile || credentials instanceof SshCredentials.Agent) {
                onStep.accept(Step.READING_THE_KEY);
            }
            dialer.with(credentials);
            HostKeys.Questions questions = new HostKeys.Questions(prompt, knownHosts);
            LiveLine first = first(dialer, questions, route.hops().size(), onStep);
            return new SshConnection(dialer, target, first, questions.notSaved());
        } catch (SshConnectionException | RuntimeException e) {
            dialer.wipe();
            throw e;
        } finally {
            credentials.wipe();
            route.wipe();
        }
    }

    /** The first line; and another one each time somebody accepted a key after the server had stopped waiting for them. */
    private static LiveLine first(Dialer dialer, HostKeys.Questions questions, int between, java.util.function.Consumer<Step> onStep)
            throws SshConnectionException {
        while (true) {
            HostKeys.Judge judge = questions.judge();
            List<HostKeys.Judge> judges = new ArrayList<>();
            for (int i = 0; i < between; i++) {
                judges.add(questions.judge());
            }
            try {
                return dialer.first(judge, judges, onStep);
            } catch (SshConnectionException lost) {
                if (!questions.answered(lost)) {
                    throw lost;
                }
            }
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
    public static SshConnection openThrough(ServerConnection via, SshTarget target, SshCredentials credentials,
                                            HostKeyPrompt prompt, java.util.List<String> pinned)
            throws SshConnectionException {
        Objects.requireNonNull(via, "via");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(credentials, "credentials");
        Objects.requireNonNull(prompt, "prompt");
        // From this computer there is nothing to go through.
        Dialer dialer = new Dialer(target, Route.STRAIGHT, via instanceof SshConnection over ? over : null);
        try {
            dialer.with(credentials);
            if (pinned != null && !pinned.isEmpty()) {
                return new SshConnection(dialer, target, dialer.first(new HostKeys.Pinned(pinned), List.of(), step -> { }), null);
            }
            HostKeys.Questions questions = new HostKeys.Questions(prompt, KnownHosts.standard());
            LiveLine first = first(dialer, questions, 0, step -> { });
            return new SshConnection(dialer, target, first, questions.notSaved());
        } catch (SshConnectionException | RuntimeException e) {
            dialer.wipe();
            throw e;
        } finally {
            credentials.wipe();
        }
    }

    /** The connection this one goes through, when it was opened through one. */
    @Override
    public Optional<ServerConnection> via() {
        return Optional.ofNullable(dialer.via());
    }

    @Override
    public SshTarget target() {
        return target;
    }

    /** True while there is a line: not while it is being opened again. */
    @Override
    public boolean isConnected() {
        return line() != null;
    }

    /**
     * How long the server takes to answer, there and back, through whatever it is reached by.
     *
     * @return null when nothing came back in time
     */
    @Override
    public Duration roundTrip(Duration patience) {
        LiveLine now = line();
        return now == null ? null : now.ask(patience);
    }

    // Commands

    /**
     * Runs a command on the server and waits for it to finish. Never throws: a command that cannot run
     * comes back with {@link CommandEntry#NOT_RUN} and the reason in {@code error}.
     *
     * <p>For what changes something: it is sent once, whatever becomes of the line, and never stopped half way. Past its
     * limit it goes on by itself on the server. What only reads goes through {@link #read}, or is sent from
     * {@link OnlyReading}.
     */
    @Override
    public CommandEntry exec(String command) {
        return exec(command, null, COMMAND_TIMEOUT);
    }

    /**
     * Runs a command with bytes on its standard input and its own time limit, e.g. to save a file or copy
     * a large folder. The input is not part of the command, so it never appears in the history.
     *
     * @param input sent then closed; null to send nothing
     */
    @Override
    public CommandEntry exec(String command, byte[] input, Duration timeout) {
        return perform(command, input == null ? null : () -> new ByteArrayInputStream(input), sent -> {
        }, () -> false, timeout, OnlyReading.here(), false);
    }

    /** Runs a command that changes nothing. See {@link #read(String, byte[], Duration)}. */
    @Override
    public CommandEntry read(String command) {
        return read(command, null, COMMAND_TIMEOUT);
    }

    /**
     * Runs a command that changes nothing, whose answer is all that matters. Past its limit it is stopped on the server
     * too, where it would go on for nobody, next to the one asked after it; and it is asked again when the line broke
     * under it.
     */
    @Override
    public CommandEntry read(String command, byte[] input, Duration timeout) {
        return perform(command, input == null ? null : () -> new ByteArrayInputStream(input), sent -> {
        }, () -> false, timeout, true, false);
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
    @Override
    public CommandEntry exec(String command, InputStream input, LongConsumer onSent, BooleanSupplier cancelled,
                             Duration timeout) {
        return perform(command, input == null ? null : () -> input, onSent, cancelled, timeout, false, false);
    }

    /** Runs a command somebody typed, in the shell they chose for their account. */
    @Override
    public CommandEntry execTyped(String command, Duration timeout) {
        return perform(command, null, sent -> {
        }, () -> false, timeout, OnlyReading.here(), true);
    }

    /**
     * What is sent for a command written for sh, when the account's own shell reads another language. It is asked which it
     * is once for as long as the connection lasts; when it does not say, the command goes as it is and it is asked again.
     */
    private String forSh(String command) throws InterruptedException {
        if (shell == null) {
            asking.lockInterruptibly();
            try {
                if (shell == null) {
                    shell = askShell();
                }
            } finally {
                asking.unlock();
            }
        }
        LoginShell known = shell;
        return known == null ? command : known.hand(command);
    }

    private LoginShell askShell() throws InterruptedException {
        HeldSession held = null;
        try {
            long end = System.nanoTime() + SHELL_PATIENCE.toNanos();
            held = opened(end, line -> HeldSession.open(line, true, true, end));
            Session.Command asked = held.channel.exec(LoginShell.QUESTION);
            Future<String> said = POOL.submit(() -> readText(asked.getInputStream()));
            Future<String> refused = POOL.submit(() -> readText(asked.getErrorStream()));
            if (!finished(held, SHELL_PATIENCE)) {
                release(held, true);
                return null;
            }
            held.done();
            return LoginShell.of(said.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    refused.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        } catch (IOException | ExecutionException | TimeoutException e) {
            release(held, true);
            return null;
        } catch (InterruptedException e) {
            release(held, true);
            throw e;
        }
    }

    private CommandEntry perform(String command, Supplier<InputStream> input, LongConsumer onSent, BooleanSupplier cancelled,
                                 Duration timeout, boolean reading, boolean typed) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onSent, "onSent");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();
        long end = System.nanoTime() + PATIENCE.toNanos();
        for (int time = 1; ; time++) {
            HeldSession held = null;
            try {
                String written = OnlyReading.within(command, timeout);
                String sent = typed ? written : forSh(written);
                held = opened(end, line -> HeldSession.open(line, true, reading, end));
                Session.Command running = held.channel.exec(sent);

                // Both streams are drained at the same time: a command filling one of them
                // would otherwise block while we wait on the other.
                Future<String> output = POOL.submit(() -> readText(running.getInputStream()));
                Future<String> error = POOL.submit(() -> readText(running.getErrorStream()));

                boolean stopped = false;
                // Closing the input tells the command nothing more is coming, so one reading it does not wait forever.
                try (OutputStream stdin = running.getOutputStream()) {
                    if (input != null) {
                        stopped = pump(input.get(), stdin, onSent, cancelled);
                    }
                } catch (IOException commandStoppedReading) {
                    // The command exited before reading everything, e.g. a refused upload: its exit status says why.
                }

                if (!finished(held, timeout)) {
                    return overtime(held, executedAt, command, timeout, reading);
                }
                Integer exitStatus = running.getExitStatus();
                held.done();
                String out = output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                String err = error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (stopped) {
                    return notRun(executedAt, command, "Cancelled");
                }
                if (exitStatus == null && !held.line.holds()) {
                    throw new ConnectionException(dropMessage());
                }
                return new CommandEntry(executedAt, command, false,
                        exitStatus == null ? CommandEntry.NOT_RUN : exitStatus, out, err,
                        Duration.between(executedAt, Instant.now()));
            } catch (IOException | ExecutionException | TimeoutException e) {
                boolean cut = held != null && held.line.broken(e);
                release(held, reading);
                // Asked again on the next line. A change is not: it may have been done.
                if (cut && reading && time < 3 && kept) {
                    continue;
                }
                return notRun(executedAt, command, cut && !reading
                        ? Words.t("the line was cut while it ran: it may have been done") : describe(e, timeout));
            } catch (InterruptedException e) {
                release(held, reading);
                Thread.currentThread().interrupt();
                return notRun(executedAt, command, "Interrupted");
            }
        }
    }

    /** What nobody waits for any more: a reading is stopped, a change goes on. */
    private static void release(HeldSession held, boolean reading) {
        if (held == null) {
            return;
        }
        if (reading) {
            held.stop();
        } else {
            held.goOn();
        }
    }

    private static CommandEntry overtime(HeldSession held, Instant executedAt, String command, Duration timeout,
                                         boolean reading) {
        release(held, reading);
        return notRun(executedAt, command, reading ? late(timeout)
                : Words.t("no answer after {0} s: it goes on by itself on the server", timeout.toSeconds()));
    }

    /** What a terminal sends when somebody presses Control-C. */
    private static final int INTERRUPT = 3;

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
    @Override
    public CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started,
                                        Duration timeout) {
        return execInteractive(command, onLine, started, timeout, false);
    }

    /**
     * The same, for what may have been typed.
     *
     * @param typed true for a command left to the shell of whoever typed it
     */
    @Override
    public CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started,
                                        Duration timeout, boolean typed) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onLine, "onLine");
        Objects.requireNonNull(started, "started");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        HeldSession held = null;
        try {
            long end = System.nanoTime() + PATIENCE.toNanos();
            String written = OnlyReading.within(command, timeout);
            String sent = typed ? written : forSh(written);
            held = opened(end, line -> HeldSession.open(line, false, false, end));
            HeldSession session = held;
            // Before exec, and for this command alone.
            session.channel.allocateDefaultPTY();
            Session.Command running = session.channel.exec(sent);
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
                    session.stop();
                }
            };

            // A terminal merges the two streams, so there is only one to read.
            // Reading starts before the handle is handed over, not after. The other way round, nothing was
            // being read while the caller decided what to do with the handle, so the first thing the command
            // said, which is usually the question it is waiting on, sat unread until that returned.
            Future<String> output = POOL.submit(() -> readInteractive(running.getInputStream(), onLine));
            started.accept(handle);
            boolean ended = finished(session, timeout);
            alive.set(false);
            try {
                stdin.close();
            } catch (IOException alreadyGone) {
                // The command closed it first.
            }
            if (!ended) {
                session.stop();
                return notRun(executedAt, command, late(timeout));
            }
            Integer exitStatus = running.getExitStatus();
            session.done();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus,
                    output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS), "",
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            release(held, true);
            return notRun(executedAt, command, describe(e, timeout));
        } catch (InterruptedException e) {
            release(held, true);
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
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
    @Override
    public CommandEntry execWatching(String command, byte[] input, Consumer<String> onLine, Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(onLine, "onLine");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        HeldSession held = null;
        try {
            long end = System.nanoTime() + PATIENCE.toNanos();
            String sent = forSh(OnlyReading.within(command, timeout));
            held = opened(end, line -> HeldSession.open(line, false, false, end));
            Session.Command running = held.channel.exec(sent);

            // Both streams are drained at the same time, as everywhere else here: a command filling one of them
            // would block while we waited on the other.
            // Both streams are handed over line by line, not just the first. A package manager says the most
            // interesting things on standard error: that it is waiting for another apt to release the lock,
            // that a repository would not answer, that a key has expired. Watching only standard output showed
            // a card that sat there for minutes with nothing on it while apt was explaining itself the whole
            // time. They are still kept apart in the entry; only the watching is shared.
            Future<String> output = POOL.submit(() -> readLines(running.getInputStream(), onLine));
            Future<String> error = POOL.submit(() -> readLines(running.getErrorStream(), onLine));

            try (OutputStream stdin = running.getOutputStream()) {
                if (input != null) {
                    stdin.write(input);
                    stdin.flush();
                }
            } catch (IOException commandStoppedReading) {
                // The command exited before reading its input; its exit status says why.
            }

            if (!finished(held, timeout)) {
                return overtime(held, executedAt, command, timeout, false);
            }
            Integer exitStatus = running.getExitStatus();
            held.done();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus,
                    output.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            boolean cut = held != null && held.line.broken(e);
            release(held, false);
            return notRun(executedAt, command, cut
                    ? Words.t("the line was cut while it ran: it may have been done") : describe(e, timeout));
        } catch (InterruptedException e) {
            release(held, false);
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
    @Override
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
    @Override
    public CommandEntry execInto(String command, byte[] input, OutputStream sink, LongConsumer onReceived,
                                 BooleanSupplier cancelled, Duration timeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(onReceived, "onReceived");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(timeout, "timeout");
        Instant executedAt = Instant.now();

        ScheduledFuture<?> cancelling = null;
        HeldSession held = null;
        try {
            long end = System.nanoTime() + PATIENCE.toNanos();
            String sent = forSh(OnlyReading.within(command, timeout));
            held = opened(end, line -> HeldSession.open(line, true, false, end));
            HeldSession session = held;
            Session.Command running = session.channel.exec(sent);
            // A command may say nothing for minutes, a large file being packed or a slow server: stopping it as soon as
            // the user cancels ends the read at once instead of at the next chunk.
            cancelling = WATCH.scheduleWithFixedDelay(() -> {
                if (cancelled.getAsBoolean()) {
                    session.stop();
                }
            }, 200, 200, TimeUnit.MILLISECONDS);
            Future<String> error = POOL.submit(() -> readText(running.getErrorStream()));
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
                    session.stop();
                    return notRun(executedAt, command, "Cancelled");
                }
                try {
                    sink.write(buffer, 0, read);
                } catch (IOException localFailure) {
                    session.stop();
                    return notRun(executedAt, command, "Local: " + describe(localFailure, timeout));
                }
                received += read;
                onReceived.accept(received);
            }
            if (cancelled.getAsBoolean()) {
                session.stop();
                return notRun(executedAt, command, "Cancelled");
            }
            sink.flush();

            if (!finished(session, timeout)) {
                session.stop();
                return notRun(executedAt, command, late(timeout));
            }
            Integer exitStatus = running.getExitStatus();
            session.done();
            return new CommandEntry(executedAt, command, false,
                    exitStatus == null ? CommandEntry.NOT_RUN : exitStatus, "",
                    error.get(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    Duration.between(executedAt, Instant.now()));
        } catch (IOException | ExecutionException | TimeoutException e) {
            release(held, true);
            return notRun(executedAt, command, cancelled.getAsBoolean() ? "Cancelled" : describe(e, timeout));
        } catch (InterruptedException e) {
            release(held, true);
            Thread.currentThread().interrupt();
            return notRun(executedAt, command, "Interrupted");
        } finally {
            if (cancelling != null) {
                cancelling.cancel(false);
            }
        }
    }

    /**
     * Waits for a command to end. The time the line says nothing does not count: the command may well have ended.
     *
     * @return false when it is still running after {@code timeout}
     */
    private boolean finished(HeldSession held, Duration timeout) throws IOException, InterruptedException {
        long left = timeout.toNanos();
        long ended = 0;
        while (true) {
            long begun = System.nanoTime();
            try {
                held.channel.join(Math.max(1, Math.min(left / 1_000_000L, 500)), TimeUnit.MILLISECONDS);
                return true;
            } catch (ConnectionException e) {
                // sshj reports an expired wait as a connection problem; the connection itself is fine.
                if (e.getCause() instanceof InterruptedException) {
                    throw new InterruptedException();
                }
                if (!held.line.holds()) {
                    throw e;
                }
                if (!held.channel.isOpen()) {
                    return true;
                }
            }
            long now = System.nanoTime();
            if (held.channel.getExitStatus() != null) {
                // It has ended itself; something it started keeps its output open.
                ended = ended == 0 ? now : ended;
                if (now - ended > LEFT_BEHIND_MS * 1_000_000L) {
                    return true;
                }
            }
            if (state.stage() == LineState.Stage.UP) {
                left -= now - begun;
            }
            if (left <= 0) {
                return false;
            }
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

    /** Leaves the server, and forgets what signed in. */
    @Override
    public void close() {
        LiveLine last;
        synchronized (turn) {
            closed = true;
            last = line;
            state = new LineState(LineState.Stage.LOST, null, "", Instant.now(), 0, null, null);
            turn.notifyAll();
        }
        watch.cancel(false);
        offRoad.run();
        dialer.wipe();
        synchronized (this) {
            if (keySecret != null) {
                java.util.Arrays.fill(keySecret, (byte) 0);
                keySecret = null;
            }
        }
        for (Tunnel tunnel : tunnels) {
            closeTunnel(tunnel);
        }
        // Told properly when it listens; a server that says nothing keeps nobody waiting.
        Future<?> leaving = POOL.submit(last::close);
        try {
            leaving.get(2, TimeUnit.SECONDS);
        } catch (TimeoutException | ExecutionException silent) {
            POOL.execute(() -> last.cut("closed"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
            return late(timeout);
        }
        // Whoever waited was stopped: the library tells it as a trouble of the connection.
        if (cause.getCause() instanceof InterruptedException) {
            return "Interrupted";
        }
        String message = cause.getMessage();
        // The words of the SSH library for an answer it stopped waiting for.
        return message == null || message.isBlank() ? cause.getClass().getSimpleName()
                : message.contains("Timeout expired") ? Words.t("the server did not answer") : message;
    }

    private static String late(Duration timeout) {
        return Words.t("no complete answer within {0} s", timeout.toSeconds());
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
}
