package com.kubo.ui;

import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.Locale;

/**
 * The small pieces the screens in the apps style build their tiles from: the head of a picked thing, a line of
 * fact, a bar for a share, an empty state that says what to do. Each is one call, so every screen says these
 * things the same way.
 */
public final class Parts {

    private Parts() {
    }

    /** The head of the thing picked: a square in its colour, its name, and what state it is in on the right. */
    public static HBox head(Color given, String name, String state) {
        Color colour = KuboCard.terminal(given);
        Region square = new Region();
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        Worn.style(square, "-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label title = new Label(name);
        title.getStyleClass().add("kpanel-name");
        title.setMinWidth(0);
        title.setMnemonicParsing(false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label word = new Label();
        Worn.follow(word, style -> word.setText(style.letters().dot() + "  " + state));
        word.getStyleClass().add("home-muted");
        word.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(word, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        HBox head = new HBox(10, square, title, gap);
        if (!state.isEmpty()) {
            head.getChildren().add(word);
        }
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 0, 4, 0));
        return head;
    }

    /** One line of fact: its name, its value, in a colour when it matters, then whatever acts on it. */
    public static HBox fact(String key, String value, Color given, Node... after) {
        Color colour = given == null ? null : KuboCard.terminal(given);
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(84);
        Label text = new Label(value);
        text.getStyleClass().add("fetch-value");
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMnemonicParsing(false);
        if (colour != null) {
            Worn.style(text, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, name, text);
        row.getChildren().addAll(after);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    /** A share drawn as a bar: a track this wide, filled to the share in a colour. */
    public static StackPane bar(double share, Color given, double width) {
        Color colour = KuboCard.terminal(given);
        Region track = new Region();
        track.getStyleClass().add("kmeter-track");
        track.setMinSize(width, 4);
        track.setMaxSize(width, 4);
        double filled = share <= 0 ? 0 : Math.max(2, Math.min(1, share) * width);
        Region fill = new Region();
        fill.setMinSize(filled, 4);
        fill.setMaxSize(filled, 4);
        Worn.style(fill, "-fx-background-color: " + KuboCard.hex(colour) + ";");
        StackPane bar = new StackPane(track, fill);
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);
        bar.setMinWidth(width);
        bar.setMaxWidth(width);
        return bar;
    }

    /** A sign and a short sentence in bold: a heading inside a tile, or an empty state. */
    public static HBox headline(Glyph.Kind icon, Color given, String text) {
        Color colour = KuboCard.terminal(given);
        Label words = new Label(text);
        words.getStyleClass().add("ktile-title");
        words.setWrapText(true);
        HBox row = new HBox(10, Glyph.of(icon, 15, colour), words);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /**
     * What a screen says when there is nothing to show: why, in a sentence, and what can be done about it.
     */
    public static VBox empty(Glyph.Kind icon, Color colour, String title, String why, Node... actions) {
        HBox buttons = new HBox(10, actions);
        buttons.setAlignment(Pos.CENTER_LEFT);
        java.util.List<Node> parts = new java.util.ArrayList<>();
        parts.add(headline(icon, colour, title));
        if (why != null && !why.isBlank()) {
            Label line = KuboCard.line(why);
            line.setMinHeight(Region.USE_PREF_SIZE);
            parts.add(line);
        }
        if (actions.length > 0) {
            parts.add(buttons);
        }
        VBox block = KuboCard.block(colour, parts.toArray(Node[]::new));
        block.setMaxWidth(560);
        return block;
    }

    /** A row of a list in a tile: its pieces side by side, lit under the pointer. */
    public static HBox row(Node... nodes) {
        HBox row = new HBox(12, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        row.setCursor(javafx.scene.Cursor.HAND);
        return row;
    }

    /** A row that is the one picked. */
    public static void picked(HBox row, Color colour) {
        Worn.style(row, "-fx-background-color: " + KuboCard.rgba(colour, 0.09) + ";");
    }

    /** A dot in a colour, in a box the width of a sign so rows line up. */
    public static Node dot(Color colour) {
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(4, KuboCard.terminal(colour));
        HBox box = new HBox(dot);
        box.setAlignment(Pos.CENTER);
        box.setMinWidth(14);
        return box;
    }

    /** Two lines: a name, and under it what it is, in grey. */
    public static VBox words(String name, String line, String nameStyle) {
        Label title = new Label(name);
        title.getStyleClass().add(nameStyle);
        title.setMinWidth(0);
        title.setMnemonicParsing(false);
        VBox words = new VBox(1, title, quiet(line));
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        return words;
    }

    /** A tile's list: its rows in a scroll, with an optional line on top. */
    public static VBox column(VBox rows, Node top) {
        rows.setMinWidth(0);
        VBox box = new VBox(10);
        if (top != null) {
            box.getChildren().add(top);
        }
        ScrollPane scroll = scroll(rows);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        box.getChildren().add(scroll);
        return box;
    }

    /** A time in the past in words: 3 days ago. */
    public static String ago(java.time.Instant when) {
        if (when == null) {
            return "—";
        }
        long seconds = Math.max(0, java.time.Instant.now().getEpochSecond() - when.getEpochSecond());
        return com.kubo.i18n.Words.t("{0} ago", duration(seconds));
    }

    public static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        return label;
    }

    /** A small grey line, the size of the second line of a row. */
    public static Label quiet(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("redis-row-ttl");
        label.setMinWidth(0);
        label.setMnemonicParsing(false);
        return label;
    }

    public static Region rule() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox.setMargin(rule, new Insets(4, 0, 4, 0));
        return rule;
    }

    public static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        return scroll;
    }

    /** The word in front among several, or a button that is on. */
    public static void lit(javafx.scene.control.Button button, boolean on) {
        if (!on) {
            button.getStyleClass().remove("tab-on");
        } else if (!button.getStyleClass().contains("tab-on")) {
            button.getStyleClass().add("tab-on");
        }
    }

    public static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** A size the way Kubo writes sizes: 1.4 GB, 320 MB, 12 kB. */
    public static String bytes(long value) {
        if (value < 0) {
            return "—";
        }
        double size = value;
        String[] units = {"bytes", "kB", "MB", "GB", "TB"};
        int unit = 0;
        while (size >= 1024 && unit < units.length - 1) {
            size /= 1024;
            unit++;
        }
        if (unit == 0) {
            return value + " bytes";
        }
        return (size >= 100 ? String.format(Locale.ROOT, "%.0f", size) : String.format(Locale.ROOT, "%.1f", size))
                + " " + units[unit];
    }

    /** A length of time in its largest two units: 3 d 4 h, 12 min, 40 s; one when the second is nothing. */
    public static String duration(long seconds) {
        if (seconds < 0) {
            return "—";
        }
        if (seconds < 60) {
            return seconds + " s";
        }
        if (seconds < 3600) {
            return seconds / 60 + " min";
        }
        if (seconds < 86_400) {
            long minutes = seconds % 3600 / 60;
            return seconds / 3600 + " h" + (minutes == 0 ? "" : " " + minutes + " min");
        }
        // Past ten days nobody counts the hours.
        long hours = seconds < 864_000 ? seconds % 86_400 / 3600 : 0;
        return seconds / 86_400 + " " + com.kubo.i18n.Words.t("d") + (hours == 0 ? "" : " " + hours + " h");
    }

    /** Lower case for a sentence the server or a library wrote, leaving an acronym at its start alone. */
    public static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
