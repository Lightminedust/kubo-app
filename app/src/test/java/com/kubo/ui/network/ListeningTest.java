package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Between;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Listening goes on for as long as somebody looks, and no longer. */
class ListeningTest {

    private static final Between WEB = Between.visits(new Program(ServiceOwner.Kind.SYSTEM, "nginx", 0), 443);
    private static final Between BASE = Between.visits(new Program(ServiceOwner.Kind.SYSTEM, "postgres", 0), 5432);
    private static final Map<Between, Voice> HEARD = Map.of(WEB, new Voice(1, 1, List.of(), 0));

    @BeforeAll
    static void toolkit() {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "a build machine without a screen");
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException already) {
            // Another test started it.
        }
    }

    private static void fx(Runnable work) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            work.run();
            done.complete(null);
        });
        done.get(10, TimeUnit.SECONDS);
    }

    private final List<Collection<Between>> asked = new CopyOnWriteArrayList<>();
    private final Semaphore told = new Semaphore(0);
    private final AtomicBoolean seen = new AtomicBoolean(true);
    private final AtomicBoolean answers = new AtomicBoolean(true);
    private Listening listening;

    private void start() throws Exception {
        fx(() -> listening = new Listening(all -> {
            asked.add(all);
            return answers.get() ? HEARD : null;
        }, seen::get, heard -> told.release()));
    }

    @AfterEach
    void stop() throws Exception {
        if (listening != null) {
            fx(listening::stop);
        }
    }

    @Test
    void itAsksAtOnceAndAgainUntilNothingIsChosen() throws Exception {
        start();
        fx(() -> listening.to(List.of(WEB)));
        assertTrue(told.tryAcquire(2, 10, TimeUnit.SECONDS));
        fx(() -> listening.to(List.of(BASE)));
        assertTrue(told.tryAcquire(1, 10, TimeUnit.SECONDS));
        fx(() -> listening.to(List.of()));
        int before = asked.size();
        Thread.sleep(2600);
        assertEquals(before, asked.size(), "nobody looks at anything any more");
        assertEquals(Set.of(WEB), asked.get(0));
        assertEquals(Set.of(BASE), asked.get(before - 1));
    }

    @Test
    void theSameAgainIsNotANewQuestion() throws Exception {
        start();
        for (int i = 0; i < 5; i++) {
            fx(() -> listening.to(List.of(WEB, BASE)));
        }
        assertTrue(told.tryAcquire(1, 10, TimeUnit.SECONDS));
        assertEquals(1, asked.size());
    }

    @Test
    void nothingIsAskedWhileTheScreenIsBehindAnother() throws Exception {
        seen.set(false);
        start();
        fx(() -> listening.to(List.of(WEB)));
        Thread.sleep(300);
        assertEquals(0, asked.size());
        seen.set(true);
        assertTrue(told.tryAcquire(1, 10, TimeUnit.SECONDS), "it goes on when it is back in front");
    }

    @Test
    void aServerThatDoesNotAnswerIsLeftAlone() throws Exception {
        answers.set(false);
        start();
        fx(() -> listening.to(List.of(WEB)));
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (asked.size() < 3 && System.nanoTime() < end) {
            Thread.sleep(50);
        }
        Thread.sleep(2600);
        assertEquals(3, asked.size());
        assertEquals(0, told.availablePermits());
    }
}
