package com.kubo.connection.ssh;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.interfaces.DSAPrivateKey;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.util.Arrays;

/**
 * What the private key that signed in adds to the key of the server's vault: a digest of the key's own secret
 * number.
 *
 * <p>That number is the same whichever file holds the key, OpenSSH or PuTTY, and whichever library read it, so
 * converting the key file changes nothing. A signature would not do: an ECDSA signature is different every time.
 * The digest is never written anywhere; the connection holds it while open and wipes it when it closes.
 */
final class KeySecret {

    private static final byte[] PURPOSE = "kubo vault: the key that signed in".getBytes(StandardCharsets.US_ASCII);

    private KeySecret() {
    }

    /**
     * @return 32 bytes, or null for a kind of key whose secret number cannot be read here
     */
    static byte[] of(PrivateKey key) {
        byte[] material = material(key);
        if (material == null) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(material, "HmacSHA256"));
            return mac.doFinal(PURPOSE);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is part of every Java runtime", e);
        } finally {
            Arrays.fill(material, (byte) 0);
        }
    }

    /** The key's secret number, marked with its kind so two kinds can never give the same bytes. */
    private static byte[] material(PrivateKey key) {
        if (key instanceof EdECPrivateKey ed) {
            // Possibly the key's own array, depending on who made the key: copied, never wiped here.
            return ed.getBytes().map(seed -> tagged("ed", seed)).orElse(null);
        }
        if (key instanceof RSAPrivateKey rsa) {
            return number("rsa", rsa.getPrivateExponent());
        }
        if (key instanceof ECPrivateKey ec) {
            return number("ec", ec.getS());
        }
        if (key instanceof DSAPrivateKey dsa) {
            return number("dsa", dsa.getX());
        }
        return null;
    }

    private static byte[] number(String kind, BigInteger value) {
        if (value == null) {
            return null;
        }
        byte[] bytes = value.toByteArray();
        try {
            return tagged(kind, bytes);
        } finally {
            // A fresh array of this method's own: wiped once copied.
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static byte[] tagged(String kind, byte[] secret) {
        byte[] name = kind.getBytes(StandardCharsets.US_ASCII);
        byte[] joined = new byte[name.length + 1 + secret.length];
        System.arraycopy(name, 0, joined, 0, name.length);
        System.arraycopy(secret, 0, joined, name.length + 1, secret.length);
        return joined;
    }
}
