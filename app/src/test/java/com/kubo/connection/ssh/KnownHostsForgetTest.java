package com.kubo.connection.ssh;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Forgetting a changed key, which replaces editing the trusted keys by hand now that they are sealed. */
class KnownHostsForgetTest {

    @TempDir
    Path temp;

    private static String line(String host) throws Exception {
        byte[] blob = new net.schmizz.sshj.common.Buffer.PlainBuffer()
                .putPublicKey(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPublic()).getCompactData();
        return host + " ssh-rsa " + Base64.getEncoder().encodeToString(blob);
    }

    @Test
    void onlyTheServerNamedIsForgotten() throws Exception {
        Path knownHosts = Files.writeString(temp.resolve("known_hosts"), "# trusted by kubo\n"
                + line("203.0.113.42") + "\n" + line("[198.51.100.7]:2222") + "\n");

        assertEquals(1, SshConnection.forgetHostKey(knownHosts, "203.0.113.42"));

        String left = Files.readString(knownHosts);
        assertFalse(left.contains("203.0.113.42"));
        assertTrue(left.contains("[198.51.100.7]:2222 ssh-rsa"));
        assertTrue(left.contains("# trusted by kubo"), "comments stay");
    }

    @Test
    void aServerOnAnotherPortIsNamedWithItsPort() throws Exception {
        Path knownHosts = Files.writeString(temp.resolve("known_hosts"), line("[198.51.100.7]:2222") + "\n"
                + line("198.51.100.7") + "\n");

        assertEquals(1, SshConnection.forgetHostKey(knownHosts, "[198.51.100.7]:2222"));
        assertTrue(Files.readString(knownHosts).startsWith("198.51.100.7 ssh-rsa"), "port 22 is another entry");
    }

    @Test
    void theKeysAServerIsTrustedByAreReadByItsAddress() throws Exception {
        String its = line("[198.51.100.7]:2222");
        Path knownHosts = Files.writeString(temp.resolve("known_hosts"), its + "\n" + line("203.0.113.42") + "\n");

        java.util.List<SshConnection.HostKey> known = HostKeys.known(knownHosts, "198.51.100.7", 2222);
        assertEquals(1, known.size());
        assertEquals("ssh-rsa", known.get(0).algorithm());
        byte[] print = java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(its.split(" ")[2]));
        assertEquals("SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(print), known.get(0).fingerprint());
        assertEquals(java.util.List.of(), HostKeys.known(knownHosts, "198.51.100.7", 22), "port 22 is another entry");
        assertEquals(java.util.List.of(), HostKeys.known(temp.resolve("none"), "203.0.113.42", 22));
    }

    @Test
    void nothingToForgetChangesNothing() throws IOException {
        Path knownHosts = temp.resolve("known_hosts");

        assertEquals(0, SshConnection.forgetHostKey(knownHosts, "203.0.113.42"));
        assertEquals(0, SshConnection.forgetHostKey(knownHosts, " "));
        assertFalse(Files.exists(knownHosts));
    }
}
