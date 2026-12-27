package com.kubo.ui;

import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What one window holds, by name, at the start of its bar: each database server of the databases window; docker,
 * kubernetes and the virtual machines of the containers window. The one shown is lit, a click shows another in its
 * place. With a single one its name stands alone, as on any screen.
 *
 * <p>Every screen of the window has a bar of its own, so each takes its own {@link #row}; they all follow this.
 */
public final class Doors {

    /** @param note what it is when its name does not say, such as "postgres" for a container; may be empty */
    public record Door(String key, String name, String note) {
    }

    private static final int MOST = 5;

    private final Consumer<String> onOpen;
    private final List<WeakReference<HBox>> rows = new ArrayList<>();
    private List<Door> doors = List.of();
    private String open = "";
    /** What the search got no answer about, and why; empty when everything answered. */
    private String unread = "";
    private String why = "";
    private Runnable again = () -> { };

    /** @param onOpen told the key of the one clicked, never the one already shown */
    public Doors(Consumer<String> onOpen) {
        this.onOpen = onOpen;
    }

    public void show(List<Door> doors, String open) {
        this.doors = List.copyOf(doors);
        this.open = open == null ? "" : open;
        drawAll();
    }

    /**
     * Says after the names what was not read: a door missing from the row would pass for something the server does
     * not have.
     *
     * @param unread in a word or two, or empty once everything answered
     * @param again  looks for it again, on a click
     */
    public void unread(String unread, String why, Runnable again) {
        this.unread = unread;
        this.why = why == null ? "" : why;
        this.again = again;
        drawAll();
    }

    private void drawAll() {
        rows.removeIf(row -> row.get() == null);
        rows.forEach(row -> {
            HBox kept = row.get();
            if (kept != null) {
                draw(kept);
            }
        });
    }

    public List<Door> all() {
        return doors;
    }

    public String open() {
        return open;
    }

    /** The names, to put at the start of a screen's bar. */
    public HBox row() {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(Region.USE_PREF_SIZE);
        rows.add(new WeakReference<>(row));
        draw(row);
        return row;
    }

    private void draw(HBox row) {
        row.getChildren().clear();
        if (doors.size() == 1) {
            Label only = new Label(doors.get(0).name());
            only.getStyleClass().add("term-window");
            row.getChildren().add(only);
            drawUnread(row);
            return;
        }
        // Past a handful the bar has no room left: the rest is one click away, and the one shown is always in sight.
        List<Door> near = doors;
        if (doors.size() > MOST) {
            near = new ArrayList<>(doors.subList(0, MOST - 1));
            Door shown = doors.stream().filter(door -> door.key().equals(open)).findFirst().orElse(doors.get(MOST - 1));
            near.add(near.contains(shown) ? doors.get(MOST - 1) : shown);
        }
        for (Door door : near) {
            Button name = new Button(door.name());
            name.getStyleClass().add("door");
            name.setFocusTraversable(false);
            name.setMnemonicParsing(false);
            if (door.key().equals(open)) {
                name.getStyleClass().add("door-open");
            } else {
                name.setOnAction(event -> onOpen.accept(door.key()));
            }
            if (!door.note().isEmpty()) {
                Tips.later(name, door.note());
            }
            row.getChildren().add(name);
        }
        if (near.size() < doors.size()) {
            List<Door> shown = near;
            List<Door> others = doors.stream().filter(door -> !shown.contains(door)).toList();
            Button more = new Button("+" + others.size());
            more.getStyleClass().add("door");
            more.setFocusTraversable(false);
            more.setOnAction(event -> {
                ContextMenu menu = new ContextMenu();
                for (Door door : others) {
                    MenuItem item = new MenuItem(door.note().isEmpty() ? door.name() : door.name() + "   " + door.note());
                    item.setMnemonicParsing(false);
                    item.setOnAction(chosen -> onOpen.accept(door.key()));
                    menu.getItems().add(item);
                }
                menu.show(more, Side.BOTTOM, 0, 4);
            });
            row.getChildren().add(more);
        }
        drawUnread(row);
    }

    private void drawUnread(HBox row) {
        if (unread.isEmpty()) {
            return;
        }
        Button missing = new Button(unread);
        missing.getStyleClass().addAll("door", "door-unread");
        missing.setFocusTraversable(false);
        missing.setMnemonicParsing(false);
        missing.setOnAction(event -> again.run());
        if (!why.isEmpty()) {
            Tips.later(missing, why);
        }
        row.getChildren().add(missing);
    }
}
