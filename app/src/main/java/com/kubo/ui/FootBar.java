package com.kubo.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * The line at the foot of a screen: the state it is in, what happened last, a few facts, and what is asked of the server.
 */
public final class FootBar extends HBox {

    private final Traffic traffic = new Traffic();

    /**
     * @param mode    the state in a word, its style saying how good it is
     * @param message what happened last
     * @param facts   what stands at the end, before the traffic
     */
    public FootBar(Label mode, Node message, Node... facts) {
        super(14);
        getStyleClass().add("status-line");
        setAlignment(Pos.CENTER_LEFT);
        mode.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        getChildren().addAll(mode, message, gap);
        getChildren().addAll(facts);
        getChildren().add(traffic);
    }

    /** It follows the look the user chose, with what is over it. */
    public FootBar dressed() {
        traffic.dressed();
        return this;
    }
}
