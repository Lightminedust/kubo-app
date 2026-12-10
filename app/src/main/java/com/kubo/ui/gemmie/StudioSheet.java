package com.kubo.ui.gemmie;

import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import static com.kubo.i18n.Words.t;

/**
 * The studio behind Kubo, read out the way the about tile reads out Kubo: its sign, then one fact a line. The one
 * button leads to the studio's own page, where a project starts.
 */
final class StudioSheet {

    private static final Color GREEN = Color.web("#35e0a1");

    private StudioSheet() {
    }

    static KuboCard card(Runnable onSupport, Runnable onClose) {
        KuboCard card = new KuboCard(com.kubo.ui.Glyph.Kind.PEOPLE, GREEN, t("about Gemmie"), "", onClose);
        card.setMark("gemmie/");
        card.setPrefWidth(620);

        HBox lockup = GemmieMark.lockup(56);
        Label motto = new Label(t("The studio is me."));
        motto.getStyleClass().add("studio-motto");
        motto.setWrapText(true);
        motto.setMinHeight(Region.USE_PREF_SIZE);
        VBox top = new VBox(14, lockup, motto);
        top.setPadding(new Insets(2, 0, 4, 0));
        card.add(top);

        GridPane facts = new GridPane();
        facts.setHgap(18);
        facts.setVgap(6);
        ColumnConstraints keys = new ColumnConstraints();
        keys.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        values.setMinWidth(0);
        facts.getColumnConstraints().addAll(keys, values);
        int row = 0;
        row = fact(facts, row, t("studio"), text(t("digital architecture studio")));
        row = fact(facts, row, t("run by"), text(t("one developer, in Kigali")));
        row = fact(facts, row, t("builds"), text(t("web and mobile apps, APIs, Linux servers, AI")));
        row = fact(facts, row, com.kubo.i18n.Words.context("studio", "made"), text("Kubo"));
        row = fact(facts, row, t("answers"), text(t("within 24 hours")));
        row = fact(facts, row, "site", link(Gemmie.STUDIO));
        fact(facts, row, "kubo", link(Gemmie.KUBO_SITE));
        card.section(t("the studio"), facts);

        card.secondary(t("help and support"), onSupport);
        card.primary(t("start a project") + " ›", () -> Gemmie.open(Gemmie.CONTACT));
        return card;
    }

    private static int fact(GridPane grid, int row, String key, Node value) {
        Label label = new Label(key);
        label.getStyleClass().add("studio-key");
        label.setMinWidth(Region.USE_PREF_SIZE);
        grid.add(label, 0, row);
        grid.add(value, 1, row);
        return row + 1;
    }

    private static Label text(String value) {
        Label label = new Label(value);
        label.getStyleClass().add("studio-value");
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private static Node link(String url) {
        javafx.scene.control.Button button = new javafx.scene.control.Button(Gemmie.shown(url));
        button.getStyleClass().add("fetch-link");
        button.setFocusTraversable(false);
        button.setMnemonicParsing(false);
        button.setOnAction(event -> Gemmie.open(url));
        HBox box = new HBox(button);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
}
