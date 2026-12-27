package com.kubo.ui.drawn;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/** How much it may take, as the ribs of its wall: one drags to where it stops, and past the last one nothing stops it. */
public final class RibSlider extends Region {

    private static final double TALL = 46;
    private static final double RIBS = 19;

    private final Canvas canvas = new Canvas();
    private final List<Double> steps;
    private final double takes;
    private final DoubleFunction<String> said;
    private final DoubleConsumer picked;
    private double chosen;

    /**
     * @param steps  what it may be given, from the least to the most
     * @param chosen 0 for no limit
     * @param takes  what it takes now, 0 or less when that is not known
     * @param said   a figure in words, 0 for no limit
     */
    public RibSlider(List<Double> steps, double chosen, double takes, DoubleFunction<String> said, DoubleConsumer picked) {
        this.steps = chosen <= 0 || steps.contains(chosen) ? List.copyOf(steps)
                : java.util.stream.Stream.concat(steps.stream(), java.util.stream.Stream.of(chosen))
                .sorted().toList();
        this.chosen = chosen;
        this.takes = takes;
        this.said = said;
        this.picked = picked;
        getChildren().add(canvas);
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMinWidth(120);
        setCursor(Cursor.HAND);
        setFocusTraversable(true);
        setOnMousePressed(event -> {
            requestFocus();
            to(event);
        });
        setOnMouseDragged(this::to);
        setOnKeyPressed(event -> {
            int by = event.getCode() == KeyCode.LEFT ? -1 : event.getCode() == KeyCode.RIGHT ? 1 : 0;
            if (by != 0) {
                pick(Math.max(0, Math.min(this.steps.size(), at() + by)));
                event.consume();
            }
        });
        focusedProperty().addListener((observable, before, now) -> paint());
    }

    private int at() {
        return chosen <= 0 ? steps.size() : steps.indexOf(chosen);
    }

    private double step() {
        return getWidth() / (steps.size() + 1);
    }

    private void to(MouseEvent event) {
        pick((int) Math.max(0, Math.min(steps.size(), Math.floor(event.getX() / step()))));
    }

    private void pick(int index) {
        double value = index >= steps.size() ? 0 : steps.get(index);
        if (value != chosen) {
            chosen = value;
            paint();
            picked.accept(value);
        }
    }

    @Override
    protected void layoutChildren() {
        if (canvas.getWidth() != getWidth() || canvas.getHeight() != getHeight()) {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
        }
        paint();
    }

    /** Where a figure stands between the steps. */
    private double along(double value) {
        for (int i = 0; i < steps.size(); i++) {
            if (value <= steps.get(i)) {
                double before = i == 0 ? 0 : steps.get(i - 1);
                return (i + (value - before) / (steps.get(i) - before)) * step();
            }
        }
        return steps.size() * step();
    }

    private void paint() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        double w = getWidth();
        gc.clearRect(0, 0, w, getHeight());
        if (w <= 0) {
            return;
        }
        gc.setTextBaseline(VPos.CENTER);
        double step = step();
        int until = at();
        boolean endless = chosen <= 0;
        boolean short_ = !endless && takes > 0 && takes > chosen;
        Color colour = short_ ? FineSigns.FAULT : endless ? MapSigns.AMBER : MapSigns.GREEN;
        // Four thin ribs a step, as the wall of a container has.
        for (int i = 0; i <= steps.size(); i++) {
            for (int r = 0; r < 4; r++) {
                boolean lit = i <= until && !endless;
                gc.setFill(i == steps.size() ? MapSigns.faded(colour, endless ? 0.75 - r * 0.17 : 0.1 - r * 0.02) : lit ? MapSigns.faded(colour, 0.9)
                        : endless ? MapSigns.faded(colour, 0.32) : Color.rgb(255, 255, 255, 0.07));
                gc.fillRect(i * step + r * (step - 3) / 4, 4, Math.max(1.4, (step - 3) / 4 - 1.6), RIBS);
            }
        }
        if (!endless) {
            double x = Math.round((until + 1) * step - 3) + 0.5;
            gc.setStroke(isFocused() ? Color.WHITE : colour);
            gc.setLineWidth(1.6);
            gc.strokeLine(x, 0, x, RIBS + 8);
        }
        if (takes > 0) {
            double x = Math.round(Math.min(w - 2, along(takes))) + 0.5;
            gc.setStroke(Color.WHITE);
            gc.setLineWidth(1);
            gc.strokeLine(x, 1, x, RIBS + 7);
            FineSigns.dot(gc, x, 1.5, Color.WHITE, 2);
        }
        String words = said.apply(chosen);
        double wide = Flow.width(words, FineSigns.STRONG);
        double x = Math.max(0, Math.min(w - wide, (until + 1) * step - 3 - wide / 2));
        FineSigns.text(gc, words, x, RIBS + 19, short_ ? FineSigns.FAULT : endless ? MapSigns.AMBER : Color.WHITE, FineSigns.STRONG);
        if (takes > 0) {
            String now = said.apply(takes);
            double its = Flow.width(now, FineSigns.SMALLEST);
            double from = Math.max(0, Math.min(w - its, along(takes) - its / 2));
            if (from + its + 8 < x || from > x + wide + 8) {
                FineSigns.text(gc, now, from, RIBS + 19, Flow.MUTED, FineSigns.SMALLEST);
            }
        }
    }
}
