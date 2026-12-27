package com.kubo.ui.databases.mongo;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.root;

import com.kubo.databases.mongo.MongoPaper;
import com.kubo.ui.files.ScreenDriver;
import java.io.File;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

/** The MongoDB screen from inside: what a file chooser of the system or the keyboard would do. */
public final class MongoEyes {

    private MongoEyes() {
    }

    private static MongoPage page(Stage window) {
        MongoPage its = (MongoPage) ScreenDriver.find(root(window), "MongoPage");
        if (its == null) {
            throw new IllegalStateException("no database is open");
        }
        return its;
    }

    /** Asks this of the open collection. */
    public static void find(Stage window, String words) throws Exception {
        act(() -> {
            TextField field = page(window).papers().find();
            field.setText(words);
            field.fireEvent(new javafx.event.ActionEvent());
        });
    }

    /** Clicks the head of one of the documents. */
    public static void pick(Stage window, int which) throws Exception {
        act(() -> {
            Papers all = page(window).papers().papers();
            double[] at = all.place(which);
            javafx.scene.canvas.Canvas on = (javafx.scene.canvas.Canvas) ScreenDriver.all(all).stream().filter(one ->
                    one instanceof javafx.scene.canvas.Canvas).findFirst().orElseThrow();
            on.fireEvent(ScreenDriver.clickOn(on, at[0], at[1]));
        });
    }

    public static int count(Stage window) throws Exception {
        return fx(() -> page(window).papers().papers().count());
    }

    /** What the open document is, as it is written beside. */
    public static String text(Stage window) throws Exception {
        return fx(() -> page(window).paper().text());
    }

    public static void type(Stage window, String text) throws Exception {
        act(() -> page(window).paper().type(text));
    }

    public static void save(Stage window) throws Exception {
        act(() -> page(window).paper().saves().fire());
    }

    public static void part(Stage window, String part) throws Exception {
        act(() -> page(window).side().open(BoxSide.Part.valueOf(part)));
    }

    public static void field(Stage window, String path) throws Exception {
        act(() -> page(window).side().field(path));
    }

    public static void table(Stage window, boolean on) throws Exception {
        act(() -> page(window).papers().table(on));
    }

    public static void write(Stage window, String kind, boolean shown, File file) throws Exception {
        act(() -> page(window).write(MongoPaper.Kind.valueOf(kind), shown, file));
    }

    public static void bring(Stage window, File file, String to) throws Exception {
        act(() -> page(window).bring(file, to));
    }

    public static void bringAny(Stage window, File file) throws Exception {
        act(() -> page(window).bringAny(file));
    }

    public static void copy(Stage window, String base, File file) throws Exception {
        act(() -> page(window).save(base, file));
    }

    public static void shell(Stage window, String text) throws Exception {
        act(() -> page(window).shell().text(text));
    }
}
