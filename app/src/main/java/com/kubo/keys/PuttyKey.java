package com.kubo.keys;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.macs.HMac;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.bouncycastle.crypto.params.KeyParameter;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Writes a key the way PuTTYgen saves it: a {@code .ppk}, version 3, the one PuTTY 0.75 and later write and read.
 *
 * <p>The file says the key's type, whether it is locked, its comment, the public half, the private half, and a MAC
 * over all of them. Locked, the private half is AES-256-CBC with a key, an IV and the MAC key drawn from the
 * passphrase through Argon2id, with the parameters PuTTYgen uses; open, the MAC is keyed with nothing, as PuTTY
 * does it.
 *
 * <p>Nothing here touches a disk: the text is handed back, and the private bytes are wiped once used.
 */
final class PuttyKey {

    /** What PuTTYgen asks of Argon2id: 8 MiB, one lane, and passes enough to take a moment. */
    private static final int MEMORY_KB = 8192;
    private static final int PASSES = 21;
    private static final int PARALLELISM = 1;
    private static final int LINE = 64;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PuttyKey() {
    }

    /** The whole file. @param passphrase empty for a key that is not locked; left as it is */
    static String write(KeyMaker.Pair pair, byte[] passphrase) throws GeneralSecurityException {
        boolean locked = passphrase.length > 0;
        String algorithm = pair.type().sshName();
        String encryption = locked ? "aes256-cbc" : "none";
        byte[] privateBlob = privateBlob(pair);
        byte[] padded = privateBlob;
        byte[] cipherKey = new byte[0];
        byte[] iv = new byte[0];
        byte[] macKey = new byte[0];
        byte[] salt = new byte[16];
        try {
            if (locked) {
                // Padded to the cipher's block with random bytes: the MAC covers them, the reader ignores them.
                int length = (privateBlob.length + 15) / 16 * 16;
                padded = Arrays.copyOf(privateBlob, length);
                byte[] fill = new byte[length - privateBlob.length];
                RANDOM.nextBytes(fill);
                System.arraycopy(fill, 0, padded, privateBlob.length, fill.length);
                RANDOM.nextBytes(salt);
                byte[] derived = argon2(passphrase, salt);
                cipherKey = Arrays.copyOfRange(derived, 0, 32);
                iv = Arrays.copyOfRange(derived, 32, 48);
                macKey = Arrays.copyOfRange(derived, 48, 80);
                Arrays.fill(derived, (byte) 0);
            }

            KeyMaker.Buffer signed = new KeyMaker.Buffer();
            signed.string(algorithm);
            signed.string(encryption);
            signed.string(pair.comment());
            signed.string(pair.publicBlob());
            signed.string(padded);
            byte[] covered = signed.bytes();
            String mac = HexFormat.of().formatHex(hmac(macKey, covered));
            Arrays.fill(covered, (byte) 0);

            byte[] stored = padded;
            if (locked) {
                Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cipherKey, "AES"), new IvParameterSpec(iv));
                stored = cipher.doFinal(padded);
            }

            StringBuilder out = new StringBuilder();
            out.append("PuTTY-User-Key-File-3: ").append(algorithm).append('\n');
            out.append("Encryption: ").append(encryption).append('\n');
            out.append("Comment: ").append(pair.comment()).append('\n');
            lines(out, "Public-Lines", pair.publicBlob());
            if (locked) {
                out.append("Key-Derivation: Argon2id\n");
                out.append("Argon2-Memory: ").append(MEMORY_KB).append('\n');
                out.append("Argon2-Passes: ").append(PASSES).append('\n');
                out.append("Argon2-Parallelism: ").append(PARALLELISM).append('\n');
                out.append("Argon2-Salt: ").append(HexFormat.of().formatHex(salt)).append('\n');
            }
            lines(out, "Private-Lines", stored);
            out.append("Private-MAC: ").append(mac).append('\n');
            return out.toString();
        } finally {
            Arrays.fill(privateBlob, (byte) 0);
            Arrays.fill(padded, (byte) 0);
            Arrays.fill(cipherKey, (byte) 0);
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(macKey, (byte) 0);
        }
    }

    /**
     * The private half as PuTTY keeps it: for Ed25519 the 32-byte secret, for RSA the private exponent, both primes
     * and the inverse of the second modulo the first.
     */
    static byte[] privateBlob(KeyMaker.Pair pair) throws GeneralSecurityException {
        KeyMaker.Buffer blob = new KeyMaker.Buffer();
        if (pair.type() == KeyMaker.Type.ED25519) {
            byte[] seed = ((EdECPrivateKey) pair.keys().getPrivate()).getBytes()
                    .orElseThrow(() -> new GeneralSecurityException("The Ed25519 key has no seed"));
            blob.string(seed);
            Arrays.fill(seed, (byte) 0);
        } else {
            RSAPrivateCrtKey key = (RSAPrivateCrtKey) pair.keys().getPrivate();
            blob.mpint(key.getPrivateExponent());
            blob.mpint(key.getPrimeP());
            blob.mpint(key.getPrimeQ());
            blob.mpint(key.getCrtCoefficient());
        }
        return blob.bytes();
    }

    /** 80 bytes from the passphrase: the cipher key, the IV, then the MAC key. */
    private static byte[] argon2(byte[] passphrase, byte[] salt) {
        Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(MEMORY_KB)
                .withIterations(PASSES)
                .withParallelism(PARALLELISM)
                .withSalt(salt)
                .build();
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(parameters);
        byte[] out = new byte[80];
        generator.generateBytes(passphrase, out);
        return out;
    }

    /** HMAC-SHA-256, with an empty key for an open file, which the JDK's own HMAC refuses. */
    private static byte[] hmac(byte[] key, byte[] data) {
        HMac mac = new HMac(new SHA256Digest());
        mac.init(new KeyParameter(key));
        mac.update(data, 0, data.length);
        byte[] out = new byte[mac.getMacSize()];
        mac.doFinal(out, 0);
        return out;
    }

    private static void lines(StringBuilder out, String header, byte[] bytes) {
        String encoded = Base64.getEncoder().encodeToString(bytes);
        int count = (encoded.length() + LINE - 1) / LINE;
        out.append(header).append(": ").append(count).append('\n');
        for (int i = 0; i < encoded.length(); i += LINE) {
            out.append(encoded, i, Math.min(encoded.length(), i + LINE)).append('\n');
        }
    }
}
