package com.kubo.ui.gemmie;

import com.kubo.i18n.Words;
import com.kubo.library.Book;
import com.kubo.library.Greeting;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import static com.kubo.i18n.Words.t;

/**
 * The cards about Kubo and its studio, over a screen of the window: the library, the news, help and support, the
 * studio, and the thank-you message. One at a time; opening one closes the one before.
 */
public final class GemmieSheets {

    private final StackPane host;
    private StackPane scrim;
    private Region card;
    private ThanksSheet thanks;

    /** @param host the screen the cards are laid over */
    public GemmieSheets(StackPane host) {
        this.host = host;
    }

    /** The version running, or null for a build that has none. */
    public static String version() {
        try {
            return com.kubo.update.BuildInfo.current().version().toString();
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    private static String language() {
        return Words.language().code();
    }

    public void library() {
        Book book = Book.load("library", language());
        BookSheet sheet = new BookSheet(t("library"), t("how Kubo works"), book, language(), null, this::close);
        place(sheet, true);
        sheet.show(0);
    }

    /** What changed, opened on that version's chapter, or the newest. */
    public void news(String version) {
        Book book = Book.load("news", language());
        String running = version();
        BookSheet sheet = new BookSheet(t("what's new"), t("how Kubo changes"), book, language(), running,
                this::close);
        place(sheet, true);
        sheet.show(version == null ? (book.chapters().isEmpty() ? "" : book.chapters().get(0).id()) : version);
    }

    public void support() {
        place(SupportSheet.card(this::library, () -> news(null), () -> thanks(false), this::studio, this::close),
                false);
    }

    public void studio() {
        place(StudioSheet.card(this::support, this::close), false);
    }

    /** @param hold whether the message holds the screen a few seconds first */
    public void thanks(boolean hold) {
        ThanksSheet sheet = new ThanksSheet(version(), hold, () -> news(version()), this::close);
        place(sheet, false);
        thanks = sheet;
    }

    /**
     * Shows what this start has to show, once: the message the first time, then the news after each update. The
     * greeting is marked as shown before it is drawn, so a start that stops halfway does not show it twice.
     */
    public void greet(Greeting greeting) {
        String version = version();
        boolean hasNews = version != null && Book.load("news", "en").chapter(version) != null;
        switch (greeting.due(version, hasNews)) {
            case THANKS -> {
                greeting.thanked(version);
                thanks(true);
            }
            case NEWS -> {
                greeting.newsSeen(version);
                news(version);
            }
            case NOTHING -> {
            }
        }
    }

    public boolean showing() {
        return scrim != null;
    }

    public void close() {
        if (thanks != null) {
            thanks.stop();
            thanks = null;
        }
        if (scrim != null) {
            host.getChildren().remove(scrim);
            scrim = null;
            card = null;
        }
    }

    /**
     * @param large a book: as wide and as tall as the screen allows; otherwise the card's own width, and no taller
     *              than the screen
     */
    private void place(Region sheet, boolean large) {
        close();
        StackPane layer = new Layer(sheet, large);
        layer.getStyleClass().add("picker-scrim");
        // A click beside the card goes nowhere: not to the screen under it.
        layer.addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
        host.getChildren().add(layer);
        scrim = layer;
        card = sheet;
        Platform.runLater(() -> {
            if (card == sheet) {
                sheet.requestFocus();
            }
        });
    }

    /**
     * The dimmed screen and the card in its middle: a book as wide and as tall as the screen allows, any other card
     * at its own size, and never taller than the screen, where its middle part scrolls.
     */
    private static final class Layer extends StackPane {

        private static final double MARGIN = 24;
        private final Region sheet;
        private final boolean large;

        Layer(Region sheet, boolean large) {
            super(sheet);
            this.sheet = sheet;
            this.large = large;
        }

        @Override
        protected void layoutChildren() {
            double room = Math.max(0, getWidth() - 2 * MARGIN);
            double tall = Math.max(0, getHeight() - 2 * MARGIN);
            double width = large ? Math.min(1180, getWidth() - 64) : Math.min(sheet.prefWidth(-1), room);
            double height = large ? getHeight() - 56 : Math.min(sheet.prefHeight(width), tall);
            width = Math.max(Math.min(width, room), 0);
            height = Math.max(Math.min(height, tall), 0);
            sheet.resize(Math.round(width), Math.round(height));
            sheet.relocate(Math.round((getWidth() - width) / 2), Math.round((getHeight() - height) / 2));
        }
    }

    // For the previews

    /** The message held at that many seconds. */
    public void thanksForPreview(double seconds) {
        thanks(true);
        thanks.holdForPreview(seconds);
    }

    /** The book open on that chapter, scrolled so far. */
    public void bookForPreview(boolean news, int chapter, double scrolled) {
        Pages.picturesAtOnce = true;
        if (news) {
            news(null);
        } else {
            library();
        }
        if (card instanceof BookSheet sheet) {
            sheet.show(chapter);
            host.applyCss();
            host.layout();
            sheet.scrollForPreview(scrolled);
        }
    }
}
