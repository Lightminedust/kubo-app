package com.kubo.connection.ssh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.kubo.command.CommandService;
import com.kubo.model.network.NetworkMap;
import com.kubo.network.NetworkService;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The map of the network and the editor of the networks read with the same service, which keeps things from one reading to the next. */
@Timeout(60)
class OneReadingIntegrationTest {

    @TempDir
    Path temp;

    private TestServer server;
    private final ExecutorService hands = Executors.newFixedThreadPool(3);

    @BeforeEach
    void startServer() throws Exception {
        server = new TestServer(temp.resolve("host.ser"), 0, null);
    }

    @AfterEach
    void stopServer() throws Exception {
        hands.shutdownNow();
        server.close();
    }

    /** What the server was sent while this went on. */
    private List<String> sent(Consumer<NetworkService> work) throws Exception {
        try (SshConnection connection = SshConnection.open(server.target(), new SshCredentials.Password(TestServer.PASSWORD.toCharArray()),
                hostKey -> true, temp.resolve("known_hosts"))) {
            TestServer.forgetReceived();
            work.accept(new NetworkService(connection, new CommandService(), null, null));
            return TestServer.received();
        }
    }

    private List<NetworkMap> together(List<java.util.function.Supplier<NetworkMap>> readings) {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<NetworkMap>> out = new ArrayList<>();
        for (var reading : readings) {
            out.add(hands.submit(() -> {
                start.await();
                return reading.get();
            }));
        }
        start.countDown();
        List<NetworkMap> maps = new ArrayList<>();
        for (Future<NetworkMap> one : out) {
            try {
                maps.add(one.get());
            } catch (Exception broken) {
                throw new AssertionError(broken);
            }
        }
        return maps;
    }

    @Test
    @DisplayName("two readings asked together are made one after the other")
    void oneAtATime() throws Exception {
        List<String> apart = sent(service -> {
            service.read();
            service.read();
        });
        assertFalse(apart.isEmpty());

        assertEquals(apart, sent(service -> together(List.of(service::read, service::read))));
    }

    @Test
    @DisplayName("a screen that opens while the network is being read takes that reading")
    void sharedWhenJustRead() throws Exception {
        List<String> once = sent(NetworkService::read);
        Duration just = Duration.ofSeconds(30);

        assertEquals(once, sent(service -> {
            List<NetworkMap> maps = together(List.of(() -> service.recent(just), () -> service.recent(just)));
            assertSame(maps.get(0), maps.get(1));
            assertSame(maps.get(0), service.recent(just));
        }));
    }

    @Test
    @DisplayName("what is forgotten is asked again, even what was read a moment ago")
    void forgottenIsAskedAgain() throws Exception {
        List<String> once = sent(NetworkService::read);
        List<String> twice = new ArrayList<>(once);
        twice.addAll(once);
        // The address this session comes from never changes: asked last, and once.
        twice.remove(twice.size() - 1);

        assertEquals(twice, sent(service -> {
            NetworkMap first = service.recent(Duration.ofSeconds(30));
            service.forget();
            assertNotSame(first, service.recent(Duration.ofSeconds(30)));
        }));
    }
}
