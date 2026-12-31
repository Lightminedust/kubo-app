package com.kubo.vault;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * The key that seals what Kubo keeps about one server on this computer, worked out from the server itself.
 *
 * <p>Nothing is written on the server, and the key is never written here. Each time Kubo connects, it reads the
 * server's machine id ({@code /etc/machine-id}: 128 random bits drawn when the system was installed, readable
 * without root, and never part of anything Kubo shows or keeps) and derives the key from it, the account it signed
 * in as, and, when it signed in with a key, that private key's own secret number. The key is held in memory for as
 * long as the connection lasts, and wiped when it ends.
 *
 * <p>What that protects, said plainly. Somebody who has this computer's disk but cannot sign in to the server reads
 * nothing of its history. Somebody on the server, under any account, can read the machine id but not the private
 * key, which never leaves this computer. Somebody holding both, this computer's key file and a way onto the server,
 * can: a key without a passphrase is that. Taking a lost computer's key off the server makes the history left on it
 * unreadable. A server installed again draws a new machine id, and another private key is another vault: either
 * way, the history kept before no longer opens.
 *
 * <p>The server's host key is not part of it. It is public, anybody can ask the server for it, so it adds no secret;
 * and the one the server presents changes with what both ends agree on, which would lock the history away for
 * nothing.
 *
 * <p>Copies of the key made inside Java's own crypto classes cannot be wiped from here; the arrays this class
 * holds are.
 */
public final class Vault implements AutoCloseable {

    /** One folder per server and account, named by an id derived from the key, which says nothing of either. */
    public static final Path ROOT = Path.of(System.getProperty("user.home"), ".kubo", "vaults");

    /**
     * The one command that reads it. Its output goes straight into memory as bytes: it is never a string, never in
     * the history, never in a log. The command itself is logged like every other.
     */
    public static final String MACHINE_ID = "cat /etc/machine-id 2>/dev/null || cat /var/lib/dbus/machine-id 2>/dev/null";

    private static final byte[] SALT = "kubo vault v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SALT_KEYED = "kubo vault v1 keyed".getBytes(StandardCharsets.US_ASCII);

    /**
     * An open vault, and the one the first version of this formula opened for the same server and account, from the
     * machine id alone: what was sealed there is moved here. Null when this vault is that one, after a password.
     */
    public record Opened(Vault vault, Vault older) {
    }
    private static final int MACHINE_ID_DIGITS = 32;

    private byte[] master;
    private final String id;
    private final Path directory;

    private Vault(byte[] master, String id, Path directory) {
        this.master = master;
        this.id = id;
        this.directory = directory;
    }

    /**
     * Reads the machine id over the connection and derives the vault from it and the key the connection signed in
     * with. The command goes into the history, without anything it printed.
     *
     * @return empty when the server has no machine id, or it could not be read
     */
    public static Optional<Opened> open(ServerConnection connection, CommandService commands, String account) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(commands, "commands");
        WipedBuffer sink = new WipedBuffer();
        byte[] keySecret = connection.keySecret().orElse(null);
        byte[] raw = null;
        try {
            // execInto keeps nothing of the output in the entry it returns; the bytes are only in the sink.
            CommandEntry entry = connection.execInto(MACHINE_ID, sink, received -> { }, () -> false,
                    Duration.ofSeconds(20));
            commands.add(entry, CommandService.Origin.MONITOR);
            if (!entry.success()) {
                return Optional.empty();
            }
            byte[] read = sink.take();
            raw = parse(read);
            Arrays.fill(read, (byte) 0);
            if (raw == null) {
                return Optional.empty();
            }
            Vault vault = fromRaw(raw, account, keySecret, ROOT);
            Vault older = keySecret == null ? null : fromRaw(raw, account, null, ROOT);
            return Optional.of(new Opened(vault, older));
        } finally {
            sink.wipe();
            if (raw != null) {
                Arrays.fill(raw, (byte) 0);
            }
            if (keySecret != null) {
                Arrays.fill(keySecret, (byte) 0);
            }
        }
    }

    /**
     * The vault of a machine id alone, as after a password.
     *
     * @param machineId what {@link #MACHINE_ID} printed; wiped before this returns
     * @param account   the account signed in to, so two accounts of one server keep apart
     * @return empty when it is not a machine id: 32 hexadecimal digits, nothing else but spaces around them
     */
    public static Optional<Vault> derive(byte[] machineId, String account, Path root) {
        return derive(machineId, account, null, root);
    }

    /**
     * @param machineId what {@link #MACHINE_ID} printed; wiped before this returns
     * @param keySecret what the private key that signed in adds, or null after a password; left as it is
     * @return empty when it is not a machine id
     */
    public static Optional<Vault> derive(byte[] machineId, String account, byte[] keySecret, Path root) {
        Objects.requireNonNull(machineId, "machineId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(root, "root");
        byte[] raw = null;
        try {
            raw = parse(machineId);
            return raw == null ? Optional.empty() : Optional.of(fromRaw(raw, account, keySecret, root));
        } finally {
            Arrays.fill(machineId, (byte) 0);
            if (raw != null) {
                Arrays.fill(raw, (byte) 0);
            }
        }
    }

    /** HKDF with SHA-256, written out: extract with a fixed salt, then expand once for this account. */
    private static Vault fromRaw(byte[] raw, String account, byte[] keySecret, Path root) {
        Objects.requireNonNull(account, "account");
        byte[] input = keySecret == null ? raw : join(raw, keySecret);
        byte[] extracted = hmac(keySecret == null ? SALT : SALT_KEYED, input);
        try {
            byte[] master = hmac(extracted, join("account ".getBytes(StandardCharsets.US_ASCII),
                    account.getBytes(StandardCharsets.UTF_8), new byte[]{1}));
            byte[] folder = hmac(master, "folder".getBytes(StandardCharsets.US_ASCII));
            String id = HexFormat.of().formatHex(folder, 0, 16);
            Arrays.fill(folder, (byte) 0);
            return new Vault(master, id, root.resolve(id));
        } finally {
            Arrays.fill(extracted, (byte) 0);
            if (input != raw) {
                Arrays.fill(input, (byte) 0);
            }
        }
    }

    /**
     * The vault of this computer's own files, from the key Windows guards for it ({@link DeviceSeal}). The bytes
     * are copied; the caller wipes its own.
     */
    static Vault device(byte[] secret) {
        return new Vault(secret.clone(), "device", LocalSeal.HOME);
    }

    /** The folder's name: the same for every connection to this server and account, and nothing else. */
    public String id() {
        return id;
    }

    /** Where this server's sealed files are kept on this computer. */
    public Path directory() {
        return directory;
    }

    public synchronized boolean isOpen() {
        return master != null;
    }

    /**
     * A key for one purpose and one file. The master itself never seals anything, and no two files share a key.
     *
     * @throws IllegalStateException once the vault is closed
     */
    synchronized SecretKeySpec key(String purpose, byte[] salt) {
        if (master == null) {
            throw new IllegalStateException("The vault is closed: the connection to its server has ended");
        }
        byte[] key = hmac(master, join(purpose.getBytes(StandardCharsets.US_ASCII), new byte[]{0}, salt));
        try {
            return new SecretKeySpec(key, "AES");
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    /** Wipes the key. Nothing sealed by this vault opens again until the server is reached again. */
    @Override
    public synchronized void close() {
        if (master != null) {
            Arrays.fill(master, (byte) 0);
            master = null;
        }
    }

    /** The 16 bytes a machine id stands for, or null when the text is not one. */
    static byte[] parse(byte[] text) {
        int from = 0;
        int to = text.length;
        while (from < to && isSpace(text[from])) {
            from++;
        }
        while (to > from && isSpace(text[to - 1])) {
            to--;
        }
        if (to - from != MACHINE_ID_DIGITS) {
            return null;
        }
        byte[] raw = new byte[MACHINE_ID_DIGITS / 2];
        for (int i = 0; i < raw.length; i++) {
            int high = Character.digit(text[from + 2 * i], 16);
            int low = Character.digit(text[from + 2 * i + 1], 16);
            if (high < 0 || low < 0) {
                Arrays.fill(raw, (byte) 0);
                return null;
            }
            raw[i] = (byte) (high << 4 | low);
        }
        boolean blank = true;
        for (byte b : raw) {
            blank &= b == 0;
        }
        // All zeros is what a system that never set its id would say; it is the same on every such machine.
        return blank ? null : raw;
    }

    private static boolean isSpace(byte b) {
        return b == ' ' || b == '\n' || b == '\r' || b == '\t';
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is part of every Java runtime", e);
        }
    }

    private static byte[] join(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        byte[] joined = new byte[length];
        int at = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, joined, at, part.length);
            at += part.length;
        }
        return joined;
    }

    /** Collects a command's output and can be wiped afterwards, which a plain byte stream cannot. */
    private static final class WipedBuffer extends ByteArrayOutputStream {

        WipedBuffer() {
            super(64);
        }

        synchronized byte[] take() {
            return Arrays.copyOf(buf, count);
        }

        synchronized void wipe() {
            Arrays.fill(buf, (byte) 0);
            count = 0;
        }

        @Override
        public synchronized void write(byte[] bytes, int offset, int length) {
            // Nothing a machine id needs is longer than this; a stream that will not end is not one.
            if (count + length <= 4096) {
                super.write(bytes, offset, length);
            }
        }

        @Override
        public synchronized void write(int b) {
            if (count < 4096) {
                super.write(b);
            }
        }
    }
}
