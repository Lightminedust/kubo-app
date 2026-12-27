package com.kubo.ui;

import javafx.scene.Node;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the parts of a window could not read because the server did not answer. Once the line is back each of them is asked
 * again by itself, without a click: see {@link Attentive#lineBack}. A part that has left the window meanwhile is not.
 */
public final class Missed {

    private static final String KEY = "kubo.missed";

    private Missed() {
    }

    /**
     * @param part  what was not read: a screen, a card, a bar. Said twice of the same part, the last one counts
     * @param again reads it again
     */
    public static void in(Node part, Runnable again) {
        Window window = window(part);
        if (window != null) {
            parts(window).put(part, again);
        }
    }

    /** It was read since. */
    public static void over(Node part) {
        Window window = window(part);
        if (window != null) {
            parts(window).remove(part);
        }
    }

    /** Asks again, once, for everything this window could not read. */
    static void again(Window window) {
        Map<Node, Runnable> missed = new LinkedHashMap<>(parts(window));
        parts(window).clear();
        missed.forEach((part, again) -> {
            if (window(part) == window) {
                again.run();
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<Node, Runnable> parts(Window window) {
        return (Map<Node, Runnable>) window.getProperties().computeIfAbsent(KEY, key -> new LinkedHashMap<Node, Runnable>());
    }

    private static Window window(Node part) {
        return part.getScene() == null ? null : part.getScene().getWindow();
    }
}
