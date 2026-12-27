package com.kubo.ui.network;

import java.util.ArrayList;
import java.util.List;

/**
 * Where everything stands on the picture of one port, one thing under the other, and the lines between them. In pixels,
 * from the top left of the picture.
 *
 * <p>One line comes down from the top to the port. Whatever is on the only way there stands on that line; whoever else
 * calls joins it from beside. Under the port a line leaves for each kind of what it calls: those that go further down
 * are further left, so that none crosses another.
 */
final class PortPlan {

    /** The line everything comes by, the ports beside it, and the left of those that stand on it. */
    static final double TRUNK = 19;
    static final double CHIP = 46;
    static final double PLATE = 4;
    /** Between a port and its name. */
    static final double BESIDE = 9;

    /** A line of a name, a line of small words. */
    static final double NAME = 16;
    static final double WORDS = 14;

    static final double ROUND = 6;
    static final double SHIELD = 21;
    static final double SHIELD_TALL = 25;
    static final double PLATE_TALL = 25;
    private static final double TOP = 5;
    private static final double SIGN = 26;
    private static final double LANE = 6;
    /** How much larger the gaps, and how they talk, are drawn at the most when there is room for it. */
    private static final double MOST = 1.8;

    /**
     * What one thing asks for.
     *
     * @param names how many lines its name takes
     * @param words how many lines of small words are under it
     * @param extra what else stands under them
     * @param voice how tall how they talk is, at the least
     */
    record Asked(int names, int words, double extra, double voice) {

        double tall(double loose) {
            return names * NAME + words * WORDS + extra + voice * loose;
        }
    }

    /** Things called under one heading: on the server, on a private network, on the internet. */
    record Shore(List<Asked> rows, List<Integer> hues) {

        Shore {
            rows = List.copyOf(rows);
            hues = List.copyOf(hues);
        }
    }

    /**
     * Everything to be placed, from the top.
     *
     * @param apart  how far one thing is from the next at the least
     * @param sky    where people come from, null when nobody does
     * @param door   whether they go through the edge of the server
     * @param mark   whether something stands on their line just under it: a cross, a ring
     * @param beside who calls the first thing on the line
     * @param steps  what is on the line before what is looked at
     * @param within whether what is looked at is on the server; it is under the edge it is called through otherwise
     * @param here   what it calls on the server
     * @param away   what it calls outside
     */
    record Wishes(double apart, Asked sky, boolean door, boolean mark, List<Asked> beside, List<Asked> steps, boolean within,
                  Asked self, Shore here, List<Shore> away) {
    }

    /**
     * Where one thing stands.
     *
     * @param y     the middle of the first line of its name
     * @param voice how tall how they talk is
     */
    record Spot(double top, double y, double bottom, double voice) {
    }

    private Spot sky;
    private double door = -1;
    private double edge = -1;
    private final List<Spot> beside = new ArrayList<>();
    private final List<Spot> steps = new ArrayList<>();
    private Spot self;
    private final List<Spot> called = new ArrayList<>();
    private final List<Double> edges = new ArrayList<>();
    private final List<Double> lanes = new ArrayList<>();
    private double tall;

    /** @param h how much room there is; things are larger and further apart when there is more than they need */
    PortPlan(Wishes all, double h) {
        double least = place(all, 1);
        if (h > least) {
            double most = place(all, MOST);
            place(all, most <= h ? MOST : 1 + (MOST - 1) * (h - least) / (most - least));
        }
        lanes(all);
    }

    private double place(Wishes all, double loose) {
        beside.clear();
        steps.clear();
        called.clear();
        edges.clear();
        double apart = all.apart() * loose;
        double y = TOP;
        if (all.sky() != null) {
            sky = new Spot(y, y + SIGN / 2, y + Math.max(SIGN, all.sky().tall(loose)), all.sky().voice() * loose);
            y = sky.bottom() + apart;
        }
        if (all.door()) {
            door = y + SHIELD_TALL / 2;
            y = door + SHIELD_TALL / 2 + (all.mark() ? 14 : 0) + apart;
        }
        for (Asked one : all.beside()) {
            y = add(beside, one, y, loose) + apart;
        }
        // An arrow comes down on each of those on the line.
        double arrow = all.apart() > 8 ? 5 : 3;
        boolean comes = all.sky() != null || !beside.isEmpty();
        for (Asked one : all.steps()) {
            y = add(steps, one, y + (comes ? arrow : 0), loose) + apart;
            comes = true;
        }
        if (!all.within()) {
            edge = y + WORDS / 2;
            y = edge + WORDS / 2 + apart;
        }
        y += comes ? arrow : 0;
        self = new Spot(y, y + PLATE_TALL / 2, y + Math.max(PLATE_TALL, all.self().tall(loose) + PLATE_TALL - NAME), 0);
        y = self.bottom() + apart;
        for (Asked one : all.here().rows()) {
            y = add(called, one, y, loose) + apart;
        }
        for (Shore shore : all.away()) {
            edges.add(y + WORDS / 2);
            y += WORDS + apart * 0.8;
            for (Asked one : shore.rows()) {
                y = add(called, one, y, loose) + apart;
            }
        }
        tall = y - apart + TOP;
        return tall;
    }

    private static double add(List<Spot> spots, Asked one, double y, double loose) {
        double bottom = y + 3 + one.tall(loose);
        spots.add(new Spot(y, y + NAME / 2 + 1.5, bottom, one.voice() * loose));
        return bottom;
    }

    /** The furthest down has the furthest left; neighbours of one colour share theirs. */
    private void lanes(Wishes all) {
        List<Integer> hues = new ArrayList<>(all.here().hues());
        all.away().forEach(shore -> hues.addAll(shore.hues()));
        int count = 0;
        List<Integer> index = new ArrayList<>();
        for (int i = hues.size() - 1; i >= 0; i--) {
            count += i == hues.size() - 1 || !hues.get(i).equals(hues.get(i + 1)) ? 1 : 0;
            index.add(0, count - 1);
        }
        double step = count < 2 ? 0 : Math.min(LANE, (CHIP - 13 - TRUNK) / (count - 1));
        index.forEach(lane -> lanes.add(TRUNK + lane * step));
    }

    double tall() {
        return tall;
    }

    Spot sky() {
        return sky;
    }

    /** The edge of the server where people come in, negative when they do not. */
    double door() {
        return door;
    }

    /** The edge a call goes out by, when what is looked at is outside; negative otherwise. */
    double edge() {
        return edge;
    }

    List<Spot> beside() {
        return beside;
    }

    List<Spot> steps() {
        return steps;
    }

    Spot self() {
        return self;
    }

    /** What is called on the server, then outside. */
    List<Spot> called() {
        return called;
    }

    /** The edges what is outside stands under, one for each shore. */
    List<Double> edges() {
        return edges;
    }

    /** The line from who calls to the first thing on the line, whose top is there. */
    double[] from(int caller, double x, double top) {
        double y = beside.get(caller).y();
        return new double[]{x, y, TRUNK, y, TRUNK, top};
    }

    /** The line from what is looked at to what it calls. */
    double[] to(int called, double x) {
        double y = this.called.get(called).y();
        double lane = lanes.get(called);
        return new double[]{lane, self.y() + PLATE_TALL / 2, lane, y, x, y};
    }
}
