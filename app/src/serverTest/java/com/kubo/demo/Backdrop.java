package com.kubo.demo;

import com.kubo.demo.Machines.Machine;
import com.kubo.ui.files.ScreenDriver;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The whole screen behind Kubo while every film plays in one go. It hides the desktop, comes in front between two films
 * with the name of the next one, and Kubo is made ready under it: a recording left running sees nothing else.
 */
final class Backdrop {

    private static final String RED = "#ff2d55";
    private static final String TEXT = "-fx-text-fill: #f0f0f5;";
    private static final String MUTED = "-fx-text-fill: #8a8ca0;";
    private static final String BLOCK = "-fx-background-color: " + RED + "; -fx-text-fill: #0a0a0f; "
            + "-fx-font-weight: bold;";

    private final Stage stage = new Stage(StageStyle.UNDECORATED);
    private final StackPane root = new StackPane();
    private final Label foot = label("", MUTED + "-fx-font-size: 14px;");
    private final Map<Machine, Label> states = new EnumMap<>(Machine.class);
    private final Rectangle2D screen = Screen.getPrimary().getBounds();
    private Timeline caret;
    private boolean raised;

    private Backdrop() {
    }

    /** Opened on the title of Kubo, not above everything yet: the recorder can still be reached. */
    static Backdrop open(List<Machine> machines, Runnable stop) throws Exception {
        return ScreenDriver.fx(() -> {
            Backdrop made = new Backdrop();
            made.build(machines, stop);
            return made;
        });
    }

    private void build(List<Machine> machines, Runnable stop) {
        Cue.mark(stage);
        stage.setTitle("Kubo");
        root.setStyle("-fx-background-color: #08080d; -fx-font-family: Consolas;");
        Scene scene = new Scene(root);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F8 || event.getCode() == KeyCode.ESCAPE) {
                stop.run();
            }
        });
        stage.setScene(scene);
        stage.setX(screen.getMinX());
        stage.setY(screen.getMinY());
        stage.setWidth(screen.getWidth());
        // Short of the last line: a taskbar that hides by itself still comes out for whoever looks for the recorder.
        stage.setHeight(screen.getHeight() - 2);
        HBox row = new HBox(34);
        row.setAlignment(Pos.CENTER);
        for (Machine machine : machines) {
            Label state = label("[ .... ]", MUTED + "-fx-font-size: 14px;");
            states.put(machine, state);
            row.getChildren().add(new HBox(10, state, label(machine.name, TEXT + "-fx-font-size: 14px;")));
        }
        VBox below = new VBox(16, row, foot);
        below.setAlignment(Pos.CENTER);
        title(below);
        // Above everything while it asks for the keyboard, with a click that must land on it and nowhere else.
        stage.setAlwaysOnTop(true);
        stage.show();
        stage.toFront();
        Cue.claim(stage);
        PauseTransition asked = new PauseTransition(Duration.millis(1_500));
        asked.setOnFinished(event -> stage.setAlwaysOnTop(raised));
        asked.play();
    }

    /** Where a server is, while they are started. */
    void tell(Machine machine, Machines.State state) {
        Platform.runLater(() -> {
            Label said = states.get(machine);
            if (said != null && state == Machines.State.READY) {
                said.setText("[  OK  ]");
                said.setStyle("-fx-text-fill: #35e0a1; -fx-font-size: 14px;");
            }
        });
    }

    void say(String words) throws Exception {
        ScreenDriver.act(() -> foot.setText(words));
    }

    /** The name of Kubo alone, above everything from here on. */
    void title() throws Exception {
        ScreenDriver.act(() -> {
            title(null);
            raise();
        });
    }

    /** The name of Kubo and where to find it. */
    void end() throws Exception {
        ScreenDriver.act(() -> title(label("kubo.gemmi-e.com", MUTED + "-fx-font-size: 18px;")));
    }

    /** The next film: its number, its name, what it shows, and how far along the whole is. */
    void chapter(int number, int count, String name, String about) throws Exception {
        ScreenDriver.act(() -> {
            Label block = label(String.format("%02d", number), BLOCK + "-fx-font-size: 30px; -fx-padding: 4 14 4 14;");
            HBox head = new HBox(22, block, new HBox(label(name, TEXT + "-fx-font-weight: bold; -fx-font-size: 36px;"),
                    caret("-fx-font-size: 36px;")));
            head.setAlignment(Pos.CENTER_LEFT);
            Label what = label(about, MUTED + "-fx-font-size: 18px;");
            HBox steps = new HBox(6);
            for (int i = 1; i <= count; i++) {
                Region step = new Region();
                step.setPrefHeight(3);
                HBox.setHgrow(step, Priority.ALWAYS);
                step.setStyle("-fx-background-color: " + (i == number ? RED : i < number ? "#5a5c70" : "#1f1f2b") + ";");
                steps.getChildren().add(step);
            }
            steps.setPadding(new Insets(18, 0, 0, 0));
            VBox lines = new VBox(20, head, what, steps);
            lines.setMaxSize(820, Region.USE_PREF_SIZE);
            put(lines);
        });
    }

    /** Comes over what is on screen. */
    void cover() throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        ScreenDriver.act(() -> {
            stage.setOpacity(0);
            raise();
            fade(1, done);
        });
        done.get();
    }

    /** Leaves the screen to this window of Kubo, and stays right behind it. */
    void uncover(Stage kubo) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        ScreenDriver.act(() -> fade(0, done));
        done.get();
        ScreenDriver.act(() -> {
            stage.setAlwaysOnTop(false);
            kubo.toFront();
            kubo.requestFocus();
        });
        Thread.sleep(150);
        ScreenDriver.act(() -> {
            still();
            root.getChildren().clear();
            stage.setOpacity(1);
        });
    }

    void close() throws Exception {
        ScreenDriver.act(() -> {
            still();
            stage.close();
        });
    }

    private void raise() {
        raised = true;
        stage.setHeight(screen.getHeight());
        root.setCursor(javafx.scene.Cursor.NONE);
        stage.setAlwaysOnTop(true);
        stage.toFront();
    }

    private void fade(double to, CompletableFuture<Void> done) {
        Timeline fade = new Timeline(new KeyFrame(Duration.millis(420), new KeyValue(stage.opacityProperty(), to)));
        fade.setOnFinished(event -> done.complete(null));
        fade.play();
    }

    private void title(Node below) {
        still();
        HBox name = new HBox(label("Kubo", BLOCK + "-fx-font-size: 58px; -fx-padding: 6 4 6 26;"),
                label("_", BLOCK + "-fx-font-size: 58px; -fx-padding: 6 26 6 0;"));
        name.setAlignment(Pos.CENTER);
        VBox lines = new VBox(30, name, label("Your Linux server, drawn.", TEXT + "-fx-font-size: 22px;"));
        if (below != null) {
            lines.getChildren().add(below);
        }
        lines.setAlignment(Pos.CENTER);
        lines.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        put(lines);
    }

    private void put(Node lines) {
        root.getChildren().setAll(lines);
    }

    /** The underscore of a terminal waiting for the next words. */
    private Label caret(String size) {
        still();
        Label mark = label("_", "-fx-text-fill: " + RED + "; -fx-font-weight: bold;" + size);
        caret = new Timeline(new KeyFrame(Duration.millis(0), new KeyValue(mark.opacityProperty(), 1, ON)),
                new KeyFrame(Duration.millis(520), new KeyValue(mark.opacityProperty(), 0, ON)),
                new KeyFrame(Duration.millis(1040), new KeyValue(mark.opacityProperty(), 0, ON)));
        caret.setCycleCount(Animation.INDEFINITE);
        caret.play();
        return mark;
    }

    private static final javafx.animation.Interpolator ON = javafx.animation.Interpolator.DISCRETE;

    private void still() {
        if (caret != null) {
            caret.stop();
            caret = null;
        }
    }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.setStyle(style);
        label.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return label;
    }
}
