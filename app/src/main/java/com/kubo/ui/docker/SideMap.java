package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;

/** What the panels beside the map have in common: what happened. */
abstract class SideMap extends SidePane {

    /** What happened to one of them, the last first. */
    protected final void moments(GraphicsContext gc, List<Moment> its, Yard yard, double w, double y, int many, Runnable all) {
        head(gc, t("what happened"), MapSigns.CYAN, "", w, y);
        if (many < its.size()) {
            wordTo(gc, t("everything"), w, y, MUTED, all);
        }
        double at = y + 31;
        if (its.isEmpty()) {
            write(gc, t("nothing in a month"), 0, at, QUIET, FineSigns.SAID);
        }
        List<Moment> shown = its.subList(0, Math.min(many, its.size()));
        double hours = hours(shown, yard, 58);
        for (Moment one : shown) {
            write(gc, BoxWords.when(one.at(), yard.at()), 0, at, QUIET, FineSigns.SAID);
            write(gc, cut(BoxWords.said(one), FineSigns.SAID, w - hours), hours, at, BoxWords.ink(one), FineSigns.SAID);
            at += 17;
        }
    }

    /** How much room the hours and the days take, as wide as the longest. */
    protected static double hours(List<Moment> its, Yard yard, double least) {
        return Math.max(least, its.stream().mapToDouble(one -> width(BoxWords.when(one.at(), yard.at()), FineSigns.SAID)).max().orElse(0) + 14);
    }
}
