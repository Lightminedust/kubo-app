package com.kubo.ui.look;

import com.kubo.ui.Flow;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Which look a window wears: the one the user chose once it follows it, that of Kubo until then. */
public final class Worn {

    private static final Object PAINTER = "worn-painter";
    private static final Object TOLD = "worn-told";
    private static final Object RULES = "worn-rules";
    private static final Object ITSELF = "worn-itself";

    /** What is drawn or measured now is so in this look. On the thread of the windows only. */
    private static Style now = Style.KUBO;

    private Worn() {
    }

    /** What this holds is drawn with the colours and the letters of the look already: it is left as it is given. */
    public static <N extends Node> N itself(N node) {
        node.getProperties().put(ITSELF, true);
        return node;
    }

    /** The look of the window this is in. */
    public static Style in(Node node) {
        if (node == null || node.getScene() == null) {
            return Style.KUBO;
        }
        Style its = in(node.getScene());
        for (Node one = its.equals(Style.KUBO) ? null : node; one != null; one = one.getParent()) {
            if (one.hasProperties() && one.getProperties().containsKey(ITSELF)) {
                return Style.KUBO;
            }
        }
        return its;
    }

    public static Style in(Scene scene) {
        Scenery its = scenery(scene);
        return its == null ? Style.KUBO : its.style();
    }

    /** What the window of this stands in, null while it does not follow the look. */
    static Scenery scenery(Scene scene) {
        if (scene == null) {
            return null;
        }
        if (scene.getProperties().get(Scenery.class) instanceof Scenery its) {
            return its;
        }
        // What comes up over a window wears what the window does.
        return scene.getWindow() instanceof PopupWindow over && over.getOwnerWindow() instanceof Window owner && owner.getScene() != scene ? scenery(owner.getScene()) : null;
    }

    /** The look this canvas is drawn in: one that is in no window is for what is drawn meanwhile. */
    static Style drawing(Canvas canvas) {
        return canvas.getScene() != null ? in(canvas) : now;
    }

    /** The letters these become where something is drawn now. */
    public static Font letters(Font font) {
        return now.letters().instead(font);
    }

    /** Whether what is drawn now has the letters of Kubo itself. */
    public static boolean plain() {
        return now.letters() == Letters.CONSOLE;
    }

    /** Whether the lines drawn now only turn at right angles. */
    public static boolean square() {
        return Hand.square(now);
    }

    /** A colour laid over the ground with this strength. Panes of glass show what is behind them instead of a ground. */
    public static Color over(Color colour, double strength) {
        return now.frame() == Style.Frame.PANE ? Flow.WELL.interpolate(colour, strength) : colour.deriveColor(0, 1, 1, strength);
    }

    /** Draws or lays out something as its window has it: its letters are measured in those of the look. */
    public static void as(Node node, Runnable work) {
        Style before = now;
        now = in(node);
        try {
            work.run();
        } finally {
            now = before;
        }
    }

    /** Works something out as it will be drawn there: how wide its words are, for example. */
    public static <T> T as(Node node, Supplier<T> work) {
        Style before = now;
        now = in(node);
        try {
            return work.get();
        } finally {
            now = before;
        }
    }

    /**
     * A small picture that is drawn once: again when it comes into a window that wears another look, and when this look changes.
     *
     * @param painter draws it from nothing
     */
    public static <C extends Canvas> C still(C canvas, Consumer<Brush> painter) {
        canvas.getProperties().put(PAINTER, painter);
        Style before = now;
        now = Style.KUBO;
        painter.accept(Brush.of(canvas));
        now = before;
        canvas.sceneProperty().addListener((observable, was, scene) -> {
            if (scene != null && !in(canvas).equals(in(was))) {
                again(canvas);
            }
        });
        return canvas;
    }

    @SuppressWarnings("unchecked")
    private static void again(Canvas canvas) {
        if (canvas.hasProperties() && canvas.getProperties().get(PAINTER) instanceof Consumer<?> painter) {
            canvas.getGraphicsContext2D().clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
            as(canvas, () -> ((Consumer<Brush>) painter).accept(Brush.of(canvas)));
        }
    }

    /** Told the look of the window this is in, now and each time it is another one. */
    @SuppressWarnings("unchecked")
    public static void follow(Node node, Consumer<Style> told) {
        ((List<Consumer<Style>>) node.getProperties().computeIfAbsent(TOLD, key -> new ArrayList<>())).add(told);
        told.accept(in(node));
        node.sceneProperty().addListener((observable, was, scene) -> {
            if (scene != null) {
                told.accept(in(node));
            }
        });
    }

    /** Rules of a style sheet for this one alone, in the colours of Kubo: it has them in those of the look of its window. */
    public static void style(Node node, String rules) {
        boolean first = !node.getProperties().containsKey(RULES);
        node.getProperties().put(RULES, rules);
        styled(node, node.getScene());
        if (first) {
            node.sceneProperty().addListener((observable, was, scene) -> {
                if (scene != null) {
                    styled(node, scene);
                }
            });
        }
    }

    private static void styled(Node node, Scene scene) {
        if (node.getProperties().get(RULES) instanceof String rules) {
            node.setStyle(Sheets.alone(rules, scene == null ? Style.KUBO : in(node)));
        }
    }

    /** The look changed: everything under this is drawn again. */
    @SuppressWarnings("unchecked")
    static void redraw(Node node) {
        if (node.hasProperties()) {
            if (node.getProperties().get(TOLD) instanceof List<?> all) {
                ((List<Consumer<Style>>) all).forEach(told -> told.accept(in(node)));
            }
            styled(node, node.getScene());
        }
        if (node instanceof Canvas canvas) {
            again(canvas);
        }
        if (node instanceof Region region) {
            region.requestLayout();
        }
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(Worn::redraw);
        } else if (node instanceof SubScene scene) {
            redraw(scene.getRoot());
        }
    }
}
