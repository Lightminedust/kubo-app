package com.kubo.ui.docker;

import static com.kubo.ui.docker.DockerOnServer.fx2;
import static com.kubo.ui.docker.DockerOnServer.waitFor;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shown;

import com.kubo.ui.files.ScreenDriver;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

/** The settings beside a drawing as somebody uses them: a line opened, a field typed letter by letter where the keyboard is. */
public final class Typed {

    private Typed() {
    }

    private static Stream<Node> all(Stage stage, String style) {
        return ScreenDriver.all(root(stage)).stream().filter(node -> node.getStyleClass().contains(style) && shown(node));
    }

    private static String name(Node head) {
        return ((Parent) head).getChildrenUnmodifiable().stream().filter(node -> node.getStyleClass().contains("bench-name"))
                .map(node -> ((Label) node).getText())
                .findFirst().orElse("");
    }

    private static Node head(Stage stage, String name) {
        return all(stage, "bench-head").filter(node -> name(node).equals(name)).findFirst().orElse(null);
    }

    /** Opens a line of the settings by its name. */
    public static void part(Stage stage, String name) throws Exception {
        waitFor("a line for " + name, () -> fx2(() -> head(stage, name)) != null, 10_000);
        act(() -> {
            Node head = head(stage, name);
            if (!head.getParent().getStyleClass().contains("bench-open")) {
                Event.fireEvent(head, ScreenDriver.clickOn(head, 12, 8));
            }
        });
    }

    public static boolean has(Stage stage, String name) {
        return fx2(() -> head(stage, name)) != null;
    }

    /** The words of the links and buttons in the line that is open under this name; none when it is not. */
    public static List<String> inside(Stage stage, String name) {
        return fx2(() -> {
            Node head = head(stage, name);
            List<String> words = new ArrayList<>();
            if (head != null) {
                ScreenDriver.all(head.getParent()).forEach(node -> {
                    if (node instanceof Button button && shown(button)) {
                        words.add(button.getText());
                    }
                });
            }
            return words;
        });
    }

    private static TextInputControl field(Stage stage, String id) {
        return (TextInputControl) ScreenDriver.all(root(stage)).stream()
                .filter(node -> node instanceof TextInputControl && id.equals(node.getId()) && shown(node))
                .findFirst().orElse(null);
    }

    public static String value(Stage stage, String id) {
        return fx2(() -> field(stage, id) == null ? "" : field(stage, id).getText());
    }

    /** Replaces what is in a field, letter by letter, each going to whatever has the keyboard then. */
    public static void into(Stage stage, String id, String text) throws Exception {
        waitFor("the field " + id, () -> fx2(() -> field(stage, id)) != null, 5_000);
        act(() -> {
            field(stage, id).requestFocus();
            field(stage, id).selectAll();
        });
        keys(stage, text);
        String now = value(stage, id);
        ScreenDriver.check("typed in " + id + ": " + text + (now.equals(text) ? "" : ", it says " + now), now.equals(text));
    }

    public static void keys(Stage stage, String text) throws Exception {
        for (char letter : text.toCharArray()) {
            act(() -> Event.fireEvent(stage.getScene().getFocusOwner(), new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(letter), "",
                    KeyCode.UNDEFINED, false,
                    false, false, false)));
            Thread.sleep(25);
        }
    }

    /** What leads one step back. */
    public static String back() {
        return "\u2039 " + com.kubo.i18n.Words.t("back");
    }

    /** The name of the line that is open. */
    public static String opened(Stage stage) {
        return fx2(() -> all(stage, "bench-head").filter(node -> node.getParent().getStyleClass().contains("bench-open")).map(Typed::name).findFirst()
                .orElse(""));
    }

    /** Whether all of a drawing is seen at once. */
    public static boolean whole(Stage stage, String drawing) {
        return fx2(() -> {
            Object its = ScreenDriver.find(root(stage), drawing);
            Object plan = ScreenDriver.fieldOf(its, "plan");
            return (double) ScreenDriver.fieldOf(plan, "tall") <= ((javafx.scene.layout.Region) its).getHeight() + 0.5;
        });
    }

    public static void key(Stage stage, KeyCode code) throws Exception {
        act(() -> Event.fireEvent(stage.getScene().getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** What is proposed under the caret. */
    public static List<String> proposed(Stage stage) {
        return fx2(() -> {
            Node box = ScreenDriver.find(root(stage), "CompletionBox");
            List<String> words = new ArrayList<>();
            if (box != null) {
                ScreenDriver.all((Parent) box).forEach(node -> {
                    if (node instanceof Label label && shown(label)) {
                        words.add(label.getText());
                    }
                });
            }
            return words;
        });
    }

    /** The first text of the window that fits a sentence with a figure in it. */
    public static String said(Stage stage, String sentence) {
        String end = sentence.substring(sentence.indexOf("{0}") + 3);
        return fx2(() -> all(stage, "bench-count").map(node -> ((Label) node).getText()).filter(text -> text.endsWith(end) || !text.isEmpty())
                .findFirst().orElse(""));
    }

    /** The number of the field that holds this, among those whose name begins so. */
    public static String where(Stage stage, String ids, String value) {
        return fx2(() -> ScreenDriver.all(root(stage)).stream().filter(node ->
                node instanceof TextField field && field.getId() != null && field.getId().startsWith(ids)
                && field.getText().equals(value) && shown(node)).map(node -> node.getId().substring(ids.length())).findFirst().orElseThrow());
    }

    /** The window of Kubo's editor that shows this drawing, once it does. */
    public static Stage editor(String drawing) throws Exception {
        return window("FileEditor", drawing);
    }

    /** The window that holds all of these, once there is one; made as large as the user's. */
    public static Stage window(String... names) throws Exception {
        Stage[] its = new Stage[1];
        waitFor("a window with " + String.join(" and ", names), () -> {
            its[0] = fx2(() -> Window.getWindows().stream().filter(one -> one instanceof Stage && one.isShowing() && one.getScene() != null
                    && Stream.of(names).allMatch(name -> ScreenDriver.find(one.getScene().getRoot(), name) != null))
                    .map(Stage.class::cast).findFirst().orElse(null));
            return its[0] != null;
        }, 30_000);
        act(() -> {
            its[0].setMaximized(false);
            its[0].setWidth(1365);
            its[0].setHeight(767);
        });
        return its[0];
    }

    public static List<String> drawn(Stage stage, String drawing) {
        return fx2(() -> ScreenDriver.drawn(root(stage), drawing));
    }
}
