package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.shell.ShellCompletion.Item;
import com.kubo.shell.ShellCompletion.ItemKind;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.Consumer;

/**
 * The proposals for the word being typed, under the caret: a short list, the chosen one lit, each with what it is
 * and what it does. Arrows choose, Tab or Enter takes, Escape closes; typing on narrows it.
 */
final class CompletionBox extends VBox {

    private static final int SHOWN = 9;

    private List<Item> items = List.of();
    private int chosen;
    private int first;
    private final Consumer<Item> onTake;
    private String waiting = "";

    CompletionBox(Consumer<Item> onTake) {
        this.onTake = onTake;
        getStyleClass().add("completion-box");
        setManaged(false);
        setVisible(false);
        setFillWidth(true);
    }

    boolean showing() {
        return isVisible();
    }

    /** Proposals to show, at this place under the caret. */
    void show(List<Item> found, double x, double y) {
        items = found;
        waiting = "";
        chosen = 0;
        first = 0;
        if (found.isEmpty()) {
            hide();
            return;
        }
        build();
        place(x, y);
    }

    /** Says the proposals are being read from the server, while they are. */
    void waitFor(String what, double x, double y) {
        items = List.of();
        waiting = what;
        build();
        place(x, y);
    }

    void hide() {
        setVisible(false);
        items = List.of();
        waiting = "";
    }

    void move(int by) {
        if (items.isEmpty()) {
            return;
        }
        chosen = Math.floorMod(chosen + by, items.size());
        if (chosen < first) {
            first = chosen;
        } else if (chosen >= first + SHOWN) {
            first = chosen - SHOWN + 1;
        }
        build();
    }

    boolean take() {
        if (items.isEmpty() || !isVisible()) {
            return false;
        }
        Item item = items.get(chosen);
        hide();
        onTake.accept(item);
        return true;
    }

    private void place(double x, double y) {
        applyCss();
        double width = Math.max(260, Math.min(460, prefWidth(-1)));
        double height = prefHeight(width);
        resize(width, height);
        Region parent = getParent() instanceof Region region ? region : null;
        double room = parent == null ? Double.MAX_VALUE : parent.getWidth();
        double below = parent == null ? Double.MAX_VALUE : parent.getHeight();
        double left = Math.max(4, Math.min(x - 8, room - width - 8));
        double top = y + 2 + height > below ? Math.max(4, y - height - 22) : y + 2;
        relocate(left, top);
        setVisible(true);
        toFront();
    }

    private void build() {
        getChildren().clear();
        if (!waiting.isEmpty()) {
            Label reading = new Label(waiting);
            reading.getStyleClass().add("completion-waiting");
            getChildren().add(reading);
            return;
        }
        int last = Math.min(items.size(), first + SHOWN);
        for (int k = first; k < last; k++) {
            Item item = items.get(k);
            Label mark = new Label(sign(item));
            mark.getStyleClass().add("completion-sign");
            Worn.style(mark, "-fx-text-fill: " + KuboCard.hex(colour(item)) + ";");
            mark.setMinWidth(18);
            Label name = new Label(item.label());
            name.getStyleClass().add("completion-name");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            String hintText = item.hint().isEmpty() ? "" : item.literal() ? item.hint() : t(item.hint());
            Label hint = new Label(hintText);
            hint.getStyleClass().add("completion-hint");
            if (item.type() == ItemKind.COMMAND) {
                Worn.style(hint, "-fx-text-fill: " + KuboCard.hex(ScriptLook.colour(item.kind())) + ";");
            }
            HBox row = new HBox(6, mark, name, gap, hint);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(2, 10, 2, 6));
            row.getStyleClass().add(k == chosen ? "completion-row-chosen" : "completion-row");
            int index = k;
            row.setOnMousePressed(event -> {
                chosen = index;
                take();
                event.consume();
            });
            getChildren().add(row);
        }
        if (items.size() > SHOWN) {
            Label more = new Label((chosen + 1) + " / " + items.size());
            more.getStyleClass().add("completion-waiting");
            getChildren().add(more);
        }
    }

    private static String sign(Item item) {
        return switch (item.type()) {
            case SNIPPET -> "{}";
            case FUNCTION -> "ƒ";
            case COMMAND -> "›";
            case OPTION -> "-";
            case VERB -> "·";
            case VARIABLE -> "$";
            case FOLDER -> "/";
            case FILE -> "";
            case KEY -> ":";
            case VALUE -> "=";
            case NAME -> "›";
        };
    }

    private static Color colour(Item item) {
        return switch (item.type()) {
            case SNIPPET -> KuboCard.VIOLET;
            case FUNCTION -> KuboCard.CYAN;
            case COMMAND -> ScriptLook.colour(item.kind());
            case OPTION, VERB -> KuboCard.GREY;
            case VARIABLE -> KuboCard.AMBER;
            case FOLDER, FILE -> ScriptLook.PATH;
            case KEY -> KuboCard.GREY;
            case VALUE -> KuboCard.CYAN;
            case NAME -> KuboCard.AMBER;
        };
    }
}
