package com.kubo.ui.tools;

import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.model.tools.PackageManager;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ScreenSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * The screens of Kubo hang from the server, and the programs each one works with are plugged in beside it: those that are here lit,
 * with their version, those that are missing unplugged. One that would open something found on this server is in amber and says what.
 */
final class ToolMap extends ClickMap {

    private static final double TRUNK = 14;
    private static final double SIGN = 34;
    private static final double NAME = 72;
    private static final double TALL = 36;
    private static final double GAP = 8;
    private static final double BETWEEN = 12;
    private static final double HEAD = 62;

    /** One program at its place. */
    private record Chip(Helper helper, double x, int row, double wide) {
    }

    private final Consumer<Helper> pick;
    private final Consumer<Helper> tick;
    private BoardState state;

    ToolMap(Consumer<Helper> pick, Consumer<Helper> tick) {
        super(true);
        this.pick = pick;
        this.tick = tick;
    }

    void show(BoardState state) {
        this.state = state;
        paint();
    }

    @Override
    protected double beyond() {
        return 8;
    }

    private List<String> screens() {
        List<String> all = new ArrayList<>(Helper.SCREENS);
        if (all.remove(state.from())) {
            all.addFirst(state.from());
        }
        return all;
    }

    private static String words(Helper helper) {
        return t(helper.uses().getFirst().words());
    }

    /** Where the programs start: past the longest name of a screen. */
    private double left() {
        return NAME + Math.ceil(Helper.SCREENS.stream().mapToDouble(screen -> width(ScreenSigns.of(screen).words(), FineSigns.STRONG)).max()
                .orElse(0)) + 34;
    }

    /** How wide the place of this one is. */
    double wide(Helper helper) {
        HelpersReport.Here here = state.report().here().get(helper);
        double name = width(helper.title(), FineSigns.STRONG);
        double beside = here == null || here.version().isEmpty() ? 0 : width(here.version(), FineSigns.SMALLEST) + 8;
        return Math.ceil(34 + Math.max(name + beside, width(words(helper), FineSigns.SMALLEST)) + (state.report().offered(helper) ? 28 : 11));
    }

    /** Side by side, those that are here first, then those that would be of use; what is left of a line goes to the next one that fits. */
    private List<Chip> chips(String screen, double w) {
        List<Helper> its = new ArrayList<>(Helper.of(screen));
        its.sort(java.util.Comparator.comparingInt(helper -> state.report().has(helper) ? 0 : state.suggested(helper) ? 1 : 2));
        List<Chip> chips = new ArrayList<>();
        double left = left();
        double x = left;
        int row = 0;
        while (!its.isEmpty()) {
            double room = w - x;
            Helper next = its.stream().filter(helper -> wide(helper) <= room).findFirst().orElse(null);
            if (next == null && x > left) {
                x = left;
                row++;
                continue;
            }
            next = next == null ? its.getFirst() : next;
            its.remove(next);
            chips.add(new Chip(next, x, row, wide(next)));
            x += wide(next) + GAP;
        }
        return chips;
    }

    private static double tall(List<Chip> chips) {
        return (chips.getLast().row() + 1) * (TALL + GAP) - GAP;
    }

    @Override
    protected double content(double width) {
        if (state == null) {
            return 0;
        }
        double tall = HEAD;
        for (String screen : screens()) {
            tall += tall(chips(screen, width)) + BETWEEN;
        }
        return tall;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double time) {
        if (state == null) {
            return;
        }
        double y = 4 - offset();
        server(gc, w, y);
        double from = y + 32;
        y += HEAD;
        for (String screen : screens()) {
            List<Chip> chips = chips(screen, w);
            from = screen(gc, screen, chips, from, y);
            y += tall(chips) + BETWEEN;
        }
    }

    private void server(GraphicsContext gc, double w, double y) {
        HelpersReport report = state.report();
        FineSigns.sign(gc, 0, y + 16, 30, 30, com.kubo.ui.Glyph.Kind.SERVER, MapSigns.GREEN, true);
        write(gc, report.system(), 42, y + 9, TEXT, FineSigns.HEAD);
        int all = Helper.values().length;
        int here = report.here().size();
        write(gc, report.manager() == PackageManager.NONE ? t("no package manager kubo knows") : report.manager().binary(), 42, y + 26,
                report.manager() == PackageManager.NONE ? MapSigns.AMBER : QUIET, FineSigns.SAID);
        // One rib for each program, those of a screen together: here, of use here, missing.
        double ribs = all * 7 + (Helper.SCREENS.size() - 1) * 5;
        double x = w - ribs;
        for (String screen : screens()) {
            for (Chip chip : chips(screen, w)) {
                Helper helper = chip.helper();
                gc.setFill(report.has(helper) ? MapSigns.GREEN : state.suggested(helper) ? MapSigns.AMBER : FineSigns.UNDER);
                gc.fillRect(x, y + 5, 4, 16);
                x += 7;
            }
            x += 5;
        }
        writeTo(gc, t("{0} of {1} here", here, all), w - ribs - 14, y + 13, MUTED, FineSigns.LINE);
    }

    /** @return where its branch leaves from, for the next one to go on from there */
    private double screen(GraphicsContext gc, String screen, List<Chip> chips, double from, double top) {
        ScreenSigns.Sign sign = ScreenSigns.of(screen);
        double y = Math.round(top + TALL / 2);
        long here = chips.stream().filter(chip -> state.report().has(chip.helper())).count();
        Color ink = here > 0 ? sign.ink() : FineSigns.DEAD;
        FineSigns.hook(gc, TRUNK + 0.5, from, y + 0.5, SIGN, FineSigns.WALL, 1.2);
        FineSigns.sign(gc, SIGN, y, 28, 28, sign.kind(), ink, here > 0);
        write(gc, sign.words(), NAME, y - 7, here > 0 ? TEXT : MUTED, FineSigns.STRONG);
        write(gc, t("{0} of {1}", here, chips.size()), NAME, y + 8, QUIET, FineSigns.SMALLEST);
        double before = NAME + Math.max(width(sign.words(), FineSigns.STRONG), width(t("{0} of {1}", here, chips.size()), FineSigns.SMALLEST)) + 9;
        int row = 0;
        for (Chip chip : chips) {
            double middle = Math.round(top + chip.row() * (TALL + GAP) + TALL / 2) + 0.5;
            boolean lit = state.report().has(chip.helper());
            Color wire = lit ? MapSigns.faded(sign.ink(), 0.75) : FineSigns.DEAD;
            if (chip.row() != row) {
                row = chip.row();
                // The next line hangs from the first one.
                FineSigns.hook(gc, chip.x() - 15.5, y + 0.5, middle, chip.x(), MapSigns.faded(wire, lit ? 1 : 0.6), 1.1);
            } else if (lit) {
                line(gc, before, middle, chip.x(), middle, wire);
            } else {
                gc.setLineDashes(2, 3);
                line(gc, before, middle, chip.x(), middle, wire);
                gc.setLineDashes();
            }
            chip(gc, chip, middle, sign.ink());
            before = chip.x() + chip.wide();
        }
        return y + FineSigns.ROUND;
    }

    private void chip(GraphicsContext gc, Chip chip, double y, Color ink) {
        Helper helper = chip.helper();
        HelpersReport.Here here = state.report().here().get(helper);
        boolean suggested = state.suggested(helper);
        boolean offered = state.report().offered(helper);
        boolean busy = state.busy().contains(helper);
        boolean ticked = state.ticked().contains(helper);
        boolean added = state.added().contains(helper);
        double x = chip.x();
        double top = Math.round(y - TALL / 2);
        double boxes = offered ? 26 : 0;
        boolean hot = hit(x, top, chip.wide() - boxes, TALL, () -> pick.accept(helper));
        boolean chosen = state.picked() == helper;
        Color colour = here != null ? added ? MapSigns.GREEN : ink : busy ? MapSigns.CYAN : suggested ? MapSigns.AMBER : FineSigns.DEAD;
        gc.setFill(chosen ? PICKED : hot ? HOVER : WELL);
        gc.fillRoundRect(x, top, chip.wide(), TALL, 7, 7);
        gc.setStroke(chosen ? Color.WHITE : MapSigns.faded(colour, here != null ? 0.55 : suggested || busy ? 0.85 : hot ? 0.9 : 0.5));
        gc.setLineWidth(chosen ? 1.3 : 1);
        if (here == null && !chosen) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(x + 0.5, top + 0.5, chip.wide() - 1, TALL - 1, 7, 7);
        gc.setLineDashes();
        plug(gc, x + 11, y, colour, here != null);
        double name = x + 32;
        name += write(gc, helper.title(), name, y - 7.5, here != null || hot || chosen ? TEXT : MUTED, FineSigns.STRONG);
        if (here != null && !here.version().isEmpty()) {
            write(gc, here.version(), name + 8, y - 7.5, QUIET, FineSigns.SMALLEST);
        }
        write(gc, words(helper), x + 32, y + 8, busy ? MapSigns.CYAN : suggested ? MapSigns.AMBER : here != null ? MUTED : QUIET,
                FineSigns.SMALLEST);
        if (offered && !busy) {
            box(gc, x + chip.wide() - 20, y - 6, ticked, hit(x + chip.wide() - boxes, top, boxes, TALL, () -> tick.accept(helper)));
        }
    }

    /** What is ticked to be installed with others. */
    static void box(GraphicsContext gc, double x, double y, boolean on, boolean hot) {
        double left = Math.round(x) + 0.5;
        double top = Math.round(y) + 0.5;
        gc.setLineWidth(1.1);
        if (on) {
            gc.setFill(MapSigns.CYAN);
            gc.fillRoundRect(left, top, 11, 11, 3, 3);
            gc.setStroke(Color.web("#08080d"));
            gc.setLineWidth(1.6);
            gc.strokePolyline(new double[]{left + 2.6, left + 4.8, left + 8.6}, new double[]{top + 5.6, top + 8, top + 3.2}, 3);
        } else {
            gc.setStroke(hot ? Color.WHITE : MUTED);
            gc.strokeRoundRect(left, top, 11, 11, 3, 3);
        }
    }

    /** A plug in its socket, or both apart. */
    static void plug(GraphicsContext gc, double x, double y, Color ink, boolean in) {
        double middle = Math.round(y);
        double left = Math.round(x);
        gc.setStroke(ink);
        gc.setLineWidth(1.1);
        // The socket on the left, the plug with its two pins on the right.
        gc.strokeArc(left - 2.5, middle - 5.5, 9, 11, 90, 180, javafx.scene.shape.ArcType.OPEN);
        gc.strokeLine(left + 2.5, middle - 5.5, left + 2.5, middle + 5.5);
        if (in) {
            gc.setFill(MapSigns.faded(ink, 0.9));
            gc.fillRoundRect(left + 4.5, middle - 5, 7, 10, 3, 3);
            gc.strokeLine(left + 12, middle, left + 15, middle);
        } else {
            gc.strokeLine(left + 5.5, middle - 2.5, left + 8, middle - 2.5);
            gc.strokeLine(left + 5.5, middle + 2.5, left + 8, middle + 2.5);
            gc.strokeRoundRect(left + 8.5, middle - 4.5, 5, 9, 3, 3);
        }
    }
}
