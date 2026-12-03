package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Flow;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;

/**
 * What Docker takes on the disk, lying down, and what is about to go lifted out of it: what stays on the left of the
 * line under it, what comes back on the right.
 */
final class DiskCut extends Flow {

    /** Something about to go. */
    record Slice(String name, long size) {
    }

    private static final double LIFT = 30;
    private static final double THICK = 24;
    private static final Font FIGURE = Font.font("Consolas", FontWeight.BOLD, 13);

    private long total;
    private List<Slice> taken = List.of();

    DiskCut() {
        super(124, false);
    }

    void show(long total, List<Slice> taken) {
        this.total = total;
        this.taken = taken.stream().sorted((a, b) -> Long.compare(b.size(), a.size())).toList();
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        long gone = taken.stream().mapToLong(Slice::size).sum();
        long all = Math.max(1, Math.max(total, gone));
        double left = 8;
        double wide = w - 16;
        double y = 56;
        // The slices as they were, then out of their place.
        double least = 3;
        double lifted = Math.min(wide * 0.94, taken.stream().mapToDouble(one -> Math.max(least, wide * one.size() / all))
                .sum());
        double stays = wide - lifted;
        gc.setFill(Heart.LILAC.deriveColor(0, 1, 1, 0.1));
        gc.fillRect(left, y, stays, THICK);
        gc.setStroke(Heart.LILAC.deriveColor(0, 1, 1, 0.7));
        gc.setLineWidth(1);
        gc.strokeRect(left + 0.5, y + 0.5, stays - 1, THICK - 1);
        gc.setStroke(KuboCard.AMBER.deriveColor(0, 1, 1, 0.35));
        gc.setLineDashes(2, 4);
        if (!taken.isEmpty()) {
            gc.strokeRect(left + stays + 0.5, y + 0.5, lifted - 1, THICK - 1);
        }
        gc.setLineDashes();

        double x = left + stays;
        double sum = taken.stream().mapToDouble(one -> Math.max(least, wide * one.size() / all)).sum();
        double nameEnd = left;
        for (Slice slice : taken) {
            double part = Math.max(least, wide * slice.size() / all) / Math.max(1, sum) * lifted;
            gc.setFill(KuboCard.AMBER.deriveColor(0, 1, 1, 0.16));
            gc.fillRect(x, y - LIFT, part - 1, THICK);
            gc.setStroke(KuboCard.AMBER.deriveColor(0, 1, 1, 0.85));
            gc.strokeRect(Math.round(x) + 0.5, y - LIFT + 0.5, Math.max(1, part - 2), THICK - 1);
            String name = fit(slice.name(), part - 10, 6.4);
            if (part > 46) {
                text(gc, name, x + 6, y - LIFT + THICK / 2, TEXT);
            } else if (nameEnd < x - 4 && taken.size() == 1) {
                // Too thin to be written in: named above it.
                String whole = slice.name();
                text(gc, whole, Math.min(x, left + wide - width(whole, SMALL)), y - LIFT - 10, MUTED);
            }
            x += part;
        }

        double under = y + THICK + 22;
        Color quiet = MUTED;
        String stay = t("{0} stays", Format.bytes(Math.max(0, total - gone)));
        gc.setFont(FIGURE);
        gc.setFill(TEXT);
        gc.fillText(stay, left, under);
        String back = gone > 0 ? t("{0} freed", Format.bytes(gone)) : t("nothing picked");
        gc.setFill(gone > 0 ? KuboCard.AMBER : quiet);
        gc.fillText(back, left + wide - width(back, FIGURE), under);
    }
}
