package com.kubo.connection.ssh;

import com.hierynomus.sshj.userauth.certificate.Certificate;
import com.kubo.connection.ssh.SshConnection.HostKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Certificates, and the sorts of keys a server is asked for. */
class HostKeysTest {

    @TempDir
    Path temp;
    private final List<HostKey> asked = new ArrayList<>();

    private HostKeys.Asked judge(String known) throws Exception {
        Path theirs = Files.writeString(temp.resolve("known_hosts"), known);
        return new HostKeys.Questions(key -> {
            asked.add(key);
            return true;
        }, new KnownHosts(temp.resolve("kubo"), theirs, List.of(), Clock.systemUTC())).judge();
    }

    private static PublicKey made() throws Exception {
        KeyPairGenerator maker = KeyPairGenerator.getInstance("RSA");
        maker.initialize(2048);
        return maker.generateKeyPair().getPublic();
    }

    private static byte[] blob(PublicKey key) {
        return Base64.getDecoder().decode(HostKeys.blob(key));
    }

    private static Certificate<PublicKey> signed(PublicKey key, PublicKey authority) {
        return Certificate.getBuilder().publicKey(key).nonce(new byte[32]).serial(java.math.BigInteger.ONE).type(2L).id("shop")
                .validPrincipals(List.of("shop.example.com")).validAfter(new Date(0)).validBefore(new Date(Long.MAX_VALUE / 2)).critOptions(Map.of())
                .extensions(Map.of()).signatureKey(blob(authority)).signature(new byte[0]).build();
    }

    @Test
    void aCertificateIsWorthTheAuthorityThatSignedIt() throws Exception {
        PublicKey host = made();
        PublicKey authority = made();
        String line = "@cert-authority *.example.com ssh-rsa " + HostKeys.blob(authority) + "\n";
        assertTrue(judge(line).verify("shop.example.com", 22, signed(host, authority)));
        assertEquals(List.of(), asked);

        assertTrue(judge(line).verify("shop.example.com", 22, signed(host, made())));
        assertEquals(HostKeys.blob(host), asked.get(0).key(), "by another authority, the server is asked about by its own key");
        assertTrue(judge("").verify("shop.example.com", 22, host), "and known by it from then on");
        assertEquals(1, asked.size());
    }

    @Test
    void anAuthorityThatWasGivenUpSignsForNobody() throws Exception {
        PublicKey authority = made();
        String key = " *.example.com ssh-rsa " + HostKeys.blob(authority) + "\n";
        HostKeys.Asked judge = judge("@cert-authority" + key + "@revoked" + key);
        assertFalse(judge.verify("shop.example.com", 22, signed(made(), authority)));
        assertTrue(judge.revoked().endsWith("known_hosts:2"));
        assertEquals(List.of(), asked);
    }

    @Test
    void aServerIsAskedForTheSortOfKeyItIsKnownBy() throws Exception {
        String key = HostKeys.blob(made());
        assertEquals(java.util.Set.of("rsa-sha2-512", "rsa-sha2-256", "ssh-rsa"), java.util.Set.copyOf(judge("shop.example.com ssh-rsa " + key + "\n")
                .findExistingAlgorithms("shop.example.com", 22)));
        assertEquals(3, judge("shop.example.com ssh-rsa " + key + "\n").findExistingAlgorithms("shop.example.com", 2222).size(),
                "known at its usual port");
        List<String> plain = judge("").findExistingAlgorithms("shop.example.com", 22);
        assertTrue(plain.contains("ssh-ed25519") && plain.stream().noneMatch(one -> one.contains("-cert-")), plain.toString());
        List<String> signed = judge("@cert-authority * ssh-rsa " + key + "\n").findExistingAlgorithms("shop.example.com", 22);
        assertTrue(!signed.isEmpty() && signed.stream().allMatch(one -> one.contains("-cert-")), signed.toString());
    }
}
