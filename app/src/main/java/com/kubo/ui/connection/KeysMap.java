package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Every key of this computer, and on the line of each the servers it opens. */
final class KeysMap extends ClickMap {

    /**
     * @param said  what sort of key it is and what guards it
     * @param tone  the colour of that
     * @param opens the servers it opens
     * @param made  false for one that is being asked for
     */
    record Row(String id, String name, String said, Color tone, List<String> opens, boolean whole, boolean made) {
    }

    private static final double SIGN = 20;
    private static final double ABOVE = 10;
    private static final double NAME = 62;
    private static final double SERVERS = 308;
    private static final double LINE = 25;
    private static final double ROW = 50;

    private List<Row> rows = List.of();
    private String chosen = "";
    private Consumer<String> onPick = id -> { };

    KeysMap() {
        super(false);
    }

    void setOnPick(Consumer<String> onPick) {
        this.onPick = onPick;
    }

    void show(List<Row> rows, String chosen) {
        this.rows = List.copyOf(rows);
        this.chosen = chosen;
        follow();
        requestLayout();
        paint();
    }

    /** The servers of a key, line by line. */
    private static List<List<String>> lines(Row row, double room) {
        List<List<String>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        double left = room;
        for (String one : row.opens()) {
            double wide = FineSigns.chip(one) + 8;
            if (wide > left && !lines.get(lines.size() - 1).isEmpty()) {
                lines.add(new ArrayList<>());
                left = room;
            }
            lines.get(lines.size() - 1).add(one);
            left -= wide;
        }
        return lines;
    }

    private static double tall(Row row, double w) {
        return ROW + (lines(row, w - SERVERS - 24).size() - 1) * LINE;
    }

    double whole(double w) {
        return rows.stream().mapToDouble(row -> tall(row, w)).sum() + ABOVE + 2;
    }

    @Override
    protected double content(double width) {
        return whole(width);
    }

    @Override
    protected double[] picked() {
        double y = ABOVE;
        for (Row row : rows) {
            double tall = tall(row, getWidth());
            if (row.id().equals(chosen)) {
                return new double[]{y, y + tall};
            }
            y += tall;
        }
        return null;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double top = ABOVE - Math.round(offset());
        for (Row row : rows) {
            double tall = tall(row, w);
            if (top + tall > 0 && top < h) {
                row(gc, row, top, tall, w);
            }
            top += tall;
        }
    }

    private void row(GraphicsContext gc, Row row, double top, double tall, double w) {
        boolean lit = row.id().equals(chosen);
        boolean hot = row.made() && hit(12, top + 1, w - 24, tall - 2, () -> onPick.accept(row.id()));
        if (row.made() && (lit || hot)) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(12, top + 1, w - 24, tall - 2, 6, 6);
        }
        double y = top + ROW / 2;
        Color colour = row.whole() ? FineSigns.VIOLET : FineSigns.DEAD;
        FineSigns.sign(gc, SIGN, y, 28, 26, Glyph.Kind.KEY, colour, row.made());
        write(gc, whole(row.name(), FineSigns.WHO, SERVERS - NAME - 20), NAME, y - 8, lit || hot ? Color.WHITE : TEXT, FineSigns.WHO);
        write(gc, row.said(), NAME, y + 9, row.tone(), FineSigns.SAID);
        double from = NAME + Math.max(Flow.width(row.name(), FineSigns.WHO), Flow.width(row.said(), FineSigns.SAID)) + 12;
        double rail = SERVERS - 18;
        List<List<String>> lines = lines(row, w - SERVERS - 24);
        if (row.opens().isEmpty() && !row.made()) {
            return;
        }
        if (row.opens().isEmpty()) {
            FineSigns.dashed(gc, Strand.line(from, y, SERVERS - 8, y), FineSigns.UNDER, 1.2);
            write(gc, t("opens nothing yet"), SERVERS, y, QUIET, FineSigns.LINE);
            return;
        }
        FineSigns.cable(gc, Strand.line(from, y, SERVERS - 8, y), MapSigns.faded(colour, 0.6), 1.3);
        for (int i = 0; i < lines.size(); i++) {
            double line = y + i * LINE;
            if (i > 0) {
                FineSigns.hook(gc, rail, line - LINE, line, SERVERS - 8, MapSigns.faded(colour, 0.6), 1.3);
            }
            MapSigns.arrow(gc, SERVERS - 3, line, 1, colour);
            double x = SERVERS;
            for (String one : lines.get(i)) {
                String said = fit(one, FineSigns.LINE, w - SERVERS - 50);
                double wide = FineSigns.chip(said);
                FineSigns.chip(gc, x, line, wide, 20, said, MapSigns.GREEN, false);
                x += wide + 8;
            }
        }
    }
}
