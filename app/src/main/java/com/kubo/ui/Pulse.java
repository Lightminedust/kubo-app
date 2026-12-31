package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.util.Duration;

/**
 * One-line loading indicator: a braille spinner and a label. Use it where a full {@link Journal} is too big.
 * Not managed while stopped; the animation stops when the node is stopped or removed from the scene.
 */
public final class Pulse extends HBox {

    private static final String[] FRAMES = {"⠋", "⠙", "⠹", "⠸", "⠼", "⠴",
            "⠦", "⠧", "⠇", "⠏"};

    private final Label spinner = new Label(FRAMES[0]);
    private final Label text = new Label("waiting for the answer");
    private final Timeline spin;
    private boolean running;
    private int frame;

    public Pulse() {
        super(8);
        getStyleClass().add("pulse");
        spinner.getStyleClass().add("reading-spinner");
        text.getStyleClass().add("home-muted");
        setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(spinner, text);
        spin = new Timeline(new KeyFrame(Duration.millis(80), event -> {
            frame = (frame + 1) % FRAMES.length;
            spinner.setText(FRAMES[frame]);
        }));
        spin.setCycleCount(Timeline.INDEFINITE);
        OnScreen.only(this, spin);
        // Off screen the spinner stops, so a tile redrawn while it waits leaves no clock behind.
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) {
                spin.stop();
            } else if (running) {
                spin.play();
            }
        });
        setVisible(false);
        setManaged(false);
    }

    /** A pulse already running, for a tile that waits on its own answer. */
    public static Pulse waiting(String what) {
        Pulse pulse = new Pulse();
        pulse.setText(what);
        pulse.setRunning(true);
        return pulse;
    }

    /** What it says it is waiting for. */
    public void setText(String what) {
        text.setText(what == null || what.isBlank() ? t("waiting for the answer") : what);
    }

    /**
     * Shows the line and starts it, or hides it and stops it. Hidden, it takes no room and no time.
     */
    public void setRunning(boolean run) {
        if (running == run) {
            return;
        }
        running = run;
        setVisible(run);
        setManaged(run);
        if (run) {
            spin.play();
        } else {
            spin.stop();
        }
    }

    public boolean running() {
        return running;
    }
}
