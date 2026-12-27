package com.kubo.ui.gemmie;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.SheetBar;
import com.kubo.ui.Tips;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** The studio behind Kubo and every way to it, in one window: talk to it, help it, read, start a project with it. */
final class GemmieSheet extends VBox {

    private static final double WIDE = 960;

    GemmieSheet(String version, Runnable onLibrary, Runnable onNews, Runnable onThanks, Runnable onClose) {
        getStyleClass().addAll("kcard", "gemmie-sheet");
        GemmieMap map = GemmieMap.whole(version, onLibrary, onNews, onThanks);
        Button start = new Button(t("start a project") + " ›");
        start.getStyleClass().add("kprimary");
        start.setMnemonicParsing(false);
        start.setMinWidth(Region.USE_PREF_SIZE);
        start.setOnAction(event -> Gemmie.open(Gemmie.CONTACT));
        Tips.later(start, Gemmie.shown(Gemmie.CONTACT));
        StackPane body = new StackPane(map, start);
        StackPane.setAlignment(start, Pos.TOP_LEFT);
        StackPane.setMargin(start, new Insets(GemmieMap.studioTall() + 14, 0, 0, 4));
        body.setPadding(new Insets(20, 26, 22, 26));
        body.setMinHeight(0);
        body.setPrefHeight(map.content(WIDE) + 42);
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(new SheetBar("gemmie/", t("help and support"), onClose), body);
        setPrefWidth(WIDE);
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });
    }
}
