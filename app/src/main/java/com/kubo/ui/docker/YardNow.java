package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What there is to know of all the containers now: what to put right, which newer versions there are, what happened, and the disk. */
final class YardNow extends SideMap {

    /** How many of each there is room for. */
    private record Plan(int troubles, int fresh, int moments, double tall) {
    }

    private static final double TROUBLE = 36;
    private static final double FRESH = 23;
    private static final double MOMENT = 20;
    private static final double BETWEEN = 12;
    private static final double DISK = 48;
    private static final int FEW = 3;

    private Yard yard = Yard.EMPTY;
    private List<Trouble> troubles = List.of();
    private News news = News.NONE;
    private List<News.Fresh> fresh = List.of();
    private List<Moment> moments = List.of();
    private boolean measured;
    /** Everything there is to put right is told, however much. */
    private boolean all;
    private YardHands hands;

    void setHands(YardHands hands) {
        this.hands = hands;
    }

    /** @param measured whether what is on the disk is known */
    void show(Yard yard, List<Trouble> troubles, News news, List<Moment> moments, boolean measured) {
        this.yard = yard;
        this.troubles = troubles;
        this.news = news;
        this.moments = moments;
        this.measured = measured;
        fresh = news.fresh(yard);
        paint();
    }

    private Plan plan(double h) {
        int its = troubles.size();
        int newer = fresh.size();
        int happened = Math.min(24, moments.size());
        double fixed = 6 + TITLE + BETWEEN + TITLE + BETWEEN + TITLE + BETWEEN + DISK;
        double left = h - fixed;
        // Some of each first, then what is to put right, then the rest.
        int a = all ? its : Math.min(FEW, its);
        int b = Math.min(2, newer);
        int c = Math.min(FEW, happened);
        left -= Math.max(1, a) * (its == 0 ? FRESH : TROUBLE) + Math.max(1, b) * FRESH + Math.max(1, c) * MOMENT;
        while (a < its && left >= TROUBLE) {
            a++;
            left -= TROUBLE;
        }
        while (b < newer && b < 5 && left >= FRESH) {
            b++;
            left -= FRESH;
        }
        while (c < happened && left >= MOMENT) {
            c++;
            left -= MOMENT;
        }
        while (b < newer && left >= FRESH) {
            b++;
            left -= FRESH;
        }
        return new Plan(a, b, c, h - left);
    }

    @Override
    protected double content(double width) {
        return plan(getHeight()).tall();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Plan plan = plan(h);
        double y = -Math.round(offset()) + 6;
        y = wrong(gc, plan, w, y);
        y = newer(gc, plan, w, y + BETWEEN);
        y = happened(gc, plan, w, y + BETWEEN);
        disk(gc, w, y + BETWEEN);
    }

    // To put right

    private double wrong(GraphicsContext gc, Plan plan, double w, double y) {
        boolean grave = troubles.stream().anyMatch(Trouble::grave);
        head(gc, troubles.isEmpty() ? t("nothing to fix") : t("to fix"), troubles.isEmpty() ? MapSigns.GREEN : grave ? FineSigns.FAULT
                : MapSigns.AMBER, troubles.isEmpty() ? "" : String.valueOf(troubles.size()), w, y);
        if (plan.troubles() < troubles.size()) {
            wordTo(gc, t("all {0}", troubles.size()), w, y, MUTED, () -> {
                all = true;
                paint();
            });
        }
        y += TITLE;
        if (troubles.isEmpty()) {
            long up = yard.boxes().stream().filter(Box::runs).count();
            write(gc, yard.boxes().isEmpty() ? t("no container") : t("{0} of {1} up", up, yard.boxes().size()), 0, y - 4, QUIET, FineSigns.LINE);
            return y + FRESH - 6;
        }
        for (Trouble trouble : troubles.subList(0, plan.troubles())) {
            trouble(gc, trouble, w, y);
            y += TROUBLE;
        }
        return y - 6;
    }

    private void trouble(GraphicsContext gc, Trouble trouble, double w, double y) {
        Box box = trouble.box();
        Color ink = BoxWords.ink(trouble);
        boolean hot = hands != null && box != null && hit(0, y - 17, w, 34, () -> hands.open(box));
        if (box != null) {
            BoxSigns.box(gc, 0, y, 32, 22, ink, BoxWords.share(yard, box), box.runs() || box.broken() ? hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN
                    : BoxSigns.Look.OFF, BoxSigns.Cut.SMALL);
        } else if (trouble.kind() == Trouble.Kind.FULL) {
            BoxSigns.disc(gc, 7, y, 18, 20, ink, false);
        } else {
            MapSigns.shield(gc, 16, y, 19, 22, ink, true, true);
        }
        double x = 43;
        String cure = BoxWords.cure(trouble);
        double end = w - width(cure, FineSigns.SAID) - 14;
        if (box != null && !box.stack().isEmpty()) {
            String its = fit(box.stack(), FineSigns.PLAIN, 90);
            x += write(gc, its, x, y - 7.5, QUIET, FineSigns.PLAIN) + 7;
        }
        if (box != null) {
            x += write(gc, fit(box.called(), NAME, 150), x, y - 7.5, TEXT, NAME) + 9;
        }
        write(gc, cut(BoxWords.said(trouble, yard), FineSigns.LINE, end - x), x, y - 7.5, ink, FineSigns.LINE);
        write(gc, cut(BoxWords.detail(trouble, yard), FineSigns.SAID, end - 43), 43, y + 7.5, QUIET, FineSigns.SAID);
        wordTo(gc, cure, w, y, MapSigns.DIM, hands == null ? null : () -> hands.cure(trouble));
    }

    // Newer ones

    private double newer(GraphicsContext gc, Plan plan, double w, double y) {
        head(gc, t("new versions"), FineSigns.VIOLET, fresh.isEmpty() ? "" : String.valueOf(fresh.size()), w, y);
        Runnable see = hands == null ? null : hands::versions;
        if (news.working()) {
            writeTo(gc, t("{0} of {1} read", news.found().size(), news.asked()), w, y, QUIET, FineSigns.SAID);
        } else if (news.asked() == 0) {
            wordTo(gc, t("look for them"), w, y, MUTED, see);
        } else if (fresh.size() > plan.fresh()) {
            wordTo(gc, t("all {0}", fresh.size()), w, y, MUTED, see);
        } else if (fresh.size() > 1) {
            wordTo(gc, t("update all"), w, y, MUTED, hands == null ? null : hands::updateAll);
        } else {
            wordTo(gc, t("see"), w, y, MUTED, see);
        }
        y += TITLE;
        if (fresh.isEmpty()) {
            write(gc, news.asked() == 0 ? t("not looked for yet") : news.working() ? t("nothing newer so far")
                    : t("nothing newer, read at {0}", BoxWords.hour(news.at())), 0, y, QUIET, FineSigns.LINE);
            return y + FRESH;
        }
        for (News.Fresh one : fresh.subList(0, plan.fresh())) {
            one(gc, one, w, y);
            y += FRESH;
        }
        return y;
    }

    private void one(GraphicsContext gc, News.Fresh one, double w, double y) {
        Box box = one.boxes().get(0);
        String act = t("update");
        double end = w - width(act, FineSigns.SAID) - 14;
        BoxSigns.newer(gc, 5, y, FineSigns.VIOLET);
        double x = 20;
        x += write(gc, fit(BoxWords.program(one.found().image()), FineSigns.LINE, 112), x, y, TEXT, FineSigns.LINE) + 8;
        x += write(gc, fit(box.version().isEmpty() ? Box.tag(box.facts().image()) : box.version(), FineSigns.LINE, 62), x, y, MUTED,
                FineSigns.LINE) + 7;
        line(gc, x, y, x + 9, y, FineSigns.VIOLET);
        MapSigns.arrow(gc, x + 15, y, 1, FineSigns.VIOLET);
        x += 21;
        x += write(gc, fit(one.found().tag(), FineSigns.STRONG, 72), x, y, FineSigns.VIOLET, FineSigns.STRONG) + 14;
        List<String> where = one.boxes().size() > 1 ? List.of(t("{0} containers", one.boxes().size()))
                : List.of(BoxWords.whole(box.stack(), box.called()), box.called());
        // Its whole name where there is room for it, never a piece of one.
        double from = Math.max(x, 196);
        for (String its : where) {
            if (from + width(its, FineSigns.SAID) <= end) {
                write(gc, its, from, y, QUIET, FineSigns.SAID);
                break;
            }
        }
        wordTo(gc, act, w, y, MUTED, hands == null ? null : () -> hands.update(box));
    }

    // What happened

    private double happened(GraphicsContext gc, Plan plan, double w, double y) {
        head(gc, t("what happened"), MapSigns.CYAN, "", w, y);
        if (moments.size() > plan.moments()) {
            wordTo(gc, t("everything"), w, y, MUTED, hands == null ? null : () -> hands.past(null));
        }
        y += TITLE - 2;
        if (moments.isEmpty()) {
            write(gc, t("nothing in a month"), 0, y, QUIET, FineSigns.LINE);
            return y + MOMENT;
        }
        moments(gc, moments.subList(0, plan.moments()), yard, w, y, true, hands);
        return y + plan.moments() * MOMENT;
    }

    /** @param named whether each one says who it is about */
    private void moments(GraphicsContext gc, List<Moment> its, Yard yard, double w, double y, boolean named, YardHands hands) {
        double names = named ? Math.min(118, its.stream().mapToDouble(one -> width(who(one), FineSigns.LINE)).max().orElse(0)) + 14 : 0;
        double hours = hours(its, yard, 54);
        for (Moment one : its) {
            Box box = box(yard, one);
            boolean hot = named && hands != null && box != null && hit(0, y - 10, w, 20, () -> hands.open(box));
            write(gc, BoxWords.when(one.at(), yard.at()), 0, y, QUIET, FineSigns.SAID);
            write(gc, cut(who(one), FineSigns.LINE, names - 12), hours, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            write(gc, cut(BoxWords.said(one), FineSigns.LINE, w - hours - names), hours + names, y, BoxWords.ink(one), FineSigns.LINE);
            y += MOMENT;
        }
    }

    static String who(Moment moment) {
        return moment.what() == Moment.What.SERVER ? t("the server") : BoxWords.whole(moment.stack(), moment.name());
    }

    /** The one it is about, null when it is gone. */
    static Box box(Yard yard, Moment moment) {
        return yard.of(moment.stack()).stream().filter(box -> box.called().equals(moment.name())).findFirst().orElse(null);
    }

    // The disk

    private void disk(GraphicsContext gc, double w, double y) {
        DockerDisk disk = yard.disk();
        double x = write(gc, t("disk"), 0, y, MapSigns.CYAN, NAME) + 10;
        if (!measured) {
            write(gc, t("measuring"), x, y, QUIET, FineSigns.LINE);
            BoxSigns.ribs(gc, 0, y + 14, w, 9, List.of(), 1, 6);
            return;
        }
        long unused = disk.reclaimable(yard.boxes());
        long excess = unused + Math.max(0, disk.cache());
        long images = Math.max(0, disk.imagesSize() - unused);
        long volumes = disk.volumesSize();
        long whole = images + volumes + excess;
        x += write(gc, BoxWords.size(whole), x, y, MUTED, FineSigns.LINE) + 12;
        String act = excess > 0 ? t("free {0}", BoxWords.size(excess)) : t("free space");
        double right = w - wordTo(gc, act, w, y, excess > 0 ? MapSigns.AMBER : MUTED, hands == null ? null : hands::free) - 12;
        if (yard.around().size() > 0) {
            String free = BoxWords.size(yard.around().free());
            for (String left : List.of(t("{0} left on the server", free), t("{0} free", free))) {
                if (x + width(left, FineSigns.SAID) < right) {
                    write(gc, left, x, y, QUIET, FineSigns.SAID);
                    break;
                }
            }
        }
        double top = y + 14;
        double[] parts = {images, volumes, excess};
        Color[] colours = {FineSigns.VIOLET, MapSigns.CYAN, MapSigns.AMBER};
        String[] words = {t("images"), t("volumes"), t("too much")};
        double at = 0;
        double said = 0;
        for (int i = 0; i < 3; i++) {
            if (parts[i] <= 0 || whole <= 0) {
                continue;
            }
            double wide = Math.max(3, parts[i] / whole * w - 3);
            if (i == 2) {
                wide = w - at;
            }
            gc.setFill(MapSigns.faded(colours[i], 0.85));
            gc.fillRect(at, top, wide, 9);
            String its = words[i] + " " + BoxWords.size((long) parts[i]);
            double long0 = width(its, FineSigns.SMALLEST);
            if (i == 2) {
                if (w - long0 > said) {
                    writeTo(gc, its, w, top + 19, MUTED, FineSigns.SMALLEST);
                }
            } else if (Math.max(at, said) + long0 < w) {
                double from = Math.max(at, said);
                write(gc, its, from, top + 19, MUTED, FineSigns.SMALLEST);
                said = from + long0 + 12;
            }
            at += wide + 3;
        }
    }
}
