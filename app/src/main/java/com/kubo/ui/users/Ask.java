package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Parts;
import com.kubo.ui.Sheet;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/** One question about somebody: the way as it will be once it is answered, and the one button that does it. */
final class Ask extends Sheet {

    private final VBox said = new VBox(6);
    private Field typed;

    /**
     * @param danger true for what takes something away
     * @param onGo   receives what to call once it is done, with null or with what went wrong
     */
    Ask(String question, String go, boolean danger, Consumer<Consumer<String>> onGo, Runnable onClose) {
        super(question, onClose);
        Button button = primary(go, () -> { });
        danger(danger);
        button.setOnAction(event -> {
            button.setDisable(true);
            if (typed != null) {
                typed.input().setDisable(true);
            }
            say(Tone.WORKING, t("sending"));
            onGo.accept(trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, Parts.lower(trouble));
                    button.setDisable(false);
                    if (typed != null) {
                        typed.input().setDisable(false);
                    }
                } else {
                    say(Tone.DONE, t("done"));
                }
            });
        });
    }

    /** @param cut the first of the stops that is no longer reached, or -1 */
    Ask way(List<RouteStrip.Stop> stops, int cut) {
        RouteStrip route = new RouteStrip();
        route.show(stops, cut);
        pin(route);
        return this;
    }

    /** One more sentence; nothing for an empty one. */
    Ask tell(String words) {
        if (words != null && !words.isBlank()) {
            if (said.getParent() == null) {
                add(said);
            }
            said.getChildren().add(words(words));
        }
        return this;
    }

    /** The button waits for this word to be typed. */
    Ask typed(String word) {
        if (word != null) {
            typed = typedGuard(word, primaryButton());
            section(t("confirm"), typed);
            sceneProperty().addListener((observable, before, scene) -> {
                if (scene != null) {
                    Platform.runLater(() -> typed.input().requestFocus());
                }
            });
        }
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
