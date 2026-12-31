package com.kubo.keys;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static com.kubo.i18n.Words.t;

/**
 * A program of this computer that holds keys and signs with them, and never gives them: Pageant, the agent of OpenSSH,
 * a password manager. All of them speak the same language, over a named pipe on Windows and a socket elsewhere.
 *
 * <p>Three things are asked of it, and nothing else: which keys it holds, a signature, and to take a key somebody hands to
 * it. None can bring a private key out of it.
 *
 * @param name    what it is called on the screen
 * @param address its pipe or its socket
 */
public record KeyAgent(String name, String address) {

    static final String PIPES = "\\\\.\\pipe\\";

    /** What an answer may weigh: what Pageant and OpenSSH hold themselves to. */
    private static final int MOST = 256 * 1024;
    private static final int LIST = 11;
    private static final int LISTED = 12;
    private static final int SIGN = 13;
    private static final int SIGNED = 14;
    private static final int ADD = 17;
    private static final int DONE = 6;

    /** Asks for the SHA-2 signatures of an RSA key; without them it is SHA-1, that servers refuse since 2021. */
    public static final int RSA_SHA256 = 2;
    public static final int RSA_SHA512 = 4;

    private static final int TRIES = 8;
    private static final long BETWEEN_TRIES_MS = 60;

    public KeyAgent {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(address, "address");
    }

    /** It answered, and said no: somebody refused, or did not type the passphrase of the key. */
    public static final class Refused extends IOException {
        Refused(String message) {
            super(message);
        }
    }

    /**
     * One key it holds.
     *
     * @param blob    its public half, as SSH writes it
     * @param comment what its owner called it, or empty
     */
    public record Held(KeyAgent agent, byte[] blob, String comment) {

        /** ssh-ed25519, ssh-rsa, ecdsa-sha2-nistp256; the certificates have their own. */
        public String type() {
            return word(ByteBuffer.wrap(blob));
        }

        public boolean certificate() {
            return type().contains("-cert-v01@");
        }

        /** ed25519, rsa 4096, ecdsa nistp256. */
        public String shortType() {
            String type = type();
            String plain = type.replaceFirst("(-cert-v01)?@.*$", "").replaceFirst("^sk-", "");
            String said = plain.equals("ssh-rsa") ? "rsa " + bits() : plain.startsWith("ssh-") ? plain.substring(4)
                    : plain.replace("ecdsa-sha2-", "ecdsa ");
            return said.strip() + (type.startsWith("sk-") ? " fido" : "") + (certificate() ? " " + t("certificate") : "");
        }

        private String bits() {
            try {
                ByteBuffer plain = ByteBuffer.wrap(plain());
                chunk(plain);
                chunk(plain);
                return String.valueOf(new java.math.BigInteger(1, chunk(plain)).bitLength());
            } catch (IllegalArgumentException | BufferUnderflowException odd) {
                return "";
            }
        }

        /** The one ssh-add shows. A certificate has the one of the key it is about. */
        public String fingerprint() {
            try {
                return "SHA256:" + Base64.getEncoder().withoutPadding()
                        .encodeToString(MessageDigest.getInstance("SHA-256").digest(plain()));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
            }
        }

        /** What to call it: its comment, or the end of its fingerprint when it has none. */
        public String title() {
            return comment.isBlank() ? KeyAgent.shortOf(fingerprint()) : comment.strip();
        }

        /** The line of an authorized_keys file. */
        public String publicLine() {
            return type() + " " + Base64.getEncoder().encodeToString(blob) + (comment.isBlank() ? "" : " " + comment.strip());
        }

        /** The public key alone, taken out of its certificate when it is in one. */
        private byte[] plain() {
            if (!certificate()) {
                return blob;
            }
            try {
                ByteBuffer from = ByteBuffer.wrap(blob);
                String type = word(from).replaceFirst("-cert-v01@openssh.com$", "");
                chunk(from);
                int parts = type.equals("ssh-ed25519") ? 1 : type.equals("ssh-rsa") || type.startsWith("ecdsa-") ? 2 : 0;
                if (parts == 0) {
                    return blob;
                }
                ByteArrayOutputStream plain = new ByteArrayOutputStream();
                put(plain, type.getBytes(StandardCharsets.US_ASCII));
                for (int i = 0; i < parts; i++) {
                    put(plain, chunk(from));
                }
                return plain.toByteArray();
            } catch (IllegalArgumentException | BufferUnderflowException odd) {
                return blob;
            }
        }
    }

    /** A fingerprint short enough to be shown. */
    public static String shortOf(String fingerprint) {
        String its = fingerprint.startsWith("SHA256:") ? fingerprint.substring(7) : fingerprint;
        return "SHA256:" + its.substring(0, Math.min(12, its.length())) + "…";
    }

    /** The keys it holds now. Blocks for as long as it takes to answer: never on the JavaFX thread. */
    public List<Held> keys(Duration patience) throws IOException {
        ByteBuffer answer = ByteBuffer.wrap(ask(new byte[]{LIST}, patience));
        try {
            if (answer.get() != LISTED) {
                throw new Refused(t("{0} does not say which keys it holds", name));
            }
            int many = answer.getInt();
            List<Held> all = new ArrayList<>();
            for (int i = 0; i < many; i++) {
                all.add(new Held(this, chunk(answer), new String(chunk(answer), StandardCharsets.UTF_8)));
            }
            return List.copyOf(all);
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException(t("{0} gave an answer that is not one", name), e);
        }
    }

    /**
     * Has it sign. It may ask somebody first, for a passphrase or a yes: this waits for them.
     *
     * @param flags {@link #RSA_SHA512} for an RSA key, 0 for the others
     * @return the signature as SSH writes it, its algorithm included
     * @throws Refused when it said no
     */
    public byte[] sign(Held key, byte[] data, int flags, Duration patience) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(SIGN);
        put(body, key.blob());
        put(body, data);
        body.writeBytes(ByteBuffer.allocate(4).putInt(flags).array());
        ByteBuffer answer = ByteBuffer.wrap(ask(body.toByteArray(), patience));
        try {
            if (answer.get() != SIGNED) {
                throw new Refused(t("{0} did not sign with {1}", name, key.title()));
            }
            return chunk(answer);
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException(t("{0} gave an answer that is not one", name), e);
        }
    }

    /** Hands it a key, that it holds from then on. The copy that goes through here is wiped at once. */
    public void add(KeyPair key, String comment, Duration patience) throws IOException {
        byte[] its;
        try {
            its = KeyHandover.body(key, comment);
        } catch (GeneralSecurityException e) {
            throw new IOException(t("{0} does not take this key", name), e);
        }
        byte[] body = new byte[its.length + 1];
        body[0] = ADD;
        System.arraycopy(its, 0, body, 1, its.length);
        try {
            byte[] answer = ask(body, patience);
            if (answer.length == 0 || answer[0] != DONE) {
                throw new Refused(t("{0} does not take this key", name));
            }
        } finally {
            Arrays.fill(its, (byte) 0);
            Arrays.fill(body, (byte) 0);
        }
    }

    /** Whether keys are handed to it: a password manager signs with its own, and Pageant asks for them itself. */
    public boolean takesKeys() {
        return List.of("ssh-agent", "GNOME Keyring", "gpg-agent").contains(name);
    }

    /** The algorithm a signature says it is made with. */
    public static String algorithm(byte[] signature) {
        return word(ByteBuffer.wrap(signature));
    }

    // The way to it

    /** One question, one answer. A pipe cannot be left while it is read, so that is done on a thread of its own. */
    private byte[] ask(byte[] body, Duration patience) throws IOException {
        CompletableFuture<byte[]> answer = new CompletableFuture<>();
        AtomicReference<Closeable> way = new AtomicReference<>();
        Thread asks = new Thread(() -> {
            try {
                answer.complete(exchange(body, way));
            } catch (IOException | RuntimeException e) {
                answer.completeExceptionally(e);
            }
        }, "kubo-key-agent");
        asks.setDaemon(true);
        asks.start();
        try {
            return answer.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            leave(way.get());
            throw new IOException(t("{0} does not answer", name), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            leave(way.get());
            throw new IOException(t("{0} does not answer", name), e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Refused refused) {
                throw refused;
            }
            throw new IOException(t("{0} does not answer", name), e.getCause());
        }
    }

    /** Closing a pipe that is being read waits for the reading: whoever gave up does not wait with it. */
    private static void leave(Closeable way) {
        if (way == null) {
            return;
        }
        Thread leaves = new Thread(() -> {
            try {
                way.close();
            } catch (IOException ignored) {
                // Nothing more is asked of it.
            }
        }, "kubo-key-agent-end");
        leaves.setDaemon(true);
        leaves.start();
    }

    private byte[] exchange(byte[] body, AtomicReference<Closeable> way) throws IOException {
        byte[] whole = ByteBuffer.allocate(4 + body.length).putInt(body.length).put(body).array();
        try {
            return exchanged(whole, way);
        } finally {
            Arrays.fill(whole, (byte) 0);
        }
    }

    private byte[] exchanged(byte[] whole, AtomicReference<Closeable> way) throws IOException {
        if (address.startsWith(PIPES)) {
            try (RandomAccessFile pipe = pipe()) {
                way.set(pipe);
                pipe.write(whole);
                byte[] answer = new byte[length(pipe.readInt())];
                pipe.readFully(answer);
                return answer;
            }
        }
        try (SocketChannel socket = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            way.set(socket);
            socket.connect(UnixDomainSocketAddress.of(Path.of(address)));
            DataOutputStream out = new DataOutputStream(Channels.newOutputStream(socket));
            out.write(whole);
            out.flush();
            DataInputStream in = new DataInputStream(Channels.newInputStream(socket));
            byte[] answer = new byte[length(in.readInt())];
            in.readFully(answer);
            return answer;
        }
    }

    /** A pipe that is busy with somebody else is free again a moment later. */
    private RandomAccessFile pipe() throws IOException {
        for (int left = TRIES; ; left--) {
            try {
                return new RandomAccessFile(address, "rw");
            } catch (FileNotFoundException busy) {
                if (left <= 1) {
                    throw busy;
                }
                try {
                    Thread.sleep(BETWEEN_TRIES_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw busy;
                }
            }
        }
    }

    private static int length(int said) throws IOException {
        if (said < 1 || said > MOST) {
            throw new IOException("An answer of " + said + " bytes");
        }
        return said;
    }

    // How SSH writes things

    private static byte[] chunk(ByteBuffer from) {
        int length = from.getInt();
        if (length < 0 || length > from.remaining()) {
            throw new IllegalArgumentException("A piece of " + length + " bytes");
        }
        byte[] its = new byte[length];
        from.get(its);
        return its;
    }

    private static String word(ByteBuffer from) {
        try {
            return new String(chunk(from), StandardCharsets.US_ASCII);
        } catch (BufferUnderflowException | IllegalArgumentException odd) {
            return "";
        }
    }

    private static void put(ByteArrayOutputStream to, byte[] its) {
        to.writeBytes(ByteBuffer.allocate(4).putInt(its.length).array());
        to.writeBytes(its);
    }
}
