package com.kubo.here;

import com.kubo.files.ShellQuote;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Conduit;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A second Kubo without a window, which this computer lets do everything once its owner said yes. It does what Kubo sends it,
 * and ends with it. It is the one that calls, on this computer only, and both show that they hold the secret it was started
 * with before anything is said.
 */
public final class Twin {

    /** How it is told from a Kubo somebody opens. */
    public static final String WORD = "--kubo-as-administrator";
    /** What the system says when its owner said no. */
    public static final String REFUSED = "refused";

    /** In the place of the secret when it is given aside, where every account may read how a program was started. */
    public static final String GIVEN = "-";
    public static final String GIVEN_IN = "KUBO_TWIN";

    private static final int OUT = 1;
    private static final int ERR = 2;
    private static final int END = 3;
    private static final int GREETING_MS = 5_000;
    /** A computer that is busy starts a program slowly. */
    private static final int START_MS = 60_000;
    private static final int LINE_S = 20;
    private static final int MOST = 1 << 26;

    private static final List<Runnable> GONE = new CopyOnWriteArrayList<>();
    /** Held while the owner is asked, which may last: whoever only wants to know does not wait for it. */
    private static final Object ASKING = new Object();
    private static volatile Twin now;

    private final ServerSocket door;
    private final byte[] secret = new byte[32];
    private final LinkedBlockingQueue<Socket> lines = new LinkedBlockingQueue<>();
    private Socket held;
    /** What tells the password it was started with, which is kept nowhere here. */
    private byte[] by;
    private volatile boolean over;

    private Twin() throws IOException {
        door = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        new SecureRandom().nextBytes(secret);
    }

    // Asking for it

    /** True while there is one. */
    public static boolean there() {
        Twin twin = now;
        return twin != null && !twin.over;
    }

    /** Has the system ask its owner, and waits for the answer: null once it may do everything, or why it may not. */
    public static String ask() {
        return ask(Locals.ofThisSystem(), null);
    }

    /** The same where the system wants a password. */
    public static String ask(char[] password) {
        return ask(Locals.ofThisSystem(), password);
    }

    static String ask(Local local, char[] password) {
        synchronized (ASKING) {
            if (there()) {
                local.close();
                return null;
            }
            return start(local, password);
        }
    }

    private static String start(Local local, char[] password) {
        try (local) {
            Twin twin = new Twin();
            try {
                local.rise(twin.command(), password);
                twin.door.setSoTimeout(START_MS);
                twin.held = twin.greeted(twin.door.accept());
                Thread porter = new Thread(twin::receive, "kubo-twin-lines");
                porter.setDaemon(true);
                porter.start();
                Thread watch = new Thread(twin::watch, "kubo-twin");
                watch.setDaemon(true);
                watch.start();
                twin.another();
                twin.by = password == null ? null : twin.mark(password);
                now = twin;
                return null;
            } catch (IOException failed) {
                twin.end();
                throw failed;
            }
        } catch (IOException failed) {
            String why = failed.getMessage();
            return why == null || why.isBlank() ? failed.getClass().getSimpleName() : why;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return REFUSED;
        }
    }

    /** What is done each time one is gone. */
    public static void onGone(Runnable told) {
        GONE.add(told);
    }

    /** Gives the rights back: it ends at once. */
    public static void leave() {
        Twin twin;
        synchronized (Twin.class) {
            twin = now;
            now = null;
        }
        if (twin != null) {
            twin.end();
        }
    }

    /** Gives them back when they were had with that password, which is being forgotten. */
    public static void leave(char[] password) {
        Twin twin = now;
        try {
            if (twin != null && twin.by != null && MessageDigest.isEqual(twin.by, twin.mark(password))) {
                leave();
            }
        } catch (IOException unmarked) {
            leave();
        }
    }

    private byte[] mark(char[] password) throws IOException {
        java.nio.ByteBuffer letters = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(password));
        byte[] word = new byte[letters.remaining()];
        letters.get(word);
        try {
            return proof(secret, "word", word, new byte[0]);
        } finally {
            java.util.Arrays.fill(word, (byte) 0);
        }
    }

    /** This Kubo, the way it was started itself. */
    private List<String> command() {
        String self = ProcessHandle.current().info().command().orElse("");
        List<String> all = new ArrayList<>(List.of(self));
        if (self.toLowerCase(java.util.Locale.ROOT).matches(".*[/\\\\]java(w)?(\\.exe)?")) {
            all.addAll(List.of("-Xmx512m", "-XX:+UseSerialGC", "-Dfile.encoding=UTF-8", "-Dos.name=" + System.getProperty("os.name"), "-cp", System.getProperty("java.class.path"), "com.kubo.Launcher"));
        }
        all.addAll(List.of(WORD, Integer.toString(door.getLocalPort()), HexFormat.of().formatHex(secret)));
        return all;
    }

    // Kubo's end

    private void receive() {
        while (!over) {
            try {
                door.setSoTimeout(0);
                Socket one = door.accept();
                try {
                    lines.add(greeted(one));
                } catch (IOException stranger) {
                    one.close();
                }
            } catch (IOException ended) {
                return;
            }
        }
    }

    private void watch() {
        try {
            while (held.getInputStream().read() >= 0) {
                // It has nothing to say here: that it is there is what matters.
            }
        } catch (IOException ended) {
            // Told below.
        }
        boolean mine;
        synchronized (Twin.class) {
            mine = now == this;
            if (mine) {
                now = null;
            }
        }
        end();
        if (mine) {
            GONE.forEach(Runnable::run);
        }
    }

    private void another() throws IOException {
        synchronized (held) {
            held.getOutputStream().write(1);
            held.getOutputStream().flush();
        }
    }

    private void end() {
        over = true;
        close(door);
        close(held);
        lines.forEach(Twin::close);
    }

    private Socket greeted(Socket one) throws IOException {
        return greet(one, secret, false);
    }

    /** Runs a command in it, with the streams of this one. */
    public static int run(List<String> words, Call call) throws IOException, InterruptedException {
        Twin twin = now;
        if (twin == null || twin.over) {
            return call.fail("a password is required");
        }
        twin.another();
        Socket line = twin.lines.poll(LINE_S, TimeUnit.SECONDS);
        if (line == null) {
            return call.fail("no answer");
        }
        Run part = call.run().part();
        Future<?> feeding = null;
        try (line) {
            DataOutputStream to = new DataOutputStream(new BufferedOutputStream(line.getOutputStream()));
            DataInputStream from = new DataInputStream(new BufferedInputStream(line.getInputStream()));
            byte[] script = String.join(" ", words.stream().map(ShellQuote::quote).toList()).getBytes(StandardCharsets.ISO_8859_1);
            to.writeInt(script.length);
            to.write(script);
            to.flush();
            InputStream given = call.in();
            feeding = part.beside(() -> {
                byte[] some = new byte[32 * 1024];
                for (int got = given.read(some); got >= 0; got = given.read(some)) {
                    if (got > 0) {
                        to.writeInt(got);
                        to.write(some, 0, got);
                        to.flush();
                    }
                }
                to.writeInt(0);
                to.flush();
                return null;
            });
            OutputStream out = call.io().out();
            OutputStream err = call.io().err();
            // Whoever stops this command closes the line, and what it runs over there is stopped with it.
            return part.in(() -> {
                Future<?> guard = part.beside(() -> {
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } finally {
                        close(line);
                    }
                    return null;
                });
                try {
                    while (true) {
                        int kind = from.readByte();
                        int size = from.readInt();
                        if (kind == END) {
                            return size;
                        }
                        byte[] said = from.readNBytes(Math.min(size, MOST));
                        (kind == OUT ? out : err).write(said);
                        (kind == OUT ? out : err).flush();
                    }
                } finally {
                    guard.cancel(true);
                }
            });
        } catch (IOException | InterruptedException | Run.Stopped told) {
            throw told;
        } catch (Exception never) {
            throw new IOException(never);
        } finally {
            part.over();
            if (feeding != null) {
                feeding.cancel(true);
            }
        }
    }

    // Its own end

    /** What it does from its start to its end. */
    public static void serve(String[] args) {
        try {
            int port = Integer.parseInt(args[1]);
            byte[] secret = HexFormat.of().parseHex(args[2].equals(GIVEN) ? System.getenv(GIVEN_IN) : args[2]);
            Here here = new Here(Locals.ofThisSystem());
            Socket held = greet(call(port), secret, true);
            InputStream asked = held.getInputStream();
            while (asked.read() >= 0) {
                Socket line = greet(call(port), secret, true);
                Thread one = new Thread(null, () -> work(here, line), "kubo-twin-work", 4L << 20);
                one.setDaemon(true);
                one.start();
            }
        } catch (IOException | RuntimeException gone) {
            // Whoever started it is not there any more.
        }
        Runtime.getRuntime().halt(0);
    }

    private static Socket call(int port) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), GREETING_MS);
        return socket;
    }

    private static void work(Here here, Socket line) {
        Run run = new Run();
        try (line) {
            DataInputStream from = new DataInputStream(new BufferedInputStream(line.getInputStream()));
            DataOutputStream to = new DataOutputStream(new BufferedOutputStream(line.getOutputStream()));
            int size;
            try {
                size = from.readInt();
            } catch (IOException unused) {
                return;
            }
            String script = new String(from.readNBytes(Math.min(size, MOST)), StandardCharsets.UTF_8);
            Conduit given = new Conduit();
            Thread ear = new Thread(() -> {
                try {
                    for (int more = from.readInt(); more > 0; more = from.readInt()) {
                        byte[] some = from.readNBytes(Math.min(more, MOST));
                        try {
                            given.out().write(some);
                        } catch (IOException unread) {
                            // It has stopped reading.
                        }
                    }
                    given.out().close();
                    // Nothing more comes: what ends this is that nobody waits any more.
                    if (from.read() < 0) {
                        run.stop();
                    }
                } catch (IOException gone) {
                    run.stop();
                }
            }, "kubo-twin-ear");
            ear.setDaemon(true);
            ear.start();
            int code;
            try {
                code = run.beside(() -> here.run(script, false, given.in(), new Io(given.in(), new Said(to, OUT), new Said(to, ERR)), run)).get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException stopped) {
                code = 143;
            }
            synchronized (to) {
                to.writeByte(END);
                to.writeInt(code);
                to.flush();
            }
        } catch (IOException gone) {
            run.stop();
        }
    }

    /** What a command says, told as it comes. */
    private static final class Said extends OutputStream {

        private final DataOutputStream to;
        private final int kind;

        Said(DataOutputStream to, int kind) {
            this.to = to;
            this.kind = kind;
        }

        @Override
        public void write(int one) throws IOException {
            write(new byte[]{(byte) one}, 0, 1);
        }

        @Override
        public void write(byte[] what, int at, int many) throws IOException {
            if (many > 0) {
                synchronized (to) {
                    to.writeByte(kind);
                    to.writeInt(many);
                    to.write(what, at, many);
                    to.flush();
                }
            }
        }
    }

    // Knowing each other

    /** Each gives the other a number, and both show what the secret makes of the two. */
    private static Socket greet(Socket line, byte[] secret, boolean twin) throws IOException {
        try {
            line.setSoTimeout(GREETING_MS);
            line.setTcpNoDelay(true);
            byte[] mine = new byte[32];
            new SecureRandom().nextBytes(mine);
            OutputStream to = line.getOutputStream();
            InputStream from = line.getInputStream();
            to.write(mine);
            to.flush();
            byte[] theirs = from.readNBytes(32);
            if (twin) {
                // Kubo shows first: what may do everything answers nobody it does not know.
                known(from.readNBytes(32), proof(secret, "kubo", mine, theirs));
                to.write(proof(secret, "twin", mine, theirs));
                to.flush();
            } else {
                to.write(proof(secret, "kubo", theirs, mine));
                to.flush();
                known(from.readNBytes(32), proof(secret, "twin", theirs, mine));
            }
            line.setSoTimeout(0);
            return line;
        } catch (IOException stranger) {
            close(line);
            throw stranger;
        }
    }

    private static void known(byte[] shown, byte[] expected) throws IOException {
        if (!MessageDigest.isEqual(shown, expected)) {
            throw new IOException("not the one that was started");
        }
    }

    private static byte[] proof(byte[] secret, String who, byte[] twin, byte[] kubo) throws IOException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update(who.getBytes(StandardCharsets.US_ASCII));
            mac.update(twin);
            return mac.doFinal(kubo);
        } catch (GeneralSecurityException missing) {
            throw new IOException(missing);
        }
    }

    private static void close(AutoCloseable one) {
        if (one != null) {
            try {
                one.close();
            } catch (Exception already) {
                // It was.
            }
        }
    }
}
