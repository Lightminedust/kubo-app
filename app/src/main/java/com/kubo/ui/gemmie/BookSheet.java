package com.kubo.ui.gemmie;

import static com.kubo.i18n.Words.t;

import com.kubo.library.Book;
import com.kubo.library.BookFind;
import com.kubo.ui.Glyph;
import com.kubo.ui.SheetBar;
import com.kubo.ui.Tile;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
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

/**
 * A book of Kubo's over the screen: where each chapter belongs on the left, the one that is read on the right, and any word of it found from
 * the bar. The library and the news are both read in it, one a click away from the other.
 */
final class BookSheet extends VBox {

    private static final double MAP = 320;
    /** What each chapter of the library is about and where that is, in the order of the book. */
    static final List<Glyph.Kind> SIGNS = List.of(
            Glyph.Kind.EYE, Glyph.Kind.SHIELD_CHECK, Glyph.Kind.LOCK, Glyph.Kind.SHIELD,
            Glyph.Kind.WINDOW, Glyph.Kind.GLOBE, Glyph.Kind.ARROWS, Glyph.Kind.PEOPLE, Glyph.Kind.KEY, Glyph.Kind.CRATES, Glyph.Kind.DATABASE,
            Glyph.Kind.BRANCH, Glyph.Kind.PULSE, Glyph.Kind.CLOCK, Glyph.Kind.FOLDER, Glyph.Kind.TERMINAL,
            Glyph.Kind.SERVER, Glyph.Kind.PLUS, Glyph.Kind.WRENCH, Glyph.Kind.CROSS, Glyph.Kind.MAIL);

    private final Book book;
    private final String language;
    private final BookMap map = new BookMap();
    private final BookHits hits;
    private final TextField find = new TextField();
    private final Tile page;
    private final VBox column = new VBox(20);
    private final ScrollPane reading = new ScrollPane(column);
    private final StackPane stage = new StackPane();
    private final StackPane zoomed = new StackPane();
    private VBox chapter = new VBox();
    private int open = -1;

    /**
     * @param news    whether it is the news; the library otherwise
     * @param version the version that runs, or null for a build that has none
     * @param onOther opens the other book
     */
    BookSheet(boolean news, Book book, String language, String version, Runnable onOther, Runnable onClose) {
        this.book = book;
        this.language = language;
        hits = new BookHits(book, this::show);
        getStyleClass().addAll("kcard", "book-sheet");

        find.setPromptText(t("find"));
        find.getStyleClass().add("find-field");
        find.textProperty().addListener((observable, before, now) -> look());
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                hits.next();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && !find.getText().isEmpty()) {
                find.clear();
                event.consume();
            }
        });
        SheetBar bar = new SheetBar("Kubo_", "", onClose, find);
        bar.getChildren().set(1, new HBox(18, SheetBar.word(t("library"), !news, news ? onOther : () -> { }),
                SheetBar.word(t("what's new"), news, news ? () -> { } : onOther)));
        ((HBox) bar.getChildren().get(1)).setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        map.setOnPick(this::show);
        List<BookMap.Row> rows = new ArrayList<>();
        for (int i = 0; i < book.chapters().size(); i++) {
            Book.Chapter its = book.chapters().get(i);
            rows.add(new BookMap.Row(its.label(), its.note(), news ? null : SIGNS.get(Math.min(i, SIGNS.size() - 1)),
                    news ? BookMap.Part.VERSION : part(i),
                    heads(its), news && its.id().equals(version)));
        }
        map.show(rows, version == null ? "kubo" : "kubo " + version);
        hits.setVisible(false);
        Tile left = new Tile(news ? t("versions") : t("map"), new StackPane(map, hits)).accent(news ? "tile-green" : "tile-violet");
        left.getStyleClass().add("tile-drawn");
        left.setMinWidth(MAP);
        left.setPrefWidth(MAP);
        left.setMaxWidth(MAP);

        // Here and not in the style sheet: the pictures are measured before it is read.
        column.setPadding(new javafx.geometry.Insets(6, 16, 20, 8));
        reading.setFitToWidth(true);
        reading.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        reading.getStyleClass().addAll("track-scroll", "kcard-scroll");
        reading.vvalueProperty().addListener((observable, before, now) -> where());
        zoomed.getStyleClass().add("book-zoom");
        zoomed.setVisible(false);
        zoomed.setOnMouseClicked(event -> unzoom());
        stage.getChildren().addAll(reading, zoomed);
        page = new Tile("", stage).accent("tile-cyan");
        HBox.setHgrow(page, Priority.ALWAYS);
        HBox body = new HBox(18, left, page);
        body.getStyleClass().add("book-body");
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(bar, body);

        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (zoomed.isVisible()) {
                    unzoom();
                } else {
                    onClose.run();
                }
            } else if (event.getCode() == KeyCode.LEFT && open > 0) {
                show(open - 1);
            } else if (event.getCode() == KeyCode.RIGHT && open < book.chapters().size() - 1) {
                show(open + 1);
            } else if (event.getCode() == KeyCode.F && event.isShortcutDown()) {
                find.requestFocus();
            } else {
                return;
            }
            event.consume();
        });
    }

    /** Where the chapters of the library belong, in the order of the book. */
    static BookMap.Part part(int chapter) {
        return chapter < 3 ? BookMap.Part.COMPUTER : chapter == 3 ? BookMap.Part.LINE : chapter < 16 ? BookMap.Part.SERVER
                : chapter == 16 ? BookMap.Part.OTHERS : BookMap.Part.LAST;
    }

    private static List<BookMap.Head> heads(Book.Chapter chapter) {
        List<BookMap.Head> all = new ArrayList<>();
        for (int i = 0; i < chapter.blocks().size(); i++) {
            if (chapter.blocks().get(i) instanceof Book.Heading heading) {
                all.add(new BookMap.Head(i, heading.text()));
            }
        }
        return all;
    }

    /** A version that is not here yet, on top of those that are told. */
    void offer(String version, Runnable act) {
        map.offer(version, act);
    }

    private void look() {
        boolean wanted = find.getText().strip().length() >= BookFind.LEAST;
        hits.setVisible(wanted);
        map.setVisible(!wanted);
        if (wanted) {
            hits.show(BookFind.find(book, find.getText()));
        }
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
        show(index, -1);
    }

    /** @param block what is brought to the top of the page, below 0 for its beginning */
    private void show(int index, int block) {
        if (index < 0 || index >= book.chapters().size()) {
            return;
        }
        unzoom();
        if (index != open) {
            open = index;
            map.open(index);
            Book.Chapter its = book.chapters().get(index);
            page.setTitle(its.label());
            page.setTag(its.note());
            chapter = Pages.chapter(its, language, column.widthProperty().subtract(column.getPadding().getLeft() + column.getPadding().getRight()),
                    this::zoom);
            column.getChildren().setAll(chapter, turns(index));
            applyCss();
            layout();
        }
        chapter.getChildren().forEach(node -> node.getStyleClass().remove("book-found"));
        Node wanted = block < 0 ? null : at(block);
        if (wanted == null) {
            reading.setVvalue(0);
            return;
        }
        if (find.getText().strip().length() >= BookFind.LEAST) {
            wanted.getStyleClass().add("book-found");
        }
        // Once the page has its height, and not before.
        Platform.runLater(() -> {
            double room = column.getHeight() - reading.getViewportBounds().getHeight();
            double top = chapter.getBoundsInParent().getMinY() + wanted.getBoundsInParent().getMinY() - 12;
            reading.setVvalue(room <= 0 ? 0 : Math.max(0, Math.min(1, top / room)));
            map.at(block);
        });
    }

    private Node at(int block) {
        Node found = null;
        for (Node node : chapter.getChildren()) {
            if (node.getUserData() instanceof Integer its && its <= block) {
                found = node;
            }
        }
        return found;
    }

    /** Tells the map which heading is read. */
    private void where() {
        double top = reading.getVvalue() * Math.max(0, column.getHeight() - reading.getViewportBounds().getHeight());
        int now = -1;
        for (Node node : chapter.getChildren()) {
            if (node.getUserData() instanceof Integer block && node.getStyleClass().contains("book-section")
                    && chapter.getBoundsInParent().getMinY() + node.getBoundsInParent().getMinY() - 40 <= top) {
                now = block;
            }
        }
        map.at(top <= 0 ? -1 : now);
    }

    /** The way on to the next chapter, and back to the one before, at the end of each. */
    private HBox turns(int index) {
        HBox turns = new HBox(14);
        turns.getStyleClass().addAll("book-turns", "redis-actions");
        if (index > 0) {
            turns.getChildren().add(turn("‹ " + book.chapters().get(index - 1).label(), index - 1));
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        turns.getChildren().add(gap);
        if (index < book.chapters().size() - 1) {
            Button next = turn(book.chapters().get(index + 1).label() + " ›", index + 1);
            next.getStyleClass().add("redis-action-lit");
            turns.getChildren().add(next);
        }
        return turns;
    }

    private Button turn(String words, int to) {
        Button turn = new Button(words);
        turn.getStyleClass().add("ghost-button");
        turn.setMnemonicParsing(false);
        turn.setFocusTraversable(false);
        turn.setOnAction(event -> show(to));
        return turn;
    }

    /** A picture at its own size over the page, smaller when it is larger than that; a click or Esc puts it back. */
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

    /** For the previews: these words looked for. */
    void findForPreview(String words) {
        find.setText(words);
        hits.next();
    }

    int openIndex() {
        return open;
    }
}
