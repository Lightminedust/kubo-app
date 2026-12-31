package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.Box.Index;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoRule;
import com.kubo.databases.mongo.MongoText;
import com.kubo.databases.mongo.Shape.Field;
import com.kubo.databases.mongo.Shape.Link;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** What there is to know and to change of one collection. */
final class BoxSide extends PartRows<BoxSide.Part> {

    enum Part { FAULTS, SIZE, FIELDS, LINKS, INDEXES, RULE, OUT, IN, NAME, EMPTY, DROP }

    private final MongoDesk desk;
    /** The fields an index is made on as they are clicked, and those that go down. */
    private final Map<String, Integer> index = new LinkedHashMap<>();
    private boolean unique;
    private String days = "";
    private String field = "";
    private String rule = "";
    private boolean strict = true;

    BoxSide(MongoDesk desk) {
        this.desk = desk;
    }

    void show(boolean other) {
        if (other) {
            index.clear();
            unique = false;
            days = "";
            field = "";
            rule = "";
            strict = !Bson.text(desk.box().options().get("validationAction")).equals("warn");
            show(List.of(Part.values()), desk.room().flaws(desk.box()).isEmpty() ? Part.FIELDS : Part.FAULTS);
        }
        refresh();
    }

    void open(Part part) {
        show(List.of(Part.values()), part);
        refresh();
    }

    /** One of its fields, folded out. */
    void field(String path) {
        field = path;
        open(Part.FIELDS);
    }

    @Override
    protected Told told(Part part) {
        Box its = desk.box();
        List<BoxFlaw> flaws = desk.room().flaws(its);
        boolean real = its.writable();
        return switch (part) {
            case FAULTS -> new Told(t("to fix"), flaws.isEmpty() ? "" : MongoWords.said(flaws.get(0)),
                    flaws.stream().anyMatch(BoxFlaw::grave) ? BAD : WARN,
                    !flaws.isEmpty());
            case SIZE -> new Told(t("takes"), its.stored() <= 0 ? "" : Figures.bytes(its.stored()) + (its.indexed() <= 0 ? "" : "  \u00b7  "
                    + t("{0} of indexes", Figures.bytes(its.indexed()))), "", its.stored() > 0);
            case FIELDS -> new Told(t("fields"), desk.shape().read() == 0 ? "" : String.valueOf(desk.shape().every().size()), "", true);
            case LINKS -> new Told(Words.context("sql", "links"), links(its), "", !links(its).isEmpty());
            case INDEXES -> new Told(t("indexes"), String.valueOf(its.indexes().size()), "", its.kind() != Box.Kind.VIEW);
            case RULE -> new Told(t("has to be"), its.rule().isEmpty() ? t("anything") : strict ? t("refused when it is not")
                    : t("only noted when it is not"),
                    "", real && its.kind() == Box.Kind.BOX);
            case OUT -> new Told(t("export"), "json, csv, bson", "", true);
            case IN -> new Told(t("import"), "json, csv, bson", "", real);
            case NAME -> new Told(t("name"), its.name(), "", real && its.kind() == Box.Kind.BOX);
            case EMPTY -> new Told(t("empty it"), "", "", real && its.kind() == Box.Kind.BOX);
            case DROP -> new Told(t("delete"), "", "", true);
        };
    }

    private String links(Box its) {
        List<String> all = new ArrayList<>();
        desk.room().from(its.name()).stream().map(Link::to).distinct().forEach(one -> all.add("\u2192 " + one));
        desk.room().into(its.name()).stream().map(Link::box).distinct().forEach(one -> all.add("\u2190 " + one));
        return String.join("  ", all);
    }

    @Override
    protected Node last() {
        return null;
    }

    @Override
    protected void rest() {
        // Each change has its own word.
    }

    @Override
    protected List<Node> inside(Part part) {
        Box its = desk.box();
        return switch (part) {
            case FAULTS -> desk.room().flaws(its).stream().map(one -> {
                Label detail = quiet(MongoWords.detail(one));
                detail.setWrapText(true);
                detail.setMinWidth(0);
                return (Node) new VBox(2, fault(MongoWords.said(one), one.grave(), MongoWords.cure(one), () -> desk.cure(one)), detail);
            }).toList();
            case SIZE -> size(its);
            case FIELDS -> fields();
            case LINKS -> ties(its);
            case INDEXES -> indexes(its);
            case RULE -> rules(its);
            case OUT -> List.of(out(false), out(true));
            case IN -> List.of(line(Sheet.link(t("a file of this computer"), desk::bring)));
            case NAME -> List.of(created(its.name(), "box.name", "[^$\\x00]+", t("rename"), desk::rename));
            case EMPTY -> List.of(line(chip(t("delete {0}", MongoWords.documents(its.count())), FineSigns.FAULT, 0, desk::empty)));
            case DROP -> List.of(line(chip(t("delete it"), FineSigns.FAULT, 0, desk::drop)));
        };
    }

    private List<Node> size(Box its) {
        List<Node> all = new ArrayList<>();
        all.add(line(title(t("documents")), quiet(Figures.bytes(its.stored()) + (its.bytes() > its.stored() ? "  \u00b7  " + t("{0} once read",
                Figures.bytes(its.bytes())) : ""))));
        all.add(line(title(t("indexes")), quiet(Figures.bytes(its.indexed()))));
        if (its.average() > 0) {
            all.add(line(title(t("each one")), quiet(Figures.bytes(its.average()))));
        }
        if (its.most() > 0) {
            all.add(line(title(t("at most")), quiet(Figures.bytes(its.most()) + "  \u00b7  " + t("then the oldest go"))));
        }
        return all;
    }

    // Its fields

    private List<Node> fields() {
        List<Node> all = new ArrayList<>();
        for (Field one : desk.shape().every()) {
            all.add(row(one));
            if (one.path().equals(field)) {
                all.add(more(one));
            }
        }
        return all.stream().limit(400).toList();
    }

    private Node row(Field its) {
        int deep = (int) its.path().chars().filter(one -> one == '.').count();
        Label name = new Label(its.name());
        name.getStyleClass().add("bench-line");
        name.setMnemonicParsing(false);
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        Label kind = quiet(its.kinds().size() > 1 ? String.join(" ", its.kinds().keySet().stream().limit(2).toList()) : its.kind());
        Worn.style(kind, "-fx-text-fill: " + KuboCard.hex(MongoWords.ink(its.kind())) + ";");
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        if (deep > 0) {
            Region inside = new Region();
            inside.setMinWidth(deep * 13.0);
            row.getChildren().add(inside);
        }
        row.getChildren().add(name);
        if (its.share() < 0.995) {
            row.getChildren().add(quiet(Math.max(1, Math.round(its.share() * 100)) + " %"));
        }
        row.getChildren().add(kind);
        mark(row, its.path().equals(field));
        if (!its.name().equals("*")) {
            Sheet.pick(row, () -> {
                field = field.equals(its.path()) ? "" : its.path();
                again();
            });
        }
        return row;
    }

    /** The values it has most, each a question, and what else can be asked of it. */
    private Node more(Field its) {
        VBox all = new VBox(8);
        FlowPane chips = new FlowPane(6, 6);
        if (its.inside().isEmpty() && !PapersPane.secret(its.path())) {
            for (Object one : its.some()) {
                String said = MongoWords.said(one).replaceAll("\\s+", " ");
                chips.getChildren().add(chip(said.length() > 34 ? said.substring(0, 33) + "\u2026" : said, MongoWords.ink(one), 0, () ->
                        desk.ask(its.path(),
                        one)));
            }
        }
        if (!chips.getChildren().isEmpty()) {
            all.getChildren().add(chips);
        }
        HBox acts = line(word(t("sort by it"), () -> desk.sort(its.path(), its.kind().equals("date"))));
        if (desk.box().indexes().stream().noneMatch(one -> one.keys().keySet().iterator().next().equals(its.path()))
                && desk.box().kind() != Box.Kind.VIEW) {
            acts.getChildren().add(word(t("index it"), () -> desk.index(PapersPane.keys(List.of(its.path())), Map.of())));
        }
        if (its.share() < 0.995) {
            acts.getChildren().add(word(t("those without it"), () -> desk.ask(its.path(), Bson.doc("$exists", false))));
        }
        if (its.kinds().size() > 1) {
            String odd = BoxFlaw.odd(its);
            acts.getChildren().add(word(t("only {0}", odd), () -> desk.ask(its.path(), Bson.doc("$type", odd.equals("uuid") ? "binData" : odd))));
        }
        FlowPane flow = new FlowPane(14, 6);
        flow.getChildren().setAll(List.copyOf(acts.getChildren()));
        all.getChildren().add(flow);
        all.setPadding(new javafx.geometry.Insets(2, 0, 8, 13));
        return all;
    }

    private List<Node> ties(Box its) {
        List<Node> all = new ArrayList<>();
        desk.room().from(its.name()).forEach(one -> all.add(line(quiet(one.path() + "  \u2192  " + one.to()))));
        desk.room().into(its.name()).forEach(one -> all.add(line(quiet(one.box() + "." + one.path() + "  \u2192  _id"))));
        return all;
    }

    // What helps to find things

    private List<Node> indexes(Box its) {
        List<Node> all = new ArrayList<>();
        for (Index one : its.indexes()) {
            Label keys = new Label(one.said());
            keys.getStyleClass().add("bench-line");
            keys.setMnemonicParsing(false);
            keys.setMinWidth(0);
            keys.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(keys, Priority.ALWAYS);
            String said = one.own() ? "" : one.hidden() ? t("put aside") : one.used() == 0 ? t("never helped") : one.used() < 0 ? ""
                    : t("{0} times", DataWords.brief(one.used()));
            Label used = quiet(said);
            if (one.hidden() || one.used() == 0 && !one.own()) {
                used.getStyleClass().add(WARN);
            }
            HBox row = line(keys, used, quiet(one.bytes() < 0 ? "" : Figures.bytes(one.bytes())));
            mark(row, false);
            all.add(row);
            List<String> more = new ArrayList<>();
            if (one.unique()) {
                more.add(Words.context("sql", "unique"));
            }
            if (one.expires() >= 0) {
                more.add(one.expires() == 0 ? t("each goes at its moment") : t("gone after {0}", DataWords.lasts(one.expires())));
            }
            if (one.sparse()) {
                more.add(t("only those that have it"));
            }
            if (!one.only().isEmpty()) {
                more.add(MongoText.line(one.only()));
            }
            if (!one.own()) {
                Label about = quiet(String.join("  \u00b7  ", more));
                about.setMinWidth(0);
                HBox acts = line(about, gap(), word(one.hidden() ? t("use it again") : t("try without it"), () -> desk.hide(one, !one.hidden())),
                        word(t("delete"),
                        () -> desk.dropIndex(one)));
                acts.setPadding(new javafx.geometry.Insets(0, 0, 4, 10));
                all.add(acts);
            }
        }
        // One more: its fields in the order they are clicked, a second click turns it, a third takes it away.
        FlowPane chips = new FlowPane(6, 6);
        desk.shape().every().stream().filter(one -> !one.path().equals("_id") && !one.path().contains("*") && (one.inside().isEmpty())).limit(40)
                .forEach(one -> {
            Integer way = index.get(one.path());
            chips.getChildren().add(chip(one.path() + (way == null ? "" : way > 0 ? " \u2191" : " \u2193"),
                    way == null ? MapSigns.MUTED : MapSigns.GREEN, 0, () -> {
                if (way == null) {
                    index.put(one.path(), 1);
                } else if (way > 0) {
                    index.put(one.path(), -1);
                } else {
                    index.remove(one.path());
                }
                again();
            }));
        });
        all.add(quiet(t("one more on")));
        all.add(chips);
        if (!index.isEmpty()) {
            HBox acts = line(chip(Words.context("sql", "unique"), unique ? MapSigns.GREEN : MapSigns.MUTED, 0, () -> {
                unique = !unique;
                again();
            }));
            Field first = desk.shape().at(index.keySet().iterator().next());
            boolean moment = index.size() == 1 && first != null && first.kinds().containsKey("date");
            if (moment) {
                acts.getChildren().addAll(quiet(t("gone after")), field("index.days", days, "30", 46, now -> days = now), quiet(t("days")));
            }
            acts.getChildren().addAll(gap(), chip(t("create"), MapSigns.GREEN, 0, () -> {
                Map<String, Object> more = new LinkedHashMap<>();
                if (unique) {
                    more.put("unique", true);
                }
                int its0 = number(days, 100_000);
                if (moment && its0 > 0) {
                    more.put("expireAfterSeconds", its0 * 86_400);
                }
                desk.index(new LinkedHashMap<>(index), more);
            }));
            all.add(acts);
        }
        return all;
    }

    // What a document has to be

    private List<Node> rules(Box its) {
        String now = rule.isEmpty() ? its.rule().isEmpty() ? "" : MongoText.write(its.rule()) : rule;
        List<Node> all = new ArrayList<>();
        TextArea area = area("box.rule", now, Math.max(4, (int) now.lines().count()), text -> rule = text);
        area.setPromptText("{ $jsonSchema: { \u2026 } }");
        all.add(area);
        HBox acts = line(word(t("from what is there"), () -> {
            rule = MongoText.write(MongoRule.of(desk.shape()));
            again();
        }), gap());
        acts.getChildren().add(chip(strict ? t("refuses") : t("only notes"), strict ? MapSigns.AMBER : MapSigns.MUTED, 0, () -> {
            strict = !strict;
            again();
        }));
        Button set = chip(t("apply"), MapSigns.GREEN, 0, () -> {
            try {
                Map<String, Object> asked = area.getText().isBlank() ? Map.of() : MongoText.document(area.getText());
                desk.rule(asked, strict);
            } catch (MongoText.Wrong wrong) {
                area.getStyleClass().add("bench-wrong");
            }
        });
        acts.getChildren().add(set);
        all.add(acts);
        return all;
    }

    private Node out(boolean shown) {
        HBox row = line(title(shown ? t("what is shown") : t("all of them")));
        for (MongoPaper.Kind kind : List.of(MongoPaper.Kind.JSON, MongoPaper.Kind.CSV, MongoPaper.Kind.BSON)) {
            row.getChildren().add(chip(kind.end(), MapSigns.CYAN, 0, () -> desk.write(kind, shown)));
        }
        return row;
    }
}
