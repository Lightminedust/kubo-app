package com.kubo.ui;

import com.kubo.ui.look.Worn;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * Facts set out as a table, the way the details of Files are: a key in the tile's colour, then its values in columns
 * that stay aligned however long each one is. The last value of a row takes the rest of the width and wraps there
 * rather than being cut. A row can lead somewhere when clicked.
 */
public final class FactTable extends GridPane {

    private int rows;

    public FactTable() {
        setHgap(16);
        setVgap(6);
        getStyleClass().add("fact-table");
    }

    /** True when nothing was added. */
    public boolean empty() {
        return rows == 0;
    }

    /** A row: its key, then its values, each in its column. The row's labels come back, the key first. */
    public List<Label> add(String key, String... values) {
        List<Label> made = new ArrayList<>();
        Label name = key(key);
        add(name, 0, rows);
        made.add(name);
        for (int i = 0; i < values.length; i++) {
            Label value = value(values[i]);
            if (i == values.length - 1) {
                value.setWrapText(true);
                value.setMinWidth(0);
                value.setMinHeight(Region.USE_PREF_SIZE);
                value.setMaxWidth(Double.MAX_VALUE);
                GridPane.setColumnSpan(value, GridPane.REMAINING);
                GridPane.setHgrow(value, Priority.ALWAYS);
            } else {
                value.setMinWidth(Region.USE_PREF_SIZE);
            }
            add(value, i + 1, rows);
            made.add(value);
        }
        rows++;
        fitColumns(values.length + 1);
        return made;
    }

    /** A row whose value is made of several parts; it takes the rest of the width. */
    public void add(String key, Region value) {
        Label name = key(key);
        GridPane.setValignment(name, VPos.TOP);
        add(name, 0, rows);
        value.setMinWidth(0);
        GridPane.setColumnSpan(value, GridPane.REMAINING);
        GridPane.setHgrow(value, Priority.ALWAYS);
        add(value, 1, rows);
        rows++;
        fitColumns(2);
    }

    /** What the rows under it have in common, across the table. */
    public void title(String words) {
        Label title = new Label(words);
        title.getStyleClass().add("detail-section");
        GridPane.setColumnSpan(title, GridPane.REMAINING);
        add(title, 0, rows);
        rows++;
    }

    private static Label key(String words) {
        Label key = new Label(words);
        key.getStyleClass().add("fetch-key");
        key.setMnemonicParsing(false);
        key.setMinWidth(Region.USE_PREF_SIZE);
        return key;
    }

    /** A value as the rows write theirs. */
    public static Label value(String words) {
        Label value = new Label(words);
        value.getStyleClass().add("fetch-value");
        value.setMnemonicParsing(false);
        return value;
    }

    /** The values of a row in this colour; the key too when asked. */
    public static List<Label> colour(List<Label> row, Color colour, boolean key) {
        for (int i = key ? 0 : 1; i < row.size(); i++) {
            Worn.style(row.get(i), "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        return row;
    }

    /** A row said quietly: what is there but does not take part, such as a port only the machine reaches. */
    public static List<Label> quiet(List<Label> row) {
        return colour(row, Color.web("#6b6b80"), true);
    }

    /** A row that opens what it is about when clicked. */
    public static List<Label> leads(List<Label> row, Runnable action) {
        for (Label label : row) {
            label.setCursor(Cursor.HAND);
            label.setOnMouseClicked(event -> action.run());
        }
        return row;
    }

    /** Every column but the last keeps its width; the last takes what is left. */
    private void fitColumns(int count) {
        while (getColumnConstraints().size() < count) {
            ColumnConstraints column = new ColumnConstraints();
            column.setMinWidth(Region.USE_PREF_SIZE);
            getColumnConstraints().add(column);
        }
        for (int i = 0; i < getColumnConstraints().size(); i++) {
            ColumnConstraints column = getColumnConstraints().get(i);
            boolean last = i == getColumnConstraints().size() - 1;
            column.setHgrow(last ? Priority.ALWAYS : Priority.NEVER);
            column.setMinWidth(last ? 0 : Region.USE_PREF_SIZE);
        }
    }
}
