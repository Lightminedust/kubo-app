package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.Db;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.drawn.PartRows;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** One row as a form: each column on its line, and what changes it once it is clicked. A new row is filled the same way. */
final class RowSide extends PartRows<String> {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final Desk desk;
    /** What was typed for a new row; what is not there takes what it takes by itself. */
    private final Map<String, String> draft = new LinkedHashMap<>();
    private boolean fresh;

    RowSide(Desk desk) {
        this.desk = desk;
    }

    /** The row that is picked now. */
    void show() {
        fresh = false;
        List<String> names = desk.table().columns().stream().map(Column::name).toList();
        show(names, desk.column().isEmpty() ? null : desk.column());
        refresh();
    }

    /** @param from what a new one begins with */
    void fresh(Map<String, String> from) {
        fresh = true;
        draft.clear();
        draft.putAll(from);
        List<Column> columns = desk.table().columns();
        show(columns.stream().map(Column::name).toList(), columns.stream().filter(RowSide::asked).filter(one -> !draft.containsKey(one.name()))
                .findFirst()
                .or(() -> columns.stream().filter(one -> one.made() == Made.NO).findFirst()).map(Column::name).orElse(null));
        refresh();
    }

    /** Nothing is filled any more. */
    void leave() {
        fresh = false;
        draft.clear();
    }

    boolean isFresh() {
        return fresh;
    }

    Map<String, String> draft() {
        return draft;
    }

    /** Whether somebody has to say something for it. */
    private static boolean asked(Column its) {
        return its.required() && its.byDefault().isEmpty() && its.made() == Made.NO;
    }

    private Column column(String name) {
        return desk.table().column(name);
    }

    private String now(String name) {
        if (fresh) {
            return draft.get(name);
        }
        int at = desk.table().columns().indexOf(column(name));
        return desk.row() == null || at < 0 || at >= desk.row().size() ? null : desk.row().get(at);
    }

    @Override
    protected Told told(String name) {
        Column its = column(name);
        if (its == null) {
            return new Told(name, "", "", false);
        }
        String now = now(name);
        if (fresh && !draft.containsKey(name)) {
            boolean missing = asked(its);
            return new Told(name, missing ? t("to fill in") : its.made() == Made.COUNTED ? t("by itself") : its.byDefault().isEmpty() ? "null"
                    : its.byDefault(), missing ? WARN : "", its.made() != Made.COMPUTED);
        }
        String shown = now == null ? "null" : Db.secret(name) && !now.isEmpty() ? "\u2022\u2022\u2022\u2022\u2022\u2022" : now.isEmpty()
                ? "\u00b7\u00b7"
                : now.length() > 300 ? now.substring(0, 300) : now;
        return new Told(name, shown.replaceAll("\\s*\\R\\s*", " "), "", true);
    }

    @Override
    protected void rest() {
        // A value is saved by its own word.
    }

    private void take(String name, String value) {
        if (fresh) {
            draft.put(name, value);
            refresh();
        } else {
            Map<String, String> its = new LinkedHashMap<>();
            its.put(name, value);
            desk.save(its);
        }
    }

    @Override
    protected List<Node> inside(String name) {
        Column its = column(name);
        String now = now(name);
        List<Node> all = new ArrayList<>();
        HBox head = line(quiet(its.said() + (its.comment().isEmpty() ? "" : "  \u00b7  " + its.comment())));
        all.add(head);
        Link link = desk.table().link(name);
        if (link != null && link.from().size() == 1) {
            head.getChildren().addAll(gap(), now == null || now.isEmpty() ? quiet("\u2192 " + link.table()) : word("\u2192 " + link.table(),
                    () -> desk.follow(link, now)));
        }
        if (its.made() == Made.COMPUTED || its.bytes()) {
            if (now != null && !now.isEmpty()) {
                all.add(line(Sheet.link(t("copy"), () -> desk.clip(now))));
            }
            return all;
        }
        List<String> choices = its.truth() ? List.of("true", "false") : its.choices();
        if (!choices.isEmpty()) {
            FlowPane chips = new FlowPane(8, 8);
            for (String one : choices) {
                boolean on = now != null && (its.truth() ? now.matches("(?i)t|true|1") == one.equals("true") : now.equals(one));
                chips.getChildren().add(chip(its.truth() ? one.equals("true") ? t("yes") : t("no") : one, on ? MapSigns.GREEN : MapSigns.DIM, 0,
                        () -> take(name, its.truth() ? one.equals("true") ? "1" : "0" : one)));
            }
            if (!its.required()) {
                chips.getChildren().add(chip("null", now == null ? MapSigns.GREEN : MapSigns.MUTED, 0, () -> take(name, null)));
            }
            all.add(chips);
            return all;
        }
        boolean hidden = Db.secret(name);
        String shown = now == null ? "" : its.json() ? wide(now) : now;
        boolean tall = !hidden && (its.json() || shown.contains("\n") || shown.length() > 44);
        Node field = tall ? area("row." + name, shown, (int) Math.min(14, shown.lines().count() + shown.length() / 60 + 1), typed(name))
                : value("row." + name, name, shown, hidden, now == null ? "null" : "", typed(name));
        if (field instanceof javafx.scene.control.TextArea area) {
            area.setWrapText(true);
            all.add(area);
        } else {
            all.add(line(field));
        }
        HBox acts = line();
        if (its.moment()) {
            acts.getChildren().add(Sheet.link(t("now"), () -> put(field, LocalDateTime.now().format(DateTimeFormatter.ofPattern(
                    its.type().startsWith("date") && !its.type().startsWith("datetime") ? "yyyy-MM-dd" : its.type().startsWith("time ")
                            || its.type().equals("time") ? "HH:mm:ss" : "yyyy-MM-dd HH:mm:ss")))));
        }
        if (!its.required() && (now != null || fresh)) {
            acts.getChildren().add(Sheet.link("null", () -> take(name, null)));
        }
        if (!fresh) {
            if (now != null && !now.isEmpty()) {
                acts.getChildren().add(Sheet.link(t("copy"), () -> desk.clip(now)));
            }
            acts.getChildren().addAll(gap(), chip(t("save"), MapSigns.GREEN, 0, () -> {
                String typed = text(field);
                boolean wrong = its.json() && !typed.isBlank() && !json(typed) || its.figure() && !typed.isBlank() && !typed.strip().replace(',', '.')
                        .matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?|NaN|-?Infinity");
                mark(field, wrong);
                if (!wrong) {
                    take(name, typed.isEmpty() && !its.words() ? null : its.figure() ? typed.strip().replace(',', '.') : typed);
                }
            }));
        }
        if (!acts.getChildren().isEmpty()) {
            all.add(acts);
        }
        return all;
    }

    /** A new row is kept as it is typed; one that is there is not. */
    private java.util.function.Consumer<String> typed(String name) {
        return text -> {
            if (fresh) {
                if (text.isEmpty()) {
                    draft.remove(name);
                } else {
                    draft.put(name, text);
                }
                refresh();
            }
        };
    }

    private static void mark(Node field, boolean wrong) {
        field.getStyleClass().remove("bench-wrong");
        if (wrong) {
            field.getStyleClass().add("bench-wrong");
        }
    }

    private static String text(Node field) {
        return field instanceof TextInputControl its ? its.getText() : field instanceof HBox line ? line.getChildren().stream()
                .filter(TextInputControl.class::isInstance).map(one -> ((TextInputControl) one).getText()).findFirst().orElse("") : "";
    }

    private static void put(Node field, String words) {
        if (field instanceof TextInputControl its) {
            its.setText(words);
        }
    }

    private static boolean json(String text) {
        try {
            return JSON.readTree(text) != null;
        } catch (IOException not) {
            return false;
        }
    }

    /** JSON on as many lines as it has pieces. */
    static String wide(String text) {
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(JSON.readTree(text));
        } catch (IOException not) {
            return text;
        }
    }

    @Override
    protected Node last() {
        if (fresh) {
            Button add = chip(t("add the row"), MapSigns.GREEN, 0, () -> desk.add(draft));
            add.setDisable(desk.table().columns().stream().anyMatch(one -> asked(one) && draft.get(one.name()) == null));
            return line(gap(), add);
        }
        List<Map.Entry<Table, Link>> into = desk.table().key().size() == 1 ? desk.room().scheme().into(desk.table()) : List.of();
        VBox all = new VBox(9);
        if (!into.isEmpty()) {
            FlowPane chips = new FlowPane(8, 8);
            into.stream().filter(one -> one.getValue().from().size() == 1).limit(12).forEach(one -> chips.getChildren().add(chip(
                    one.getKey().called() + "." + one.getValue().from().get(0), MapSigns.CYAN, 0, () -> desk.those(one.getKey(), one.getValue()))));
            all.getChildren().addAll(quiet(t("what leads to it")), chips);
        }
        if (desk.table().kind() == com.kubo.databases.sql.Scheme.Kind.TABLE) {
            all.getChildren().add(line(Sheet.link(Words.context("data", "copy it"), desk::copy), gap(), chip(t("delete the row"), FineSigns.FAULT, 0,
                    desk::remove)));
        }
        return all;
    }
}
