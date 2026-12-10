package com.kubo.connection.ssh;

import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A server reached through one already open, the way Kubo opens the server at the end of a link. */
@Timeout(60)
class LinkThroughIntegrationTest {

    @TempDir
    Path temp;

    private KeyPair linkKey;
    private TestServer first;
    private TestServer behind;
    private final List<SshConnection.HostKey> prompted = new ArrayList<>();

    @BeforeEach
    void startServers() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        linkKey = generator.generateKeyPair();
        first = new TestServer(temp.resolve("host-a.ser"), 0, null);
        behind = new TestServer(temp.resolve("host-b.ser"), 0, linkKey.getPublic());
    }

    @AfterEach
    void stopServers() throws Exception {
        behind.close();
        first.close();
    }

    @Test
    void theServerBehindIsReachedOverTheOpenSessionWithTheKeyHeldInMemoryAndItsRecordedHostKey() throws Exception {
        try (SshConnection a = openFirst()) {
            SshConnection b = SshConnection.openThrough(a, behind.target(),
                    new SshCredentials.KeyText(pem(), new char[0]), hostKey -> prompted.add(hostKey),
                    List.of("[127.0.0.1]:" + behind.port() + " " + hostKeyOf("host-b.ser")));
            try (b) {
                assertEquals("behind", b.exec("echo behind").output().strip());
                assertTrue(prompted.size() == 1, "only the first server was asked about: the one behind was known");
                assertEquals(a, b.via().orElseThrow());
            }
            assertFalse(b.isConnected());
            assertTrue(a.isConnected(), "closing the server behind leaves the one in front open");
            assertEquals("front", a.exec("echo front").output().strip());
        }
    }

    @Test
    void aServerBehindWhoseKeyIsNotTheRecordedOneIsRefused() throws Exception {
        try (SshConnection a = openFirst()) {
            SshConnectionException refused = assertThrows(SshConnectionException.class, () ->
                    SshConnection.openThrough(a, behind.target(), new SshCredentials.KeyText(pem(), new char[0]),
                            hostKey -> true, List.of(hostKeyOf("host-a.ser"))));
            assertEquals(SshConnectionException.Reason.HOST_KEY_CHANGED, refused.reason());
            assertTrue(a.isConnected());
        }
    }

    @Test
    void theKeyHeldInMemoryIsWipedOnceUsed() throws Exception {
        try (SshConnection a = openFirst()) {
            char[] key = pem();
            try (SshConnection b = SshConnection.openThrough(a, behind.target(),
                    new SshCredentials.KeyText(key, new char[0]), hostKey -> true, List.of())) {
                assertTrue(b.isConnected());
            }
            for (char c : key) {
                assertEquals('\0', c);
            }
        }
    }

    private SshConnection openFirst() throws SshConnectionException {
        return SshConnection.open(first.target(), new SshCredentials.Password(TestServer.PASSWORD.toCharArray()),
                hostKey -> prompted.add(hostKey), temp.resolve("kubo/known_hosts"));
    }

    private char[] pem() {
        return ("-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(linkKey.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n").toCharArray();
    }

    /** "type base64" of a test server's host key, as a link writes it down. */
    private String hostKeyOf(String file) throws Exception {
        SimpleGeneratorHostKeyProvider provider = new SimpleGeneratorHostKeyProvider(temp.resolve(file));
        PublicKey key = provider.loadKeys(null).iterator().next().getPublic();
        return org.apache.sshd.common.config.keys.PublicKeyEntry.toString(key);
    }
}
