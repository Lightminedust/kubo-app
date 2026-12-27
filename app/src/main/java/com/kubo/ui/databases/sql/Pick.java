package com.kubo.ui.databases.sql;

import java.util.List;
import java.util.function.Consumer;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;

/** One of many, chosen in the list that opens under it. */
public final class Pick extends Button {

    private String chosen;
    private final String none;

    /** @param none what is shown when nothing is chosen */
    public Pick(List<String> all, String chosen, String none, Consumer<String> then) {
        this.none = none;
        getStyleClass().setAll("button", "sql-pick");
        setMnemonicParsing(false);
        setMinWidth(0);
        put(chosen);
        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("redis-context-menu");
        menu.setMaxHeight(320);
        for (String one : all) {
            MenuItem item = new MenuItem(one.isEmpty() ? none : one);
            item.setMnemonicParsing(false);
            item.setOnAction(event -> {
                put(one);
                then.accept(one);
            });
            menu.getItems().add(item);
        }
        setOnAction(event -> menu.show(this, Side.BOTTOM, 0, 2));
    }

    public String chosen() {
        return chosen;
    }

    public void put(String its) {
        chosen = its;
        setText((its.isEmpty() ? none : its) + "  \u25be");
        getStyleClass().remove("sql-pick-none");
        if (its.isEmpty()) {
            getStyleClass().add("sql-pick-none");
        }
    }
}
