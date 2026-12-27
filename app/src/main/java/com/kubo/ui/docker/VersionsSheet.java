package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.docker.Versions;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.Sheet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Which newer versions there are of all that runs here, and all of them put in place one after the other. */
final class VersionsSheet extends Sheet {

    /** What goes together: the services of a stack that run the same image, or one container started by hand. */
    private record Unit(Box box, List<String> services, Versions.Found found) {
        String key() {
            return box.stack() + "/" + box.called() + "/" + found.image();
        }

        String called() {
            return (box.stack() + " " + (services.isEmpty() ? box.called() : String.join(", ", services))).strip();
        }
    }

    private static final long BIG = 5L << 30;

    private final YardDesk desk;
    private final VBox newer = new VBox();
    private final VBox newerRow;
    private final VBox others = new VBox(5);
    private final VBox othersRow;
    private final Segments<Boolean> data;
    private final VBox dataRow;
    /** Those that were left out by hand. */
    private final Map<String, Boolean> chosen = new LinkedHashMap<>();
    /** How each one went, or what is being done to it. */
    private final Map<String, String> told = new LinkedHashMap<>();
    private final Map<String, String> tone = new LinkedHashMap<>();
    private List<Unit> units = List.of();
    private boolean working;

    VersionsSheet(YardDesk desk) {
        super(t("new versions"), desk::hide);
        this.desk = desk;
        newerRow = row(t("newer"), newer);
        add(newerRow);
        data = new Segments<>(List.of(new Cell<>(true, t("copied first")), new Cell<>(false, t("without a copy"))), true, null);
        dataRow = row(t("data"), data);
        add(dataRow);
        othersRow = row(t("the others"), others);
        add(othersRow);
        primary(t("update all"), this::go).setDisable(true);
        secondary(t("look again"), () -> desk.reader().versions());
        changed();
    }

    /** Why an image is left as it is, empty when it can be asked for. */
    static String kept(Versions.State state) {
        return switch (state) {
            case MADE_HERE -> t("made on this server: nobody publishes it");
            case PINNED -> t("asked for by its digest: that one and no other");
            case PRIVATE -> t("its registry only answers those who sign in");
            case UNREACHABLE -> t("its registry does not answer");
            case BUSY -> t("its registry says it was asked too often, later");
            default -> "";
        };
    }

    /** More is known. */
    void changed() {
        if (working) {
            return;
        }
        Yard yard = desk.yard();
        News news = desk.reader().news();
        units = units(yard, news);
        newer.getChildren().clear();
        List<Node> lines = new ArrayList<>();
        for (Unit unit : units) {
            lines.add(line(unit));
        }
        newer.getChildren().add(lines(lines));
        show(newerRow, !units.isEmpty());
        show(dataRow, units.stream().anyMatch(unit -> !Remake.copies(yard, unit.box(), "").isEmpty()));
        others.getChildren().clear();
        Map<String, List<Versions.Found>> why = news.found().values().stream().filter(one -> one.to() == null)
                .sorted(java.util.Comparator.comparing(Versions.Found::image))
                .collect(Collectors.groupingBy(one -> kept(one.state()), LinkedHashMap::new,
                        Collectors.toList()));
        why.forEach((words, its) -> {
            String names = its.stream().map(one -> (BoxWords.program(one.image()) + " " + Box.tag(one.image())).strip()
                    + (one.leap().isEmpty() ? "" : " (" + one.leap() + ")")).distinct().collect(Collectors.joining(", "));
            others.getChildren().add(words.isEmpty() ? words(t("nothing newer: {0}", names)) : quiet(names + "  ·  " + words));
        });
        show(othersRow, !why.isEmpty());
        if (news.working()) {
            say(Tone.WORKING, t("{0} of {1} asked", news.found().size(), news.asked()));
        } else {
            say(Tone.NOTE, news.at() == null ? "" : units.isEmpty() ? t("everything is up to date") : "");
        }
        count();
    }

    private void count() {
        long many = units.stream().filter(this::on).count();
        primaryButton().setText(many == 1 ? t("update 1") : t("update {0}", many));
        primaryButton().setDisable(many == 0 || working || desk.reader().news().working());
    }

    private boolean on(Unit unit) {
        return chosen.getOrDefault(unit.key(), true) && !"good".equals(tone.get(unit.key()));
    }

    private static List<Unit> units(Yard yard, News news) {
        List<Unit> all = new ArrayList<>();
        for (News.Fresh fresh : news.fresh(yard)) {
            Map<String, List<Box>> stacks = fresh.boxes().stream().collect(Collectors.groupingBy(Box::stack, LinkedHashMap::new,
                    Collectors.toList()));
            stacks.forEach((stack, boxes) -> {
                if (stack.isEmpty()) {
                    boxes.forEach(box -> all.add(new Unit(box, List.of(), fresh.found())));
                } else {
                    all.add(new Unit(boxes.get(0), boxes.stream().map(box -> box.container().service()).distinct().toList(), fresh.found()));
                }
            });
        }
        return all;
    }

    private Node line(Unit unit) {
        String program = BoxWords.program(unit.found().image());
        String words = program + "  " + unit.box().version() + " → " + (unit.found().next().isEmpty() && unit.found().version().isEmpty()
                ? t("made again")
                : unit.found().tag());
        Check check = new Check(words, unit.called(), chosen.getOrDefault(unit.key(), true), on -> {
            chosen.put(unit.key(), on);
            count();
        });
        String how = told.getOrDefault(unit.key(), "");
        Label state = tone(quiet(how), tone.get(unit.key()));
        return line(check, state, link(t("choose"), () -> {
            desk.hide(this);
            desk.update(unit.box());
        }));
    }

    // One after the other

    private void go() {
        if (desk.taken(this)) {
            return;
        }
        Deque<Unit> left = new ArrayDeque<>(units.stream().filter(this::on).toList());
        desk.withRoot(() -> {
            working = true;
            body().setDisable(true);
            primaryButton().setDisable(true);
            next(left, new int[2]);
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void next(Deque<Unit> left, int[] went) {
        Unit unit = left.poll();
        if (unit == null) {
            working = false;
            body().setDisable(false);
            String said = went[0] == 1 ? t("1 updated") : t("{0} updated", went[0]);
            desk.say(went[1] == 0, went[1] == 0 ? said : said + "  ·  " + (went[1] == 1 ? t("1 did not go through")
                    : t("{0} did not go through", went[1])));
            if (went[1] == 0) {
                desk.hide(this);
            } else {
                changed();
            }
            return;
        }
        // The one before may have changed the same file, and the containers have other ids since.
        Box box = desk.yard().of(unit.box().stack()).stream().filter(one -> one.name().equals(unit.box().name())).findFirst().orElse(unit.box());
        Maker maker = desk.maker(box);
        tell(unit, t("reading"), "");
        maker.prepare(desk.yard(), desk.known(box.stack()), () -> {
            Collection<String> services = unit.services();
            Maker.Planned plan = maker.plan(desk.yard(), services, List.of(new Remake.Version(unit.found().to())), copies(unit, box), true);
            if (plan.change() == null) {
                went[1]++;
                over(unit, plan.why(), "warn", left, went);
                return;
            }
            desk.make(box, plan.change(), told -> {
                String doing = JobWords.doing(told, box.stack());
                if (doing != null) {
                    tell(unit, doing, "");
                }
            }, outcome -> {
                went[outcome.good() ? 0 : 1]++;
                if (outcome.good()) {
                    desk.note(desk.moment(Moment.What.UPDATED, box, box.version() + " → " + unit.found().tag(), Math.max(0, outcome.away())));
                    over(unit, JobWords.cut(outcome.away()).isEmpty() ? t("done") : JobWords.cut(outcome.away()), "good", left, went);
                } else {
                    if (outcome.end() == Jobs.End.BACK) {
                        desk.note(desk.moment(Moment.What.WENT_BACK, box, box.version(), 0));
                    }
                    over(unit, JobWords.ended(outcome, box.version()), "bad", left, went);
                }
            });
        });
    }

    private void over(Unit unit, String words, String how, Deque<Unit> left, int[] went) {
        tell(unit, words, how);
        next(left, went);
    }

    /** What is big, or has no room, is not copied unasked. */
    private List<Jobs.Copy> copies(Unit unit, Box box) {
        if (!data.chosen()) {
            return List.of();
        }
        Yard yard = desk.yard();
        List<Jobs.Copy> all = Remake.copies(yard, box, unit.found().tag().isEmpty() ? t("update") : unit.found().tag());
        long size = all.stream().mapToLong(one -> Math.max(0, yard.size(one.from()))).sum();
        long free = yard.around().free();
        return size > BIG || free > 0 && size > free * 0.9 ? List.of() : all;
    }

    private void tell(Unit unit, String words, String how) {
        told.put(unit.key(), words);
        tone.put(unit.key(), how);
        int at = units.indexOf(unit);
        say(Tone.WORKING, unit.called() + "  ·  " + words);
        if (at >= 0 && newer.getChildren().get(0) instanceof VBox lines) {
            Node line = line(unit);
            if (at > 0) {
                line.getStyleClass().add("sheet-seam");
            }
            lines.getChildren().set(at, line);
        }
    }
}
