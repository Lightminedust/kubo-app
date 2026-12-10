package com.kubo.ui.connection;

import com.kubo.platform.Host;
import com.kubo.update.BuildInfo;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import static com.kubo.i18n.Words.t;

/**
 * What this program is and who made it, read out the way fastfetch reads out a machine: the mark on the
 * left, one fact per line on the right, every value on the same column, and the palette underneath.
 *
 * <p>With the cards about Kubo and its studio (com.kubo.ui.gemmie), it is the only place in Kubo that points outside
 * it. Every link here is handed to this computer's browser; none of them is fetched by Kubo.
 */
final class StudioPanel extends VBox {

    private static final String EMAIL = "nellawassi@gmail.com";

    private final Label note = new Label();
    private final PauseTransition feedback = new PauseTransition(Duration.seconds(5));
    private final Button updates = link(t("check now"), "");
    private Runnable onLanguage = () -> { };
    private Runnable onStudio = () -> { };
    private int row;

    /** What the studio's line opens: the card about Gemmie. */
    void setOnStudio(Runnable open) {
        onStudio = open == null ? () -> { } : open;
    }

    /** What to do once another language is picked: build the screen again, in it. */
    void setOnLanguage(Runnable then) {
        onLanguage = then == null ? () -> { } : then;
    }

    void setOnCheckUpdates(Runnable check) {
        updates.setDisable(false);
        updates.setOnAction(event -> check.run());
    }

    StudioPanel() {
        getStyleClass().add("fetch");
        setSpacing(14);

        Label mark = new Label("K_");
        mark.getStyleClass().add("fetch-mark");
        mark.setMinWidth(Region.USE_PREF_SIZE);

        GridPane facts = new GridPane();
        facts.setHgap(16);
        facts.setVgap(4);
        ColumnConstraints keys = new ColumnConstraints();
        keys.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        facts.getColumnConstraints().addAll(keys, values);

        fact(facts, "kubo", text(version()));
        fact(facts, "site", open("kubo.gemmi-e.com", "https://kubo.gemmi-e.com"));
        fact(facts, "source", open("github.com/Lightminedust/kubo-app", "https://github.com/Lightminedust/kubo-app"));
        fact(facts, t("issues"), open(t("report a bug"), "https://github.com/Lightminedust/kubo-app/issues/new"));
        fact(facts, "mail", mail());
        updates.setDisable(true);
        fact(facts, t("updates"), updates);
        fact(facts, t("language"), languages());
        HBox.setHgrow(facts, Priority.ALWAYS);

        HBox block = new HBox(22, mark, facts);
        block.setAlignment(Pos.TOP_LEFT);

        note.getStyleClass().add("fetch-note");
        note.setWrapText(true);
        note.setVisible(false);
        note.setManaged(false);
        feedback.setOnFinished(event -> {
            note.setVisible(false);
            note.setManaged(false);
        });
        getChildren().addAll(block, studio(), note);
    }

    /**
     * Who makes Kubo, on one line under the facts: the studio's sign, its name, and the way to the card about it.
     * Small on purpose: the screen is for connecting.
     */
    private javafx.scene.Node studio() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        javafx.scene.layout.StackPane sign = com.kubo.ui.gemmie.GemmieMark.square(30);
        javafx.scene.text.TextFlow name = com.kubo.ui.gemmie.GemmieMark.word(13);
        Label kind = new Label(t("made by an independent studio"));
        kind.getStyleClass().add("home-muted");
        kind.setMinWidth(0);
        VBox names = new VBox(2, name, kind);
        names.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button about = link(t("about Gemmie") + " ›", "");
        about.setOnAction(event -> onStudio.run());
        about.setMinWidth(Region.USE_PREF_SIZE);
        HBox line = new HBox(12, sign, names, gap, about);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("studio-line");
        line.setCursor(javafx.scene.Cursor.HAND);
        line.setOnMouseClicked(event -> onStudio.run());
        return new VBox(12, rule, line);
    }

    private static String version() {
        try {
            BuildInfo build = BuildInfo.current();
            return build.version() + " · " + build.kind().label().toLowerCase(java.util.Locale.ROOT);
        } catch (RuntimeException unknown) {
            return t("development build");
        }
    }

    private void fact(GridPane grid, String key, javafx.scene.Node value) {
        Label label = new Label(key);
        label.getStyleClass().add("fetch-key");
        grid.add(label, 0, row);
        grid.add(value, 1, row++);
    }

    private static Label text(String value) {
        Label label = new Label(value);
        label.getStyleClass().add("fetch-value");
        label.setMinWidth(0);
        return label;
    }

    private Button open(String text, String url) {
        Button button = link(text, url);
        button.setOnAction(event -> {
            try {
                Host.openLink(url);
            } catch (java.io.IOException | RuntimeException unavailable) {
                copy(url, t("link copied"));
            }
        });
        return button;
    }

    private Button mail() {
        Button button = link(EMAIL, "mailto:" + EMAIL);
        button.setOnAction(event -> {
            try {
                java.awt.Desktop.getDesktop().mail(java.net.URI.create("mailto:" + EMAIL));
            } catch (java.io.IOException | RuntimeException unavailable) {
                copy(EMAIL, t("address copied"));
            }
        });
        return button;
    }

    /**
     * Each language by its own name, the one spoken now marked. Picking another builds the screen again in it; the
     * screens opened afterwards speak it too.
     */
    private HBox languages() {
        HBox row = new HBox(14);
        for (com.kubo.i18n.Words.Language language : com.kubo.i18n.Words.Language.values()) {
            boolean spoken = language == com.kubo.i18n.Words.language();
            Button choice = new Button((spoken ? "● " : "") + language.nativeName());
            choice.getStyleClass().add("fetch-link");
            choice.setFocusTraversable(false);
            choice.setDisable(spoken);
            choice.setOnAction(event -> {
                com.kubo.i18n.Words.choose(language);
                onLanguage.run();
            });
            row.getChildren().add(choice);
        }
        return row;
    }

    private static Button link(String text, String destination) {
        Button button = new Button(text);
        button.getStyleClass().add("fetch-link");
        button.setFocusTraversable(false);
        if (!destination.isBlank()) {
            button.setTooltip(new Tooltip(destination));
        }
        button.setAccessibleText(text + ", " + destination);
        return button;
    }

    private void copy(String value, String message) {
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        boolean copied = Clipboard.getSystemClipboard().setContent(content);
        note.setText(copied ? message : value);
        note.setVisible(true);
        note.setManaged(true);
        feedback.playFromStart();
    }
}
