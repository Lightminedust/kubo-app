package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.AfterRestart.Fate;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.LifeLine;
import com.kubo.ui.MapSigns;
import javafx.geometry.Orientation;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Comparator;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The processes of an application on the cores of the server, one slot for each core: those it has, those that would be
 * added and those that would go. Under them how busy the server is, what its memory becomes, and what comes back when it
 * restarts. The number is changed on the picture itself.
 */
final class CoresMap extends ClickMap {

    /**
     * An application with a number of processes that may not be the one it has.
     *
     * @param present the processes it has now, none for an application that does not exist yet
     * @param port    the port they share, 0 for none
     * @param reach   the colour of that port
     * @param each    what one process more takes of the memory, in bytes, 0 when nothing says it
     * @param limited true when that is the most it may take, false when it is what the others take now
     */
    record Crew(String name, List<AppProcess> present, int wanted, int port, Color reach, long each, boolean limited) {

        Crew {
            // The order PM2 has them in, which is the one it takes them away in.
            present = present.stream().sorted(Comparator.comparingInt(AppProcess::number)).toList();
        }

        /** How many of them PM2 would take away, the oldest first. */
        int leaving() {
            return Math.max(0, present.size() - wanted);
        }

        int drawn() {
            return Math.max(present.size(), wanted);
        }
    }

    /** What comes back when the server restarts, in words. */
    record After(Fate fate, String words, String why, Color ink) {
    }

    /**
     * How the slots stand.
     *
     * @param per    how many processes the fullest core has
     * @param across how many of them stand side by side in a slot
     */
    private record Slots(int columns, int rows, double wide, double tall, double gap, int per, int across) {

        double cell() {
            return (wide - 4 - (across - 1) * 2.0) / across;
        }

        int down() {
            return (per + across - 1) / across;
        }
    }

    private static final double WALL = 46.5;
    private static final double INSIDE = WALL + MapSigns.SOCKET / 2 + 14;
    private static final double TOP = 10;
    private static final double RAIL = 9;
    private static final double FACT = 24;
    private static final Font TITLE = Font.font("Consolas", FontWeight.BOLD, 14);

    private final AppsReport report;
    private Crew crew = new Crew("", List.of(), 1, 0, MapSigns.DIM, 0, false);
    private After after = new After(Fate.UNKNOWN, "", "", MapSigns.MUTED);
    private String only = "";
    private IntConsumer onWant = count -> { };

    CoresMap(AppsReport report) {
        super(true);
        this.report = report;
        setPrefHeight(Region.USE_COMPUTED_SIZE);
        setMinHeight(Region.USE_PREF_SIZE);
    }

    /**
     * @param only   why their number cannot be chosen, said where it would be; empty when it can
     * @param onWant told the number that is asked for
     */
    void show(Crew crew, After after, String only, IntConsumer onWant) {
        this.crew = crew;
        this.after = after;
        this.only = only;
        this.onWant = onWant;
        requestLayout();
        paint();
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        return content(width > 0 ? width : getWidth() > 0 ? getWidth() : 600);
    }

    // The plan

    private int cores() {
        return Math.max(1, report.cores());
    }

    /** More than this does not help an application: a core runs one process at a time. */
    private int most() {
        return Math.max(crew.present().size() + 1, Math.max(4, cores() * 2));
    }

    private Slots slots(double w) {
        int cores = cores();
        int columns = cores <= 10 ? cores : cores <= 24 ? (cores + 1) / 2 : cores <= 64 ? 16 : 32;
        double gap = columns <= 10 ? 8 : columns <= 16 ? 6 : 3;
        double wide = Math.min(96, Math.floor((w - INSIDE - 16 - gap * (columns - 1)) / columns));
        int per = Math.max(1, (crew.drawn() + cores - 1) / cores);
        int across = per <= 2 ? 1 : (int) Math.max(1, Math.min(per, Math.floor(wide / 34)));
        double low = columns > 16 ? 14 : columns > 10 ? 26 : 46;
        double tall = Math.max(low, (per + across - 1) / across * (columns > 16 ? 8 : 20) + 4);
        return new Slots(columns, (cores + columns - 1) / columns, wide, tall, gap, per, across);
    }

    private double box(Slots slots) {
        return 18 + slots.rows() * (slots.tall() + RAIL + 7) + 26;
    }

    @Override
    protected double content(double width) {
        return TOP + box(slots(width)) + 14 + 3 * FACT + 10;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Slots slots = slots(w);
        double top = TOP + 0.5;
        double tall = box(slots);
        double inside = slots.columns() * (slots.wide() + slots.gap()) - slots.gap();
        String many = crew.present().isEmpty() || crew.wanted() == crew.present().size() ? AppWords.processes(crew.wanted())
                : t("{0}, {1} now", AppWords.processes(crew.wanted()), crew.present().size());
        String cores = cores() == 1 ? t("1 core") : t("{0} cores", cores());
        boolean named = !crew.name().isEmpty();
        String name = named ? crew.name() : t("new app");
        // As wide as its cores need, and never narrower than its words.
        double wide = Math.min(w - WALL - 2, Math.max(INSIDE - WALL + Math.max(inside, width(only, SMALL)) + 16,
                16 + width(name, TITLE) + 14 + width(many, SMALL) + 40 + width(cores, SMALL) + 20));
        MapSigns.cabinet(gc, WALL, top, wide, tall, MapSigns.DIM, 0.035, 0.5);
        double says = 14 + width(many, SMALL) + 20 + width(cores, SMALL) + 26;
        String title = cut(name, TITLE, wide - 16 - says);
        MapSigns.gap(gc, WALL + 10, top, width(title, TITLE) + 14 + width(many, SMALL) + 12);
        double at = WALL + 16 + write(gc, title, WALL + 16, top, named ? TEXT : MUTED, TITLE) + 14;
        write(gc, many, at, top, crew.wanted() == crew.present().size() || crew.present().isEmpty() ? MUTED : MapSigns.CYAN,
                SMALL);
        MapSigns.onEdge(gc, cores, WALL + wide - 16 - width(cores, SMALL), top, MUTED, SMALL);

        double y = top + 18;
        rails(gc, slots, y, t);
        for (int core = 0; core < cores(); core++) {
            double x = INSIDE + core % slots.columns() * (slots.wide() + slots.gap());
            slot(gc, slots, core, x, y + core / slots.columns() * (slots.tall() + RAIL + 7));
        }
        if (only.isEmpty()) {
            choices(gc, INSIDE, WALL + wide - 16, top + tall - 15);
        } else {
            write(gc, cut(only, SMALL, WALL + wide - 16 - INSIDE), INSIDE, top + tall - 15, MapSigns.DIM, SMALL);
        }
        facts(gc, w, top + tall + 14 + FACT / 2);
    }

    /** One core, with the processes that share it. */
    private void slot(GraphicsContext gc, Slots slots, int core, double x, double y) {
        boolean hot = only.isEmpty() && core + 1 != crew.wanted() && hit(x, y, slots.wide(), slots.tall(),
                () -> onWant.accept(core + 1));
        if (hot) {
            gc.setFill(PICKED);
            gc.fillRoundRect(x, y, slots.wide(), slots.tall(), 6, 6);
        }
        gc.setStroke(hot ? MUTED : RULE);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x, y, slots.wide(), slots.tall(), 6, 6);
        if (only.isEmpty() && core >= crew.drawn() && slots.tall() >= 13 && slots.wide() >= 13) {
            // Free, and there for the taking.
            write(gc, "+", x + slots.wide() / 2 - width("+", TITLE) / 2, y + slots.tall() / 2, hot ? MapSigns.CYAN : MUTED, TITLE);
        }
        double high = (slots.tall() - 4 - (slots.down() - 1) * 2.0) / slots.down();
        for (int layer = 0; core + layer * cores() < crew.drawn(); layer++) {
            process(gc, core + layer * cores(), x + 2 + layer % slots.across() * (slots.cell() + 2),
                    y + 2 + layer / slots.across() * (high + 2), slots.cell(), high);
        }
    }

    private void process(GraphicsContext gc, int index, double x, double y, double wide, double tall) {
        boolean leaves = index < crew.leaving();
        AppProcess its = index < crew.present().size() ? crew.present().get(index) : null;
        Color ink = leaves ? MapSigns.ALERT : its == null ? MapSigns.GREEN : its.online() ? MapSigns.CYAN : AppWords.ink(its);
        if (its != null && !leaves) {
            gc.setFill(faded(ink, 0.1));
            gc.fillRoundRect(x, y, wide, tall, 4, 4);
        }
        gc.setStroke(faded(ink, its != null && !leaves ? 0.75 : 0.9));
        gc.setLineWidth(1);
        if (its == null || leaves) {
            // Dashed for what the change would make, or take away.
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(x, y, wide, tall, 4, 4);
        gc.setLineDashes();
        String name = its == null ? t("new") : "#" + its.number();
        double middle = x + wide / 2;
        if (tall < 13 || wide < width(name, SMALL) + 2) {
            return;
        }
        String under = tall < 34 ? "" : leaves ? t("removed") : its == null ? "" : its.online() ? Figures.percent(its.cpu())
                : AppWords.status(its);
        under = width(under, SMALL) > wide - 4 ? "" : under;
        double line = y + tall / 2 - (under.isEmpty() ? 0 : 7);
        write(gc, name, middle - width(name, SMALL) / 2, line, its == null || leaves ? ink : TEXT, SMALL);
        if (!under.isEmpty()) {
            write(gc, under, middle - width(under, SMALL) / 2, line + 15, leaves ? ink : MUTED, SMALL);
        }
    }

    /** The port they answer on, and the line from it to each of them: they share it. */
    private void rails(GraphicsContext gc, Slots slots, double y, double t) {
        if (crew.port() <= 0) {
            return;
        }
        int staying = Math.min(crew.present().size(), crew.wanted());
        int used = Math.min(cores(), crew.drawn());
        int rows = (used + slots.columns() - 1) / slots.columns();
        double first = y + slots.tall() + RAIL;
        double step = slots.tall() + RAIL + 7;
        double door = Math.round(first + (rows - 1) * step / 2) + 0.5;
        double from = WALL + MapSigns.SOCKET / 2;
        fibre(gc, Strand.line(0, door, WALL - MapSigns.SOCKET / 2 - 3, door), crew.reach(), staying > 0, t, 0.3);
        MapSigns.arrow(gc, WALL - MapSigns.SOCKET / 2 - 1, door, 1, crew.reach());
        for (int row = 0; row < rows; row++) {
            double rail = Math.round(first + row * step) + 0.5;
            int start = row * slots.columns();
            int last = Math.min(used, start + slots.columns()) - 1;
            double end = INSIDE + (last - start) * (slots.wide() + slots.gap()) + slots.wide() / 2;
            boolean goes = false;
            for (int core = start; core <= last; core++) {
                // A core with only processes that leave has nothing left to feed.
                boolean fed = fed(core);
                boolean now = core < crew.present().size() && fed;
                goes |= now;
                double x = Math.round(INSIDE + (core - start) * (slots.wide() + slots.gap()) + slots.wide() / 2) + 0.5;
                if (fed) {
                    gc.setStroke(faded(now ? crew.reach() : MapSigns.GREEN, 0.5));
                    gc.setLineWidth(1);
                    gc.strokeLine(x, rail, x, rail - RAIL + 1);
                }
            }
            if (rows > 1) {
                fibre(gc, Strand.cubic(from, door, from + 10, door, from, rail, INSIDE + 2, rail), crew.reach(), false, t, 0);
            }
            fibre(gc, Strand.line(rows > 1 ? INSIDE + 2 : from, rail, end, rail), crew.reach(), goes, t, 0.4 + row * 0.3);
        }
        MapSigns.socketWell(gc, WALL, door);
        MapSigns.socket(gc, String.valueOf(crew.port()), WALL, door, crew.reach(), false, false);
    }

    /** Whether a process stays, or comes, on this core. */
    private boolean fed(int core) {
        for (int index = core; index < crew.drawn(); index += cores()) {
            if (index >= crew.leaving()) {
                return true;
            }
        }
        return false;
    }

    /** What changes the number, under the cores. */
    private void choices(GraphicsContext gc, double left, double right, double y) {
        double x = left;
        int wanted = crew.wanted();
        if (wanted > 1) {
            x += verb(gc, t("one less"), x, y, MapSigns.CYAN, () -> onWant.accept(wanted - 1)) + 16;
        }
        if (wanted < most()) {
            x += verb(gc, t("one more"), x, y, MapSigns.CYAN, () -> onWant.accept(wanted + 1)) + 16;
        }
        if (cores() > 1 && wanted != cores()) {
            x += verb(gc, t("one per core"), x, y, MapSigns.CYAN, () -> onWant.accept(cores())) + 16;
        }
        if (wanted > cores()) {
            String words = t("{0} processes on {1} cores", wanted, cores());
            if (cores() > 1 && x + width(words, SMALL) < right) {
                writeTo(gc, words, right, y, MapSigns.AMBER, SMALL);
            }
        }
    }

    // What it means for the server

    private void facts(GraphicsContext gc, double w, double y) {
        double label = Math.max(width(t("if the server restarts"), SMALL), width(t("processor"), SMALL)) + 16;
        long total = report.memoryTotal();
        long used = report.memoryUsed();
        int present = crew.present().size();
        long change = crew.each() * (crew.wanted() - present);
        long then = Math.max(0, used + change);
        String busy = report.coreLoads().isEmpty() ? "…" : Figures.percent(load() * 100);
        String memory = total <= 0 ? "…" : change == 0 ? Figures.bytes(used) : crew.limited()
                ? t("up to {0}", Figures.bytes(then)) : t("about {0}", Figures.bytes(then));
        String of = total <= 0 ? "" : t("of {0}", Figures.bytes(total));
        double values = Math.max(width(memory, SMALL), width(busy, SMALL)) + 12;
        double ofs = width(of, SMALL) + 10;
        double graph = w - 2 - label - values - ofs;

        write(gc, t("processor"), 0, y, MUTED, SMALL);
        gauge(gc, label, y, graph, report.coreLoads().isEmpty() ? 0 : load(), MapSigns.CYAN);
        writeTo(gc, busy, label + graph + values, y, report.coreLoads().isEmpty() ? MUTED : TEXT, SMALL);

        double second = y + FACT;
        write(gc, t("memory"), 0, second, MUTED, SMALL);
        Color ink = total > 0 && then > total ? MapSigns.ALERT : total > 0 && then > total * 0.9 ? MapSigns.AMBER : TEXT;
        double now = total <= 0 ? 0 : used / (double) total;
        double later = total <= 0 ? 0 : then / (double) total;
        gauge(gc, label, second, graph, Math.min(now, later), MapSigns.CYAN);
        if (now != later) {
            // What would come, or go.
            Color its = later < now ? MapSigns.ALERT : ink == TEXT ? MapSigns.GREEN : ink;
            double from = Math.round(label + graph * Math.min(1, Math.min(now, later)));
            double to = Math.round(label + graph * Math.min(1, Math.max(now, later)));
            gc.setFill(faded(its, 0.3));
            gc.fillRect(from, Math.round(second) - 2, Math.max(2, to - from), 5);
            gc.setStroke(its);
            gc.setLineWidth(1);
            gc.strokeRect(from + 0.5, Math.round(second) - 2.5, Math.max(2, to - from - 1), 6);
        }
        writeTo(gc, memory, label + graph + values, second, total <= 0 ? MUTED : ink, SMALL);
        writeTo(gc, of, w - 2, second, MUTED, SMALL);

        double third = second + FACT;
        write(gc, t("if the server restarts"), 0, third, MUTED, SMALL);
        double line = Math.round(third) + 0.5;
        LifeLine.dotted(gc, label, label + 40, line, after.ink());
        LifeLine.sign(gc, AppWords.sign(after.fate()), label + 48, line, after.ink());
        double x = label + 62 + write(gc, after.words(), label + 62, third, after.ink(), HEADING) + 14;
        if (!after.why().isEmpty()) {
            write(gc, cut(after.why(), SMALL, w - x), x, third, MUTED, SMALL);
        }
    }

    private double load() {
        return report.coreLoads().stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private static void gauge(GraphicsContext gc, double x, double y, double wide, double share, Color colour) {
        double top = Math.round(y) - 2;
        gc.setFill(RULE);
        gc.fillRect(Math.round(x), top, wide, 5);
        gc.setFill(faded(colour, 0.6));
        gc.fillRect(Math.round(x), top, Math.min(wide, Math.max(share > 0 ? 2 : 0, wide * share)), 5);
    }
}
