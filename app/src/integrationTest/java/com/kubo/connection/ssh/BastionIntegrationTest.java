package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnectionException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Servers reached through others, each with an account and an access of its own. */
@Timeout(60)
class BastionIntegrationTest {

    @TempDir
    Path temp;

    private KeyPair key;
    private Path keyFile;
    private TestServer gate;
    private TestServer inner;
    private TestServer last;
    private final List<String> prompted = new ArrayList<>();
    private final List<Integer> crossed = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        key = generator.generateKeyPair();
        StringWriter pem = new StringWriter();
        pem.write("-----BEGIN " + "PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(key.getPrivate().getEncoded())
                + "\n-----END " + "PRIVATE KEY-----\n");
        keyFile = Files.writeString(temp.resolve("gate_key"), pem.toString());
        gate = new TestServer(temp.resolve("gate.ser"), 0, key.getPublic(), "jump", null);
        inner = new TestServer(temp.resolve("inner.ser"), 0, null, "deploy", "inner word");
        last = new TestServer(temp.resolve("last.ser"), 0, null, "alex", "last word");
    }

    @AfterEach
    void stop() throws Exception {
        gate.close();
        inner.close();
        last.close();
    }

    private static SshCredentials password(String word) {
        return new SshCredentials.Password(word.toCharArray());
    }

    private SshCredentials gateKey() {
        return new SshCredentials.KeyFile(keyFile, new char[0]);
    }

    private SshConnection open(TestServer to, String word, Route.Hop... hops) throws SshConnectionException {
        return SshConnection.open(to.target(), password(word), one -> prompted.add(one.host()), temp.resolve("known_hosts"), step -> { },
                new Route(List.of(hops), crossed::add));
    }

    @Test
    void theBastionHasItsKeyAndTheServerItsPassword() throws Exception {
        try (SshConnection open = open(inner, "inner word", new Route.Hop(gate.target(), gateKey()))) {
            assertEquals("behind", open.exec("echo behind").output().strip());
        }
        assertEquals(List.of(), gate.offered, "the password of the server is never given to the bastion");
        assertEquals(List.of(0, 1), crossed);
        assertEquals(2, prompted.size());
    }

    @Test
    void severalAreGoneThroughOneAfterTheOther() throws Exception {
        try (SshConnection open = open(last, "last word", new Route.Hop(gate.target(), gateKey()),
                new Route.Hop(inner.target(), password("inner word")))) {
            assertEquals("far", open.exec("echo far").output().strip());
            open.keepOpen();
            assertEquals("still", open.exec("echo still").output().strip());
        }
        assertEquals(List.of("[127.0.0.1]:" + gate.port(), "[127.0.0.1]:" + inner.port(), "[127.0.0.1]:" + last.port()), prompted);
        assertEquals(List.of(0, 1, 2), crossed);
        assertEquals(List.of("deploy:inner word"), inner.offered);
        assertEquals(List.of("alex:last word"), last.offered);
    }

    @Test
    void theOneThatRefusesIsNamed() {
        SshConnectionException first = assertThrows(SshConnectionException.class,
                () -> open(inner, "inner word", new Route.Hop(gate.target(), password("wrong"))));
        assertEquals(Reason.AUTH_FAILED, first.reason());
        assertEquals(gate.target(), first.at());
        assertEquals(List.of(), inner.offered, "nothing was tried past it");

        SshConnectionException second = assertThrows(SshConnectionException.class, () -> open(last, "last word",
                new Route.Hop(gate.target(), gateKey()), new Route.Hop(inner.target(), password("wrong"))));
        assertEquals(inner.target(), second.at());

        SshConnectionException end = assertThrows(SshConnectionException.class,
                () -> open(inner, "wrong", new Route.Hop(gate.target(), gateKey())));
        assertEquals(Reason.AUTH_FAILED, end.reason());
        assertNull(end.at(), "the server itself");
    }

    @Test
    void theOneThatIsNotReachedIsNamed() throws Exception {
        int port = last.port();
        last.close();
        SshTarget gone = new SshTarget("alex", "127.0.0.1", port);
        SshConnectionException end = assertThrows(SshConnectionException.class, () -> SshConnection.open(gone, password("x"), one -> true,
                temp.resolve("known_hosts"), step -> { }, new Route(List.of(new Route.Hop(gate.target(), gateKey())))));
        assertEquals(Reason.UNREACHABLE, end.reason());
        assertNull(end.at());
        assertTrue(end.getMessage().contains("127.0.0.1:" + port), end.getMessage());

        SshConnectionException hop = assertThrows(SshConnectionException.class,
                () -> open(inner, "inner word", new Route.Hop(gone, password("x"))));
        assertEquals(gone, hop.at());
        assertEquals(SshConnectionException.Met.REFUSAL, hop.met());

        SshConnectionException second = assertThrows(SshConnectionException.class,
                () -> open(inner, "inner word", new Route.Hop(gate.target(), gateKey()), new Route.Hop(gone, password("x"))));
        assertEquals(gone, second.at());
    }

    @Test
    void aBastionThatIsNotTrustedStopsEverything() {
        SshConnectionException refused = assertThrows(SshConnectionException.class, () -> SshConnection.open(inner.target(),
                password("inner word"), one -> false, temp.resolve("known_hosts"), step -> { },
                new Route(List.of(new Route.Hop(gate.target(), gateKey())))));
        assertEquals(Reason.HOST_KEY_REJECTED, refused.reason());
        assertEquals(gate.target(), refused.at());
        SshConnectionException second = assertThrows(SshConnectionException.class, () -> SshConnection.open(inner.target(),
                password("inner word"), one -> one.host().endsWith(":" + gate.port()), temp.resolve("known_hosts"), step -> { },
                new Route(List.of(new Route.Hop(gate.target(), gateKey())))));
        assertEquals(Reason.HOST_KEY_REJECTED, second.reason());
        assertNull(second.at());
        assertEquals(List.of(), inner.offered);
    }

    @Test
    void aKeyThatDoesNotOpenIsSaidBeforeAnythingIsReached() {
        SshConnectionException failure = assertThrows(SshConnectionException.class,
                () -> open(inner, "inner word", new Route.Hop(gate.target(), new SshCredentials.KeyFile(temp.resolve("none"), new char[0]))));
        assertEquals(Reason.KEY_UNREADABLE, failure.reason());
        assertEquals(gate.target(), failure.at());
        assertEquals(List.of(), prompted);
    }

    @Test
    void whatWasTypedIsWiped() throws Exception {
        char[] word = "inner word".toCharArray();
        try (SshConnection open = open(last, "last word", new Route.Hop(gate.target(), gateKey()),
                new Route.Hop(inner.target(), new SshCredentials.Password(word)))) {
            assertTrue(open.isConnected());
        }
        assertFalse(new String(word).contains("inner"), new String(word));
    }
}
