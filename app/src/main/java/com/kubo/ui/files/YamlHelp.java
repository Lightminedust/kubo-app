package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Kind;
import com.kubo.docker.Hints.Said;
import com.kubo.shell.ShellCompletion.Item;
import com.kubo.shell.ShellCompletion.ItemKind;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import com.kubo.ui.files.Insight.Fault;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/** What helps to write a file of Docker, in whichever editor it is: what fits under the caret, its lines, and what is wrong in it. */
final class YamlHelp {

    private static final String STEP = "  ";

    private final TextArea area;
    private final ShellOverlay overlay;
    private final CompletionBox box;
    private final Pane layer;
    private final Supplier<Insight> insight;
    /** The image whose versions were asked for, so that nobody asks twice. */
    private String asked = "";

    /** @param insight what is known of the file, which may become another one when it is read again */
    YamlHelp(TextArea area, ShellOverlay overlay, Pane layer, Supplier<Insight> insight) {
        this.area = area;
        this.overlay = overlay;
        this.layer = layer;
        this.insight = insight;
        box = new CompletionBox(this::take);
        layer.getChildren().add(box);
    }

    CompletionBox box() {
        return box;
    }

    /** @return whether a key was for the proposals or for the lines, and not for the text itself */
    boolean key(KeyEvent event) {
        if (box.showing()) {
            switch (event.getCode()) {
                case DOWN -> {
                    box.move(1);
                    return true;
                }
                case UP -> {
                    box.move(-1);
                    return true;
                }
                case TAB, ENTER -> {
                    if (box.take()) {
                        return true;
                    }
                }
                case ESCAPE -> {
                    box.hide();
                    return true;
                }
                case LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN -> box.hide();
                default -> {
                }
            }
        }
        if (!area.isEditable()) {
            return false;
        }
        if (event.isControlDown() && event.getCode() == KeyCode.SPACE) {
            propose(true, false);
            return true;
        }
        if (event.getCode() == KeyCode.ENTER && !event.isShortcutDown() && !event.isShiftDown()) {
            newLine();
            return true;
        }
        if (event.getCode() == KeyCode.TAB && !event.isShortcutDown()) {
            tab(event.isShiftDown());
            return true;
        }
        return false;
    }

    // Proposals

    /**
     * @param wanted whether somebody asked for them, else they show only when something was typed that they answer to
     * @param typed  whether one letter was typed just now
     */
    void propose(boolean wanted, boolean typed) {
        boolean shown = box.showing();
        Ask ask = area.getSelection().getLength() > 0 || !area.isEditable() ? null : insight.get().ask(area.getText(), area.getCaretPosition());
        if (ask == null || !wanted && !shown && !(typed && (!ask.typed().isEmpty() || ask.value()))) {
            box.hide();
            return;
        }
        Point2D at = layer.sceneToLocal(overlay.localToScene(overlay.caretPoint()));
        if (!ask.image().isEmpty()) {
            box.waitFor(t("versions of {0}…", ask.image()), at.getX(), at.getY());
            if (!asked.equals(ask.image())) {
                asked = ask.image();
                insight.get().versions(ask.image(), () -> {
                    asked = "";
                    if (box.showing()) {
                        propose(true, false);
                    }
                });
            }
            return;
        }
        List<Hint> hints = ask.hints();
        if (hints.isEmpty() || !wanted && hints.size() == 1 && hints.get(0).label().equals(ask.typed())) {
            box.hide();
            return;
        }
        box.show(hints.stream().map(one -> new Item(one.insert(), one.label(), one.said(), true, sign(one.kind()), null)).toList(), at.getX(),
                at.getY());
    }

    private static ItemKind sign(Kind kind) {
        return switch (kind) {
            case KEY -> ItemKind.KEY;
            case VALUE -> ItemKind.VALUE;
            case NAME -> ItemKind.NAME;
            case READY -> ItemKind.SNIPPET;
        };
    }

    private void take(Item item) {
        int caret = area.getCaretPosition();
        Ask ask = insight.get().ask(area.getText(), caret);
        if (ask == null) {
            return;
        }
        int mark = item.insert().indexOf(Hints.CARET);
        String insert = item.insert().replace(String.valueOf(Hints.CARET), "");
        area.replaceText(ask.from(), caret, insert);
        area.positionCaret(ask.from() + (mark >= 0 ? mark : insert.length()));
        if (mark >= 0) {
            // What goes there is proposed at once, when it is known.
            Platform.runLater(() -> propose(false, true));
        }
    }

    // Lines

    /** A new line stands where the next word goes: under a key that opens, beside the one before otherwise. */
    void newLine() {
        String text = area.getText();
        int caret = area.getSelection().getStart();
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String line = text.substring(start, caret);
        String indent = line.substring(0, line.length() - line.stripLeading().length());
        String said = line.strip();
        if (insight.get().look() == YamlLook.JSON) {
            boolean opens = said.endsWith("{") || said.endsWith("[");
            char next = area.getSelection().getEnd() < text.length() ? text.charAt(area.getSelection().getEnd()) : '\n';
            if (opens && (next == '}' || next == ']')) {
                area.replaceSelection("\n" + indent + STEP + "\n" + indent);
                area.positionCaret(area.getCaretPosition() - indent.length() - 1);
            } else {
                area.replaceSelection("\n" + indent + (opens ? STEP : ""));
            }
            return;
        }
        if (insight.get().look() == YamlLook.POSTGRES || insight.get().look() == YamlLook.MYSQL) {
            area.replaceSelection("\n" + indent + (said.endsWith("(") ? STEP : ""));
            return;
        }
        if (insight.get().look() == YamlLook.DOCKERFILE) {
            area.replaceSelection("\n" + (said.endsWith("\\") && indent.isEmpty() ? STEP + STEP : said.endsWith("\\") ? indent : ""));
            return;
        }
        if (said.equals("-")) {
            // An empty thing ends the list.
            area.replaceText(start, area.getSelection().getEnd(), indent.length() >= 2 ? indent.substring(2) : "");
            return;
        }
        boolean thing = said.startsWith("- ");
        boolean key = said.matches("(?:- +)*(\"[^\"]*\"|'[^']*'|[^\\s#:\"'\\[{][^:#]*?)\\s*:(\\s.*)?");
        boolean opens = said.endsWith(":") || said.matches(".*[|>][-+0-9]*");
        String next = indent + (thing && key ? STEP : "") + (opens ? STEP : "") + (thing && !key ? "- " : "");
        area.replaceSelection("\n" + next);
    }

    /** A tab is no indentation to YAML: it is two spaces, or two less, on each line that is selected. */
    void tab(boolean back) {
        String text = area.getText();
        int from = area.getSelection().getStart();
        int to = area.getSelection().getEnd();
        if (!back && from == to) {
            area.replaceSelection(STEP);
            return;
        }
        int start = text.lastIndexOf('\n', from - 1) + 1;
        int end = text.indexOf('\n', Math.max(start, to > from && text.charAt(to - 1) == '\n' ? to - 1 : to));
        end = end < 0 ? text.length() : end;
        List<String> lines = new ArrayList<>();
        for (String line : text.substring(start, end).split("\n", -1)) {
            lines.add(!back ? line.isBlank() ? line : STEP + line : line.startsWith(STEP) ? line.substring(2) : line.stripLeading().isEmpty() ? ""
                    : line.startsWith(" ")
                    ? line.substring(1) : line);
        }
        String moved = String.join("\n", lines);
        if (moved.equals(text.substring(start, end))) {
            return;
        }
        area.replaceText(start, end, moved);
        if (from == to) {
            area.positionCaret(Math.max(start, from + moved.length() - (end - start)));
        } else {
            area.selectRange(start, start + moved.length());
        }
    }

    // What is wrong, and what a line sets

    /** The colour of the bar beside a line, null for none. */
    Color bar(int line) {
        Color worst = null;
        for (Fault one : insight.get().faults()) {
            if (one.line() == line) {
                worst = one.grave() ? KuboCard.RED : worst == null ? KuboCard.AMBER : worst;
            }
        }
        return worst;
    }

    List<ShellOverlay.Mark> marks() {
        return insight.get().faults().stream().filter(one -> one.line() > 0 && one.grave())
                .map(one -> new ShellOverlay.Mark(one.line(), 0, KuboCard.RED)).toList();
    }

    /** What is said of the line of the caret: what is wrong there and its cure, else what it sets. */
    List<Node> line(int line) {
        List<Fault> its = insight.get().faults().stream().filter(one -> one.line() == line).toList();
        if (!its.isEmpty()) {
            Fault one = its.stream().filter(Fault::grave).findFirst().orElse(its.get(0));
            List<Node> all = new ArrayList<>(List.of(words(one.words(), one.grave() ? KuboCard.RED : KuboCard.AMBER, true)));
            if (!one.cure().isEmpty() && area.isEditable()) {
                all.add(Sheet.link(one.cure(), one.act()));
            }
            return all;
        }
        Said said = insight.get().said(area.getText(), Math.min(area.getCaretPosition(), area.getLength()));
        return said == null ? List.of() : List.of(words(said.key(), KuboCard.GREY, false), words(said.words(), ScriptLook.COMMENT, true));
    }

    private static Label words(String words, Color colour, boolean shrinks) {
        Label label = new Label(words);
        label.getStyleClass().add("editor-status");
        Worn.style(label, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        label.setMinWidth(shrinks ? 0 : Region.USE_PREF_SIZE);
        label.setTextOverrun(OverrunStyle.ELLIPSIS);
        return label;
    }
}
