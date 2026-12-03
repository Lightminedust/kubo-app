package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

/**
 * The life of a service as the choices make it: what starts it on the left, the program in the middle as the account
 * it runs under, and on the right its two ways to end. Each comes back round to it after the wait chosen, or stays
 * on a cross.
 */
final class RestartFlow extends Flow {

    private String name = "";
    private String under = "";
    private Boolean boot;
    private Boolean now;
    private String policy = "on-failure";
    private int wait = 5;

    RestartFlow() {
        super(164);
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

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        boolean sources = boot != null || now != null;
        double left = 18;
        double boxW = Math.min(190, w * 0.3);
        double boxX = sources ? Math.max(150, w * 0.27) : 40;
        double boxH = 48;
        double mid = h / 2;
        double boxTop = mid - boxH / 2;
        double boxRight = boxX + boxW;
        double endX = boxRight + Math.max(46, w * 0.09);
        double wordsX = endX + 22;

        boolean starts = false;
        if (boot != null) {
            double y = now == null ? mid : mid - 22;
            source(gc, Glyph.Kind.RESTART, left, y, boot ? KuboCard.GREEN : QUIET, t("at boot"));
            lane(gc, left + 34 + width(t("at boot"), SMALL) + 8, y, boxX, mid - (now == null ? 0 : 8), boot, t, 0);
            starts = boot;
        }
        if (now != null) {
            double y = boot == null ? mid : mid + 22;
            source(gc, Glyph.Kind.PULSE, left, y, now ? KuboCard.GREEN : QUIET, t("now"));
            lane(gc, left + 34 + width(t("now"), SMALL) + 8, y, boxX, mid + (boot == null ? 0 : 8), now, t, 0.4);
            starts |= now;
        }

        boolean afterError = !policy.equals("no") && !policy.isEmpty();
        boolean afterEnd = policy.equals("always");
        ending(gc, Glyph.Kind.CROSS, KuboCard.RED, t("an error"), boxRight, mid - 10, endX, mid - 38, wordsX,
                boxX + boxW / 2, boxTop, 14, afterError, t);
        ending(gc, Glyph.Kind.CHECK, KuboCard.CYAN, t("its end"), boxRight, mid + 10, endX, mid + 38, wordsX,
                boxX + boxW / 2, boxTop + boxH, h - 14, afterEnd, t);

        Color colour = !sources || starts ? KuboCard.GREEN : QUIET;
        box(gc, boxX, boxTop, boxW, boxH, colour, name.isEmpty() ? "…" : name, under);
    }

    private static void lane(GraphicsContext gc, double x1, double y1, double x2, double y2, boolean on, double t,
                             double offset) {
        if (on) {
            path(gc, x1, y1, x2, y2, KuboCard.GREEN, true, t, offset);
        } else {
            proposed(gc, x1, y1, x2, y2, QUIET);
            stop(gc, (x1 + x2) / 2, (y1 + y2) / 2, QUIET);
        }
    }

    /** One way to end: out of the box, then back round to it, or on a cross. */
    private void ending(GraphicsContext gc, Glyph.Kind sign, Color colour, String words, double x1, double y1,
                        double x2, double y2, double wordsX, double backX, double backY, double over, boolean back,
                        double t) {
        path(gc, x1, y1, x2, y2, colour, true, t, 0.2);
        sign(gc, sign, x2 + 2, y2 - 7, 14, colour);
        text(gc, words, wordsX, y2 - 7, TEXT);
        if (!back) {
            text(gc, t("stays down"), wordsX, y2 + 7, MUTED);
            return;
        }
        text(gc, wait < 0 ? t("comes back") : wait == 0 ? t("comes back at once") : t("comes back after {0} s", wait),
                wordsX, y2 + 7, KuboCard.GREEN);
        arc(gc, x2 + 8, y2 + (over < y2 ? -9 : 9), backX, backY, over * 2 - (y2 + backY) / 2, KuboCard.GREEN, true, t,
                0.6);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
