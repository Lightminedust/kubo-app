package com.kubo.ui.users;

import com.kubo.ui.Earth;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;

/**
 * What a window changes, drawn as the piece of the map it is about: from where, with what, through which door, who, to what. It
 * follows every choice made under it, and a line that will no longer go through is cut where that is.
 */
final class RouteStrip extends Flow {

    enum Kind { EARTH, DESK, CHIPS, GATE, FACE, FACES, ROOT, FOLDER }

    /** One of several things at the same place, one above the other; or one of several people, side by side. */
    record Chip(Glyph.Kind sign, String words, Color ink, boolean cut) {
    }

    /**
     * One place on the way.
     *
     * @param under what is said under it, or empty
     * @param over  the same over it
     */
    record Stop(Kind kind, List<Chip> chips, String name, Color ink, Face.Look look, String under, Color underInk, String over) {

        Stop under(String words, Color colour) {
            return new Stop(kind, chips, name, ink, look, words, colour, over);
        }

        Stop over(String words) {
            return new Stop(kind, chips, name, ink, look, under, underInk, words);
        }
    }

    static final double TALL = 138;
    private static final double MIDDLE = 72;
    private static final double SIDE = 26;

    private static final int FACES = 5;

    private List<Stop> stops = List.of();
    /** The stop nothing gets to: all from there on is dim. */
    private int cut = -1;
    /** Whether the line before that one is crossed out, and not only waiting for what is asked. */
    private boolean crossed;

    RouteStrip() {
        super(TALL);
        getStyleClass().remove("kdiagram");
        setMinWidth(0);
    }

    // The places

    static Stop earth(String under) {
        return new Stop(Kind.EARTH, List.of(), "", MapSigns.MAGENTA, null, under, TEXT, "");
    }

    /** The computer itself, for somebody who sits at it. */
    static Stop desk(String under) {
        return new Stop(Kind.DESK, List.of(), "", MapSigns.CYAN, null, under, TEXT, "");
    }

    static Stop chips(List<Chip> chips, String under) {
        return new Stop(Kind.CHIPS, List.copyOf(chips), "", chips.isEmpty() ? QUIET : chips.get(0).ink(), null, under, TEXT, "");
    }

    static Stop key(String name) {
        return chips(List.of(new Chip(Glyph.Kind.KEY, "", FineSigns.VIOLET, false)), name);
    }

    static Stop password(String name) {
        return chips(List.of(new Chip(Glyph.Kind.LOCK, "", MapSigns.AMBER, false)), name);
    }

    static Stop chip(String words, Color ink, String under) {
        return chips(List.of(new Chip(null, words, ink, false)), under).under(under, MUTED);
    }

    static Stop gate(Color ink, String under) {
        return new Stop(Kind.GATE, List.of(), "", ink, null, under, ink, "");
    }

    static Stop face(String name, Face.Look look) {
        return new Stop(Kind.FACE, List.of(), name, look == Face.Look.OFF ? QUIET : MapSigns.CYAN, look, name, look == Face.Look.OFF ? MUTED : TEXT,
                "");
    }

    /** Those who are in the same group. */
    static Stop faces(List<Person> people, String under) {
        return new Stop(Kind.FACES, people.stream().limit(FACES).map(one -> new Chip(null, one.name(), PeopleMap.colour(one.power()), one.shut()))
                .toList(), people.size() > FACES ? "+" + (people.size() - FACES) : "", MapSigns.CYAN, null, under, MUTED, "");
    }

    static Stop root(String under) {
        return new Stop(Kind.ROOT, List.of(), "", MapSigns.AMBER, null, under, MapSigns.AMBER, "");
    }

    static Stop folder(String path, Color ink) {
        return new Stop(Kind.FOLDER, List.of(), path, ink, null, path, TEXT, "");
    }

    /** What somebody gets to, as one place. */
    static Stop to(List<Target> targets) {
        Target first = targets.isEmpty() ? null : targets.get(0);
        if (targets.size() == 1 && first.kind() == Target.Kind.FOLDER) {
            return folder(first.name(), first.ink()).over(first.said());
        }
        List<Chip> chips = new ArrayList<>();
        targets.stream().limit(3).forEach(target -> chips.add(new Chip(target.kind() == Target.Kind.FOLDER ? Glyph.Kind.FOLDER : target.kind()
                == Target.Kind.TUNNEL ? Glyph.Kind.LINK : null, target.name(), target.ink(), false)));
        return targets.size() == 1 ? chips(chips, first.said()).under(first.said(), first.ink()) : chips(chips, targets.size() > 3 ? "+" + (targets
                .size() - 3) : "").under(targets.size() > 3 ? "+" + (targets.size() - 3) : "", MUTED);
    }

    // What is shown

    void show(List<Stop> its) {
        show(its, -1, false);
    }

    /** @param cut the first of them that is not reached, the line to it crossed out; or -1 */
    void show(List<Stop> its, int cut) {
        show(its, cut, true);
    }

    /** @param from the first of them that waits for what is asked, or -1 */
    void waits(List<Stop> its, int from) {
        show(its, from, false);
    }

    private void show(List<Stop> its, int from, boolean cross) {
        stops = List.copyOf(its);
        cut = from;
        crossed = cross;
        paint();
    }

    // Drawing

    private static double half(Stop stop) {
        return switch (stop.kind()) {
            case EARTH -> 17;
            case DESK -> 20;
            case CHIPS -> stop.chips().stream().mapToDouble(RouteStrip::wide).max().orElse(40) / 2;
            case GATE -> 16;
            case FACE -> 23;
            case FACES -> Math.max(1, stop.chips().size()) * 38 / 2.0 + (stop.name().isEmpty() ? 0 : 14);
            case ROOT -> 34;
            case FOLDER -> 16;
        };
    }

    private static double wide(Chip chip) {
        return chip.words().isEmpty() ? 40 : FineSigns.chip(shown(chip)) + (chip.sign() == null ? 0 : 18);
    }

    private static String shown(Chip chip) {
        return fit(chip.words(), FineSigns.STRONG, 190);
    }

    /** How far to each side what stands there and is said of it goes. */
    private static double room(Stop stop) {
        return Math.max(half(stop), Math.max(width(stop.under(), FineSigns.SAID), width(stop.over(), FineSigns.SAID)) / 2);
    }

    @Override
    protected void paint(Brush gc, double w, double h, double t) {
        int many = stops.size();
        if (many == 0) {
            return;
        }
        double[] at = places(w);
        for (int i = 0; i < many; i++) {
            gc.setGlobalAlpha(cut >= 0 && i >= cut ? 0.45 : 1);
            if (i > 0) {
                between(gc, i, at, t);
            }
            stop(gc, stops.get(i), at[i], w, t);
        }
        gc.setGlobalAlpha(1);
    }

    /** The first at the left, the last at the right, and as much between one and the next everywhere. */
    private double[] places(double w) {
        int many = stops.size();
        double[] at = new double[many];
        if (many == 1) {
            at[0] = w / 2;
            return at;
        }
        double left = SIDE + Math.max(half(stops.get(0)), Math.min(70, room(stops.get(0))));
        double right = w - SIDE - Math.max(half(stops.get(many - 1)), Math.min(100, room(stops.get(many - 1))));
        double solid = 0;
        for (int i = 0; i < many; i++) {
            solid += i == 0 || i == many - 1 ? half(stops.get(i)) : 2 * half(stops.get(i));
        }
        double gap = Math.max(16, (right - left - solid) / (many - 1));
        double x = left;
        for (int i = 0; i < many; i++) {
            at[i] = Math.round(x);
            x += half(stops.get(i)) + gap + (i + 1 < many ? half(stops.get(i + 1)) : 0);
        }
        return at;
    }

    private void between(Brush gc, int i, double[] at, double t) {
        Stop before = stops.get(i - 1);
        Stop next = stops.get(i);
        double from = at[i - 1] + half(before) + 4;
        double to = at[i] - half(next) - 4;
        if (to - from < 6) {
            return;
        }
        boolean stopped = cut >= 0 && i >= cut;
        List<Chip> many = before.kind() == Kind.CHIPS && before.chips().size() > 1 ? before.chips() : null;
        List<Chip> fork = next.kind() == Kind.CHIPS && next.chips().size() > 1 ? next.chips() : null;
        int lines = many != null ? many.size() : fork != null ? fork.size() : 1;
        for (int j = 0; j < lines; j++) {
            Chip chip = many != null ? many.get(j) : fork != null ? fork.get(j) : null;
            double apart = lines == 1 ? 0 : (j - (lines - 1) / 2.0) * 30;
            double start = many != null ? at[i - 1] + wide(chip) / 2 + 4 : from;
            double end = fork != null ? at[i] - wide(chip) / 2 - 4 : to;
            Strand strand = FineSigns.bend(start, MIDDLE + (many != null ? apart : 0), many != null ? to - 14 : from + 12, end, MIDDLE + (fork
                    != null ? apart : 0));
            boolean off = stopped || chip != null && chip.cut();
            boolean theirs = before.kind() == Kind.FACE || before.kind() == Kind.FACES;
            Color ink = chip != null ? chip.ink() : theirs && next.kind() != Kind.FACE ? next.ink() : before.ink();
            if (off) {
                FineSigns.dashed(gc, strand, FineSigns.DEAD, 1.3);
                if (i == cut && crossed || chip != null && chip.cut() && !stopped) {
                    double alpha = gc.getGlobalAlpha();
                    gc.setGlobalAlpha(1);
                    double[] middle = strand.middle();
                    stop(gc, middle[0], middle[1], FineSigns.FAULT);
                    gc.setGlobalAlpha(alpha);
                }
            } else {
                FineSigns.cable(gc, strand, ink, 1.6);
                light(gc, strand, ink, 1, t, i * 0.37 % 1);
            }
        }
        if (i == stops.size() - 1 && next.kind() != Kind.FACE && !stopped && fork == null) {
            MapSigns.arrow(gc, to + 4, MIDDLE, 1, before.kind() == Kind.FACE || before.kind() == Kind.FACES ? next.ink() : before.ink());
        }
    }

    private void stop(Brush gc, Stop stop, double x, double w, double t) {
        double y = MIDDLE;
        double low = 34;
        switch (stop.kind()) {
            case EARTH -> Earth.draw(gc, x, y, 16, t, stop.ink());
            case DESK -> MapSigns.laptop(gc, x, y, 38, true, false);
            case GATE -> PeopleSigns.gate(gc, x, y, 38, stop.ink());
            case FACE -> PeopleSigns.framed(gc, x - 23, y, 46, 46, 32, stop.name(), stop.look(), stop.ink(), false, t);
            case FACES -> {
                double from = x - half(stop);
                for (Chip one : stop.chips()) {
                    PeopleSigns.small(gc, Math.round(from), y, one.words(), one.cut() ? Face.Look.OFF : Face.Look.ASLEEP, one.ink(), false, t);
                    from += 38;
                }
                FineSigns.text(gc, stop.name(), from + 2, y, MUTED, FineSigns.SAID);
                if (stop.chips().isEmpty()) {
                    FineSigns.ring(gc, x, y, 13, FineSigns.DEAD);
                }
            }
            case ROOT -> {
                PeopleSigns.root(gc, x, y, 20, stop.ink(), false);
                low = 40;
            }
            case FOLDER -> Glyph.drawThin(gc, Glyph.Kind.FOLDER, Math.round(x - 11), Math.round(y - 11), 22, stop.ink());
            case CHIPS -> {
                int many = stop.chips().size();
                for (int j = 0; j < many; j++) {
                    chip(gc, stop.chips().get(j), x, y + (many == 1 ? 0 : (j - (many - 1) / 2.0) * 30), many == 1);
                }
                low = many == 1 ? 34 : 34 + (many - 1) * 13;
            }
        }
        said(gc, stop.under(), x, y + low, w, stop.underInk(), stop.kind() == Kind.FACE ? FineSigns.STRONG : FineSigns.SAID);
        said(gc, stop.over(), x, y - 34, w, QUIET, FineSigns.SAID);
    }

    private static void chip(Brush gc, Chip chip, double x, double y, boolean alone) {
        double wide = wide(chip);
        double tall = alone ? 26 : 22;
        Color ink = chip.cut() ? FineSigns.DEAD : chip.ink();
        if (chip.words().isEmpty()) {
            FineSigns.sign(gc, x - wide / 2, y, wide, tall, chip.sign(), ink, !chip.cut());
            return;
        }
        FineSigns.chip(gc, x - wide / 2, y, wide, tall, "", ink, alone && !chip.cut());
        Font font = FineSigns.STRONG;
        double from = x - width(shown(chip), font) / 2 + (chip.sign() == null ? 0 : 9);
        if (chip.sign() != null) {
            Glyph.drawThin(gc, chip.sign(), Math.round(from - 20), Math.round(y - 7), 14, ink);
        }
        FineSigns.text(gc, shown(chip), from, y, chip.cut() ? MUTED : alone ? Color.WHITE : ink, font);
    }

    /** Words in the middle of a place, kept inside the window. */
    private static void said(Brush gc, String words, double x, double y, double w, Color ink, Font font) {
        if (words.isEmpty()) {
            return;
        }
        String shown = fit(words, font, 210);
        double wide = width(shown, font);
        FineSigns.text(gc, shown, Math.max(0, Math.min(w - wide, x - wide / 2)), y, ink, font);
    }
}
