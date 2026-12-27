package com.kubo.ui.docker;

import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.ui.docker.LayerHands.View;
import java.util.ArrayList;
import java.util.List;

/**
 * Where everything a Dockerfile says is drawn: its lines lie over each other as they do in the image, what comes from outside stands on
 * the left beside the line that takes it in, and what is made on the right.
 */
final class LayerPlan {

    /** How tall a line is, how far it is to the next one, and the room over and under a stage: closer when they are many. */
    private enum Size {
        USUAL(21, 23, 22, 20, 26), CLOSE(18, 20, 19, 11, 12);

        private final double tall;
        private final double step;
        private final double head;
        private final double between;
        private final double top;

        Size(double tall, double step, double head, double between, double top) {
            this.tall = tall;
            this.step = step;
            this.head = head;
            this.between = between;
            this.top = top;
        }
    }

    /** A port of the image, on its right side. */
    static final double PLATE = 42;
    /** What the image is told once is said on the image. */
    private static final List<String> TOLD = List.of("EXPOSE", "USER", "CMD", "ENTRYPOINT", "HEALTHCHECK", "VOLUME", "LABEL", "STOPSIGNAL");

    /** One line, where it lies. */
    static final class Row {
        final Step step;
        final Pile pile;
        final double tall;
        double y;

        Row(Step step, Pile pile, double tall) {
            this.step = step;
            this.pile = pile;
            this.tall = tall;
        }

        double middle() {
            return y + tall / 2;
        }
    }

    /** A stage: what it starts from, and its lines over it. */
    static final class Pile {
        final Stage stage;
        final List<Row> rows = new ArrayList<>();
        double y;

        Pile(Stage stage) {
            this.stage = stage;
        }

        double end() {
            return rows.get(rows.size() - 1).y + rows.get(0).tall;
        }
    }

    /** What a line takes from a stage before it, all of it or some files. */
    record Lead(Pile from, Row to, double[] points) {
    }

    final List<Pile> piles = new ArrayList<>();
    final List<Lead> leads = new ArrayList<>();
    final double w;
    /** Where what comes in ends, where the lines lie, and where the image stands. */
    final double inX;
    final double x;
    final double wide;
    final double boxX;
    final double boxWide;
    double boxY;
    double boxTall;
    double tall;

    /** @param wall where what is outside ends */
    static LayerPlan of(View view, double w, double h, double wall) {
        LayerPlan plan = null;
        for (Size size : Size.values()) {
            plan = new LayerPlan(view, w, wall, size);
            if (plan.tall <= h) {
                break;
            }
        }
        return plan;
    }

    private LayerPlan(View view, double w, double wall, Size size) {
        this.w = w;
        double all = Math.min(w, 1240);
        inX = 60 + Math.min(210, 150 + Math.max(0, all - 820) * 0.2);
        x = inX + 26;
        boxWide = Math.min(260, 184 + Math.max(0, all - 820) * 0.2);
        boxX = all - boxWide - PLATE - 4;
        wide = boxX - 46 - x;
        Dockerfile file = view.file();
        double top = wall + size.top;
        double y = top;
        for (Stage stage : file.stages()) {
            Pile pile = new Pile(stage);
            pile.y = y;
            y += size.head;
            boolean last = stage == file.last();
            pile.rows.add(new Row(stage.base(), pile, size.tall));
            stage.steps().stream().filter(step -> !last || !TOLD.contains(step.word())).forEach(step -> pile.rows.add(new Row(step, pile,
                    size.tall)));
            for (Row row : pile.rows) {
                row.y = y;
                y += size.step;
            }
            y += size.between;
            piles.add(pile);
        }
        if (piles.isEmpty()) {
            tall = wall + 234;
            return;
        }
        Pile last = piles.get(piles.size() - 1);
        boxTall = 128;
        // The image stands where the last stage ends, and never over the top of the drawing.
        boxY = Math.max(top + size.head, last.end() - boxTall);
        if (last.end() - last.rows.get(0).y > boxTall) {
            boxY = last.rows.get(0).y;
        }
        tall = Math.max(last.end(), boxY + boxTall + 24 + (file.facts("VOLUME").isEmpty() ? 0 : 22)) + (size == Size.USUAL ? 12 : 4);
        lead(file);
    }

    private void lead(Dockerfile file) {
        int lane = 0;
        for (Pile pile : piles) {
            for (Row row : pile.rows) {
                Stage from = row.step.is("FROM") ? pile.stage.from() < 0 ? null : file.stages().get(pile.stage.from())
                        : row.step.flags().containsKey("from") ? file.stage(row.step.flags().get("from")) : null;
                if (from == null || from.index() >= pile.stage.index()) {
                    continue;
                }
                Pile its = piles.get(from.index());
                double way = x + wide + 14 + lane++ % 4 * 7;
                double y = its.rows.get(its.rows.size() - 1).middle();
                leads.add(new Lead(its, row, new double[]{x + wide, Math.round(y), way, Math.round(y), way, Math.round(row.middle()), x + wide + 5,
                        Math.round(row.middle())}));
            }
        }
    }
}
