package com.kubo.ui.hardware;

import static com.kubo.i18n.Words.t;

import com.kubo.hardware.Hardware;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * What keeps a machine on, drawn under its box: the socket in the wall, the battery between them, and the cord. Light
 * runs along what feeds it. When the mains go the cord is cut under the battery, which feeds it alone and empties.
 */
final class PowerLine {

    private static final double CORD = 15;
    private static final double BATTERY = 30;
    private static final double SOCKET = 20;
    static final double TALL = 2 * CORD + BATTERY + SOCKET;
    /** One pulse of light is on its way at a time, however short the cord. */
    private static final double CYCLE = 84;

    private PowerLine() {
    }

    /** The colour of how it is fed: well, by its battery, by the last of its battery. */
    static Color colour(Hardware.Power power) {
        return KuboCard.terminal(power.low() ? KuboCard.RED : power.onBattery() ? KuboCard.AMBER : KuboCard.GREEN);
    }

    static String words(Hardware.Power power) {
        return power.onBattery() ? t("mains cut") : t("on the mains");
    }

    /**
     * @param top where the box of the machine ends
     * @param t   seconds, for the light
     */
    static void draw(GraphicsContext gc, Hardware.Power power, double x, double top, double wide, double t) {
        Color colour = colour(power);
        double left = Math.round(x);
        double cord = left + 20.5;
        double battery = Math.round(top + CORD);
        double socket = battery + BATTERY + CORD;
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
        gc.setLineWidth(1.2);
        gc.strokeLine(cord, top, cord, battery);
        if (power.onBattery()) {
            double middle = battery + BATTERY + CORD / 2;
            gc.strokeLine(cord, battery + BATTERY, cord, middle - 5);
            gc.strokeLine(cord, middle + 5, cord, socket);
            gc.setStroke(KuboCard.terminal(KuboCard.RED));
            gc.setLineWidth(1.6);
            gc.strokeLine(cord - 3.5, middle - 3.5, cord + 3.5, middle + 3.5);
            gc.strokeLine(cord - 3.5, middle + 3.5, cord + 3.5, middle - 3.5);
        } else {
            gc.strokeLine(cord, battery + BATTERY, cord, socket);
        }
        Flow.Strand feeds = Flow.Strand.line(cord, power.onBattery() ? battery : socket, cord, top);
        Flow.pulse(gc, feeds, t * Flow.LIGHT_SPEED % CYCLE, 12, colour);
        battery(gc, power, left, battery, Math.round(wide) - 5, colour);
        socket(gc, cord, socket + SOCKET / 2, power.onBattery() ? Flow.QUIET : colour);
        text(gc, words(power), cord + 17, socket + SOCKET / 2, colour);
    }

    /** As full as it is, with what is left in it: the share, and the time when it says it. */
    private static void battery(GraphicsContext gc, Hardware.Power power, double x, double y, double wide,
                                Color colour) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x + 0.5, y + 0.5, wide - 1, BATTERY - 1, 8, 8);
        gc.setFill(colour);
        gc.fillRoundRect(x + wide, y + BATTERY / 2 - 6, 3.5, 12, 2, 2);
        double share = Math.max(0, Math.min(1, power.charge() / 100.0));
        double full = Math.round((wide - 6) * share);
        if (full > 0) {
            gc.setFill(colour.deriveColor(0, 1, 1, 0.22));
            gc.fillRoundRect(x + 3, y + 3, full, BATTERY - 6, 5, 5);
            gc.setFill(colour);
            gc.fillRect(x + 2 + full, y + 4, 1, BATTERY - 8);
        }
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.85));
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y + 0.5, wide - 1, BATTERY - 1, 8, 8);
        String charge = power.charge() < 0 ? "—" : t("{0} %", power.charge());
        text(gc, charge, x + 10, y + BATTERY / 2, Flow.TEXT);
        if (power.seconds() >= 0) {
            String holds = Parts.duration(power.seconds());
            double room = wide - 28 - Flow.width(charge, Flow.SMALL);
            if (Flow.width(holds, Flow.SMALL) <= room) {
                text(gc, holds, x + wide - 9 - Flow.width(holds, Flow.SMALL), y + BATTERY / 2, KuboCard.LIGHT);
            }
        }
    }

    private static void socket(GraphicsContext gc, double x, double y, Color colour) {
        double half = SOCKET / 2 - 0.5;
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x - half, y - half, 2 * half, 2 * half, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x - half, y - half, 2 * half, 2 * half, 6, 6);
        gc.strokeOval(x - 6.5, y - 6.5, 13, 13);
        gc.setFill(colour);
        gc.fillOval(x - 3.9, y - 1.2, 2.4, 2.4);
        gc.fillOval(x + 1.5, y - 1.2, 2.4, 2.4);
    }

    private static void text(GraphicsContext gc, String words, double x, double y, Color colour) {
        gc.setFont(Flow.SMALL);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
