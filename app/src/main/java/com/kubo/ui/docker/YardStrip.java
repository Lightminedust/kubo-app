package com.kubo.ui.docker;

import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import java.util.List;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

/** What a window is about, from left to right: who comes in, the container, what it keeps, and what changes of it. */
public final class YardStrip extends Flow {

    public enum Sign { BOX, LAYERS, DISC, FOLDER, FILE, COMPUTER, SERVER, CHIP, GLOBE, SHIELD, HUB, PERSON }

    /**
     * One thing on the way.
     *
     * @param above told over it, empty for nothing
     * @param share how much of what it may take a container takes, 0 to 1
     * @param ghost it is not there yet, or not any more
     */
    public record Stop(Sign sign, Color colour, String name, String said, String above, double share, boolean ghost) {

        public static Stop box(Color colour, String name, String said, double share) {
            return new Stop(Sign.BOX, colour, name, said, "", share, false);
        }

        public static Stop of(Sign sign, Color colour, String name, String said) {
            return new Stop(sign, colour, name, said, "", 0, false);
        }

        public Stop over(String words) {
            return new Stop(sign, colour, name, said, words, share, ghost);
        }

        Stop gone() {
            return new Stop(sign, colour, name, said, above, share, true);
        }
    }

    /** From one to the next. @param open nothing goes through it any more, or not yet */
    public record Tie(Color colour, boolean dashed, boolean open) {
        public static Tie of(Color colour) {
            return new Tie(colour, false, false);
        }

        public static Tie dashed(Color colour) {
            return new Tie(colour, true, false);
        }

        public static Tie cut() {
            return new Tie(FineSigns.FAULT, true, true);
        }
    }

    private static final double TALL = 150;
    private static final double MIDDLE = 76;
    private static final Font NAME = FineSigns.STRONG;

    private List<Stop> stops = List.of();
    private List<Tie> ties = List.of();
    /** The one something goes along now while a job is on its way, negative when none is. */
    private int at = -1;

    public YardStrip() {
        super(TALL);
        getStyleClass().remove("kdiagram");
    }

    /** @param ties one less than there are stops; a null one draws nothing */
    public void show(List<Stop> stops, List<Tie> ties) {
        this.stops = List.copyOf(stops);
        this.ties = ties;
        paint();
    }

    /** A job is at this one; negative when it is over. */
    public void at(int tie) {
        at = tie;
        paint();
    }

    private static double wide(Stop stop) {
        return switch (stop.sign()) {
            case BOX -> 84;
            case LAYERS -> 56;
            case GLOBE -> 56;
            case CHIP -> Math.max(46, FineSigns.chip(stop.name()) + 8);
            case SHIELD, HUB -> 36;
            case COMPUTER, SERVER -> 44;
            case DISC -> 32;
            case FOLDER, FILE, PERSON -> 34;
        };
    }

    /** What is told of one, wide as its longest line: two of them have more room than five. */
    private double told(Stop stop) {
        double words = Math.max(width(stop.said(), FineSigns.SAID), width(stop.above(), FineSigns.SAID));
        return Math.max(wide(stop), Math.min(stops.size() < 3 ? 250 : 170, Math.max(stop.sign() == Sign.CHIP ? 0 : width(stop.name(), NAME), words)));
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (stops.isEmpty()) {
            return;
        }
        double all = stops.stream().mapToDouble(this::told).sum();
        int gaps = Math.max(1, stops.size() - 1);
        double gap = Math.max(18, Math.min(64, (w - 40 - all) / gaps));
        double scale = Math.min(1, (w - 40) / (all + gap * (stops.size() - 1)));
        double x = (w - (all + gap * (stops.size() - 1)) * scale) / 2;
        double[] middle = new double[stops.size()];
        for (int i = 0; i < stops.size(); i++) {
            double its = told(stops.get(i));
            middle[i] = Math.round((x + its / 2 * scale));
            x += (its + gap) * scale;
        }
        for (int i = 0; i + 1 < stops.size() && i < ties.size(); i++) {
            if (ties.get(i) != null) {
                tie(gc, ties.get(i), middle[i] + wide(stops.get(i)) / 2 + 6, middle[i + 1] - wide(stops.get(i + 1)) / 2 - 5, i, t);
            }
        }
        for (int i = 0; i < stops.size(); i++) {
            stop(gc, stops.get(i), middle[i], i, t);
        }
    }

    private void tie(GraphicsContext gc, Tie tie, double from, double to, int index, double t) {
        if (to - from < 8) {
            return;
        }
        Color colour = tie.colour();
        boolean waits = at >= 0 && index > at;
        gc.setStroke(MapSigns.faded(colour, waits ? 0.35 : 1));
        gc.setLineWidth(1.6);
        if (tie.dashed() || waits) {
            gc.setLineDashes(2, 5);
        }
        gc.strokeLine(from, MIDDLE, tie.open() ? to - 2 : to - 6, MIDDLE);
        gc.setLineDashes();
        FineSigns.dot(gc, from, MIDDLE, MapSigns.faded(colour, waits ? 0.4 : 1), 2.4);
        if (tie.open()) {
            BoxSigns.cross(gc, (from + to) / 2, MIDDLE, 5, colour);
            return;
        }
        MapSigns.arrow(gc, to, MIDDLE, 1, MapSigns.faded(colour, waits ? 0.4 : 1));
        if (at < 0 ? !tie.dashed() : index == at) {
            light(gc, Strand.line(from, MIDDLE, to - 6, MIDDLE), colour, 1, t, index * 0.31);
        }
    }

    private void stop(GraphicsContext gc, Stop stop, double x, int index, double t) {
        boolean waits = at >= 0 && index > at + 1;
        Color colour = MapSigns.faded(stop.colour(), waits ? 0.45 : 1);
        switch (stop.sign()) {
            case BOX -> BoxSigns.box(gc, x - 42, MIDDLE, 84, 52, colour, stop.share(), stop.ghost() ? BoxSigns.Look.OFF : BoxSigns.Look.PLAIN,
                    BoxSigns.Cut.BIG);
            case LAYERS -> BoxSigns.layers(gc, x, MIDDLE + 17, 54, 5, stop.share() > 0 ? (int) Math.max(1, Math.round(stop.share() * 5)) : 0, colour);
            case DISC -> BoxSigns.disc(gc, x - 16, MIDDLE, 32, 34, colour, stop.ghost());
            case GLOBE -> Earth.draw(gc, x, MIDDLE, 27, t, colour);
            case SHIELD -> MapSigns.shield(gc, x, MIDDLE, 34, 40, colour, !stop.ghost(), true);
            case HUB -> BoxSigns.hub(gc, x, MIDDLE, 18, colour);
            case CHIP -> FineSigns.chip(gc, x - wide(stop) / 2, MIDDLE, wide(stop), 24, stop.name(), colour, !stop.ghost());
            case FOLDER -> glyph(gc, Glyph.Kind.FOLDER, x, 34, colour);
            case FILE -> glyph(gc, Glyph.Kind.FILE, x, 34, colour);
            case PERSON -> glyph(gc, Glyph.Kind.USER, x, 34, colour);
            case COMPUTER -> glyph(gc, Glyph.Kind.LAPTOP, x, 42, colour);
            case SERVER -> glyph(gc, Glyph.Kind.SERVER, x, 40, colour);
        }
        double room = Math.max(told(stop), 60) + 14;
        if (!stop.above().isEmpty()) {
            middle(gc, stop.above(), x, 28, room, QUIET, FineSigns.SAID);
        }
        double y = MIDDLE + 46;
        if (stop.sign() != Sign.CHIP && !stop.name().isEmpty()) {
            middle(gc, stop.name(), x, y, room, waits ? QUIET : stop.ghost() ? MUTED : TEXT, NAME);
            y += 15;
        }
        if (!stop.said().isEmpty()) {
            middle(gc, stop.said(), x, y, room, MUTED, FineSigns.SAID);
        }
    }

    private static void glyph(GraphicsContext gc, Glyph.Kind kind, double x, double size, Color colour) {
        Glyph.drawThin(gc, kind, Math.round(x - size / 2), Math.round(MIDDLE - size / 2), size, colour);
    }

    private static void middle(GraphicsContext gc, String words, double x, double y, double room, Color ink, Font font) {
        String told = fit(words, font, room);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(ink);
        gc.fillText(told, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
