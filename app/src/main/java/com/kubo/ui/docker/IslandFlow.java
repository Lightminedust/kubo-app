package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;

/** One of Docker's networks as the island it is on the map, with what a card is about to change on it. */
final class IslandFlow extends Flow {

    enum Change { JOIN, LEAVE, REMOVE, CREATE }

    private static final double ROW = 24;
    private static final int MOST = 4;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);

    private Change change = Change.CREATE;
    private String name = "";
    private List<String> members = List.of();
    private String who = "";
    private boolean internal;

    IslandFlow() {
        super(150, false);
    }

    /**
     * @param members who is on it now
     * @param who     who joins or leaves, empty for the others
     */
    void show(Change change, String name, List<String> members, String who, boolean internal) {
        this.change = change;
        this.name = name;
        this.members = members.stream().filter(one -> !one.equals(who)).toList();
        this.who = who;
        this.internal = internal;
        double height = change == Change.CREATE ? 132 : 64 + ROW * rows();
        setMinHeight(height);
        setPrefHeight(height);
        paint();
    }

    private int rows() {
        int others = Math.min(MOST, members.size());
        return Math.max(1, others + (change == Change.JOIN || change == Change.LEAVE ? 1 : 0));
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        boolean create = change == Change.CREATE;
        double left = create ? w * 0.42 : w * 0.2;
        double right = create ? w - 24 : w * 0.8;
        double top = 22;
        double bottom = h - 16;
        Color colour = change == Change.REMOVE ? KuboCard.RED : create ? KuboCard.CYAN : Heart.LILAC;
        gc.setFill(colour.deriveColor(0, 1, 1, 0.04));
        gc.fillRoundRect(left, top, right - left, bottom - top, 16, 16);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
        gc.setLineWidth(1);
        if (create || change == Change.REMOVE) {
            gc.setLineDashes(3, 4);
        }
        gc.strokeRoundRect(left + 0.5, top + 0.5, right - left - 1, bottom - top - 1, 16, 16);
        gc.setLineDashes();
        String said = fit(name.isEmpty() ? t("network") : name, right - left - 60, 7.4);
        double wide = width(said, NAME);
        gc.setFill(Color.web("#0b0b11"));
        gc.fillRect(left + 18, top - 5, wide + 12, 11);
        gc.setFont(NAME);
        gc.setFill(colour);
        gc.fillText(said, left + 24, top);

        if (create) {
            outside(gc, left, (top + bottom) / 2);
            return;
        }
        double spine = Math.round(left + 34) + 0.5;
        double y = top + 24;
        int others = Math.min(MOST, members.size());
        double last = y + ROW * Math.max(0, others - 1);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.5));
        if (others > 1) {
            gc.strokeLine(spine, y, spine, last);
        }
        for (int i = 0; i < others; i++, y += ROW) {
            String more = i == others - 1 && members.size() > others ? "  +" + (members.size() - others) : "";
            ring(gc, spine, y, colour);
            text(gc, fit(members.get(i), right - spine - 60, 6.4) + more, spine + 18, y, TEXT);
        }
        if (change == Change.JOIN) {
            gc.setStroke(KuboCard.CYAN.deriveColor(0, 1, 1, 0.8));
            gc.setLineDashes(3, 4);
            if (others > 0) {
                gc.strokeLine(spine, y - ROW, spine, y);
            }
            gc.setLineDashes();
            ring(gc, spine, y, KuboCard.CYAN);
            text(gc, fit(who.isEmpty() ? "…" : who, right - spine - 60, 6.4), spine + 18, y,
                    who.isEmpty() ? MUTED : KuboCard.CYAN);
        } else if (change == Change.LEAVE) {
            gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.8));
            gc.setLineDashes(3, 4);
            if (others > 0) {
                gc.strokeLine(spine, y - ROW + 5, spine, y - 5);
                gc.setLineDashes();
                stop(gc, spine, y - ROW / 2, KuboCard.RED);
            }
            String gone = fit(who, right - spine - 60, 6.4);
            text(gc, gone, spine + 18, y, KuboCard.RED);
            gc.setLineDashes(3, 4);
            gc.strokeLine(spine + 26 + width(gone, SMALL), y, right + 26, y);
            gc.setLineDashes();
            ring(gc, right + 32, y, KuboCard.RED);
        } else if (change == Change.REMOVE) {
            stop(gc, (left + right) / 2, (top + bottom) / 2, KuboCard.RED);
        }
    }

    /** Whether what stands on it reaches the outside. */
    private void outside(GraphicsContext gc, double left, double y) {
        Color colour = internal ? KuboCard.AMBER : KuboCard.GREEN;
        source(gc, Glyph.Kind.GLOBE, 10, y, colour, t("the internet"));
        double from = 44 + width(t("the internet"), SMALL) + 10;
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
        gc.setLineWidth(1);
        if (internal) {
            gc.setLineDashes(3, 4);
        }
        gc.strokeLine(from, Math.round(y) + 0.5, left - 5, Math.round(y) + 0.5);
        gc.setLineDashes();
        if (internal) {
            stop(gc, left - 22, Math.round(y) + 0.5, colour);
        } else {
            ring(gc, left, y, colour);
        }
        for (int i = 0; i < 3; i++) {
            ring(gc, left + 60 + i * 46, y, KuboCard.CYAN);
            if (i > 0) {
                gc.setStroke(KuboCard.CYAN.deriveColor(0, 1, 1, 0.5));
                gc.strokeLine(left + 60 + (i - 1) * 46 + 5, Math.round(y) + 0.5, left + 60 + i * 46 - 5,
                        Math.round(y) + 0.5);
            }
        }
    }

    private static void ring(GraphicsContext gc, double x, double y, Color colour) {
        gc.setFill(WELL);
        gc.fillOval(x - 4, y - 4, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeOval(x - 3.5, y - 3.5, 7, 7);
    }
}
