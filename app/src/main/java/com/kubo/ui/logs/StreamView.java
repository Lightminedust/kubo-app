package com.kubo.ui.logs;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.LineState;
import com.kubo.model.shell.LogLine;
import com.kubo.model.shell.Prompt;
import com.kubo.model.shell.StreamCall;
import com.kubo.ui.LogLines;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A log being followed, on its own, for as long as somebody wants to watch it.
 *
 * <p>What this is instead of: the same command in the console, where it locks the field until it is stopped,
 * pushes every other line of the session out of a short list, and vanishes from view the moment somebody
 * opens another screen although it is still running. None of that is a log being read.
 *
 * <p>When the line to the server breaks, the log goes on being written without anybody hearing it: the command is sent
 * again once the line is back, and a line of its own says where that happened.
 */
public final class StreamView extends VBox {

    /** Long enough that nobody watching a log ever meets it, short enough that a forgotten one does. */
    private static final Duration LIMIT = Duration.ofHours(12);

    private static final int KEPT = 20_000;

    /** What the line broke under sooner than this is not sent again by itself: it may be what broke it. */
    private static final Duration HELD = Duration.ofSeconds(30);

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final ServerConnection connection;
    private final String command;
    private final LogLines lines = new LogLines(KEPT);
    private final TextField find = new TextField();
    private final ToggleButton onlyProblems = new ToggleButton(t("only what is wrong"));
    private final Label count = new Label();
    private final Label state = new Label();
    private final Button again = button(t("follow again"));
    private final AtomicReference<ServerConnection.Live> live = new AtomicReference<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-stream");
        thread.setDaemon(true);
        return thread;
    });

    private volatile boolean closed;
    private int errors;
    private Runnable unwatch;
    /** True from the moment the command is sent until it is known to have ended. */
    private boolean running;
    private Instant began;
    /** When it ended without the server having said that it had; null otherwise. */
    private Instant unanswered;
    /** Since when nothing was heard, once the line has broken under it; null while it holds. */
    private Instant cut;

    /**
     * @param connection the session this runs on, on a channel of its own, so the screens behind keep working; null to
     *                   build the view without a server, for the previews
     * @param command    the command as it was typed
     */
    public StreamView(ServerConnection connection, String command) {
        this.connection = connection;
        this.command = Objects.requireNonNull(command, "command");
        getStyleClass().add("stream-view");
        setSpacing(10);
        setPadding(new Insets(14, 20, 14, 20));

        Label typed = new Label(command);
        typed.getStyleClass().add("stream-command");

        count.getStyleClass().add("metric-label");
        state.getStyleClass().add("stream-state");

        find.getStyleClass().add("find-field");
        find.setPromptText(t("filter"));
        find.setPrefColumnCount(26);
        // It gives its room first: every word beside it stays whole.
        find.setMinWidth(70);
        find.textProperty().addListener((observable, before, text) -> applyFilter());

        onlyProblems.getStyleClass().add("mode-toggle");
        onlyProblems.setSelected(false);
        onlyProblems.selectedProperty().addListener((observable, before, on) -> applyFilter());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        again.setOnAction(event -> follow(command));
        HBox bar = new HBox(12, state, again, count, spacer, onlyProblems, find);
        bar.setAlignment(Pos.CENTER_LEFT);

        Button clear = button(t("clear"));
        clear.setOnAction(event -> {
            lines.clearLines();
            errors = 0;
            tally();
        });
        bar.getChildren().add(clear);
        for (Region whole : List.of(state, again, count, onlyProblems, clear)) {
            whole.setMinWidth(Region.USE_PREF_SIZE);
        }

        lines.getStyleClass().add("stream-lines");
        VBox.setVgrow(lines, Priority.ALWAYS);

        getChildren().addAll(typed, bar, lines);
        tally();
        stands();
    }

    private static Button button(String text) {
        Button button = new Button(text);
        button.getStyleClass().addAll("rail-button", "compact-button");
        button.setFocusTraversable(false);
        return button;
    }

    /** Starts the command, unless it is being followed already. */
    public void start() {
        if (connection == null || running) {
            return;
        }
        if (unwatch == null) {
            unwatch = connection.onState(now -> Platform.runLater(() -> line(now)));
        }
        follow(command);
    }

    private void follow(String sent) {
        running = true;
        began = Instant.now();
        unanswered = null;
        cut = null;
        stands();
        worker.execute(() -> {
            CommandEntry entry = connection.execInteractive(sent,
                    line -> {
                        String text = Prompt.tidy(line.text());
                        if (!text.isEmpty()) {
                            Platform.runLater(() -> heard(text));
                        }
                    },
                    live::set,
                    LIMIT);
            Platform.runLater(() -> ended(entry));
        });
    }

    private void ended(CommandEntry entry) {
        if (closed) {
            return;
        }
        running = false;
        if (entry.ran()) {
            cut = null;
        } else {
            unanswered = Instant.now();
            line(connection.state());
        }
        stands();
    }

    /** The line changed: what ended with it is followed again once it is back. */
    private void line(LineState now) {
        if (closed) {
            return;
        }
        if (now.stage() == LineState.Stage.CUT || now.stage() == LineState.Stage.LOST) {
            // One that ended by itself did so long before the line broke.
            if (running || unanswered != null && Duration.between(unanswered, Instant.now()).toSeconds() < 5) {
                cut = now.since();
            }
        } else if (now.up() && cut != null && !running) {
            Instant from = cut;
            cut = null;
            if (Duration.between(began, from).compareTo(HELD) >= 0) {
                Instant back = Instant.now();
                lines.append(t("line cut at {0}, followed again at {1}", CLOCK.format(from), CLOCK.format(back)),
                        "stream-cut");
                follow(StreamCall.again(command, Duration.between(from, back)));
            }
        }
        stands();
    }

    /** Says where it stands: followed, cut with the line, or over. */
    private void stands() {
        state.setText(running ? t("following") : cut != null ? t("line cut") : began == null ? "" : t("stopped"));
        state.getStyleClass().setAll("stream-state", running ? "stream-live" : "stream-over");
        boolean over = !running && cut == null && began != null;
        again.setVisible(over);
        again.setManaged(over);
    }

    /**
     * Stops the command and lets the channel go.
     *
     * <p>Control-C first, which is what the program is waiting to be told. Then the channel, because a few
     * of them catch the interrupt and carry on, and a window that has been closed must not leave something
     * running on the server for twelve hours.
     */
    public void shutdown() {
        closed = true;
        if (unwatch != null) {
            unwatch.run();
        }
        ServerConnection.Live sent = live.getAndSet(null);
        if (sent != null) {
            sent.stop();
        }
        worker.shutdownNow();
    }

    /** Only for the previews: lines as they would have arrived, with no server behind them. */
    public void showForPreview(List<String> printed) {
        running = true;
        began = Instant.now();
        stands();
        printed.forEach(this::heard);
    }

    /** Only for the previews: the line breaks under it, comes back, and it goes on; then it ends by itself. */
    public void cutForPreview(Instant from, Instant back, List<String> after, boolean over) {
        lines.append(t("line cut at {0}, followed again at {1}", CLOCK.format(from), CLOCK.format(back)), "stream-cut");
        after.forEach(this::heard);
        running = !over;
        stands();
    }

    private void heard(String text) {
        LogLine line = LogLine.of(text);
        if (line.level() == LogLine.Level.ERROR) {
            errors++;
        }
        lines.appendLog(line);
        tally();
    }

    private void applyFilter() {
        lines.setFilter(find.getText());
        lines.setStyleFilter(onlyProblems.isSelected()
                ? java.util.Set.of("log-error", "log-warn") : java.util.Set.of());
    }

    private void tally() {
        String kept = lines.total() == 1 ? t("1 line") : t("{0} lines", lines.total());
        count.setText(errors == 0 ? kept
                : kept + "  ·  " + (errors == 1 ? t("1 error") : t("{0} errors", errors)));
    }
}
