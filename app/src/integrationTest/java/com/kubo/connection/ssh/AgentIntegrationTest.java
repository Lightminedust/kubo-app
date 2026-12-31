package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnection.Step;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.keys.KeyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Signing in with a key an agent holds: Kubo never has it, asks for one signature, and says what went wrong. */
class AgentIntegrationTest {

    @TempDir
    Path temp;
    private KeyPair right;
    private TestServer server;
    private FakeAgent agent;
    private final List<SshConnection.HostKey> prompted = new ArrayList<>();
    private final List<Step> steps = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        KeyPairGenerator makes = KeyPairGenerator.getInstance("RSA");
        makes.initialize(2048);
        right = makes.generateKeyPair();
        server = new TestServer(temp.resolve("host.ser"), 0, right.getPublic());
        agent = new FakeAgent(temp.resolve("a.sock"));
        agent.keys.put("old laptop", makes.generateKeyPair());
        agent.keys.put("alex@workstation", right);
        agent.keys.put("backup", makes.generateKeyPair());
    }

    @AfterEach
    void stop() throws Exception {
        agent.close();
        server.close();
    }

    private SshConnection open(String key) throws SshConnectionException {
        return SshConnection.open(server.target(), new SshCredentials.Agent(key, () -> List.of(agent.door)), hostKey -> prompted.add(hostKey),
                temp.resolve("known_hosts"), steps::add);
    }

    @Test
    void asksForOneSignatureWhateverItHolds() throws Exception {
        try (SshConnection connection = open("")) {
            assertEquals("hello\n", connection.exec("echo hello").output());
            assertEquals(List.of("alex@workstation"), agent.signed, "the keys the server does not know are not signed with");
            assertEquals("alex@workstation", connection.agentKey().orElseThrow().comment());
            assertEquals(SshConnection.fingerprint(right.getPublic()), connection.keyFingerprint().orElseThrow());
            assertTrue(connection.keySecret().isEmpty(), "nothing secret of the key ever reaches Kubo");
            assertEquals(List.of(Step.READING_THE_KEY, Step.REACHING_THE_SERVER, Step.AUTHENTICATING, Step.AGENT_SIGNING), steps);
        }
    }

    @Test
    void onlyTheChosenKeyIsOffered() throws Exception {
        try (SshConnection connection = open(SshConnection.fingerprint(right.getPublic()))) {
            assertTrue(connection.isConnected());
        }
        KeyAgent.Held other = agent.door.keys(Duration.ofSeconds(5)).get(0);
        SshConnectionException failure = assertThrows(SshConnectionException.class, () -> open(other.fingerprint()));
        assertEquals(Reason.AUTH_FAILED, failure.reason());
        assertTrue(failure.getMessage().contains("publickey"), failure.getMessage());
        assertEquals(1, agent.signed.size());
    }

    @Test
    void waitsForWhoeverHasToSayYes() throws Exception {
        agent.thinksMs = 1_500;
        try (SshConnection connection = open("")) {
            assertTrue(connection.isConnected());
        }
    }

    @Test
    void aRefusalIsNotAWrongKey() {
        agent.refuses = true;
        SshConnectionException failure = assertThrows(SshConnectionException.class, () -> open(""));
        assertEquals(Reason.AGENT_REFUSED, failure.reason());
        assertTrue(failure.getMessage().contains("alex@workstation"), failure.getMessage());
        assertEquals(1, agent.signed.size(), "nobody is asked twice");
    }

    @Test
    void withoutAnAgentTheNetworkIsNotTouched() throws Exception {
        String gone = SshConnection.fingerprint(right.getPublic());
        agent.keys.remove("alex@workstation");
        assertEquals(Reason.AGENT_WITHOUT_KEY, assertThrows(SshConnectionException.class, () -> open(gone)).reason());
        agent.keys.clear();
        assertEquals(Reason.AGENT_WITHOUT_KEY, assertThrows(SshConnectionException.class, () -> open("")).reason());
        agent.close();
        assertEquals(Reason.AGENT_WITHOUT_KEY, assertThrows(SshConnectionException.class, () -> open("")).reason());
        assertTrue(prompted.isEmpty());
    }

    @Test
    void aLineThatBreaksIsOpenedAgainWithTheSameKey() throws Exception {
        try (SshConnection connection = open("")) {
            connection.keepOpen();
            int port = server.port();
            server.close();
            server = new TestServer(temp.resolve("host.ser"), port, right.getPublic());
            for (int i = 0; i < 200 && !(connection.brokeSince(java.time.Instant.EPOCH) && connection.isConnected()
                    && agent.signed.size() > 1); i++) {
                Thread.sleep(50);
            }
            assertEquals("back\n", connection.exec("echo back").output());
            assertEquals(List.of("alex@workstation", "alex@workstation"), agent.signed);
        }
    }

    @Test
    void oneWhoSaidNoIsNotAskedAgainWhenTheLineBreaks() throws Exception {
        try (SshConnection connection = open("")) {
            connection.keepOpen();
            agent.refuses = true;
            int port = server.port();
            server.close();
            server = new TestServer(temp.resolve("host.ser"), port, right.getPublic());
            for (int i = 0; i < 200 && connection.state().stage() != LineState.Stage.LOST; i++) {
                Thread.sleep(50);
            }
            assertEquals(LineState.Stage.LOST, connection.state().stage());
            assertEquals(2, agent.signed.size());
            assertTrue(connection.state().said().contains("alex@workstation"), connection.state().said());
        }
    }

    @Test
    void anAgentThatSaysNothingIsLeft() throws Exception {
        agent.thinksMs = 5_000;
        KeyAgent.Held one = agent.door.keys(Duration.ofSeconds(5)).get(1);
        long began = System.nanoTime();
        assertThrows(java.io.IOException.class, () -> agent.door.sign(one, new byte[8], 0, Duration.ofMillis(300)));
        assertTrue(System.nanoTime() - began < 2_000_000_000L);
        assertFalse(Files.exists(temp.resolve("known_hosts")));
    }
}
