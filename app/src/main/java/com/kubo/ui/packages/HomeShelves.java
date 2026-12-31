package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.HomeProgram;
import com.kubo.ui.ClickMap;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Spinner;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The programs of this computer: those a new version waits for, each with the step it would take, then the others in columns.
 */
final class HomeShelves extends ClickMap {

    /** What one of them is told to do. */
    enum Act {
        UPGRADE, INSTALL, REMOVE
    }

    private static final double ROW = 24;
    private static final double STEP = 30;
    private static final double HEAD = 30;
    private static final double GAP = 26;
    private static final double COLUMN = 330;

    private final Consumer<HomeProgram> pick;
    private final Consumer<HomeProgram> upgrade;
    private final Consumer<HomeProgram> install;
    private String keeper = "";
    private List<HomeProgram> programs = List.of();
    private List<HomeProgram> found = List.of();
    private String wanted = "";
    private boolean looking;
    private String chosen;
    /** What is being changed, by its id, or empty for all that waits; null for nothing. */
    private String busy;
    private double tall;

    HomeShelves(Consumer<HomeProgram> pick, Consumer<HomeProgram> upgrade, Consumer<HomeProgram> install) {
        super(true);
        this.pick = pick;
        this.upgrade = upgrade;
        this.install = install;
    }

    void show(String keeper, List<HomeProgram> programs, List<HomeProgram> found, String wanted, boolean looking, String chosen, String busy) {
        this.keeper = keeper;
        this.programs = programs;
        this.found = found;
        this.wanted = wanted.strip().toLowerCase(Locale.ROOT);
        this.looking = looking;
        this.chosen = chosen;
        this.busy = busy;
        paint();
    }

    private List<HomeProgram> shown(java.util.function.Predicate<HomeProgram> which) {
        return programs.stream().filter(which).filter(one -> wanted.isEmpty() || one.name().toLowerCase(Locale.ROOT).contains(wanted)
                || one.id().toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }

    @Override
    protected double content(double width) {
        return tall;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        double y = 12 - offset();
        double end = w - 12;
        List<HomeProgram> waits = shown(HomeProgram::waits);
        if (!waits.isEmpty()) {
            heading(gc, t("a new version waits"), KuboCard.AMBER, Integer.toString(waits.size()), 0, end, y);
            y = steps(gc, waits, y + HEAD, end, t);
        }
        if (!wanted.isEmpty() && (looking || !found.isEmpty())) {
            heading(gc, t("can be installed"), KuboCard.GREEN, looking ? Spinner.glyph(t) : Integer.toString(found.size()), 0, end, y);
            y = columns(gc, found, y + HEAD, end, t, true);
        }
        List<HomeProgram> followed = shown(one -> one.followed() && !one.waits());
        if (!followed.isEmpty()) {
            heading(gc, t("followed by {0}", keeper), KuboCard.CYAN, Integer.toString(followed.size()), 0, end, y);
            y = columns(gc, followed, y + HEAD, end, t, false);
        }
        List<HomeProgram> others = shown(one -> !one.followed() && !one.waits());
        if (!others.isEmpty()) {
            heading(gc, t("installed another way"), KuboCard.GREY, Integer.toString(others.size()), 0, end, y);
            y = columns(gc, others, y + HEAD, end, t, false);
        }
        if (waits.isEmpty() && followed.isEmpty() && others.isEmpty() && found.isEmpty() && !looking) {
            write(gc, t("nothing of that name"), 0, y, MUTED, SMALL);
            y += ROW;
        }
        tall = y + offset();
    }

    /** From the version that is here to the one that waits. */
    private double steps(Brush gc, List<HomeProgram> all, double top, double end, double t) {
        int many = Math.max(1, (int) ((end + GAP) / 560));
        double wide = (end - GAP * (many - 1)) / many;
        double versions = 0;
        for (HomeProgram one : all) {
            versions = Math.max(versions, Math.min(124, width(version(one), SMALL)));
        }
        int rows = (all.size() + many - 1) / many;
        for (int i = 0; i < all.size(); i++) {
            HomeProgram one = all.get(i);
            double x = i / rows * (wide + GAP);
            double y = top + i % rows * STEP;
            boolean mine = busy != null && (busy.isEmpty() || busy.equals(one.id()));
            back(gc, one, x, y, wide, STEP);
            String verb = t("update");
            double verbs = width(verb, SMALL) + 12;
            double name = wide * 0.42;
            write(gc, cut(one.name(), NAME, name), x + 8, y, TEXT, NAME);
            double from = x + 8 + name + 12;
            write(gc, cut(version(one), SMALL, versions), from, y, MUTED, SMALL);
            double line = from + versions + 10;
            double arrow = line + 26;
            line(gc, line, y, arrow, y, faded(KuboCard.AMBER, mine ? 0.9 : 0.55));
            gc.strokeLine(arrow - 5, Math.round(y) - 3.5, arrow, Math.round(y) + 0.5);
            gc.strokeLine(arrow - 5, Math.round(y) + 4.5, arrow, Math.round(y) + 0.5);
            write(gc, cut(one.next(), SMALL, x + wide - verbs - arrow - 20), arrow + 10, y, KuboCard.AMBER, SMALL);
            if (mine) {
                writeTo(gc, Spinner.glyph(t), x + wide - 6, y, KuboCard.AMBER, NAME);
            } else if (busy == null) {
                verb(gc, verb, x + wide - verbs, y, KuboCard.AMBER, () -> upgrade.accept(one));
            }
        }
        return top + rows * STEP + 16;
    }

    private double columns(Brush gc, List<HomeProgram> all, double top, double end, double t, boolean fresh) {
        int many = Math.max(1, (int) ((end + GAP) / (COLUMN + GAP)));
        double wide = (end - GAP * (many - 1)) / many;
        int rows = (all.size() + many - 1) / many;
        for (int i = 0; i < all.size(); i++) {
            HomeProgram one = all.get(i);
            double x = i / rows * (wide + GAP);
            double y = top + i % rows * ROW;
            back(gc, one, x, y, wide, ROW);
            double right = x + wide - 6;
            if (one.id().equals(busy)) {
                right -= writeTo(gc, Spinner.glyph(t), right, y, KuboCard.GREEN, NAME) + 10;
            } else if (fresh && busy == null) {
                String verb = t("install");
                right -= width(verb, SMALL);
                verb(gc, verb, right, y, KuboCard.GREEN, () -> install.accept(one));
                right -= 14;
            }
            String version = cut(version(one), SMALL, wide * 0.34);
            right -= writeTo(gc, version, right, y, QUIET, SMALL) + 12;
            write(gc, cut(one.name(), NAME, right - x - 8), x + 8, y, one.id().equals(chosen) ? TEXT : Color.web("#c9c9d6"), NAME);
        }
        return top + rows * ROW + 16;
    }

    private void back(Brush gc, HomeProgram one, double x, double y, double wide, double tall) {
        boolean on = one.id().equals(chosen);
        boolean hot = hit(x, y - tall / 2, wide, tall, () -> pick.accept(one));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(x, y - tall / 2, wide, tall);
        }
        if (on) {
            gc.setFill(one.waits() ? KuboCard.AMBER : one.followed() ? KuboCard.CYAN : KuboCard.GREY);
            gc.fillRect(x, y - tall / 2, 2, tall);
        }
    }

    /** Some do not say which one they are. */
    private static String version(HomeProgram one) {
        return one.version().equals("Unknown") ? "?" : one.version();
    }

    /** The first ones a search leaves. */
    List<HomeProgram> first() {
        List<HomeProgram> all = new ArrayList<>(shown(one -> true));
        all.addAll(found);
        return all;
    }
}
