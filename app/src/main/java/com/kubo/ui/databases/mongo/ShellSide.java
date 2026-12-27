package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.MongoReady;
import com.kubo.databases.mongo.Shape.Field;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Beside the commands: what was asked so far, questions ready to be asked, and the collections with their fields, each put in the text by a click. */
final class ShellSide extends SidePane {

    record Asked(String command, String said, boolean bad) {
    }

    interface Hands {
        void ask(String command);

        void put(String command);

        void name(String name);
    }

    private static final double LINE = 21;
    private static final int LAST = 6;

    private MongoRoom room;
    private List<MongoReady> ready = List.of();
    private final List<Asked> asked = new ArrayList<>();
    private String open = "";
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(MongoRoom room) {
        if (this.room == null || this.room.links() != room.links() || this.room.shapes() != room.shapes()) {
            ready = MongoReady.of(room.all(), room.shapes(), room.links(), 9);
        }
        this.room = room;
        paint();
    }

    void asked(Asked one) {
        asked.removeIf(its -> its.command().equals(one.command()));
        asked.add(0, one);
        while (asked.size() > 30) {
            asked.remove(asked.size() - 1);
        }
        paint();
    }

    private int last() {
        return Math.min(LAST, asked.size());
    }

    private List<Field> fields() {
        return open.isEmpty() || room == null ? List.of() : room.shape(open).every();
    }

    @Override
    protected double content(double width) {
        return room == null ? 0 : 6 + (asked.isEmpty() ? 0 : TITLE + last() * 36 + 10) + (ready.isEmpty() ? 0 : TITLE + ready.size() * LINE + 14)
                + TITLE
                + room.all().size() * LINE + (open.isEmpty() ? 0 : fields().size() * 19 + 6) + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double y = 6 - Math.round(offset());
        if (!asked.isEmpty()) {
            head(gc, t("asked here"), MapSigns.GREEN, "", w, y);
            y += TITLE;
            for (Asked one : asked.subList(0, last())) {
                boolean hot = hit(0, y - 15, w, 34, () -> hands.put(one.command()));
                FineSigns.dot(gc, 5, y - 5, one.bad() ? FineSigns.FAULT : MapSigns.GREEN, 2.6);
                write(gc, cut(one.command().replaceAll("\\s+", " "), FineSigns.LINE, w - 18), 18, y - 5, hot ? Color.WHITE : MapSigns.DIM,
                        FineSigns.LINE);
                write(gc, cut(one.said(), FineSigns.SAID, w - 18), 18, y + 10, one.bad() ? FineSigns.FAULT : QUIET, FineSigns.SAID);
                y += 36;
            }
            y += 10;
        }
        if (!ready.isEmpty()) {
            head(gc, t("ready to ask"), FineSigns.VIOLET, "", w, y);
            y += TITLE;
            for (MongoReady one : ready) {
                boolean hot = hit(0, y - 11, w, LINE, () -> hands.ask(one.command()));
                MapSigns.start(gc, 5, y, hot ? Color.WHITE : FineSigns.VIOLET);
                write(gc, cut(one.said(), FineSigns.LINE, w - 18), 18, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
                y += LINE;
            }
            y += 14;
        }
        head(gc, t("its collections"), MapSigns.CYAN, String.valueOf(room.all().size()), w, y);
        y += TITLE;
        for (Box one : room.all()) {
            if (y > h + LINE) {
                break;
            }
            boolean on = one.name().equals(open);
            boolean hot = hit(0, y - 11, w - 40, LINE, () -> {
                open = on ? "" : one.name();
                paint();
            });
            gc.setStroke(on || hot ? Color.WHITE : MapSigns.CYAN);
            gc.setLineWidth(1.3);
            gc.strokePolyline(on ? new double[]{1.5, 5, 8.5} : new double[]{3, 6.5, 3}, on ? new double[]{y - 2, y + 2, y - 2}
                    : new double[]{y - 3.5, y, y + 3.5}, 3);
            double end = w - wordTo(gc, t("put it"), w, y, MUTED, () -> hands.put("db" + (one.name().matches("[A-Za-z_]\\w*") ? "." + one.name()
                    : ".getCollection(\"" + one.name() + "\")") + ".find({})")) - 12;
            write(gc, cut(one.name(), FineSigns.LINE, end - 18), 18, y, on || hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            y += LINE;
            if (on) {
                for (Field field : fields()) {
                    boolean over = hit(20, y - 10, w - 20, 19, () -> hands.name(field.path().contains(".") ? "\"" + field.path() + "\""
                            : field.path()));
                    double right = w - writeTo(gc, field.kind(), w, y, MongoWords.ink(field.kind()), FineSigns.SMALLEST) - 10;
                    write(gc, cut(field.path(), FineSigns.LINE, right - 24), 24, y, over ? Color.WHITE : TEXT, FineSigns.LINE);
                    y += 19;
                }
                y += 6;
            }
        }
    }
}
