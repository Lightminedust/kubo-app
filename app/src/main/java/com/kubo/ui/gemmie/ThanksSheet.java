package com.kubo.ui.gemmie;

import com.kubo.library.Book;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import static com.kubo.i18n.Words.t;

/**
 * The thank-you message, shown once. It holds the screen a few seconds before it can be closed, so it is read
 * rather than clicked away; the line along the bottom says how long is left.
 */
final class ThanksSheet extends VBox {

    static final int HOLD_SECONDS = 5;

    private final DoubleProperty spent = new SimpleDoubleProperty(0);
    private final Label left = new Label();
    private final Button close = new Button();
    private final Button news = new Button(t("what's new") + " ›");
    private final Timeline count;
    private boolean free;

    /**
     * @param hold    whether it holds the screen before it can be closed: on the start that shows it by itself,
     *                not when it is opened again by hand
     * @param onNews  opens what is new, from the message
     */
    ThanksSheet(String version, boolean hold, Runnable onNews, Runnable onClose) {
        getStyleClass().addAll("kcard", "thanks-sheet");
        setStyle("-k-accent: #35e0a1; -k-accent-soft: rgba(53, 224, 161, 0.12); "
                + "-k-accent-line: rgba(53, 224, 161, 0.5); -k-title: #35e0a1;");
        setPrefWidth(700);
        setMaxWidth(Region.USE_PREF_SIZE);

        HBox lockup = GemmieMark.lockup(40);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label running = new Label(version == null ? "kubo" : "kubo " + version);
        running.getStyleClass().add("book-where");
        HBox head = new HBox(14, lockup, spacer, running);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(18, 24, 16, 24));
        Region rule = new Region();
        rule.getStyleClass().add("book-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);

        String language = com.kubo.i18n.Words.language().code();
        Book.Chapter message = Book.load("thanks", language).chapters().stream().findFirst().orElse(null);
        VBox text = new VBox(13);
        text.getStyleClass().addAll("book-page", "thanks-page");
        text.setPadding(new Insets(22, 30, 24, 30));
        if (message != null) {
            int lastItem = -1;
            for (int index = 0; index < message.blocks().size(); index++) {
                if (message.blocks().get(index) instanceof Book.Item) {
                    lastItem = index;
                }
            }
            for (int index = 0; index < message.blocks().size(); index++) {
                Node node = Pages.block(message.blocks().get(index), language, text.widthProperty(), image -> { });
                if (node != null) {
                    text.getChildren().add(node);
                }
                if (index == lastItem) {
                    text.getChildren().add(links());
                }
            }
            if (lastItem < 0) {
                text.getChildren().add(links());
            }
        }
        // As tall as the message at the width it is read at, so the card is no taller than its words.
        ScrollPane scroll = new ScrollPane(text) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth() > 0 ? getViewportBounds().getWidth()
                        : ThanksSheet.this.getPrefWidth() - 2;
                return Math.ceil(text.prefHeight(inner)) + 2;
            }
        };
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().addAll("track-scroll", "kcard-scroll");
        VBox.setVgrow(scroll, Priority.SOMETIMES);

        // The time left, drawn as a line that fills, and said in seconds beside it.
        Region track = new Region();
        track.getStyleClass().add("thanks-track");
        Region fill = new Region();
        fill.getStyleClass().add("thanks-fill");
        fill.setManaged(false);
        fill.resizeRelocate(0, 0, 0, 2);
        StackPane line = new StackPane(track, fill);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(2);
        line.setPrefHeight(2);
        line.setMaxHeight(2);
        line.setMinWidth(0);
        HBox.setHgrow(line, Priority.ALWAYS);
        spent.addListener((observable, before, now) -> fill.resize(line.getWidth() * now.doubleValue(), 2));
        line.widthProperty().addListener((observable, before, now) -> fill.resize(now.doubleValue() * spent.get(), 2));
        left.getStyleClass().add("thanks-left");
        left.setMinWidth(Region.USE_PREF_SIZE);
        HBox wait = new HBox(12, line, left);
        wait.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(wait, Priority.ALWAYS);

        news.getStyleClass().add("ghost-button");
        news.setFocusTraversable(false);
        news.setMnemonicParsing(false);
        news.setOnAction(event -> {
            if (free) {
                onNews.run();
            }
        });
        close.getStyleClass().add("kprimary");
        close.setMnemonicParsing(false);
        close.setMinWidth(Region.USE_PREF_SIZE);
        close.setOnAction(event -> {
            if (free) {
                onClose.run();
            }
        });
        HBox footer = new HBox(18, wait, news, close);
        footer.getStyleClass().add("kcard-footer");
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(14, 22, 18, 24));

        getChildren().addAll(head, rule, scroll, footer);

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (free) {
                    onClose.run();
                }
                event.consume();
            }
        });

        count = new Timeline(new KeyFrame(Duration.ZERO, new KeyValue(spent, 0)),
                new KeyFrame(Duration.seconds(HOLD_SECONDS), new KeyValue(spent, 1)));
        spent.addListener((observable, before, now) -> said(now.doubleValue()));
        count.setOnFinished(event -> release());
        if (hold) {
            said(0);
            count.play();
        } else {
            release();
        }
    }

    /** The four things the message asks, as tiles to click. */
    private Node links() {
        HBox tiles = new HBox(10,
                tile("r/Gemmie", "reddit", Gemmie.REDDIT),
                tile("Gemmie", "youtube", Gemmie.YOUTUBE),
                tile("★ Kubo", "github", Gemmie.GITHUB),
                tile(t("write to us"), "mail", "mailto:" + Gemmie.EMAIL));
        tiles.setPadding(new Insets(4, 0, 6, 0));
        return tiles;
    }

    private Node tile(String title, String where, String url) {
        Label name = new Label(title);
        name.getStyleClass().add("ktile-title");
        name.setMnemonicParsing(false);
        Label line = new Label(where);
        line.getStyleClass().add("ktile-line");
        VBox tile = new VBox(3, name, line);
        tile.getStyleClass().addAll("ktile", "thanks-tile");
        tile.setPadding(new Insets(9, 12, 9, 12));
        tile.setCursor(Cursor.HAND);
        tile.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(tile, Priority.ALWAYS);
        tile.setOnMouseClicked(event -> Gemmie.open(url));
        tile.setAccessibleText(title + ", " + Gemmie.shown(url));
        com.kubo.ui.Tips.later(tile, Gemmie.shown(url));
        return tile;
    }

    private void said(double fraction) {
        if (free) {
            return;
        }
        int seconds = (int) Math.ceil(HOLD_SECONDS * (1 - fraction) - 1e-9);
        left.setText(seconds + " s");
        close.setText(t("close"));
        close.setDisable(true);
        news.setDisable(true);
    }

    private void release() {
        free = true;
        spent.set(1);
        left.setText("");
        left.setVisible(false);
        close.setText(t("close"));
        close.setDisable(false);
        news.setDisable(false);
        close.requestFocus();
    }

    boolean closable() {
        return free;
    }

    /** For the previews: the line held at that many seconds, the timer stopped. */
    void holdForPreview(double seconds) {
        count.stop();
        if (seconds >= HOLD_SECONDS) {
            release();
            return;
        }
        free = false;
        left.setVisible(true);
        spent.set(seconds / HOLD_SECONDS);
        said(seconds / HOLD_SECONDS);
    }

    void stop() {
        count.stop();
    }
}
