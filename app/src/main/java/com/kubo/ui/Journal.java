package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.i18n.Words;
import com.kubo.ui.look.Framed;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Function;

/**
 * What a wait looks like in Kubo: this computer, the server at the other end of the line, and each answer as it comes back, where it stands
 * in the time that went by. A screen says what its commands are for in its own words; when it is over a last line says so, and it fades.
 *
 * <p>Laid over whatever it is waiting to fill, which shows faintly through it, so a wait never empties the screen.
 */
public final class Journal extends StackPane {

    private final Function<String, String> words;
    private final Answers answers = new Answers();
    private final Timeline spin;
    private boolean active;
    private PauseTransition hold;
    private FadeTransition out;
    private String action = "";
    private String who = "";
    private String waitingText = Answers.waitingWords(null);
    private boolean opening;
    private String openingTrouble;
    private Runnable unfollow = () -> { };

    /**
     * @param words what a command does, in a few words, or null for a command not worth a line
     */
    public Journal(Function<String, String> words) {
        this.words = words == null ? command -> null : words;
        getStyleClass().add("reading-overlay");
        StackPane block = new StackPane(answers);
        block.getStyleClass().add("reading-block");
        block.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        Framed.on(block);
        getChildren().add(block);
        Framed.veil(this, 0.88);

        spin = new Timeline(new KeyFrame(Duration.millis(50), event -> answers.paint()));
        spin.setCycleCount(Timeline.INDEFINITE);
        OnScreen.only(this, spin);
        setVisible(false);
        setManaged(false);
    }

    /** True while a wait is on screen. */
    public boolean active() {
        return active;
    }

    /**
     * Starts showing a wait. Starting again while one is on screen keeps its lines and changes its words.
     *
     * @param action what is happening, a word or two, in the language spoken: reading, connecting, installing
     * @param who    who it is happening to, as user@host
     */
    public void start(String action, String who) {
        if (hold != null) {
            hold.stop();
        }
        if (out != null) {
            out.stop();
        }
        if (active) {
            answers.name(action, who == null ? "" : who, waitingText);
        } else {
            answers.begin(action, who == null ? "" : who, waitingText);
        }
        this.action = action;
        this.who = who == null ? "" : who;
        active = true;
        setManaged(true);
        setVisible(true);
        spin.play();
        FadeTransition in = new FadeTransition(Duration.millis(160), this);
        in.setToValue(1);
        in.play();
    }

    /** What it says it is waiting for. */
    public void waitingFor(String text) {
        waitingText = Answers.waitingWords(text);
        if (active) {
            answers.name(action, who, waitingText);
        }
    }

    /** One command came back. Listed if its words say what it was. */
    public void answered(CommandEntry entry) {
        if (!active) {
            return;
        }
        String what = words.apply(entry.command());
        if (what == null) {
            return;
        }
        double took = entry.duration().toMillis() / 1000.0;
        double ago = java.time.Duration.between(entry.executedAt(), Instant.now()).toMillis() / 1000.0;
        answers.add(missing(entry) ? Answers.Told.NONE : entry.success() ? Answers.Told.DONE : entry.ran() ? Answers.Told.FAILED
                : Answers.Told.SKIPPED, what, Math.max(took, ago), took);
    }

    /** Whether the server has no such program, which is an answer and not a failure. */
    static boolean missing(CommandEntry entry) {
        // Each shell says it its own way: "docker: command not found", or "sh: 1: docker: not found".
        return entry.exitCode() == 127 || entry.ran() && !entry.success()
                && entry.error().strip().matches("(?s).*(command not found|sh: \\d+: .*: not found)");
    }

    /** A step that is not a command, done. */
    public void done(String what, long millis) {
        if (active) {
            answers.add(Answers.Told.DONE, what, millis / 1000.0, millis < 0 ? -1 : millis / 1000.0);
        }
    }

    /** A step that is not a command, failed. */
    public void failed(String what) {
        if (active) {
            answers.add(Answers.Told.FAILED, what, 0, -1);
        }
    }

    /**
     * Follows the commands of some screens while a wait is on screen, from whichever thread they finish on.
     *
     * @return stops following
     */
    public Runnable follow(CommandService commands, CommandService.Origin first, CommandService.Origin... more) {
        if (commands == null) {
            return () -> { };
        }
        Set<CommandService.Origin> origins = EnumSet.of(first, more);
        return commands.addLoggedListener(logged -> {
            if (origins.contains(logged.origin())) {
                CommandEntry entry = logged.entry();
                Platform.runLater(() -> answered(entry));
            }
        });
    }

    /**
     * Shows a screen's first reading, from the moment it opens: what is asked, each answer as it lands, until
     * {@link #idle} says the screen has nothing left in flight.
     */
    public void opening(CommandService commands, String who, CommandService.Origin first,
                        CommandService.Origin... more) {
        start(t("reading"), who);
        opening = true;
        openingTrouble = null;
        unfollow.run();
        unfollow = follow(commands, first, more);
    }

    /**
     * The screen has nothing in flight. During the opening that ends the journal, one pulse later, unless the
     * answer has started another reading by then: a search that goes on to read what it found is one wait.
     *
     * @param stillIdle asked again at that pulse
     */
    public void idle(java.util.function.BooleanSupplier stillIdle) {
        if (!opening) {
            return;
        }
        Platform.runLater(() -> {
            if (opening && stillIdle.getAsBoolean()) {
                opening = false;
                unfollow.run();
                unfollow = () -> { };
                finish(Words.context("journal", "read"), openingTrouble);
            }
        });
    }

    /** Something failed during the opening: the last line says it instead of read. */
    public void trouble(String text) {
        if (opening && text != null && !text.isBlank()) {
            openingTrouble = text;
        }
    }

    /** Stops following the commands: the window is closing. */
    public void close() {
        opening = false;
        unfollow.run();
        unfollow = () -> { };
    }

    /**
     * The wait is over: one last line, then the journal goes.
     *
     * @param what    what was done, said on the last line: read, connected, scanned
     * @param trouble why it stopped, or null when it finished
     */
    public void finish(String what, String trouble) {
        if (!active) {
            return;
        }
        active = false;
        spin.stop();
        answers.end(what, trouble);
        hold = new PauseTransition(Duration.millis(trouble == null ? 450 : 2800));
        out = new FadeTransition(Duration.millis(260), this);
        out.setToValue(0);
        hold.setOnFinished(event -> out.play());
        out.setOnFinished(event -> {
            if (!active) {
                setVisible(false);
                setManaged(false);
            }
        });
        hold.play();
    }

    /** Goes at once, without a last line: the wait was abandoned, or something else took its place. */
    public void dismiss() {
        active = false;
        spin.stop();
        if (hold != null) {
            hold.stop();
        }
        if (out != null) {
            out.stop();
        }
        setVisible(false);
        setManaged(false);
    }

    /** Only for the previews: a wait part way through, with its lines already in. */
    public void showForPreview(String action, String who, java.util.List<CommandEntry> answered) {
        start(action, who);
        double all = answered.stream().mapToDouble(entry -> entry.duration().toMillis() / 1000.0).sum();
        answers.sinceForPreview(all + 0.4);
        double at = 0;
        for (CommandEntry entry : answered) {
            String what = words.apply(entry.command());
            double took = entry.duration().toMillis() / 1000.0;
            if (what != null) {
                answers.add(missing(entry) ? Answers.Told.NONE : entry.success() ? Answers.Told.DONE : Answers.Told.FAILED, what,
                        all + 0.4 - at, took);
            }
            at += took;
        }
        settleForPreview();
    }

    /** Only for the previews: as it ends up, without the fade in between. */
    public void settleForPreview() {
        setOpacity(1);
        spin.stop();
        answers.stopForPreview();
    }
}
