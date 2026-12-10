package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.shell.ShellRecipes;
import com.kubo.shell.ShellRecipes.Field;
import com.kubo.shell.ShellRecipes.Recipe;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The script's own blocks, its steps as written, a click away from their lines; then what it should do next,
 * asked in a few fields: the block comes out written right, quoted, and goes where it belongs, the settings at
 * the top, the work under the caret.
 */
final class ScriptBlocks extends VBox {

    private final ScriptPanel.Host host;
    private final String fileName;
    private String interpreter = "bash";
    private String open = "";
    private final ScriptStepsView steps;
    private final VBox stepsBox;

    ScriptBlocks(ScriptPanel.Host host, String path, ScriptStepsView steps) {
        this.host = host;
        this.fileName = path.substring(path.lastIndexOf('/') + 1);
        this.steps = steps;
        stepsBox = new VBox(section(t("its steps")), steps);
        setSpacing(4);
        setPadding(new Insets(4, 16, 18, 16));
        rebuild();
        stepsShown();
    }

    /** The steps section shows when the script has steps. */
    void stepsShown() {
        stepsBox.setVisible(!steps.isEmpty());
        stepsBox.setManaged(!steps.isEmpty());
    }

    void setInterpreter(String interpreter) {
        if (!interpreter.equals(this.interpreter)) {
            this.interpreter = interpreter;
            rebuild();
        }
    }

    /** Opens one block's fields, for previews. */
    void openBlock(String id) {
        open = id;
        rebuild();
    }

    private void rebuild() {
        getChildren().setAll(stepsBox);
        boolean topShown = false;
        boolean workShown = false;
        for (Recipe recipe : ShellRecipes.all(interpreter, fileName)) {
            if (recipe.top() && !topShown) {
                getChildren().add(section(t("at the top")));
                topShown = true;
            } else if (!recipe.top() && !workShown) {
                getChildren().add(section(t("the work")));
                workShown = true;
            }
            getChildren().add(recipe.id().equals(open) ? opened(recipe) : row(recipe));
        }
    }

    private Label section(String title) {
        Label head = new Label(title.toUpperCase(Locale.ROOT));
        head.getStyleClass().add("script-section");
        VBox.setMargin(head, new Insets(10, 0, 4, 0));
        return head;
    }

    private HBox row(Recipe recipe) {
        HBox row = new HBox(10, Glyph.of(ScriptLook.glyph(recipe.kind()), 12, ScriptLook.colour(recipe.kind())),
                ScriptPanel.lineLabel(t(recipe.title())));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("script-recipe", "script-link");
        row.setOnMouseClicked(event -> {
            open = recipe.id();
            rebuild();
        });
        return row;
    }

    private VBox opened(Recipe recipe) {
        Label title = ScriptPanel.lineLabel(t(recipe.title()));
        title.getStyleClass().add("script-strong");
        HBox head = new HBox(10, Glyph.of(ScriptLook.glyph(recipe.kind()), 12, ScriptLook.colour(recipe.kind())),
                title);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("script-link");
        head.setOnMouseClicked(event -> {
            open = "";
            rebuild();
        });
        VBox box = new VBox(8, head);
        Map<String, TextField> fields = new LinkedHashMap<>();
        Label preview = ScriptPanel.lineLabel(recipe.text());
        preview.getStyleClass().add("script-command");
        preview.setWrapText(true);
        preview.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        preview.setMaxWidth(Double.MAX_VALUE);
        for (Field field : recipe.fields()) {
            TextField input = new TextField(field.value());
            input.getStyleClass().add("script-field");
            HBox.setHgrow(input, Priority.ALWAYS);
            Label name = ScriptPanel.quiet(t(field.label()));
            name.setMinWidth(96);
            name.setPrefWidth(96);
            HBox line = new HBox(8, name, input);
            line.setAlignment(Pos.CENTER_LEFT);
            fields.put(field.key(), input);
            input.textProperty().addListener((observable, before, now) -> preview.setText(recipe.text(values(fields))));
            box.getChildren().add(line);
        }
        box.getChildren().add(preview);
        box.getChildren().add(KuboCard.small(recipe.top() ? t("put at the top") : t("put under the caret"), () -> {
            String text = host.text();
            int at = ShellRecipes.placeOf(recipe, text, host.caret());
            String changed = ShellRecipes.insert(text, at, recipe.text(values(fields)));
            host.replace(at, at, changed.substring(at, at + changed.length() - text.length()));
            host.goToLine(lineOf(changed, at) + (changed.startsWith("\n", at) ? 1 : 0));
            open = "";
            rebuild();
        }));
        box.getStyleClass().add("script-block");
        return box;
    }

    private static Map<String, String> values(Map<String, TextField> fields) {
        Map<String, String> values = new LinkedHashMap<>();
        fields.forEach((key, input) -> values.put(key, input.getText()));
        return values;
    }

    private static int lineOf(String text, int at) {
        int line = 1;
        for (int k = 0; k < at && k < text.length(); k++) {
            if (text.charAt(k) == '\n') {
                line++;
            }
        }
        return line;
    }
}
