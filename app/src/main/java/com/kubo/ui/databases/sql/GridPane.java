package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlShape;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.look.Worn;
import java.util.List;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** The rows of a table: what is looked for among them, how many there are, and the rows themselves, changed where they stand. */
final class GridPane extends VBox {

    interface Hands {
        void look(String text);

        void sort(String column, boolean down);

        void pick(int row, int column);

        /** A value was typed in its place. */
        void typed(int row, int column, String value);

        /** It takes more room than its place to be changed. */
        void open(int row, int column);

        void follow(Link link, String value);

        void more();

        void add();
    }

    private final TextField find = new TextField();
    private final Label many = Sheet.quiet("");
    private final Label wrong = new Label();
    private final Button add;
    private final Grid grid = new Grid();
    private final Pane over = new Pane();
    private final TextField editor = new TextField();
    private Hands hands;
    private Table table;
    private int row;
    private int column;

    GridPane() {
        super(10);
        find.getStyleClass().addAll("kfield", "yard-find");
        find.setPromptText(t("words, or total > 100"));
        find.setPrefWidth(300);
        find.setOnAction(event -> hands.look(find.getText().strip()));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE && !find.getText().isEmpty()) {
                find.clear();
                hands.look("");
                event.consume();
            }
        });
        add = new Button("+  " + t("a row"));
        add.getStyleClass().setAll("button", "bench-chip");
        add.setMnemonicParsing(false);
        add.setMinWidth(Region.USE_PREF_SIZE);
        String ink = KuboCard.hex(MapSigns.GREEN);
        Worn.style(add, "-fx-text-fill: " + ink + "; -fx-border-color: " + ink + "; -fx-background-color: " + KuboCard.rgba(MapSigns.GREEN, 0.12) + ";");
        add.setOnAction(event -> hands.add());
        wrong.getStyleClass().addAll("bench-line", "bench-warn");
        wrong.setMnemonicParsing(false);
        wrong.setMinWidth(0);
        wrong.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(wrong, Priority.ALWAYS);
        HBox head = new HBox(12, find, many, wrong, add);
        head.setAlignment(Pos.CENTER_LEFT);
        editor.getStyleClass().addAll("kfield", "sql-cell");
        editor.setVisible(false);
        editor.setManaged(false);
        editor.setOnAction(event -> typed());
        editor.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                editor.setVisible(false);
                grid.requestFocus();
                event.consume();
            }
        });
        editor.focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                editor.setVisible(false);
            }
        });
        over.getChildren().add(editor);
        over.setPickOnBounds(false);
        StackPane both = new StackPane(grid, over);
        both.setMinSize(0, 0);
        VBox.setVgrow(both, Priority.ALWAYS);
        getChildren().setAll(head, both);
        setMinSize(0, 0);
    }

    void setHands(Hands hands, Consumer<String> clip) {
        this.hands = hands;
        grid.setHands(new Grid.Hands() {
            @Override
            public void pick(int row, int column) {
                editor.setVisible(false);
                hands.pick(row, column);
            }

            @Override
            public void change(int row, int column) {
                GridPane.this.change(row, column);
            }

            @Override
            public void sort(Grid.Head head) {
                hands.sort(head.name(), false);
            }

            @Override
            public void follow(Link link, String value) {
                hands.follow(link, value);
            }

            @Override
            public void more() {
                hands.more();
            }
        }, clip);
    }

    Grid grid() {
        return grid;
    }

    private List<List<String>> rows = List.of();

    /** @param many how many there are in all, minus the most that was counted when there are more, and nothing below that when it is not known */
    void show(Table table, List<List<String>> rows, String text, String sort, boolean down, boolean more, Long many, boolean fresh) {
        this.table = table;
        this.rows = rows;
        if (!find.isFocused() || fresh) {
            find.setText(text);
        }
        this.many.setText(many == null ? "" : many < 0 ? t("more than {0}", BringSheet.many(-many)) : BringSheet.many(many));
        Sheet.show(add, SqlShape.shaped(table));
        wrong("");
        grid.show(table.columns().stream().map(one -> Grid.Head.of(table, one)).toList(), rows, sort, down, more, fresh);
    }

    void wrong(String why) {
        wrong.setText(why);
    }

    void find(String words) {
        find.setText(words);
    }

    /** A short value is changed where it stands, any other beside. */
    private void change(int r, int c) {
        if (!SqlShape.shaped(table) || r >= rows.size()) {
            return;
        }
        String value = rows.get(r).get(c);
        com.kubo.databases.sql.Scheme.Column its = table.columns().get(c);
        double[] place = grid.place(r, c);
        if (place == null || its.json() || its.truth() || its.bytes() || !its.choices().isEmpty()
                || its.made() == com.kubo.databases.sql.Scheme.Made.COMPUTED
                || value != null && (value.length() > 60 || value.contains("\n")) || com.kubo.databases.Db.secret(its.name())) {
            hands.open(r, c);
            return;
        }
        row = r;
        column = c;
        editor.setText(value == null ? "" : value);
        editor.setPromptText(value == null ? "null" : "");
        double wide = Math.max(place[2], 120);
        editor.resizeRelocate(Math.min(place[0], Math.max(0, getWidth() - wide)), place[1] - 1, wide, Grid.ROW + 1);
        editor.setVisible(true);
        editor.requestFocus();
        editor.selectAll();
    }

    private void typed() {
        com.kubo.databases.sql.Scheme.Column its = table.columns().get(column);
        String text = editor.getText();
        String before = rows.get(row).get(column);
        boolean wrong = its.figure() && !text.isBlank() && !text.strip().replace(',', '.').matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?");
        editor.getStyleClass().remove("bench-wrong");
        if (wrong) {
            editor.getStyleClass().add("bench-wrong");
            return;
        }
        editor.setVisible(false);
        grid.requestFocus();
        String value = text.isEmpty() && (before == null || !its.words()) ? null : its.figure() ? text.strip().replace(',', '.') : text;
        if (!java.util.Objects.equals(value, before)) {
            hands.typed(row, column, value);
        }
    }

    TextField editor() {
        return editor;
    }

}
