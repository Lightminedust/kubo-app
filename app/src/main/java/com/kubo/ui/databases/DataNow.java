package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What there is to know of all the databases now: what to put right, who asks the most, what they take of the server. */
final class DataNow extends SidePane {

    private static final double FLAW = 38;
    private static final double LINE = 24;
    private static final double SPACE = 54;

    /** One that calls, with every database it calls. */
    private record Asks(Caller caller, List<Held> whom, int count) {
    }

    private Data data = Data.EMPTY;
    private List<Asks> asks = List.of();
    private DataHands hands;

    void setHands(DataHands hands) {
        this.hands = hands;
    }

    void show(Data data) {
        this.data = data;
        Map<String, Asks> all = new LinkedHashMap<>();
        data.all().forEach(held -> held.callers().forEach(caller -> all.merge(caller.who() + " " + caller.name(),
                new Asks(caller, List.of(held), caller.count()), (was, now) -> {
            List<Held> both = new ArrayList<>(was.whom());
            both.addAll(now.whom());
            return new Asks(was.caller(), both, was.count() + now.count());
        })));
        asks = all.values().stream().sorted(Comparator.comparingInt(Asks::count).reversed()).toList();
        paint();
    }

    private double taken() {
        return 6 + TITLE + Math.max(0.6, data.flaws().size()) * FLAW + 14 + TITLE + Math.max(1, asks.size()) * LINE + 14 + 2 * SPACE + 10;
    }

    @Override
    protected double content(double width) {
        return taken();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = 6 - Math.round(offset());
        List<Flaw> flaws = data.flaws();
        if (data.read()) {
            boolean grave = flaws.stream().anyMatch(Flaw::grave);
            head(gc, flaws.isEmpty() ? t("nothing to fix") : t("to fix"), flaws.isEmpty() ? MapSigns.GREEN : grave ? FineSigns.FAULT : MapSigns.AMBER,
                    flaws.isEmpty() ? "" : String.valueOf(flaws.size()), w, y);
        } else {
            head(gc, t("reading"), QUIET, "", w, y);
        }
        y += TITLE + 2;
        for (Flaw flaw : flaws) {
            flaw(gc, flaw, w, y);
            y += FLAW;
        }
        y += flaws.isEmpty() ? FLAW * 0.6 : 0;
        y += 12;
        head(gc, t("who asks"), MapSigns.CYAN, data.lines() == 0 ? "" : data.lines() == 1 ? t("1 connection") : t("{0} connections", data.lines()),
                w, y);
        y += TITLE;
        if (asks.isEmpty()) {
            write(gc, t("nobody connected"), 0, y, QUIET, FineSigns.LINE);
            y += LINE;
        }
        int most = asks.isEmpty() ? 1 : asks.get(0).count();
        for (Asks one : asks) {
            asks(gc, one, w, y, most);
            y += LINE;
        }
        y += 14;
        space(gc, t("memory"), data.here(), Held::bytes, data.memory(), w, Math.max(y, h - 2 * SPACE - 2));
        space(gc, t("disk"), data.here(), Held::disk, 0, w, Math.max(y, h - 2 * SPACE - 2) + SPACE);
    }

    private void flaw(GraphicsContext gc, Flaw flaw, double w, double y) {
        Color ink = DataWords.ink(flaw);
        Held held = data.of(flaw.store().key());
        boolean hot = hands != null && held != null && hit(0, y - 17, w, 34, () -> hands.open(held));
        DataSigns.engine(gc, flaw.store().kind(), 0, y, 34, 24, 0.6, hot, false);
        double x = 46;
        String cure = DataWords.cure(flaw);
        double end = w - width(cure, FineSigns.SAID) - 14;
        if (!flaw.store().full().equals(flaw.store().called())) {
            double room = end - x - Math.min(130, width(DataWords.name(flaw.store().called(), NAME, 130), NAME)) - 14;
            x += write(gc, fit(flaw.store().project(), NAME, Math.max(60, room)), x, y - 8, MUTED, NAME) + 7;
        }
        x += write(gc, fit(DataWords.name(flaw.store().called(), NAME, 130), NAME, 130), x, y - 8, TEXT, NAME) + 9;
        String detail = DataWords.detail(flaw);
        // Half of it would say less than nothing.
        if (width(detail, FineSigns.SAID) <= end - x) {
            write(gc, detail, x, y - 8, QUIET, FineSigns.SAID);
        }
        write(gc, cut(DataWords.said(flaw), FineSigns.LINE, w - 46), 46, y + 9, ink, FineSigns.LINE);
        wordTo(gc, cure, w, y - 8, MapSigns.DIM, hands == null ? null : () -> hands.cure(flaw));
    }

    /** Whose it is, where another is called the same. */
    private String whose(Asks one) {
        return !one.caller().project().isEmpty() && asks.stream().filter(its -> DataWords.who(its.caller()).equals(DataWords.who(one.caller())))
                .count() > 1 ? one.caller().project() : "";
    }

    private double named(Asks one) {
        String project = whose(one);
        return (project.isEmpty() ? 0 : width(project, FineSigns.LINE) + 7) + width(DataWords.who(one.caller()), FineSigns.LINE);
    }

    private void asks(GraphicsContext gc, Asks one, double w, double y, int most) {
        Color ink = one.caller().who() == Who.CONTAINER ? MapSigns.AMBER : one.caller().who() == Who.AWAY ? MapSigns.MAGENTA : MapSigns.CYAN;
        boolean hot = hands != null && hit(0, y - 11, w, 22, () -> hands.caller(one.caller()));
        BoxSigns.tiny(gc, 0, y, ink, 0.5, hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
        double x = 28;
        double column = Math.min(w * 0.6, Math.max(148, 28 + asks.stream().mapToDouble(this::named).max().orElse(0)));
        if (!whose(one).isEmpty()) {
            x += write(gc, fit(whose(one), FineSigns.LINE, 90), x, y, QUIET, FineSigns.LINE) + 7;
        }
        write(gc, fit(DataWords.who(one.caller()), FineSigns.LINE, column - x), x, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
        x = column + 10;
        double wide = 66;
        double each = wide / Math.max(1, most);
        double at = x;
        for (Held held : one.whom()) {
            int count = held.callers().stream().filter(its -> its.name().equals(one.caller().name()) && its.who() == one.caller().who())
                    .mapToInt(Caller::count).sum();
            double long0 = Math.max(3, each * count);
            gc.setFill(MapSigns.faded(DataSigns.colour(held.store().kind()), 0.85));
            gc.fillRect(at, y - 4, long0, 8);
            at += long0 + 2;
        }
        double end = w - writeTo(gc, String.valueOf(one.count()), w, y, MUTED, FineSigns.LINE) - 8;
        double from = x + wide + 14;
        String whom = String.join(", ", one.whom().stream().map(held -> DataWords.name(held.store().called(), FineSigns.SAID, end - from))
                .distinct().toList());
        whom = one.whom().size() < 2 || width(whom, FineSigns.SAID) <= end - from ? whom : t("{0} databases", one.whom().size());
        // Half a name would say less than its colour does.
        write(gc, width(whom, FineSigns.SAID) <= end - from ? whom : "", from, y, QUIET, FineSigns.SAID);
    }

    /** What each takes of what the server has. */
    private void space(GraphicsContext gc, String name, List<Held> all, java.util.function.ToLongFunction<Held> size, long total, double w,
            double y) {
        List<Held> its = all.stream().filter(one -> size.applyAsLong(one) > 0 && (total == 0 || one.store().kind() == Store.Kind.REDIS))
                .sorted(Comparator.comparingLong(size).reversed()).toList();
        long sum = its.stream().mapToLong(size).sum();
        double x = write(gc, name, 0, y, MapSigns.CYAN, NAME) + 10;
        if (its.isEmpty()) {
            write(gc, total == 0 && !data.root() ? t("needs root") : "", x, y, QUIET, FineSigns.LINE);
            BoxSigns.ribs(gc, 0, y + 14, w, 9, List.of(), 1, 6);
            return;
        }
        write(gc, total > 0 ? t("{0} of {1}", Figures.bytes(sum), Figures.bytes(total)) : Figures.bytes(sum), x, y, MUTED, FineSigns.LINE);
        List<BoxSigns.Part> parts = new ArrayList<>();
        for (Held one : its) {
            parts.add(new BoxSigns.Part(size.applyAsLong(one), DataSigns.colour(one.store().kind()), 0.9, one.store().full() + " "
                    + Figures.bytes(size.applyAsLong(one)), MUTED, false));
        }
        BoxSigns.ribs(gc, 0, y + 14, w, 9, parts, total > 0 ? total : sum, 6);
    }
}
