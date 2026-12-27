package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

/** A line above what a screen shows: what keeps that from being all there is, and beside it what to do about it. */
public final class CureBar extends HBox {

    public CureBar() {
        super(10);
        setAlignment(Pos.CENTER_LEFT);
        clear();
    }

    public void clear() {
        Missed.over(this);
        getChildren().clear();
        Parts.show(this, false);
    }

    /** The last reading got no answer: what is shown is from before. Asked again by itself once the line is back. */
    public void unread(String why, Runnable again) {
        put(why, "journal-error", t("read again"), again);
        Missed.in(this, again);
    }

    /** @param verb what to do about it, null when this account can do nothing */
    public void say(String what, String verb, Runnable cure) {
        put(what, "fetch-note", verb, cure);
    }

    /** Something else to do about what was just said, after the first. */
    public void also(String verb, Runnable cure) {
        getChildren().add(button(verb, cure));
    }

    private void put(String what, String style, String verb, Runnable cure) {
        Label words = new Label(what);
        words.getStyleClass().add(style);
        words.setMinWidth(0);
        getChildren().setAll(words);
        if (verb != null) {
            getChildren().add(button(verb, cure));
        }
        Parts.show(this, true);
    }

    private static Button button(String verb, Runnable cure) {
        Button button = KuboCard.ghost(verb);
        button.getStyleClass().addAll("apps-warn", "apps-inline");
        button.setOnAction(event -> cure.run());
        return button;
    }
}
