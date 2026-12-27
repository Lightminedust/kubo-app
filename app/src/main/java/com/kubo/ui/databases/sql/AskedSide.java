package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlReady;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Beside the editor: what was asked so far, questions ready to be asked, and the tables with their columns, each put in the text by a click. */
final class AskedSide extends SidePane {

    /** @param said how it went, in a few words */
    record Asked(String query, String said, boolean bad) {
    }

    interface Hands {
        /** Asks it at once. */
        void ask(String query);

        /** Puts it back in the text. */
        void put(String query);

        /** Puts a name where the caret is. */
        void name(String name);
    }

    private static final double LINE = 21;
    private static final int LAST = 6;

    private Engine engine = Engine.POSTGRES;
    private Scheme scheme = Scheme.EMPTY;
    private List<SqlReady> ready = List.of();
    private final List<Asked> asked = new ArrayList<>();
    private Table open;
    private Hands hands;
    private Consumer<Table> onOpen = table -> { };

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(Engine engine, Scheme scheme) {
        if (scheme != this.scheme) {
            ready = SqlReady.of(engine, scheme, 9);
            open = open == null ? null : scheme.table(open.schema(), open.name());
        }
        this.engine = engine;
        this.scheme = scheme;
        paint();
    }

    void asked(Asked one) {
        asked.removeIf(its -> its.query().equals(one.query()));
        asked.add(0, one);
        while (asked.size() > 30) {
            asked.remove(asked.size() - 1);
        }
        paint();
    }

    private int last() {
        return Math.min(LAST, asked.size());
    }

    @Override
    protected double content(double width) {
        return 6 + (asked.isEmpty() ? 0 : TITLE + last() * 36 + 10) + (ready.isEmpty() ? 0 : TITLE + ready.size() * LINE + 14) + TITLE
                + scheme.tables().size() * LINE + (open == null ? 0 : open.columns().size() * 19 + 6) + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = 6 - Math.round(offset());
        if (!asked.isEmpty()) {
            head(gc, t("asked here"), MapSigns.GREEN, "", w, y);
            y += TITLE;
            for (Asked one : asked.subList(0, last())) {
                boolean hot = hit(0, y - 15, w, 34, () -> hands.put(one.query()));
                FineSigns.dot(gc, 5, y - 5, one.bad() ? FineSigns.FAULT : MapSigns.GREEN, 2.6);
                write(gc, cut(one.query().replaceAll("\\s+", " "), FineSigns.LINE, w - 18), 18, y - 5, hot ? Color.WHITE : MapSigns.DIM,
                        FineSigns.LINE);
                write(gc, cut(one.said(), FineSigns.SAID, w - 18), 18, y + 10, one.bad() ? FineSigns.FAULT : QUIET, FineSigns.SAID);
                y += 36;
            }
            y += 10;
        }
        if (!ready.isEmpty()) {
            head(gc, t("ready to ask"), FineSigns.VIOLET, "", w, y);
            y += TITLE;
            for (SqlReady one : ready) {
                boolean hot = hit(0, y - 11, w, LINE, () -> hands.ask(one.query()));
                MapSigns.start(gc, 5, y, hot ? Color.WHITE : FineSigns.VIOLET);
                write(gc, cut(one.said(), FineSigns.LINE, w - 18), 18, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
                y += LINE;
            }
            y += 14;
        }
        head(gc, t("its tables"), MapSigns.CYAN, String.valueOf(scheme.tables().size()), w, y);
        y += TITLE;
        for (Table one : scheme.tables()) {
            if (y > h + LINE) {
                break;
            }
            boolean on = one == open;
            boolean hot = hit(0, y - 11, w - 40, LINE, () -> open(one));
            gc.setStroke(on || hot ? Color.WHITE : MapSigns.CYAN);
            gc.setLineWidth(1.3);
            gc.strokePolyline(on ? new double[]{1.5, 5, 8.5} : new double[]{3, 6.5, 3},
                    on ? new double[]{y - 2, y + 2, y - 2} : new double[]{y - 3.5, y, y + 3.5}, 3);
            double end = w - wordTo(gc, t("put it"), w, y, MUTED, () -> hands.name(called(one))) - 12;
            write(gc, fit(one.called(), FineSigns.LINE, end - 18), 18, y, on || hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            y += LINE;
            if (on) {
                for (Column column : one.columns()) {
                    boolean over = hit(20, y - 10, w - 20, 19, () -> hands.name(com.kubo.databases.sql.SqlText.name(engine, column.name())));
                    boolean leads = one.link(column.name()) != null;
                    if (one.key().contains(column.name())) {
                        Grid.key(gc, 20, y);
                    }
                    double right = w - writeTo(gc, leads ? "\u2192 " + one.link(column.name()).table() : column.said(), w, y,
                            leads ? MapSigns.AMBER : QUIET,
                            FineSigns.SMALLEST) - 10;
                    write(gc, fit(column.name(), FineSigns.LINE, right - 34), 34, y, over ? Color.WHITE : TEXT, FineSigns.LINE);
                    y += 19;
                }
                y += 6;
            }
        }
    }

    private String called(Table table) {
        return (table.schema().isEmpty() || table.schema().equals("public") ? "" : com.kubo.databases.sql.SqlText.name(engine, table.schema()) + ".")
                + com.kubo.databases.sql.SqlText.name(engine, table.name());
    }

    private void open(Table one) {
        open = one == open ? null : one;
        onOpen.accept(open);
        paint();
    }
}
