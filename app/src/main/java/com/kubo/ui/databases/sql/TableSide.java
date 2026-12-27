package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlFlaw;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlShape;
import com.kubo.databases.sql.SqlShape.Wish;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** What there is to know and to change of one table. */
final class TableSide extends PartRows<TableSide.Part> {

    enum Part { FAULTS, SIZE, COLUMNS, LINKS, INDEXES, OUT, IN, WRITTEN, NAME, EMPTY, DROP }

    private final Desk desk;
    /** The columns an index is made on, as they are clicked. */
    private final Set<String> index = new LinkedHashSet<>();
    private boolean unique;

    TableSide(Desk desk) {
        this.desk = desk;
    }

    void show(boolean other) {
        if (other) {
            index.clear();
            unique = false;
            show(List.of(Part.values()), desk.room().flaws(desk.table()).isEmpty() ? Part.COLUMNS : Part.FAULTS);
        }
        refresh();
    }

    void open(Part part) {
        show(List.of(Part.values()), part);
        refresh();
    }

    @Override
    protected Told told(Part part) {
        Table its = desk.table();
        boolean table = SqlShape.shaped(its);
        List<SqlFlaw> flaws = desk.room().flaws(its);
        Db.Table weight = desk.weight();
        return switch (part) {
            case FAULTS -> new Told(t("to fix"), flaws.isEmpty() ? "" : SqlWords.said(flaws.get(0)),
                    flaws.stream().anyMatch(SqlFlaw::grave) ? BAD : WARN,
                    !flaws.isEmpty());
            case SIZE -> new Told(t("takes"), its.bytes() <= 0 ? "" : Figures.bytes(its.bytes()) + (weight == null || weight.index() <= 0 ? ""
                    : "  \u00b7  " + t("{0} of indexes", Figures.bytes(weight.index()))), "", its.bytes() > 0);
            case COLUMNS -> new Told(t("columns"), String.valueOf(its.columns().size()), "", true);
            case LINKS -> new Told(Words.context("sql", "links"), links(its), "", table && !(its.links().isEmpty() && into(its).isEmpty()));
            case INDEXES -> new Told(t("indexes"), weight == null ? "" : String.valueOf(weight.indexes().size()), "", table);
            case OUT -> new Told(t("export"), "csv, json, sql", "", true);
            case IN -> new Told(t("import"), "csv, json", "", table);
            case WRITTEN -> new Told("sql", "create " + (table ? "table" : "view"), "", table);
            case NAME -> new Told(t("name"), its.called(), "", its.kind() != Kind.FOREIGN);
            case EMPTY -> new Told(t("empty it"), "", "", table);
            case DROP -> new Told(t("delete"), "", "", true);
        };
    }

    private List<Map.Entry<Table, Link>> into(Table its) {
        return desk.room().scheme().into(its);
    }

    private String links(Table its) {
        List<String> all = new ArrayList<>();
        its.links().stream().map(Link::table).distinct().forEach(one -> all.add("\u2192 " + one));
        into(its).stream().map(one -> one.getKey().name()).distinct().forEach(one -> all.add("\u2190 " + one));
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
        Table its = desk.table();
        return switch (part) {
            case FAULTS -> desk.room().flaws(its).stream().map(one -> {
                Label detail = quiet(SqlWords.detail(one));
                detail.setWrapText(true);
                detail.setMinWidth(0);
                return (Node) new VBox(2, fault(SqlWords.said(one), one.grave(), SqlWords.cure(one), () -> cure(one)), detail);
            }).toList();
            case SIZE -> size();
            case COLUMNS -> columns(its);
            case LINKS -> ties(its);
            case INDEXES -> indexes(its);
            case OUT -> List.of(out(false), out(true));
            case IN -> List.of(line(Sheet.link(t("a file of this computer"), desk::bring)));
            case WRITTEN -> written(its);
            case NAME -> List.of(created(its.name(), "table.name", "(?s).+", t("rename"), desk::rename));
            case EMPTY -> List.of(line(chip(t("delete {0}", SchemeMap.rows(its)), FineSigns.FAULT, 0, desk::empty)));
            case DROP -> List.of(line(chip(t("delete it"), FineSigns.FAULT, 0, desk::drop)));
        };
    }

    private void cure(SqlFlaw flaw) {
        switch (flaw.what()) {
            case DIRTY -> desk.clean();
            case BARE -> desk.index(flaw.columns(), false);
            case IDLE -> desk.dropIndex(flaw.index());
            default -> open(Part.INDEXES);
        }
    }

    private List<Node> size() {
        Db.Table weight = desk.weight();
        List<Node> all = new ArrayList<>();
        if (weight == null) {
            return all;
        }
        all.add(line(title(t("rows")), quiet(Figures.bytes(weight.data()))));
        all.add(line(title(t("indexes")), quiet(Figures.bytes(weight.index()))));
        if (weight.spare() > 0) {
            all.add(line(title(t("for nothing")), quiet(Figures.bytes(weight.spare())), gap(), Sheet.link(t("give it back"), desk::clean)));
        }
        if (weight.fullReads() >= 0) {
            all.add(line(title(t("read whole")), quiet(t("{0} times", DataWords.brief(weight.fullReads())))));
            all.add(line(title(t("by an index")), quiet(t("{0} times", DataWords.brief(Math.max(0, weight.lookups()))))));
        }
        return all;
    }

    private List<Node> columns(Table its) {
        List<Node> all = new ArrayList<>();
        for (Column one : its.columns()) {
            Label name = new Label(one.name());
            name.getStyleClass().add("bench-line");
            name.setMnemonicParsing(false);
            name.setMinWidth(0);
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox row = new HBox(8);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            if (its.key().contains(one.name())) {
                row.getChildren().add(tone(t("key"), WARN));
            }
            row.getChildren().add(name);
            Link link = its.link(one.name());
            if (link != null) {
                row.getChildren().add(tone("\u2192 " + link.table(), WARN));
            }
            row.getChildren().addAll(quiet(one.said() + (one.required() || its.key().contains(one.name()) ? "" : "?")));
            mark(row, false);
            if (SqlShape.shaped(its) && one.made() != Made.COMPUTED) {
                Sheet.pick(row, () -> desk.column(Wish.of(its, one, desk.room().scheme())));
            }
            all.add(row);
        }
        if (SqlShape.shaped(its)) {
            all.add(more(t("a column"), () -> desk.column(null)));
        }
        return all;
    }

    private static Label tone(String words, String tone) {
        Label label = quiet(words);
        label.getStyleClass().add(tone);
        return label;
    }

    private List<Node> ties(Table its) {
        List<Node> all = new ArrayList<>();
        for (Link one : its.links()) {
            all.add(line(quiet(String.join(", ", one.from()) + "  \u2192  " + one.table() + "." + String.join(", ", one.to())), gap(), cross(() ->
                    desk.shape(t("link taken away"), List.of(SqlShape.unlink(desk.engine(), its, one))))));
            if (!one.onDelete().isEmpty()) {
                all.add(quiet("      on delete " + one.onDelete()));
            }
        }
        into(its).forEach(one -> all.add(quiet(one.getKey().called() + "." + String.join(", ", one.getValue().from()) + "  \u2192  "
                + String.join(", ", one.getValue().to()))));
        return all;
    }

    private List<Node> indexes(Table its) {
        List<Node> all = new ArrayList<>();
        Db.Table weight = desk.weight();
        if (weight != null) {
            for (Db.Index one : weight.indexes()) {
                Label columns = new Label(one.columns());
                columns.getStyleClass().add("bench-line");
                columns.setMnemonicParsing(false);
                columns.setMinWidth(0);
                columns.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(columns, Priority.ALWAYS);
                String said = one.primary() ? t("key") : one.uses() == 0 ? t("never read") : one.uses() < 0 ? ""
                        : t("{0} times", DataWords.brief(one.uses()));
                HBox row = line(columns, one.unique() && !one.primary() ? quiet(Words.context("sql", "unique")) : quiet(""),
                        one.idle() ? tone(said, WARN) : quiet(said), quiet(one.bytes() < 0 ? "" : Figures.bytes(one.bytes())));
                if (!one.primary()) {
                    row.getChildren().add(cross(() -> desk.dropIndex(one)));
                }
                mark(row, false);
                all.add(row);
            }
        }
        // One more: its columns in the order they are clicked.
        FlowPane chips = new FlowPane(6, 6);
        for (Column one : its.columns()) {
            boolean on = index.contains(one.name());
            chips.getChildren().add(chip(one.name(), on ? MapSigns.GREEN : MapSigns.MUTED, 0, () -> {
                if (!index.remove(one.name())) {
                    index.add(one.name());
                }
                again();
            }));
        }
        all.add(quiet(t("one more on")));
        all.add(chips);
        if (!index.isEmpty()) {
            Button only = chip(Words.context("sql", "unique"), unique ? MapSigns.GREEN : MapSigns.MUTED, 0, () -> {
                unique = !unique;
                again();
            });
            HBox acts = line(only, gap());
            if (its.key().isEmpty()) {
                acts.getChildren().add(chip(t("make it the key"), MapSigns.AMBER, 0, () ->
                        desk.shape(t("key set"), List.of(SqlShape.key(desk.engine(), its,
                        List.copyOf(index))))));
            }
            acts.getChildren().add(chip(t("create"), MapSigns.GREEN, 0, () -> desk.index(List.copyOf(index), unique)));
            all.add(acts);
        }
        return all;
    }

    private Node out(boolean shown) {
        HBox row = line(title(shown ? t("what is shown") : t("every row")));
        for (SqlPaper.Kind kind : SqlPaper.Kind.values()) {
            row.getChildren().add(chip(kind.name().toLowerCase(java.util.Locale.ROOT), MapSigns.CYAN, 0, () -> desk.write(kind, shown)));
        }
        return row;
    }

    private List<Node> written(Table its) {
        String text = SqlShape.written(desk.engine(), its, desk.weight() == null ? List.of() : desk.weight().indexes());
        javafx.scene.control.TextArea area = area("table.sql", text.strip(), (int) Math.min(14, text.lines().count()), null);
        area.setEditable(false);
        return List.of(area, line(Sheet.link(t("copy"), () -> desk.clip(text)), gap(), Sheet.link(t("in the editor"), desk::written)));
    }
}
