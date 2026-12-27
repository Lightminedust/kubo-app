package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.Flaw;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.LineHints;
import com.kubo.github.file.RepoSeen;
import com.kubo.github.file.RuleCheck;
import com.kubo.github.file.RuleSet;
import com.kubo.github.file.Rules;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.Rule;
import com.kubo.github.file.Rules.State;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;

/** What a file of patterns, or one of its lines, is set to. */
final class RuleSide extends PartRows<RuleSide.Part> {

    enum Part { FLAWS, ADD, SETS, FRESH, RULE, HOW, FILES }

    interface Work {
        GitKind kind();

        Rules rules();

        RepoSeen seen();

        List<Item> of(Rule rule);

        /** @param rule null for all of them */
        List<Flaw> flaws(Rule rule);

        boolean change(String key, Flaw.Cure act);

        void add(RuleSet set);

        /** @param line the one that is looked at, 0 for the whole of the file */
        void open(int line);

        void cure(Flaw flaw);

        void rest();
    }

    private final Work work;
    private Rule rule;

    RuleSide(Work work) {
        this.work = work;
    }

    Rule rule() {
        return rule;
    }

    void show(Rule rule, Part part) {
        boolean same = !empty() && (rule == null) == (this.rule == null) && (rule == null || rule.line() == this.rule.line());
        this.rule = rule;
        show(same ? null : rule == null ? List.of(Part.FLAWS, Part.ADD, Part.FRESH, Part.SETS) : List.of(Part.FLAWS, Part.RULE, Part.HOW, Part.FILES),
                part != null || same ? part : usual());
    }

    /** @param before what makes the drawing follow */
    void show(Rule rule, Part part, Runnable before) {
        rest();
        before.run();
        show(rule, part);
    }

    void now(Rule rule) {
        this.rule = rule;
        refresh();
    }

    @Override
    protected Part usual() {
        return told(Part.FLAWS).shown() ? Part.FLAWS : rule != null ? work.kind() == GitKind.IGNORE ? Part.RULE : Part.HOW : Part.ADD;
    }

    private List<RuleSet> sets() {
        return work.kind() == GitKind.IGNORE ? RuleSet.of(work.seen().names(), work.rules()) : List.of();
    }

    private List<Item> fresh() {
        return work.kind() != GitKind.IGNORE ? List.of() : work.seen().files().stream().filter(one -> one.state() == State.NEW
                && !work.rules().holds(one)).toList();
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = work.flaws(rule);
                yield new Told(t("to fix"), String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN, !all.isEmpty());
            }
            case ADD -> new Told(t("a line"), t("one more"));
            case SETS -> new Told(t("usual ones"), String.join(", ", sets().stream().map(RuleSet::name).toList()), "", !sets().isEmpty());
            case FRESH -> new Told(t("not yet in"), LineWords.many(fresh()), "", !fresh().isEmpty());
            case RULE -> new Told(t("pattern"), rule.written());
            case HOW -> new Told(work.kind() == GitKind.OWNERS ? t("asked") : t("treated"), work.kind() == GitKind.OWNERS ? rule.said().isEmpty()
                    ? t("nobody") : String.join(", ", rule.said()) : LineWords.ways(rule), "", work.kind() != GitKind.IGNORE);
            case FILES -> new Told(t("it is about"), work.of(rule).isEmpty() ? work.seen().there() ? t("nothing here now") : t("not read")
                    : LineWords.many(work.of(rule)));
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

    private void once(Flaw.Cure act) {
        once(() -> work.change("", act));
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case FLAWS -> work.flaws(rule).stream().map(flaw -> {
                String cure = LineWords.cure(flaw);
                return fault(LineWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw));
            }).toList();
            case ADD -> add();
            case SETS -> sets().stream().<Node>map(one -> line(Sheet.link(one.name(), () -> work.add(one)), gap(), quiet(few(one.lines())))).toList();
            case FRESH -> fresh().stream().limit(40).<Node>map(one -> line(quiet(short_(one.path())), gap(), Sheet.link(t("hold it back"), () ->
                    once(text -> Rules.add(text, "/" + one.path() + (one.folder() ? "/" : ""), false))))).toList();
            case RULE -> rule_();
            case HOW -> work.kind() == GitKind.OWNERS ? who() : how();
            case FILES -> work.of(rule).stream().limit(60).<Node>map(one -> line(quiet(short_(one.path() + (one.folder() ? "/" : ""))), gap(),
                    quiet(work.kind() == GitKind.IGNORE && one.state() == State.FOLLOWED ? t("followed") : ""))).toList();
        };
    }

    private static String few(List<String> lines) {
        return String.join("  ", lines.subList(0, Math.min(3, lines.size()))) + (lines.size() > 3 ? "  +" + (lines.size() - 3) : "");
    }

    /** The end of a long way tells more than its beginning. */
    private static String short_(String path) {
        return path.length() > 44 ? "…" + path.substring(path.length() - 43) : path;
    }

    private List<Node> add() {
        TextField field = new TextField();
        field.setId("rule.new");
        field.setPromptText(work.kind() == GitKind.OWNERS ? "/src/ @alex" : work.kind() == GitKind.ATTRIBUTES ? "*.sh eol=lf" : "*.log");
        field.getStyleClass().add("kfield");
        javafx.scene.layout.HBox.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);
        Label says = quiet("");
        field.textProperty().addListener((observable, before, now) -> says.setText(tried(now)));
        Runnable make = () -> {
            String its = field.getText().strip();
            wrong(field, its.isEmpty());
            if (!its.isEmpty()) {
                once(text -> Rules.add(text, its, false));
            }
        };
        field.setOnAction(event -> make.run());
        return List.of(line(field, Sheet.link(t("add it"), make)), says);
    }

    /** What a line would be about, before it is there. */
    private String tried(String line) {
        if (line.isBlank() || !work.seen().there()) {
            return "";
        }
        Rules one = Rules.of(work.kind(), line.strip());
        if (one.all().isEmpty()) {
            return "";
        }
        List<Item> its = one.about(work.kind() == GitKind.IGNORE ? work.seen().files() : work.seen().files().stream()
                .filter(file -> file.state() == State.FOLLOWED).toList()).get(one.all().get(0));
        return its.isEmpty() ? t("nothing here now") : its.size() == 1 ? its.get(0).path() : LineWords.many(its);
    }

    private void write(String key, String pattern, List<String> said) {
        int line = rule.line();
        work.change(key, text -> Rules.put(text, line, RuleCheck.written(pattern, said)));
    }

    private List<Node> rule_() {
        List<Node> nodes = new ArrayList<>();
        int line = rule.line();
        nodes.add(line(field("rule", rule.written(), "*.log", 0, value -> {
            if (!value.isBlank()) {
                write("rule", work.kind() == GitKind.IGNORE ? value : value.strip().replace(" ", "\\ "), rule.said());
            }
        })));
        String said = LineWords.about(rule);
        if (!said.isEmpty()) {
            nodes.add(quiet(said));
        }
        String bare = rule.pattern().replaceFirst("^/", "");
        if (!bare.replaceFirst("/$", "").contains("/")) {
            String not = rule.not() ? "!" : "";
            nodes.add(new Segments<>(List.of(new Cell<>(false, t("wherever it is")), new Cell<>(true, t("in this folder only"))), rule.here(),
                    value ->
                    once(text -> Rules.put(text, line, not + RuleCheck.written(value ? "/" + bare : bare, rule.said())))));
        }
        if (work.kind() == GitKind.IGNORE) {
            nodes.add(new Segments<>(List.of(new Cell<>(false, com.kubo.i18n.Words.context("git", "held back")), new Cell<>(true, t("brought back"))),
                    rule.not(), value ->
                    once(text -> Rules.put(text, line, (value ? "!" : "") + rule.pattern()))));
        }
        nodes.add(Sheet.link(t("take it out"), () -> {
            rest();
            if (work.change("", text -> Rules.drop(text, line))) {
                work.open(0);
            }
        }));
        return nodes;
    }

    private List<Node> who() {
        List<Node> nodes = new ArrayList<>();
        for (String one : rule.said()) {
            nodes.add(line(quiet(one), gap(), cross(() -> {
                List<String> next = new ArrayList<>(rule.said());
                next.remove(one);
                int line = rule.line();
                String pattern = rule.pattern();
                once(text -> Rules.put(text, line, RuleCheck.written(pattern, next)));
            })));
        }
        Set<String> others = new LinkedHashSet<>();
        work.rules().all().forEach(one -> others.addAll(one.said()));
        others.removeAll(rule.said());
        if (!others.isEmpty()) {
            nodes.add(chips(others.stream().limit(12).<Node>map(one -> more(one, () -> ask(one))).toList()));
        }
        nodes.add(created("@alex", "owner.new", "@[A-Za-z0-9][\\w-]*(/[\\w.-]+)?|[^@\\s]+@[^@\\s]+\\.[^@\\s]+", t("add it"), this::ask));
        return nodes;
    }

    private void ask(String who) {
        List<String> next = new ArrayList<>(rule.said());
        next.add(who);
        int line = rule.line();
        String pattern = rule.pattern();
        once(text -> Rules.put(text, line, RuleCheck.written(pattern, next)));
    }

    private List<Node> how() {
        List<Node> chips = new ArrayList<>();
        int line = rule.line();
        String pattern = rule.pattern();
        LineHints.ways().forEach((word, said) -> {
            if (word.equals("text") || word.equals("-text") && rule.said().contains("filter=lfs")) {
                return;
            }
            boolean on = rule.said().contains(word) || rule.said().contains(word + "=true");
            chips.add(chip(said, on ? MapSigns.CYAN : MapSigns.MUTED, 0, () -> {
                List<String> next = new ArrayList<>(rule.said());
                List<String> whole = word.equals("filter=lfs") ? List.of("filter=lfs", "diff=lfs", "merge=lfs", "-text") : List.of(word);
                if (on) {
                    next.removeAll(whole);
                    next.remove(word + "=true");
                } else {
                    // One end of a line at a time, and what is no text has none.
                    next.removeIf(one -> word.startsWith("eol=") && (one.startsWith("eol=") || one.equals("binary"))
                            || word.equals("binary") && (one.startsWith("eol=") || one.startsWith("text")));
                    next.addAll(whole);
                }
                once(text -> Rules.put(text, line, RuleCheck.written(pattern, next)));
            }));
        });
        return List.of(chips(chips), line(field("how", String.join(" ", rule.said()), "eol=lf", 0, value -> {
            write("how", pattern, List.of(value.strip().split("\\s+")));
        })));
    }

    private static FlowPane chips(List<Node> all) {
        FlowPane pane = new FlowPane(7, 7);
        pane.getChildren().addAll(all);
        return pane;
    }
}
