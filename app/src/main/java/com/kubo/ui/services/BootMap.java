package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.model.services.BootStory;
import com.kubo.model.services.BootStory.Step;
import com.kubo.model.services.BootTimes;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * What the last start of the server was made of. On top all of it, from the power to the last service; under it the
 * services alone, on their own time: first those it waited for one after another, then those that took long and that
 * nothing waited for.
 */
final class BootMap extends ClickMap {

    /** A line of the picture: when it began and how long it took. */
    private record Row(String unit, Duration at, Duration took, boolean waited) {
        private Duration end() {
            return at.plus(took);
        }
    }

    private static final double MOST = 330;
    private static final double BAND = 34;
    private static final double AXIS = 78;
    private static final double FIRST = 96;
    private static final double ROW = 22;
    private static final double APART = 34;
    /** So many of those nothing waited for: the longest. */
    private static final int OTHERS = 8;
    private static final double[] STEPS = {0.1, 0.2, 0.5, 1, 2, 5, 10, 20, 30, 60, 120, 300, 600};

    private final BootTimes boot;
    private final ServicesReport report;
    private final Consumer<String> onPick;
    private final List<Row> chain = new ArrayList<>();
    private final List<Row> others = new ArrayList<>();
    private final double lasts;
    /** What the names take. */
    private final double names;

    /** @param onPick goes to a service */
    BootMap(ServicesReport report, BootStory story, Consumer<String> onPick) {
        super(false);
        this.report = report;
        this.boot = report.boot();
        this.onPick = onPick;
        for (Step step : story.steps()) {
            // A mark on the way takes no time: only what was waited for is worth a line.
            if (step.took().toMillis() > 0) {
                chain.add(new Row(step.unit(), step.at(), step.took(), true));
            }
        }
        chain.sort(Comparator.comparing(Row::at));
        long started = report.host().started();
        // The clock they are read on may be the one of the server this one is a container of.
        Duration before = Duration.ofNanos(started * 1000).minus(boot.services());
        for (ServiceUnit unit : report.slowest(OTHERS + chain.size())) {
            Duration began = report.facts(unit.name()).began(started);
            if (began != null && !story.has(unit.name()) && others.size() < OTHERS && unit.startup().toMillis() > 0) {
                Duration at = began.minus(before);
                others.add(new Row(unit.name(), at.isNegative() ? Duration.ZERO : at, unit.startup(), false));
            }
        }
        others.sort(Comparator.comparing(Row::at));
        lasts = Math.max(1, Math.max(boot.services().toMillis(), java.util.stream.Stream.concat(chain.stream(), others.stream())
                .mapToLong(row -> row.end().toMillis()).max().orElse(0)));
        names = Math.ceil(Math.min(MOST, java.util.stream.Stream.concat(chain.stream(), others.stream())
                .mapToDouble(row -> report.unit(row.unit()) == null ? width(row.unit(), SMALL)
                        : width(report.unit(row.unit()).shortName(), LABEL)).max().orElse(0) + 24));
        setPrefHeight(content(0));
        setMinHeight(content(0));
    }

    @Override
    protected double content(double width) {
        return FIRST + chain.size() * ROW + (others.isEmpty() ? 0 : APART + others.size() * ROW) + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double right = w - 4;
        whole(gc, right);
        double left = names;
        double end = right - 64;
        axis(gc, left, end, h);
        double y = FIRST;
        Row longest = chain.stream().max(Comparator.comparing(Row::took)).orElse(null);
        Row before = null;
        for (Row row : chain) {
            double from = x(row.at(), left, end);
            if (before != null) {
                // What was waited for ends where the next one begins.
                double was = Math.min(from, x(before.end(), left, end));
                line(gc, was, y - ROW / 2 + 4, was, y + ROW / 2, faded(MapSigns.CYAN, 0.45));
                line(gc, was, y + ROW / 2, from, y + ROW / 2, faded(MapSigns.CYAN, 0.45));
            }
            row(gc, row, y, left, end, right, row == longest && row.took().toMillis() >= 1000 ? MapSigns.AMBER : MapSigns.CYAN);
            before = row;
            y += ROW;
        }
        if (!others.isEmpty()) {
            heading(gc, t("nothing waited for them"), MUTED, "", 0, right, y + APART / 2 - 2);
            y += APART;
            for (Row row : others) {
                row(gc, row, y, left, end, right, faded(MapSigns.CYAN, 0.42));
                y += ROW;
            }
        }
    }

    private double x(Duration at, double left, double end) {
        return left + at.toMillis() / lasts * (end - left);
    }

    /** All of it on one line, and the services opened under it. */
    private void whole(GraphicsContext gc, double right) {
        double all = Math.max(1, boot.total().toMillis());
        double firmware = boot.firmware().plus(boot.loader()).toMillis() / all * right;
        double kernel = boot.kernel().plus(boot.initrd()).toMillis() / all * right;
        double x = 0;
        double free = 0;
        double[] wide = {firmware, kernel, right - firmware - kernel};
        String[] names = {t("firmware"), t("kernel"), t("services")};
        Duration[] took = {boot.firmware().plus(boot.loader()), boot.kernel().plus(boot.initrd()), boot.services()};
        Color[] inks = {faded(MapSigns.DIM, 0.35), faded(MapSigns.DIM, 0.6), MapSigns.CYAN};
        for (int i = 0; i < wide.length; i++) {
            if (took[i].isZero()) {
                continue;
            }
            String time = Figures.took(took[i]);
            double words = width(names[i], SMALL) + 7 + width(time, SMALL);
            // Its words over it, or as near as those before let them.
            double at = Math.max(free, Math.min(x, right - words));
            write(gc, names[i], at, 14, i == 2 ? TEXT : MapSigns.DIM, SMALL);
            write(gc, time, at + width(names[i], SMALL) + 7, 14, MUTED, SMALL);
            free = at + words + 16;
            gc.setFill(inks[i]);
            gc.fillRect(x, BAND - 4, Math.max(1, wide[i] - 1), 8);
            x += wide[i];
        }
        double from = firmware + kernel;
        gc.setFill(faded(MapSigns.CYAN, 0.05));
        gc.fillPolygon(new double[]{from, right, right - 64, this.names}, new double[]{BAND + 5, BAND + 5, AXIS, AXIS}, 4);
    }

    private void axis(GraphicsContext gc, double left, double end, double h) {
        double step = STEPS[STEPS.length - 1];
        for (double one : STEPS) {
            if (lasts / 1000 / one <= 8) {
                step = one;
                break;
            }
        }
        line(gc, left, AXIS, end, AXIS, RULE);
        for (int i = 0; i * step * 1000 <= lasts; i++) {
            double x = left + i * step * 1000 / lasts * (end - left);
            line(gc, x, AXIS, x, h - 6, faded(RULE, 0.55));
            double at = i * step;
            String words = at >= 60 ? Figures.took(Duration.ofMillis(Math.round(at * 1000))) : (at == Math.rint(at)
                    ? String.valueOf((long) at) : String.valueOf(Math.round(at * 10) / 10.0)) + " s";
            gc.setFill(WELL);
            gc.fillRect(x - width(words, SMALL) / 2 - 3, AXIS - 14, width(words, SMALL) + 6, 12);
            write(gc, words, x - width(words, SMALL) / 2, AXIS - 8, MUTED, SMALL);
        }
    }

    private void row(GraphicsContext gc, Row row, double y, double left, double end, double right, Color ink) {
        ServiceUnit unit = report.unit(row.unit());
        boolean hot = unit != null && hit(0, y - ROW / 2 + 1, right, ROW - 2, () -> onPick.accept(unit.name()));
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(0, y - ROW / 2 + 1, right, ROW - 2);
        }
        String name = unit == null ? row.unit() : unit.shortName();
        write(gc, cut(name, unit == null ? SMALL : LABEL, left - 16), 4, y, unit == null ? MUTED : hot ? MapSigns.CYAN
                : TEXT, unit == null ? SMALL : LABEL);
        double from = x(row.at(), left, end);
        double wide = Math.max(2, x(row.end(), left, end) - from);
        gc.setFill(ink);
        gc.fillRect(Math.round(from), Math.round(y) - 4, wide, 8);
        write(gc, Figures.took(row.took()), from + wide + 8, y, ink.equals(MapSigns.AMBER) ? MapSigns.AMBER : row.waited()
                ? TEXT : MUTED, SMALL);
    }
}
