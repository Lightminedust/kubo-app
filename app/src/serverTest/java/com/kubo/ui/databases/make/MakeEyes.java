package com.kubo.ui.databases.make;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.root;

import com.kubo.databases.make.Part;
import com.kubo.ui.files.ScreenDriver;
import java.io.File;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** The page of a new database from inside: what a file chooser, a list of the system or the keyboard would do. */
public final class MakeEyes {

    private MakeEyes() {
    }

    private static MakePage page(Stage window) {
        MakePage its = (MakePage) ScreenDriver.find(root(window), "MakePage");
        if (its == null) {
            throw new IllegalStateException("no database is being made");
        }
        return its;
    }

    /** Types this in the row that asks for it. @param which counted from 0, when the row has several */
    public static void type(Stage window, Part part, int which, String text) throws Exception {
        act(() -> {
            VBox row = page(window).form().row(part);
            ((TextField) row.lookupAll(".kfield").stream().filter(Node::isVisible).toList().get(which)).setText(text);
        });
    }

    /** What is said under a row, empty for nothing. */
    public static String wrong(Stage window, Part part) throws Exception {
        return fx(() -> page(window).form().wrong(part));
    }

    public static void into(Stage window, String project) throws Exception {
        act(() -> page(window).form().into(project));
    }

    /** What stands in a row. */
    public static String value(Stage window, Part part, int which) throws Exception {
        return fx(() -> ((TextField) page(window).form().row(part).lookupAll(".kfield").stream().filter(Node::isVisible).toList().get(which))
                .getText());
    }

    /** A program of the project that needs it. */
    public static void check(Stage window, String name) throws Exception {
        act(() -> {
            Node its = page(window).form().row(Part.USERS).lookupAll(".sheet-check").stream()
                    .filter(one -> ScreenDriver.texts((javafx.scene.Parent) one).contains(name)).findFirst()
                    .orElseThrow();
            its.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.SPACE, false,
                    false, false, false));
        });
    }

    /** Written by hand in one of its files. */
    public static void write(Stage window, String tab, java.util.function.UnaryOperator<String> change) throws Exception {
        ScreenDriver.press(root(window), tab);
        rewrite(window, change);
    }

    /** The same in the one that is shown. */
    public static void rewrite(Stage window, java.util.function.UnaryOperator<String> change) throws Exception {
        act(() -> {
            javafx.scene.control.TextArea area = (javafx.scene.control.TextArea) page(window).lookupAll(".editor-area").stream()
                    .filter(ScreenDriver::shown).findFirst()
                    .orElseThrow();
            area.setText(change.apply(area.getText()));
        });
        Thread.sleep(500);
    }

    public static void begin(Stage window, File file) throws Exception {
        act(() -> page(window).begin(file));
    }

    /** How far it is. */
    public static String state(Stage window) throws Exception {
        return fx(() -> page(window).state());
    }
}
