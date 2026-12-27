package com.kubo.ui.gemmie;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/**
 * The studio's sign, drawn rather than shipped as a picture: G and a red slash in a dark square with a light
 * edge, and the name GEMMIE followed by the same slash.
 */
public final class GemmieMark {

    static final Color INK = Color.web("#f0f0f5");
    static final Color SLASH = Color.web("#ff2d55");
    static final Color GROUND = Color.web("#08080d");
    static final Color EDGE = Color.web("#d8d8e2");

    private GemmieMark() {
    }

    /** The square, {@code size} pixels a side. */
    public static StackPane square(double size) {
        TextFlow letters = new TextFlow(letter("G", INK, size * 0.44), letter("/", SLASH, size * 0.44));
        letters.setMouseTransparent(true);
        StackPane square = new StackPane(letters);
        square.getStyleClass().add("gemmie-square");
        square.setAlignment(Pos.CENTER);
        square.setMinSize(size, size);
        square.setPrefSize(size, size);
        square.setMaxSize(size, size);
        double edge = Math.max(1, Math.round(size / 30));
        square.setBackground(new Background(new BackgroundFill(GROUND, CornerRadii.EMPTY, Insets.EMPTY)));
        square.setBorder(new Border(new BorderStroke(EDGE, BorderStrokeStyle.SOLID, CornerRadii.EMPTY,
                new BorderWidths(edge))));
        // The letters sit a little left of the middle in the studio's sign, the slash leaning into the space.
        letters.setPadding(new Insets(0, 0, size * 0.02, size * 0.02));
        letters.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return square;
    }

    /** GEMMIE/ in letters {@code size} pixels high. */
    public static TextFlow word(double size) {
        TextFlow word = new TextFlow(letter("GEMMIE", INK, size), letter("/", SLASH, size));
        word.getStyleClass().add("gemmie-word");
        word.setMinWidth(Region.USE_PREF_SIZE);
        word.setMaxWidth(Region.USE_PREF_SIZE);
        word.setMouseTransparent(true);
        return word;
    }

    /** The square and the name side by side, the way the studio signs. */
    public static HBox lockup(double size) {
        HBox lockup = new HBox(size * 0.32, square(size), word(size * 0.42));
        lockup.setAlignment(Pos.CENTER_LEFT);
        lockup.setFillHeight(false);
        lockup.setMinWidth(Region.USE_PREF_SIZE);
        return lockup;
    }

    private static Text letter(String text, Color colour, double size) {
        Text letter = new Text(text);
        letter.setFill(colour);
        letter.setFont(font(size));
        return letter;
    }

    /** The type it is written in. */
    public static Font font(double size) {
        return Font.font(MONO, FontWeight.BOLD, size);
    }

    /** The terminal's type where this computer has it, as the style sheet asks for it. */
    private static final String MONO = pick();

    private static String pick() {
        java.util.List<String> families = Font.getFamilies();
        for (String wanted : java.util.List.of("Consolas", "Cascadia Mono", "DejaVu Sans Mono", "Menlo")) {
            if (families.contains(wanted)) {
                return wanted;
            }
        }
        return "Monospaced";
    }
}
