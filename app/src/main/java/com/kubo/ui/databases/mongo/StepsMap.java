package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoBook;
import com.kubo.databases.mongo.MongoBook.Place;
import com.kubo.databases.mongo.MongoTalk.Step;
import com.kubo.databases.mongo.MongoText;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What goes through each stage of a pipeline: a pipe that narrows where documents are left out, and widens where one becomes many. */
final class StepsMap extends ClickMap {

    static final double ROW = 38;
    private static final double PIPE = 132;

    private String box = "";
    private List<Map<String, Object>> stages = List.of();
    private List<Step> steps = List.of();
    private int picked;
    private IntConsumer onPick = which -> { };

    StepsMap() {
        super(true);
    }

    void setOnPick(IntConsumer onPick) {
        this.onPick = onPick;
    }

    void show(String box, List<Map<String, Object>> stages, List<Step> steps, int picked) {
        this.box = box;
        this.stages = stages;
        this.steps = steps;
        this.picked = picked;
        paint();
    }

    double tall() {
        return steps.size() * ROW + 6;
    }

    @Override
    protected double content(double width) {
        return tall();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double up = -Math.round(offset());
        long most = Math.max(1, steps.stream().mapToLong(Step::count).max().orElse(1));
        double before = 0;
        for (int i = 0; i < steps.size(); i++) {
            int which = i;
            Step one = steps.get(i);
            double y = up + i * ROW + 3;
            boolean on = i == picked;
            boolean hot = hit(0, y, w, ROW - 3, () -> onPick.accept(which));
            if (on || hot) {
                gc.setFill(on ? PICKED : HOVER);
                gc.fillRect(0, y, w, ROW - 3);
            }
            boolean bad = !one.refused().isEmpty();
            Color ink = bad ? FineSigns.FAULT : i == 0 ? MapSigns.CYAN : MapSigns.GREEN;
            double wide = one.count() <= 0 ? 2 : Math.max(4, (PIPE - 12) * Math.sqrt((double) one.count() / most));
            double middle = PIPE / 2;
            if (i > 0 && !bad) {
                // From what came in to what goes on.
                gc.setFill(MapSigns.faded(ink, on || hot ? 0.34 : 0.2));
                gc.fillPolygon(new double[]{middle - before / 2, middle + before / 2, middle + wide / 2, middle - wide / 2},
                        new double[]{y - 3, y - 3, y + 14, y + 14}, 4);
            }
            gc.setFill(MapSigns.faded(ink, on || hot ? 0.85 : 0.55));
            gc.fillRect(middle - wide / 2, y + 14, wide, ROW - 17);
            before = wide;
            double x = PIPE + 14;
            String name = i == 0 ? box : stages.get(i - 1).keySet().iterator().next();
            double end = w - 6;
            if (!bad) {
                String many = one.count() < 0 ? t("not counted") : MongoWords.documents(one.count());
                end -= writeTo(gc, many, end, y + 11, on ? Color.WHITE : ink, FineSigns.STRONG) + 14;
                if (one.millis() >= 100) {
                    writeTo(gc, one.millis() + " ms", w - 6, y + 26, MapSigns.AMBER, FineSigns.SMALLEST);
                }
            }
            double after = x + write(gc, name, x, y + 11, on || hot ? Color.WHITE : TEXT, FineSigns.STRONG) + 12;
            MongoBook.Word word = i == 0 ? null : MongoBook.word(name, Place.STAGE);
            if (word != null) {
                write(gc, cut(word.does(), FineSigns.SAID, end - after), after, y + 11, MUTED, FineSigns.SAID);
            }
            String said = bad ? one.refused() : i == 0 ? "" : MongoText.line(stages.get(i - 1).get(name));
            write(gc, cut(said, FineSigns.SAID, w - x - 70), x, y + 26, bad ? FineSigns.FAULT : QUIET, FineSigns.SAID);
        }
    }
}
