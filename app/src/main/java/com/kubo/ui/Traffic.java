package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.logs.Deeds;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * What Kubo asked the server of this window last, one bar for each command: as tall as the answer was long, dim when it only read,
 * lit when it did something, red when that failed. A click opens the logs.
 */
public final class Traffic extends Region {

    private static final int BARS = 30;
    private static final double STEP = 4;
    private static final double TALL = 28;

    /** What a command was: one that only read, one that did something, one that failed at it, one that did not run. */
    private enum Kind { READ, DID, FAILED, LOST }

    private record Beat(long millis, Kind kind) {
    }

    private final Canvas canvas = new Canvas();
    private final Deque<Beat> beats = new ArrayDeque<>();
    private final PauseTransition soon = new PauseTransition(Duration.millis(250));
    private Server server;
    private Window watched;
    private Runnable leave = () -> { };
    private boolean hot;
    private boolean dressed;
    private final InvalidationListener looks = observable -> draw();

    public Traffic() {
        getChildren().add(canvas);
        double wide = BARS * STEP + 58;
        canvas.setWidth(wide);
        canvas.setHeight(TALL);
        setMinSize(wide, TALL);
        setPrefSize(wide, TALL);
        setMaxSize(wide, TALL);
        setVisible(false);
        setManaged(false);
        soon.setOnFinished(event -> draw());
        Worn.follow(this, style -> draw());
        setCursor(Cursor.HAND);
        setOnMouseEntered(event -> over(true));
        setOnMouseExited(event -> over(false));
        setOnMouseClicked(event -> {
            if (server != null) {
                server.openScreen("logs");
            }
        });
        Tips.later(this, t("open the logs"));
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) {
                follow(null);
            } else {
                find();
                scene.windowProperty().addListener((window, was, now) -> find());
            }
        });
    }

    /** It follows the look the user chose. */
    void dressed() {
        dressed = true;
        Looks.shared().nowProperty().addListener(new WeakInvalidationListener(looks));
        draw();
    }

    private void over(boolean on) {
        hot = on;
        draw();
    }

    /** The window may be tied to its server a moment after it was built. */
    private void find() {
        Window window = getScene() == null ? null : getScene().getWindow();
        if (window != null && window != watched) {
            watched = window;
            window.showingProperty().addListener((observable, before, showing) -> {
                if (showing) {
                    find();
                }
            });
        }
        Server found = Servers.of(window);
        if (found == null && window != null) {
            Platform.runLater(() -> follow(getScene() == null ? null : Servers.of(getScene().getWindow())));
            return;
        }
        follow(found);
    }

    private void follow(Server found) {
        if (found == server) {
            return;
        }
        leave.run();
        leave = () -> { };
        beats.clear();
        server = found;
        CommandService commands = found == null ? null : found.commands();
        setVisible(commands != null);
        setManaged(commands != null);
        if (commands == null) {
            return;
        }
        List<CommandEntry> history = commands.getHistory();
        history.subList(Math.max(0, history.size() - BARS), history.size()).forEach(this::add);
        leave = commands.addLoggedListener(logged -> Platform.runLater(() -> {
            // A window that was closed keeps its scene: nobody looks any more.
            Window window = getScene() == null ? null : getScene().getWindow();
            if (window == null || !window.isShowing()) {
                follow(null);
                return;
            }
            add(logged.entry());
            if (soon.getStatus() != javafx.animation.Animation.Status.RUNNING) {
                soon.playFromStart();
            }
        }));
        draw();
    }

    private void add(CommandEntry entry) {
        beats.addLast(new Beat(entry.duration().toMillis(), !entry.ran() ? Kind.LOST : !Deeds.of(entry.command()).acts() ? Kind.READ : entry.success() ? Kind.DID : Kind.FAILED));
        while (beats.size() > BARS) {
            beats.removeFirst();
        }
    }

    private void draw() {
        Worn.as(this, this::drawn);
    }

    private void drawn() {
        Style style = dressed ? Looks.shared().style() : Style.KUBO;
        Brush gc = Brush.of(canvas);
        gc.clearRect(0, 0, canvas.getWidth(), TALL);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        double x = (BARS - beats.size()) * STEP;
        double foot = TALL / 2 + 7;
        gc.setFill(MapSigns.faded(Color.WHITE, hot ? 0.2 : 0.09));
        gc.fillRect(0, foot + 1, BARS * STEP - 1.5, 1);
        for (Beat beat : beats) {
            // From a few milliseconds to ten seconds in fourteen steps of height.
            double tall = Math.max(2, Math.min(14, 14 * Math.log10(1 + beat.millis() / 6.0) / Math.log10(1 + 10_000 / 6.0)));
            Color ink = switch (beat.kind()) {
                case READ -> MapSigns.faded(dressed ? style.ink() : MapSigns.CYAN, dressed ? 0.55 : 0.42);
                case DID -> style.good();
                case FAILED -> style.fix();
                case LOST -> style.look();
            };
            gc.setFill(hot ? ink.deriveColor(0, 1, 1, 1.6) : ink);
            gc.fillRect(x, foot - tall, STEP - 1.5, tall);
            x += STEP;
        }
        if (!beats.isEmpty()) {
            long last = beats.getLast().millis();
            FineSigns.text(gc, last < 1000 ? last + " ms" : String.format(java.util.Locale.ROOT, "%.1f s", last / 1000.0), BARS * STEP + 8,
                    TALL / 2 + 1, hot ? Color.WHITE : style.quiet(), style.plain(11.5));
        }
    }
}
