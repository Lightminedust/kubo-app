package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.function.BiConsumer;

/**
 * A small card that either asks for one value before doing something, or shows the output of a command.
 *
 * <p>The asking form stands between the user and anything irreversible: it says plainly what will happen and wants
 * the name of the thing typed back before the button does anything.
 */
public final class PromptCard extends KuboCard {

    /**
     * @param danger   paints the card red, for what takes something away
     * @param onSubmit receives what was typed and a callback taking an error message, or null on success
     */
    public PromptCard(String series, String title, String note, String prompt, String action, boolean danger,
                      BiConsumer<String, java.util.function.Consumer<String>> onSubmit, Runnable onCancel) {
        this(danger ? Glyph.Kind.TRASH : Glyph.Kind.TERMINAL, danger ? RED : CYAN, title, series, onCancel);
        setPrefWidth(500);
        explain(note, danger);
        Field input = Field.text(null, prompt, "");
        add(input);
        secondary(t("cancel"), onCancel);
        Button submit = primary(lower(action), () -> { });
        Runnable send = () -> {
            String value = input.text().strip();
            if (value.isEmpty()) {
                input.say(t("a value first"), false);
                return;
            }
            submit.setDisable(true);
            input.input().setDisable(true);
            say(Tone.WORKING, t("sending"));
            onSubmit.accept(value, error -> {
                submit.setDisable(false);
                input.input().setDisable(false);
                if (error != null) {
                    say(Tone.PROBLEM, lower(error));
                } else {
                    say(Tone.DONE, t("done"));
                }
            });
        };
        submit.setOnAction(event -> send.run());
        if (input.input() instanceof TextField field) {
            field.setOnAction(event -> send.run());
        }
        Platform.runLater(() -> input.input().requestFocus());
    }

    private PromptCard(Glyph.Kind icon, Color accent, String title, String series, Runnable onClose) {
        super(icon, accent, lower(title), lower(series), onClose);
    }

    /**
     * A card that asks for nothing but a yes: what will happen, and the button that does it.
     *
     * <p>Typing a name back before every small irreversible act teaches people to type it without reading, which is
     * the opposite of what the asking is for. So this is the form for the ordinary ones, and the one above is kept
     * for the rest.
     *
     * @param onConfirm receives a callback taking the reason it did not work, or null when it did
     */
    public static PromptCard confirm(String series, String title, String note, String action, boolean danger,
                                     java.util.function.Consumer<java.util.function.Consumer<String>> onConfirm,
                                     Runnable onCancel) {
        PromptCard card = new PromptCard(danger ? Glyph.Kind.TRASH : Glyph.Kind.CHECK, danger ? RED : CYAN, title,
                series, onCancel);
        card.setPrefWidth(500);
        card.explain(note, danger);
        Button cancel = card.secondary(t("cancel"), onCancel);
        Button submit = card.primary(lower(action), () -> { });
        submit.setOnAction(event -> {
            submit.setDisable(true);
            card.say(Tone.WORKING, t("sending"));
            onConfirm.accept(error -> {
                submit.setDisable(false);
                if (error != null) {
                    card.say(Tone.PROBLEM, lower(error));
                } else {
                    card.say(Tone.DONE, t("done"));
                }
            });
        });
        Platform.runLater(cancel::requestFocus);
        return card;
    }

    /**
     * A card showing the plain output of a command, such as a slowlog or a failed configuration test.
     */
    public static PromptCard output(String series, String title, String text, Runnable onClose) {
        PromptCard card = new PromptCard(Glyph.Kind.LOG, VIOLET, title, series, onClose);
        card.setPrefWidth(760);
        TextArea output = new TextArea(text == null || text.isBlank() ? t("nothing") : text);
        output.getStyleClass().add("redis-diagnostic-output");
        output.setEditable(false);
        output.setWrapText(false);
        output.setPrefSize(700, 420);
        card.add(output);
        card.primary(t("close"), onClose);
        return card;
    }

    private void explain(String note, boolean danger) {
        if (note == null || note.isBlank()) {
            return;
        }
        Label words = line(lower(note));
        if (danger) {
            Worn.style(words, "-fx-text-fill: #e8b4be;");
            VBox box = new VBox(words);
            box.getStyleClass().add("kdanger");
            add(box);
        } else {
            add(words);
        }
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
