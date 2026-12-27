package com.kubo.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.AuthorizedKey;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** The keys of a name, asked of a server of our own that answers as GitHub does. */
class GitHubKeysTest {

    private HttpServer server;
    private final List<String> asked = new ArrayList<>();
    private int status = 200;
    private String answer = "";

    @BeforeEach
    void open() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            asked.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("User-agent"));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            if (status == 302) {
                exchange.getResponseHeaders().add("Location", "/elsewhere");
            }
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void close() {
        server.stop(0);
    }

    private GitHubKeys keys() {
        return new GitHubKeys("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    private static String key(int seed) {
        byte[] blob = new byte[51];
        byte[] type = "ssh-ed25519".getBytes(StandardCharsets.US_ASCII);
        blob[3] = 11;
        System.arraycopy(type, 0, blob, 4, 11);
        blob[18] = 32;
        for (int i = 19; i < 51; i++) {
            blob[i] = (byte) (seed * 7 + i);
        }
        return "ssh-ed25519 " + Base64.getEncoder().encodeToString(blob);
    }

    @Test
    @DisplayName("each key is given once, called after who it belongs to")
    void theKeysOfAName() throws IOException {
        answer = key(1) + "\n" + key(2) + "\n" + key(1) + "\n";

        List<String> found = keys().of("nell-dev");

        assertEquals(List.of(key(1) + " nell-dev@github", key(2) + " nell-dev@github"), found);
        assertEquals("nell-dev@github", AuthorizedKey.parse(0, found.get(0)).label());
        assertTrue(asked.get(0).startsWith("/nell-dev.keys "), asked.get(0));
        assertFalse(asked.get(0).toLowerCase().contains("kubo"), "nothing of who asks goes with it");
    }

    @Test
    void aNameWithoutAKeyIsNoTrouble() throws IOException {
        assertEquals(List.of(), keys().of("nell"));
    }

    @Test
    @DisplayName("what is no key is never handed over: it would be written in authorized_keys")
    void onlyKeysAreTaken() throws IOException {
        answer = "<html>hello</html>\ncommand=\"/bin/sh\" " + key(3) + "\nssh-ed25519 notbase64!\n" + key(4) + " extra words\n";

        assertEquals(List.of(key(4) + " nell@github"), keys().of("nell"));
    }

    @Test
    void whatWentWrongIsSaid() {
        status = 404;
        assertTrue(assertThrows(IOException.class, () -> keys().of("nobody-at-all")).getMessage().contains("nobody-at-all"));
        status = 302;
        assertTrue(assertThrows(IOException.class, () -> keys().of("nell")).getMessage().contains("302"), "never followed elsewhere");
        server.stop(0);
        assertThrows(IOException.class, () -> keys().of("nell"));
    }

    @Test
    void aNameThatIsNoneIsNotAskedFor() {
        for (String name : List.of("", "-nell", "nell-", "a/b", "../x", "nell.keys", "a b", "x".repeat(40))) {
            assertFalse(GitHubKeys.validName(name), name);
            assertThrows(IOException.class, () -> keys().of(name));
        }
        assertTrue(GitHubKeys.validName("x".repeat(39)) && GitHubKeys.validName("a") && GitHubKeys.validName("Nell-2"));
        assertEquals(List.of(), asked);
    }
}
