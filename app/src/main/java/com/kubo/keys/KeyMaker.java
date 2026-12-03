package com.kubo.keys;

import com.hierynomus.sshj.userauth.keyprovider.bcrypt.BCrypt;
import com.kubo.model.users.AuthorizedKey;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Makes key pairs and writes them the way {@code ssh-keygen} does: the private half in OpenSSH's own format,
 * encrypted with the passphrase through bcrypt and AES-256 when one is given, the public half beside it in a
 * {@code .pub} file. Both files work with ssh, PuTTY's importer and any tool that reads OpenSSH keys.
 *
 * <p>Nothing is kept anywhere else: the private key exists in its file and, while it is being written, in memory.
 * The passphrase is wiped once used.
 */
public final class KeyMaker {

    /** The kinds of key Kubo makes. Ed25519 first: short, fast, and what OpenSSH itself suggests. */
    public enum Type {
        ED25519("ssh-ed25519"),
        RSA("ssh-rsa");

        private final String sshName;

        Type(String sshName) {
            this.sshName = sshName;
        }

        public String sshName() {
            return sshName;
        }
    }

    /** A pair just written. */
    public record Made(Path privateFile, Path publicFile, String publicLine, String fingerprint, Type type,
                       boolean encrypted) {
    }

    /**
     * A pair made in memory and not written anywhere yet: what decides where its private half goes comes after.
     *
     * @param publicBlob the public key as SSH sends it
     * @param publicLine the line authorized_keys holds
     */
    public record Pair(Type type, KeyPair keys, byte[] publicBlob, String publicLine, String fingerprint,
                       String comment) {
    }

    /** How a private half is written: OpenSSH's own format, or PuTTY's .ppk. */
    public enum Format {
        OPENSSH,
        PPK
    }

    /** A file name Kubo writes a key under: letters, digits, dot, dash, underscore. */
    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");
    private static final Pattern COMMENT = Pattern.compile("^[A-Za-z0-9@._ -]{0,80}$");
    private static final int ROUNDS = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private KeyMaker() {
    }

    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches() && !name.endsWith(".pub");
    }

    public static boolean validComment(String comment) {
        return comment != null && COMMENT.matcher(comment).matches();
    }

    /** The folder keys go in: the user's own .ssh, where ssh looks for them too. */
    public static Path folder() {
        return Path.of(System.getProperty("user.home"), ".ssh");
    }

    /**
     * Makes a pair and writes it, the private file readable by its owner only where the system has such a
     * notion.
     *
     * @param passphrase wiped once used; empty for a file without one
     * @throws FileAlreadyExistsException when either file is already there: a key is never overwritten
     */
    public static Made generate(Type type, String comment, char[] passphrase, Path privateFile)
            throws IOException, GeneralSecurityException {
        if (!validComment(comment)) {
            if (passphrase != null) {
                Arrays.fill(passphrase, '\0');
            }
            throw new IllegalArgumentException("A key comment is letters, digits, spaces and @ . _ - only");
        }
        return write(make(type, comment), privateFile, Format.OPENSSH, passphrase);
    }

    /** Makes a pair in memory, written nowhere. */
    public static Pair make(Type type, String comment) throws GeneralSecurityException {
        if (!validComment(comment)) {
            throw new IllegalArgumentException("A key comment is letters, digits, spaces and @ . _ - only");
        }
        KeyPair pair = keyPair(type);
        byte[] publicBlob = publicBlob(type, pair);
        String encoded = Base64.getEncoder().encodeToString(publicBlob);
        String publicLine = type.sshName() + " " + encoded + (comment.isBlank() ? "" : " " + comment.strip());
        return new Pair(type, pair, publicBlob, publicLine, AuthorizedKey.fingerprint(encoded), comment.strip());
    }

    /**
     * The private half as text, in a format, locked with the passphrase when one is given.
     *
     * @param passphrase left as it is: the caller wipes it
     */
    public static String privateText(Pair pair, Format format, char[] passphrase) throws GeneralSecurityException {
        byte[] secret = passphrase == null ? new byte[0] : utf8(passphrase);
        try {
            return format == Format.PPK ? PuttyKey.write(pair, secret)
                    : openssh(pair.type(), pair.keys(), pair.publicBlob(), pair.comment(), secret);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    /**
     * Writes a pair made in memory: the private half in the format asked, readable by its owner only where the
     * system has such a notion, and the public half beside it, as {@code name.pub}.
     *
     * @param passphrase wiped once used; empty for a file without one
     * @throws FileAlreadyExistsException when either file is already there: a key is never overwritten
     */
    public static Made write(Pair pair, Path privateFile, Format format, char[] passphrase)
            throws IOException, GeneralSecurityException {
        try {
            String fileName = privateFile.getFileName().toString();
            if (!validName(fileName)) {
                throw new IllegalArgumentException(
                        "A key file name is letters, digits, dots, dashes and underscores");
            }
            Path publicFile = publicFileOf(privateFile);
            if (Files.exists(privateFile) || Files.exists(publicFile)) {
                throw new FileAlreadyExistsException(Files.exists(privateFile) ? privateFile.toString()
                        : publicFile.toString());
            }
            String text = privateText(pair, format, passphrase);
            Files.createDirectories(privateFile.toAbsolutePath().getParent());
            writeOwnerOnly(privateFile.toAbsolutePath(), text);
            Files.writeString(publicFile, pair.publicLine() + "\n", StandardCharsets.US_ASCII);
            return new Made(privateFile, publicFile, pair.publicLine(), pair.fingerprint(), pair.type(),
                    passphrase != null && passphrase.length > 0);
        } finally {
            if (passphrase != null) {
                Arrays.fill(passphrase, '\0');
            }
        }
    }

    /** Where the public half of a private file goes: {@code name.pub}, for a .ppk as for an OpenSSH key. */
    public static Path publicFileOf(Path privateFile) {
        String name = privateFile.getFileName().toString();
        String base = name.endsWith(".ppk") ? name.substring(0, name.length() - 4) : name;
        return privateFile.resolveSibling(base + ".pub");
    }

    private static KeyPair keyPair(Type type) throws GeneralSecurityException {
        if (type == Type.ED25519) {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(4096, RANDOM);
        return generator.generateKeyPair();
    }

    /** The public key as SSH sends it: what authorized_keys holds in base64. */
    static byte[] publicBlob(Type type, KeyPair pair) {
        Buffer blob = new Buffer();
        blob.string(type.sshName());
        if (type == Type.ED25519) {
            blob.string(rawEd25519(pair.getPublic().getEncoded()));
        } else {
            RSAPublicKey key = (RSAPublicKey) pair.getPublic();
            blob.mpint(key.getPublicExponent());
            blob.mpint(key.getModulus());
        }
        return blob.bytes();
    }

    /** The 32 bytes of an Ed25519 public key, the end of its X.509 form. */
    private static byte[] rawEd25519(byte[] x509) {
        return Arrays.copyOfRange(x509, x509.length - 32, x509.length);
    }

    /** The whole private file, armoured. */
    static String openssh(Type type, KeyPair pair, byte[] publicBlob, String comment, byte[] passphrase)
            throws GeneralSecurityException {
        boolean encrypted = passphrase.length > 0;
        int block = encrypted ? 16 : 8;
        Buffer secret = new Buffer();
        int check = RANDOM.nextInt();
        secret.uint32(check);
        secret.uint32(check);
        secret.string(type.sshName());
        if (type == Type.ED25519) {
            byte[] publicKey = rawEd25519(pair.getPublic().getEncoded());
            byte[] seed = ((EdECPrivateKey) pair.getPrivate()).getBytes()
                    .orElseThrow(() -> new GeneralSecurityException("The Ed25519 key has no seed"));
            byte[] both = new byte[64];
            System.arraycopy(seed, 0, both, 0, 32);
            System.arraycopy(publicKey, 0, both, 32, 32);
            secret.string(publicKey);
            secret.string(both);
            Arrays.fill(seed, (byte) 0);
            Arrays.fill(both, (byte) 0);
        } else {
            RSAPrivateCrtKey key = (RSAPrivateCrtKey) pair.getPrivate();
            secret.mpint(key.getModulus());
            secret.mpint(key.getPublicExponent());
            secret.mpint(key.getPrivateExponent());
            secret.mpint(key.getCrtCoefficient());
            secret.mpint(key.getPrimeP());
            secret.mpint(key.getPrimeQ());
        }
        secret.string(comment.strip());
        for (int pad = 1; secret.size() % block != 0; pad++) {
            secret.write(pad);
        }
        byte[] plain = secret.bytes();

        Buffer file = new Buffer();
        file.raw("openssh-key-v1\0".getBytes(StandardCharsets.US_ASCII));
        byte[] body;
        if (encrypted) {
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            byte[] derived = new byte[48];
            new BCrypt().pbkdf(passphrase, salt, ROUNDS, derived);
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derived, 0, 32, "AES"),
                    new IvParameterSpec(derived, 32, 16));
            body = cipher.doFinal(plain);
            Arrays.fill(derived, (byte) 0);
            Buffer options = new Buffer();
            options.string(salt);
            options.uint32(ROUNDS);
            file.string("aes256-ctr");
            file.string("bcrypt");
            file.string(options.bytes());
        } else {
            body = plain;
            file.string("none");
            file.string("none");
            file.string(new byte[0]);
        }
        file.uint32(1);
        file.string(publicBlob);
        file.string(body);
        Arrays.fill(plain, (byte) 0);

        String encoded = Base64.getEncoder().encodeToString(file.bytes());
        StringBuilder out = new StringBuilder("-----BEGIN OPENSSH PRIVATE KEY-----\n");
        for (int i = 0; i < encoded.length(); i += 70) {
            out.append(encoded, i, Math.min(encoded.length(), i + 70)).append('\n');
        }
        return out.append("-----END OPENSSH PRIVATE KEY-----\n").toString();
    }

    /** Written beside, then moved into place: never half a key, and closed to others before it holds anything. */
    private static void writeOwnerOnly(Path file, String text) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), ".kubo-key", ".tmp");
        try {
            try {
                Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException e) {
                // Windows: a file in the user's profile is the user's, the system's and the administrators'.
            }
            Files.writeString(temporary, text, StandardCharsets.US_ASCII);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static byte[] utf8(char[] chars) {
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
        byte[] bytes = Arrays.copyOf(encoded.array(), encoded.limit());
        Arrays.fill(encoded.array(), (byte) 0);
        return bytes;
    }

    /** SSH's wire encoding: big-endian lengths before every string. */
    static final class Buffer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        void uint32(int value) {
            out.write(value >>> 24);
            out.write(value >>> 16);
            out.write(value >>> 8);
            out.write(value);
        }

        void string(byte[] value) {
            uint32(value.length);
            out.writeBytes(value);
        }

        void string(String value) {
            string(value.getBytes(StandardCharsets.UTF_8));
        }

        void mpint(BigInteger value) {
            string(value.toByteArray());
        }

        void raw(byte[] value) {
            out.writeBytes(value);
        }

        void write(int value) {
            out.write(value);
        }

        int size() {
            return out.size();
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}
