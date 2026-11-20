package com.kubo.connection.ssh;

import org.junit.jupiter.api.Test;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class KeySecretTest {

    private static KeyPair pair(String algorithm) throws Exception {
        return KeyPairGenerator.getInstance(algorithm).generateKeyPair();
    }

    @Test
    void everyKindOfKeyGivesThirtyTwoBytesThatStayTheSame() throws Exception {
        for (String algorithm : List.of("Ed25519", "RSA", "EC")) {
            PrivateKey key = pair(algorithm).getPrivate();
            // The same key made again from its encoding, as reading the file again would.
            PrivateKey again = KeyFactory.getInstance(algorithm).generatePrivate(
                    new PKCS8EncodedKeySpec(key.getEncoded()));

            byte[] secret = KeySecret.of(key);

            assertEquals(32, secret.length, algorithm);
            assertArrayEquals(secret, KeySecret.of(again), algorithm);
        }
    }

    @Test
    void anotherKeyIsAnotherSecret() throws Exception {
        assertFalse(java.util.Arrays.equals(KeySecret.of(pair("Ed25519").getPrivate()),
                KeySecret.of(pair("Ed25519").getPrivate())));
        assertFalse(java.util.Arrays.equals(KeySecret.of(pair("RSA").getPrivate()),
                KeySecret.of(pair("RSA").getPrivate())));
    }

    @Test
    void readingTheSecretLeavesTheKeyAsItWas() throws Exception {
        PrivateKey key = pair("Ed25519").getPrivate();
        byte[] before = ((java.security.interfaces.EdECPrivateKey) key).getBytes().orElseThrow().clone();

        KeySecret.of(key);

        assertArrayEquals(before, ((java.security.interfaces.EdECPrivateKey) key).getBytes().orElseThrow());
    }

    @Test
    void aKindOfKeyItCannotReadGivesNothing() {
        PrivateKey unknown = new PrivateKey() {
            @Override
            public String getAlgorithm() {
                return "made-up";
            }

            @Override
            public String getFormat() {
                return null;
            }

            @Override
            public byte[] getEncoded() {
                return null;
            }
        };

        assertNull(KeySecret.of(unknown));
    }
}
