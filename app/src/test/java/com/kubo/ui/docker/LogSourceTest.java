package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.docker.DockerService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** A day of several logs is counted one after the other: not after its screen was closed, and never told as empty when it got no answer. */
class LogSourceTest {

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final ExecutorService aside = Executors.newSingleThreadExecutor();

    @BeforeAll
    static void toolkit() {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "a build machine without a screen");
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException already) {
            // Another test started it.
        }
    }

    private static <T> T fx(java.util.concurrent.Callable<T> work) throws Exception {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(work.call());
            } catch (Exception e) {
                done.completeExceptionally(e);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }

    private LogSource source(Function<String, CommandEntry> server) {
        ServerConnection connection = (ServerConnection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ServerConnection.class},
                (proxy, method, given) -> {
                    if (!method.getName().equals("exec")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    asked.add((String) given[0]);
                    return server.apply((String) given[0]);
                });
        return new LogSource(new DockerService(connection, new CommandService(), new Privilege(RootAccess.NONE)), read -> { }, aside, () -> { });
    }

    private static CommandEntry unanswered(String why) {
        return new CommandEntry(Instant.now(), "docker logs", false, CommandEntry.NOT_RUN, "", why, Duration.ZERO);
    }

    private static LogSource.Whose three() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("a1", "api");
        names.put("b2", "worker");
        names.put("c3", "cache");
        return new LogSource.Whose("shop", "shop", names);
    }

    @Test
    void closedWhileItCountsItAsksForNothingMore() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        LogSource source = source(command -> {
            begun.countDown();
            try {
                Thread.sleep(20_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return unanswered("Interrupted");
        });
        fx(() -> {
            source.look(three());
            return null;
        });
        assertTrue(begun.await(10, TimeUnit.SECONDS));
        aside.shutdownNow();
        assertTrue(aside.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(1, asked.size());
    }

    @Test
    void aDayThatWasNotCountedIsNotAnEmptyOne() throws Exception {
        LogSource source = source(command -> unanswered("no complete answer within 40 s"));
        assertNull(fx(() -> {
            source.look(three());
            return source.uncounted();
        }), "it is being counted");
        aside.shutdown();
        assertTrue(aside.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(3, asked.size());
        assertNull(fx(source::digest));
        assertEquals("no complete answer within 40 s", fx(source::uncounted));
        assertTrue(fx(source::echoes).isEmpty());
    }

    @Test
    void whatWasCountedBeforeStays() throws Exception {
        LogSource source = source(command -> unanswered("no complete answer within 40 s"));
        com.kubo.model.docker.LogDigest day = new com.kubo.model.docker.LogDigest(Instant.EPOCH, Instant.EPOCH, 12, 1, List.of(), List.of(), "");
        fx(() -> {
            source.fill(three(), List.of(), Map.of("a1", day), null);
            source.count(true);
            return null;
        });
        aside.shutdown();
        assertTrue(aside.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(3, asked.size());
        assertNotNull(fx(source::digest));
        assertEquals(12, fx(source::digest).lines());
    }
}
