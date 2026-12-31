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
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** A new table: its columns on their lines, what each holds and where it leads, and the SQL that makes it as it is filled. */
final class TableSheet extends Sheet {

    interface Hands {
        void make(String name, List<Wish> columns, List<String> statements);

        void editor(List<String> statements);
    }

    /** One column as it is filled. */
    private final class Line {
        private final TextField name = new TextField();
        private final TextField type = new TextField();
        private final Button key;
        private final Button required;
        private final Button counted;
        private final Pick to;
        private boolean isKey;
        private boolean isRequired;
        private boolean isCounted;
        private final HBox row;
        /** Which column of the file it is. */
        private final int from;

        Line(Wish its, int from) {
            this.from = from;
            isKey = its.key();
            isRequired = its.required();
            isCounted = its.counted();
            field(name, t("name"), its.name(), 128);
            field(type, "text", its.type(), 116);
            Pick types = new Pick(SqlBook.types(engine), "", "", type::setText);
            types.setMinWidth(24);
            key = toggle(t("key"), () -> isKey = !isKey);
            counted = toggle(t("by itself"), () -> isCounted = !isCounted);
            required = toggle(t("required"), () -> isRequired = !isRequired);
            List<String> all = new ArrayList<>(List.of(""));
            scheme.tables().stream().filter(one -> one.kind() == Kind.TABLE && one.key().size() == 1).map(Table::called).sorted().forEach(all::add);
            to = new Pick(all, its.to() == null ? "" : its.to().called(), Words.context("sql", "no link"), chosen -> {
                Table other = scheme.table(chosen);
                if (other != null) {
                    type.setText(other.column(other.key().get(0)).type());
                    if (name.getText().isBlank()) {
                        name.setText(other.name().replaceAll("ies$", "y").replaceAll("s$", "") + "_id");
                    }
                }
                draw();
            });
            to.setMaxWidth(150);
            HBox.setHgrow(to, Priority.ALWAYS);
            Button gone = new Button("\u00d7");
            gone.getStyleClass().setAll("button", "bench-cross");
            gone.setMinWidth(USE_PREF_SIZE);
            gone.setOnAction(event -> {
                lines.remove(this);
                draw();
            });
            row = new HBox(8, name, type, types, key, counted, required, to, gone);
            row.setAlignment(Pos.CENTER_LEFT);
        }

        private void field(TextField field, String prompt, String text, double wide) {
            field.setText(text);
            field.setPromptText(prompt);
            field.getStyleClass().add("kfield");
            field.setPrefWidth(wide);
            field.setMinWidth(70);
            field.textProperty().addListener((observable, before, now) -> draw());
        }

        private Button toggle(String words, Runnable flip) {
            Button button = new Button(words);
            button.getStyleClass().setAll("button", "bench-chip");
            button.setMnemonicParsing(false);
            button.setMinWidth(USE_PREF_SIZE);
            button.setFocusTraversable(false);
            button.setOnAction(event -> {
                flip.run();
                draw();
            });
            return button;
        }

        private void paint() {
            boolean figure = type.getText().toLowerCase(java.util.Locale.ROOT).matches("\\s*(big|small)?int(eger)?\\s*");
            isCounted = isCounted && figure;
            on(key, isKey, MapSigns.AMBER);
            on(counted, isCounted, MapSigns.CYAN);
            on(required, isRequired || isKey, MapSigns.GREEN);
            counted.setVisible(figure);
        }

        private void on(Button button, boolean on, javafx.scene.paint.Color colour) {
            String ink = KuboCard.hex(on ? colour : MapSigns.MUTED);
            Worn.style(button, "-fx-text-fill: " + ink + "; -fx-border-color: " + (on ? ink : "#2b2b38") + "; -fx-background-color: "
                    + KuboCard.rgba(on ? colour : MapSigns.MUTED, on ? 0.12 : 0.03) + ";");
        }

        Wish wish() {
            Table other = to.chosen().isEmpty() ? null : scheme.table(to.chosen());
            return new Wish(name.getText().strip(), type.getText().isBlank() ? "text" : type.getText().strip(), isKey, isRequired || isKey, false,
                    isCounted, "", other, other == null ? "" : other.key().get(0));
        }
    }

    private final Engine engine;
    private final Scheme scheme;
    private final Field name;
    private final List<Line> lines = new ArrayList<>();
    private final VBox rows = new VBox(8);
    private final int many;
    private final Label sql = Sheet.quiet("");

    /**
     * @param wishes the columns it begins with
     * @param from   the file its rows come from, empty for a table without a row
     */
    TableSheet(Engine engine, Scheme scheme, String called, List<Wish> wishes, String from, Runnable close, Hands hands) {
        super(from.isEmpty() ? t("new table") : t("a table made of {0}", from), close);
        this.engine = engine;
        this.scheme = scheme;
        setPrefWidth(870);
        name = Field.text(null, "customers", called);
        section(t("name"), name);
        for (int i = 0; i < wishes.size(); i++) {
            lines.add(new Line(wishes.get(i), i));
        }
        many = wishes.size();
        Button more = new Button("+  " + t("a column"));
        more.getStyleClass().setAll("button", "bench-more");
        more.setMnemonicParsing(false);
        more.setOnAction(event -> {
            Line line = new Line(Wish.of("", "text"), -1);
            lines.add(line);
            draw();
            line.name.requestFocus();
        });
        boolean file = !from.isEmpty();
        section(t("columns"), file ? rows : new VBox(10, rows, more));
        sql.setWrapText(true);
        sql.setMinHeight(USE_PREF_SIZE);
        section("sql", sql);
        if (!file) {
            secondary(t("in the editor"), () -> hands.editor(made()));
        }
        primary(file ? t("create and import") : t("create"), () -> {
            String wrong = wrong();
            if (!wrong.isEmpty()) {
                say(Tone.PROBLEM, wrong);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.make(name.text().strip(), wishes(), made());
        });
        name.input().textProperty().addListener((observable, before, now) -> draw());
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    /** What a table usually begins with. */
    static List<Wish> usual() {
        return List.of(new Wish("id", "bigint", true, true, false, true, "", null, ""),
                new Wish("name", "text", false, true, false, false, "", null, ""));
    }

    private List<Wish> wishes() {
        return lines.stream().map(Line::wish).toList();
    }

    /** The column each one of the file goes to, null for one that was taken away. */
    List<String> kept() {
        List<String> all = new ArrayList<>(java.util.Collections.nCopies(many, null));
        lines.stream().filter(one -> one.from >= 0).forEach(one -> all.set(one.from, one.name.getText().strip()));
        return all;
    }

    private String wrong() {
        String called = name.text().strip();
        if (called.isEmpty()) {
            return t("it needs a name");
        }
        if (scheme.table(called) != null) {
            return t("{0} is there already", called);
        }
        Set<String> seen = new HashSet<>();
        for (Wish one : wishes()) {
            if (one.name().isEmpty()) {
                return t("a column needs a name");
            }
            if (!seen.add(one.name().toLowerCase(java.util.Locale.ROOT))) {
                return t("{0} is there twice", one.name());
            }
        }
        return lines.isEmpty() ? t("no column") : "";
    }

    private List<String> made() {
        return SqlShape.create(engine, "", name.text().isBlank() ? "customers" : name.text().strip(), wishes());
    }

    private void draw() {
        if (rows.getChildren().size() != lines.size() || !rows.getChildren().equals(lines.stream().map(one -> one.row).toList())) {
            rows.getChildren().setAll(lines.stream().map(one -> one.row).toList());
        }
        lines.forEach(Line::paint);
        sql.setText(String.join(";\n", made()) + ";");
        if (primaryButton() != null && !primaryButton().isDisabled()) {
            say(Tone.NOTE, "");
        }
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
