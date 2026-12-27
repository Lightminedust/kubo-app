package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** The bar on top of a window laid over a screen: the one every screen has, with the way out at its end. */
public final class SheetBar extends HBox {

    /** @param block what the bar opens with, in its red block; @param more what stands before the way out */
    public SheetBar(String block, String title, Runnable onClose, Node... more) {
        super(16);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().addAll("term-bar", "sheet-bar");
        Label mark = new Label(block);
        mark.getStyleClass().add("wordmark");
        mark.setMinWidth(USE_PREF_SIZE);
        Label name = new Label(title);
        name.getStyleClass().add("term-window");
        name.setMinWidth(USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        getChildren().addAll(mark, name, gap);
        getChildren().addAll(more);
        if (onClose != null) {
            Button close = new Button("×");
            close.getStyleClass().add("kcard-close");
            close.setAccessibleText(t("close"));
            close.setFocusTraversable(false);
            close.setOnAction(event -> onClose.run());
            getChildren().add(close);
        }
    }

    /** A word of the bar that acts, or the one that is on now. */
    public static Button word(String words, boolean on, Runnable act) {
        Button button = new Button(words);
        button.getStyleClass().setAll("button", on ? "bar-word-on" : "bar-word");
        button.setMnemonicParsing(false);
        button.setMinWidth(USE_PREF_SIZE);
        button.setFocusTraversable(false);
        button.setOnAction(event -> act.run());
        return button;
    }
}
