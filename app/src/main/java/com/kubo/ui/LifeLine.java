package com.kubo.ui;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;

/**
 * The life of a program, on one line: what happened to it as far back as somebody wrote it down, how it has been since,
 * and what becomes of it, with what would change that.
 *
 * <p>The moments are as far from each other as their words need, not as the time between them: a server that ran for
 * three weeks before five falls in a minute would show nothing.
 */
public final class LifeLine {

    public enum Sign {
        /** It goes on. */
        RING,
        /** It starts, or comes back. */
        FULL,
        /** It is stopped. */
        SQUARE,
        /** It fell, or is gone. */
        CROSS,
        UNKNOWN
    }

    /**
     * Something that happened.
     *
     * @param why what else is to be said of it, empty for nothing
     * @param up  whether it ran from then on
     */
    public record Mark(Sign sign, Color ink, String said, String when, String why, boolean up) {
    }

    /**
     * What becomes of it when something happens.
     *
     * @param when what happens
     * @param note what else is to be said of it, empty for nothing
     * @param verb what would change that, empty for nothing
     */
    public record Fate(String when, Sign sign, Color ink, String said, String note, String verb, Runnable act) {
    }

    /**
     * @param cut   more happened before what is told
     * @param since how it has been since the last thing that happened, in the colour of how it is now
     * @param fates one or two of them
     */
    public record Life(List<Mark> marks, boolean cut, String since, Color now, boolean runs, List<Fate> fates) {

        public Life {
            marks = List.copyOf(marks);
            fates = List.copyOf(fates);
        }
    }

    /** How tall it is when something has a third line, such as why it fell or what would bring it back. */
    private static final double TALL = 84;
    private static final double LINE = 24;
    /** The least and the most there is from one moment to the next, whatever their words need. */
    private static final double MOMENT = 96;
    private static final double EVEN = 200;
    public static final int MOST = 6;
    /** From one of two fates to the other, and where the words of each start after the line leaves for it. */
    private static final double FORK = 37;
    private static final double AFTER = 36;
    /** From the words of one moment to those of the next. */
    private static final double APART = 12;

    private LifeLine() {
    }

    /** How tall it is. */
    public static double tall(Life life) {
        return life.fates().size() < 2 && life.fates().stream().allMatch(fate -> fate.verb().isEmpty()) && life.marks()
                .stream().allMatch(mark -> mark.why().isEmpty()) ? TALL - 14 : TALL;
    }

    /** @param told what happened, in no more moments than it is asked for */
    public static void draw(ClickMap map, GraphicsContext gc, IntFunction<Life> told, double left, double right, double top,
                            double t) {
        double y = Math.round(top + LINE);
        List<Fate> fates = told.apply(1).fates();
        boolean fork = fates.size() > 1;
        double next = fates.isEmpty() ? 2 : Math.max(clamp((right - left) * 0.21, 152, 210), fates.stream()
                .mapToDouble(fate -> wide(fate, fork)).max().orElse(0) + (fork ? AFTER + 6 : 14));
        double present = right - next;
        double from = left + 5;
        int most = MOST;
        Life life = told.apply(most);
        double[] at = places(life.marks(), from, present, clamp((right - left) * 0.2, 100, 200));
        while (at == null && most > 1) {
            life = told.apply(--most);
            at = places(life.marks(), from, present, clamp((right - left) * 0.2, 100, 200));
        }
        List<Mark> marks = at == null ? List.of() : life.marks();

        if (life.cut()) {
            // More happened before.
            dotted(gc, left - 4, from, y, ClickMap.MUTED);
        }
        for (int i = 0; i < marks.size() - 1; i++) {
            Mark mark = marks.get(i);
            between(gc, at[i], at[i + 1], y, mark.up() ? ClickMap.faded(MapSigns.GREEN, 0.55) : mark.ink(),
                    mark.up());
        }
        double begins = marks.isEmpty() ? from : at[marks.size() - 1];
        if (life.runs()) {
            Flow.Strand strand = Flow.Strand.line(begins, y, present, y);
            gc.setStroke(life.now());
            gc.setLineWidth(1.4);
            strand.stroke(gc);
            Flow.light(gc, strand, life.now(), 1, t, 0);
        } else {
            dotted(gc, begins, present, y, life.now());
        }
        for (int i = 0; i < marks.size(); i++) {
            Mark mark = marks.get(i);
            double x = at[i];
            gc.setFill(Flow.WELL);
            gc.fillOval(x - 7, y - 7, 14, 14);
            sign(gc, mark.sign(), x, y, mark.ink());
            double wide = (i == marks.size() - 1 ? present : at[i + 1]) - x - APART;
            ClickMap.write(gc, ClickMap.cut(mark.said(), ClickMap.HEADING, wide), x - 4, y + 18, mark.ink(), ClickMap.HEADING);
            ClickMap.write(gc, ClickMap.cut(mark.when(), Flow.SMALL, wide), x - 4, y + 33, ClickMap.MUTED, Flow.SMALL);
            ClickMap.write(gc, ClickMap.cut(mark.why(), Flow.SMALL, wide), x - 4, y + 47, ClickMap.MUTED, Flow.SMALL);
        }
        double wide = Flow.width(life.since(), ClickMap.HEADING);
        ClickMap.write(gc, life.since(), Math.max(left, Math.min(present - 10 - wide, Math.max(begins + 8, (begins + present - wide)
                / 2))), y - 13, life.now(), ClickMap.HEADING);
        if (fork) {
            fork(map, gc, life.fates(), present, y);
        } else if (!life.fates().isEmpty()) {
            after(map, gc, life.fates().get(0), present, right, y);
        }
    }

    /**
     * Where each moment is: as far from the next as its words need, and as evenly as that allows.
     *
     * @param after the least there is after the last one, to say how it has been since
     * @return null when there is no room for so many
     */
    static double[] places(List<Mark> marks, double from, double present, double after) {
        double[] at = new double[marks.size()];
        Arrays.fill(at, from);
        int gaps = at.length - 1;
        if (gaps < 1) {
            return at;
        }
        double[] needed = marks.stream().limit(gaps).mapToDouble(LifeLine::wide).toArray();
        double room = present - from - Math.max(after, wide(marks.get(gaps)));
        if (Arrays.stream(needed).sum() > room || room / gaps < MOMENT) {
            return null;
        }
        double even = Math.min(EVEN, room / gaps);
        // What the widest have more than the others is taken from these.
        for (int i = 0; i < gaps; i++) {
            double level = even;
            double over = Arrays.stream(needed).map(one -> Math.max(one, level)).sum() - room;
            if (over <= 0) {
                break;
            }
            even -= over / Arrays.stream(needed).filter(one -> one < level).count();
        }
        for (int i = 0; i < gaps; i++) {
            at[i + 1] = at[i] + Math.max(needed[i], even);
        }
        return at;
    }

    /** What the words of a moment need, and what stands between them and those of the next. */
    private static double wide(Mark mark) {
        return Math.max(Flow.width(mark.said(), ClickMap.HEADING), Math.max(Flow.width(mark.when(), Flow.SMALL),
                Flow.width(mark.why(), Flow.SMALL))) + APART;
    }

    /** How wide what is said of it is, with its verb: under it, or beside it when there are two. */
    private static double wide(Fate fate, boolean fork) {
        double said = Flow.width(fate.said(), ClickMap.HEADING);
        double verb = fate.verb().isEmpty() ? 0 : Flow.width(fate.verb(), Flow.SMALL);
        double when = Flow.width(fate.when(), Flow.SMALL);
        return Math.max(when, fork ? said + (verb == 0 ? 0 : verb + 14) : Math.max(said, verb));
    }

    /** What becomes of it, at the end of the same line. */
    private static void after(ClickMap map, GraphicsContext gc, Fate fate, double present, double right, double y) {
        double end = right - 7;
        ClickMap.line(gc, present, y - 6, present, y + 6, Flow.TEXT);
        dotted(gc, present + 5, end - 7, y, fate.ink());
        ClickMap.write(gc, fate.when(), present + 12, y - 13, ClickMap.MUTED, Flow.SMALL);
        sign(gc, fate.sign(), end, y, fate.ink());
        ClickMap.write(gc, fate.said(), present + 12, y + 18, fate.ink(), ClickMap.HEADING);
        if (!fate.note().isEmpty()) {
            ClickMap.write(gc, fate.note(), present + 12, y + 34, ClickMap.MUTED, Flow.SMALL);
        }
        if (fate.act() != null && !fate.verb().isEmpty()) {
            map.verb(gc, fate.verb(), present + 12, y + 35, MapSigns.CYAN, fate.act());
        }
    }

    /** The line parts for each thing that may happen, one under the other. */
    private static void fork(ClickMap map, GraphicsContext gc, List<Fate> fates, double present, double y) {
        for (int i = 0; i < fates.size(); i++) {
            Fate fate = fates.get(i);
            double at = Math.round(y - 8 + i * FORK);
            double sign = present + AFTER - 13;
            gc.setStroke(ClickMap.faded(fate.ink(), 0.7));
            gc.setLineWidth(1);
            gc.setLineDashes(2, 4);
            Flow.Strand.cubic(present + 2, y, present + 13, y, present + 5, at, sign - 7, at).stroke(gc);
            gc.setLineDashes();
            sign(gc, fate.sign(), sign, at, fate.ink());
            double x = present + AFTER;
            ClickMap.write(gc, fate.when(), x, at - 7.5, ClickMap.MUTED, Flow.SMALL);
            double after = x + ClickMap.write(gc, fate.said(), x, at + 7.5, fate.ink(), ClickMap.HEADING) + 14;
            if (fate.act() != null && !fate.verb().isEmpty()) {
                map.verb(gc, fate.verb(), after, at + 7.5, MapSigns.CYAN, fate.act());
            }
        }
        ClickMap.line(gc, present, y - 6, present, y + 6, Flow.TEXT);
    }

    // Signs

    public static void sign(GraphicsContext gc, Sign sign, double x, double y, Color ink) {
        switch (sign) {
            case RING, FULL -> {
                gc.setStroke(ink);
                gc.setLineWidth(1.2);
                gc.strokeOval(x - 4, y - 4, 8, 8);
                if (sign == Sign.FULL) {
                    gc.setFill(ink);
                    gc.fillOval(x - 1.8, y - 1.8, 3.6, 3.6);
                }
            }
            case SQUARE -> {
                gc.setStroke(ink);
                gc.setLineWidth(1.2);
                gc.strokeRect(x - 3.5, y - 3.5, 7, 7);
            }
            case CROSS -> Flow.stop(gc, x, y, ink);
            case UNKNOWN -> ClickMap.write(gc, "?", x - 3, y, ink, ClickMap.HEADING);
        }
    }

    private static void between(GraphicsContext gc, double from, double to, double y, Color colour, boolean ran) {
        if (ran) {
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokeLine(from, y, to, y);
        } else {
            dotted(gc, from, to, y, colour);
        }
    }

    public static void dotted(GraphicsContext gc, double from, double to, double y, Color colour) {
        gc.setStroke(ClickMap.faded(colour, 0.7));
        gc.setLineWidth(1);
        gc.setLineDashes(2, 5);
        gc.strokeLine(from, y, to, y);
        gc.setLineDashes();
    }

    private static double clamp(double value, double least, double most) {
        return Math.max(least, Math.min(most, value));
    }
}
