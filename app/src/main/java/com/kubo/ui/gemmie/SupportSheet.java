package com.kubo.ui.gemmie;

import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import static com.kubo.i18n.Words.t;

/**
 * Every way to reach the studio or to help it, in one card, so the screen under it keeps none of them: where to
 * talk, how to help Kubo grow, and what to read.
 */
final class SupportSheet {

    private static final Color GREEN = Color.web("#35e0a1");

    private SupportSheet() {
    }

    /**
     * @param onLibrary opens the library
     * @param onNews    opens what is new
     * @param onThanks  opens the message again
     * @param onStudio  opens the card about the studio
     */
    static KuboCard card(Runnable onLibrary, Runnable onNews, Runnable onThanks, Runnable onStudio, Runnable onClose) {
        KuboCard card = new KuboCard(com.kubo.ui.Glyph.Kind.MAIL, GREEN, t("help and support"), "", onClose);
        card.setMark("gemmie/");
        card.setPrefWidth(640);

        VBox talk = new VBox(6,
                row("r/", "r/Gemmie", Gemmie.shown(Gemmie.REDDIT), t("open"), () -> Gemmie.open(Gemmie.REDDIT)),
                row("▶", "Gemmie", Gemmie.shown(Gemmie.YOUTUBE), t("open"), () -> Gemmie.open(Gemmie.YOUTUBE)),
                row("@", Gemmie.EMAIL, t("ideas, questions"), t("write"),
                        () -> Gemmie.open("mailto:" + Gemmie.EMAIL)),
                row("!", t("a bug"), Gemmie.shown(Gemmie.ISSUES), t("report"), () -> Gemmie.open(Gemmie.ISSUES)));
        card.section(t("talk to us"), talk);

        Label copied = new Label();
        copied.getStyleClass().add("kstatus-done");
        copied.setVisible(false);
        copied.setManaged(false);
        VBox grow = new VBox(6,
                row("★", t("a star for Kubo"), Gemmie.shown(Gemmie.GITHUB), t("open"),
                        () -> Gemmie.open(Gemmie.GITHUB)),
                row("⇪", t("share Kubo"), Gemmie.shown(Gemmie.KUBO_SITE), t("copy link"), () -> {
                    boolean done = Gemmie.copy(Gemmie.KUBO_SITE);
                    copied.setText(done ? "[  OK  ]  " + t("link copied") : Gemmie.KUBO_SITE);
                    copied.setVisible(true);
                    copied.setManaged(true);
                }),
                row("G/", "Gemmie", Gemmie.shown(Gemmie.CONTACT), t("about"), onStudio),
                copied);
        card.section(t("help it grow"), grow);

        HBox read = new HBox(10,
                tile(t("library"), t("how Kubo works"), onLibrary),
                tile(t("what's new"), t("each version"), onNews),
                tile(t("the message"), t("read it again"), onThanks));
        card.section(t("read"), read);
        return card;
    }

    /** One way out: its sign, its name and address, and the one button that takes it. */
    private static Node row(String sign, String name, String address, String verb, Runnable action) {
        Label glyph = new Label(sign);
        glyph.getStyleClass().add("support-sign");
        glyph.setMinSize(30, 30);
        glyph.setPrefSize(30, 30);
        glyph.setMaxSize(30, 30);
        glyph.setAlignment(Pos.CENTER);
        glyph.setMnemonicParsing(false);
        StackPane signBox = new StackPane(glyph);
        Label title = KuboCard.mono(name);
        title.setMinWidth(0);
        Label where = new Label(address);
        where.getStyleClass().add("support-address");
        where.setMinWidth(0);
        where.setMnemonicParsing(false);
        VBox names = new VBox(2, title, where);
        names.setMinWidth(0);
        HBox.setHgrow(names, Priority.ALWAYS);
        Button button = KuboCard.small(verb, action);
        button.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(12, signBox, names, button);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("support-row");
        row.setPadding(new Insets(6, 10, 6, 8));
        return row;
    }

    private static Node tile(String title, String line, Runnable action) {
        Label name = new Label(title);
        name.getStyleClass().add("ktile-title");
        name.setMnemonicParsing(false);
        Label under = new Label(line);
        under.getStyleClass().add("ktile-line");
        VBox tile = new VBox(3, name, under);
        tile.getStyleClass().add("ktile");
        tile.setPadding(new Insets(9, 12, 9, 12));
        tile.setCursor(javafx.scene.Cursor.HAND);
        tile.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(tile, Priority.ALWAYS);
        tile.setOnMouseClicked(event -> action.run());
        return tile;
    }
}
