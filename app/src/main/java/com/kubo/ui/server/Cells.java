package com.kubo.ui.server;

import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A gauge made of small cells: as many are lit as the part that is taken. */
final class Cells {

    private static final double STEP = 6;
    private static final double WIDE = 4;
    /** How far apart two lights are when they run along the lit cells, in cells. */
    private static final int APART = 14;

    private Cells() {
    }

    /** How many there is room for. */
    static int in(double wide) {
        return (int) Math.floor((wide + STEP - WIDE) / STEP);
    }

    static double wide(int count) {
        return count * STEP - STEP + WIDE;
    }

    /**
     * @param part  what is taken, from 0 to 1; something small still lights one cell
     * @param once  what was taken at the most lately: its cells keep a little light
     * @param works whether a light runs along them
     */
    static void draw(GraphicsContext gc, double x, double y, double tall, int count, double part, double once, Color colour, boolean works,
                     double t) {
        double lit = Math.min(1, Math.max(0, part)) * count;
        if (lit > 0) {
            lit = Math.max(1, lit);
        }
        double run = t * 9 % (count + APART);
        for (int i = 0; i < count; i++) {
            double on = Math.min(1, Math.max(0, lit - i));
            double left = i < once * count ? 0.3 : 0.11;
            gc.setFill(MapSigns.faded(works && on > 0 && Math.abs(run - i) < 1.2 ? colour.interpolate(Color.WHITE, 0.55) : colour,
                    Math.max(left, 0.92 * on)));
            gc.fillRect(x + i * STEP, y - tall / 2, WIDE, tall);
        }
    }
}
