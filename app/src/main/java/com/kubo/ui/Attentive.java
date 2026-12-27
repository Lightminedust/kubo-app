package com.kubo.ui;

import com.kubo.command.Attention;
import com.kubo.command.Pace;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import javafx.scene.Node;
import javafx.stage.Stage;

import java.util.Objects;

/**
 * Ties a window to a screen name, so {@link Attention} knows which screen the operator is on.
 *
 * <p>Kept apart from {@link Attention} itself so the rule stays a plain piece of logic with no window in it.
 */
public final class Attentive {

    private static final String BOUND = "kubo.attention.scope";
    private static final String RESUME = "kubo.attention.resume";
    /** Set on a window that was behind another when its line came back: it reads again once in front. */
    private static final String BACK = "kubo.attention.back";

    private Attentive() {
    }

    public static void bind(Stage stage, String scope) {
        bind(stage, scope, () -> { });
    }

    /**
     * Whether this window is the one in front. A window tied to no screen (the connection screen, a preview, a
     * dialog of its own) always is: nothing ever asks it to wait.
     */
    public static boolean inFront(javafx.stage.Window window) {
        Object scope = window == null ? null : window.getProperties().get(BOUND);
        return !(scope instanceof String name) || Attention.holds(name);
    }

    /** Whether the window this node is in is the one in front; true for a node in no window. */
    public static boolean inFront(javafx.scene.Node node) {
        javafx.scene.Scene scene = node.getScene();
        return inFront(scene == null ? null : scene.getWindow());
    }

    /**
     * @param onResume runs when this window comes back to the front after another one had it, so the screen can
     *                 catch up on what it did not read while it was behind
     */
    public static void bind(Stage stage, String scope, Runnable onResume) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(onResume, "onResume");
        stage.getProperties().put(RESUME, onResume);
        // A window may be shown, hidden and shown again; it is bound once and keeps its listeners.
        if (stage.getProperties().put(BOUND, scope) != null) {
            Attention.claim(scope);
            return;
        }
        stage.focusedProperty().addListener((observable, before, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                front(stage);
            }
        });
        stage.showingProperty().addListener((observable, before, showing) -> {
            if (Boolean.TRUE.equals(showing)) {
                Attention.claim(scope);
            } else if (scope.equals(Attention.active())) {
                // Closed, and it was the one in front. Left as it was, every other screen would wait for a window
                // that no longer exists. Nobody holds it now, so they all read until the next one is focused.
                Attention.claim("");
            }
        });
        if (stage.isShowing()) {
            Attention.claim(scope);
        }
    }

    /** How often this screen reads its server again by itself; the time its line was away does not count. */
    public static Pace pace(Node screen) {
        return new Pace(since -> {
            Server server = screen.getScene() == null ? null : Servers.of(screen.getScene().getWindow());
            return server != null && server.connection() != null && server.connection().brokeSince(since);
        });
    }

    /** This window is the one in front from now on: after another one had it, it catches up. */
    static void front(Stage stage) {
        if (!(stage.getProperties().get(BOUND) instanceof String scope)) {
            return;
        }
        boolean returning = !Attention.active().equals(scope);
        Attention.claim(scope);
        if (!returning) {
            return;
        }
        if (stage.getProperties().get(RESUME) instanceof Runnable resume) {
            resume.run();
        }
        if (stage.getProperties().remove(BACK) != null) {
            Missed.again(stage);
        }
    }

    /**
     * The line to the server this window shows was cut and is open again. The window in front reads again at once, with
     * what it could not read meanwhile; one that is behind does when it comes to the front.
     */
    static void lineBack(Stage stage) {
        if (!stage.isShowing() || !inFront(stage)) {
            stage.getProperties().put(BACK, true);
            return;
        }
        if (stage.getProperties().get(RESUME) instanceof Runnable resume) {
            resume.run();
        }
        Missed.again(stage);
    }
}
