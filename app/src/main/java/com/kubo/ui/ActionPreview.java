package com.kubo.ui;

import com.kubo.i18n.Words;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;


/**
 * What an action is about to do, played in a few seconds before it is clicked: the thing stopping, the gap while
 * nothing answers, the thing coming back, what is gone and what is kept.
 *
 * <p>The same pieces as the other drawings, told over time instead of space: the units in the middle, requests
 * arriving on the left when the thing serves any, and along the bottom a line that fills as the action plays,
 * green while something answers and red while nothing does. "Restart" and "reload" read the same in a menu; here
 * one has a red stretch in its line and the other has none.
 *
 * <p>Shown over the button while the pointer rests on it ({@link #on}), and at the top of the card that asks before
 * an action that takes something away ({@link #picture}).
 */
public final class ActionPreview extends Flow {

    /** What the action does to the units, each one played its own way. */
    public enum Verb {
        START, STOP,
        /** Every unit down at once, then back. */
        RESTART,
        /** The units one after the other, each down then back. */
        RESTART_EACH,
        /** The units replaced one at a time while the others answer: no gap. */
        ROLL,
        /** The settings read again by the running process: nothing stops. */
        RELOAD,
        REMOVE,
        /** Removed, then made again by what manages it, as a pod is by its deployment. */
        RECREATE,
        SHUT_DOWN, FORCE_OFF, REBOOT,
        /** Started at the next boot, or no longer. */
        BOOT_ON, BOOT_OFF,
        /** From {@code units} to {@code to}. */
        SCALE
    }

    /**
     * @param units   how many there are now, 1 for a single container, service or machine
     * @param to      for {@link Verb#SCALE}, how many there will be
     * @param traffic true when the thing serves requests, drawn arriving from the left
     * @param running whether it runs now
     * @param kept    what stays after a removal, such as the image and the volumes of a container
     */
    public record Scene(Verb verb, String name, Glyph.Kind sign, int units, int to, boolean traffic,
                        boolean running, List<String> kept) {

        public Scene {
            Objects.requireNonNull(verb, "verb");
            name = name == null ? "" : name;
            sign = sign == null ? Glyph.Kind.BOX : sign;
            units = Math.max(1, units);
            to = Math.max(0, to);
            kept = kept == null ? List.of() : List.copyOf(kept);
        }

        public static Scene of(Verb verb, String name, Glyph.Kind sign) {
            return new Scene(verb, name, sign, 1, 1, false, true, List.of());
        }

        public Scene units(int count) {
            return new Scene(verb, name, sign, count, to, traffic, running, kept);
        }

        public Scene to(int count) {
            return new Scene(verb, name, sign, units, count, traffic, running, kept);
        }

        public Scene serving(boolean serves) {
            return new Scene(verb, name, sign, units, to, serves, running, kept);
        }

        public Scene running(boolean runs) {
            return new Scene(verb, name, sign, units, to, traffic, runs, kept);
        }

        public Scene keeping(List<String> stays) {
            return new Scene(verb, name, sign, units, to, traffic, running, stays);
        }
    }

    private enum Look { UP, MOVING, DOWN, GONE, ABSENT }

    private static final double PLAY = 3.4;
    private static final double HOLD = 1.0;
    private static final int SHOWN = 6;
    private static final Color UP = KuboCard.GREEN;
    private static final Color MOVING = KuboCard.AMBER;
    private static final Color DOWN = KuboCard.RED;

    private Scene scene;
    private double origin = -1;

    private ActionPreview(Scene scene, double height) {
        super(height);
        show(scene);
    }

    /** The preview for the top of a card, playing on its own. */
    public static ActionPreview picture(Scene scene) {
        return new ActionPreview(scene, 112);
    }

    private void show(Scene next) {
        scene = next;
        origin = -1;
        paint();
    }

    /** Only for the previews: the action stopped this far through, 0 to 1. */
    public void freezeAt(double share) {
        origin = 0;
        freeze(PLAY * share);
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (scene == null) {
            return;
        }
        if (origin < 0) {
            origin = t;
        }
        double into = (t - origin) % (PLAY + HOLD);
        double p = Math.min(1, into / PLAY);
        Verb verb = scene.verb();
        boolean boot = verb == Verb.BOOT_ON || verb == Verb.BOOT_OFF;
        int slots = Math.min(SHOWN, verb == Verb.SCALE ? Math.max(scene.units(), scene.to()) : scene.units());
        double keptWidth = scene.kept().isEmpty() ? 0 : 92;
        double left = scene.traffic() || boot ? 118 : 18;
        double right = w - 18 - keptWidth;
        double mid = boot ? h / 2 - 4 : h / 2 - 12;

        // The units, each in its state at this moment.
        Look[] looks = looks(slots, p);
        double gap = 8;
        double unitWidth = slots == 1 ? Math.min(150, right - left) : Math.min(46, (right - left - gap * (slots - 1))
                / slots);
        double unitHeight = slots == 1 ? 34 : 26;
        double first = left + (right - left - (unitWidth * slots + gap * (slots - 1))) / 2;
        // Several units sit a little lower, under the rail that shares the requests out.
        double unitTop = mid - unitHeight / 2 + (slots > 1 && scene.traffic() ? 7 : 0);
        boolean answering = false;
        boolean moving = false;
        for (Look look : looks) {
            answering |= look == Look.UP;
            moving |= look == Look.MOVING;
        }

        // Requests arriving, or the next boot.
        if (boot) {
            Color colour = verb == Verb.BOOT_ON ? UP : QUIET;
            sign(gc, Glyph.Kind.RESTART, 18, mid - 8, 16, MUTED);
            String bootWord = Words.context("action", "boot");
            text(gc, bootWord, 40, mid, MUTED);
            double start = 48 + bootWord.length() * 6.4;
            boolean through = verb == Verb.BOOT_ON ? p > 0.35 : p < 0.35;
            if (through) {
                path(gc, start, mid, first, mid, colour == QUIET ? UP : colour, true, t, 0);
            } else {
                proposed(gc, start, mid, first, mid, QUIET);
                stop(gc, first - 14, mid, DOWN);
            }
        } else if (scene.traffic()) {
            double railY = slots == 1 ? mid : unitTop - 12;
            sign(gc, Glyph.Kind.PULSE, 16, railY - 8, 16, MUTED);
            text(gc, Words.context("action", "requests"), 36, railY, MUTED);
            if (slots == 1) {
                boolean up = looks[0] == Look.UP;
                path(gc, 96, mid, first, mid, up ? UP : QUIET, up, t, 0);
                if (!up) {
                    stop(gc, first - 12, mid, DOWN);
                }
            } else {
                // A rail over the units and a drop into each one that answers.
                double last = first + (slots - 1) * (unitWidth + gap) + unitWidth / 2;
                path(gc, 96, railY, last, railY, answering ? UP : QUIET, answering, t, 0);
                for (int i = 0; i < slots; i++) {
                    double x = first + i * (unitWidth + gap) + unitWidth / 2;
                    boolean up = looks[i] == Look.UP;
                    if (looks[i] != Look.ABSENT) {
                        path(gc, x, railY, x, unitTop, up ? UP : QUIET, up, t, i / (double) slots);
                    }
                }
                if (!answering) {
                    stop(gc, 108, railY, DOWN);
                }
            }
        }

        for (int i = 0; i < slots; i++) {
            double x = first + i * (unitWidth + gap);
            unit(gc, x, unitTop, unitWidth, unitHeight, looks[i], slots == 1 ? scene.name() : "",
                    i == SHOWN - 1 && slots < Math.max(scene.units(), scene.to())
                            ? "+" + (Math.max(scene.units(), scene.to()) - SHOWN + 1) : "", t);
        }

        // A file going in, for a reload: the settings read again while it runs.
        if (verb == Verb.RELOAD && p > 0.18 && p < 0.5) {
            double k = (p - 0.18) / 0.32;
            double x = first - 40 + k * 40;
            sign(gc, Glyph.Kind.FILE, x, mid - unitHeight / 2 - 18 + k * 10, 12, KuboCard.CYAN);
        }

        // What stays.
        if (!scene.kept().isEmpty()) {
            double x = w - 18 - keptWidth + 14;
            double y = mid - (scene.kept().size() - 1) * 12;
            for (String stays : scene.kept()) {
                gc.setStroke(UP.deriveColor(0, 1, 1, p > 0.6 ? 0.9 : 0.4));
                gc.setLineWidth(1);
                gc.strokeRoundRect(x, y - 9, keptWidth - 14, 18, 6, 6);
                text(gc, fit(stays, keptWidth - 34, 6.4), x + 8, y, p > 0.6 ? TEXT : MUTED);
                if (p > 0.6) {
                    sign(gc, Glyph.Kind.CHECK, x + keptWidth - 30, y - 5, 10, UP);
                }
                y += 24;
            }
        }

        // The word for this moment, under the units.
        String word = word(verb, looks, p);
        double wordY = unitTop + unitHeight + 13;
        gc.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
        gc.setFont(SMALL);
        gc.setFill(answering && !moving ? UP : moving ? MOVING : looks[0] == Look.DOWN || looks[0] == Look.GONE
                || looks[0] == Look.ABSENT ? DOWN : MUTED);
        gc.fillText(word, (left + right) / 2, wordY);
        gc.setTextAlign(javafx.scene.text.TextAlignment.LEFT);

        // The line along the bottom, filled as far as the action has played.
        if (!boot) {
            int steps = 120;
            int reached = (int) Math.floor(p * steps);
            double y = h - 9;
            double from = 18;
            double length = w - 36;
            double step = length / steps;
            gc.setStroke(Color.web("#1e1e28"));
            gc.setLineWidth(2);
            gc.strokeLine(from, y, from + length, y);
            for (int i = 0; i < reached; i++) {
                gc.setStroke(answer(looks(slots, (i + 0.5) / steps)).deriveColor(0, 1, 1, 0.75));
                gc.strokeLine(from + i * step, y, from + (i + 1) * step, y);
            }
            gc.setFill(answer(looks));
            gc.fillOval(from + reached * step - 2.5, y - 2.5, 5, 5);
        }
    }

    /** One unit: a box, its state in its stroke and its dot. */
    private static void unit(GraphicsContext gc, double x, double y, double width, double height, Look look,
                             String name, String more, double t) {
        if (look == Look.ABSENT) {
            gc.setStroke(QUIET.deriveColor(0, 1, 1, 0.35));
            gc.setLineWidth(1);
            gc.setLineDashes(2, 4);
            gc.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 7, 7);
            gc.setLineDashes();
            return;
        }
        double blink = 0.55 + 0.45 * Math.sin(t * 9);
        Color colour = switch (look) {
            case UP -> UP;
            case MOVING -> MOVING;
            case DOWN -> QUIET;
            default -> DOWN;
        };
        gc.setFill(WELL);
        gc.fillRoundRect(x, y, width, height, 7, 7);
        gc.setStroke(look == Look.GONE ? colour.deriveColor(0, 1, 1, blink * 0.6) : colour);
        gc.setLineWidth(1);
        if (look == Look.DOWN || look == Look.GONE) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 7, 7);
        gc.setLineDashes();
        gc.setFill(look == Look.MOVING ? colour.deriveColor(0, 1, 1, blink) : look == Look.UP ? colour : QUIET);
        gc.fillOval(x + 7, y + height / 2 - 2.5, 5, 5);
        String words = !more.isEmpty() ? more : name;
        if (!words.isEmpty()) {
            text(gc, fit(words, width - 24, 6.4), x + 17, y + height / 2, look == Look.UP ? TEXT : MUTED);
        }
    }

    private Look[] looks(int slots, double p) {
        Look[] looks = new Look[slots];
        for (int i = 0; i < slots; i++) {
            looks[i] = look(scene.verb(), i, slots, p);
        }
        return looks;
    }

    /** Green while anything answers, amber while something is on its way, red while nothing does. */
    private static Color answer(Look[] looks) {
        boolean moving = false;
        for (Look look : looks) {
            if (look == Look.UP) {
                return UP;
            }
            moving |= look == Look.MOVING;
        }
        return moving ? MOVING : DOWN;
    }

    /** Where unit {@code i} of {@code n} stands at moment {@code p} of the action. */
    private Look look(Verb verb, int i, int n, double p) {
        Look before = scene.running() ? Look.UP : Look.DOWN;
        double start = 0.12 + i * (0.76 / n);
        double share = 0.76 / n;
        double q = (p - start) / share;
        return switch (verb) {
            case START -> p < 0.25 ? Look.DOWN : p < 0.5 ? Look.MOVING : Look.UP;
            case STOP -> p < 0.3 ? Look.UP : p < 0.5 ? Look.MOVING : Look.DOWN;
            case RESTART -> p < 0.22 ? Look.UP : p < 0.34 ? Look.MOVING : p < 0.56 ? Look.DOWN : p < 0.68
                    ? Look.MOVING : Look.UP;
            case RESTART_EACH -> q < 0 || q >= 1 ? Look.UP : q < 0.25 ? Look.MOVING : q < 0.65 ? Look.DOWN
                    : Look.MOVING;
            case ROLL -> q < 0 || q >= 1 ? Look.UP : Look.MOVING;
            case RELOAD -> p > 0.46 && p < 0.6 ? Look.MOVING : Look.UP;
            case REMOVE -> p < 0.25 ? before : p < 0.6 ? Look.GONE : Look.ABSENT;
            case RECREATE -> p < 0.22 ? Look.UP : p < 0.45 ? Look.GONE : p < 0.56 ? Look.ABSENT : p < 0.7
                    ? Look.MOVING : Look.UP;
            case SHUT_DOWN -> p < 0.2 ? Look.UP : p < 0.7 ? Look.MOVING : Look.DOWN;
            case FORCE_OFF -> p < 0.3 ? Look.UP : Look.DOWN;
            case REBOOT -> p < 0.18 ? Look.UP : p < 0.3 ? Look.MOVING : p < 0.62 ? Look.DOWN : p < 0.74
                    ? Look.MOVING : Look.UP;
            case BOOT_ON, BOOT_OFF -> before;
            case SCALE -> {
                int now = Math.min(SHOWN, scene.units());
                int then = Math.min(SHOWN, scene.to());
                double at = 0.2 + 0.6 * (then > now ? (i - now) / (double) Math.max(1, then - now)
                        : (now - 1 - i) / (double) Math.max(1, now - then));
                if (i < Math.min(now, then)) {
                    yield Look.UP;
                }
                if (then > now) {
                    yield p < at ? Look.ABSENT : p < at + 0.12 ? Look.MOVING : Look.UP;
                }
                yield p < at ? Look.UP : p < at + 0.12 ? Look.GONE : Look.ABSENT;
            }
        };
    }

    /** The state word under the units: what is happening at this moment, nothing more. */
    private String word(Verb verb, Look[] looks, double p) {
        Look first = looks[0];
        long up = java.util.Arrays.stream(looks).filter(look -> look == Look.UP).count();
        String running = Words.context("action", "running");
        return switch (verb) {
            case START -> first == Look.DOWN ? Words.context("action", "stopped") : first == Look.MOVING
                    ? Words.context("action", "starting") : running;
            case STOP -> first == Look.UP ? running : first == Look.MOVING ? Words.context("action", "stopping")
                    : Words.context("action", "stopped");
            case RESTART -> first == Look.UP ? running : first == Look.DOWN
                    ? Words.context("action", "nothing answers") : p < 0.5 ? Words.context("action", "stopping")
                    : Words.context("action", "starting");
            case REBOOT -> first == Look.UP ? running : first == Look.DOWN ? Words.context("action", "rebooting")
                    : p < 0.5 ? Words.context("action", "shutting down") : Words.context("action", "starting");
            case RESTART_EACH -> p < 0.12 || p > 0.88 ? running : Words.context("action", "one after the other");
            case ROLL -> p < 0.12 || p > 0.88 ? running : Words.context("action", "replaced one by one");
            case RELOAD -> first == Look.MOVING || (p > 0.18 && p < 0.46) ? Words.context("action", "reloading")
                    : running;
            case REMOVE -> p < 0.25 ? (scene.running() ? running : Words.context("action", "stopped")) : p < 0.6
                    ? Words.context("action", "deleting") : Words.context("action", "gone");
            case RECREATE -> first == Look.UP ? (p < 0.5 ? running : Words.context("action", "a new one"))
                    : first == Look.MOVING ? Words.context("action", "starting") : Words.context("action", "deleted");
            case SHUT_DOWN -> first == Look.UP ? running : first == Look.MOVING
                    ? Words.context("action", "shutting down") : Words.context("action", "off");
            case FORCE_OFF -> first == Look.UP ? running : Words.context("action", "cut");
            case BOOT_ON -> p < 0.35 ? Words.context("action", "not at boot") : Words.context("action", "at boot");
            case BOOT_OFF -> p < 0.35 ? Words.context("action", "at boot") : Words.context("action", "not at boot");
            case SCALE -> up + " / " + Math.max(scene.units(), scene.to());
        };
    }

    // Over a button

    private static Popup popup;
    private static ActionPreview shown;
    private static Node owner;
    private static final PauseTransition WAIT = new PauseTransition(Duration.millis(320));

    /**
     * Plays the scene over {@code trigger} while the pointer rests on it. The scene is asked for at that moment,
     * so it is drawn from what is on screen then. A disabled button gets no preview: it does nothing.
     */
    public static void on(Node trigger, Supplier<Scene> scene) {
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(scene, "scene");
        trigger.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            owner = trigger;
            WAIT.setOnFinished(done -> {
                if (owner == trigger && trigger.isHover() && !trigger.isDisabled()) {
                    Scene asked = scene.get();
                    if (asked != null) {
                        open(trigger, asked);
                    }
                }
            });
            WAIT.playFromStart();
        });
        trigger.addEventHandler(MouseEvent.MOUSE_EXITED, event -> close(trigger));
        trigger.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> close(trigger));
        trigger.sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                close(trigger);
            }
        });
    }

    private static void open(Node trigger, Scene scene) {
        if (trigger.getScene() == null || trigger.getScene().getWindow() == null) {
            return;
        }
        if (popup == null) {
            popup = new Popup();
            popup.setAutoHide(true);
            shown = new ActionPreview(scene, 112);
            shown.setPrefWidth(340);
            shown.setMinWidth(340);
            StackPane frame = new StackPane(shown);
            frame.setPadding(new Insets(4));
            frame.setStyle("-fx-background-color: #0b0b11; -fx-background-radius: 10; -fx-border-color: #2a2a36;"
                    + " -fx-border-radius: 10;");
            popup.getContent().add(frame);
        }
        shown.show(scene);
        Bounds bounds = trigger.localToScreen(trigger.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        double width = 350;
        double height = 122;
        double x = bounds.getMinX() + bounds.getWidth() / 2 - width / 2;
        double y = bounds.getMinY() - height - 8;
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getScreensForRectangle(bounds.getMinX(),
                bounds.getMinY(), 1, 1).stream().findFirst().orElse(javafx.stage.Screen.getPrimary())
                .getVisualBounds();
        if (y < screen.getMinY()) {
            y = bounds.getMaxY() + 8;
        }
        x = Math.max(screen.getMinX() + 4, Math.min(x, screen.getMaxX() - width - 4));
        popup.show(trigger.getScene().getWindow(), x, y);
    }

    private static void close(Node trigger) {
        if (owner != trigger) {
            return;
        }
        WAIT.stop();
        owner = null;
        if (popup != null) {
            popup.hide();
        }
    }
}
