package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.VBox;

/** All that happened, day by day, the last first. */
final class PastSheet extends Sheet {

    private static final int MOST = 120;

    /** @param named whether each line says whose it is */
    PastSheet(Yard yard, String title, List<Moment> moments, boolean named, Runnable onClose) {
        super(title, onClose);
        if (moments.isEmpty()) {
            add(quiet(t("nothing is known")));
            return;
        }
        Map<LocalDate, List<Moment>> days = new LinkedHashMap<>();
        for (Moment one : moments.subList(0, Math.min(MOST, moments.size()))) {
            days.computeIfAbsent(LocalDate.ofInstant(one.at(), ZoneId.systemDefault()), any -> new ArrayList<>()).add(one);
        }
        // As far apart on every day, so that the eye goes down one column.
        double names = !named ? 0 : 22 + Math.min(210, moments.stream().limit(MOST)
                .mapToDouble(one -> Flow.width(YardNow.who(one), FineSigns.STRONG)).max()
                .orElse(0));
        VBox all = new VBox(14);
        days.forEach((day, its) -> all.getChildren().add(new Day(day, its, yard, names)));
        add(all);
    }

    /** One day: a line down its left, a mark at each thing that happened. */
    private static final class Day extends Flow {

        private static final double ROW = 23;
        private final LocalDate day;
        private final List<Moment> moments;
        private final Yard yard;
        /** How wide the names are, none when it is about one container. */
        private final double names;

        Day(LocalDate day, List<Moment> moments, Yard yard, double names) {
            super(26 + ROW * moments.size());
            getStyleClass().remove("kdiagram");
            this.day = day;
            this.moments = moments;
            this.yard = yard;
            this.names = names;
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            gc.setTextBaseline(VPos.CENTER);
            LocalDate today = LocalDate.ofInstant(yard.at(), ZoneId.systemDefault());
            String title = day.equals(today) ? t("today") : BoxWords.when(moments.get(0).at(), yard.at());
            FineSigns.text(gc, title, 0, 9, MapSigns.CYAN, FineSigns.HEAD);
            gc.setStroke(FineSigns.HAIR);
            gc.setLineWidth(1);
            gc.strokeLine(4.5, 26, 4.5, h - ROW / 2);
            double y = 26 + ROW / 2 - 3;
            for (Moment one : moments) {
                FineSigns.dot(gc, 4.5, y, BoxWords.ink(one), one.grave() ? 3.6 : 2.6);
                FineSigns.text(gc, BoxWords.hour(one.at()), 20, y, QUIET, FineSigns.LINE);
                if (names > 0) {
                    FineSigns.text(gc, fit(YardNow.who(one), FineSigns.STRONG, names - 14), 76, y, TEXT, FineSigns.STRONG);
                }
                FineSigns.text(gc, fit(BoxWords.said(one), FineSigns.LINE, w - 76 - names), 76 + names, y, BoxWords.ink(one), FineSigns.LINE);
                y += ROW;
            }
        }
    }
}
