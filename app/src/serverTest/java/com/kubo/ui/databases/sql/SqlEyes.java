package com.kubo.ui.databases.sql;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.root;

import com.kubo.databases.sql.SqlPaper;
import com.kubo.ui.files.ScreenDriver;
import java.io.File;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

/** The SQL screen from inside: what a file chooser of the system or the keyboard would do. */
public final class SqlEyes {

    private SqlEyes() {
    }

    private static SqlPage page(Stage window) {
        SqlPage its = (SqlPage) ScreenDriver.find(root(window), "SqlPage");
        if (its == null) {
            throw new IllegalStateException("no database is open");
        }
        return its;
    }

    /** All the rows of the open table, in this file. */
    public static void write(Stage window, File file) throws Exception {
        act(() -> page(window).write(SqlPaper.Kind.CSV, false, file));
    }

    /** What the last query brings, in this file. */
    public static void writeAnswer(Stage window, File file) throws Exception {
        act(() -> page(window).writeAnswer(SqlPaper.Kind.JSON, file));
    }

    public static void bring(Stage window, File file) throws Exception {
        act(() -> page(window).bring(file));
    }

    public static void save(Stage window, String base, File file) throws Exception {
        act(() -> page(window).save(base, false, file));
    }

    public static void pour(Stage window, File file) throws Exception {
        act(() -> page(window).pour(file));
    }

    public static void put(Stage window, String query) throws Exception {
        act(() -> page(window).writing().put(query));
    }

    /** Types this in the cell that is chosen. */
    public static void type(Stage window, String text) throws Exception {
        GridPane pane = fx(() -> (GridPane) ScreenDriver.find(root(window), "GridPane"));
        act(() -> key(pane.grid(), KeyCode.ENTER));
        ScreenDriver.waitFor("the cell can be written in", () -> pane.editor().isVisible(), 3_000);
        act(() -> {
            pane.editor().setText(text);
            pane.editor().fireEvent(new javafx.event.ActionEvent());
        });
    }

    private static void key(javafx.scene.Node on, KeyCode code) {
        Event.fireEvent(on, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }
}
