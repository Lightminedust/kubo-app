package com.kubo.ui;

import com.kubo.ui.look.Worn;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * A card asking before something is done to the server.
 *
 * <p>It says what will happen in a line. When the thing cannot be taken back, a name has to be typed back before
 * its button does anything: a click is easy to give by mistake, a name is not. The answer comes back on the card
 * itself, so a refusal from the server is read where it was asked for.
 */
public final class ConfirmCard extends KuboCard {

    /**
     * @param expected what has to be typed before the button works, or null when a click is enough
     * @param danger   paints the card red, for what takes something away
     * @param onGo     receives a callback to call with null once it is done, or with what went wrong
     */
    public ConfirmCard(String question, String consequence, String expected, String goLabel, boolean danger,
                       Consumer<Consumer<String>> onGo, Runnable onCancel) {
        this(danger ? Glyph.Kind.TRASH : Glyph.Kind.CHECK, question, consequence, expected, goLabel, danger, onGo,
                onCancel);
    }

    /**
     * The same, with the sign that says what it is about: a lock for what closes a door, a shield for sudo. The
     * bin is for what deletes.
     */
    public ConfirmCard(Glyph.Kind sign, String question, String consequence, String expected, String goLabel,
                       boolean danger, Consumer<Consumer<String>> onGo, Runnable onCancel) {
        super(sign, danger ? RED : CYAN, lower(question), "", onCancel);
        setPrefWidth(500);
        if (consequence != null && !consequence.isBlank()) {
            Label words = line(lower(consequence));
            if (danger) {
                VBox box = new VBox(words);
                box.getStyleClass().add("kdanger");
                Worn.style(words, "-fx-text-fill: #e8b4be;");
                add(box);
            } else {
                add(words);
            }
        }
        secondary(com.kubo.i18n.Words.t("cancel"), onCancel);
        Button go = primary(lower(goLabel), () -> { });
        Field typed = null;
        if (expected != null) {
            typed = typedGuard(expected, go);
            add(typed);
        }
        Field field = typed;
        go.setOnAction(event -> {
            go.setDisable(true);
            if (field != null) {
                field.input().setDisable(true);
            }
            say(Tone.WORKING, com.kubo.i18n.Words.t("sending"));
            onGo.accept(trouble -> {
                if (trouble != null) {
                    go.setDisable(false);
                    if (field != null) {
                        field.input().setDisable(false);
                    }
                    say(Tone.PROBLEM, lower(trouble));
                } else {
                    say(Tone.DONE, com.kubo.i18n.Words.t("done"));
                }
            });
        });
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null && field != null) {
                javafx.application.Platform.runLater(() -> field.input().requestFocus());
            }
        });
    }

    /** What a card is told when its screen stays as it is: it closes once it is done, and says what went wrong. */
    public static Consumer<String> closing(Consumer<String> card, Runnable close) {
        return trouble -> {
            if (trouble == null) {
                close.run();
            } else {
                card.accept(trouble);
            }
        };
    }

    /** A card that only says why something will not be done, and closes. */
    public static VBox refusal(String title, String reason, Runnable onClose) {
        KuboCard card = new KuboCard(Glyph.Kind.LOCK, AMBER, lower(title), "", onClose);
        card.setMark(com.kubo.i18n.Words.t("refused"));
        card.setPrefWidth(480);
        card.add(line(lower(reason)));
        card.primary(com.kubo.i18n.Words.t("close"), onClose);
        return card;
    }

    private static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        if (text.chars().filter(Character::isLetter).allMatch(Character::isUpperCase)) {
            return text.toLowerCase(java.util.Locale.ROOT);
        }
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
