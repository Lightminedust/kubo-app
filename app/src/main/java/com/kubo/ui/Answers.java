package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.Flow.Strand;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A wait, drawn: this computer, the server at the other end of the line, and under them each answer where it stands in the time that
 * went by. What took long is seen at once, and so is what was asked while something else was awaited.
 */
final class Answers extends Flow {

    enum Told { DONE, NONE, SKIPPED, FAILED }

    /** @param from when it was sent and @param to when it came back, in seconds since the wait began; both below 0 for what has no time */
    record Row(Told told, String what, double from, double to) {
    }

    static final double WIDE = 560;
    /** How many answers stay; the ones before them leave from the top. */
    private static final int KEPT = 9;
    private static final double HEAD = 58;
    private static final double LINE = 21;
    private static final double FOOT = 20;
    private static final double NAME = 22;
    private static final double BARS = 232;
    private static final double TIMES = 66;
    private static final double[] TICKS = {0.5, 1, 2, 5, 10, 30, 60, 300};

    private final List<Row> rows = new ArrayList<>();
    private String action = "";
    private String who = "";
    private String waiting = "";
    /** What went wrong, told in full under the rest, or empty. */
    private String trouble = "";
    private long began;
    /** When it was over, in seconds; below 0 while it goes on. */
    private double ended = -1;

    Answers() {
        super(HEAD, false);
        getStyleClass().remove("kdiagram");
        setMinWidth(WIDE);
        setPrefWidth(WIDE);
        room();
    }

    void begin(String action, String who, String waiting) {
        rows.clear();
        trouble = "";
        ended = -1;
        began = System.nanoTime();
        name(action, who, waiting);
        room();
    }

    /** The same wait goes on under other words. */
    void name(String action, String who, String waiting) {
        this.action = action;
        this.who = who;
        this.waiting = waiting;
        paint();
    }

    double now() {
        return ended >= 0 ? ended : (System.nanoTime() - began) / 1e9;
    }

    /** @param seconds how long ago it was sent, and @param took how long it took; below 0 for what has no time */
    void add(Told told, String what, double seconds, double took) {
        double from = took < 0 ? -1 : Math.max(0, now() - seconds);
        rows.add(new Row(told, what, from, took < 0 ? -1 : Math.max(from, Math.min(now(), from + took))));
        while (rows.size() > KEPT) {
            rows.remove(0);
        }
        room();
    }

    /** @param why what stopped it, or null when it went to its end */
    void end(String what, String why) {
        ended = now();
        waiting = why == null ? what : "";
        trouble = why == null ? "" : why;
        room();
    }

    /** Never less than a few lines, so the block does not grow under one's eyes with each of the first answers. */
    private void room() {
        double tall = HEAD + Math.max(4, rows.size() + 1) * LINE + FOOT + Math.max(0, said().size() - 1) * 16;
        if (tall != getPrefHeight()) {
            setMinHeight(tall);
            setPrefHeight(tall);
        }
        paint();
    }

    private List<String> said() {
        return trouble.isEmpty() ? List.of() : ClickMap.wrapped(trouble, FineSigns.LINE, WIDE - NAME, 5, " -_./:@");
    }

    static String seconds(double all) {
        String words = String.format(Locale.ROOT, "%.1f s", all);
        return Words.language() == Words.Language.FRENCH ? words.replace('.', ',') : words;
    }

    /** What a time is told as beside its line. */
    static String took(double seconds) {
        return seconds < 1 ? Math.round(seconds * 1000) + " ms" : seconds(seconds);
    }

    /** The time from one mark to the next: never so close that their words touch. */
    static double tick(double whole, double wide) {
        for (double one : TICKS) {
            if (one / whole * wide >= 44) {
                return one;
            }
        }
        return whole;
    }

    /** This computer, the line, the server. */
    static void link(GraphicsContext gc, double x, double y, double wide, Color colour, double strength, boolean cut) {
        MapSigns.laptop(gc, x + 21, y, 42, true, false);
        double from = x + 48;
        double to = x + wide - 40;
        if (cut) {
            double middle = (from + to) / 2;
            FineSigns.cable(gc, Strand.line(from, y, middle - 9, y), MapSigns.faded(colour, 0.8), 1.4);
            FineSigns.dashed(gc, Strand.line(middle + 9, y, to, y), FineSigns.DEAD, 1.2);
            gc.setStroke(colour);
            gc.setLineWidth(1.5);
            gc.strokeLine(middle - 4, y - 4, middle + 4, y + 4);
            gc.strokeLine(middle - 4, y + 4, middle + 4, y - 4);
        } else {
            FineSigns.cable(gc, Strand.line(from, y, to, y), MapSigns.faded(colour, strength), 1.6);
            MapSigns.arrow(gc, to + 5, y, 1, MapSigns.faded(colour, strength));
        }
        MapSigns.rack(gc, x + wide - 30, y, 30, 26, cut ? FineSigns.DEAD : colour, !cut, false);
    }

    private static Color colour(Told told) {
        return switch (told) {
            case DONE -> MapSigns.GREEN;
            case NONE -> FineSigns.DEAD;
            case SKIPPED -> MapSigns.AMBER;
            case FAILED -> FineSigns.FAULT;
        };
    }

    /** Whether it went well: a tick, a cross, a dash for what is not there. */
    static void mark(GraphicsContext gc, double x, double y, Told told) {
        gc.setStroke(colour(told));
        gc.setLineWidth(1.6);
        switch (told) {
            case DONE -> gc.strokePolyline(new double[]{x - 4, x - 1, x + 5}, new double[]{y, y + 3, y - 4}, 3);
            case FAILED -> {
                gc.strokeLine(x - 3.5, y - 3.5, x + 3.5, y + 3.5);
                gc.strokeLine(x - 3.5, y + 3.5, x + 3.5, y - 3.5);
            }
            default -> gc.strokeLine(x - 4, y, x + 4, y);
        }
    }

    /** A stretch of time, in ribs. */
    private static void ribs(GraphicsContext gc, double from, double to, double y, Color colour) {
        gc.setFill(colour);
        double x = Math.floor(from / 4) * 4;
        do {
            gc.fillRect(x, y - 4, 2.6, 8);
            x += 4;
        } while (x + 2.6 <= to);
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        boolean over = ended >= 0;
        boolean bad = !trouble.isEmpty();
        double now = now();
        Color colour = bad ? FineSigns.FAULT : over ? MapSigns.GREEN : MapSigns.CYAN;
        // The line breathes while the other end is awaited.
        link(gc, 0, 20, 150, colour, over ? 1 : 0.55 + 0.4 * Math.sin(now * 3.2), bad);
        double x = 168;
        String clock = seconds(now);
        double end = Flow.width(clock, FineSigns.WHO) + 16;
        FineSigns.text(gc, action, x, 11, colour, FineSigns.WHO);
        FineSigns.text(gc, ClickMap.cut(who, FineSigns.LINE, w - x - end), x, 30, MUTED, FineSigns.LINE);
        FineSigns.text(gc, clock, w - Flow.width(clock, FineSigns.WHO), 11, TEXT, FineSigns.WHO);

        double wide = w - BARS - TIMES;
        double whole = Math.max(1, now);
        double top = HEAD - 6;
        double bottom = h - FOOT - Math.max(0, said().size() - 1) * 16;
        double step = tick(whole, wide);
        for (int i = 0; i * step <= whole; i++) {
            double at = Math.round(BARS + i * step / whole * wide) + 0.5;
            gc.setStroke(FineSigns.HAIR);
            gc.setLineWidth(1);
            gc.strokeLine(at, top, at, bottom);
            FineSigns.text(gc, i == 0 ? "0" : step < 1 ? seconds(i * step) : Math.round(i * step) + " s", at + 4, bottom + 9, FineSigns.DEAD,
                    FineSigns.SMALLEST);
        }
        double y = HEAD + 4;
        double last = 0;
        for (Row row : rows) {
            mark(gc, 5, y, row.told());
            FineSigns.text(gc, ClickMap.cut(row.what(), FineSigns.LINE, BARS - NAME - 10), NAME, y,
                    row.told() == Told.DONE ? MapSigns.DIM : colour(row.told()), FineSigns.LINE);
            if (row.to() >= 0) {
                last = Math.max(last, row.to());
                ribs(gc, BARS + row.from() / whole * wide, BARS + row.to() / whole * wide, y, MapSigns.faded(colour(row.told()), 0.8));
                String took = took(row.to() - row.from());
                FineSigns.text(gc, took, w - Flow.width(took, FineSigns.SAID), y, MUTED, FineSigns.SAID);
            }
            y += LINE;
        }
        if (bad) {
            mark(gc, 5, y, Told.FAILED);
            for (String line : said()) {
                gc.setFill(WELL);
                gc.fillRect(NAME - 2, y - 9, Flow.width(line, FineSigns.LINE) + 8, 18);
                FineSigns.text(gc, line, NAME, y, FineSigns.FAULT, FineSigns.LINE);
                y += 16;
            }
        } else if (over) {
            mark(gc, 5, y, Told.DONE);
            FineSigns.text(gc, waiting, NAME, y, Color.WHITE, FineSigns.STRONG);
        } else {
            FineSigns.dot(gc, 5, y, MapSigns.faded(MapSigns.AMBER, 0.55 + 0.45 * Math.sin(now * 6)), 3);
            FineSigns.text(gc, ClickMap.cut(waiting, FineSigns.LINE, BARS - NAME - 10), NAME, y, MapSigns.AMBER, FineSigns.LINE);
            ribs(gc, BARS + last / whole * wide, BARS + wide, y, MapSigns.faded(MapSigns.AMBER, 0.45));
            String took = took(now - last);
            FineSigns.text(gc, took, w - Flow.width(took, FineSigns.SAID), y, MapSigns.AMBER, FineSigns.SAID);
        }
    }

    /** Only for the previews: as if it had begun that long ago. */
    void sinceForPreview(double seconds) {
        began = System.nanoTime() - (long) (seconds * 1e9);
        paint();
    }

    /** Only for the previews: stopped there. */
    void stopForPreview() {
        double at = now();
        if (ended < 0) {
            began = System.nanoTime() - (long) (at * 1e9);
        }
        paint();
    }

    static String waitingWords(String words) {
        return words == null || words.isBlank() ? t("waiting for the server") : words;
    }
}
