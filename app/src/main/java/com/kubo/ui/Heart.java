package com.kubo.ui;

import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One thing that lives, drawn as a heart and the small circles it holds: on the left what gives it life, warm, on the
 * right what it is made of, cold. One hair-thin strand each, swaying a little while it runs, still once it is
 * stopped. A strand that holds nothing stops half way, on a cross; a circle with a limit fills round as the limit is
 * used.
 *
 * <p>Beside each circle two lines of words, what it is and its state, and what changes it is written after the state.
 */
public class Heart extends Flow {

    /** Whether a strand holds its circle. */
    public enum Hold {
        HOLDS,
        /** There, with nothing going through it. */
        QUIET,
        /** Stopped before it gets there. */
        BROKEN
    }

    /** What the heart does now. */
    public enum Beat { RUNS, STOPPED, FAILED }

    /** What gives life is warm, what it is made of is cold. */
    public static final Color ROSE = Color.web("#ff7ac6");
    public static final Color LILAC = Color.web("#b58cff");
    public static final Color BLUE = Color.web("#7c9cff");
    public static final Color ICE = Color.web("#62e6ff");

    /**
     * One circle and its words.
     *
     * @param share   how much of a limit is used, 0 to 1, or -1 when nothing limits it
     * @param verb    what a click on the word does, or null
     * @param act     told where on the screen the click was
     * @param preview played while the pointer rests on the verb, or null
     */
    public record Moon(Glyph.Kind sign, Color colour, String name, Color nameColour, String state, Color stateColour,
                       Hold hold, double share, String verb, Color verbColour, Consumer<double[]> act,
                       Supplier<ActionPreview.Scene> preview) {

        public static Moon of(Glyph.Kind sign, Color colour, String name, String state, Hold hold) {
            return new Moon(sign, colour, name, TEXT, state == null ? "" : state, MUTED, hold, -1, null, null, null,
                    null);
        }

        /** Its name and its state in another colour than the usual ones. */
        public Moon inked(Color ofName, Color ofState) {
            return new Moon(sign, colour, name, ofName, state, ofState, hold, share, verb, verbColour, act, preview);
        }

        public Moon filled(double ofLimit) {
            return new Moon(sign, colour, name, nameColour, state, stateColour, hold, ofLimit, verb, verbColour, act,
                    preview);
        }

        public Moon does(String word, Color ofWord, Consumer<double[]> click) {
            return new Moon(sign, colour, name, nameColour, state, stateColour, hold, share, word, ofWord, click,
                    preview);
        }

        public Moon does(String word, Color ofWord, Runnable click) {
            return does(word, ofWord, at -> click.run());
        }

        public Moon previewed(Supplier<ActionPreview.Scene> scene) {
            return new Moon(sign, colour, name, nameColour, state, stateColour, hold, share, verb, verbColour, act,
                    scene);
        }
    }

    private static final double ROW = 46;
    private static final double TOP = 8;
    private static final double RADIUS = 27;
    private static final double MOON = 12;
    /** How far from the heart the circles may stand, and how far from its circle the words start. */
    private static final double NEAREST = 60;
    private static final double FURTHEST = 118;
    private static final double WORDS = MOON + 9;
    private static final Color LINE = Color.web("#262633");
    private static final Color DARK = Color.web("#08080d");

    private record Hit(Moon moon, double x0, double y0, double x1, double y1) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private Glyph.Kind sign;
    private Beat beat = Beat.STOPPED;
    private List<Moon> lefts = List.of();
    private List<Moon> rights = List.of();
    private final List<Hit> hits = new ArrayList<>();
    /** Real nodes over the verbs that have a preview, so it plays as on any button. */
    private final List<Region> targets = new ArrayList<>();
    private final List<Moon> targetMoons = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;

    public Heart() {
        super(146);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null && hit.moon().act() != null) {
                hit.moon().act().accept(new double[]{event.getScreenX(), event.getScreenY()});
            }
        });
    }

    /** Nothing to draw. */
    public void clear() {
        sign = null;
        lefts = List.of();
        rights = List.of();
        paint();
    }

    public void show(Glyph.Kind sign, Beat beat, List<Moon> lefts, List<Moon> rights) {
        this.sign = sign;
        this.beat = beat;
        this.lefts = List.copyOf(lefts);
        this.rights = List.copyOf(rights);
        double height = TOP * 2 + ROW * Math.max(3, Math.max(lefts.size(), rights.size()));
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        if (sign == null) {
            place();
            return;
        }
        // The words keep the room they need; what is left is how far the circles stand from the heart.
        double leftRoom = widest(lefts);
        double rightRoom = widest(rights);
        double reach = (w - leftRoom - rightRoom - WORDS * 2 - 4) / 2;
        if (reach < NEAREST) {
            double over = (NEAREST - reach) * 2;
            double both = leftRoom + rightRoom;
            leftRoom -= over * leftRoom / both;
            rightRoom -= over * rightRoom / both;
            reach = NEAREST;
        }
        double spare = Math.max(0, reach - FURTHEST);
        reach = Math.min(FURTHEST, reach);
        double cx = 2 + spare + leftRoom + WORDS + reach;
        double cy = h / 2;
        for (int i = 0; i < lefts.size(); i++) {
            moon(gc, lefts.get(i), cx, cy, i, lefts.size(), reach, -1, leftRoom, t, w);
        }
        for (int i = 0; i < rights.size(); i++) {
            moon(gc, rights.get(i), cx, cy, i, rights.size(), reach, 1, rightRoom, t, w);
        }
        core(gc, cx, cy, t);
        place();
    }

    /** Puts the preview nodes over the verbs that have one. */
    private void place() {
        targetMoons.clear();
        int used = 0;
        for (Hit hit : hits) {
            if (hit.moon().preview() == null) {
                continue;
            }
            if (used == targets.size()) {
                Region target = new Region();
                int index = used;
                target.setManaged(false);
                target.setCursor(Cursor.HAND);
                ActionPreview.on(target, () -> index < targetMoons.size() ? targetMoons.get(index).preview().get()
                        : null);
                targets.add(target);
                getChildren().add(target);
            }
            targetMoons.add(hit.moon());
            targets.get(used).resizeRelocate(hit.x0(), hit.y0(), hit.x1() - hit.x0(), hit.y1() - hit.y0());
            used++;
        }
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).isVisible() != (i < used)) {
                targets.get(i).setVisible(i < used);
            }
        }
    }

    private void moon(GraphicsContext gc, Moon moon, double cx, double cy, int index, int count, double reach,
                      double side, double room, double t, double w) {
        double y = cy + (index - (count - 1) / 2.0) * ROW;
        // On the rim of an ellipse: the one in the middle stands the furthest.
        double lean = (y - cy) / (ROW * 2.4);
        double x = cx + side * reach * Math.sqrt(Math.max(0.2, 1 - lean * lean));
        boolean hot = pointerY >= 0 && Math.abs(pointerY - y) <= ROW / 2 && (side < 0 ? pointerX < cx - RADIUS
                : pointerX > cx + RADIUS);
        strand(gc, moon, cx, cy, x, y, side, index, hot, t);

        boolean broken = moon.hold() == Hold.BROKEN;
        boolean quiet = moon.hold() == Hold.QUIET;
        Color colour = quiet ? QUIET : moon.colour();
        gc.setFill(DARK);
        gc.fillOval(x - MOON, y - MOON, MOON * 2, MOON * 2);
        gc.setLineWidth(1);
        gc.setStroke(colour.deriveColor(0, 1, 1, moon.share() >= 0 ? 0.25 : hot ? 1 : broken || quiet ? 0.5 : 0.75));
        if (broken) {
            gc.setLineDashes(2, 3);
        }
        gc.strokeOval(x - MOON + 0.5, y - MOON + 0.5, MOON * 2 - 1, MOON * 2 - 1);
        gc.setLineDashes();
        if (moon.share() >= 0) {
            // Round it, as much of the limit as is used; the notch on top is the limit.
            gc.setStroke(moon.share() > 0.9 ? KuboCard.RED : moon.share() > 0.7 ? KuboCard.AMBER : colour);
            if (moon.share() > 0) {
                gc.strokeArc(x - MOON + 0.5, y - MOON + 0.5, MOON * 2 - 1, MOON * 2 - 1, 90,
                        -360 * Math.max(0.03, Math.min(1, moon.share())), ArcType.OPEN);
            }
            gc.setStroke(MUTED);
            gc.strokeLine(x, y - MOON - 3, x, y - MOON + 2);
        }
        sign(gc, moon.sign(), x - 5.5, y - 5.5, 11, broken && colour == MUTED ? QUIET : colour);
        double edge = x + side * WORDS;
        words(gc, moon, edge, y, side < 0 ? Math.min(room, edge - 2) : Math.min(room, w - edge - 2), side < 0);
    }

    /** The one strand from the heart to a circle; one that holds nothing stops half way. */
    private void strand(GraphicsContext gc, Moon moon, double cx, double cy, double x, double y, double side,
                        int index, boolean hot, double t) {
        boolean broken = moon.hold() == Hold.BROKEN;
        boolean quiet = moon.hold() == Hold.QUIET;
        double sway = beat == Beat.RUNS && !broken && !quiet
                ? Math.sin(t * 0.7 + index * 1.7 + (side > 0 ? 2.1 : 0)) * 3 : 0;
        double distance = Math.hypot(x - cx, y - cy);
        double towards = Math.atan2(y - cy, x - cx);
        double bend = (index % 2 == 0 ? -1 : 1) * side * Math.min(10, distance * 0.1);
        double x1 = cx + Math.cos(towards) * RADIUS;
        double y1 = cy + Math.sin(towards) * RADIUS;
        double cx1 = cx + Math.cos(towards) * (RADIUS + distance * 0.34);
        double cy1 = cy + Math.sin(towards) * (RADIUS + distance * 0.34) + bend + sway;
        double cx2 = x - side * distance * 0.42;
        double cy2 = y - bend * 0.5 - sway;
        double x2 = x - side * MOON;
        Color far = broken || quiet ? QUIET : moon.colour();
        Color near = broken || quiet ? QUIET : beat == Beat.FAILED ? KuboCard.RED : beat == Beat.STOPPED ? QUIET
                : side < 0 ? LILAC : BLUE;
        gc.setStroke(new LinearGradient(cx, cy, x, y, false, CycleMethod.NO_CYCLE, new Stop(0, near),
                new Stop(1, far)));
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineWidth(1);
        gc.setGlobalAlpha(broken || quiet ? hot ? 0.9 : 0.6 : hot ? 1 : 0.75);
        gc.beginPath();
        gc.moveTo(x1, y1);
        if (!broken) {
            gc.bezierCurveTo(cx1, cy1, cx2, cy2, x2, y);
            gc.stroke();
            gc.setGlobalAlpha(1);
            return;
        }
        // Up to a little before the middle, where the cross stands.
        double end = Math.max(0.1, 0.5 - 8 / Math.max(16, Math.abs(x2 - x1)));
        for (int step = 1; step <= 16; step++) {
            double[] at = along(end * step / 16, x1, y1, cx1, cy1, cx2, cy2, x2, y);
            gc.lineTo(at[0], at[1]);
        }
        gc.stroke();
        gc.setGlobalAlpha(1);
        double[] middle = along(0.5, x1, y1, cx1, cy1, cx2, cy2, x2, y);
        stop(gc, middle[0], middle[1], moon.colour() == MUTED ? QUIET : moon.colour());
    }

    /** A point of a curve, {@code k} from its start to its end. */
    private static double[] along(double k, double x1, double y1, double cx1, double cy1, double cx2, double cy2,
                                  double x2, double y2) {
        double u = 1 - k;
        return new double[]{u * u * u * x1 + 3 * u * u * k * cx1 + 3 * u * k * k * cx2 + k * k * k * x2,
            u * u * u * y1 + 3 * u * u * k * cy1 + 3 * u * k * k * cy2 + k * k * k * y2};
    }

    /** The heart: two thin rings, warm on the side that gives it life, cold on the other. */
    private void core(GraphicsContext gc, double cx, double cy, double t) {
        boolean up = beat == Beat.RUNS;
        boolean failed = beat == Beat.FAILED;
        Color left = up ? ROSE : failed ? KuboCard.RED : QUIET;
        Color right = up ? ICE : failed ? KuboCard.RED : QUIET;
        LinearGradient ring = new LinearGradient(cx - RADIUS, cy, cx + RADIUS, cy, false, CycleMethod.NO_CYCLE,
                new Stop(0, left), new Stop(0.45, up ? LILAC : left), new Stop(0.6, up ? BLUE : right),
                new Stop(1, right));
        gc.setFill(DARK);
        gc.fillOval(cx - RADIUS, cy - RADIUS, RADIUS * 2, RADIUS * 2);
        gc.setGlobalAlpha(up || failed ? 0.1 : 0.04);
        gc.setFill(ring);
        gc.fillOval(cx - RADIUS, cy - RADIUS, RADIUS * 2, RADIUS * 2);
        gc.setGlobalAlpha(1);
        gc.setStroke(ring);
        gc.setLineWidth(1);
        if (!up && !failed) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeOval(cx - RADIUS, cy - RADIUS, RADIUS * 2, RADIUS * 2);
        gc.setLineDashes();
        double inner = RADIUS - 5 + (up ? Math.sin(t * 0.7) * 0.7 : 0);
        gc.setGlobalAlpha(0.35);
        gc.setLineWidth(0.7);
        gc.strokeOval(cx - inner, cy - inner, inner * 2, inner * 2);
        gc.setGlobalAlpha(1);
        gc.setLineWidth(1);
        sign(gc, sign, cx - 10, cy - 10, 20, up ? TEXT : failed ? KuboCard.RED : MUTED);
    }

    private static double widest(List<Moon> moons) {
        double most = 60;
        for (Moon moon : moons) {
            // A path gives way before a word does: its end is what says where it is.
            double under = moon.state().startsWith("/") ? Math.min(84, width(moon.state(), SMALL))
                    : width(moon.state(), SMALL);
            if (moon.verb() != null) {
                under += (under > 0 ? 10 : 0) + width(moon.verb(), SMALL);
            }
            most = Math.max(most, Math.max(width(moon.name(), LABEL), under) + 2);
        }
        return most;
    }

    /** What it is, and under it its state, then what changes it, against the circle they are about. */
    private void words(GraphicsContext gc, Moon moon, double edge, double y, double room, boolean leftwards) {
        String name = cut(moon.name(), LABEL, room);
        write(gc, name, leftwards ? edge - width(name, LABEL) : edge, y - 7, moon.nameColour(), LABEL);
        double verbRoom = moon.verb() == null ? 0 : width(moon.verb(), SMALL) + 10;
        String state = moon.state().startsWith("/") ? cutStart(moon.state(), room - verbRoom)
                : cut(moon.state(), SMALL, room - verbRoom);
        if (moon.verb() != null && !state.equals(moon.state()) && moon.stateColour() == MUTED) {
            // Half a quiet word is worth less than the whole verb.
            state = "";
        }
        double stateWide = state.isEmpty() ? 0 : width(state, SMALL);
        double verbWide = moon.verb() == null ? 0 : width(moon.verb(), SMALL);
        double all = stateWide + verbWide + (stateWide > 0 && verbWide > 0 ? 10 : 0);
        double at = leftwards ? edge - all : edge;
        if (!state.isEmpty()) {
            write(gc, state, at, y + 8, moon.stateColour(), SMALL);
            at += stateWide + 10;
        }
        if (moon.verb() != null) {
            Hit hit = new Hit(moon, at - 5, y - 1, at + verbWide + 5, y + 19);
            boolean hot = hit.holds(pointerX, pointerY);
            write(gc, moon.verb(), at, y + 8, hot ? moon.verbColour() : MUTED, SMALL);
            gc.setStroke(hot ? moon.verbColour() : LINE);
            gc.setLineWidth(1);
            gc.strokeLine(at, y + 16.5, at + verbWide, y + 16.5);
            hits.add(hit);
        }
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return room < 14 ? "" : kept + "…";
    }

    /** A path keeps its end, which is the part that says where it is. */
    private static String cutStart(String words, double room) {
        if (width(words, SMALL) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width("…" + kept, SMALL) > room) {
            kept = kept.substring(1);
        }
        return room < 14 ? "" : "…" + kept;
    }
}
