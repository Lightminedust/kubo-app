package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.look.Brush;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.paint.Color;

/**
 * A file of git drawn on the way between GitHub and what is here: each of its lines stands on it, stops it, lets it through or leads
 * somewhere, and beside each is what it is about.
 */
final class LineMap extends DrawnMap {

    /** How a line stands on the way. */
    enum Tone {
        /** It stops what it is about: that stays here. */
        HOLDS(MapSigns.AMBER),
        /** It lets it through. */
        LETS(MapSigns.GREEN),
        LEADS(MapSigns.CYAN),
        /** It is about nothing that is here. */
        IDLE(MapSigns.MUTED),
        /** What goes out and should not. */
        LEAKS(FineSigns.FAULT);

        private final Color colour;

        Tone(Color colour) {
            this.colour = colour;
        }
    }

    record Tag(String name, Glyph.Kind sign, Color colour) {
    }

    /**
     * @param key   which one it is, for the page that made it
     * @param tags  what it is about
     * @param more  how many more there are, or what is said when there are none
     * @param worst 0 when nothing is wrong with it, 1 to be looked at, 2 to be put right
     * @param act   the word of what is done about it, null for nothing
     */
    record Line(String key, String head, String said, Tone tone, List<Tag> tags, String more, int worst, Runnable open, String act, Runnable go) {
    }

    /** One thing there is to know of the whole. */
    record Fact(String name, String said, Color colour, Runnable open) {
    }

    /** What an empty file may begin as. @param its whether what is here asks for it */
    record Start(String name, String said, boolean its, Runnable make) {
    }

    /** All that is drawn. */
    record Board(String name, String many, boolean out, String world, String said, List<Fact> facts, int grave, int flaws, String first, Runnable fix,
                 Runnable text, List<Line> lines, List<Start> starts, String ghost, Runnable add) {
    }

    private static final double LEFT = 60;
    private static final double WIDE = 250;
    private static final double TAGS = LEFT + WIDE + 48;
    private static final double TALL = 38;
    private static final double STEP = 47;
    private static final double SMALL = 26;

    /** One line, or those that are about nothing here, together. */
    private record Row(double y, List<Line> lines) {
    }

    private Board board;
    private String chosen = "";
    private final Map<Object, Strand> strands = new HashMap<>();
    private List<Row> rows = List.of();
    private double tall;
    private double planW;
    private double planH;
    private Board planned;

    void show(Board board, String chosen) {
        this.board = board;
        this.chosen = chosen;
        paint();
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        planned = null;
    }

    /** With many of them, those that are about nothing here stand side by side: what counts is seen at once. */
    private void plan(double w) {
        double h = getHeight();
        if (planned == board && planW == w && planH == h) {
            return;
        }
        planned = board;
        planW = w;
        planH = h;
        boolean close = board.lines().size() * STEP + 60 > h - TOP;
        List<Row> all = new ArrayList<>();
        double y = TOP + 8;
        List<Line> idle = new ArrayList<>();
        for (Line one : board.lines()) {
            if (close && one.tone() == Tone.IDLE && one.worst() == 0) {
                idle.add(one);
                continue;
            }
            y = idle(all, idle, y, w);
            all.add(new Row(y, List.of(one)));
            y += STEP;
        }
        y = idle(all, idle, y, w);
        rows = all;
        tall = y + (board.starts().isEmpty() ? 48 : 90 + (board.starts().size() + 2) / 3 * 78);
        strands.clear();
    }

    private static double idle(List<Row> all, List<Line> idle, double from, double w) {
        if (idle.isEmpty()) {
            return from;
        }
        double y = from;
        double x = LEFT;
        List<Line> now = new ArrayList<>();
        for (Line one : idle) {
            double wide = small(one);
            if (!now.isEmpty() && x + wide > w - 10) {
                all.add(new Row(y, List.copyOf(now)));
                now.clear();
                y += SMALL;
                x = LEFT;
            }
            now.add(one);
            x += wide + 8;
        }
        all.add(new Row(y, List.copyOf(now)));
        idle.clear();
        return y + SMALL + 9;
    }

    private static double small(Line one) {
        return Math.min(260, Flow.width(one.head(), FineSigns.SAID) + 16);
    }

    @Override
    protected double content(double width) {
        if (board == null || width <= 0) {
            return 0;
        }
        plan(width);
        return tall;
    }

    private Strand strand(Object key, double... p) {
        return strands.computeIfAbsent(key, any -> Strand.line(p[0], p[1], p[2], p[3]));
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (board == null || w < 300) {
            return;
        }
        plan(w);
        double up = -Math.round(offset());
        world(gc, up, t, board.out(), board.world(), board.said());
        double y = up + 15;
        for (Fact one : board.facts()) {
            boolean hot = one.open() != null && hit(RIGHT - 4, y - 12, w - RIGHT, 24, one.open());
            write(gc, one.name(), RIGHT, y, QUIET, FineSigns.SAID);
            write(gc, Flow.whole(one.said(), FineSigns.LINE, w - SAID - 8), SAID, y, hot ? Color.WHITE : one.colour(), FineSigns.LINE);
            y += 26;
        }
        faults(gc, w, up + 67, board.grave(), board.flaws(), board.first(), board.fix());
        wall(gc, w, up + WALL, board.name(), board.many(), t("text"), board.text(), board.out(), 0);
        if (!rows.isEmpty()) {
            Row last = rows.get(rows.size() - 1);
            gc.setStroke(MapSigns.faded(board.out() ? MapSigns.MAGENTA : FineSigns.DEAD, 0.7));
            gc.setLineWidth(1.4);
            gc.strokeLine(TRUNK + 0.5, up + WALL + 5, TRUNK + 0.5, up + last.y() + (last.lines().size() == 1 && !together(last) ? TALL / 2 : 10));
        }
        for (Row row : rows) {
            if (together(row)) {
                small(gc, row, up);
            } else {
                line(gc, row.lines().get(0), row.y() + up, w, up);
            }
        }
        double end = up + (rows.isEmpty() ? TOP + 8 : tall - (board.starts().isEmpty() ? 48 : 90 + (board.starts().size() + 2) / 3 * 78));
        if (board.add() != null) {
            ghost(gc, LEFT, end, WIDE, 30, board.ghost(), board.add());
            end += 46;
        }
        starts(gc, end, w);
    }

    private boolean together(Row row) {
        return row.lines().size() > 1 || row.lines().get(0).tone() == Tone.IDLE && board.lines().size() * STEP + 60 > planH - TOP
                && row.lines().get(0).worst() == 0;
    }

    private void small(Brush gc, Row row, double up) {
        double x = LEFT;
        double y = row.y() + up;
        line(gc, TRUNK, Math.round(y + 10), LEFT - 6, Math.round(y + 10), FineSigns.UNDER);
        for (Line one : row.lines()) {
            double wide = small(one);
            boolean hot = one.open() != null && hit(x, y, wide, 20, one.open());
            boolean on = one.key().equals(chosen);
            gc.setStroke(on ? MapSigns.CYAN : MapSigns.faded(MUTED, hot ? 0.95 : 0.45));
            gc.setLineWidth(1);
            gc.strokeRect(Math.round(x) + 0.5, Math.round(y) + 0.5, Math.round(wide), 19);
            write(gc, cut(one.head(), FineSigns.SAID, wide - 14), x + 8, y + 10, hot || on ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
            x += wide + 8;
        }
    }

    private void line(Brush gc, Line one, double y, double w, double up) {
        double middle = Math.round(y + TALL / 2);
        Color colour = one.worst() == 2 ? FineSigns.FAULT : one.tone().colour;
        boolean on = one.key().equals(chosen);
        boolean hot = one.open() != null && hit(LEFT, y, WIDE, TALL, one.open());
        gate(gc, one.tone(), middle);
        FineSigns.box(gc, LEFT, y, WIDE, TALL, colour, on ? 0.24 : hot ? 0.18 : one.tone() == Tone.IDLE ? 0.02 : 0.07,
                hot || on ? Color.WHITE : MapSigns.faded(colour, one.tone() == Tone.IDLE ? 0.5 : 0.85), 1.1);
        double room = WIDE - 22 - (one.worst() > 0 ? 16 : 0);
        write(gc, cut(one.head(), FineSigns.STRONG, room), LEFT + 11, y + (one.said().isEmpty() ? TALL / 2 : 12), TEXT, FineSigns.STRONG);
        write(gc, cut(one.said(), FineSigns.SMALLEST, WIDE - 22), LEFT + 11, y + 27, QUIET, FineSigns.SMALLEST);
        if (one.worst() > 0) {
            sign(gc, LEFT + WIDE - 13, y + 12, one.worst() == 2 ? FineSigns.FAULT : MapSigns.AMBER);
        }
        double x = TAGS;
        double end = w - 6;
        if (one.act() != null) {
            double wide = width(one.act(), FineSigns.STRONG) + 24;
            boolean over = one.go() != null && hit(end - wide, middle - 12, wide, 24, one.go());
            FineSigns.box(gc, end - wide, middle - 12, wide, 24, MapSigns.CYAN, over ? 0.35 : 0.12, over ? Color.WHITE : MapSigns.CYAN, 1.1);
            write(gc, one.act(), end - wide + 12, middle, over ? Color.WHITE : MapSigns.CYAN, FineSigns.STRONG);
            end -= wide + 12;
        }
        if (one.tags().isEmpty()) {
            write(gc, cut(one.more(), FineSigns.SAID, end - TAGS + 34), TAGS - 34, middle, one.tone() == Tone.LEAKS ? FineSigns.FAULT : MUTED,
                    FineSigns.SAID);
            return;
        }
        gc.save();
        gc.translate(0, up);
        FineSigns.cable(gc, strand(one.key(), LEFT + WIDE + 1, middle - up, TAGS - 6, middle - up), MapSigns.faded(colour, 0.85), 1.4);
        gc.restore();
        MapSigns.arrow(gc, TAGS - 2, middle, 1, colour);
        List<Tag> tags = one.tags();
        for (int i = 0; i < tags.size(); i++) {
            Tag tag = tags.get(i);
            double wide = Math.min(end - x, width(tag.name(), FineSigns.SAID) + 32);
            String left = i + 1 < tags.size() ? "+" + (tags.size() - i) : "";
            boolean fits = x + width(tag.name(), FineSigns.SAID) + 32 <= end - (i + 1 < tags.size() ? 34 : 0);
            if (!fits && i > 0) {
                write(gc, left.isEmpty() ? "+1" : left, x + 2, middle, MapSigns.DIM, FineSigns.SAID);
                return;
            }
            FineSigns.box(gc, x, middle - 11, wide, 22, tag.colour(), 0.07, MapSigns.faded(tag.colour(), 0.55), 1);
            Glyph.drawThin(gc, tag.sign(), x + 7, middle - 6, 12, tag.colour());
            write(gc, cut(tag.name(), FineSigns.SAID, wide - 30), x + 24, middle, TEXT, FineSigns.SAID);
            x += wide + 8;
        }
        if (!one.more().isEmpty() && x + width(one.more(), FineSigns.SAID) < end) {
            write(gc, one.more(), x + 4, middle, MUTED, FineSigns.SAID);
        }
    }

    /** What the line does to the way it stands on. */
    private static void gate(Brush gc, Tone tone, double y) {
        double to = LEFT - 8;
        gc.setStroke(MapSigns.faded(tone.colour, tone == Tone.IDLE ? 0.6 : 1));
        gc.setLineWidth(1.4);
        gc.strokeLine(TRUNK + 1, y + 0.5, to, y + 0.5);
        switch (tone) {
            case HOLDS -> {
                gc.setFill(tone.colour);
                gc.fillRect(TRUNK + 12, y - 6, 3, 13);
                gc.fillRect(TRUNK + 18, y - 6, 3, 13);
            }
            case LEAKS -> MapSigns.arrow(gc, TRUNK + 6, y, -1, tone.colour);
            case IDLE -> {
            }
            default -> MapSigns.arrow(gc, LEFT - 3, y, 1, tone.colour);
        }
    }

    private void starts(Brush gc, double from, double w) {
        if (board.starts().isEmpty()) {
            return;
        }
        double wide = Math.min(280, (w - LEFT - 2 * 18) / 3);
        write(gc, t("start with"), LEFT, from + 8, QUIET, FineSigns.SAID);
        for (int i = 0; i < board.starts().size(); i++) {
            Start one = board.starts().get(i);
            double x = LEFT + i % 3 * (wide + 18);
            double y = from + 28 + i / 3 * 78;
            boolean hot = one.make() != null && hit(x, y, wide, 58, one.make());
            Crate.draw(gc, x, y, wide, 58, one.its() ? MapSigns.HOUSE : MUTED, one.its() ? Crate.Look.PLAIN : Crate.Look.OFF, hot);
            write(gc, cut(one.name(), FineSigns.WHO, wide - 36), x + 12, y + 19, hot || one.its() ? TEXT : MapSigns.DIM, FineSigns.WHO);
            write(gc, cut(one.said(), FineSigns.SAID, wide - 36), x + 12, y + 39, one.its() ? MapSigns.GREEN : QUIET, FineSigns.SAID);
        }
    }
}
