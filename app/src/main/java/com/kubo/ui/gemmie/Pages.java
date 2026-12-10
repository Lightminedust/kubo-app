package com.kubo.ui.gemmie;

import com.kubo.library.Book;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableDoubleValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/** A chapter of a book of Kubo's, laid out in the terminal's type: the words, the states, the commands, the pictures. */
final class Pages {

    /** For the previews: pictures read before the page is drawn, so a snapshot has them. */
    static boolean picturesAtOnce;

    private Pages() {
    }

    /**
     * @param width  how wide the page is, to fit the pictures to it
     * @param zoom   told when a picture is clicked, to show it whole
     */
    static VBox chapter(Book.Chapter chapter, String language, ObservableDoubleValue width, Consumer<Image> zoom) {
        VBox page = new VBox(12);
        page.getStyleClass().add("book-page");
        for (Book.Block block : chapter.blocks()) {
            Node node = block(block, language, width, zoom);
            if (node != null) {
                page.getChildren().add(node);
            }
        }
        return page;
    }

    static Node block(Book.Block block, String language, ObservableDoubleValue width, Consumer<Image> zoom) {
        return switch (block) {
            case Book.Title title -> label(title.text(), "book-title");
            case Book.Kicker kicker -> label(kicker.text(), "book-kicker");
            case Book.Heading heading -> label(heading.text(), "book-heading");
            case Book.Paragraph paragraph -> flow(paragraph.text(), "book-paragraph");
            case Book.Item item -> item(item.text());
            case Book.Status status -> status(status);
            case Book.Code code -> code(code);
            case Book.Table table -> table(table);
            case Book.Picture picture -> picture(picture, language, width, zoom);
            case Book.Rule rule -> rule();
        };
    }

    static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMnemonicParsing(false);
        return label;
    }

    /** A line with its bold, its code and its links, wrapping to the page. */
    static TextFlow flow(String text, String styleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().addAll("book-flow", styleClass);
        flow.setLineSpacing(3);
        for (Book.Span span : Book.spans(text)) {
            switch (span.kind()) {
                case TEXT -> flow.getChildren().add(text(span.text(), "book-span"));
                case BOLD -> flow.getChildren().add(text(span.text(), "book-bold"));
                case CODE -> flow.getChildren().add(text(span.text(), "book-code"));
                case LINK -> {
                    Hyperlink link = new Hyperlink(span.text());
                    link.getStyleClass().add("book-link");
                    link.setFocusTraversable(false);
                    link.setMnemonicParsing(false);
                    link.setOnAction(event -> Gemmie.open(span.url()));
                    link.setAccessibleText(span.text() + ", " + span.url());
                    flow.getChildren().add(link);
                }
            }
        }
        return flow;
    }

    private static Text text(String value, String styleClass) {
        Text text = new Text(value);
        text.getStyleClass().add(styleClass);
        return text;
    }

    private static Node item(String text) {
        Label mark = new Label("›");
        mark.getStyleClass().add("book-item-mark");
        mark.setMinWidth(Region.USE_PREF_SIZE);
        TextFlow flow = flow(text, "book-item");
        HBox.setHgrow(flow, Priority.ALWAYS);
        HBox row = new HBox(10, mark, flow);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(0, 0, 0, 4));
        return row;
    }

    /** The word of a state, centred in six places between brackets, as the journal writes them. */
    static String badge(Book.State state) {
        String word = switch (state) {
            case OK -> "OK";
            case WARN -> t("WARN");
            case ALERT -> t("ALERT");
            case NO -> t("NO");
        };
        if (word.length() >= 6) {
            return "[" + word.substring(0, 6) + "]";
        }
        int left = (6 - word.length() + 1) / 2;
        int right = 6 - word.length() - left;
        return "[" + " ".repeat(left) + word + " ".repeat(right) + "]";
    }

    private static Node status(Book.Status status) {
        Label badge = new Label(badge(status.state()));
        badge.getStyleClass().addAll("book-badge", switch (status.state()) {
            case OK -> "book-badge-ok";
            case WARN -> "book-badge-warn";
            case ALERT -> "book-badge-alert";
            case NO -> "book-badge-no";
        });
        badge.setMinWidth(Region.USE_PREF_SIZE);
        TextFlow flow = flow(status.text(), "book-status");
        HBox.setHgrow(flow, Priority.ALWAYS);
        HBox row = new HBox(12, badge, flow);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static Node code(Book.Code code) {
        VBox lines = new VBox(3);
        lines.getStyleClass().add("book-code-block");
        for (String line : code.lines()) {
            Label prompt = new Label("$");
            prompt.getStyleClass().add("book-prompt");
            prompt.setMinWidth(Region.USE_PREF_SIZE);
            Label command = new Label(line);
            command.getStyleClass().add("book-command");
            command.setWrapText(true);
            command.setMinHeight(Region.USE_PREF_SIZE);
            HBox row = new HBox(10, prompt, command);
            lines.getChildren().add(row);
        }
        return lines;
    }

    private static Node table(Book.Table table) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("book-table");
        grid.setHgap(18);
        grid.setVgap(7);
        ColumnConstraints keys = new ColumnConstraints();
        keys.setMinWidth(Region.USE_PREF_SIZE);
        keys.setMaxWidth(260);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        values.setMinWidth(0);
        grid.getColumnConstraints().addAll(keys, values);
        int row = 0;
        for (Book.Row line : table.rows()) {
            TextFlow key = flow(line.key(), "book-key");
            TextFlow value = flow(line.value(), "book-value");
            grid.add(key, 0, row);
            grid.add(value, 1, row++);
        }
        return grid;
    }

    private static Node picture(Book.Picture picture, String language, ObservableDoubleValue width,
                                Consumer<Image> zoom) {
        java.net.URL url = Book.picture(picture.file(), language);
        if (url == null) {
            return null;
        }
        // Loaded in the background: a chapter opens at once and its pictures come in as they are read.
        Image image = new Image(url.toExternalForm(), !picturesAtOnce);
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.fitWidthProperty().bind(Bindings.createDoubleBinding(() -> {
            double natural = image.getWidth() > 0 ? image.getWidth() : 1365;
            return Math.max(40, Math.min(natural, width.get() - 4));
        }, width, image.widthProperty()));
        StackPane frame = new StackPane(view);
        frame.getStyleClass().add("book-picture");
        frame.setMaxWidth(Region.USE_PREF_SIZE);
        frame.setCursor(Cursor.HAND);
        frame.setOnMouseClicked(event -> zoom.accept(image));
        VBox figure = new VBox(6, frame);
        if (!picture.caption().isBlank()) {
            figure.getChildren().add(label(picture.caption(), "book-caption"));
        }
        figure.setPadding(new Insets(4, 0, 6, 0));
        return figure;
    }

    private static Node rule() {
        Region rule = new Region();
        rule.getStyleClass().add("book-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox.setMargin(rule, new Insets(6, 0, 6, 0));
        return rule;
    }
}
