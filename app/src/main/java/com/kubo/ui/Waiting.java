package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Framed;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * What stands over a part of a screen between a click and what the click brings: the block of the {@link Journal}, right where one looks.
 * Clicks stop there from the first instant, so nothing is asked twice; what is quick is over before anything is drawn.
 */
public final class Waiting extends StackPane {

    private static final Duration SOON = Duration.millis(120);
    /** From then on it says how long it has been. */
    private static final int LONG = 2;

    private record One(String word, String what, Runnable stop, long from) {
    }

    private final List<One> all = new ArrayList<>();
    private final Label mark = new Label();
    private final Label name = new Label();
    private final Pulse pulse = new Pulse();
    private final Line line = new Line();
    private final Button stop = Sheet.link(com.kubo.i18n.Words.t("cancel"), this::give);
    private final VBox block;
    private final BooleanSupplier covered;
    private final PauseTransition soon = new PauseTransition(SOON);
    private final Timeline clock = new Timeline(new KeyFrame(Duration.seconds(1), event -> tell()));

    public Waiting() {
        this(() -> false);
    }

    /** @param covered whether a card stands over it, that says by itself that something is on its way */
    public Waiting(BooleanSupplier covered) {
        this.covered = covered;
        mark.getStyleClass().add("reading-mark");
        mark.setMinWidth(Region.USE_PREF_SIZE);
        name.getStyleClass().add("bash-host");
        name.setMinWidth(0);
        javafx.scene.layout.VBox names = new javafx.scene.layout.VBox(3, mark, name);
        names.setAlignment(Pos.CENTER_LEFT);
        HBox head = new HBox(18, line, names);
        head.setAlignment(Pos.CENTER_LEFT);
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox foot = new HBox(16, pulse, gap, stop);
        foot.setAlignment(Pos.CENTER_LEFT);
        block = new VBox(10, head, rule, foot);
        block.getStyleClass().add("reading-block");
        block.setMinWidth(330);
        block.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        Framed.on(block);
        getChildren().setAll(block);
        Framed.veil(this, 0.78).visibleProperty().bind(block.visibleProperty());
        setMinSize(0, 0);
        setCursor(Cursor.WAIT);
        clock.setCycleCount(Animation.INDEFINITE);
        OnScreen.only(this, clock);
        soon.setOnFinished(event -> appear());
        // Off the screen nothing turns.
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) {
                clock.stop();
            } else if (!all.isEmpty()) {
                clock.play();
            }
        });
        setVisible(false);
        setManaged(false);
    }

    /**
     * Something is asked.
     *
     * @param word what is done, in a word or two
     * @param what to what, or what is waited for; empty when the word says it all
     * @param stop gives up, or null when nothing can
     * @return tells that it is over, whichever way; more than once does nothing more
     */
    public Runnable over(String word, String what, Runnable stop) {
        One its = new One(word, what == null ? "" : what, stop, System.nanoTime());
        all.add(its);
        if (all.size() == 1) {
            block.setVisible(false);
            getStyleClass().remove("waiting-veil");
            setManaged(true);
            setVisible(true);
            soon.playFromStart();
            if (getScene() != null) {
                clock.playFromStart();
            }
        }
        tell();
        return () -> over(its);
    }

    /** Keeps the clicks away and draws nothing: the same is said beside it already. */
    public void hush() {
        soon.stop();
    }

    /** Whether something is waited for. */
    public boolean on() {
        return !all.isEmpty();
    }

    private void over(One its) {
        if (!all.removeIf(one -> one == its)) {
            return;
        }
        if (all.isEmpty()) {
            soon.stop();
            clock.stop();
            pulse.setRunning(false);
            setVisible(false);
            setManaged(false);
        } else {
            tell();
        }
    }

    private void give() {
        One its = all.isEmpty() ? null : all.get(all.size() - 1);
        if (its != null && its.stop() != null) {
            over(its);
            its.stop().run();
        }
    }

    private void appear() {
        if (all.isEmpty() || covered.getAsBoolean()) {
            return;
        }
        getStyleClass().add("waiting-veil");
        block.setVisible(true);
        pulse.setRunning(true);
        tell();
    }

    private void tell() {
        if (all.isEmpty()) {
            return;
        }
        One its = all.get(all.size() - 1);
        long seconds = (System.nanoTime() - its.from()) / 1_000_000_000L;
        mark.setText(its.word());
        name.setText(its.what());
        Sheet.show(name, !its.what().isEmpty());
        pulse.setText(com.kubo.i18n.Words.t("waiting for the answer") + (seconds < LONG ? "" : "  \u00b7  " + seconds + " s"));
        Sheet.show(stop, its.stop() != null);
        if (block.isVisible() && covered.getAsBoolean()) {
            block.setVisible(false);
            getStyleClass().remove("waiting-veil");
        }
    }

    /** This computer and the server, the line between them. */
    private static final class Line extends Flow {
        Line() {
            super(32);
            getStyleClass().remove("kdiagram");
            setMinWidth(WIDE);
            setPrefWidth(WIDE);
            setMaxWidth(WIDE);
        }

        private static final double WIDE = 130;

        @Override
        protected void paint(com.kubo.ui.look.Brush gc, double w, double h, double t) {
            Answers.link(gc, 0, h / 2, w, MapSigns.CYAN, 0.55 + 0.4 * Math.sin(t * 3.2), false);
        }
    }

    /** Only for the previews: as it stands once it is drawn. */
    public void settleForPreview() {
        soon.stop();
        appear();
    }
}
