package com.kubo.ui.look;

import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;

/**
 * The Earth the way each look has it: in dots, in characters, in the lines of a terminal, printed in two tones, under the snow, as a marble, cut
 * out of paper, dead. It turns in all of them.
 */
public final class Globe {

    /** Smaller than this it is a sign like any other; in dots and in characters it needs more room. */
    private static final double SMALLEST = 12;
    private static final double SMALLEST_CUT = 15;
    private static final Color NIGHT = Color.web("#0b1330");
    private static final double[] NORTH = ice(1);
    private static final double[] SOUTH = ice(-1);
    private static final int[] ORDER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
    private static final String LANDS = "+*%#@";
    private static final String SEAS = " ..:";

    /** Which squares are land, worked out a few times a second: it turns slowly. */
    private static boolean[] land = new boolean[0];
    private static List<Object> worked = List.of();

    private Globe() {
    }

    /**
     * @param t      seconds, for how far it has turned
     * @param colour as the look has it already
     * @return whether it was drawn; if not, the look has it as Kubo does
     */
    public static boolean draw(Brush brush, double x, double y, double r, double t, Color colour) {
        Style style = brush.style();
        boolean whole = switch (style.frame()) {
            case STICKER, SNOW, ROUNDED, CUT, HAUNTED -> true;
            default -> false;
        };
        if (r < (whole ? SMALLEST : SMALLEST_CUT)) {
            return false;
        }
        Brush gc = brush.plain();
        switch (style.frame()) {
            case DOTS -> dots(gc, style, x, y, r, t, colour);
            case SHELL -> stripes(gc, style, x, y, r, t, colour);
            case LETTERS -> characters(gc, style, x, y, r, t, colour);
            // White, unless its colour says something else than that it is there.
            case STICKER -> printed(gc, style, x, y, r, t, colour, solid(colour).equals(solid(brush.its(MapSigns.MAGENTA))) ? style.text() : solid(colour));
            case SNOW -> frozen(gc, x, y, r, t, colour);
            case ROUNDED -> marble(gc, x, y, r, t, colour);
            // Its red would not be seen under paper that is red because something is wrong.
            case CUT -> paper(gc, solid(colour).equals(solid(brush.its(MapSigns.MAGENTA))) ? style.accent() : style.ground(), x, y, r, t, colour);
            case HAUNTED -> dead(gc, style, x, y, r, t, colour);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static Color solid(Color colour) {
        return colour.deriveColor(0, 1, 1, 1 / Math.max(0.001, colour.getOpacity()));
    }

    /** Which squares of a grid over it are land. */
    private static boolean[] land(double t, double r, double wide, double tall, int columns, int rows) {
        List<Object> now = List.of(Math.floor(t * 5), r, wide, tall);
        if (now.equals(worked)) {
            return land;
        }
        worked = now;
        land = new boolean[columns * rows];
        Outline outline = new Outline();
        for (double[][] face : Earth.faces(Math.floor(t * 5) / 5)) {
            outline.clear();
            for (int i = 0; i < face[0].length; i++) {
                outline.line((face[0][i] * r) / wide + columns / 2.0, (-face[1][i] * r) / tall + rows / 2.0);
            }
            outline.close();
            boolean[] all = land;
            outline.rows(1, (row, from, to) -> {
                for (int i = (int) Math.max(0, Math.ceil(from - 0.5)); row >= 0 && row < rows && i < columns && i + 0.5 <= to; i++) {
                    all[row * columns + i] = true;
                }
            });
        }
        return land;
    }

    /** How lit a place on it is, from 0 to 1; less than nothing beside it. */
    private static double lit(double u, double v) {
        double flat = u * u + v * v;
        return flat > 1 ? -1 : Math.max(0, -0.52 * u - 0.50 * v + 0.69 * Math.sqrt(1 - flat));
    }

    private static void dots(Brush gc, Style style, double x, double y, double r, double t, Color colour) {
        double d = Pixels.DOT;
        int half = (int) Math.round(r / d);
        int side = 2 * half;
        boolean[] lands = land(t, half * d, d, d, side, side);
        Color[] sea = {style.pane().interpolate(colour, 0.12), style.pane().interpolate(colour, 0.30), style.pane().interpolate(colour, 0.48)};
        Color[] earth = {colour.interpolate(style.pane(), 0.28), colour.interpolate(style.text(), 0.30), style.text()};
        double left = Math.round(x / d) * d - half * d;
        double top = Math.round(y / d) * d - half * d;
        for (int j = 0; j < side; j++) {
            Color before = null;
            int from = 0;
            for (int i = 0; i <= side; i++) {
                Color now = null;
                double u = (i + 0.5 - half) / (half - 0.15);
                double v = (j + 0.5 - half) / (half - 0.15);
                double much = i == side ? -1 : lit(u, v);
                if (much >= 0) {
                    boolean rim = (u * u + v * v) > Math.pow(1 - 1.15 / half, 2);
                    double tone = much + (ORDER[(j & 3) * 4 + (i & 3)] / 16.0 - 0.47) * 0.42;
                    now = rim ? colour : (lands[j * side + i] ? earth : sea)[tone > 0.68 ? 2 : tone > 0.30 ? 1 : 0];
                }
                if (now != before) {
                    if (before != null) {
                        gc.setFill(before);
                        gc.fillRect(left + from * d, top + j * d, (i - from) * d, d);
                    }
                    before = now;
                    from = i;
                }
            }
        }
    }

    private static void stripes(Brush gc, Style style, double x, double y, double r, double t, Color colour) {
        int side = (int) Math.round(r) * 2;
        int rows = side / 4;
        boolean[] lands = land(t, r, 1, 4, side, rows);
        Color earth = colour.interpolate(style.text(), 0.42);
        double left = Math.round(x) - side / 2.0;
        double top = Math.round(y) - rows * 2;
        for (int j = 0; j < rows; j++) {
            double v = (j * 4 + 2 - rows * 2) / r;
            double half = Math.sqrt(Math.max(0, 1 - v * v)) * r;
            int first = (int) Math.round(side / 2.0 - half);
            int last = (int) Math.round(side / 2.0 + half);
            int from = first;
            for (int i = first + 1; i <= last; i++) {
                if (i == last || lands[j * side + i] != lands[j * side + i - 1]) {
                    boolean ground = lands[j * side + i - 1];
                    double shade = Math.max(0.35, Math.min(1, 1.12 - 0.62 * ((from + i) / 2.0 - side * 0.30) / side));
                    gc.setFill((ground ? earth : colour).deriveColor(0, 1, 1, (ground ? 1 : 0.30) * shade));
                    gc.fillRect(left + from, top + j * 4, i - from, 3);
                    from = i;
                }
            }
        }
    }

    private static void characters(Brush gc, Style style, double x, double y, double r, double t, Color colour) {
        int columns = (int) Math.round(r / 34 * 19);
        double cell = 2 * (r + 2) / columns;
        Font font = FineSigns.bold(cell / 0.55);
        double line = font.getSize() * 0.98;
        int rows = (int) Math.round(2 * (r + 2) / line);
        boolean[] lands = land(t, r + 2, cell, line, columns, rows);
        Color earth = colour.interpolate(Color.WHITE, 0.55);
        Color sea = colour.interpolate(style.ground(), 0.35);
        for (int j = 0; j < rows; j++) {
            StringBuilder on = new StringBuilder();
            StringBuilder off = new StringBuilder();
            for (int i = 0; i < columns; i++) {
                double much = lit((i + 0.5 - columns / 2.0) * cell / (r + 3), (j + 0.5 - rows / 2.0) * line / (r + 3));
                boolean ground = much >= 0 && lands[j * columns + i];
                on.append(ground ? LANDS.charAt((int) Math.min(LANDS.length() - 1, much * LANDS.length())) : ' ');
                off.append(much < 0 || ground ? ' ' : SEAS.charAt((int) Math.min(SEAS.length() - 1, 1 + much * (SEAS.length() - 1))));
            }
            double middle = y + (j + 0.5 - rows / 2.0) * line;
            FineSigns.text(gc, off.toString().stripTrailing(), x - columns * cell / 2, middle, sea, font);
            FineSigns.text(gc, on.toString().stripTrailing(), x - columns * cell / 2, middle, earth, font);
        }
    }

    // In two tones

    /** As on a print: lit from the left, and one part in the shade. */
    private static void printed(Brush gc, Style style, double x, double y, double r, double t, Color colour, Color land) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * colour.getOpacity());
        double line = Math.max(1.5, Math.min(2.4, r * 0.055));
        gc.setFill(style.pane().interpolate(style.text(), 0.11));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setFill(land);
        lands(gc, Earth.faces(t), x, y, r - 0.5);
        gc.setFill(Color.gray(0, 0.46));
        shade(gc, x, y, r);
        gc.setStroke(land);
        gc.setLineWidth(line);
        gc.strokeOval(x - r + line / 2, y - r + line / 2, 2 * r - line, 2 * r - line);
        gc.setGlobalAlpha(before);
    }

    private static void lands(Brush gc, List<double[][]> faces, double x, double y, double r) {
        for (double[][] face : faces) {
            double[] xs = new double[face[0].length];
            double[] ys = new double[xs.length];
            for (int i = 0; i < xs.length; i++) {
                xs[i] = x + face[0][i] * r;
                ys[i] = y - face[1][i] * r;
            }
            gc.fillPolygon(xs, ys, xs.length);
        }
    }

    /** What the light does not reach: all that is not in the same circle a little nearer to it. */
    private static void shade(Brush gc, double x, double y, double r) {
        double aside = 0.31;
        double lit = 1.02;
        // Where both circles meet, seen from the middle of this one, and from that of the other.
        double way = Math.atan2(0.20, 0.24);
        double own = Math.acos((lit * lit - 1 - aside * aside) / (2 * aside));
        double its = Math.acos((lit * lit + aside * aside - 1) / (2 * aside * lit));
        int steps = 24;
        double[] xs = new double[2 * steps + 2];
        double[] ys = new double[xs.length];
        for (int i = 0; i <= steps; i++) {
            double k = 1 - 2.0 * i / steps;
            xs[i] = x + r * Math.cos(way + k * own);
            ys[i] = y + r * Math.sin(way + k * own);
            int back = 2 * steps + 1 - i;
            xs[back] = x + r * (lit * Math.cos(way + k * its) - aside * Math.cos(way));
            ys[back] = y + r * (lit * Math.sin(way + k * its) - aside * Math.sin(way));
        }
        gc.fillPolygon(xs, ys, xs.length);
    }

    // As a marble

    /** Glass in the colour of the look, with white lands, and the light from above. */
    static void marble(Brush gc, double x, double y, double r, double t, Color colour) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * colour.getOpacity());
        Color sea = solid(colour);
        gc.setFill(light(x, y, r, new Stop(0, sea.interpolate(Color.WHITE, 0.50)), new Stop(0.45, sea), new Stop(1, sea.interpolate(NIGHT, 0.58))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setFill(light(x, y, r, new Stop(0, Color.WHITE), new Stop(0.5, sea.interpolate(Color.WHITE, 0.88)), new Stop(1, sea.interpolate(Color.WHITE, 0.46))));
        lands(gc, Earth.faces(t), x, y, r);
        Color clear = NIGHT.deriveColor(0, 1, 1, 0);
        gc.setFill(light(x, y, r, new Stop(0, clear), new Stop(0.66, clear), new Stop(1, NIGHT.deriveColor(0, 1, 1, 0.46))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        double line = Math.max(1, r * 0.03);
        gc.setStroke(new LinearGradient(0, y - r, 0, y + r, false, CycleMethod.NO_CYCLE, new Stop(0, Color.gray(1, 0.70)), new Stop(0.5, Color.gray(1, 0.14)), new Stop(1, Color.gray(1, 0.22))));
        gc.setLineWidth(line);
        gc.strokeOval(x - r + line / 2, y - r + line / 2, 2 * r - line, 2 * r - line);
        gc.setGlobalAlpha(before);
    }

    // Cut out of paper

    /** A disc of paper its lands were cut out of, and another one beneath. */
    static void paper(Brush gc, Color beneath, double x, double y, double r, double t, Color colour) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * colour.getOpacity());
        List<double[][]> faces = Earth.faces(t);
        gc.setFill(beneath);
        gc.fillOval(x - r + 0.5, y - r + 0.5, 2 * r - 1, 2 * r - 1);
        double deep = Math.max(0.9, r * 0.045);
        gc.setFill(Color.gray(0, 0.42));
        without(gc, faces, x + deep * 0.8, y + deep, r);
        gc.setFill(solid(colour));
        without(gc, faces, x, y, r);
        gc.setGlobalAlpha(before);
    }

    /** All of it but its lands. */
    private static void without(Brush gc, List<double[][]> faces, double x, double y, double r) {
        gc.setFillRule(FillRule.EVEN_ODD);
        gc.beginPath();
        int many = (int) Math.max(40, r * 3);
        for (int i = 0; i < many; i++) {
            double way = i * 2 * Math.PI / many;
            if (i == 0) {
                gc.moveTo(x + r, y);
            } else {
                gc.lineTo(x + r * Math.cos(way), y + r * Math.sin(way));
            }
        }
        gc.closePath();
        for (double[][] face : faces) {
            // Never quite to its edge, so that the paper holds.
            for (int i = 0; i < face[0].length; i++) {
                double px = x + face[0][i] * r * 0.955;
                double py = y - face[1][i] * r * 0.955;
                if (i == 0) {
                    gc.moveTo(px, py);
                } else {
                    gc.lineTo(px, py);
                }
            }
            gc.closePath();
        }
        gc.fill();
        gc.setFillRule(FillRule.NON_ZERO);
    }

    // Dead

    /** Bone in the dark: it is scratched over where no light comes, and its edge was drawn by hand. */
    static void dead(Brush gc, Style style, double x, double y, double r, double t, Color colour) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * colour.getOpacity());
        Color bone = solid(colour);
        gc.setFill(style.ground());
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setFill(light(x, y, r, new Stop(0, bone.deriveColor(0, 1, 1, 0.20)), new Stop(0.8, bone.deriveColor(0, 1, 1, 0.05)), new Stop(1, bone.deriveColor(0, 1, 1, 0.02))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setFill(light(x, y, r, new Stop(0, bone.interpolate(Color.WHITE, 0.2)), new Stop(0.52, bone.interpolate(style.ground(), 0.16)), new Stop(1, bone.interpolate(style.ground(), 0.72))));
        lands(gc, Earth.faces(t), x, y, r - 0.5);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        // Strokes that come in from its dark side, each a little shorter or longer than the one before.
        gc.setStroke(style.ground().deriveColor(0, 1, 1, 0.80));
        gc.setLineWidth(Math.max(0.9, r * 0.026));
        double way = Math.toRadians(-52);
        double ux = Math.cos(way);
        double uy = Math.sin(way);
        double step = Math.max(2.2, r * 0.075);
        int many = (int) (r / step);
        for (int i = -many; i <= many; i++) {
            double aside = i * step;
            double half = Math.sqrt(Math.max(0, r * r - aside * aside));
            // From where the edge is to the middle; those to the lower right go furthest.
            double cx = x - uy * aside;
            double cy = y + ux * aside;
            double much = Math.max(0, 0.30 + aside / r * 0.95) * (0.82 + 0.36 * Light.any(i * 7 + 90));
            double from = -half;
            double to = -half + 2 * half * Math.min(1, much);
            if (to - from > 3) {
                double[][] its = Scratched.line(cx + ux * from, cy + uy * from, cx + ux * to, cy + uy * to, 0.7, 0, i * 5 + 400);
                gc.strokePolyline(its[0], its[1], its[0].length);
            }
        }
        for (int i = 0; i < 2; i++) {
            gc.setStroke(bone.deriveColor(0, 1, 1, i == 0 ? 0.9 : 0.42));
            gc.setLineWidth(i == 0 ? Math.max(1, r * 0.03) : 0.8);
            double[][] turn = Scratched.round(x, y, r + (i == 0 ? 0 : 1.2), r - (i == 0 ? 0 : 0.6), 0.1 + i * 0.4, i == 0 ? 1.06 : 0.72, Math.min(1.4, r * 0.03), 60 + i * 31);
            gc.strokePolyline(turn[0], turn[1], turn[0].length);
        }
        gc.setLineCap(StrokeLineCap.SQUARE);
        gc.setLineJoin(StrokeLineJoin.MITER);
        gc.setGlobalAlpha(before);
    }

    // Under the snow

    /** Snow on its lands, ice around its poles, and the light of the moon from the left. */
    private static void frozen(Brush gc, double x, double y, double r, double t, Color colour) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * colour.getOpacity());
        Color sea = solid(colour);
        gc.setFill(light(x, y, r, new Stop(0, sea.interpolate(Color.WHITE, 0.42)), new Stop(0.40, sea.interpolate(NIGHT, 0.20)), new Stop(1, sea.interpolate(NIGHT, 0.74))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        List<double[][]> white = new ArrayList<>(Earth.faces(t));
        white.addAll(Earth.faces(t, NORTH));
        white.addAll(Earth.faces(t, SOUTH));
        // The snow is thick: it throws a shade on the sea.
        double deep = Math.max(0.6, r * 0.028);
        gc.setFill(NIGHT.deriveColor(0, 1, 1, 0.42));
        lands(gc, white, x + deep, y + deep * 1.3, r - deep * 1.64);
        gc.setFill(light(x, y, r, new Stop(0, Color.WHITE), new Stop(0.5, Color.web("#f2f6ff")), new Stop(1, sea.interpolate(Color.WHITE, 0.42).interpolate(NIGHT, 0.25))));
        lands(gc, white, x, y, r);
        Color clear = NIGHT.deriveColor(0, 1, 1, 0);
        gc.setFill(light(x, y, r, new Stop(0, clear), new Stop(0.6, clear), new Stop(0.82, NIGHT.deriveColor(0, 1, 1, 0.26)), new Stop(1, NIGHT.deriveColor(0, 1, 1, 0.62))));
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        double line = Math.max(1, r * 0.024);
        gc.setStroke(new LinearGradient(x - r, y - r, x + r, y + r, false, CycleMethod.NO_CYCLE, new Stop(0, Color.gray(1, 0.95)), new Stop(0.55, Color.gray(1, 0.38)),
                new Stop(1, Color.gray(1, 0.14))));
        gc.setLineWidth(line);
        gc.strokeOval(x - r + line / 2, y - r + line / 2, 2 * r - line, 2 * r - line);
        gc.setGlobalAlpha(before);
    }

    private static RadialGradient light(double x, double y, double r, Stop... stops) {
        return new RadialGradient(0, 0, x - r * 0.38, y - r * 0.42, r * 1.55, false, CycleMethod.NO_CYCLE, stops);
    }

    /** The edge of the ice around a pole, 1 for the north and -1 for the south, given as the lands are: its inside on the left. */
    private static double[] ice(int pole) {
        int many = 72;
        double[] ring = new double[3 * many];
        for (int i = 0; i < many; i++) {
            double at = pole * i * 2 * Math.PI / many;
            // It does not end on a line, and the Baltic is frozen: its arms are thinner than what can be drawn here.
            double baltic = pole > 0 ? 9 * Math.exp(-Math.pow((at - 0.42) / 0.26, 2)) : 0;
            double latitude = Math.toRadians(pole * (63 + 3.2 * Math.sin(3 * at + 0.4) + 2.2 * Math.sin(5 * at + 1.7) + 1.6 * Math.sin(8 * at) - baltic));
            ring[3 * i] = Math.cos(latitude) * Math.cos(at);
            ring[3 * i + 1] = Math.cos(latitude) * Math.sin(at);
            ring[3 * i + 2] = Math.sin(latitude);
        }
        return ring;
    }
}
