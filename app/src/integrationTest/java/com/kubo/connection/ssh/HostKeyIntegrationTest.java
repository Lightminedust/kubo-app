package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnection.Answer;
import com.kubo.connection.ssh.SshConnection.Change;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether a server is the one it should be, by the files ssh keeps and by Kubo's own. */
class HostKeyIntegrationTest {

    @TempDir
    Path temp;
    private Path own;
    private Path theirs;
    private TestServer server;
    private final List<HostKey> asked = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        own = temp.resolve("kubo/known_hosts");
        theirs = Files.createDirectories(temp.resolve("ssh")).resolve("known_hosts");
        server = new TestServer(temp.resolve("host.ser"), 0, null);
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    private SshConnection open(Function<Change, Answer> onChange, Route route) throws SshConnectionException {
        return SshConnection.open(server.target(), new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), new SshConnection.HostKeyPrompt() {
            @Override
            public boolean trust(HostKey key) {
                asked.add(key);
                return true;
            }

            @Override
            public Answer changed(Change change) {
                changes.add(change);
                return onChange.apply(change);
            }
        }, new KnownHosts(own, theirs, List.of(), Clock.systemUTC()), step -> { }, route);
    }

    private SshConnection open(Answer answer) throws SshConnectionException {
        return open(change -> answer, Route.STRAIGHT);
    }

    private String name() {
        return "[127.0.0.1]:" + server.port();
    }

    private static String line(PublicKey key) {
        return org.apache.sshd.common.config.keys.PublicKeyEntry.toString(key);
    }

    private static KeyPair pair(String type) throws Exception {
        KeyPairGenerator maker = KeyPairGenerator.getInstance(type);
        maker.initialize(type.equals("RSA") ? 2048 : 256);
        return maker.generateKeyPair();
    }

    private String shows() throws Exception {
        asked.clear();
        try (SshConnection first = open(Answer.REFUSE)) {
            assertEquals(1, asked.size());
        }
        Files.delete(own);
        HostKey its = asked.remove(0);
        return its.algorithm() + " " + its.key();
    }

    @Test
    void aServerSshKnowsIsNotAskedAbout() throws Exception {
        Files.writeString(theirs, name() + " " + shows() + "\n");
        try (SshConnection connection = open(Answer.REFUSE)) {
            assertTrue(connection.isConnected());
        }
        assertEquals(List.of(), asked);
        assertFalse(Files.exists(own), "nothing to write: ssh knows it already");
    }

    @Test
    void aServerKnownAtItsUsualPortIsKnownAtAnotherByTheSameKey() throws Exception {
        String its = shows();
        Files.writeString(theirs, "127.0.0.1 " + its + "\n");
        open(Answer.REFUSE).close();
        assertEquals(List.of(), asked);

        Files.writeString(theirs, "127.0.0.1 " + line(pair("RSA").getPublic()) + "\n");
        open(Answer.REFUSE).close();
        assertEquals(1, asked.size(), "by another key, it is another machine: asked about, not refused");
        assertEquals(List.of(), changes);
    }

    @Test
    void anotherKeyThanTheOneSshKnowsIsRefusedBeforeThePassword() throws Exception {
        String before = name() + " " + line(pair("EC").getPublic()) + " mine\n";
        Files.writeString(theirs, before);
        SshConnectionException refused = assertThrows(SshConnectionException.class, () -> open(Answer.REFUSE));
        assertEquals(Reason.HOST_KEY_CHANGED, refused.reason());
        assertEquals(name(), refused.host());
        assertEquals(List.of(), server.offered, "no password is given to a machine nobody knows");
        assertEquals(before, Files.readString(theirs));
        assertFalse(Files.exists(own));
        Change change = changes.get(0);
        assertEquals(1, change.known().get(0).line());
        assertEquals(theirs, change.known().get(0).file());
        assertTrue(change.inSsh());
        assertEquals(refused.shown(), change.shown());
    }

    @Test
    void theNewKeyIsAcceptedForKuboOnly() throws Exception {
        String before = name() + " " + line(pair("EC").getPublic()) + "\n";
        Files.writeString(theirs, before);
        open(Answer.ACCEPT).close();
        assertEquals(before, Files.readString(theirs));
        assertTrue(Files.readString(own).startsWith(name() + " " + changes.get(0).shown().algorithm() + " " + changes.get(0).shown().key()
                + " kubo "));
        open(Answer.REFUSE).close();
        assertEquals(1, changes.size(), "it is not asked about again");
    }

    @Test
    void theNewKeyIsAcceptedEverywhere() throws Exception {
        Files.createDirectories(own.getParent());
        Files.writeString(own, name() + " " + line(pair("RSA").getPublic()) + "\n");
        String before = "# mine\n" + name() + " " + line(pair("EC").getPublic()) + " by hand\nother.example.com " + line(pair("RSA").getPublic())
                + "\n";
        Files.writeString(theirs, before);
        open(Answer.ACCEPT_EVERYWHERE).close();
        assertEquals(2, changes.get(0).known().size());
        String its = changes.get(0).shown().algorithm() + " " + changes.get(0).shown().key();
        List<String> lines = Files.readAllLines(theirs);
        assertEquals(List.of("# mine", name() + " " + its + " by hand"), lines.subList(0, 2));
        assertTrue(lines.get(2).startsWith("other.example.com "));
        assertEquals(before, Files.readString(theirs.resolveSibling("known_hosts.old")));
        Files.delete(own);
        open(Answer.REFUSE).close();
        assertEquals(1, changes.size(), "ssh's file alone says who it is");
    }

    @Test
    void aKeyThatWasGivenUpIsNeverAskedAbout() throws Exception {
        String its = shows();
        Files.writeString(theirs, name() + " " + its + "\n@revoked * " + its + "\n");
        SshConnectionException refused = assertThrows(SshConnectionException.class, () -> open(Answer.ACCEPT));
        assertEquals(Reason.HOST_KEY_REVOKED, refused.reason());
        assertTrue(refused.getMessage().contains("known_hosts:2"), refused.getMessage());
        assertEquals(List.of(), changes);
        assertEquals(List.of(), asked);
    }

    @Test
    void theAnswerMayComeAfterTheServerIsGone() throws Exception {
        server.patience(Duration.ofSeconds(1));
        Files.writeString(theirs, name() + " " + line(pair("EC").getPublic()) + "\n");
        try (SshConnection connection = open(change -> {
            try {
                // Longer than the server keeps its door open.
                Thread.sleep(6_000);
            } catch (InterruptedException e) {
                throw new IllegalStateException("whoever thinks is not hurried", e);
            }
            return Answer.ACCEPT;
        }, Route.STRAIGHT)) {
            assertTrue(connection.isConnected());
        }
        assertEquals(1, changes.size(), "asked once");
    }

    @Test
    void oneOnTheWayIsAskedAboutByItsOwnName() throws Exception {
        try (TestServer gate = new TestServer(temp.resolve("gate.ser"), 0, null)) {
            Files.writeString(theirs, "[127.0.0.1]:" + gate.port() + " " + line(pair("EC").getPublic()) + "\n");
            Route through = new Route(List.of(new Route.Hop(gate.target(), null)));
            SshConnectionException refused = assertThrows(SshConnectionException.class, () -> open(change -> Answer.REFUSE, through));
            assertEquals(Reason.HOST_KEY_CHANGED, refused.reason());
            assertEquals(gate.target(), refused.at());
            assertEquals(List.of(), gate.offered);
            open(change -> Answer.ACCEPT, new Route(List.of(new Route.Hop(gate.target(), null)))).close();
            assertEquals("[127.0.0.1]:" + gate.port(), changes.get(1).shown().host());
            assertEquals(name(), asked.get(0).host(), "the server itself was never seen");
        }
    }
}
