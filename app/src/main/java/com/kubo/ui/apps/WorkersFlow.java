package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * What PM2 will run, drawn: requests arriving on the app's port and spread over its workers, each worker sitting
 * on a core of the machine, the memory each may use before PM2 restarts it, and whether it all comes back after a
 * reboot. "Cluster mode, 4 instances" is four boxes sharing one port, on four lit cores.
 */
final class WorkersFlow extends Flow {

    /** A memory limit the drawing says nothing of, when it is not known. */
    static final int NOT_SAID = -1;

    private static final int SHOWN = 6;
    private final int cores;
    private int workers = 1;
    private int port;
    private int limit;
    private boolean save = true;
    private String name = "";

    WorkersFlow(int cores) {
        super(170);
        this.cores = Math.max(1, cores);
    }

    /**
     * @param workers how many, 0 for one per core
     * @param limit   the memory each may use in MB, 0 for none, {@link #NOT_SAID} to say nothing of it
     */
    void show(String name, int workers, int port, int limit, boolean save) {
        this.name = name == null ? "" : name;
        this.workers = workers == 0 ? cores : Math.max(1, workers);
        this.port = port;
        this.limit = limit;
        this.save = save;
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double mid = (h - 34) / 2 + 4;
        boolean cluster = workers > 1;
        Color colour = KuboCard.CYAN;

        source(gc, Glyph.Kind.PULSE, 16, mid, colour, t("requests"));
        double portX = w * 0.3;
        path(gc, 116, mid, portX, mid, colour, true, t, 0);
        box(gc, portX, mid - 20, 86, 40, colour, port > 0 ? ":" + port : t("its port"), cluster ? t("shared") : "");

        // The workers, one box each, fed in turn from the port.
        int shown = Math.min(SHOWN, workers);
        double boxX = w - 170;
        double gap = Math.min(26, (h - 50) / shown);
        double first = mid - gap * (shown - 1) / 2;
        for (int i = 0; i < shown; i++) {
            double y = first + i * gap;
            path(gc, portX + 86, mid, boxX, y, colour, true, t, i / (double) shown);
            boolean last = i == shown - 1 && workers > SHOWN;
            gc.setFill(WELL);
            gc.fillRoundRect(boxX, y - 9, 150, 18, 8, 8);
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokeRoundRect(boxX, y - 9, 150, 18, 8, 8);
            text(gc, last ? t("+{0} more", workers - SHOWN + 1) : "#" + i + "  " + fit(name.isEmpty() ? "worker" : name,
                    limit < 0 ? 118 : 70, 6.4), boxX + 8, y, TEXT);
            if (limit >= 0) {
                // Its memory, and the line past which PM2 restarts it.
                double barX = boxX + 104;
                gc.setFill(Color.web("#1c1c24"));
                gc.fillRect(barX, y - 2, 38, 4);
                gc.setFill(colour.deriveColor(0, 1, 1, 0.6));
                gc.fillRect(barX, y - 2, 14 + 6 * Math.sin(t * 0.8 + i), 4);
                if (limit > 0) {
                    gc.setFill(KuboCard.RED);
                    gc.fillRect(barX + 30, y - 5, 1.6, 10);
                }
            }
        }
        if (limit >= 0) {
            String memory = limit > 0 ? t("restart past {0}", AppsBoard.bytes((long) limit << 20)) : t("no memory limit");
            text(gc, memory, w - 16 - width(memory, SMALL), 12, limit > 0 ? KuboCard.RED : QUIET);
        }

        // The cores: one cell each, lit where a worker runs.
        double cellsY = h - 22;
        double cellW = Math.min(18, (w * 0.5) / cores - 4);
        text(gc, t("cores"), 16, cellsY + 5, QUIET);
        double cellsX = 16 + width(t("cores"), SMALL) + 14;
        for (int i = 0; i < cores; i++) {
            double x = cellsX + i * (cellW + 4);
            boolean used = i < workers;
            gc.setFill(used ? colour.deriveColor(0, 1, 1, 0.55) : Color.web("#1c1c24"));
            gc.fillRoundRect(x, cellsY, cellW, 10, 3, 3);
        }
        if (workers > cores) {
            text(gc, t("{0} processes on {1} cores", workers, cores), cellsX + cores * (cellW + 4) + 8, cellsY + 5,
                    KuboCard.AMBER);
        }
        String after = save ? t("after reboot") : t("not after reboot");
        tag(gc, w - 40 - width(after, SMALL), cellsY + 5, save ? KuboCard.GREEN : QUIET, Glyph.Kind.RESTART, after);
    }
}
