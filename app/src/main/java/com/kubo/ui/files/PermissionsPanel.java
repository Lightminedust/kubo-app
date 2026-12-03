package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.PermissionMode.Right;
import com.kubo.model.files.PermissionMode.Who;
import com.kubo.model.files.RemoteEntry;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shows and edits a mode three ways that stay in step: a grid of rights, the digits chmod takes and the letters
 * ls prints.
 */
final class PermissionsPanel extends VBox {

    private static final Map<Who, String> CLASS_STYLE = Map.of(
            Who.OWNER, "owner", Who.GROUP, "group", Who.OTHERS, "others");

    private final RemoteEntry target;
    private final PermissionMode original;
    private PermissionMode mode;
    private boolean updating;

    private final Label octal = label("", "perm-octal");
    private final Map<Who, Label> letters = new EnumMap<>(Who.class);
    private final Map<Who, Label> digits = new EnumMap<>(Who.class);
    private final Map<Who, Map<Right, ToggleButton>> cells = new EnumMap<>(Who.class);
    private final TextField octalField = new TextField();
    private final Button apply = new Button();
    private final Button back = new Button(t("back"));
    private final Label status = label("", "card-problem");

    private Consumer<PermissionMode> onApply = mode -> {
    };
    private Runnable onBack = () -> {
    };

    /**
     * @param lockReason why the mode can only be read, or null when it can be changed
     */
    PermissionsPanel(RemoteEntry target, PermissionMode mode, String lockReason) {
        this.target = target;
        this.original = mode;
        this.mode = mode;
        boolean editable = lockReason == null;
        setSpacing(12);

        Label name = label(target.path().equals("/") ? "/" : target.name(), "card-title");
        name.setWrapText(true);
        Label owners = label(t("owner {0}  ·  group {1}", target.owner(), target.group()), "mono-muted");
        VBox title = new VBox(3, owners);

        Label type = label(typeLetter(target), "perm-letters");
        type.getStyleClass().add("perm-type");
        HBox letterRow = new HBox(type);
        for (Who who : Who.values()) {
            Label group = label("", "perm-letters");
            group.getStyleClass().add("perm-" + CLASS_STYLE.get(who));
            letters.put(who, group);
            letterRow.getChildren().add(group);
            HBox.setMargin(group, new Insets(0, 0, 0, 5));
        }
        letterRow.setAlignment(Pos.BASELINE_LEFT);
        HBox readout = new HBox(18, octal, letterRow);
        readout.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = buildGrid(editable);

        octalField.getStyleClass().add("card-field");
        octalField.setPrefColumnCount(4);
        octalField.setMaxWidth(70);
        octalField.setDisable(!editable);
        octalField.textProperty().addListener((observable, previous, text) -> {
            if (!updating) {
                PermissionMode.parseOctal(text).ifPresent(parsed -> setMode(parsed, false));
            }
        });
        HBox typed = new HBox(12, label(t("octal"), "metric-label"), octalField);
        typed.setAlignment(Pos.CENTER_LEFT);

        List<Node> controls = new ArrayList<>(List.of(readout, grid, typed));
        String special = specialNote(mode);
        if (!special.isEmpty()) {
            Label note = label(special, "card-note");
            note.setWrapText(true);
            note.setMinHeight(Region.USE_PREF_SIZE);
            controls.add(note);
        }
        if (!editable) {
            Label lock = label(lockReason, "card-problem");
            lock.setWrapText(true);
            lock.setMinHeight(Region.USE_PREF_SIZE);
            controls.add(lock);
        }

        apply.getStyleClass().addAll("primary-button", "compact-button");
        apply.setVisible(editable);
        apply.setManaged(editable);
        apply.setOnAction(event -> onApply.accept(this.mode));
        back.getStyleClass().add("ghost-button");
        back.setOnAction(event -> onBack.run());
        HBox buttons = new HBox(18, apply, back);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(buttons, new Insets(6, 0, 0, 0));
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        controls.add(buttons);
        controls.add(status);

        VBox left = new VBox(12);
        left.getChildren().setAll(controls);
        left.setPrefWidth(318);
        left.setMinWidth(318);
        getChildren().setAll(title, left);

        setMode(mode, true);
    }

    void setOnApply(Consumer<PermissionMode> onApply) {
        this.onApply = onApply;
    }

    void setOnBack(Runnable onBack) {
        this.onBack = onBack;
    }

    void working(String text) {
        status.getStyleClass().setAll("label", "card-note");
        status.setText(text);
        apply.setDisable(true);
        back.setDisable(true);
    }

    void failed(String problem) {
        status.getStyleClass().setAll("label", "card-problem");
        status.setText(problem);
        apply.setDisable(mode.equals(original));
        back.setDisable(false);
    }

    PermissionMode mode() {
        return mode;
    }

    /**
     * Changes the rights shown, for previews.
     */
    void setMode(PermissionMode next) {
        setMode(next, true);
    }

    private void setMode(PermissionMode next, boolean fromOutsideField) {
        updating = true;
        mode = next;
        octal.setText(next.octal());
        String symbolic = next.symbolic();
        for (Who who : Who.values()) {
            int start = who.ordinal() * 3;
            letters.get(who).setText(symbolic.substring(start, start + 3));
            digits.get(who).setText(String.valueOf(next.digit(who)));
            for (Right right : Right.values()) {
                ToggleButton cell = cells.get(who).get(right);
                boolean granted = next.has(who, right);
                cell.setSelected(granted);
                cell.setText(granted ? String.valueOf(right.letter()) : "-");
            }
        }
        if (fromOutsideField) {
            octalField.setText(next.octal());
        }
        apply.setText(next.equals(original) ? t("no change") : t("apply {0}", next.octal()));
        apply.setDisable(next.equals(original));
        updating = false;
    }

    private GridPane buildGrid(boolean editable) {
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        Right[] rights = Right.values();
        for (int column = 0; column < rights.length; column++) {
            Right right = rights[column];
            Label head = label(t(right.name()) + (com.kubo.i18n.Words.french() ? "\n" : "  ")
                    + right.letter() + " " + right.value(), "metric-label");
            head.setMinWidth(Region.USE_PREF_SIZE);
            head.setMinHeight(Region.USE_PREF_SIZE);
            grid.add(head, column + 1, 0);
        }
        grid.add(label("=", "metric-label"), 4, 0);

        int row = 1;
        for (Who who : Who.values()) {
            String owner = switch (who) {
                case OWNER -> target.owner();
                case GROUP -> target.group();
                case OTHERS -> t("everyone else");
            };
            Label name = label(t(who.name()), "metric-label");
            Label detail = label(owner, "mono-muted");
            VBox caption = new VBox(0, name, detail);
            caption.setMinWidth(92);
            grid.add(caption, 0, row);

            Map<Right, ToggleButton> byRight = new EnumMap<>(Right.class);
            for (int column = 0; column < rights.length; column++) {
                Right right = rights[column];
                ToggleButton cell = new ToggleButton("-");
                cell.getStyleClass().addAll("perm-cell", "perm-cell-" + CLASS_STYLE.get(who));
                cell.setDisable(!editable);
                cell.setFocusTraversable(false);
                cell.selectedProperty().addListener((observable, previous, selected) -> {
                    if (!updating) {
                        setMode(mode.with(who, right, selected), true);
                    }
                });
                byRight.put(right, cell);
                grid.add(cell, column + 1, row);
            }
            cells.put(who, byRight);
            Label digit = label("", "perm-digit");
            digit.getStyleClass().add("perm-" + CLASS_STYLE.get(who));
            digits.put(who, digit);
            grid.add(digit, 4, row);
            row++;
        }
        return grid;
    }

    private String specialNote(PermissionMode mode) {
        List<String> bits = new ArrayList<>();
        if (mode.hasSpecial(PermissionMode.SETUID)) {
            bits.add("setuid");
        }
        if (mode.hasSpecial(PermissionMode.SETGID)) {
            bits.add("setgid");
        }
        if (mode.hasSpecial(PermissionMode.STICKY)) {
            bits.add("sticky");
        }
        return bits.isEmpty() ? "" : String.join("  ·  ", bits) + "  ·  " + t("kept as is");
    }

    private static String typeLetter(RemoteEntry entry) {
        return switch (entry.type()) {
            case DIRECTORY -> "d";
            case LINK -> "l";
            case FILE -> "-";
            case OTHER -> entry.permissions().isEmpty() ? "?" : entry.permissions().substring(0, 1);
        };
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }
}
