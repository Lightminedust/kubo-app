package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.Consumer;

/**
 * The commands behind what a screen shows, written the way a terminal writes them: the machine they run on, the
 * command, and what Kubo read from it. Every line can be copied; the ones that only read can be run again from here,
 * their answer printed under them.
 */
public final class CommandLines extends VBox {

    /** What came back from a command run again: its output, whether it ended well, and how long it took. */
    public record Answer(String output, boolean ok, long millis) {
    }

    /**
     * @param where  the machine, as the prompt names it
     * @param at     whatever the runner needs to find the machine again
     * @param said   what Kubo read from this command, or empty
     * @param root   true when it runs as root
     * @param locked why it cannot be run from here, or null when it can
     */
    public record Line(String where, Object at, String command, String said, Color colour, boolean root,
                       String locked) {
    }

    /** Runs a line on its machine, off the screen's thread, and hands the answer back on it. */
    public interface Runner {
        void run(Line line, Consumer<Answer> answer);
    }

    private static final int MOST_LINES = 40;

    public CommandLines(List<Line> lines, Runner runner) {
        setSpacing(9);
        getStyleClass().add("command-lines");
        for (Line line : lines) {
            getChildren().add(row(line, runner));
        }
    }

    private VBox row(Line line, Runner runner) {
        Label where = new Label(line.where());
        where.getStyleClass().add("command-where");
        where.setMinWidth(Region.USE_PREF_SIZE);
        Label prompt = new Label(line.root() ? "#" : "$");
        prompt.getStyleClass().add("command-prompt");
        prompt.setMinWidth(Region.USE_PREF_SIZE);
        Label command = new Label(line.command());
        command.getStyleClass().add("command-text");
        command.setWrapText(true);
        command.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(command, Priority.ALWAYS);
        HBox top = new HBox(6, where, prompt, command);
        top.setAlignment(Pos.TOP_LEFT);

        Label said = new Label(line.said().isEmpty() ? "" : "→ " + line.said());
        said.getStyleClass().add("command-said");
        Worn.style(said, "-fx-text-fill: " + KuboCard.hex(line.colour()) + ";");
        said.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button copy = link(t("copy"));
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(line.command());
            Clipboard.getSystemClipboard().setContent(content);
            copy.setText(t("copied"));
            javafx.animation.PauseTransition back = new javafx.animation.PauseTransition(
                    javafx.util.Duration.seconds(1.6));
            back.setOnFinished(done -> copy.setText(t("copy")));
            back.play();
        });
        HBox bottom = new HBox(10, said, gap, copy);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(0, 0, 0, 14));

        VBox output = new VBox(1);
        output.getStyleClass().add("command-output");
        Parts.show(output, false);
        if (line.locked() != null) {
            Label locked = new Label(line.locked());
            locked.getStyleClass().add("command-locked");
            locked.setMinWidth(Region.USE_PREF_SIZE);
            bottom.getChildren().add(locked);
        } else if (runner != null) {
            Button run = link(t("run"));
            run.setOnAction(event -> {
                run.setDisable(true);
                run.setText(t("running"));
                runner.run(line, answer -> {
                    run.setDisable(false);
                    run.setText(t("run"));
                    print(output, answer);
                });
            });
            bottom.getChildren().add(run);
        }
        VBox row = new VBox(3, top, bottom, output);
        row.getStyleClass().add("command-line");
        return row;
    }

    /** The answer under its line: the output, cut short, then how it ended. */
    private static void print(VBox output, Answer answer) {
        output.getChildren().clear();
        List<String> lines = answer.output().strip().lines().toList();
        int shown = Math.min(MOST_LINES, lines.size());
        for (int i = 0; i < shown; i++) {
            Label one = new Label(lines.get(i));
            one.getStyleClass().add("command-out");
            one.setMinWidth(0);
            output.getChildren().add(one);
        }
        if (lines.size() > shown) {
            Label more = new Label(t("{0} more lines", lines.size() - shown));
            more.getStyleClass().add("command-out-more");
            output.getChildren().add(more);
        }
        Label verdict = new Label((answer.ok() ? "[  OK  ]" : "[FAILED]") + "  " + answer.millis() + " ms");
        verdict.getStyleClass().add(answer.ok() ? "journal-ok" : "journal-error");
        output.getChildren().add(verdict);
        Parts.show(output, true);
    }

    private static Button link(String words) {
        Button button = new Button(words);
        button.getStyleClass().add("command-action");
        button.setFocusTraversable(false);
        button.setMnemonicParsing(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }
}
