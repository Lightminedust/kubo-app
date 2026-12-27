package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ActionPreview;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;

/**
 * What becomes of a service, as the choices make it: a line for each thing that can happen to it, read from left to right.
 * What it did before is on the left of the moment, what it does after on the right.
 */
final class RestartFlow extends Flow {

    /**
     * @param before whether it ran until then
     * @param pause  what stands between that moment and its coming back, empty for nothing
     * @param after  whether it runs then
     */
    private record Case(Glyph.Kind sign, Color colour, String words, boolean before, String pause, boolean after) {
    }

    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final double SIDE = 18;
    private static final double HEAD = 34;
    private static final double ROW = 32;
    private static final double BEFORE = 104;
    private static final double GAP = 92;

    private String name = "";
    private String under = "";
    private Boolean boot;
    private Boolean now;
    private String policy = "on-failure";
    private int wait = 5;

    /** @param starts whether what starts it is to be said too */
    RestartFlow(boolean starts) {
        super(HEAD + (starts ? 4 : 2) * ROW + 6, false);
    }

    /**
     * @param under who runs it and where, or empty
     * @param boot  whether it starts at boot, null when the drawing does not say
     * @param now   whether it starts now, null when the drawing does not say
     * @param wait  seconds before it comes back, or -1 when not known
     */
    void show(String name, String under, Boolean boot, Boolean now, String policy, int wait) {
        this.name = name == null ? "" : name;
        this.under = under == null ? "" : under;
        this.boot = boot;
        this.now = now;
        this.policy = policy == null ? "" : policy;
        this.wait = wait;
        paint();
    }

    private List<Case> cases() {
        List<Case> all = new ArrayList<>();
        if (boot != null) {
            all.add(new Case(Glyph.Kind.RESTART, MapSigns.DIM, t("at boot"), false, "", boot));
        }
        if (now != null) {
            all.add(new Case(Glyph.Kind.PULSE, MapSigns.DIM, t("now"), false, "", now));
        }
        String gap = wait < 0 ? "" : wait == 0 ? t("at once") : t("{0} s", wait);
        all.add(new Case(Glyph.Kind.CROSS, KuboCard.RED, t("an error"), true, gap, !policy.equals("no") && !policy.isEmpty()));
        all.add(new Case(Glyph.Kind.CHECK, KuboCard.CYAN, t("its end"), true, gap, policy.equals("always")));
        return all;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        List<Case> cases = cases();
        double at = SIDE;
        if (!name.isEmpty()) {
            at += write(gc, name, at, 19, TEXT, NAME) + 12;
        }
        write(gc, under, at, 19, MUTED, SMALL);
        double words = cases.stream().mapToDouble(one -> width(one.words(), LABEL)).max().orElse(0);
        double from = Math.round(SIDE + 22 + words + 20);
        double moment = from + BEFORE;
        double y = HEAD;
        for (Case one : cases) {
            Glyph.draw(gc, one.sign(), SIDE, y + ROW / 2 - 6.5, 13, one.colour());
            write(gc, one.words(), SIDE + 22, y + ROW / 2, TEXT, LABEL);
            double top = y + (ROW - ActionPreview.BLOCK) / 2;
            if (one.before()) {
                ActionPreview.runs(gc, from, top, BEFORE - 7, t("running"), true, false);
            } else {
                ActionPreview.down(gc, from, top, BEFORE - 7, "", MUTED);
            }
            gc.setStroke(one.colour().deriveColor(0, 1, 1, 0.8));
            gc.setLineWidth(1.4);
            gc.strokeLine(moment + 0.5, y + 4, moment + 0.5, y + ROW - 4);
            double next = moment + 8;
            if (one.after() && !one.pause().isEmpty()) {
                ActionPreview.down(gc, next, top, GAP, one.pause(), MapSigns.AMBER);
                next += GAP + 6;
            }
            if (one.after()) {
                ActionPreview.runs(gc, next, top, w - SIDE - next, t("running"), false, true);
            } else {
                ActionPreview.down(gc, next, top, w - SIDE - next, t("stays down"), one.before() ? KuboCard.RED : MUTED);
            }
            y += ROW;
        }
    }

    private static double write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        text(gc, "", x, y, colour);
        gc.setFont(font);
        gc.fillText(words, x, y);
        return width(words, font);
    }
}
