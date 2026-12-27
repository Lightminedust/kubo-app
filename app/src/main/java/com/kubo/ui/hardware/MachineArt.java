package com.kubo.ui.hardware;

import com.kubo.hardware.Hardware;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

/** The machine as one sees it on a shelf: a small box, a tower, two units of a rack, a bare board, a laptop. */
final class MachineArt {

    private static final Color LIGHT = KuboCard.terminal(KuboCard.GREEN);

    private final GraphicsContext gc;
    private final Color colour;

    private MachineArt(GraphicsContext gc, Color colour) {
        this.gc = gc;
        this.colour = colour;
    }

    /** Around the middle x, y; at most 84 wide and 54 tall. */
    static void draw(GraphicsContext gc, Hardware.Shape shape, double x, double y, Color colour) {
        gc.save();
        // On half pixels: the lines are one pixel wide, and stay sharp.
        gc.translate(Math.round(x) + 0.5, Math.round(y) + 0.5);
        gc.setLineWidth(1);
        MachineArt art = new MachineArt(gc, colour);
        switch (shape) {
            case SMALL -> art.small();
            case TOWER -> art.tower();
            case RACK -> art.rack();
            case BOARD -> art.board();
            case LAPTOP -> art.laptop();
            case VIRTUAL -> art.virtual();
        }
        gc.restore();
    }

    private static Color faded(Color colour, double opacity) {
        return colour.deriveColor(0, 1, 1, opacity);
    }

    /** A box seen from the front, its corners a little round. */
    private void box(double x, double y, double wide, double tall, double round, double tint) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x, y, wide, tall, round, round);
        gc.setFill(faded(colour, tint));
        gc.fillRoundRect(x, y, wide, tall, round, round);
        gc.setStroke(colour);
        gc.strokeRoundRect(x, y, wide, tall, round, round);
    }

    private void line(double x1, double y1, double x2, double y2, double opacity) {
        gc.setStroke(faded(colour, opacity));
        gc.strokeLine(x1, y1, x2, y2);
    }

    /** The light in front that says it is on. */
    private void on(double x, double y) {
        gc.setFill(LIGHT);
        gc.fillOval(x - 1.5, y - 1.5, 3, 3);
    }

    private void small() {
        box(-39, -17, 78, 33, 7, 0.08);
        for (int i = 0; i < 7; i++) {
            line(-32 + i * 3, -8, -32 + i * 3, 7, 0.45);
        }
        box(-6, -3, 9, 4, 0, 0.3);
        box(8, -3, 9, 4, 0, 0.3);
        gc.strokeOval(24, -4, 8, 8);
        on(28, 0);
        line(-31, 18, -23, 18, 0.8);
        line(23, 18, 31, 18, 0.8);
    }

    private void tower() {
        box(-19, -27, 38, 54, 6, 0.08);
        box(-13, -21, 26, 6, 0, 0.2);
        box(-13, -12, 26, 6, 0, 0.2);
        on(11, -1);
        gc.setStroke(colour);
        gc.strokeOval(-10, 1, 20, 20);
        gc.setFill(faded(colour, 0.35));
        for (int i = 0; i < 4; i++) {
            gc.fillArc(-8, 3, 16, 16, 20 + i * 90, 46, ArcType.ROUND);
        }
        gc.setFill(Flow.WELL);
        gc.fillOval(-3, 8, 6, 6);
        gc.strokeOval(-3, 8, 6, 6);
    }

    private void rack() {
        for (int i = 0; i < 2; i++) {
            double top = -18 + i * 18;
            box(-42, top, 84, 16, 3, 0.08);
            for (int bay = 0; bay < 4; bay++) {
                box(-36 + bay * 15, top + 4, 12, 8, 0, 0.18);
            }
            for (int hole = 0; hole < 3; hole++) {
                line(26 + hole * 3, top + 4, 26 + hole * 3, top + 12, 0.45);
            }
            on(37, top + 8);
        }
    }

    private void board() {
        box(-38, -23, 72, 46, 6, 0.07);
        gc.setFill(faded(colour, 0.75));
        for (int i = 0; i < 16; i++) {
            gc.fillRect(-31.5 + i * 3, -19.5, 1.5, 1.5);
            gc.fillRect(-31.5 + i * 3, -16.5, 1.5, 1.5);
        }
        box(-17, -9, 16, 16, 0, 0.25);
        gc.setStroke(faded(colour, 0.5));
        gc.strokeRect(-13, -5, 8, 8);
        box(5, -7, 9, 12, 0, 0.25);
        // What sticks out of it: two pairs of USB and the network on the right, power and screens below.
        box(23, -20, 16, 11, 0, 0.2);
        box(23, -6, 16, 11, 0, 0.2);
        box(23, 8, 16, 11, 0, 0.2);
        box(-31, 18, 8, 7, 0, 0.2);
        box(-17, 19, 6, 6, 0, 0.2);
        box(-6, 19, 6, 6, 0, 0.2);
        on(-31, 9);
    }

    private void laptop() {
        box(-28, -25, 56, 36, 5, 0.08);
        gc.setFill(faded(colour, 0.12));
        gc.fillRect(-24, -21, 48, 28);
        gc.setStroke(faded(colour, 0.5));
        gc.strokeRect(-24, -21, 48, 28);
        double[] xs = {-29, 29, 38, -38};
        double[] ys = {14, 14, 22, 22};
        gc.setFill(faded(colour, 0.15));
        gc.fillPolygon(xs, ys, 4);
        gc.setStroke(colour);
        gc.strokePolygon(xs, ys, 4);
        line(-22, 17, 22, 17, 0.5);
        on(0, 9);
    }

    /** A machine inside another. */
    private void virtual() {
        gc.setStroke(faded(colour, 0.8));
        gc.setLineDashes(3, 3);
        gc.strokeRoundRect(-32, -22, 64, 44, 7, 7);
        gc.setLineDashes();
        box(-20, -12, 40, 24, 4, 0.12);
        line(-14, -5, 6, -5, 0.5);
        line(-14, 0, 2, 0, 0.5);
        on(13, 5);
    }
}
