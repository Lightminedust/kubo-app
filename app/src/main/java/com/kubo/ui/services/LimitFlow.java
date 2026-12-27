package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Figures;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

/**
 * The two limits of a service: the memory it holds filling towards a wall it may not go past, and the cores it may
 * use. Without a limit there is no wall and the line goes on.
 */
final class LimitFlow extends Flow {

    private long used = -1;
    private long limit = -1;
    private int cpu = -1;
    private boolean memoryChanged;
    private boolean cpuChanged;

    LimitFlow() {
        super(148);
    }

    /**
     * @param used  bytes held now, -1 when not known
     * @param limit bytes it may not go past, -1 for none
     * @param cpu   percent of one core it may use, -1 for none
     */
    void show(long used, long limit, boolean memoryChanged, int cpu, boolean cpuChanged) {
        this.used = used;
        this.limit = limit;
        this.cpu = cpu;
        this.memoryChanged = memoryChanged;
        this.cpuChanged = cpuChanged;
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double left = 122;
        double right = w - 96;
        double y1 = h * 0.26;
        double y2 = h * 0.76;

        // Memory.
        boolean over = limit > 0 && used > limit;
        source(gc, Glyph.Kind.SERVER, 14, y1, over ? KuboCard.RED : KuboCard.CYAN, t("memory"));
        double most = Math.max(Math.max(used * 2.0, limit * 1.35), 256L << 20);
        track(gc, left, right, y1, limit < 0);
        if (used > 0) {
            double x = left + (right - left) * Math.min(1, used / most);
            gc.setFill((over ? KuboCard.RED : KuboCard.CYAN).deriveColor(0, 1, 1, 0.28));
            gc.fillRect(left, y1 - 5, x - left, 10);
            gc.setFill(over ? KuboCard.RED : KuboCard.CYAN);
            gc.fillRect(x - 1, y1 - 7, 2, 14);
            centred(gc, Figures.bytes(used), x, y1 - 17, TEXT, left, right);
        }
        if (limit > 0) {
            double x = left + (right - left) * Math.min(1, limit / most);
            wall(gc, x, y1 - 13, y1 + 13, over ? KuboCard.RED : KuboCard.AMBER, null, memoryChanged);
            centred(gc, Figures.bytes(limit), x, y1 + 22, over ? KuboCard.RED : KuboCard.AMBER, left, right);
        }
        text(gc, limit < 0 ? t("no limit") : over ? t("already over") : "", right + 14, y1, over ? KuboCard.RED
                : MUTED);

        // The processor, in cores.
        source(gc, Glyph.Kind.WRENCH, 14, y2, KuboCard.CYAN, t("processor"));
        int cores = Math.max(2, (int) Math.ceil(cpu * 1.3 / 100.0));
        track(gc, left, right, y2, cpu < 0);
        for (int i = 1; i <= cores; i++) {
            double x = left + (right - left) * i / cores;
            gc.setStroke(Color.web("#33333f"));
            gc.setLineWidth(1);
            gc.strokeLine(x, y2 - 5, x, y2 + 5);
            centred(gc, i == 1 ? t("1 core") : t("{0} cores", i), x, y2 + 20, QUIET, left, right + 20);
        }
        if (cpu > 0) {
            double x = left + (right - left) * Math.min(1, cpu / (cores * 100.0));
            gc.setFill(KuboCard.CYAN.deriveColor(0, 1, 1, 0.28));
            gc.fillRect(left, y2 - 5, x - left, 10);
            wall(gc, x, y2 - 13, y2 + 13, KuboCard.AMBER, null, cpuChanged);
            centred(gc, cpu + " %", x, y2 - 20, KuboCard.AMBER, left, right);
        }
        text(gc, cpu < 0 ? t("no limit") : "", right + 14, y2, MUTED);
    }

    private static void track(GraphicsContext gc, double left, double right, double y, boolean open) {
        gc.setStroke(Color.web("#2a2a36"));
        gc.setLineWidth(1);
        gc.strokeLine(left, y, right - (open ? 22 : 0), y);
        if (open) {
            // No wall: the line goes on.
            gc.setLineDashes(3, 4);
            gc.strokeLine(right - 22, y, right + 6, y);
            gc.setLineDashes();
        }
    }

    private static void centred(GraphicsContext gc, String words, double x, double y, Color colour, double left,
                                double right) {
        double half = width(words, SMALL) / 2;
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(words, Math.max(left + half, Math.min(right + 40 - half, x)), y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
