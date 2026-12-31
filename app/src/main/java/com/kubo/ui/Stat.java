package com.kubo.ui;

import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/**
 * A count in a coloured card, that is also the way to see what it counts: "17 security fixes" shows those
 * seventeen when clicked, and stays lit while they are the ones shown. Nought turns it grey, so a calm server
 * reads as calm before a word of it is read.
 */
public final class Stat extends VBox {


    private final Label number = new Label("–");
    private final Label words = new Label();
    private final Color colour;
    private boolean lit;
    private boolean zero = true;

    /**
     * @param click what showing these means; null for a card that only counts
     */
    public Stat(String words, Color colour, Runnable click) {
        this.colour = colour;
        this.words.setText(words);
        number.getStyleClass().add("kstat-number");
        this.words.getStyleClass().add("kstat-words");
        getChildren().addAll(number, this.words);
        setSpacing(1);
        setPadding(new Insets(9, 18, 10, 14));
        setMinWidth(118);
        getStyleClass().add("kstat");
        if (click != null) {
            setCursor(Cursor.HAND);
            setOnMouseClicked(event -> click.run());
        }
        paint();
    }

    public void set(long count) {
        set(String.valueOf(count), count == 0);
    }

    /** A value that is not a count, such as a size; quiet says it as grey. */
    public void set(String value, boolean quiet) {
        number.setText(value);
        zero = quiet;
        paint();
    }

    public void setWords(String text) {
        words.setText(text);
    }

    public void setTip(String text) {
        // Counts are drawn again on every reading; the tooltip is made when somebody hovers, not each time.
        Tips.later(this, () -> {
            Tooltip tip = new Tooltip(text);
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            tip.setShowDelay(javafx.util.Duration.millis(200));
            return tip;
        });
    }

    /** Lit while what it counts is what the screen shows. */
    public void setLit(boolean lit) {
        this.lit = lit;
        paint();
    }

    /** A count the way a terminal prints one: a number in the terminal's colour for it, in a plain box. */
    private void paint() {
        Color shown = zero ? Color.web("#5c5e72") : KuboCard.terminal(colour);
        Worn.style(number, "-fx-text-fill: " + KuboCard.hex(shown) + ";");
        Worn.style(words, lit ? "-fx-text-fill: #e6e6ee;" : "");
        Worn.style(this, "-fx-background-color: " + (lit ? "#13131b" : "#08080d") + "; -fx-border-color: "
                + (lit ? "#d8d8e2" : "#262633") + ";");
    }

}
