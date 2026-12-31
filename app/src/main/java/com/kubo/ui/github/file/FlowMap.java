package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.Flaw;
import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Step;
import com.kubo.github.file.WorkflowMade;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.github.file.FlowHands.Part;
import com.kubo.ui.github.file.FlowHands.View;
import com.kubo.ui.github.file.FlowPlan.Box;
import com.kubo.ui.github.file.FlowPlan.Chip;
import com.kubo.ui.github.file.FlowPlan.Lead;
import com.kubo.ui.github.file.FlowPlan.Row;
import com.kubo.ui.look.Brush;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.paint.Color;

/** A workflow drawn as what GitHub does with it: what starts it, the jobs one after the other, and in each the steps it goes through. */
final class FlowMap extends DrawnMap {

    private View view;
    private FlowHands hands;
    private String job = "";
    private int step = -1;
    private FlowPlan plan;
    private View planned;
    private String plannedJob = "";
    private double planW;
    private double planH;
    private final Map<Object, Strand> strands = new HashMap<>();

    void setHands(FlowHands hands) {
        this.hands = hands;
    }

    void show(View view, Job job, Step step) {
        this.view = view;
        this.job = job == null ? "" : job.key();
        this.step = step == null ? -1 : step.index();
        paint();
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private FlowPlan plan(double w) {
        double h = getHeight();
        if (plan == null || planned != view || planW != w || planH != h || !plannedJob.equals(job)) {
            plan = FlowPlan.of(view, w, h, TOP, job);
            planned = view;
            planW = w;
            planH = h;
            plannedJob = job;
            strands.clear();
        }
        return plan;
    }

    @Override
    protected double content(double width) {
        return view == null || width <= 0 ? 0 : view.flow().empty() ? TOP + 340 : plan(width).tall;
    }

    @Override
    protected double across(double width) {
        return view == null || width <= 0 || view.flow().empty() ? width : Math.max(width, plan(width).wide);
    }

    private Strand strand(Object key, double... p) {
        return strands.computeIfAbsent(key, any -> p.length == 4 ? Strand.line(p[0], p[1], p[2], p[3]) : Strand.bent(FineSigns.ROUND, p));
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (view == null || w < 300) {
            return;
        }
        double up = -Math.round(offset());
        Workflow flow = view.flow();
        head(gc, w, up, t);
        int many = flow.jobs().size();
        wall(gc, w, up + WALL, view.name(), flow.empty() ? t("empty") : many == 1 ? t("1 job") : t("{0} jobs", many), t("text"),
                hands == null ? null : hands::text, !flow.starts().isEmpty(), 0);
        if (flow.empty()) {
            ready(gc, w, up);
            return;
        }
        FlowPlan its = plan(w);
        gc.save();
        gc.translate(-Math.round(slide()), up);
        starts(gc, its);
        for (Lead one : its.leads) {
            boolean near = one.from().job().key().equals(job) || one.to().job().key().equals(job);
            FineSigns.cable(gc, strand(one, one.points()), job.isEmpty() || near ? MapSigns.CYAN : MapSigns.faded(MapSigns.CYAN, DIM + 0.1), 1.5);
            FineSigns.dot(gc, one.points()[0], one.points()[1], FineSigns.START, 2.4);
            MapSigns.arrow(gc, one.to().x() - 1, one.to().hook(), 1, MapSigns.CYAN);
        }
        gc.restore();
        for (Box one : its.boxes) {
            box(gc, one, one.x() - Math.round(slide()), one.y() + up);
        }
        if (hands != null) {
            ghost(gc, its.moreX - Math.round(slide()), its.moreY + up, its.moreWide, 30, t("a job"), () -> hands.open(null, null, Part.ADD));
        }
    }

    // The whole of it

    private void head(Brush gc, double w, double up, double t) {
        Workflow flow = view.flow();
        int ways = flow.starts().size();
        world(gc, up, t, ways > 0, "github", ways == 0 ? t("nothing starts it") : ways == 1 ? t("1 thing starts it")
                : t("{0} things start it", ways));
        boolean hot = hands != null && hit(RIGHT - 4, up + 3, w - RIGHT, 24, () -> hands.open(null, null, Part.RIGHTS));
        write(gc, t("it may"), RIGHT, up + 15, QUIET, FineSigns.SAID);
        Color its = flow.rights() != null && flow.rights().all() ? MapSigns.AMBER : flow.rights() == null ? MUTED : TEXT;
        write(gc, Flow.whole(FlowWords.rights(flow.rights()), FineSigns.LINE, w - SAID - 8), SAID, up + 15, hot ? Color.WHITE : its, FineSigns.LINE);
        write(gc, t("secrets"), RIGHT, up + 41, QUIET, FineSigns.SAID);
        Set<String> secrets = flow.secrets();
        boolean over = hands != null && hit(RIGHT - 4, up + 29, w - RIGHT, 24, () -> hands.open(null, null, Part.SECRETS));
        double x = SAID;
        if (!secrets.isEmpty()) {
            Glyph.drawThin(gc, Glyph.Kind.KEY, x, up + 34, 14, MapSigns.AMBER);
            x += 21;
        }
        write(gc, cut(secrets.isEmpty() ? t("none") : String.join("  ", secrets), FineSigns.LINE, w - x - 8), x, up + 41,
                over ? Color.WHITE : secrets.isEmpty() ? MUTED : TEXT, FineSigns.LINE);
        List<Flaw> flaws = view.flaws();
        faults(gc, w, up + 67, (int) flaws.stream().filter(Flaw::grave).count(), flaws.size(), flaws.size() == 1 ? FlowWords.said(flaws.get(0)) : "",
                hands == null ? null : () -> hands.open(null, null, Part.FLAWS));
    }

    /** An empty file: what it may become, those the repository looks like first. */
    private void ready(Brush gc, double w, double up) {
        List<WorkflowMade> all = WorkflowMade.of(view.seen().names());
        double wide = Math.min(280, (w - 60 - 2 * 18) / 3);
        write(gc, t("start with"), 60, up + TOP - 6, QUIET, FineSigns.SAID);
        for (int i = 0; i < all.size(); i++) {
            WorkflowMade one = all.get(i);
            boolean its = one.is(view.seen().names());
            double x = 60 + i % 3 * (wide + 18);
            double y = up + TOP + 14 + i / 3 * 78;
            boolean hot = hands != null && hit(x, y, wide, 58, () -> hands.make(one));
            Crate.draw(gc, x, y, wide, 58, its ? MapSigns.HOUSE : MUTED, its ? Crate.Look.PLAIN : Crate.Look.OFF, hot);
            write(gc, cut(one.name(), FineSigns.WHO, wide - 36), x + 12, y + 19, hot || its ? TEXT : MapSigns.DIM, FineSigns.WHO);
            write(gc, cut(one.said(), FineSigns.SAID, wide - 36), x + 12, y + 39, its ? MapSigns.GREEN : QUIET, FineSigns.SAID);
        }
    }

    // What starts it

    private void starts(Brush gc, FlowPlan its) {
        double shift = -Math.round(slide());
        double up = -Math.round(offset());
        if (its.chips.isEmpty()) {
            return;
        }
        Color light = MapSigns.faded(MapSigns.AMBER, 0.85);
        double first = its.boxes.isEmpty() ? its.chips.get(0).middle() : its.boxes.get(0).hook();
        double low = its.chips.get(its.chips.size() - 1).middle();
        gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.7));
        gc.setLineWidth(1.4);
        gc.strokeLine(TRUNK + 0.5, WALL + 5, TRUNK + 0.5, low);
        for (Chip one : its.chips) {
            double y = one.middle();
            gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.7));
            gc.strokeLine(TRUNK, Math.round(y) + 0.5, FlowPlan.LEFT - 6, Math.round(y) + 0.5);
            MapSigns.arrow(gc, FlowPlan.LEFT - 1, y, 1, MapSigns.MAGENTA);
            boolean hot = hands != null && hit(FlowPlan.LEFT + shift, one.y() + up, FlowPlan.STARTS, one.tall(),
                    () -> hands.open(null, null, Part.STARTS));
            FineSigns.box(gc, FlowPlan.LEFT, one.y(), FlowPlan.STARTS, one.tall(), MapSigns.AMBER, hot ? 0.2 : 0.07,
                    hot ? Color.WHITE : MapSigns.faded(MapSigns.AMBER, 0.8), 1.1);
            sign(gc, one);
            double x = FlowPlan.LEFT + 30;
            double room = FlowPlan.STARTS - 38;
            write(gc, cut(FlowWords.start(one.start().event()), FineSigns.STRONG, room), x, one.y() + 13, TEXT, FineSigns.STRONG);
            for (int i = 0; i < one.said().size(); i++) {
                write(gc, cut(one.said().get(i), FineSigns.SMALLEST, room), x, one.y() + 30 + i * 15, MapSigns.DIM, FineSigns.SMALLEST);
            }
            if (!its.boxes.isEmpty()) {
                double out = FlowPlan.LEFT + FlowPlan.STARTS + 1;
                FineSigns.cable(gc, strand(one, y == first ? new double[]{out, y, its.bus, first} : new double[]{out, y, its.bus, y, its.bus, first,
                        its.bus + 8, first}), light, 1.4);
            }
        }
        for (Box one : its.boxes) {
            if (one.turn() == 0) {
                double y = one.hook();
                FineSigns.cable(gc, strand(one.job().key(), y == first ? new double[]{its.bus, y, one.x() - 5, y}
                        : new double[]{its.bus - 1, first, its.bus, first, its.bus, y, one.x() - 5, y}), light, 1.4);
                MapSigns.arrow(gc, one.x() - 1, y, 1, MapSigns.AMBER);
            }
        }
    }

    private static void sign(Brush gc, Chip one) {
        Glyph.Kind kind = switch (one.start().event()) {
            case "push", "create", "delete" -> Glyph.Kind.COMMIT;
            case "pull_request", "pull_request_target", "merge_group" -> Glyph.Kind.BRANCH;
            case "schedule" -> Glyph.Kind.CLOCK;
            case "workflow_dispatch" -> Glyph.Kind.USER;
            case "release", "registry_package" -> Glyph.Kind.PACKAGE;
            case "workflow_run", "workflow_call", "repository_dispatch" -> Glyph.Kind.LINK;
            case "issues", "issue_comment", "discussion" -> Glyph.Kind.MAIL;
            default -> Glyph.Kind.PULSE;
        };
        Glyph.drawThin(gc, kind, FlowPlan.LEFT + 9, one.y() + 6, 14, MapSigns.AMBER);
    }

    // One job

    private void box(Brush gc, Box box, double x, double y) {
        Job its = box.job();
        boolean on = its.key().equals(job);
        double wide = box.wide();
        boolean faint = !job.isEmpty() && !on && !view.flow().waits(job, its.key()) && !view.flow().waits(its.key(), job);
        gc.save();
        gc.setGlobalAlpha(faint ? 0.5 : 1);
        if (its.copies() != 1) {
            for (int i = 2; i > 0; i--) {
                gc.setFill(WELL);
                gc.fillRect(x + i * 4, y - i * 4, wide, box.tall());
                gc.setStroke(MapSigns.faded(MapSigns.HOUSE, 0.65 - i * 0.18));
                gc.setLineWidth(1);
                gc.strokeRect(x + i * 4 + 0.5, y - i * 4 + 0.5, wide, box.tall());
            }
        }
        boolean hot = hands != null && hit(x, y, wide, box.tall(), () -> hands.open(its, null, null));
        List<Flaw> flaws = view.of(its);
        List<Flaw> own = flaws.stream().filter(one -> one.step() < 0).toList();
        boolean grave = own.stream().anyMatch(Flaw::grave);
        Crate.draw(gc, x, y, wide, box.tall(), grave ? FineSigns.FAULT : on ? MapSigns.CYAN : MapSigns.HOUSE, Crate.Look.PLAIN, hot || on);
        double left = x + 13;
        double end = x + wide - Crate.DOOR - 7;
        String times = its.copies() == 1 ? "" : FlowWords.times(its);
        double taken = 0;
        if (!times.isEmpty()) {
            writeTo(gc, times, end, y + 19, MapSigns.AMBER, FineSigns.STRONG);
            taken = width(times, FineSigns.STRONG) + 8;
        }
        if (!own.isEmpty()) {
            sign(gc, end - taken - 5, y + 19, grave ? FineSigns.FAULT : MapSigns.AMBER);
            taken += 16;
        }
        write(gc, cut(its.title(), FineSigns.WHO, end - left - taken), left, y + 19, TEXT, FineSigns.WHO);
        String minutes = box.rows().isEmpty() && box.more() > 0 ? box.more() == 1 ? t("1 step") : t("{0} steps", box.more())
                : its.minutes().isEmpty() ? "" : t("{0} min", its.minutes());
        String runner = FlowWords.runner(its);
        double said = write(gc, cut(runner, FineSigns.SAID, end - left), left, y + 36, its.uses().isEmpty() ? QUIET : MapSigns.CYAN, FineSigns.SAID);
        if (said + width(minutes, FineSigns.SMALLEST) + 10 <= end - left) {
            writeTo(gc, minutes, end, y + 36, QUIET, FineSigns.SMALLEST);
        }
        double under = y + 52;
        if (!its.services().isEmpty()) {
            write(gc, cut(t("with {0}", String.join(", ", its.services())), FineSigns.SAID, end - left), left, under, MapSigns.CYAN, FineSigns.SAID);
            under += FlowPlan.WHEN;
        }
        String when = FlowWords.when(its.when());
        if (!when.isEmpty()) {
            write(gc, cut(when, FineSigns.SAID, end - left), left, under, MapSigns.AMBER, FineSigns.SAID);
        }
        for (Row row : box.rows()) {
            row(gc, box, row, x, row.y() - box.y() + y, end);
        }
        double last = y + box.tall() - 7;
        if (!its.environment().isEmpty()) {
            double at = last - 5;
            line(gc, left, at - 11, end, at - 11, FineSigns.UNDER);
            MapSigns.arrow(gc, left + 7, at, 1, MapSigns.MAGENTA);
            write(gc, cut(its.environment(), FineSigns.STRONG, end - left - 16), left + 15, at, MapSigns.MAGENTA, FineSigns.STRONG);
            last -= FlowPlan.PLACE;
        }
        if (box.more() > 0 && !box.rows().isEmpty()) {
            write(gc, t("{0} more", box.more()), left, last - 8, MUTED, FineSigns.SAID);
        }
        gc.restore();
    }

    private void row(Brush gc, Box box, Row row, double x, double y, double end) {
        Step its = row.step();
        Job of = box.job();
        double middle = y + FlowPlan.ROW / 2;
        boolean hot = hands != null && hit(x + 4, y, end - x, row.tall(), () -> hands.open(of, its, null));
        boolean on = of.key().equals(job) && its.index() == step;
        if (hot || on) {
            gc.setFill(MapSigns.faded(MapSigns.CYAN, on ? 0.2 : 0.1));
            gc.fillRect(x + 5, y, end - x - 1, row.tall());
        }
        Color colour = its.uses().isEmpty() ? MapSigns.GREEN : MapSigns.CYAN;
        gc.setFill(MapSigns.faded(colour, 0.9));
        if (its.uses().isEmpty()) {
            gc.fillRect(x + 13, middle - 3.5, 2.5, 7);
        } else {
            gc.fillRect(x + 11, middle - 3, 6, 6);
        }
        double right = end;
        List<Flaw> flaws = view.of(of, its);
        if (!flaws.isEmpty()) {
            sign(gc, right - 4, middle, flaws.get(0).grave() ? FineSigns.FAULT : MapSigns.AMBER);
            right -= 15;
        }
        if (!its.used().isEmpty()) {
            Glyph.drawThin(gc, Glyph.Kind.KEY, right - 12, middle - 6, 12, MapSigns.AMBER);
            right -= 18;
        }
        double from = x + 23;
        double wide = 0;
        for (int i = 0; i < row.said().size(); i++) {
            wide = write(gc, cut(row.said().get(i), FineSigns.SAID, right - from), from, middle + i * 14, on || hot ? Color.WHITE : MapSigns.DIM,
                    FineSigns.SAID);
        }
        String when = FlowWords.when(its.when());
        String beside = when.isEmpty() ? FlowWords.beside(its) : when;
        double left = right - from - wide - 10;
        if (!beside.isEmpty() && (width(beside, FineSigns.SMALLEST) <= left || left > 70)) {
            write(gc, cut(beside, FineSigns.SMALLEST, left), from + wide + 9, middle + (row.said().size() - 1) * 14,
                    when.isEmpty() ? MUTED : MapSigns.AMBER, FineSigns.SMALLEST);
        }
    }
}
