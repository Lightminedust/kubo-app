package com.kubo.ui.users;

import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

/** The signs only the users screen has: somebody in a frame, the door of ssh, root. The others are in {@link FineSigns}. */
final class PeopleSigns {

    /** How wide and how tall the frame of somebody is. */
    static final double WIDE = 40;
    static final double TALL = 33;
    /** The same among many. */
    static final double WIDE_SMALL = 33;
    static final double TALL_SMALL = 27;
    private static final Font ROOT = bold(23);
    private static final Font ROOT_SMALL = bold(17);

    private PeopleSigns() {
    }

    private static Font plain(double size) {
        return Font.font("Consolas", size);
    }

    private static Font bold(double size) {
        return Font.font("Consolas", FontWeight.BOLD, size);
    }

    // People

    /** Somebody in a frame of the colour of what they can do. */
    static void who(GraphicsContext gc, double x, double y, String name, Face.Look look, Color colour, boolean lit, double t) {
        framed(gc, x, y, WIDE, TALL, 25, name, look, colour, lit, t);
    }

    static void small(GraphicsContext gc, double x, double y, String name, Face.Look look, Color colour, boolean lit, double t) {
        framed(gc, x, y, WIDE_SMALL, TALL_SMALL, 20, name, look, colour, lit, t);
    }

    /** @param y the middle of it */
    static void framed(GraphicsContext gc, double x, double y, double wide, double tall, double face, String name, Face.Look look,
                       Color colour, boolean lit, double t) {
        double top = Math.round(y - tall / 2);
        boolean off = look == Face.Look.OFF;
        FineSigns.box(gc, x, top, wide, tall, colour, lit ? 0.32 : 0.1, off ? FineSigns.UNDER : MapSigns.faded(colour, lit ? 1 : 0.75),
                lit ? 1.6 : 1.1);
        Face.draw(gc, name, Math.round(x + (wide - face) / 2), Math.round(top + (tall - face) / 2), face, look, t);
    }

    /** The door of ssh: its keyhole in the colour of what it lets in. */
    static void gate(GraphicsContext gc, double x, double y, double size, Color colour) {
        double wide = size * 0.8;
        double left = Math.round(x - wide / 2) + 0.5;
        double top = Math.round(y - size / 2 - size * 0.02);
        double bottom = Math.round(y + size / 2) + 0.5;
        for (int pass = 0; pass < 2; pass++) {
            gc.beginPath();
            gc.moveTo(left, bottom);
            gc.lineTo(left, top + wide / 2);
            gc.arc(left + wide / 2, top + wide / 2, wide / 2, wide / 2, 180, -180);
            gc.lineTo(left + wide, bottom);
            gc.closePath();
            gc.setFill(pass == 0 ? Flow.WELL : MapSigns.faded(colour, 0.13));
            gc.fill();
        }
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        gc.stroke();
        double hole = size * 0.095;
        double middle = y - size * 0.06;
        gc.setFill(colour);
        gc.fillOval(x + 0.5 - hole, middle - hole, 2 * hole, 2 * hole);
        gc.fillPolygon(new double[]{x + 0.5, x + 0.5 + size * 0.075, x + 0.5 - size * 0.075}, new double[]{middle + size * 0.02, middle + size
                * 0.29, middle + size * 0.29}, 3);
    }

    /** Root: where every way that asks for no more, or for one password, comes to. */
    static void root(GraphicsContext gc, double x, double y, double r, Color colour, boolean lit) {
        hexagon(gc, x, y, r);
        gc.setFill(Flow.WELL);
        gc.fill();
        gc.setFill(MapSigns.faded(colour, lit ? 0.24 : 0.11));
        gc.fill();
        gc.setStroke(colour);
        gc.setLineWidth(1.6);
        gc.stroke();
        hexagon(gc, x, y, r * 0.8);
        gc.setStroke(MapSigns.faded(colour, 0.45));
        gc.setLineWidth(0.8);
        gc.stroke();
        for (int i = 0; i < 48; i++) {
            double way = Math.PI / 24 * i;
            double from = r + 7;
            double to = from + (i % 4 == 0 ? 5 : 2.5);
            gc.setStroke(MapSigns.faded(colour, i % 4 == 0 ? 0.6 : 0.3));
            gc.setLineWidth(1);
            gc.strokeLine(x + from * Math.cos(way), y + from * Math.sin(way), x + to * Math.cos(way), y + to * Math.sin(way));
        }
        Font font = r > 25 ? ROOT : ROOT_SMALL;
        FineSigns.text(gc, "#", x - Flow.width("#", font) / 2, y, colour, font);
    }

    private static void hexagon(GraphicsContext gc, double x, double y, double r) {
        gc.beginPath();
        for (int i = 0; i < 6; i++) {
            double way = Math.PI / 3 * i - Math.PI / 2;
            double px = x + r * Math.cos(way);
            double py = y + r * Math.sin(way);
            if (i == 0) {
                gc.moveTo(px, py);
            } else {
                gc.lineTo(px, py);
            }
        }
        gc.closePath();
    }
}
