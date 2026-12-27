package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Overhaul;
import com.kubo.docker.Shift;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.Crate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/** What changes of a stack: each container with what was and what will be, then what belongs to all of them. */
final class ShiftMap extends Flow {

    private static final double CRATE = 156;
    private static final double TALL = 42;
    private static final double STEP = 20;
    private static final double GAP = 14;
    private static final Font NAME = FineSigns.STRONG;
    private static final Font SAID = FineSigns.SAID;

    /** @param sign for what is not a container, null for one */
    private record Group(String name, String said, Color colour, Crate.Look look, Glyph.Kind sign, List<ShiftWords> rows) {
        double tall() {
            return Math.max(sign == null ? TALL : 18, rows.size() * STEP);
        }
    }

    private List<Group> groups = List.of();

    ShiftMap() {
        super(60, false);
        getStyleClass().remove("kdiagram");
    }

    void show(Overhaul all) {
        List<Group> told = new ArrayList<>();
        Set<String> services = new LinkedHashSet<>();
        for (Overhaul.Fate fate : List.of(Overhaul.Fate.AWAY, Overhaul.Fate.NEW, Overhaul.Fate.GONE, Overhaul.Fate.STOPPED, Overhaul.Fate.LATER)) {
            all.shifts().stream().map(Shift::service).filter(one -> !one.isEmpty() && all.fate(one) == fate).forEach(services::add);
        }
        for (String service : services) {
            List<ShiftWords> rows = new ArrayList<>(all.shifts().stream().filter(one -> one.service().equals(service))
                    .map(one -> ShiftWords.of(one, all.draft())).toList());
            boolean gone = all.draft().file().service(service) == null;
            Service its = gone ? all.draft().then().service(service) : all.draft().file().service(service);
            if (gone) {
                its.gives().stream().filter(one -> one.named()).forEach(one -> rows.add(new ShiftWords(one.source(), t("stays on the server"), "")));
            }
            Crate.Look look = switch (all.fate(service)) {
                case AWAY, STOPPED, SAME -> Crate.Look.CHANGED;
                case GONE -> Crate.Look.GONE;
                case NEW -> Crate.Look.NEW;
                case LATER -> gone ? Crate.Look.GONE : Crate.Look.OFF;
            };
            told.add(new Group(service, switch (all.fate(service)) {
                case AWAY -> t("away a few seconds");
                case STOPPED -> t("stays stopped");
                case NEW -> t("new");
                case GONE -> t("goes");
                case LATER -> t("not started");
                case SAME -> "";
            }, look == Crate.Look.NEW ? Crate.NEW : MapSigns.GREEN, look, null, rows));
        }
        group(told, all, Shift.Kind.ENV, ".env", Glyph.Kind.FILE, FineSigns.VIOLET);
        group(told, all, Shift.Kind.NET, t("networks"), Glyph.Kind.LINK, MapSigns.CYAN);
        group(told, all, Shift.Kind.STORE, t("volumes"), Glyph.Kind.FOLDER, FineSigns.VIOLET);
        groups = told;
        double tall = 4;
        for (Group one : told) {
            tall += one.tall() + GAP;
        }
        setMinHeight(tall);
        setPrefHeight(tall);
        paint();
    }

    private static void group(List<Group> told, Overhaul all, Shift.Kind kind, String name, Glyph.Kind sign, Color colour) {
        List<ShiftWords> rows = all.shifts().stream().filter(one -> one.kind() == kind).map(one -> ShiftWords.of(one, all.draft())).toList();
        if (!rows.isEmpty()) {
            told.add(new Group(name, "", colour, null, sign, rows));
        }
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double y = 4;
        for (Group its : groups) {
            double tall = its.tall();
            double middle;
            if (its.sign() == null) {
                middle = y + TALL / 2;
                Crate.draw(gc, 2, y, CRATE, TALL, its.colour(), its.look(), false);
                boolean two = !its.said().isEmpty();
                FineSigns.text(gc, fit(its.name(), NAME, CRATE - Crate.DOOR - 18), 12, y + (two ? 14 : TALL / 2),
                        its.look() == Crate.Look.GONE ? MUTED : TEXT, NAME);
                if (two) {
                    FineSigns.text(gc, fit(its.said(), SAID, CRATE - Crate.DOOR - 18), 12, y + 29,
                            its.look() == Crate.Look.CHANGED ? MapSigns.AMBER : MUTED, SAID);
                }
            } else {
                middle = y + 9;
                Glyph.drawThin(gc, its.sign(), 4, Math.round(middle - 7), 14, its.colour());
                FineSigns.text(gc, its.name(), 25, middle, TEXT, NAME);
            }
            double from = its.sign() == null ? 2 + CRATE + 3 : 25 + width(its.name(), NAME) + 8;
            double x = CRATE + 26;
            double first = its.sign() == null && its.rows().size() * STEP < TALL ? middle - (its.rows().size() - 1) * STEP / 2 : y + STEP / 2;
            double last = first + (its.rows().size() - 1) * STEP;
            Color line = MapSigns.faded(its.look() == Crate.Look.GONE ? FineSigns.FAULT : its.colour(), 0.55);
            gc.setStroke(line);
            gc.setLineWidth(1);
            gc.strokeLine(from, Math.round(middle) + 0.5, x + 0.5, Math.round(middle) + 0.5);
            gc.strokeLine(x + 0.5, Math.round(Math.min(first, middle)) + 0.5, x + 0.5, Math.round(Math.max(last, middle)) + 0.5);
            double at = first;
            for (ShiftWords row : its.rows()) {
                gc.setStroke(line);
                gc.strokeLine(x + 0.5, Math.round(at) + 0.5, x + 9, Math.round(at) + 0.5);
                row(gc, row, x + 16, at, w - x - 18);
                at += STEP;
            }
            y += tall + GAP;
        }
    }

    /** What it is about, what it was, an arrow, what it will be. */
    private static void row(GraphicsContext gc, ShiftWords row, double x, double y, double room) {
        double told = Math.min(150, room * 0.36);
        FineSigns.text(gc, fit(row.about(), SAID, told - 12), x, y, MUTED, SAID);
        double at = x + told;
        double left = room - told;
        if (row.before().isEmpty()) {
            FineSigns.text(gc, fit(row.after(), SAID, left), at, y, Crate.NEW, SAID);
            return;
        }
        if (row.after().isEmpty()) {
            String its = fit(row.before(), SAID, left);
            double wide = FineSigns.text(gc, its, at, y, QUIET, SAID);
            if (!row.before().equals(t("stays on the server"))) {
                gc.setStroke(FineSigns.FAULT);
                gc.setLineWidth(1);
                gc.strokeLine(at - 2, Math.round(y) + 0.5, at + wide + 2, Math.round(y) + 0.5);
            }
            return;
        }
        double arrow = 30;
        double before = width(row.before(), SAID);
        double after = width(row.after(), SAID);
        double both = left - arrow;
        // The new one is told whole for as long as there is room: the old one gives way first.
        double old = Math.min(before, Math.max(both - after, both * 0.4));
        double end = at + FineSigns.text(gc, fit(row.before(), SAID, old), at, y, QUIET, SAID);
        gc.setStroke(MapSigns.AMBER);
        gc.setLineWidth(1);
        gc.strokeLine(end + 7, Math.round(y) + 0.5, end + 17, Math.round(y) + 0.5);
        MapSigns.arrow(gc, end + 23, Math.round(y) + 0.5, 1, MapSigns.AMBER);
        FineSigns.text(gc, fit(row.after(), SAID, left - (end - at) - arrow), end + arrow, y, TEXT, SAID);
    }
}
