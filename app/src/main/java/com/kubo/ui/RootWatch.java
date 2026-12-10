package com.kubo.ui;

import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Window;

import java.util.function.Consumer;

/**
 * Root as it stands on the server a piece of screen belongs to, found through its window.
 *
 * <p>Whatever was read before root came on was read as the connected user: a folder said "no access", a journal
 * said "needs root". Without reading it again the screen goes on saying so under a root-on button, which is the
 * one thing it must never do. Kubo may have several servers open: root on one says nothing about another, so each
 * window looks at its own.
 */
public final class RootWatch {

    private RootWatch() {
    }

    /**
     * The root state of the server this node belongs to, or null when it belongs to none: a part of a window that
     * shows another server, such as the second half of a split, says so itself; otherwise the window's server.
     */
    public static RootSession of(Node node) {
        for (Node up = node; up != null; up = up.getParent()) {
            if (up.hasProperties() && up.getProperties().get(Server.class) instanceof Server server) {
                return server.root();
            }
        }
        Scene scene = node == null ? null : node.getScene();
        Window window = scene == null ? null : scene.getWindow();
        Server server = Servers.of(window);
        return server == null ? null : server.root();
    }

    /** True while root is in force on the server this node's window belongs to. */
    public static boolean on(Node node) {
        RootSession root = of(node);
        return root != null && root.rootOn();
    }

    /**
     * Calls {@code onChange} each time root changes on this node's server while its window is showing. What the node
     * was first shown under is taken as read: only a change calls.
     */
    public static void attach(Node node, Runnable onChange) {
        boolean[] last = {on(node)};
        InvalidationListener placed = observable -> last[0] = on(node);
        node.sceneProperty().addListener(placed);
        node.sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null) {
                scene.windowProperty().addListener(placed);
            }
        });
        if (node.getScene() != null) {
            node.getScene().windowProperty().addListener(placed);
        }
        InvalidationListener changed = observable -> {
            // A window that was closed keeps its scene, but its workers are gone: nothing to read again.
            Scene scene = node.getScene();
            if (scene == null || scene.getWindow() == null || !scene.getWindow().isShowing()) {
                return;
            }
            boolean now = on(node);
            if (now == last[0]) {
                return;
            }
            last[0] = now;
            try {
                onChange.run();
            } catch (java.util.concurrent.RejectedExecutionException closing) {
                // The screen is closing while root changes: it has nothing left to show.
            }
        };
        hold(node, changed);
    }

    /**
     * Calls {@code onState} with root's state on this node's server as soon as the node is in a window, then each
     * time it changes: for a mark that shows it.
     */
    public static void follow(Node node, Consumer<Boolean> onState) {
        boolean[] last = {false};
        boolean[] told = {false};
        InvalidationListener check = observable -> {
            boolean now = on(node);
            if (!told[0] || now != last[0]) {
                told[0] = true;
                last[0] = now;
                onState.accept(now);
            }
        };
        node.sceneProperty().addListener(check);
        node.sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null) {
                scene.windowProperty().addListener(check);
            }
        });
        if (node.getScene() != null) {
            node.getScene().windowProperty().addListener(check);
        }
        hold(node, check);
        check.invalidated(null);
    }

    /** Listens to every root change for as long as the node lives, and no longer. */
    private static void hold(Node node, InvalidationListener listener) {
        @SuppressWarnings("unchecked")
        java.util.List<InvalidationListener> held = (java.util.List<InvalidationListener>) node.getProperties()
                .computeIfAbsent(RootWatch.class, key -> new java.util.ArrayList<InvalidationListener>());
        held.add(listener);
        RootSession.changes().addListener(new WeakInvalidationListener(listener));
    }
}
