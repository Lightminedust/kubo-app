package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.shell.ScriptSteps;
import com.kubo.shell.ScriptSteps.Shape;
import com.kubo.shell.ScriptSteps.Step;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * The steps of a script, one row each, hung on the spine of the block that holds them: the comment that names a
 * step, or the code that opens it. A run lights the steps it reaches as it goes, the one it is in drawn in
 * inverse; once it ended, the steps it never reached stay dim, so the branch it took shows, and a run that failed
 * shows the step it stopped in.
 */
final class ScriptStepsView extends Flow {

    private static final double ROW = 20;
    private static final double TOP = 6;
    private static final double INDENT = 16;
    private static final double LEFT = 8;
    private static final Color HAIRLINE = Color.web("#2a2a38");
    private static final Color INK = Color.web("#08080d");

    private final IntConsumer onPick;
    private List<Step> steps = List.of();
    private final Set<Integer> reached = new HashSet<>();
    private int current = -1;
    private boolean traced;
    private boolean ended;
    private boolean failed;
    private int hover = -1;

    ScriptStepsView(IntConsumer onPick) {
        super(0, false);
        this.onPick = onPick;
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hover = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            int at = rowAt(event.getY());
            if (at >= 0) {
                onPick.accept(steps.get(at).from());
            }
        });
        show(List.of());
    }

    /** New steps, after the text changed; what a run lit stays lit while the steps are the same. */
    void show(List<Step> now) {
        if (!now.equals(steps)) {
            steps = now;
            reached.clear();
            current = -1;
            traced = false;
            ended = false;
            failed = false;
        }
        double height = steps.isEmpty() ? 0 : TOP * 2 + steps.size() * ROW;
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);
        setVisible(!steps.isEmpty());
        setManaged(!steps.isEmpty());
        paint();
    }

    boolean isEmpty() {
        return steps.isEmpty();
    }

    /** For tests: the steps drawn. */
    List<Step> steps() {
        return steps;
    }

    /** For tests: whether the last run reached the step with this index. */
    boolean wasReached(int index) {
        return reached.contains(index);
    }

    /** A run begins: nothing reached yet. */
    void began() {
        reached.clear();
        current = -1;
        traced = true;
        ended = false;
        failed = false;
        paint();
    }

    /**
     * The run reached lines: every step holding one is reached, the innermost holding the line it is on is where
     * it is.
     */
    void reached(List<Integer> fresh, int now) {
        for (int line : fresh) {
            for (int k = 0; k < steps.size(); k++) {
                if (steps.get(k).holds(line)) {
                    reached.add(k);
                }
            }
        }
        current = ScriptSteps.at(steps, now);
        paint();
    }

    /** The y of the row the run is in, for keeping it in sight; -1 when none. */
    double currentY() {
        return current < 0 ? -1 : TOP + current * ROW;
    }

    void ended(boolean worked) {
        ended = true;
        failed = !worked;
        if (worked) {
            current = -1;
        }
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (steps.isEmpty()) {
            return;
        }
        // The spine of each block, from its row down to the last row inside it.
        for (int k = 0; k < steps.size(); k++) {
            Step block = steps.get(k);
            if (block.shape() != Shape.BLOCK && block.shape() != Shape.FUNCTION) {
                continue;
            }
            int last = k;
            for (int j = k + 1; j < steps.size() && steps.get(j).from() <= block.to(); j++) {
                last = j;
            }
            if (last == k) {
                continue;
            }
            double x = x(block.depth());
            gc.setStroke(reached.contains(k) && !ended ? KuboCard.CYAN.deriveColor(0, 1, 1, 0.45) : HAIRLINE);
            gc.setLineWidth(1);
            gc.strokeLine(x + 0.5, middle(k) + 5, x + 0.5, middle(last));
        }
        for (int k = 0; k < steps.size(); k++) {
            row(gc, k, w);
        }
    }

    private void row(GraphicsContext gc, int k, double w) {
        Step step = steps.get(k);
        double y = TOP + k * ROW;
        double mid = middle(k);
        double x = x(step.depth());
        boolean here = k == current && !ended;
        boolean stopped = k == current && ended && failed;
        boolean lit = reached.contains(k);
        boolean dim = traced && ended && !lit;

        if (here || stopped) {
            gc.setFill(here ? KuboCard.CYAN : KuboCard.RED.deriveColor(0, 1, 1, 0.22));
            gc.fillRect(x - 6, y + 1, w - x + 4, ROW - 2);
        } else if (k == hover) {
            gc.setFill(Color.web("#ffffff", 0.05));
            gc.fillRect(x - 6, y + 1, w - x + 4, ROW - 2);
        }
        // The tie to the spine of the block above.
        if (step.depth() > 0 && step.shape() != Shape.BRANCH) {
            gc.setStroke(lit && !ended ? KuboCard.CYAN.deriveColor(0, 1, 1, 0.45) : HAIRLINE);
            gc.setLineWidth(1);
            gc.strokeLine(x(step.depth() - 1) + 0.5, mid + 0.5, x - 5, mid + 0.5);
        }

        Color act = ScriptLook.colour(step.strongest());
        Color mark = stopped ? KuboCard.RED : here ? INK : dim ? Flow.QUIET : lit ? KuboCard.GREEN : act;
        double size = step.shape() == Shape.BRANCH ? 5 : step.shape() == Shape.PLAIN ? 6 : 8;
        gc.setLineWidth(1);
        if (lit || here || stopped) {
            gc.setFill(mark);
            gc.fillRect(x - size / 2, mid - size / 2, size, size);
        } else {
            gc.setStroke(mark.deriveColor(0, 1, 1, dim ? 0.6 : 0.9));
            gc.strokeRect(x - size / 2 + 0.5, mid - size / 2 + 0.5, size - 1, size - 1);
        }

        // Right: what it does at its strongest, and its lines.
        String lines = step.from() == step.to() ? String.valueOf(step.from()) : step.from() + "–" + step.to();
        double right = w - 4;
        gc.setFont(Flow.SMALL);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFill(here ? INK : Flow.QUIET);
        gc.fillText(lines, right, mid);
        right -= Flow.width(lines, Flow.SMALL) + 10;
        String word = step.strongest() != null && ScriptLook.marked(step.strongest())
                && step.shape() != Shape.BRANCH ? ScriptLook.word(step.strongest()) : "";
        if (!word.isEmpty()) {
            gc.setFill(here ? INK : dim ? Flow.QUIET : act);
            gc.fillText(word, right, mid);
            right -= Flow.width(word, Flow.SMALL) + 10;
        }
        gc.setTextAlign(TextAlignment.LEFT);

        // Left: its name.
        double from = x + 9;
        double room = right - from;
        String title = step.title();
        String detail = step.detail();
        String sets = step.variables().isEmpty() ? "" : t("sets {0}", String.join(", ", step.variables()));
        Color colour;
        if (title.isEmpty() && !sets.isEmpty()) {
            title = sets;
            colour = ScriptLook.VARIABLE;
        } else {
            if (detail.isEmpty()) {
                detail = sets;
            }
            colour = step.shape() == Shape.BRANCH || step.shape() == Shape.FUNCTION && step.detail().isEmpty()
                    ? ScriptLook.KEYWORD : step.shape() == Shape.BLOCK && step.detail().isEmpty()
                    ? ScriptLook.KEYWORD.interpolate(Flow.TEXT, 0.55) : Flow.TEXT;
        }
        if (here) {
            colour = INK;
        } else if (dim) {
            colour = Flow.QUIET;
        }
        gc.setFont(Flow.LABEL);
        gc.setFill(colour);
        String shown = Flow.fit(title, Flow.LABEL, room);
        gc.fillText(shown, from, mid);
        if (!detail.isEmpty() && shown.equals(title)) {
            double after = from + Flow.width(title, Flow.LABEL) + 8;
            if (right - after > 40) {
                gc.setFont(Flow.SMALL);
                gc.setFill(here ? INK : Flow.QUIET);
                gc.fillText(Flow.fit(detail, Flow.SMALL, right - after), after, mid);
            }
        }
    }

    private static double x(int depth) {
        return LEFT + depth * INDENT;
    }

    private static double middle(int k) {
        return TOP + k * ROW + ROW / 2;
    }

    private int rowAt(double y) {
        int k = (int) Math.floor((y - TOP) / ROW);
        return y >= TOP && k >= 0 && k < steps.size() ? k : -1;
    }

    private void moved(MouseEvent event) {
        int at = rowAt(event.getY());
        if (at != hover) {
            hover = at;
            setCursor(at >= 0 ? Cursor.HAND : Cursor.DEFAULT);
            paint();
        }
    }
}
