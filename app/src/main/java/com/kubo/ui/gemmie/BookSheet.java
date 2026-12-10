package com.kubo.ui.gemmie;

import com.kubo.library.Book;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

import static com.kubo.i18n.Words.t;

/**
 * A book of Kubo's over the screen: its chapters down the left, the one picked on the right. The library and the
 * news are both read in it.
 */
final class BookSheet extends VBox {

    private final Book book;
    private final String language;
    private final List<HBox> entries = new ArrayList<>();
    private final VBox column = new VBox(18);
    private final ScrollPane reading = new ScrollPane(column);
    private final StackPane stage = new StackPane();
    private final StackPane zoomed = new StackPane();
    private final Label where = new Label();
    private final String newest;
    private int open = -1;

    /**
     * @param newest  the id of a chapter to mark as the one running now, such as this version in the news, or null
     */
    BookSheet(String mark, String title, Book book, String language, String newest, Runnable onClose) {
        this.book = book;
        this.language = language;
        this.newest = newest;
        getStyleClass().addAll("kcard", "book-sheet");
        setStyle("-k-accent: #35e0a1; -k-accent-soft: rgba(53, 224, 161, 0.12); "
                + "-k-accent-line: rgba(53, 224, 161, 0.5); -k-title: #35e0a1;");

        Label block = new Label(mark);
        block.getStyleClass().add("kcard-mark");
        block.setMinWidth(Region.USE_PREF_SIZE);
        Label name = new Label(title);
        name.getStyleClass().add("kcard-title");
        name.setMnemonicParsing(false);
        where.getStyleClass().add("book-where");
        where.setMinWidth(0);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button("×");
        close.getStyleClass().add("kcard-close");
        close.setFocusTraversable(false);
        close.setOnAction(event -> onClose.run());
        HBox head = new HBox(12, block, name, where, spacer, close);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(14, 16, 12, 22));
        Region rule = new Region();
        rule.getStyleClass().add("book-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);

        VBox menu = new VBox(2);
        menu.getStyleClass().add("book-menu");
        int number = 1;
        for (Book.Chapter chapter : book.chapters()) {
            int index = number - 1;
            HBox entry = entry(number++, chapter);
            entry.setOnMouseClicked(event -> show(index));
            entries.add(entry);
            menu.getChildren().add(entry);
        }
        ScrollPane menuScroll = new ScrollPane(menu);
        menuScroll.setFitToWidth(true);
        menuScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        menuScroll.getStyleClass().addAll("track-scroll", "kcard-scroll");
        menuScroll.setMinWidth(214);
        menuScroll.setPrefWidth(236);
        menuScroll.setMaxWidth(236);
        Region divider = new Region();
        divider.getStyleClass().add("book-rule");
        divider.setMinWidth(1);
        divider.setMaxWidth(1);

        column.getStyleClass().add("book-column");
        column.setPadding(new Insets(22, 30, 28, 30));
        reading.setFitToWidth(true);
        reading.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        reading.getStyleClass().addAll("track-scroll", "kcard-scroll");
        zoomed.getStyleClass().add("book-zoom");
        zoomed.setVisible(false);
        zoomed.setOnMouseClicked(event -> unzoom());
        stage.getChildren().addAll(reading, zoomed);
        HBox.setHgrow(stage, Priority.ALWAYS);

        HBox body = new HBox(menuScroll, divider, stage);
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(head, rule, body);

        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (zoomed.isVisible()) {
                    unzoom();
                } else {
                    onClose.run();
                }
                event.consume();
            } else if (event.getCode() == KeyCode.LEFT && open > 0) {
                show(open - 1);
                event.consume();
            } else if (event.getCode() == KeyCode.RIGHT && open < entries.size() - 1) {
                show(open + 1);
                event.consume();
            }
        });
    }

    private HBox entry(int number, Book.Chapter chapter) {
        Label count = new Label(String.format("%02d", number));
        count.getStyleClass().add("book-entry-number");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Label name = new Label(chapter.label());
        name.getStyleClass().add("book-entry-name");
        name.setMinWidth(0);
        name.setMnemonicParsing(false);
        HBox entry = new HBox(10, count, name);
        if (!chapter.note().isBlank()) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Label note = new Label(chapter.note());
            note.getStyleClass().add("book-entry-note");
            note.setMinWidth(Region.USE_PREF_SIZE);
            entry.getChildren().addAll(gap, note);
        }
        if (chapter.id().equals(newest)) {
            name.getStyleClass().add("book-entry-newest");
        }
        entry.getStyleClass().add("book-entry");
        entry.setAlignment(Pos.CENTER_LEFT);
        entry.setCursor(Cursor.HAND);
        return entry;
    }

    /** Opens the chapter of that id, or the first. */
    void show(String id) {
        for (int index = 0; index < book.chapters().size(); index++) {
            if (book.chapters().get(index).id().equalsIgnoreCase(id == null ? "" : id)) {
                show(index);
                return;
            }
        }
        show(0);
    }

    void show(int index) {
        if (index < 0 || index >= book.chapters().size()) {
            return;
        }
        unzoom();
        if (open >= 0) {
            entries.get(open).getStyleClass().remove("book-entry-on");
        }
        open = index;
        entries.get(open).getStyleClass().add("book-entry-on");
        Book.Chapter chapter = book.chapters().get(index);
        where.setText(String.format("%02d / %02d", index + 1, book.chapters().size()));
        VBox page = Pages.chapter(chapter, language,
                column.widthProperty().subtract(column.getPadding().getLeft() + column.getPadding().getRight()),
                this::zoom);
        column.getChildren().setAll(page, turns(index));
        reading.setVvalue(0);
    }

    /** The way on to the next chapter, and back to the one before, at the end of each. */
    private HBox turns(int index) {
        HBox turns = new HBox(14);
        turns.getStyleClass().addAll("book-turns", "redis-actions");
        turns.setAlignment(Pos.CENTER_LEFT);
        if (index > 0) {
            Button back = new Button("‹ " + book.chapters().get(index - 1).label());
            back.getStyleClass().add("ghost-button");
            back.setMnemonicParsing(false);
            back.setFocusTraversable(false);
            back.setOnAction(event -> show(index - 1));
            turns.getChildren().add(back);
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        turns.getChildren().add(gap);
        if (index < book.chapters().size() - 1) {
            Button next = new Button(book.chapters().get(index + 1).label() + " ›");
            next.getStyleClass().addAll("ghost-button", "redis-action-lit");
            next.setMnemonicParsing(false);
            next.setFocusTraversable(false);
            next.setOnAction(event -> show(index + 1));
            turns.getChildren().add(next);
        }
        return turns;
    }

    /** A picture at its own size over the page, scrolled when it is larger; a click or Esc puts it back. */
    private void zoom(Image image) {
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.fitWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.max(40, Math.min(image.getWidth() > 0 ? image.getWidth() : 1365, stage.getWidth() - 24)),
                stage.widthProperty(), image.widthProperty()));
        view.fitHeightProperty().bind(stage.heightProperty().subtract(24));
        StackPane frame = new StackPane(view);
        frame.getStyleClass().add("book-picture");
        frame.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        zoomed.getChildren().setAll(frame);
        zoomed.setVisible(true);
    }

    private void unzoom() {
        zoomed.setVisible(false);
        zoomed.getChildren().clear();
    }

    /** For the previews: the chapter open, scrolled so far down. */
    void scrollForPreview(double vvalue) {
        layout();
        reading.setVvalue(vvalue);
    }

    int openIndex() {
        return open;
    }
}
