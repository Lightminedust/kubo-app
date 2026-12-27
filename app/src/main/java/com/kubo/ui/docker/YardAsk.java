package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ActionPreview;
import com.kubo.ui.Parts;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** One question: what it will be like once it is answered, and the one button that does it. */
final class YardAsk extends Sheet {

    private final VBox said = new VBox(6);
    private Field typed;

    /**
     * @param danger true for what takes something away
     * @param onGo   receives what to call once it is done, with null or with what went wrong
     */
    YardAsk(String question, String go, boolean danger, Consumer<Consumer<String>> onGo, Runnable onClose) {
        super(question, onClose);
        Button button = primary(go, () -> { });
        danger(danger);
        button.setOnAction(event -> {
            lock(true);
            say(Tone.WORKING, t("sending"));
            onGo.accept(trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, Parts.lower(trouble));
                    lock(false);
                } else {
                    say(Tone.DONE, t("done"));
                }
            });
        });
    }

    private void lock(boolean on) {
        primaryButton().setDisable(on);
        if (typed != null) {
            typed.input().setDisable(on);
        }
    }

    YardAsk picture(List<Stop> stops, List<Tie> ties) {
        YardStrip strip = new YardStrip();
        strip.show(stops, ties);
        return drawn(strip);
    }

    YardAsk drawn(Node picture) {
        if (picture instanceof ActionPreview still) {
            // In the frame of this window, not in one of its own.
            still.getStyleClass().remove("kdiagram");
            StackPane around = new StackPane(still);
            around.setPadding(new Insets(16, 14, 4, 14));
            pin(around);
        } else {
            pin(picture);
        }
        return this;
    }

    /** One more sentence; nothing for an empty one. */
    YardAsk tell(String words) {
        if (words != null && !words.isBlank()) {
            if (said.getParent() == null) {
                add(said);
            }
            said.getChildren().add(words(words));
        }
        return this;
    }

    /** What will not be found again. */
    YardAsk lose(String words) {
        tell(words);
        if (words != null && !words.isBlank()) {
            tone((javafx.scene.control.Label) said.getChildren().get(said.getChildren().size() - 1), "warn");
        }
        return this;
    }

    /** The button waits for this word to be typed. */
    YardAsk typed(String word) {
        typed = typedGuard(word, primaryButton());
        section(t("confirm"), typed);
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null) {
                Platform.runLater(() -> typed.input().requestFocus());
            }
        });
        return this;
    }

    /** Only says why something will not be done. */
    static Sheet refusal(String title, String reason, Runnable onClose) {
        Sheet sheet = new Sheet(title, onClose);
        sheet.add(words(reason));
        sheet.primary(t("close"), onClose);
        return sheet;
    }
}
