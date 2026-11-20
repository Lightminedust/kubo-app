package com.kubo.ui;

import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A tooltip made the first time the pointer comes over its node, not when the node is built.
 *
 * <p>Making a {@link Tooltip} costs about a millisecond on the FX thread, the one thread every Kubo window draws
 * on. A list built again on every reading paid that for each of its rows, hovered or not: the session journal of
 * the main screen spent 34 ms on its forty rows for every command any screen sent.
 *
 * <p>Asking again for the same node replaces what it will say. Only one handler is ever added to a node.
 */
public final class Tips {

    private static final String KEY = "kubo.tip";

    private static final EventHandler<MouseEvent> ENTERED = event -> {
        if (event.getSource() instanceof Node node && node.getProperties().get(KEY) instanceof Supplier<?> make) {
            Tooltip tip = (Tooltip) make.get();
            node.getProperties().put(KEY, tip);
            install(node, tip);
        }
    };

    private Tips() {
    }

    /** A plain tooltip saying {@code text}. */
    public static void later(Node node, String text) {
        Objects.requireNonNull(text, "text");
        later(node, () -> new Tooltip(text));
    }

    /**
     * @param make builds the tooltip, with whatever width, wrapping or delay it needs; called on the first hover
     */
    public static void later(Node node, Supplier<Tooltip> make) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(make, "make");
        Object before = node.getProperties().put(KEY, make);
        if (before == null) {
            node.addEventHandler(MouseEvent.MOUSE_ENTERED, ENTERED);
        } else if (before instanceof Tooltip made) {
            // Made from what the node said before; the next hover makes the new one.
            if (node instanceof Control control) {
                control.setTooltip(null);
            } else {
                Tooltip.uninstall(node, made);
            }
        }
    }

    private static void install(Node node, Tooltip tip) {
        if (node instanceof Control control) {
            control.setTooltip(tip);
        } else {
            Tooltip.install(node, tip);
        }
    }
}
