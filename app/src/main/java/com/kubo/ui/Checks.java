package com.kubo.ui;

import com.kubo.ui.look.Worn;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Things that are each taken or left, the way a terminal lists them: [x] for one that is taken, [ ] for one that is not. */
public final class Checks<T> extends FlowPane {

    /**
     * @param after what else is to be said of it, empty for nothing, in the colour of {@code ink}
     */
    public record Check<T>(T value, String name, String after, Color ink) {
    }

    private static final String ON = "[x]";
    private static final String OFF = "[ ]";

    private final Map<T, Button> buttons = new LinkedHashMap<>();
    private final Map<T, Label> boxes = new LinkedHashMap<>();
    private final Set<T> on = new LinkedHashSet<>();

    /** @param onChange told each time one is taken or left */
    public Checks(List<Check<T>> all, Collection<T> on, Runnable onChange) {
        super(18, 4);
        this.on.addAll(on);
        for (Check<T> check : all) {
            Label box = new Label();
            box.getStyleClass().add("kcheck-box");
            Label name = new Label(check.name());
            name.getStyleClass().add("kcheck-name");
            HBox line = new HBox(7, box, name);
            if (!check.after().isEmpty()) {
                Label after = new Label(check.after());
                after.getStyleClass().add("kcheck-after");
                Worn.style(after, "-fx-text-fill: " + KuboCard.hex(check.ink()) + ";");
                line.getChildren().add(after);
            }
            Button button = new Button();
            button.setGraphic(line);
            button.getStyleClass().add("kcheck");
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setAccessibleText(check.name());
            button.setOnAction(event -> {
                if (!this.on.remove(check.value())) {
                    this.on.add(check.value());
                }
                paint();
                onChange.run();
            });
            buttons.put(check.value(), button);
            boxes.put(check.value(), box);
            getChildren().add(button);
        }
        paint();
    }

    /** Those that are taken, in the order they are shown. */
    public List<T> on() {
        return buttons.keySet().stream().filter(on::contains).toList();
    }

    public boolean isOn(T value) {
        return on.contains(value);
    }

    /** Takes it or leaves it without telling anybody. */
    public void set(T value, boolean taken) {
        if (taken) {
            on.add(value);
        } else {
            on.remove(value);
        }
        paint();
    }

    /** What is not to be chosen now, for something else decides it. */
    public void lock(T value, boolean locked) {
        buttons.get(value).setDisable(locked);
    }

    private void paint() {
        boxes.forEach((value, box) -> {
            boolean taken = on.contains(value);
            box.setText(taken ? ON : OFF);
            buttons.get(value).getStyleClass().remove("kcheck-on");
            if (taken) {
                buttons.get(value).getStyleClass().add("kcheck-on");
            }
        });
    }
}
