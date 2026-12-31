package com.kubo.here;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.LineState;
import com.kubo.connection.ssh.LinkLoss;
import com.kubo.connection.ssh.Pipe;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.connection.ssh.Tunnel;
import com.kubo.here.sh.Conduit;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;
import com.kubo.i18n.Words;
import com.kubo.keys.KeyAgent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * The computer Kubo runs on, as one more server: nothing is between the two, so nothing breaks. The screens send it what
 * they send a server, and are answered the same way.
 */
public final class HereConnection implements ServerConnection {

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(15);
    private static final int MAX_KEPT_BYTES = 8 * 1024 * 1024;
    /** How long something that was said without ending its line is waited for, before it is taken for a question. */
    private static final long QUIET_MS = 200;

    private final Here here;
    private final SshTarget target = new SshTarget(Here.account(), Here.name(), SshTarget.DEFAULT_PORT);
    private final Instant opened = Instant.now();
    private final List<Tunnel> tunnels = new CopyOnWriteArrayList<>();
    /** What only reads, or somebody watches: it ends with the connection. */
    private final Set<Run> watched = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    private HereConnection(Here here) {
        this.here = here;
    }

    /** What Kubo calls this computer: the name its owner gave it. */
    public static String name() {
        return Here.name();
    }

    public static HereConnection open() {
        return new HereConnection(new Here(Locals.ofThisSystem()));
    }

    @Override
    public SshTarget target() {
        return target;
    }

    @Override
    public boolean here() {
        return true;
    }

    @Override
    public String keeper() {
        return switch (com.kubo.platform.Host.kind()) {
            case WINDOWS -> "Windows";
            case MAC -> "launchd";
            case LINUX, OTHER -> "systemd";
        };
    }

    // The line there is none of

    @Override
    public void keepOpen() {
        // It cannot break.
    }

    @Override
    public LineState state() {
        return new LineState(closed ? LineState.Stage.LOST : LineState.Stage.UP, null, "", opened, 0, null, Duration.ZERO);
    }

    @Override
    public boolean brokeSince(Instant moment) {
        return false;
    }

    @Override
    public Runnable onState(Consumer<LineState> watcher) {
        return () -> { };
    }

    @Override
    public void reconnect() {
        // It cannot break.
    }

    @Override
    public boolean opensAgain() {
        return false;
    }

    @Override
    public LinkLoss.Cause dropCause(String fallback) {
        return LinkLoss.classify(null, fallback);
    }

    @Override
    public String dropMessage() {
        return "";
    }

    @Override
    public boolean isConnected() {
        return !closed;
    }

    @Override
    public Duration roundTrip(Duration patience) {
        return closed ? null : Duration.ZERO;
    }

    @Override
    public void close() {
        closed = true;
        watched.forEach(Run::stop);
        tunnels.forEach(this::closeTunnel);
        Twin.leave();
        here.close();
    }

    // Nobody signed in

    @Override
    public Optional<String> keyFingerprint() {
        return Optional.empty();
    }

    @Override
    public Optional<KeyAgent.Held> agentKey() {
        return Optional.empty();
    }

    @Override
    public Optional<byte[]> keySecret() {
        return Optional.empty();
    }

    @Override
    public Optional<String> hostKeyWarning() {
        return Optional.empty();
    }

    @Override
    public Optional<ServerConnection> via() {
        return Optional.empty();
    }

    // Ports and pipes

    /** Its ports are of this computer already. */
    @Override
    public Tunnel openTunnel(String remoteHost, int remotePort, int wanted) throws IOException {
        if (closed) {
            throw new IOException("closed");
        }
        Tunnel tunnel = Tunnel.here(remoteHost, remotePort);
        tunnels.add(tunnel);
        return tunnel;
    }

    @Override
    public void closeTunnel(Tunnel tunnel) {
        if (tunnel != null) {
            tunnels.remove(tunnel);
            tunnel.close();
        }
    }

    @Override
    public List<Tunnel> tunnels() {
        return List.copyOf(tunnels);
    }

    @Override
    public Pipe reach(String host, int port, Duration within) throws IOException {
        Socket socket = new Socket();
        try {
            socket.setTcpNoDelay(true);
            socket.connect(new InetSocketAddress(host, port), (int) Math.min(Integer.MAX_VALUE, within.toMillis()));
        } catch (IOException refused) {
            socket.close();
            throw refused;
        }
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
                } catch (IOException already) {
                    // It has ended.
                }
            }
        };
    }

    @Override
    public Pipe pipe(String command, byte[] first, Duration within) throws IOException {
        if (closed) {
            throw new IOException("closed");
        }
        Conduit given = new Conduit();
        Conduit said = new Conduit();
        Run run = new Run();
        watched.add(run);
        Future<Integer> work = begin(command, false, given.in(), said.out(), OutputStream.nullOutputStream(), run, () -> {
            said.out().close();
            watched.remove(run);
        });
        if (first != null && first.length > 0) {
            given.out().write(first);
        }
        return new Pipe() {
            @Override
            public InputStream in() {
                return said.in();
            }

            @Override
            public OutputStream out() {
                return given.out();
            }

            @Override
            public boolean open() {
                return !work.isDone();
            }

            @Override
            public void close() {
                run.stop();
                try {
                    given.out().close();
                    said.in().close();
                } catch (IOException never) {
                    // Nothing is held behind them.
                }
            }
        };
    }

    // Commands

    /** Something done once a command is over. */
    private interface After {
        void done() throws IOException;
    }

    private Future<Integer> begin(String command, boolean typed, InputStream in, OutputStream out, OutputStream err, Run run, After after) {
        InputStream given = in == null ? InputStream.nullInputStream() : in;
        return run.beside(() -> {
            try {
                return here.run(command, typed, in, new Io(given, out, err), run);
            } finally {
                after.done();
            }
        });
    }

    @Override
    public CommandEntry exec(String command) {
        return exec(command, null, COMMAND_TIMEOUT);
    }

    @Override
    public CommandEntry exec(String command, byte[] input, Duration timeout) {
        return perform(command, input == null ? null : new ByteArrayInputStream(input), timeout, OnlyReading.here(), false);
    }

    @Override
    public CommandEntry read(String command) {
        return read(command, null, COMMAND_TIMEOUT);
    }

    @Override
    public CommandEntry read(String command, byte[] input, Duration timeout) {
        return perform(command, input == null ? null : new ByteArrayInputStream(input), timeout, true, false);
    }

    @Override
    public CommandEntry execTyped(String command, Duration timeout) {
        return perform(command, null, timeout, OnlyReading.here(), true);
    }

    @Override
    public CommandEntry exec(String command, InputStream input, LongConsumer onSent, BooleanSupplier cancelled, Duration timeout) {
        if (input == null) {
            return perform(command, null, timeout, false, false);
        }
        AtomicBoolean stopped = new AtomicBoolean();
        AtomicBoolean ended = new AtomicBoolean();
        InputStream counted = new Counted(input, onSent, cancelled, stopped, ended);
        Instant at = Instant.now();
        Kept out = new Kept();
        Kept err = new Kept();
        Run run = new Run();
        Future<Integer> work = begin(OnlyReading.within(command, timeout), false, counted, out, err, run, () -> { });
        try {
            // Its time counts once all of it is sent.
            while (!ended.get() && !work.isDone()) {
                try {
                    work.get(200, TimeUnit.MILLISECONDS);
                } catch (TimeoutException sending) {
                    // It is still being sent.
                }
            }
            int status = work.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return stopped.get() ? notRun(at, command, "Cancelled") : entry(at, command, status, out.text(), err.text());
        } catch (TimeoutException late) {
            return notRun(at, command, goesOn(timeout));
        } catch (InterruptedException e) {
            run.stop();
            Thread.currentThread().interrupt();
            return notRun(at, command, "Interrupted");
        } catch (ExecutionException broken) {
            return notRun(at, command, why(broken));
        }
    }

    private CommandEntry perform(String command, InputStream input, Duration timeout, boolean reading, boolean typed) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(timeout, "timeout");
        Instant at = Instant.now();
        if (closed) {
            return notRun(at, command, Words.t("not connected"));
        }
        Kept out = new Kept();
        Kept err = new Kept();
        Run run = new Run();
        if (reading) {
            watched.add(run);
        }
        Future<Integer> work = begin(OnlyReading.within(command, timeout), typed, input, out, err, run, () -> watched.remove(run));
        try {
            int status = work.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return entry(at, command, status, out.text(), err.text());
        } catch (TimeoutException late) {
            if (reading) {
                run.stop();
                return notRun(at, command, Words.t("no complete answer within {0} s", timeout.toSeconds()));
            }
            return notRun(at, command, goesOn(timeout));
        } catch (InterruptedException e) {
            if (reading) {
                run.stop();
            }
            Thread.currentThread().interrupt();
            return notRun(at, command, "Interrupted");
        } catch (ExecutionException broken) {
            return notRun(at, command, why(broken));
        }
    }

    @Override
    public CommandEntry execWatching(String command, byte[] input, Consumer<String> onLine, Duration timeout) {
        Objects.requireNonNull(onLine, "onLine");
        Instant at = Instant.now();
        Told out = new Told(onLine);
        Told err = new Told(onLine);
        Run run = new Run();
        Future<Integer> work = begin(OnlyReading.within(command, timeout), false, input == null ? null : new ByteArrayInputStream(input), out, err, run,
                () -> { });
        try {
            int status = work.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            out.end();
            err.end();
            return entry(at, command, status, out.text(), err.text());
        } catch (TimeoutException late) {
            return notRun(at, command, goesOn(timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return notRun(at, command, "Interrupted");
        } catch (ExecutionException broken) {
            return notRun(at, command, why(broken));
        }
    }

    @Override
    public CommandEntry execInto(String command, OutputStream sink, LongConsumer onReceived, BooleanSupplier cancelled, Duration timeout) {
        return execInto(command, null, sink, onReceived, cancelled, timeout);
    }

    @Override
    public CommandEntry execInto(String command, byte[] input, OutputStream sink, LongConsumer onReceived, BooleanSupplier cancelled,
                                 Duration timeout) {
        Objects.requireNonNull(sink, "sink");
        Instant at = Instant.now();
        AtomicReference<IOException> refused = new AtomicReference<>();
        AtomicReference<Long> moved = new AtomicReference<>(System.nanoTime());
        OutputStream counted = new OutputStream() {
            private long total;

            @Override
            public void write(int one) throws IOException {
                write(new byte[]{(byte) one}, 0, 1);
            }

            @Override
            public synchronized void write(byte[] some, int from, int many) throws IOException {
                try {
                    sink.write(some, from, many);
                } catch (IOException full) {
                    refused.compareAndSet(null, full);
                    throw full;
                }
                total += many;
                moved.set(System.nanoTime());
                onReceived.accept(total);
            }
        };
        Kept err = new Kept();
        Run run = new Run();
        watched.add(run);
        Future<Integer> work = begin(OnlyReading.within(command, timeout), false, input == null ? null : new ByteArrayInputStream(input), counted, err, run,
                () -> watched.remove(run));
        try {
            while (true) {
                try {
                    int status = work.get(150, TimeUnit.MILLISECONDS);
                    sink.flush();
                    IOException full = refused.get();
                    return full != null ? notRun(at, command, "Local: " + full.getMessage()) : entry(at, command, status, "", err.text());
                } catch (TimeoutException going) {
                    if (cancelled.getAsBoolean()) {
                        run.stop();
                        return notRun(at, command, "Cancelled");
                    }
                    if (System.nanoTime() - moved.get() > timeout.toNanos()) {
                        run.stop();
                        return notRun(at, command, Words.t("no complete answer within {0} s", timeout.toSeconds()));
                    }
                }
            }
        } catch (InterruptedException e) {
            run.stop();
            Thread.currentThread().interrupt();
            return notRun(at, command, "Interrupted");
        } catch (ExecutionException broken) {
            return notRun(at, command, why(broken));
        } catch (IOException full) {
            return notRun(at, command, "Local: " + full.getMessage());
        }
    }

    @Override
    public CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started, Duration timeout) {
        return execInteractive(command, onLine, started, timeout, false);
    }

    @Override
    public CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started, Duration timeout, boolean typed) {
        Objects.requireNonNull(onLine, "onLine");
        Objects.requireNonNull(started, "started");
        Instant at = Instant.now();
        Conduit given = new Conduit();
        Conduit said = new Conduit();
        Run run = new Run();
        watched.add(run);
        AtomicBoolean interrupted = new AtomicBoolean();
        Future<Integer> work = begin(OnlyReading.within(command, timeout), typed, given.in(), said.out(), said.out(), run, () -> {
            said.out().close();
            watched.remove(run);
        });
        started.accept(new Live() {
            @Override
            public void answer(char[] text) {
                if (text == null || work.isDone()) {
                    return;
                }
                try {
                    ByteBuffer bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(text));
                    byte[] line = new byte[bytes.remaining() + 1];
                    bytes.get(line, 0, line.length - 1);
                    line[line.length - 1] = '\n';
                    given.out().write(line);
                    Arrays.fill(line, (byte) 0);
                } catch (IOException gone) {
                    // It stopped reading; its exit status is what says why.
                } finally {
                    Arrays.fill(text, '\0');
                }
            }

            @Override
            public void interrupt() {
                interrupted.set(true);
                run.stop();
            }

            @Override
            public boolean running() {
                return !work.isDone();
            }

            @Override
            public void stop() {
                interrupt();
            }
        });
        Future<String> heard = run.beside(() -> lines(said.in(), onLine));
        try {
            int status = work.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return entry(at, command, interrupted.get() ? 130 : status, text(heard), "");
        } catch (TimeoutException late) {
            run.stop();
            return notRun(at, command, Words.t("no complete answer within {0} s", timeout.toSeconds()));
        } catch (InterruptedException e) {
            run.stop();
            Thread.currentThread().interrupt();
            return notRun(at, command, "Interrupted");
        } catch (ExecutionException broken) {
            return interrupted.get() ? entry(at, command, 130, "", "") : notRun(at, command, why(broken));
        }
    }

    private static String text(Future<String> heard) throws InterruptedException {
        try {
            return heard.get(5, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException | java.util.concurrent.CancellationException lost) {
            return "";
        }
    }

    /** Hands over each line as it ends, and one that does not end once nothing follows it: somebody is asked something. */
    private static String lines(InputStream from, Consumer<Line> onLine) throws IOException, InterruptedException {
        StringBuilder kept = new StringBuilder();
        ByteArrayOutputStream line = new ByteArrayOutputStream(256);
        byte[] some = new byte[8 * 1024];
        while (true) {
            if (line.size() > 0 && from.available() == 0) {
                Thread.sleep(QUIET_MS);
                if (from.available() == 0) {
                    hand(kept, line, onLine, true);
                }
                continue;
            }
            int read = from.read(some);
            if (read < 0) {
                break;
            }
            for (int i = 0; i < read; i++) {
                if (some[i] == '\n' || some[i] == '\r') {
                    hand(kept, line, onLine, false);
                } else {
                    line.write(some[i]);
                }
            }
        }
        hand(kept, line, onLine, false);
        return kept.toString();
    }

    private static void hand(StringBuilder kept, ByteArrayOutputStream line, Consumer<Line> onLine, boolean waiting) {
        if (line.size() > 0) {
            String text = line.toString(StandardCharsets.UTF_8);
            line.reset();
            if (kept.length() < MAX_KEPT_BYTES) {
                kept.append(text).append('\n');
            }
            onLine.accept(new Line(text, waiting));
        }
    }

    // What comes of them

    private static CommandEntry entry(Instant at, String command, int status, String out, String err) {
        return new CommandEntry(at, command, false, status, out, err, Duration.between(at, Instant.now()));
    }

    private static CommandEntry notRun(Instant at, String command, String why) {
        return entry(at, command, CommandEntry.NOT_RUN, "", why);
    }

    private static String goesOn(Duration timeout) {
        return Words.t("no answer after {0} s: it goes on by itself", timeout.toSeconds());
    }

    private static String why(ExecutionException broken) {
        Throwable cause = broken.getCause();
        return cause == null || cause.getMessage() == null ? String.valueOf(cause) : cause.getMessage();
    }

    /** What a command says, as far as it is worth keeping. */
    private static class Kept extends OutputStream {

        private final ByteArrayOutputStream kept = new ByteArrayOutputStream();
        private long left;

        @Override
        public synchronized void write(int one) {
            write(new byte[]{(byte) one}, 0, 1);
        }

        @Override
        public synchronized void write(byte[] some, int from, int many) {
            int room = Math.min(many, MAX_KEPT_BYTES - kept.size());
            kept.write(some, from, room);
            left += many - room;
        }

        synchronized String text() {
            return kept.toString(StandardCharsets.UTF_8) + (left > 0 ? "\n… " + left + " bytes not kept" : "");
        }
    }

    /** The same, each line told as it ends. */
    private static final class Told extends OutputStream {

        private final Consumer<String> onLine;
        private final StringBuilder kept = new StringBuilder();
        private final ByteArrayOutputStream line = new ByteArrayOutputStream(256);

        Told(Consumer<String> onLine) {
            this.onLine = onLine;
        }

        @Override
        public synchronized void write(int one) {
            if (one == '\n' || one == '\r') {
                end();
            } else {
                line.write(one);
            }
        }

        synchronized void end() {
            if (line.size() > 0) {
                String text = line.toString(StandardCharsets.UTF_8);
                line.reset();
                if (kept.length() < MAX_KEPT_BYTES) {
                    kept.append(text).append('\n');
                }
                onLine.accept(text);
            }
        }

        synchronized String text() {
            return kept.toString();
        }
    }

    /** What is sent, counted as it is read, and cut short when it is given up. */
    private static final class Counted extends FilterInputStream {

        private final LongConsumer onSent;
        private final BooleanSupplier cancelled;
        private final AtomicBoolean stopped;
        private final AtomicBoolean ended;
        private long sent;

        Counted(InputStream in, LongConsumer onSent, BooleanSupplier cancelled, AtomicBoolean stopped, AtomicBoolean ended) {
            super(in);
            this.onSent = onSent;
            this.cancelled = cancelled;
            this.stopped = stopped;
            this.ended = ended;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] into, int from, int most) throws IOException {
            if (cancelled.getAsBoolean()) {
                stopped.set(true);
                ended.set(true);
                return -1;
            }
            int read = super.read(into, from, most);
            if (read < 0) {
                ended.set(true);
            } else {
                sent += read;
                onSent.accept(sent);
            }
            return read;
        }
    }
}
