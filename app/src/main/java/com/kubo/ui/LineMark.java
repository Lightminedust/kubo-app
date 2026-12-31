package com.kubo.ui;

import com.kubo.connection.ssh.LineState;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.collections.MapChangeListener;
import javafx.collections.WeakMapChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.time.Instant;

import static com.kubo.i18n.Words.t;

/**
 * The line to the server a window shows, in the bar every window has: nothing while it answers. When nothing is heard
 * any more, when it is cut and being opened again, when it is lost, it is said with how long it has been so and the
 * button that does something about it; the line itself is drawn at the start of the bar. Once it is back it says so
 * for a moment, and goes.
 */
public final class LineMark extends HBox {

    /** On a window whose own content says where the line stands: the bar does not say it twice. */
    public static final String TOLD = "kubo.line.told";

    private static final Duration SAID = Duration.seconds(6);

    private final Stage stage;
    private final Label words = new Label();
    private final Label next = new Label();
    private final Button again = new Button();
    /** The seconds go by only while there is something to say. */
    private final Timeline clock = new Timeline(new KeyFrame(Duration.seconds(1), event -> say()));
    private final Timeline gone = new Timeline(new KeyFrame(SAID, event -> {
        back = null;
        draw();
    }));
    private final ChangeListener<LineState> changed = (observable, before, now) -> follow(before, now);
    private final WeakChangeListener<LineState> weakChanged = new WeakChangeListener<>(changed);
    private final MapChangeListener<Object, Object> bound = change -> {
        if (change.getKey() == Server.class) {
            watch();
        } else if (TOLD.equals(change.getKey())) {
            draw();
        }
    };
    private Server watched;
    /** How long the line was away, for the moment it is told to be back. */
    private java.time.Duration back;

    public LineMark(Stage stage) {
        super(8);
        this.stage = stage;
        getStyleClass().add("line-mark");
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(Region.USE_PREF_SIZE);
        next.getStyleClass().add("line-mark-next");
        again.getStyleClass().add("line-mark-again");
        again.setFocusTraversable(false);
        again.setOnAction(event -> {
            Server server = watched;
            if (server != null && server.connection() != null) {
                again.setDisable(true);
                server.connection().reconnect();
            }
        });
        getChildren().addAll(words, next, again);
        clock.setCycleCount(Timeline.INDEFINITE);
        OnScreen.only(this, clock);
        stage.getProperties().addListener(new WeakMapChangeListener<>(bound));
        // A window that is of no server has nothing to say either.
        draw();
        watch();
    }

    private void watch() {
        Server server = Servers.of(stage);
        if (server == watched) {
            return;
        }
        if (watched != null) {
            watched.lineProperty().removeListener(weakChanged);
        }
        watched = server;
        back = null;
        if (server != null) {
            server.lineProperty().addListener(weakChanged);
        }
        draw();
    }

    private void follow(LineState before, LineState now) {
        boolean wasAway = before != null && (before.stage() == LineState.Stage.CUT || before.stage() == LineState.Stage.LOST);
        if (now != null && now.up() && wasAway) {
            back = java.time.Duration.between(before.since(), Instant.now());
            gone.playFromStart();
            Attentive.lineBack(stage);
        } else if (now == null || !now.up()) {
            back = null;
        }
        draw();
    }

    private void draw() {
        LineState now = watched == null ? null : watched.line();
        boolean shown = now != null && (!now.up() || back != null) && !stage.getProperties().containsKey(TOLD);
        setVisible(shown);
        setManaged(shown);
        if (!shown || now.up()) {
            clock.stop();
        } else {
            clock.play();
        }
        if (!shown) {
            return;
        }
        String mood = now.up() ? "good" : now.stage() == LineState.Stage.QUIET ? "quiet" : "bad";
        words.getStyleClass().setAll("label", "line-mark-words", "line-mark-" + mood);
        boolean waits = now.stage() == LineState.Stage.CUT && now.next() != null;
        again.setText(waits ? t("try now") : t("reconnect"));
        again.setDisable(false);
        boolean can = !now.up() && (now.stage() != LineState.Stage.CUT || waits);
        again.setVisible(can);
        again.setManaged(can);
        say();
    }

    private void say() {
        LineState now = watched == null ? null : watched.line();
        if (now == null) {
            return;
        }
        Instant at = Instant.now();
        words.setText(now.up() ? back == null ? "" : t("line back after {0}", LineWords.length(back)) : LineWords.of(now, at));
        String does = LineWords.next(now, at);
        next.setText(does);
        next.setVisible(!does.isEmpty());
        next.setManaged(!does.isEmpty());
        Tips.later(this, now.said().isEmpty() ? words.getText() : now.said());
    }
}
