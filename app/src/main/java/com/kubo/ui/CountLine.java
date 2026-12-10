package com.kubo.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * Counts on one line laid over a picture, the way a terminal prints them: a number in its colour, then what it counts.
 * Nought turns grey, so a calm network reads as calm. It takes the picture's corner, not a row of the screen.
 */
public final class CountLine extends HBox {

    private static final Color GREY = Color.web("#5c5e72");

    /** One count of the line. */
    public static final class Count {
        private final Label number = new Label("–");
        private final Color colour;

        private Count(Color colour) {
            this.colour = colour;
            number.getStyleClass().add("count-number");
            set("–", true);
        }

        public void set(long count) {
            set(String.valueOf(count), count == 0);
        }

        /** A value that is not a count; quiet says it as grey. */
        public void set(String value, boolean quiet) {
            number.setText(value);
            number.setStyle("-fx-text-fill: " + KuboCard.hex(quiet ? GREY : KuboCard.terminal(colour)) + ";");
        }
    }

    public CountLine() {
        setSpacing(16);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("count-line");
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setMouseTransparent(true);
    }

    public Count add(String words, Color colour) {
        Count count = new Count(colour);
        Label said = new Label(words);
        said.getStyleClass().add("count-words");
        HBox one = new HBox(6, count.number, said);
        one.setAlignment(Pos.BASELINE_LEFT);
        getChildren().add(one);
        return count;
    }
}
