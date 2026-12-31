package com.kubo.keys;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.RSAPrivateKeySpec;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A key, written as an agent takes it. */
class KeyHandoverTest {

    private static List<byte[]> parts(byte[] body) {
        ByteBuffer from = ByteBuffer.wrap(body);
        List<byte[]> all = new ArrayList<>();
        while (from.hasRemaining()) {
            byte[] one = new byte[from.getInt()];
            from.get(one);
            all.add(one);
        }
        return all;
    }

    private static String text(byte[] its) {
        return new String(its, StandardCharsets.UTF_8);
    }

    @Test
    void anEd25519KeyGoesWithItsPublicHalf() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.ED25519, "x");
        List<byte[]> its = parts(KeyHandover.body(pair.keys(), "alex@workstation"));
        assertEquals(4, its.size());
        assertEquals("ssh-ed25519", text(its.get(0)));
        assertArrayEquals(parts(pair.publicBlob()).get(1), its.get(1));
        assertEquals(64, its.get(2).length);
        assertArrayEquals(its.get(1), java.util.Arrays.copyOfRange(its.get(2), 32, 64));
        assertEquals("alex@workstation", text(its.get(3)));
    }

    @Test
    void anRsaKeyReadWithoutItsPrimesFindsThemAgain() throws Exception {
        KeyPairGenerator makes = KeyPairGenerator.getInstance("RSA");
        makes.initialize(2048);
        KeyPair pair = makes.generateKeyPair();
        RSAPrivateCrtKey whole = (RSAPrivateCrtKey) pair.getPrivate();
        KeyPair bare = new KeyPair(pair.getPublic(), KeyFactory.getInstance("RSA").generatePrivate(
                new RSAPrivateKeySpec(whole.getModulus(), whole.getPrivateExponent())));
        for (KeyPair one : List.of(pair, bare)) {
            List<byte[]> its = parts(KeyHandover.body(one, ""));
            assertEquals(8, its.size());
            BigInteger p = new BigInteger(its.get(5));
            BigInteger q = new BigInteger(its.get(6));
            assertEquals(whole.getModulus(), p.multiply(q));
            assertEquals(BigInteger.ONE, new BigInteger(its.get(4)).multiply(q).mod(p), "q goes with its inverse, as SSH writes it");
        }
    }

    @Test
    void anEcdsaPointKeepsItsWidth() throws Exception {
        for (int bits : new int[]{256, 384, 521}) {
            KeyPairGenerator makes = KeyPairGenerator.getInstance("EC");
            makes.initialize(new ECGenParameterSpec("secp" + bits + "r1"));
            // A number that begins with a zero is shorter: it happens once in 256.
            for (int i = 0; i < 40; i++) {
                KeyPair pair = makes.generateKeyPair();
                List<byte[]> its = parts(KeyHandover.body(pair, "c"));
                int wide = (bits + 7) / 8;
                assertEquals("ecdsa-sha2-nistp" + bits + " nistp" + bits, text(its.get(0)) + " " + text(its.get(1)));
                assertEquals(1 + 2 * wide, its.get(2).length);
                assertEquals(((ECPublicKey) pair.getPublic()).getW().getAffineX(), new BigInteger(1, its.get(2), 1, wide));
                assertEquals(((ECPublicKey) pair.getPublic()).getW().getAffineY(), new BigInteger(1, its.get(2), 1 + wide, wide));
            }
        }
    }

    @Test
    void whatNoAgentTakesIsSaid() throws Exception {
        KeyPairGenerator makes = KeyPairGenerator.getInstance("DSA");
        makes.initialize(1024);
        KeyPair pair = makes.generateKeyPair();
        assertThrows(java.security.GeneralSecurityException.class, () -> KeyHandover.body(pair, ""));
    }
}
