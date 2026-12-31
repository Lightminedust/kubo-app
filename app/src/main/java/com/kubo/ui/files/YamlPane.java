package com.kubo.ui.files;

import com.kubo.ui.look.Brush;

import java.util.Set;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

/**
 * The text of a file of Docker where it is drawn: in the colours of the drawing, with what can be written there under the caret. What
 * is typed goes to whoever holds the file.
 */
public final class YamlPane extends VBox {

    private static final Font FONT = Font.font("Consolas", 13);
    private static final Font NUMBERS = Font.font("Consolas", 11);
    // Must match ".editor-area .content" in the stylesheet.
    private static final double TOP = 10;
    private static final double MARGIN = 46;

    private final TextArea area = new TextArea();
    private final Canvas margin = new Canvas();
    private final ShellOverlay overlay;
    private final YamlHelp help;
    private final HBox line = new HBox(14);
    private final double height = AreaLines.of(FONT).height();
    private final PauseTransition proposing = new PauseTransition(Duration.millis(90));
    private final PauseTransition telling = new PauseTransition(Duration.millis(250));
    private final Insight insight;
    private boolean typedOne;
    private boolean given;
    private Consumer<Integer> onLine = line -> { };
    private int lineWas;

    /** @param typed gets the whole text a moment after it was typed */
    public YamlPane(Insight insight, Consumer<String> typed) {
        this.insight = insight;
        area.getStyleClass().add("editor-area");
        // The margin and the colours are drawn with this font: the area keeps that very one, whatever a sheet says.
        // Code keeps its columns in every look, and stays under the coloured copy laid over it.
        area.setStyle("-fx-font-family: \"Consolas\"; -fx-font-size: 13px;");
        area.setWrapText(false);
        overlay = new ShellOverlay(area, FONT, insight.look().cutter(), ScriptLook.WORD);
        Pane layer = new Pane();
        layer.setPickOnBounds(false);
        help = new YamlHelp(area, overlay, layer, () -> insight);
        StackPane text = new StackPane(area, overlay, layer);
        text.setMinSize(0, 0);
        HBox.setHgrow(text, Priority.ALWAYS);
        Pane beside = new Pane(margin);
        beside.setMinWidth(MARGIN);
        beside.setPrefWidth(MARGIN);
        margin.setWidth(MARGIN);
        margin.heightProperty().bind(beside.heightProperty());
        margin.heightProperty().addListener((observable, before, now) -> draw());
        margin.setOnMouseClicked(event -> go((int) ((event.getY() + area.getScrollTop() - TOP) / height) + 1));
        HBox body = new HBox(beside, text);
        body.setMinHeight(0);
        VBox.setVgrow(body, Priority.ALWAYS);
        line.getStyleClass().add("bench-line-said");
        line.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(body, line);
        setMinSize(0, 0);

        proposing.setOnFinished(event -> help.propose(false, typedOne));
        telling.setOnFinished(event -> typed.accept(area.getText()));
        area.textProperty().addListener((observable, before, now) -> {
            overlay.setText(now);
            draw();
            if (given) {
                return;
            }
            typedOne = before != null && now.length() == before.length() + 1;
            telling.playFromStart();
            if (typedOne || help.box().showing()) {
                proposing.playFromStart();
            }
        });
        area.caretPositionProperty().addListener((observable, before, now) -> {
            draw();
            line();
            int its = caretLine();
            if (its != lineWas && !given) {
                lineWas = its;
                onLine.accept(its);
            }
        });
        area.scrollTopProperty().addListener((observable, before, now) -> draw());
        area.focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                help.box().hide();
            }
        });
        area.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
    }

    private void key(KeyEvent event) {
        if (help.key(event)) {
            event.consume();
        }
    }

    /** @param onLine gets the line the caret goes to, counted from 1 */
    public void setOnLine(Consumer<Integer> onLine) {
        this.onLine = onLine;
    }

    /** The text as it is now, when it was changed elsewhere: the first line that is another one is in sight. */
    public void text(String text) {
        String was = area.getText();
        if (was.equals(text)) {
            told();
            return;
        }
        double scroll = area.getScrollTop();
        help.box().hide();
        int same = 0;
        while (same < was.length() && same < text.length() && was.charAt(same) == text.charAt(same)) {
            same++;
        }
        given = true;
        area.setText(text);
        area.positionCaret(was.isEmpty() ? 0 : text.lastIndexOf('\n', Math.max(0, same - 1)) + 1);
        given = false;
        area.setScrollTop(scroll);
        told();
        if (!was.isEmpty()) {
            Platform.runLater(() -> see(caretLine()));
        }
    }

    /** Nothing can be written in it. */
    public void setReadOnly(boolean readOnly) {
        area.setEditable(!readOnly);
    }

    /** What is typed and not told yet is told at once. */
    public void rest(Consumer<String> typed) {
        if (telling.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            telling.stop();
            typed.accept(area.getText());
        }
    }

    /** What is wrong in it was looked for again. */
    public void told() {
        overlay.setMarks(help.marks());
        draw();
        line();
    }

    public int caret() {
        return Math.min(area.getCaretPosition(), area.getLength());
    }

    /** Written where the caret is, in the place of what is selected. */
    public void insert(String its) {
        area.replaceSelection(its);
        area.requestFocus();
    }

    /** The caret at the start of a line, counted from 1, and the line in sight. */
    public void go(int wanted) {
        String text = area.getText();
        int start = 0;
        int at = 1;
        while (at < wanted) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                break;
            }
            start = end + 1;
            at++;
        }
        int its = at;
        area.positionCaret(start);
        area.requestFocus();
        Platform.runLater(() -> see(its));
    }

    private void see(int its) {
        double y = TOP + (its - 1) * height;
        if (y < area.getScrollTop() + height || y > area.getScrollTop() + area.getHeight() - height * 3) {
            area.setScrollTop(Math.max(0, y - area.getHeight() / 3));
        }
    }

    private int caretLine() {
        return (int) area.getText().substring(0, Math.min(area.getCaretPosition(), area.getLength())).chars().filter(one -> one == '\n').count() + 1;
    }

    private void line() {
        line.getChildren().setAll(help.line(caretLine()));
    }

    private void draw() {
        double high = margin.getHeight();
        Brush gc = Brush.of(margin);
        gc.clearRect(0, 0, MARGIN, high);
        gc.setFont(NUMBERS);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setTextBaseline(VPos.CENTER);
        int caret = caretLine();
        int lines = (int) area.getText().chars().filter(one -> one == '\n').count() + 1;
        // The text goes back to its top when it holds again, and does not always say so.
        double top = Math.max(0, Math.min(area.getScrollTop(), lines * height + 2 * TOP - area.getHeight()));
        Set<Integer> changed = insight.changed();
        for (int i = Math.max(1, (int) ((top - TOP) / height)); i <= lines; i++) {
            double y = TOP + (i - 1) * height - top;
            if (y > high) {
                break;
            }
            gc.setFill(i == caret ? Color.web("#f4f4f7") : Color.web("#4a4a57"));
            gc.fillText(String.valueOf(i), MARGIN - 12, y + height / 2);
            if (changed.contains(i)) {
                gc.setFill(Color.web("#ff3fd8"));
                gc.fillRect(MARGIN - 4, y + 1, 2, height - 2);
            }
            Color bar = help.bar(i);
            if (bar != null) {
                gc.setFill(bar);
                gc.fillRect(0, y + 2, 2, height - 4);
            }
        }
    }

    /** What is known grew since something was typed: it may be proposed now. */
    public void known() {
        if (area.getScene() != null && area.getScene().getFocusOwner() == area) {
            help.propose(false, true);
        }
    }

    /** Only for the previews: the proposals as they show with the caret at this place. */
    public void proposeAt(int caret) {
        area.positionCaret(caret);
        applyCss();
        layout();
        help.propose(true, true);
        applyCss();
        layout();
        overlay.paintNow();
        draw();
    }

    /** Only for the previews: painted now, rather than at the next pulse. */
    public void settle(int caret) {
        area.positionCaret(caret);
        applyCss();
        layout();
        overlay.paintNow();
        told();
    }

    Node area() {
        return area;
    }
}
