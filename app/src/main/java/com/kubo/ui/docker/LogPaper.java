package com.kubo.ui.docker;

import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What containers write, drawn as the sheets that are kept of it. */
final class LogPaper {

    static final double WIDE = 25;
    static final double TALL = 34;

    private LogPaper() {
    }

    /** How big one of its files may grow, null when nothing says so. */
    static Double most(Log log) {
        return log == null || log.most().isEmpty() ? null : LimitSheet.size(log.most());
    }

    /** How many files are kept of it. */
    static int files(Log log) {
        try {
            return log == null || log.files().isEmpty() ? 1 : Math.max(1, Integer.parseInt(log.files().strip()));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** Whether Docker writes it to files of its own, which is what it does unless it is told otherwise. */
    static boolean plain(Log log) {
        return log == null || log.driver().isEmpty() || log.driver().equals("json-file");
    }

    /**
     * @param full how much of it is written on, from 0 to 1
     * @param torn it goes on for ever
     */
    static void sheet(GraphicsContext gc, double x, double y, double scale, Color colour, double full, boolean torn) {
        double wide = WIDE * scale;
        double tall = TALL * scale;
        double cut = 7 * scale;
        double[] xs = torn ? new double[]{x, x + wide, x + wide, x + wide * 0.75, x + wide * 0.5, x + wide * 0.25, x}
                : new double[]{x, x + wide - cut, x + wide, x + wide, x};
        double[] ys = torn ? new double[]{y, y, y + tall, y + tall - cut, y + tall, y + tall - cut, y + tall}
                : new double[]{y, y, y + cut, y + tall, y + tall};
        gc.setFill(MapSigns.faded(colour, 0.08));
        gc.fillPolygon(xs, ys, xs.length);
        int lines = 6;
        int lit = full <= 0 ? 0 : (int) Math.max(1, Math.round(full * lines));
        for (int i = 0; i < lines; i++) {
            gc.setFill(MapSigns.faded(colour, i < lit ? 0.9 : 0.22));
            gc.fillRect(x + 4 * scale, y + (6 + i * 4) * scale, (i % 3 == 1 ? 11 : 15) * scale, 1.7 * scale);
        }
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokePolygon(xs, ys, xs.length);
    }
}
