package com.kubo.ui.files;

import com.kubo.shell.ShellLexer;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.TextArea;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * The script's text in colour, drawn in front of the editor's own text, which is made transparent: the editor
 * keeps typing, selection, undo and scrolling, this only paints each word in the colour of what it is. The caret
 * is drawn here too, since the editor's would take the transparent colour of its text.
 *
 * <p>A script is cut by the shell's lexer; a configuration file by its own, given as a cutter.
 */
final class ShellOverlay extends Pane {

    /** A place to underline: a word the shell or shellcheck found wrong. */
    record Mark(int line, int column, Color colour) {
    }

    /** A piece of the text and its colour. */
    record Piece(int start, int end, Color colour) {
    }

    /** How a shell script is cut and painted. */
    static final java.util.function.Function<String, List<Piece>> SHELL = text -> {
        List<Piece> out = new ArrayList<>();
        for (ShellLexer.Token token : ShellLexer.lex(text)) {
            out.add(new Piece(token.start(), token.end(), ScriptLook.colour(token.kind(), token.text(text))));
        }
        return out;
    };

    private static final int TAB = 8;

    private final TextArea area;
    private final Canvas canvas = new Canvas();
    private final Font font;
    private final double lineHeight;
    private final double ascent;
    private final double charWidth;
    private String text = "";
    private final java.util.function.Function<String, List<Piece>> cutter;
    private final Color plain;
    private List<Piece> tokens = List.of();
    private List<Mark> marks = List.of();
    /** Ranges of the text drawn as dots: secrets kept out of sight, and out of every picture of the screen. */
    private List<int[]> hidden = List.of();
    private int[] lineStarts = {0};
    private boolean queued;

    ShellOverlay(TextArea area, Font font) {
        this(area, font, SHELL, ScriptLook.WORD);
    }

    ShellOverlay(TextArea area, Font font, java.util.function.Function<String, List<Piece>> cutter, Color plain) {
        this.area = area;
        this.cutter = cutter;
        this.plain = plain;
        this.font = font;
        AreaLines lines = AreaLines.of(font);
        this.lineHeight = lines.height();
        this.ascent = lines.ascent();
        Text ruler = new Text("M".repeat(100));
        ruler.setFont(font);
        this.charWidth = ruler.getLayoutBounds().getWidth() / 100;
        getChildren().add(canvas);
        setMouseTransparent(true);
        setManaged(true);
        area.getStyleClass().add("editor-area-coloured");
        area.scrollTopProperty().addListener((observable, before, now) -> repaint());
        area.scrollLeftProperty().addListener((observable, before, now) -> repaint());
        area.caretPositionProperty().addListener((observable, before, now) -> repaint());
        area.anchorProperty().addListener((observable, before, now) -> repaint());
        area.focusedProperty().addListener((observable, before, now) -> repaint());
        area.editableProperty().addListener((observable, before, now) -> repaint());
        area.skinProperty().addListener((observable, before, now) -> Platform.runLater(this::follow));
        Platform.runLater(this::follow);
    }

    /** Follows the text's own place, which moves when it scrolls, so the colours never lag a frame behind. */
    private void follow() {
        Node content = area.lookup(".content");
        if (content != null) {
            content.localToSceneTransformProperty().addListener((observable, before, now) -> repaint());
            content.layoutBoundsProperty().addListener((observable, before, now) -> repaint());
        }
        repaint();
    }

    /** The text as the editor holds it now, cut into words. */
    void setText(String text) {
        this.text = text == null ? "" : text;
        this.tokens = cutter.apply(this.text);
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int k = 0; k < this.text.length(); k++) {
            if (this.text.charAt(k) == '\n') {
                starts.add(k + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        repaint();
    }

    void setHidden(List<int[]> ranges) {
        this.hidden = List.copyOf(ranges);
        repaint();
    }

    boolean hiddenAt(int offset) {
        for (int[] range : hidden) {
            if (offset >= range[0] && offset < range[1]) {
                return true;
            }
        }
        return false;
    }

    void setMarks(List<Mark> marks) {
        this.marks = List.copyOf(marks);
        repaint();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        paintNow();
    }

    /** Paints at the next pulse, once however many things moved. */
    void repaint() {
        if (queued) {
            return;
        }
        queued = true;
        Platform.runLater(() -> {
            queued = false;
            paintNow();
        });
    }

    void paintNow() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);
        Node content = area.lookup(".content");
        Node viewport = area.lookup(".viewport");
        if (!(content instanceof Region region) || viewport == null || getScene() == null || !area.isVisible()) {
            return;
        }
        Point2D origin = sceneToLocal(content.localToScene(0, 0));
        Bounds view = sceneToLocal(viewport.localToScene(viewport.getLayoutBounds()));
        if (origin == null || view == null) {
            return;
        }
        Insets insets = region.getInsets();
        double left = origin.getX() + insets.getLeft();
        double top = origin.getY() + insets.getTop();

        gc.save();
        gc.beginPath();
        gc.rect(view.getMinX(), view.getMinY(), view.getWidth(), view.getHeight());
        gc.clip();
        gc.setFont(font);
        gc.setTextBaseline(VPos.BASELINE);
        gc.setTextAlign(TextAlignment.LEFT);

        int first = Math.max(0, (int) Math.floor((view.getMinY() - top) / lineHeight));
        int last = Math.min(lineStarts.length - 1, (int) Math.ceil((view.getMaxY() - top) / lineHeight));
        int index = firstToken(first < lineStarts.length ? lineStarts[first] : text.length());
        for (int line = first; line <= last; line++) {
            int start = lineStarts[line];
            int end = line + 1 < lineStarts.length ? lineStarts[line + 1] - 1 : text.length();
            double y = top + line * lineHeight;
            while (index < tokens.size() && tokens.get(index).end() <= start) {
                index++;
            }
            paintLine(gc, start, end, index, left, y, view);
        }
        paintMarks(gc, left, top, first, last);
        paintCaret(gc, left, top);
        gc.restore();
    }

    /** One line: each piece in its colour, what no word covers in the plain colour. */
    private void paintLine(GraphicsContext gc, int start, int end, int index, double left, double y, Bounds view) {
        int column = 0;
        int k = start;
        int t = index;
        StringBuilder run = new StringBuilder();
        int runColumn = 0;
        Color runColour = null;
        while (k < end) {
            while (t < tokens.size() && tokens.get(t).end() <= k) {
                t++;
            }
            Piece token = t < tokens.size() && tokens.get(t).start() <= k ? tokens.get(t) : null;
            boolean secret = !hidden.isEmpty() && hiddenAt(k);
            Color colour = secret ? KuboCard.RED : token == null ? plain : token.colour();
            char c = secret && text.charAt(k) != '\t' && text.charAt(k) != '\r' ? '•' : text.charAt(k);
            if (c == '\t' || c == '\r' || colour != runColour) {
                flush(gc, run, runColumn, runColour, left, y, view);
                runColour = colour;
                runColumn = column;
            }
            if (c == '\t') {
                column = (column / TAB + 1) * TAB;
                runColumn = column;
            } else if (c != '\r') {
                if (run.length() == 0) {
                    runColumn = column;
                }
                run.append(c);
                column++;
            }
            k++;
        }
        flush(gc, run, runColumn, runColour, left, y, view);
    }

    private void flush(GraphicsContext gc, StringBuilder run, int column, Color colour, double left, double y,
                       Bounds view) {
        if (run.length() == 0) {
            return;
        }
        double x = left + column * charWidth;
        double width = run.length() * charWidth;
        if (x + width >= view.getMinX() && x <= view.getMaxX() && !run.toString().isBlank()) {
            gc.setFill(colour == null ? plain : colour);
            gc.fillText(run.toString(), x, y + ascent);
        }
        run.setLength(0);
    }

    private void paintMarks(GraphicsContext gc, double left, double top, int first, int last) {
        gc.setLineWidth(1);
        for (Mark mark : marks) {
            int line = mark.line() - 1;
            if (line < first || line > last || line >= lineStarts.length) {
                continue;
            }
            int start = lineStarts[line];
            int end = line + 1 < lineStarts.length ? lineStarts[line + 1] - 1 : text.length();
            int from = mark.column() <= 0 ? firstVisible(start, end) : Math.min(end, start + mark.column() - 1);
            int to = mark.column() <= 0 ? end : wordEnd(from, end);
            if (to <= from) {
                to = Math.min(end, from + 1);
            }
            double x1 = left + columnOf(start, from) * charWidth;
            double x2 = left + columnOf(start, to) * charWidth;
            double y = top + line * lineHeight + lineHeight - 1.5;
            gc.setStroke(mark.colour());
            // A dotted hairline: the word stays readable above it.
            for (double x = x1; x < x2; x += 3) {
                gc.strokeLine(x, y + 0.5, Math.min(x + 1.5, x2), y + 0.5);
            }
        }
    }

    private void paintCaret(GraphicsContext gc, double left, double top) {
        if (!area.isFocused() || !area.isEditable()) {
            return;
        }
        int caret = Math.min(area.getCaretPosition(), text.length());
        int line = lineOf(caret);
        double x = left + columnOf(lineStarts[line], caret) * charWidth;
        double y = top + line * lineHeight;
        gc.setFill(KuboCard.CYAN);
        gc.fillRect(Math.round(x) - 0.5, y + 1, 2, lineHeight - 1);
    }

    private int firstVisible(int start, int end) {
        int k = start;
        while (k < end && (text.charAt(k) == ' ' || text.charAt(k) == '\t')) {
            k++;
        }
        return k;
    }

    private int wordEnd(int from, int end) {
        int k = from;
        while (k < end && " \t\r;|&()".indexOf(text.charAt(k)) < 0) {
            k++;
        }
        return k;
    }

    /** The column a place of a line is shown at, tabs counted to the next stop. */
    int columnOf(int lineStart, int at) {
        int column = 0;
        for (int k = lineStart; k < at && k < text.length(); k++) {
            char c = text.charAt(k);
            if (c == '\t') {
                column = (column / TAB + 1) * TAB;
            } else if (c != '\r') {
                column++;
            }
        }
        return column;
    }

    /** Where the caret is on the screen, in this pane's coordinates, for the list of proposals. */
    Point2D caretPoint() {
        Node content = area.lookup(".content");
        if (!(content instanceof Region region)) {
            return new Point2D(0, 0);
        }
        Point2D origin = sceneToLocal(content.localToScene(0, 0));
        int caret = Math.min(area.getCaretPosition(), text.length());
        int line = lineOf(caret);
        return new Point2D(origin.getX() + region.getInsets().getLeft()
                + columnOf(lineStarts[line], caret) * charWidth,
                origin.getY() + region.getInsets().getTop() + (line + 1) * lineHeight);
    }

    private int lineOf(int position) {
        int index = java.util.Arrays.binarySearch(lineStarts, position);
        return index >= 0 ? index : Math.max(0, -index - 2);
    }

    private int firstToken(int offset) {
        int low = 0;
        int high = tokens.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (tokens.get(middle).end() <= offset) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
