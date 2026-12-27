package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.KuboCard.Field;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javafx.scene.layout.VBox;

/** A figure to choose among a few, or another one that is typed. */
final class Pick extends VBox {

    private static final Double OTHER = -1.0;

    private final Segments<Double> cells;
    private final Field typed;
    private final Function<String, Double> read;
    private final Runnable changed;
    private double chosen;
    private boolean wrong;

    /**
     * @param figures what can be chosen, each with its words
     * @param read    what was typed as a figure, or null when it is none
     */
    Pick(List<Cell<Double>> figures, double chosen, String prompt, Function<String, Double> read, Runnable changed) {
        super(8);
        this.read = read;
        this.changed = changed;
        this.chosen = chosen;
        List<Cell<Double>> all = new ArrayList<>(figures);
        all.add(new Cell<>(OTHER, t("another")));
        typed = Field.text(null, prompt, "");
        cells = new Segments<>(all, chosen, Math.min(7, all.size()), value -> {
            boolean other = value.equals(OTHER);
            Sheet.show(typed, other);
            if (other) {
                typed.input().requestFocus();
                take();
            } else {
                wrong = false;
                this.chosen = value;
                changed.run();
            }
        });
        typed.input().textProperty().addListener((observable, before, now) -> take());
        Sheet.show(typed, false);
        getChildren().addAll(cells, typed);
    }

    private void take() {
        Double figure = typed.text().isBlank() ? null : read.apply(typed.text().strip());
        wrong = figure == null;
        typed.say(wrong && !typed.text().isBlank() ? t("not understood") : "", false);
        if (figure != null) {
            chosen = figure;
        }
        changed.run();
    }

    double chosen() {
        return chosen;
    }

    /** What is typed is no figure. */
    boolean wrong() {
        return wrong;
    }

    void tell(String words, String tone) {
        cells.tell(words, tone);
    }

    void choose(double value) {
        chosen = value;
        cells.choose(value);
    }
}
