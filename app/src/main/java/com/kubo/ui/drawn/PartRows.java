package com.kubo.ui.drawn;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/**
 * The settings beside a drawing, one line for each thing with what it is now. The line that is opened has what changes it, and the
 * drawing follows as it is changed.
 *
 * @param <P> what the settings are cut in
 */
public abstract class PartRows<P> extends VBox {

    /**
     * What a line says.
     *
     * @param tone  the style of what is wrong or to be looked at, empty for the usual one
     * @param shown whether there is such a line now
     */
    public record Told(String name, String said, String tone, boolean shown) {
        public Told(String name, String said) {
            this(name, said, "", true);
        }
    }

    /** The least and the most a line leaves to what it is called. */
    private static final double NAMED = 100;
    private static final double AT_MOST = 150;
    /** How long what is typed may be to stand beside its name, and how long a line of it is under it. */
    private static final double BESIDE = 250;
    private static final double ACROSS = 330;

    protected static final String BAD = "bench-bad";
    protected static final String WARN = "bench-warn";

    private final VBox rows = new VBox();
    private final ScrollPane scroll = new ScrollPane(rows);
    private final Map<P, Row> lines = new LinkedHashMap<>();
    private P open;
    private double named = NAMED;
    /** Something was typed since the open part was made. */
    private boolean typed;
    /** What is put in a field now was not typed. */
    private boolean silent;
    private final ChangeListener<Node> goes = (observable, before, now) -> left(before);
    /** The secrets that are shown as they are, by the name of the variable. */
    private final List<String> seen = new ArrayList<>();
    private Runnable onOpen = () -> { };

    protected PartRows() {
        getStyleClass().add("bench");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        setMinHeight(0);
        getChildren().add(scroll);
        rows.widthProperty().addListener((observable, before, now) -> tell());
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) {
                before.focusOwnerProperty().removeListener(goes);
            }
            if (now != null) {
                now.focusOwnerProperty().addListener(goes);
            }
        });
    }

    protected abstract Told told(P part);

    /** What changes one of them. */
    protected abstract List<Node> inside(P part);

    /** The one that is open as long as nothing was asked for, null for none. */
    protected P usual() {
        return null;
    }

    /** What is under the last line, null for nothing. */
    protected abstract Node last();

    /** What is over the first line, null for nothing. */
    protected Node first() {
        return null;
    }

    /** What is typed next is another change. */
    protected abstract void rest();

    /** Another line is opened by hand: whatever was looked for in the one before is not any more. */
    protected void forget() {
    }

    /** One line: what it is called, what it is set to, and once it is opened what changes it. */
    private final class Row extends VBox {
        private final P part;
        private final Label name = new Label();
        private final Label said = new Label();
        private final VBox inside = new VBox(9);

        Row(P part) {
            this.part = part;
            name.getStyleClass().add("bench-name");
            said.getStyleClass().add("bench-said");
            said.setMinWidth(0);
            said.setMnemonicParsing(false);
            HBox.setHgrow(said, Priority.ALWAYS);
            HBox head = new HBox(name, said);
            head.setAlignment(Pos.CENTER_LEFT);
            head.getStyleClass().add("bench-head");
            head.setOnMouseClicked(event -> turn(part.equals(open) ? null : part));
            inside.getStyleClass().add("bench-inside");
            getStyleClass().add("bench-row");
            getChildren().addAll(head, inside);
        }

        void tell() {
            Told its = told(part);
            name.setText(its.name());
            name.setMinWidth(named);
            name.setPrefWidth(named);
            said.setText(Flow.whole(its.said(), FineSigns.LINE, rows.getWidth() > 0 ? rows.getWidth() - named - 6 : 260));
            said.getStyleClass().removeAll(BAD, WARN);
            if (!its.tone().isEmpty()) {
                said.getStyleClass().add(its.tone());
            }
            Sheet.show(this, its.shown());
        }

        void fill(boolean on) {
            Sheet.show(inside, on);
            getStyleClass().remove("bench-open");
            inside.getChildren().clear();
            if (on) {
                getStyleClass().add("bench-open");
                inside.getChildren().setAll(inside(part));
            }
        }
    }

    /** Every line says what it is now, and what they are set to stands under one another. */
    private void tell() {
        named = Math.min(AT_MOST, Math.max(NAMED, lines.keySet().stream().map(this::told).filter(Told::shown)
                .mapToDouble(its -> Math.ceil(Flow.width(its.name(), FineSigns.LINE)) + 14).max().orElse(NAMED)));
        lines.values().forEach(Row::tell);
    }

    // What is shown

    /** @param parts what there is now, null for those that were there; @param part the one that is opened, null to leave it as it is */
    protected final void show(List<P> parts, P part) {
        if (parts != null) {
            seen.clear();
            lines.clear();
            parts.forEach(one -> lines.put(one, new Row(one)));
            rows.getChildren().setAll(lines.values());
            Node first = first();
            if (first != null) {
                first.getStyleClass().add("bench-first");
                rows.getChildren().add(0, first);
            }
            Node last = last();
            if (last != null) {
                rows.getChildren().add(last);
            }
            open = part;
        } else if (part != null) {
            open = part;
        }
        tell();
        lines.values().forEach(row -> row.fill(row.part.equals(open)));
        typed = false;
        if (part != null) {
            Platform.runLater(this::reveal);
        }
        onOpen.run();
    }

    /** Told whenever another line may be open than before. */
    public final void setOnOpen(Runnable onOpen) {
        this.onOpen = onOpen;
    }

    /** Whether another line is open than the usual one. */
    public final boolean moved() {
        return open != null && !open.equals(usual()) && lines.get(open) != null && lines.get(open).isVisible();
    }

    /** The usual line again. */
    public final void usually() {
        turn(usual());
    }

    /** Nothing was shown yet. */
    protected final boolean empty() {
        return lines.isEmpty();
    }

    protected final boolean has(P part) {
        return lines.containsKey(part);
    }

    /** What is told changed: it is said again, and what is being typed is left alone. */
    public final void refresh() {
        tell();
        if (!typing()) {
            again();
        }
        onOpen.run();
    }

    private boolean typing() {
        return typed && getScene() != null && getScene().getFocusOwner() instanceof TextInputControl input && within(input);
    }

    private boolean within(Node node) {
        for (Node one = node; one != null; one = one.getParent()) {
            if (one == rows) {
                return true;
            }
        }
        return false;
    }

    /** Makes the open part again from what is there now, with the place one was in. */
    protected final void again() {
        Row row = open == null ? null : lines.get(open);
        if (row == null) {
            return;
        }
        Node owner = getScene() == null ? null : getScene().getFocusOwner();
        TextInputControl its = owner instanceof TextInputControl input && within(owner) ? input : null;
        int from = its == null ? 0 : its.getAnchor();
        int to = its == null ? 0 : its.getCaretPosition();
        typed = false;
        row.fill(true);
        if (its != null && its.getId() != null && find(row, its.getId()) instanceof TextInputControl input) {
            // A field takes no key before it has its looks, and selects all it holds when it gets them: that is over with here.
            row.applyCss();
            input.requestFocus();
            input.selectRange(Math.min(from, input.getLength()), Math.min(to, input.getLength()));
        }
    }

    private static Node find(Node from, String id) {
        if (id.equals(from.getId())) {
            return from;
        }
        if (from instanceof Parent parent) {
            for (Node one : parent.getChildrenUnmodifiable()) {
                Node its = find(one, id);
                if (its != null) {
                    return its;
                }
            }
        }
        return null;
    }

    private void turn(P part) {
        rest();
        forget();
        open = part;
        typed = false;
        lines.values().forEach(row -> row.fill(row.part.equals(open)));
        reveal();
        onOpen.run();
    }

    private void reveal() {
        Row row = open == null ? null : lines.get(open);
        if (row == null) {
            return;
        }
        rows.applyCss();
        rows.layout();
        double view = scroll.getViewportBounds().getHeight();
        double all = rows.getHeight();
        double top = row.getBoundsInParent().getMinY();
        double end = row.getBoundsInParent().getMaxY();
        if (all > view && view > 0) {
            double from = scroll.getVvalue() * (all - view);
            double to = top < from || end - top > view ? top : end > from + view ? end - view : from;
            scroll.setVvalue(Math.max(0, Math.min(1, to / (all - view))));
        }
    }

    /** Only for the previews: how far it is scrolled. */
    public final void scrollForPreview(double to) {
        scroll.setVvalue(to);
    }

    // Its pieces

    /** One change that is done at once, whatever is done next. */
    protected final void once(BooleanSupplier act) {
        rest();
        typed = false;
        if (act.getAsBoolean()) {
            again();
        }
    }

    /** What is typed changes the files as it is typed. */
    protected final TextField field(String id, String value, String prompt, double wide, Consumer<String> act) {
        return field(new TextField(value), id, prompt, wide, act);
    }

    protected final <F extends TextField> F field(F field, String id, String prompt, double wide, Consumer<String> act) {
        field.setId(id);
        field.setPromptText(prompt);
        field.getStyleClass().add("kfield");
        field.setMinWidth(30);
        if (wide > 0) {
            field.setPrefWidth(wide);
            field.setMaxWidth(wide);
        } else {
            HBox.setHgrow(field, Priority.ALWAYS);
            field.setMaxWidth(Double.MAX_VALUE);
        }
        listen(field, act);
        return field;
    }

    /** A name and what is typed for it, beside it, or under it on all the width when it is long. */
    protected final Node named(String name, String id, String value, String prompt, Consumer<String> act) {
        double wide = Flow.width(value, FineSigns.LINE);
        if (wide <= BESIDE) {
            return line(title(name), field(id, value, prompt, 0, act));
        }
        if (wide <= ACROSS) {
            return new VBox(3, quiet(name), line(field(id, value, prompt, 0, act)));
        }
        // It is still one line for whoever reads it: it only goes on under itself.
        TextArea area = area(id, value, (int) Math.ceil(wide / ACROSS), text -> act.accept(text.replaceAll("\\s*\\n\\s*", " ")));
        area.setWrapText(true);
        area.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                event.consume();
            }
        });
        return new VBox(6, quiet(name), area);
    }

    /** What is written on several lines, as it stands in the file. */
    protected final TextArea area(String id, String value, int lines, Consumer<String> act) {
        TextArea area = new TextArea(value);
        area.setId(id);
        area.getStyleClass().add("kfield");
        area.setPrefRowCount(Math.min(14, Math.max(2, lines)));
        area.setPrefColumnCount(10);
        area.setMinHeight(Region.USE_PREF_SIZE);
        listen(area, act);
        return area;
    }

    /** @param act null when the field is listened to by whoever made it */
    private void listen(TextInputControl field, Consumer<String> act) {
        field.textProperty().addListener((observable, before, now) -> {
            if (silent) {
                return;
            }
            typed = true;
            if (act != null) {
                act.accept(now);
            }
        });
    }

    /** What was typed counts once one goes to another field, and that one is made again from it; another window in front changes nothing. */
    private void left(Node before) {
        if (typed && before instanceof TextInputControl && within(before)) {
            Platform.runLater(() -> {
                rest();
                if (typed && !(getScene() != null && getScene().getFocusOwner() == before)) {
                    again();
                }
            });
        }
    }

    /** A value, hidden when it is a secret until somebody asks to see it. */
    protected final Node value(String id, String name, String now, boolean secret, String prompt, Consumer<String> act) {
        if (!secret || seen.contains(name)) {
            return field(id, now, prompt, 0, act);
        }
        PasswordField hidden = field(new PasswordField(), id, prompt, 0, act);
        put(hidden, now);
        Button eye = Sheet.link(com.kubo.i18n.Words.t("show"), () -> {
            seen.add(name);
            again();
        });
        HBox both = line(hidden, eye);
        HBox.setHgrow(both, Priority.ALWAYS);
        return both;
    }

    /** Put there by Kubo, not typed by somebody. */
    protected final void put(TextField field, String value) {
        silent = true;
        field.setText(value);
        silent = false;
    }

    protected static void wrong(TextField field, boolean wrong) {
        field.getStyleClass().remove("bench-wrong");
        if (wrong) {
            field.getStyleClass().add("bench-wrong");
        }
    }

    protected static HBox line(Node... nodes) {
        HBox line = new HBox(8, nodes);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    protected static Label quiet(String words) {
        Label label = new Label(words);
        label.getStyleClass().add("bench-quiet");
        label.setMinWidth(Region.USE_PREF_SIZE);
        label.setMnemonicParsing(false);
        return label;
    }

    /** A word beside a field, always as wide as the others. */
    protected static Label title(String words) {
        Label label = quiet(words);
        label.setMinWidth(86);
        label.setPrefWidth(86);
        return label;
    }

    protected static Button cross(Runnable act) {
        Button cross = new Button("×");
        cross.getStyleClass().setAll("button", "bench-cross");
        cross.setMinWidth(Region.USE_PREF_SIZE);
        cross.setOnAction(event -> act.run());
        return cross;
    }

    protected static Button more(String words, Runnable act) {
        Button more = new Button("+  " + words);
        more.getStyleClass().setAll("button", "bench-more");
        more.setMnemonicParsing(false);
        more.setOnAction(event -> act.run());
        return more;
    }

    /** A quiet word at the end of a line, that opens what it names. */
    protected static Button word(String words, Runnable act) {
        Button word = new Button(words);
        word.getStyleClass().setAll("button", "bench-word");
        word.setMnemonicParsing(false);
        word.setMinWidth(Region.USE_PREF_SIZE);
        word.setOnAction(event -> act.run());
        return word;
    }

    /** One of two things, that a click turns into the other. */
    protected static Button chip(String words, Color colour, double wide, Runnable act) {
        Button chip = new Button(words);
        chip.getStyleClass().setAll("button", "bench-chip");
        chip.setMnemonicParsing(false);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        if (wide > 0) {
            chip.setPrefWidth(wide);
        }
        String ink = KuboCard.hex(colour);
        Worn.style(chip, "-fx-text-fill: " + ink + "; -fx-border-color: " + ink + "; -fx-background-color: " + KuboCard.rgba(colour, 0.12) + ";");
        chip.setOnAction(event -> act.run());
        return chip;
    }

    protected static Region gap() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }

    /** One thing of a list. @param on it is the one that was asked for */
    protected static void mark(HBox row, boolean on) {
        row.getStyleClass().add("bench-item");
        if (on) {
            row.getStyleClass().add("bench-asked");
        }
    }

    /** What is wrong, said on as many lines as it needs, and the word of what is done about it. */
    protected static Node fault(String words, boolean grave, String cure, Runnable act) {
        Label said = new Label(words);
        said.getStyleClass().addAll("bench-line", grave ? BAD : WARN);
        said.setWrapText(true);
        said.setMnemonicParsing(false);
        said.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(said, Priority.ALWAYS);
        said.setMaxWidth(Double.MAX_VALUE);
        return line(said, Sheet.link(cure, act));
    }

    /** A name to type, and what is made with it. */
    protected static Node created(String prompt, String id, String good, Consumer<String> act) {
        return created(prompt, id, good, com.kubo.i18n.Words.t("create"), act);
    }

    /** @param word what is clicked once it is typed */
    protected static Node created(String prompt, String id, String good, String word, Consumer<String> act) {
        TextField name = new TextField();
        name.setPromptText(prompt);
        name.setId(id);
        name.getStyleClass().add("kfield");
        HBox.setHgrow(name, Priority.ALWAYS);
        Runnable make = () -> {
            String its = name.getText().strip();
            wrong(name, !its.matches(good));
            if (its.matches(good)) {
                act.accept(its);
            }
        };
        name.setOnAction(event -> make.run());
        return line(name, Sheet.link(word, make));
    }

    /** @return -1 for what is no figure, or one that is more than it may be */
    protected static int number(String text, int most) {
        String its = text.strip();
        if (!its.matches("\\d{1,9}")) {
            return -1;
        }
        int figure = Integer.parseInt(its);
        return figure > most ? -1 : figure;
    }
}
