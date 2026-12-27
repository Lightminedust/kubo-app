package com.kubo.ui.drawn;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A container big enough to be read: its walls, its corners and its door, with room for words inside. */
public final class Crate {

    public static final double DOOR = 15;
    public static final Color NEW = MapSigns.CYAN;
    public static final Color CHANGED = MapSigns.AMBER;

    /** One that does not run. */
    public static final Color OFF = Color.web("#6b6b80");

    /** How it stands: as it is, with something changed, not there yet, taken out, or not running. */
    public enum Look { PLAIN, CHANGED, NEW, GONE, OFF }

    private Crate() {
    }

    public static Color edge(Look look, Color colour) {
        return switch (look) {
            case NEW -> NEW;
            case CHANGED, PLAIN -> colour;
            case GONE -> FineSigns.FAULT;
            case OFF -> OFF;
        };
    }

    public static void draw(GraphicsContext gc, double x, double y, double wide, double tall, Color colour, Look look, boolean hot) {
        Color edge = edge(look, colour);
        boolean dashed = look == Look.NEW || look == Look.GONE || look == Look.OFF;
        gc.setFill(Flow.WELL);
        gc.fillRect(x, y, wide, tall);
        gc.setFill(MapSigns.faded(edge, hot ? 0.16 : 0.07));
        gc.fillRect(x, y, wide, tall);
        gc.setStroke(MapSigns.faded(edge, look == Look.GONE || look == Look.OFF ? 0.6 : 1));
        gc.setLineWidth(hot ? 1.6 : 1.1);
        if (dashed) {
            gc.setLineDashes(4, 3);
        }
        gc.strokeRect(x + 0.5, y + 0.5, wide, tall);
        gc.setLineDashes();
        double door = Math.round(x + wide - DOOR) + 0.5;
        gc.setStroke(MapSigns.faded(edge, 0.45));
        gc.setLineWidth(1);
        gc.strokeLine(door, y + 3, door, y + tall - 2);
        gc.setFill(MapSigns.faded(edge, look == Look.GONE ? 0.5 : 0.9));
        double hand = Math.min(26, tall * 0.34);
        gc.fillRect(door + DOOR / 2 - 1, y + (tall - hand) / 2, 1.8, hand);
        if (look != Look.GONE && look != Look.OFF) {
            double c = tall > 120 ? 7 : 5;
            gc.setFill(edge);
            for (double cx : new double[]{x - 1.2, x + wide - c + 2.2}) {
                gc.fillRect(cx, y - 1.2, c, c);
                gc.fillRect(cx, y + tall - c + 2.2, c, c);
            }
        }
        if (look == Look.CHANGED) {
            // Something of it is not as it runs: its upper corner says so.
            gc.setFill(CHANGED);
            gc.fillPolygon(new double[]{x + wide - 13, x + wide + 1, x + wide + 1}, new double[]{y, y, y + 14}, 3);
        }
    }

    /**
     * Its memory as the ribs of its wall: lit what it takes, dim up to what it may take.
     *
     * @param share what it takes of its limit, or of the server without one; {@code most} where its limit stands on the wall, 1 for the end
     */
    public static void ribs(GraphicsContext gc, double x, double y, double wide, double tall, Color colour, double share, double most) {
        int all = (int) Math.floor(wide / 6);
        int lit = share <= 0 ? 0 : (int) Math.max(1, Math.round(Math.min(1, share) * all));
        int until = (int) Math.round(most * all);
        for (int i = 0; i < all; i++) {
            gc.setFill(i < lit ? colour : i < until ? MapSigns.faded(colour, 0.24) : Color.rgb(255, 255, 255, 0.05));
            gc.fillRect(x + i * 6, y, 3.4, tall);
        }
    }

    /** Where it is plugged into a network, on its upper wall. */
    public static void plug(GraphicsContext gc, double x, double y, Color colour, boolean in) {
        gc.setFill(Flow.WELL);
        gc.fillRect(x - 5, y - 5, 10, 7);
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeRect(x - 4.5, y - 4.5, 9, 6);
        if (in) {
            gc.setFill(colour);
            gc.fillRect(x - 2.5, y - 2.5, 5, 2.4);
        }
    }
}
