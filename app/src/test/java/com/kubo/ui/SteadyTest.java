package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import javafx.application.Platform;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

class SteadyTest {

    /** A panel pressed by the test. */
    private static final class Panel extends Region {
        void press(boolean down) {
            setPressed(down);
        }
    }

    private final List<String> drawn = new ArrayList<>();
    private final Panel panel = new Panel();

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
            try {
                work.run();
                done.complete(null);
            } catch (Throwable failed) {
                done.completeExceptionally(failed);
            }
        });
        done.get(10, TimeUnit.SECONDS);
    }

    private void draw(String what) {
        if (!Steady.waits(() -> draw(what), panel)) {
            drawn.add(what);
        }
    }

    @Test
    void aPanelIsNotTakenAwayUnderTheFinger() throws Exception {
        fx(() -> {
            draw("first");
            panel.press(true);
            draw("second");
            draw("third");
            assertEquals(List.of("first"), drawn);
            panel.press(false);
            assertEquals(List.of("first"), drawn, "the click is heard before anything moves");
        });
        fx(() -> { });
        assertEquals(List.of("first", "third"), drawn, "only the last one asked is drawn");
        fx(() -> {
            draw("fourth");
            assertEquals("fourth", drawn.get(2));
        });
    }

    @Test
    void aFingerThatStaysDoesNotHoldItForever() throws Exception {
        fx(() -> {
            panel.press(true);
            draw("late");
            assertTrue(drawn.isEmpty());
        });
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (drawn.isEmpty() && System.nanoTime() < end) {
            Thread.sleep(50);
            fx(() -> { });
        }
        assertEquals(List.of("late"), drawn);
        fx(() -> assertFalse(panel.getProperties().containsKey("kubo-steady")));
    }
}
