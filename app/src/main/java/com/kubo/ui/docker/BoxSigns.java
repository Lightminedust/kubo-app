package com.kubo.ui.docker;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

/** The signs of the Docker screen: a container as it is on a ship, what it keeps, the network it is on, the layers it is made of. */
public final class BoxSigns {

    /** How wide and how tall a container is on the map. */
    public static final double WIDE = 44;
    public static final double TALL = 30;
    public static final Color REST = Color.web("#5b5c70");
    public static final Color OFF = Color.web("#6b6b80");

    private BoxSigns() {
    }

    /** What sets one drawing of a container apart from another: its ribs, the room around them, its door, its corners. */
    public record Cut(int ribs, double pad, double door, double corner) {
        public static final Cut MAP = new Cut(9, 4, 7, 3.4);
        public static final Cut SMALL = new Cut(6, 3, 5, 2.8);
        public static final Cut TINY = new Cut(3, 2.5, 4, 2);
        public static final Cut BIG = new Cut(12, 5, 14, 4.5);
    }

    /** How a container is: lit when it is the one looked at, off when it does not run. */
    public enum Look { PLAIN, LIT, OFF }

    /**
     * A container seen from its side: as many of its ribs are lit as it takes of what it may take.
     *
     * @param y     the middle of it
     * @param share 0 to 1
     */
    public static void box(Brush gc, double x, double y, double wide, double tall, Color colour, double share, Look look, Cut cut) {
        double top = Math.round(y - tall / 2);
        gc.setFill(Flow.WELL);
        gc.fillRect(x, top, wide, tall);
        gc.setFill(MapSigns.faded(colour, look == Look.LIT ? 0.3 : 0.1));
        gc.fillRect(x, top, wide, tall);
        boolean off = look == Look.OFF;
        gc.setStroke(MapSigns.faded(colour, off ? 0.65 : 1));
        gc.setLineWidth(look == Look.LIT ? 1.7 : 1.1);
        if (off) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRect(x + 0.5, top + 0.5, wide, tall);
        gc.setLineDashes();
        gc.setFill(colour);
        if (!off) {
            double c = cut.corner();
            for (double cx : new double[]{x - 0.9, x + wide - c + 1.9}) {
                gc.fillRect(cx, top - 0.9, c, c);
                gc.fillRect(cx, top + tall - c + 1.9, c, c);
            }
        }
        double step = (wide - cut.door() - cut.pad() - 3) / cut.ribs();
        double rib = Math.max(1.4, step * 0.55);
        int lit = share <= 0 ? 0 : (int) Math.max(1, Math.round(Math.min(1, share) * cut.ribs()));
        for (int i = 0; i < cut.ribs(); i++) {
            gc.setFill(MapSigns.faded(colour, i < lit ? 1 : 0.2));
            gc.fillRect(x + cut.pad() + 1 + i * step, top + cut.pad() + 0.5, rib, tall - 2 * cut.pad());
        }
        double door = Math.round(x + wide - cut.door()) + 0.5;
        gc.setStroke(MapSigns.faded(colour, 0.6));
        gc.setLineWidth(1);
        gc.strokeLine(door, top + 2, door, top + tall - 1);
        gc.setFill(MapSigns.faded(colour, 0.9));
        gc.fillRect(door + cut.door() / 2 - 0.8, y - tall * 0.17, 1.6, tall * 0.34);
    }

    /** The one of the map. */
    public static void box(Brush gc, double x, double y, Color colour, double share, Look look) {
        box(gc, x, y, WIDE, TALL, colour, share, look, Cut.MAP);
    }

    /** One in a line of words, or one of another stack. */
    public static void small(Brush gc, double x, double y, Color colour, double share, Look look) {
        box(gc, x, y, 30, 20, colour, share, look, Cut.SMALL);
    }

    /** Several in a row, when there are too many to draw. */
    public static void tiny(Brush gc, double x, double y, Color colour, double share, Look look) {
        box(gc, x, y, 18, 13, colour, share, look, Cut.TINY);
    }

    /** What a volume is. */
    public static void disc(Brush gc, double x, double y, double wide, double tall, Color colour, boolean off) {
        double e = wide * 0.2;
        double top = y - tall / 2 + e;
        double bottom = y + tall / 2 - e;
        double left = x + 0.5;
        gc.save();
        // Written with characters, one as small as this is not a disk any more.
        gc.fine();
        gc.setFill(MapSigns.faded(colour, 0.13));
        gc.fillRect(left, top, wide, bottom - top);
        gc.fillOval(left, top - e, wide, 2 * e);
        gc.fillArc(left, bottom - e, wide, 2 * e, 180, 180, ArcType.OPEN);
        gc.setStroke(off ? MapSigns.faded(colour, 0.6) : colour);
        gc.setLineWidth(1.2);
        if (off) {
            gc.setLineDashes(2, 2);
        }
        gc.strokeOval(left, top - e, wide, 2 * e);
        gc.strokeLine(left, top, left, bottom);
        gc.strokeLine(left + wide, top, left + wide, bottom);
        gc.strokeArc(left, bottom - e, wide, 2 * e, 180, 180, ArcType.OPEN);
        gc.setStroke(MapSigns.faded(colour, 0.6));
        gc.strokeArc(left, y - e, wide, 2 * e, 180, 180, ArcType.OPEN);
        gc.setLineDashes();
        gc.restore();
    }

    public static void disc(Brush gc, double x, double y, Color colour) {
        disc(gc, x, y, 15, 15, colour, false);
    }

    /** There is a newer one. */
    public static void newer(Brush gc, double x, double y, Color colour) {
        gc.setFill(colour);
        gc.fillPolygon(new double[]{x, x + 4.5, x + 1.5, x + 1.5, x - 1.5, x - 1.5, x - 4.5},
                new double[]{y - 5.5, y - 0.5, y - 0.5, y + 5.5, y + 5.5, y - 0.5, y - 0.5}, 7);
    }

    /** Where a call stops that nobody answers. */
    public static void cross(Brush gc, double x, double y, double r, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        gc.strokeLine(x - r, y - r, x + r, y + r);
        gc.strokeLine(x - r, y + r, x + r, y - r);
    }

    /** A network of Docker's. */
    public static void hub(Brush gc, double x, double y, double r, Color colour) {
        gc.setFill(Flow.WELL);
        gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        gc.setStroke(colour);
        gc.setLineWidth(1.4);
        gc.strokeOval(x - r, y - r, 2 * r, 2 * r);
        gc.setLineWidth(1);
        for (int way : new int[]{-90, 30, 150}) {
            double ex = x + r * 0.54 * Math.cos(Math.toRadians(way));
            double ey = y + r * 0.54 * Math.sin(Math.toRadians(way));
            gc.strokeLine(x, y, ex, ey);
            FineSigns.dot(gc, ex, ey, colour, r * 0.18);
        }
        FineSigns.dot(gc, x, y, colour, r * 0.2);
    }

    /**
     * An image: its layers one on the other.
     *
     * @param y     the bottom of the lowest
     * @param fresh how many of them, from the top, are not on the server
     */
    public static void layers(Brush gc, double x, double y, double wide, int count, int fresh, Color colour) {
        double half = wide / 2;
        double tall = wide * 0.125;
        double step = wide * 0.165;
        for (int i = 0; i < count; i++) {
            double base = y - i * step;
            double[] xs = {x - half, x, x + half, x};
            double[] ys = {base, base - tall, base, base + tall};
            boolean its = i >= count - fresh;
            gc.setFill(Flow.WELL);
            gc.fillPolygon(xs, ys, 4);
            gc.setFill(MapSigns.faded(colour, its ? 0.42 : 0.08));
            gc.fillPolygon(xs, ys, 4);
            gc.setStroke(MapSigns.faded(colour, its || fresh == 0 ? 1 : 0.5));
            gc.setLineWidth(1.1);
            gc.strokePolygon(xs, ys, 4);
        }
    }

    /** One part of a strip. */
    public record Part(double value, Color colour, double opacity, String words, Color ink, boolean dim) {
    }

    /**
     * A strip of ribs, each the same share of all there is: what is taken, by whom, and what is left.
     *
     * @param step how far one rib is from the next
     */
    public static void ribs(Brush gc, double x, double y, double wide, double tall, java.util.List<Part> parts, double total, double step) {
        int all = (int) Math.floor(wide / step);
        int at = 0;
        double said = x - 20;
        for (Part part : parts) {
            int its = total <= 0 ? 0 : (int) Math.max(part.value() > 0 ? 1 : 0, Math.round(part.value() / total * all));
            double from = x + at * step;
            for (int i = 0; i < its && at < all; i++, at++) {
                gc.setFill(MapSigns.faded(part.colour(), part.opacity() * (part.dim() ? 0.3 : 1)));
                gc.fillRect(x + at * step, y, step - 2, tall);
            }
            if (part.words() != null && !part.words().isEmpty()) {
                double its0 = Flow.width(part.words(), FineSigns.SMALLEST);
                // The last ones end where the bar does.
                double start = Math.min(from, x + wide - its0);
                if (start >= said) {
                    gc.setFill(part.dim() ? Color.web("#4a4a5a") : part.ink());
                    gc.setFont(FineSigns.SMALLEST);
                    gc.fillText(part.words(), start, y + tall + 10);
                    said = start + its0 + 10;
                }
            }
        }
        gc.setFill(Color.rgb(255, 255, 255, 0.07));
        for (; at < all; at++) {
            gc.fillRect(x + at * step, y, step - 2, tall);
        }
    }
}
