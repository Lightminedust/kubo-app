package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.trust.Power;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * An account's doors, drawn: whoever holds a key on the left, each line going through sshd's wall into the
 * account, whose box takes the colour of what it reaches. A door sshd keeps shut stops on the wall with a cross; the
 * door about to be closed stops before it, dashed, the way it will be.
 */
final class DoorPicture extends Flow {

    /**
     * One line into the account.
     *
     * @param stranger true for a key nobody known holds
     * @param closing  true for the door about to be taken out
     */
    record Source(String name, boolean stranger, boolean closing) {
    }

    private static final double ROW = 22;

    private final List<Source> sources;
    private final String account;
    private final String place;
    private final Power power;
    /** Why sshd keeps the account out, empty when it lets it in, null when it was not read. */
    private final String shut;

    DoorPicture(List<Source> sources, String account, String place, Power power, String shut) {
        super(Math.max(96, 30 + sources.size() * ROW));
        this.sources = List.copyOf(sources);
        this.account = account;
        this.place = place;
        this.power = power;
        this.shut = shut;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        Color reach = TrustMap.colour(power);
        Color grey = KuboCard.terminal(KuboCard.GREY);
        boolean kept = shut != null && !shut.isEmpty();
        double wallX = Math.round(w * 0.56);
        double boxW = Math.min(170, w - wallX - 40);
        double boxX = w - boxW - 6;
        double mid = h / 2 + 6;
        double top = 22;

        // The wall sshd is, with what it does when it keeps the account out.
        wall(gc, wallX, top, h - 8, kept ? KuboCard.terminal(KuboCard.RED) : grey, Glyph.Kind.LOCK, shut == null);
        text(gc, "sshd", wallX + 10, top - 8, MUTED);

        double first = mid - (sources.size() - 1) * ROW / 2;
        boolean anyIn = false;
        for (int i = 0; i < sources.size(); i++) {
            Source source = sources.get(i);
            double y = first + i * ROW;
            Color colour = source.stranger() ? KuboCard.terminal(KuboCard.RED) : TEXT;
            String name = fit(source.name(), SMALL, wallX - 70);
            dot(gc, 10, y, source.stranger() ? colour : grey, name);
            double from = 22 + width(name, SMALL) + 8;
            if (source.closing()) {
                proposed(gc, from, y, wallX - 18, mid, reach);
                stop(gc, wallX - 14, mid - (mid - y) * 0.12, KuboCard.terminal(KuboCard.RED));
            } else if (kept) {
                path(gc, from, y, wallX - 3, mid, reach, false, t, i * 0.31);
                stop(gc, wallX - 12, mid, KuboCard.terminal(KuboCard.RED));
            } else {
                path(gc, from, y, wallX - 3, mid, reach, true, t, i * 0.31);
                anyIn = true;
            }
        }
        if (sources.isEmpty()) {
            text(gc, t("no door"), 10, mid, MUTED);
        }
        path(gc, wallX + 3, mid, boxX, mid, reach, anyIn, t, 0.5);
        String under = place + (power == Power.PLAIN ? "" : " · " + TrustMap.word(power));
        box(gc, boxX, mid - 20, boxW, 40, reach, account, under);
        if (kept) {
            text(gc, fit(t(shut), SMALL, boxX - wallX - 14), wallX + 10, h - 12, KuboCard.terminal(KuboCard.RED));
        }
    }
}
