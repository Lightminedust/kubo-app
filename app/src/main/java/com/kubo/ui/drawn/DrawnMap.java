package com.kubo.ui.drawn;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * A file drawn as what it describes: the world on the left, what there is to know of the whole beside it, and under the wall of the
 * server what the file puts there.
 */
public abstract class DrawnMap extends ClickMap {

    /** Where the server starts, and where what is in it does. */
    protected static final double WALL = 92;
    protected static final double TOP = WALL + 34;
    /** What has nothing to do with what is under the pointer. */
    protected static final double DIM = 0.24;
    /** Where the world comes down. */
    protected static final double TRUNK = 28;
    /** Where the lines beside the world begin, and what they say. */
    protected static final double RIGHT = 232;
    protected static final double SAID = RIGHT + 84;

    protected DrawnMap() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** @param ways by how many people come in, 0 when nobody does */
    protected final void world(GraphicsContext gc, double up, double t, int ways) {
        world(gc, up, t, ways > 0, ways == 0 ? t("no way in") : ways == 1 ? t("1 way in") : t("{0} ways in", ways));
    }

    /** @param out whether something comes from there; @param said how much */
    protected final void world(GraphicsContext gc, double up, double t, boolean out, String said) {
        world(gc, up, t, out, t("internet"), said);
    }

    /** @param name what is out there */
    protected final void world(GraphicsContext gc, double up, double t, boolean out, String name, String said) {
        if (out) {
            gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.8));
            gc.setLineWidth(1.5);
            gc.strokeLine(TRUNK + 0.5, up + 60, TRUNK + 0.5, up + WALL);
        }
        Earth.draw(gc, TRUNK, up + 32, 27, t, out ? MapSigns.MAGENTA : FineSigns.DEAD);
        write(gc, name, 68, up + 22, out ? MapSigns.MAGENTA : QUIET, FineSigns.HEAD);
        write(gc, said, 68, up + 40, QUIET, FineSigns.SAID);
    }

    /** What is wrong: a sign for each, and the first of them when it has to do with nothing that is drawn. */
    protected final void faults(GraphicsContext gc, double w, double y, int grave, int all, String first, Runnable act) {
        write(gc, t("to fix"), RIGHT, y, QUIET, FineSigns.SAID);
        double x = SAID;
        if (all == 0) {
            write(gc, t("nothing"), x, y, MapSigns.GREEN, FineSigns.SAID);
            return;
        }
        boolean hot = act != null && hit(RIGHT - 4, y - 12, w - RIGHT, 24, act);
        int signs = Math.min(24, all);
        for (int i = 0; i < signs; i++, x += 10) {
            sign(gc, x + 4, y, i < grave ? FineSigns.FAULT : MapSigns.AMBER);
        }
        String said = !first.isEmpty() ? first : all > signs ? String.valueOf(all) : "";
        write(gc, cut(said, FineSigns.SAID, w - x - 8), x + 6, y, hot ? TEXT : grave > 0 ? FineSigns.FAULT : MapSigns.AMBER, FineSigns.SAID);
    }

    protected static void sign(GraphicsContext gc, double x, double y, Color colour) {
        gc.setFill(colour);
        gc.fillPolygon(new double[]{x - 4, x, x + 4}, new double[]{y + 4, y - 4, y + 4}, 3);
    }

    /**
     * Where the server starts: the name of the whole stands on it, and the way to the text.
     *
     * @param out  whether people come in
     * @param here where only this server comes in, 0 for nowhere
     */
    protected final void wall(GraphicsContext gc, double w, double y, String name, String many, String file, Runnable text, boolean out,
            double here) {
        double x = 68;
        double wide = width(file, FineSigns.LINE);
        x += write(gc, cut(name, FineSigns.HEAD, w - wide - 200), x, y, MapSigns.CYAN, FineSigns.HEAD) + 10;
        x += write(gc, many, x, y, MUTED, FineSigns.LINE);
        boolean hot = text != null && hit(w - wide - 6, y - 11, wide + 10, 22, text);
        writeTo(gc, file, w, y, hot ? Color.WHITE : MUTED, FineSigns.LINE);
        if (!file.isEmpty()) {
            line(gc, w - wide, y + 9, w, y + 9, hot ? MUTED : FineSigns.UNDER);
        }
        if (out) {
            line(gc, 0, y, TRUNK - 6, y, FineSigns.WALL);
            FineSigns.dot(gc, TRUNK + 0.5, y + 0.5, MapSigns.AMBER, 3.2);
        }
        line(gc, out ? TRUNK + 6 : 0, y, 60, y, FineSigns.WALL);
        if (here > 0) {
            FineSigns.dot(gc, here + 0.5, y + 0.5, MapSigns.GREEN, 3.2);
        }
        line(gc, x + 10, y, w - (file.isEmpty() ? 0 : wide + 12), y, FineSigns.WALL);
    }

    /** The place of one more. @param less what is said of it when there is no room for the words */
    protected final void ghost(GraphicsContext gc, double x, double y, double wide, double tall, String words, String less, Runnable act) {
        ghost(gc, x, y, wide, tall, width(words, FineSigns.PLAIN) <= wide - 46 ? words : less, act);
    }

    /** The place of one more. */
    protected final void ghost(GraphicsContext gc, double x, double y, double wide, double tall, String words, Runnable act) {
        boolean hot = act != null && hit(x, y, wide, tall, act);
        Color colour = hot ? Color.WHITE : MUTED;
        gc.setStroke(MapSigns.faded(colour, hot ? 0.9 : 0.5));
        gc.setLineWidth(1.1);
        gc.setLineDashes(4, 4);
        gc.strokeRect(x + 0.5, y + 0.5, wide, tall);
        gc.setLineDashes();
        FineSigns.plus(gc, x + 22, y + tall / 2, colour);
        write(gc, cut(words, FineSigns.PLAIN, wide - 46), x + 38, y + tall / 2, colour, FineSigns.PLAIN);
    }
}
