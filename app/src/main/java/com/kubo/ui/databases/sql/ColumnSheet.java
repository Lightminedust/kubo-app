package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlBook;
import com.kubo.databases.sql.SqlShape;
import com.kubo.databases.sql.SqlShape.Wish;
import com.kubo.i18n.Words;
import com.kubo.ui.Sheet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/** One column of a table, a new one or one that is there, with the statements that make it so. */
final class ColumnSheet extends Sheet {

    private final Engine engine;
    private final Scheme scheme;
    private final Table table;
    private final Wish was;
    private final Field name;
    private final Field type;
    private final Field byDefault;
    private final Check required;
    private final Check unique;
    private final Pick to;
    private final Label sql = Sheet.quiet("");

    /** @param was null for a new one */
    ColumnSheet(Engine engine, Scheme scheme, Table table, Wish was, Runnable close, Consumer<List<String>> act, Runnable delete) {
        super(was == null ? t("a column in {0}", table.name()) : table.name() + "." + was.name(), close);
        this.engine = engine;
        this.scheme = scheme;
        this.table = table;
        this.was = was;
        name = Field.text(null, "city", was == null ? "" : was.name());
        section(t("name"), name);
        type = Field.text(null, "text", was == null ? "text" : was.type());
        Pick types = new Pick(SqlBook.types(engine), "", t("choose"), its -> type.input().setText(its));
        HBox both = new HBox(10, type, types);
        both.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(type, Priority.ALWAYS);
        types.setMinWidth(USE_PREF_SIZE);
        section(t("holds"), both);
        required = new Check(t("never empty"), "not null", was != null && was.required(), on -> draw());
        unique = new Check(t("never twice the same"), "unique", false, on -> draw());
        if (was == null || !was.key()) {
            add(required);
            add(unique);
        }
        byDefault = Field.text(null, was != null && was.counted() ? t("by itself") : "'Paris', 0, now()", was == null ? "" : was.byDefault());
        byDefault.input().setDisable(was != null && was.counted());
        section(t("when nothing is given"), byDefault);
        List<String> all = new ArrayList<>(List.of(""));
        scheme.tables().stream().filter(one -> one.kind() == Kind.TABLE && one.key().size() == 1).map(Table::called).sorted().forEach(all::add);
        to = new Pick(all, was == null || was.to() == null ? "" : was.to().called(), t("no other table"), its -> {
            Table other = scheme.table(its);
            if (other != null && was == null) {
                type.input().setText(other.column(other.key().get(0)).type());
            }
            draw();
        });
        section(t("leads to"), to);
        sql.setWrapText(true);
        sql.setMinHeight(USE_PREF_SIZE);
        section("sql", sql);
        if (was != null && !was.key()) {
            secondary(t("delete the column"), delete);
        }
        primary(was == null ? t("add it") : t("save"), () -> {
            List<String> made = made();
            if (name.text().isBlank() || type.text().isBlank()) {
                (name.text().isBlank() ? name : type).say(t("to fill in"), false);
                return;
            }
            if (made.isEmpty()) {
                close.run();
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            act.accept(made);
        });
        List.of(name, type, byDefault).forEach(field -> field.input().textProperty().addListener((observable, before, now) -> {
            field.say("", true);
            draw();
        }));
        draw();
        Platform.runLater(() -> {
            name.input().requestFocus();
            name.input().end();
        });
    }

    private Wish wish() {
        Table other = to.chosen().isEmpty() ? null : scheme.table(to.chosen());
        return new Wish(name.text().strip(), type.text().strip(), was != null && was.key(), required.on(), unique.on(), was != null && was.counted(),
                byDefault.text().strip(), other, other == null ? "" : other.key().get(0));
    }

    private List<String> made() {
        return was == null ? SqlShape.add(engine, table, wish()) : SqlShape.change(engine, table, was, wish());
    }

    private void draw() {
        List<String> made = name.text().isBlank() ? List.of() : made();
        sql.setText(made.isEmpty() ? Words.context("sql", "nothing to change") : String.join(";\n", made) + ";");
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
