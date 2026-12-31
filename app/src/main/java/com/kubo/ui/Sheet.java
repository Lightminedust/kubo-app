package com.kubo.ui;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A window that asks one thing: its title on its edge, a drawing of what that changes, a few choices with their names at the left,
 * one button. It has nothing to put away but itself, with the cross or Escape.
 */
public class Sheet extends KuboCard {

    /** How tall a line of it is: a row of answers, a field, the name at the left of them. */
    private static final double LINE = 33;
    private static final double NAMES = 90;
    private static final Font NAME = Font.font("Consolas", 12);

    /** How wide the names at the left are: as the longest of them. */
    private final DoubleProperty names = new SimpleDoubleProperty(NAMES);

    public Sheet(String title, Runnable onClose) {
        super(null, LIGHT, tied(title), "", onClose);
        plain();
        setPrefWidth(690);
    }

    /** One thing it asks: its name at the left, the answers at the right. */
    @Override
    public VBox section(String name, Node content) {
        VBox row = row(name, content);
        add(row);
        return row;
    }

    /** The same, to be put somewhere else than right in the window. */
    public final VBox row(String name, Node content) {
        names.set(Math.max(names.get(), Math.ceil(Flow.width(name, NAME)) + 18));
        Label called = label(name, "ksection-title");
        called.setWrapText(false);
        called.setMinHeight(LINE);
        called.minWidthProperty().bind(names);
        called.prefWidthProperty().bind(names);
        VBox side = new VBox(content);
        side.setAlignment(Pos.CENTER_LEFT);
        side.setMinHeight(LINE);
        side.setMinWidth(0);
        HBox.setHgrow(side, Priority.ALWAYS);
        return new VBox(new HBox(called, side));
    }

    @Override
    public void clearBody() {
        super.clearBody();
        names.set(NAMES);
    }

    @Override
    public void setTitle(String title) {
        super.setTitle(tied(title));
    }

    /** French has a space before a question mark, which must not start a line. */
    private static String tied(String title) {
        return title.replace(" ?", "\u00a0?");
    }

    /** In red, for what takes something away. */
    public final void danger(boolean on) {
        getStyleClass().remove("ksheet-danger");
        if (on) {
            getStyleClass().add("ksheet-danger");
        }
    }

    // Pieces

    /** A sentence, that wraps. */
    public static Label words(String text) {
        return label(text, "sheet-words");
    }

    /** The same in a lower voice. */
    public static Label quiet(String text) {
        return label(text, "sheet-quiet");
    }

    /** The name of a thing on its line. */
    public static Label name(String text) {
        Label name = label(text, "sheet-row");
        name.setWrapText(false);
        return name;
    }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMinWidth(0);
        label.setMnemonicParsing(false);
        return label;
    }

    /** Another colour for a label of these: good, warn, bad, or none. */
    public static Label tone(Label label, String tone) {
        label.getStyleClass().removeAll("sheet-good", "sheet-warn", "sheet-bad");
        if (tone != null && !tone.isEmpty()) {
            label.getStyleClass().add("sheet-" + tone);
        }
        return label;
    }

    /** An underlined word that acts. */
    public static Button link(String text, Runnable act) {
        Button link = new Button(text);
        link.getStyleClass().setAll("button", "page-link");
        link.setMnemonicParsing(false);
        link.setMinWidth(Region.USE_PREF_SIZE);
        link.setOnAction(event -> act.run());
        return link;
    }

    /** Lines under one another, a hairline between them. */
    public static VBox lines(List<? extends Node> lines) {
        VBox all = new VBox();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                lines.get(i).getStyleClass().add("sheet-seam");
            }
            all.getChildren().add(lines.get(i));
        }
        return all;
    }

    /** One line: what is at its start, and what is at its end. */
    public static HBox line(Node start, Node... end) {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(18, start, gap);
        row.getChildren().addAll(end);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 0, 8, 0));
        return row;
    }

    /** A line that does something wherever it is clicked. */
    public static HBox pick(HBox line, Runnable act) {
        line.getStyleClass().add("sheet-pick");
        line.setOnMouseClicked(event -> act.run());
        return line;
    }

    /** What is hidden takes no room. */
    public static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // One among a few

    /**
     * One answer.
     *
     * @param said   what is told under the row once it is chosen, or empty
     * @param locked why it cannot be chosen, or null
     */
    public record Cell<T>(T value, String words, String said, String locked) {
        public Cell(T value, String words) {
            this(value, words, "", null);
        }

        public Cell(T value, String words, String said) {
            this(value, words, said, null);
        }
    }

    private static final Font SEGMENT = Font.font("Consolas", FontWeight.BOLD, 12.5);

    /**
     * Side by side, all of the same width, but for one whose words need more than its share. When there is no room for as many as were
     * asked for, there are fewer on a line.
     */
    private static final class Even extends Pane {
        private final int across;

        /** @param across the most there are on a line */
        Even(int across) {
            this.across = Math.max(1, across);
        }

        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        private static double needs(List<Node> line) {
            return line.stream().mapToDouble(child -> child.minWidth(-1)).sum();
        }

        private List<List<Node>> lines(int many) {
            List<List<Node>> lines = new ArrayList<>();
            for (int from = 0; from < getChildren().size(); from += many) {
                lines.add(getChildren().subList(from, Math.min(from + many, getChildren().size())));
            }
            return lines;
        }

        /** How many there are on a line of this width; one more line for a single one is shared with the line before. */
        private int many(double width) {
            int many = across;
            while (many > 1 && lines(many).stream().anyMatch(line -> needs(line) > width)) {
                many--;
            }
            int all = getChildren().size();
            boolean alone = many > 2 && all > many && all % many == 1 && lines(many - 1).size() == lines(many).size();
            return alone ? many - 1 : many;
        }

        private double tall() {
            return getChildren().stream().mapToDouble(child -> child.prefHeight(-1)).max().orElse(0);
        }

        @Override
        protected double computeMinWidth(double height) {
            return getChildren().stream().mapToDouble(child -> child.minWidth(-1)).max().orElse(0);
        }

        @Override
        protected double computePrefWidth(double height) {
            return lines(across).stream().mapToDouble(Even::needs).max().orElse(0);
        }

        @Override
        protected double computePrefHeight(double width) {
            return lines(many(width < 0 ? computePrefWidth(-1) : width)).size() * tall();
        }

        @Override
        protected void layoutChildren() {
            int many = many(getWidth());
            double y = 0;
            for (List<Node> line : lines(many)) {
                line(line, many, y, tall());
                y += tall();
            }
        }

        /** @param many how many places there are on it */
        private void line(List<Node> all, int many, double y, double tall) {
            double share = getWidth() / many;
            for (int again = 0; again < many; again++) {
                double taken = 0;
                int left = many - all.size();
                for (Node one : all) {
                    boolean more = one.minWidth(-1) > share;
                    taken += more ? one.minWidth(-1) : 0;
                    left += more ? 0 : 1;
                }
                double next = left == 0 ? share : (getWidth() - taken) / left;
                if (Math.abs(next - share) < 0.01) {
                    break;
                }
                share = next;
            }
            double x = 0;
            for (Node one : all) {
                double end = x + Math.max(share, one.minWidth(-1));
                double from = Math.round(x);
                one.resizeRelocate(from, y, Math.round(Math.min(end, getWidth())) - from, tall);
                x = end;
            }
        }
    }

    /** A row of answers of the same width, one of them chosen. What it means is told under it. */
    public static final class Segments<T> extends VBox {
        private final List<Cell<T>> cells;
        private final List<Button> buttons = new ArrayList<>();
        private final Label said = Sheet.quiet("");
        private final Consumer<T> onPick;
        private T chosen;

        public Segments(List<Cell<T>> cells, T chosen, Consumer<T> onPick) {
            this(cells, chosen, cells.size() > 5 ? 4 : cells.size(), onPick);
        }

        /** @param across how many there are on a line, when there is room for them */
        public Segments(List<Cell<T>> cells, T chosen, int across, Consumer<T> onPick) {
            this.cells = List.copyOf(cells);
            this.chosen = chosen;
            this.onPick = onPick;
            Even row = new Even(across);
            for (Cell<T> cell : cells) {
                Button button = new Button(cell.words());
                button.getStyleClass().setAll("button", "sheet-segment");
                if (cell.locked() != null) {
                    button.getStyleClass().add("sheet-segment-locked");
                }
                button.setMnemonicParsing(false);
                button.setMinWidth(Math.ceil(Flow.width(cell.words(), SEGMENT)) + 26);
                button.setOnAction(event -> pick(cell));
                buttons.add(button);
            }
            row.getChildren().addAll(buttons);
            VBox rows = new VBox(row);
            rows.getStyleClass().add("sheet-segments");
            setSpacing(7);
            getChildren().addAll(rows, said);
            paint();
        }

        public T chosen() {
            return chosen;
        }

        /** For a narrow place: the answers stay on one line, closer to their words. */
        public Segments<T> tight() {
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).setMinWidth(Math.ceil(Flow.width(cells.get(i).words(), SEGMENT)) + 16);
            }
            return this;
        }

        private void pick(Cell<T> cell) {
            if (cell.locked() != null) {
                tell(cell.locked(), "warn");
                return;
            }
            choose(cell.value());
            if (onPick != null) {
                onPick.accept(cell.value());
            }
        }

        /** Chosen from elsewhere: nobody is told. */
        public void choose(T value) {
            chosen = value;
            paint();
        }

        /** Another sentence under the row than the one of its answer. */
        public void tell(String words, String tone) {
            said.setText(words == null ? "" : words);
            tone(said, tone);
            show(said, !said.getText().isEmpty());
        }

        private void paint() {
            tell("", "");
            for (int i = 0; i < buttons.size(); i++) {
                Button button = buttons.get(i);
                button.getStyleClass().remove("sheet-segment-on");
                if (Objects.equals(cells.get(i).value(), chosen)) {
                    button.getStyleClass().add("sheet-segment-on");
                    tell(cells.get(i).said(), "");
                }
            }
        }
    }

    // Yes or no

    /** A small square and what it is about. */
    public static final class Check extends HBox {
        private final Region box = new Region();
        private final Consumer<Boolean> onFlip;
        private boolean on;

        /** @param said what is told of it in a lower voice, or empty */
        public Check(String words, String said, boolean on, Consumer<Boolean> onFlip) {
            super(12);
            this.on = on;
            this.onFlip = onFlip;
            box.getStyleClass().add("sheet-box");
            box.setMinSize(14, 14);
            box.setPrefSize(14, 14);
            box.setMaxSize(14, 14);
            getChildren().addAll(box, words(words));
            if (said != null && !said.isEmpty()) {
                getChildren().add(quiet(said));
            }
            setAlignment(Pos.CENTER_LEFT);
            getStyleClass().add("sheet-check");
            setCursor(Cursor.HAND);
            setFocusTraversable(true);
            setOnMouseClicked(event -> flip());
            setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.SPACE) {
                    flip();
                    event.consume();
                }
            });
            paint();
        }

        public boolean on() {
            return on;
        }

        /** Put on or off by something else than a click. */
        public void put(boolean its) {
            on = its;
            paint();
        }

        private void flip() {
            on = !on;
            paint();
            if (onFlip != null) {
                onFlip.accept(on);
            }
        }

        private void paint() {
            box.getStyleClass().remove("sheet-box-on");
            if (on) {
                box.getStyleClass().add("sheet-box-on");
            }
        }
    }
}
