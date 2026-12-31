package com.kubo.ui.look;

import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the colours Kubo is drawn with into those of a look. Each keeps what it means and how strong it is: the red of what is wrong becomes
 * the red of the look, half of a colour stays half of it, and what has no colour is one of its greys.
 */
final class Dye {

    /** The colours of Kubo in the order of the rainbow, from the one that says "wrong". */
    private static final Color[] HUES = {Color.web("#ff2d55"), MapSigns.AMBER, MapSigns.GREEN, MapSigns.CYAN, MapSigns.SAPPHIRE, MapSigns.VIOLET, Color.web("#a736ff"),
            MapSigns.MAGENTA};
    /** The same as a Mac has them on dark glass. */
    private static final Color[] BRIGHT = {Color.web("#ff453a"), Color.web("#ff9f0a"), Color.web("#32d74b"), Color.web("#64d2ff"), Color.web("#4da3ff"), Color.web("#7d7aff"),
            Color.web("#bf5af2"), Color.web("#ff5e8a")};
    /** The first one comes again at the end. */
    private static final double[] ANGLES = new double[HUES.length];
    /** How light its greys are: nothing, the ground, what is raised over it, a line, what is dead, quiet, soft, read first, white. */
    private static final double[] GREYS = {0, 0.045, 0.10, 0.20, 0.42, 0.627, 0.82, 0.96, 1};
    private static final int KEPT = 3000;
    private static final Map<Style, Dye> ALL = new HashMap<>();

    static {
        for (int i = 0; i < HUES.length; i++) {
            ANGLES[i] = i == 0 ? HUES[0].getHue() - 360 : HUES[i].getHue();
        }
    }

    private final Color[] hues;
    private final Color[] greys;
    private final Map<Color, Color> known = new HashMap<>();
    /** The same for what is red only because Kubo is: see {@link #named}. */
    private final Dye own;

    private Dye(Style style) {
        this(style, hues(style));
    }

    private Dye(Style style, Color[] hues) {
        this.hues = hues;
        if (style.frame() == Frame.PANE || hues[0].equals(style.ink())) {
            own = this;
        } else {
            Color[] named = hues.clone();
            named[0] = style.ink();
            own = new Dye(style, named);
        }
        Color ground = style.ground();
        Color line = line(style);
        greys = new Color[]{ground.interpolate(Color.BLACK, 0.5), style.frame() == Frame.PANE ? ground : Dress.glass(style), raised(style), line, line.interpolate(style.quiet(), 0.55), style.quiet(), style.soft(), style.text(),
                style.frame() == Frame.DOTS || style.frame() == Frame.CUT || style.frame() == Frame.HAUNTED ? style.text() : Color.WHITE};
    }

    /** The one of a look; null for that of Kubo itself, where nothing changes. */
    static Dye of(Style style) {
        if (style.equals(Style.KUBO)) {
            return null;
        }
        if (ALL.size() > 12 && !ALL.containsKey(style)) {
            ALL.clear();
        }
        return ALL.computeIfAbsent(style, Dye::new);
    }

    /** For what Kubo writes in its red without saying that something is wrong, the names of things and what is chosen: they have the colour of the look. */
    Dye named() {
        return own;
    }

    /** What stands a little over the ground. */
    static Color raised(Style style) {
        return switch (style.frame()) {
            case PANE -> Color.web("#101018");
            case GLASS -> style.ground().interpolate(style.pane(), 0.42);
            case SNOW -> style.ground().interpolate(style.pane(), 0.55);
            case SHELL, LETTERS -> style.ground().interpolate(style.ink(), 0.055);
            case STICKER, DOTS -> style.pane();
            case ROUNDED -> style.ground().interpolate(style.text(), 0.075);
            case CUT -> style.ground().interpolate(style.text(), 0.055);
            case HAUNTED -> style.ground().interpolate(style.text(), 0.050);
        };
    }

    /** A line between two things, not the frame of a pane: that one may be white. */
    static Color line(Style style) {
        return switch (style.frame()) {
            case PANE -> style.edge();
            case GLASS -> style.ground().interpolate(style.text(), 0.15);
            case STICKER -> style.ground().interpolate(style.text(), 0.25);
            case SNOW -> style.ground().interpolate(Color.web("#cfdcff"), 0.24);
            case SHELL -> style.ground().interpolate(style.ink(), 0.30);
            case LETTERS -> style.ground().interpolate(style.ink(), 0.36);
            case DOTS -> style.ground().interpolate(style.ink(), 0.42);
            case ROUNDED -> style.ground().interpolate(style.text(), 0.17);
            case CUT -> style.ground().interpolate(style.text(), 0.21);
            case HAUNTED -> style.ground().interpolate(style.text(), 0.26);
        };
    }

    private static Color[] hues(Style style) {
        Color ink = style.ink();
        Color text = style.text();
        if (!style.coloured()) {
            // One colour and its lights, and the three that say how something is.
            Color pale = ink.interpolate(text, Looks.light(ink) ? 0 : 0.5);
            return new Color[]{style.fix(), style.look(), style.good().interpolate(style.soft(), 0.3), pale, ink.interpolate(text, 0.28), ink.interpolate(style.soft(), 0.45), ink, ink};
        }
        Color[] its = new Color[HUES.length];
        for (int i = 0; i < its.length; i++) {
            Color one = HUES[i];
            its[i] = switch (style.frame()) {
                case PANE -> one;
                case GLASS -> one.interpolate(ink, 0.08).interpolate(text, 0.08);
                case STICKER -> one.interpolate(Color.WHITE, 0.38);
                case SNOW -> one.interpolate(Color.web("#dbe8ff"), 0.32);
                case SHELL, LETTERS -> one.interpolate(ink, 0.10).interpolate(text, 0.14);
                case DOTS -> one.interpolate(ink, 0.24);
                case ROUNDED -> BRIGHT[i];
                case CUT -> one.interpolate(text, 0.22);
                // What little colour there is in the fog.
                case HAUNTED -> one.interpolate(style.quiet(), 0.46);
            };
        }
        its[0] = style.fix();
        its[1] = style.look();
        its[6] = ink;
        return its;
    }

    Paint of(Paint paint) {
        if (paint instanceof Color colour) {
            return of(colour);
        }
        if (paint instanceof LinearGradient its) {
            return new LinearGradient(its.getStartX(), its.getStartY(), its.getEndX(), its.getEndY(), its.isProportional(), its.getCycleMethod(), stops(its.getStops()));
        }
        if (paint instanceof RadialGradient its) {
            return new RadialGradient(its.getFocusAngle(), its.getFocusDistance(), its.getCenterX(), its.getCenterY(), its.getRadius(), its.isProportional(), its.getCycleMethod(),
                    stops(its.getStops()));
        }
        return paint;
    }

    private List<Stop> stops(List<Stop> stops) {
        return stops.stream().map(one -> new Stop(one.getOffset(), of(one.getColor()))).toList();
    }

    Color of(Color colour) {
        Color its = known.get(colour);
        if (its == null) {
            its = worked(colour);
            if (known.size() >= KEPT) {
                known.clear();
            }
            known.put(colour, its);
        }
        return its;
    }

    private Color worked(Color colour) {
        double most = Math.max(colour.getRed(), Math.max(colour.getGreen(), colour.getBlue()));
        double least = Math.min(colour.getRed(), Math.min(colour.getGreen(), colour.getBlue()));
        double strong = most - least;
        double angle = colour.getHue();
        // The greys of Kubo are a little blue: that is not a colour.
        boolean cold = angle > 205 && angle < 290;
        double own = Math.max(0, Math.min(1, (strong - (cold ? 0.075 : 0.02)) / (cold ? 0.09 : 0.05)));
        Color plain;
        if (own <= 0) {
            plain = grey(most);
        } else {
            angle = angle >= ANGLES[0] + 360 ? angle - 360 : angle;
            int at = 0;
            while (at + 1 < ANGLES.length && ANGLES[at + 1] <= angle) {
                at++;
            }
            int next = (at + 1) % ANGLES.length;
            double end = next == 0 ? ANGLES[0] + 360 : ANGLES[next];
            double way = (angle - ANGLES[at]) / (end - ANGLES[at]);
            Color from = HUES[at].interpolate(HUES[next], way);
            Color to = hues[at].interpolate(hues[next], way);
            double low = Math.min(from.getRed(), Math.min(from.getGreen(), from.getBlue()));
            double high = Math.max(from.getRed(), Math.max(from.getGreen(), from.getBlue()));
            double much = Math.min(1, strong / Math.max(0.05, high - low)) * own;
            plain = much >= 0.999 ? to : grey(Math.max(0, Math.min(1, (least - much * low) / (1 - much)))).interpolate(to, much);
        }
        return colour.getOpacity() >= 1 ? plain : new Color(plain.getRed(), plain.getGreen(), plain.getBlue(), plain.getOpacity() * colour.getOpacity());
    }

    private Color grey(double light) {
        int at = 0;
        while (at + 2 < GREYS.length && GREYS[at + 1] <= light) {
            at++;
        }
        return greys[at].interpolate(greys[at + 1], Math.max(0, Math.min(1, (light - GREYS[at]) / (GREYS[at + 1] - GREYS[at]))));
    }
}
