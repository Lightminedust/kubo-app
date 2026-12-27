package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Jobs;
import com.kubo.conf.LineDiff;
import com.kubo.docker.Overhaul;
import com.kubo.docker.Shift;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Moment;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** Before the changes of a stack reach the server: who is away for them, what changes, and what is done should they not hold. */
final class ApplySheet extends Sheet {

    private static final int MOST = 60;

    private final YardDesk desk;
    private Overhaul all;
    private final Runnable done;
    private final YardStrip strip = new YardStrip();
    private final ShiftMap map = new ShiftMap();
    private final VBox lines = new VBox(3);
    private final Segments<Boolean> back;
    private final List<Jobs.Step> ties = new ArrayList<>();
    private final Supplier<Overhaul> again;
    private boolean copied = true;
    /** What only sets limits needs nothing to stop, on a container no file describes. */
    private boolean light;
    private boolean busy;

    /** @param again what is to be done, as things stand when it is asked; @param done once what is written is what the server has */
    ApplySheet(YardDesk desk, Supplier<Overhaul> again, Runnable done) {
        super(t("apply to {0}", again.get().name()), desk::hide);
        this.desk = desk;
        this.again = again;
        this.done = done;
        all = again.get();
        light = all.light();
        boolean quiet = all.quiet();
        draw();
        pin(strip);
        map.show(all);
        add(map);
        List<Jobs.Copy> copies = all.copies();
        if (!copies.isEmpty()) {
            long size = copies.stream().mapToLong(one -> Math.max(0, desk.yard().size(one.from()))).sum();
            section(t("data"), new Segments<>(List.of(new Cell<>(true, t("copied first"), size > 0 ? BoxWords.size(size) : ""),
                    new Cell<>(false, t("without a copy"))), true, value -> {
                        copied = value;
                        draw();
                    }));
        }
        back = new Segments<>(List.of(new Cell<>(true, t("back as it was")), new Cell<>(false, t("left so"))), true, value -> { });
        if (!quiet && !light) {
            section(t("if it does not hold"), back);
        }
        if (!all.alone()) {
            lines();
        }
        primary(quiet ? t("save") : t("apply"), this::go);
        say(Tone.NOTE, note());
    }

    /** What runs on meanwhile, or that nothing runs. */
    private String note() {
        List<Box> kept = all.kept();
        return light ? t("nothing stops") : all.quiet() ? t("nothing of it runs, only the files change") : kept.isEmpty() ? ""
                : kept.size() == 1 ? t("{0} runs on meanwhile", kept.get(0).called())
                : t("{0} run on meanwhile", names(kept.stream().map(Box::called).toList(), 4));
    }

    private static String names(List<String> all, int most) {
        return all.stream().limit(most).collect(Collectors.joining(", ")) + (all.size() > most ? " +" + (all.size() - most) : "");
    }

    /** The way the changes go. */
    private void draw() {
        List<Stop> stops = new ArrayList<>();
        List<Tie> way = new ArrayList<>();
        ties.clear();
        int many = all.shifts().size();
        stops.add(Stop.of(YardStrip.Sign.COMPUTER, MapSigns.CYAN, many == 1 ? t("1 change") : t("{0} changes", many), ""));
        List<String> images = all.images();
        if (!images.isEmpty() && !all.quiet()) {
            next(stops, way, Jobs.Step.FETCH, Stop.of(YardStrip.Sign.LAYERS, FineSigns.VIOLET,
                    BoxWords.program(images.get(0)) + (images.size() > 1 ? " +"
                    + (images.size() - 1) : ""), Box.tag(images.get(0))), FineSigns.VIOLET);
        }
        List<Jobs.Text> files = all.draft().written();
        if (!all.alone()) {
            next(stops, way, Jobs.Step.CHECK, Stop.of(YardStrip.Sign.FILE, MapSigns.CYAN, files.isEmpty() ? "" : last(files.get(0).path())
                + (files.size() > 1 ? " +" + (files.size() - 1) : ""), t("checked")), MapSigns.CYAN);
        }
        if (!all.built().isEmpty()) {
            next(stops, way, Jobs.Step.BUILD, Stop.of(YardStrip.Sign.LAYERS, FineSigns.VIOLET, names(all.built(), 1), t("built")), FineSigns.VIOLET);
        }
        List<String> cut = all.cut().stream().map(Box::called).distinct().toList();
        if (!cut.isEmpty() && !light) {
            next(stops, way, Jobs.Step.STOP, Stop.box(MapSigns.AMBER, names(cut, 2), t("stopped"), 0).gone(), MapSigns.AMBER);
        }
        List<Jobs.Copy> copies = copied ? all.copies() : List.of();
        if (!copies.isEmpty()) {
            next(stops, way, Jobs.Step.COPY, Stop.of(YardStrip.Sign.DISC, FineSigns.VIOLET, shown(copies.get(0).from()) + (copies.size() > 1 ? " +"
                    + (copies.size() - 1) : ""), t("copied")), FineSigns.VIOLET);
        }
        if (!all.up().isEmpty()) {
            next(stops, way, Jobs.Step.MAKE, Stop.box(MapSigns.GREEN, names(all.up(), 2), light ? t("runs on") : t("started"), 0.6), MapSigns.GREEN);
        }
        strip.show(stops, way);
    }

    private void next(List<Stop> stops, List<Tie> way, Jobs.Step step, Stop stop, Color colour) {
        stops.add(stop);
        way.add(Tie.of(colour));
        ties.add(step);
    }

    private String shown(String volume) {
        String prefix = all.alone() ? "/" : all.name() + "_";
        return volume.startsWith(prefix) ? volume.substring(prefix.length()) : volume.substring(volume.lastIndexOf('/') + 1);
    }

    private static String last(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** The lines of the files, once they are asked for; the secrets of the .env stay hidden. */
    private void lines() {
        List<Node> told = new ArrayList<>();
        all.draft().lines().forEach((path, its) -> {
            told.add(quiet(last(path)));
            boolean env = path.equals(all.draft().envPath());
            for (LineDiff.Line line : its.subList(0, Math.min(MOST, its.size()))) {
                boolean in = line.change() == LineDiff.Change.IN;
                Label words = words((in ? "+ " : "- ") + (env ? line.text().replaceFirst("=.+", "=••••••") : line.text().stripTrailing()));
                words.setWrapText(false);
                told.add(tone(words, in ? "good" : "bad"));
            }
        });
        lines.getChildren().setAll(told);
        show(lines, false);
        int many = all.draft().lines().values().stream().mapToInt(List::size).sum();
        Node[] link = new Node[1];
        link[0] = link(many == 1 ? t("1 line of the files") : t("{0} lines of the files", many), () -> {
            show(lines, !lines.isVisible());
            fit();
        });
        add(link[0]);
        add(lines);
    }

    private void fit() {
        requestLayout();
    }

    private void go() {
        if (busy || desk.taken(this)) {
            return;
        }
        // It may be some time since the window was opened.
        all = again.get();
        if (light) {
            Service its = all.draft().file().service(all.name());
            Box box = desk.yard().boxes().stream().filter(one -> one.stack().isEmpty() && one.called().equals(all.name())).findFirst().orElse(null);
            if (box == null) {
                say(Tone.PROBLEM, t("this container is no longer there"));
            } else {
                say(Tone.WORKING, t("sending"));
                desk.send(this, t("settings of {0}", box.called()), () -> desk.docker().limits(box.id(), its.memory(), its.cores(), its.policy()),
                        t("{0}: applied", box.called()), desk.moment(Moment.What.CHANGED, box, changes(all.shifts()), 0), why -> {
                            if (why == null) {
                                done.run();
                            } else {
                                say(Tone.PROBLEM, why);
                            }
                        });
            }
            return;
        }
        desk.withRoot(() -> {
            busy = true;
            body().setDisable(true);
            say(Tone.WORKING, t("sending"));
            desk.overhaul(all, all.change(copied, back.chosen()), told -> {
                String doing = JobWords.doing(told, all.name());
                if (doing != null) {
                    say(Tone.WORKING, doing);
                    int tie = ties.indexOf(told.step() == Jobs.Step.WAIT || told.step() == Jobs.Step.BACK ? Jobs.Step.MAKE : told.step());
                    if (tie >= 0) {
                        strip.at(tie);
                    }
                }
            }, this::over, why -> {
                busy = false;
                body().setDisable(false);
                say(Tone.PROBLEM, why);
            });
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void over(YardJobs.Outcome outcome) {
        strip.at(-1);
        String stack = all.name();
        busy = false;
        if (outcome.good() || outcome.end() == Jobs.End.LEFT) {
            remember(outcome);
            done.run();
        }
        if (outcome.good()) {
            desk.hide(this);
            String cut = all.cut().isEmpty() ? "" : JobWords.cut(outcome.away());
            desk.say(true, t("{0}: applied", stack) + (cut.isEmpty() ? "" : "  ·  " + cut));
            return;
        }
        if (outcome.end() == Jobs.End.BACK) {
            all.cut().forEach(one -> desk.note(desk.moment(Moment.What.WENT_BACK, one, "", 0)));
        }
        body().setDisable(false);
        String why = JobWords.over(outcome);
        say(Tone.PROBLEM, why);
        desk.say(false, t("{0}: {1}", stack, why));
    }

    /** What each of them went through, for its history. */
    private void remember(YardJobs.Outcome outcome) {
        String stack = all.alone() ? "" : all.name();
        for (String service : all.up()) {
            List<Shift> its = all.shifts().stream().filter(one -> one.service().equals(service) && one.kind() != Shift.Kind.ADDED).toList();
            if (its.isEmpty()) {
                continue;
            }
            Shift image = its.stream().filter(one -> one.kind() == Shift.Kind.IMAGE).findFirst().orElse(null);
            ShiftWords told = image == null ? null : ShiftWords.of(image, all.draft());
            desk.note(told != null ? new Moment(Instant.now(), Moment.What.UPDATED, service, stack, told.before() + " → " + told.after(),
                    Math.max(0, outcome.away()))
                    : new Moment(Instant.now(), Moment.What.CHANGED, service, stack, changes(its), 0));
        }
    }

    private String changes(List<Shift> its) {
        return its.stream().map(one -> ShiftWords.of(one, all.draft()).about()).distinct().limit(3).collect(Collectors.joining(", "));
    }
}
