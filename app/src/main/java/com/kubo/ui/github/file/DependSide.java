package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.Dependabot;
import com.kubo.github.file.Dependabot.Watch;
import com.kubo.github.file.DependabotCheck;
import com.kubo.github.file.Flaw;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.layout.FlowPane;

/** One kind of packages Dependabot looks after, or what else it could. */
final class DependSide extends PartRows<DependSide.Part> {

    enum Part { FLAWS, KINDS, ADD, KIND, WHERE, OFTEN, MOST, TOGETHER, OUT }

    interface Work {
        List<Flaw> flaws(Watch one);

        boolean change(String key, Flaw.Cure act);

        void cure(Flaw flaw);

        boolean add(String kind, String folder);

        /** @param index -1 for the whole of the file */
        void open(int index);

        void rest();
    }

    private static final List<String> DAYS = List.of("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday");
    private static final int OFFERED = 14;

    private final Work work;
    private Watch its;

    DependSide(Work work) {
        this.work = work;
    }

    Watch watch() {
        return its;
    }

    void show(Watch one, Part part) {
        boolean same = !empty() && (one == null ? its == null : its != null && its.index() == one.index());
        its = one;
        show(same ? null : one == null ? List.of(Part.FLAWS, Part.ADD) : List.of(Part.FLAWS, Part.KIND, Part.WHERE, Part.OFTEN, Part.MOST,
                Part.TOGETHER, Part.OUT), part != null || same ? part : usual());
    }

    void now(Watch one) {
        if (one != null && its != null && one.index() != its.index()) {
            show(one, null);
        } else {
            its = one;
            refresh();
        }
    }

    @Override
    protected Part usual() {
        return !work.flaws(its).isEmpty() ? Part.FLAWS : its == null ? Part.ADD : Part.OFTEN;
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = work.flaws(its);
                yield new Told(t("to fix"), String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN, !all.isEmpty());
            }
            case ADD -> new Told(t("look after more"), "");
            case KIND -> new Told(t("packages"), its.kind());
            case WHERE -> new Told(t("looks in"), its.folder());
            case OFTEN -> new Told(t("how often"), LineWords.often(its.every()) + (its.day().isEmpty() ? "" : " " + LineWords.day(its.day()))
                    + (its.time().isEmpty() ? "" : " " + its.time()));
            case MOST -> new Told(t("at most"), its.most().isEmpty() ? t("{0} proposals", 5) : its.most().equals("0") ? t("only what is dangerous")
                    : t("{0} proposals", its.most()));
            case TOGETHER -> new Told(t("proposals"), its.grouped() ? t("all at once") : t("one for each package"));
            case OUT -> new Told(t("looked after"), t("yes"));
            default -> new Told("", "", "", false);
        };
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected Node last() {
        return null;
    }

    private void once(Object value, String... under) {
        int at = its.index();
        once(() -> work.change("", text -> Dependabot.set(text, at, value, under)));
    }

    @Override
    protected List<Node> inside(Part part) {
        int at = its == null ? -1 : its.index();
        return switch (part) {
            case FLAWS -> work.flaws(its).stream().map(flaw -> {
                String cure = LineWords.cure(flaw);
                return fault(LineWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw));
            }).toList();
            case ADD -> List.of(kinds("", kind -> once(() -> work.add(kind, "/"))));
            case KIND -> List.of(kinds(its.kind(), kind -> once(kind, "package-ecosystem")));
            case WHERE -> {
                List<Node> nodes = new ArrayList<>();
                List<String> all = its.folders();
                for (int i = 0; i < all.size(); i++) {
                    int now = i;
                    Node name = field("folder." + i, all.get(i), "/", 0, value -> {
                        if (value.strip().startsWith("/")) {
                            List<String> next = new ArrayList<>(all);
                            next.set(now, value.strip());
                            work.change("folder." + now, text -> Dependabot.folders(text, at, next));
                        }
                    });
                    nodes.add(all.size() == 1 ? line(name) : line(name, cross(() -> once(() -> {
                        List<String> next = new ArrayList<>(all);
                        next.remove(now);
                        return work.change("", text -> Dependabot.folders(text, at, next));
                    }))));
                }
                nodes.add(created("/api", "folder.new", "/\\S*", folder -> once(() -> {
                    List<String> next = new ArrayList<>(all);
                    next.add(folder);
                    return work.change("", text -> Dependabot.folders(text, at, next));
                })));
                yield nodes;
            }
            case OFTEN -> often();
            case MOST -> List.of(new Segments<>(List.of(new Cell<>("0", "0"), new Cell<>("3", "3"), new Cell<>("", "5"), new Cell<>("10", "10"),
                    new Cell<>("20", "20")), its.most().equals("5") ? "" : its.most(), value -> once(value.isEmpty() ? null : Integer.valueOf(value),
                    "open-pull-requests-limit")));
            case TOGETHER -> {
                String kind = its.kind();
                yield List.of(new Segments<>(List.of(new Cell<>(false, t("one for each package")), new Cell<>(true, t("all at once"))), its.grouped(),
                        value -> once(() -> work.change("", text -> Dependabot.together(text, at, kind, value)))));
            }
            case OUT -> List.of(Sheet.link(t("take it out"), () -> {
                rest();
                if (work.change("", text -> Dependabot.drop(text, at))) {
                    work.open(-1);
                }
            }));
            default -> List.of();
        };
    }

    private List<Node> often() {
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(DependabotCheck.OFTEN.stream().filter(one -> !one.equals("cron") || its.every().equals("cron")).map(one ->
                new Cell<>(one, LineWords.often(one))).toList(), its.every(), 2, value -> once(value, "schedule", "interval")));
        if (its.every().equals("weekly")) {
            nodes.add(new Segments<>(DAYS.stream().map(one -> new Cell<>(one, LineWords.day(one))).toList(),
                    its.day().isEmpty() ? "monday" : its.day(), 3,
                    value -> once(value.equals("monday") ? null : value, "schedule", "day")));
        }
        int at = its.index();
        nodes.add(line(title(t("at")), field("time", its.time(), "05:00", 90, value -> {
            String now = value.strip();
            if (now.isEmpty() || now.matches("([01]\\d|2[0-3]):[0-5]\\d")) {
                work.change("time", text -> Dependabot.set(text, at, now.isEmpty() ? null : now, "schedule", "time"));
            }
        }), quiet(its.zone().isEmpty() ? "UTC" : its.zone())));
        return nodes;
    }

    private Node kinds(String now, java.util.function.Consumer<String> act) {
        FlowPane chips = new FlowPane(6, 6);
        Dependabot.KINDS.stream().limit(OFFERED).forEach(one -> chips.getChildren().add(chip(one, one.equals(now) ? MapSigns.CYAN : MapSigns.HOUSE, 0,
                () -> {
                    if (!one.equals(now)) {
                        act.accept(one);
                    }
                })));
        return chips;
    }
}
