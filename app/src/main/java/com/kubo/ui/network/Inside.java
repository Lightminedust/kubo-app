package com.kubo.ui.network;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What goes from one line of a server to another on its picture, once each has its height: the calls, and the marks
 * where they start. Everything is in pixels.
 */
final class Inside {

    /**
     * What a line of the server needs.
     *
     * @param tall   how tall it is
     * @param name   how wide its name is, with what stands beside it
     * @param under  how wide what is said of it on the line under it is, 0 when no call can come there: there is none,
     *               or other ports are on it, which nobody calls
     * @param below  how many lines of words are under the name
     * @param joined how many lines of one program follow each other from this one on: they call as one
     */
    record Row(double tall, double name, double under, int below, int joined) {

        /** The middle of the name, for a line whose own middle is there. */
        double name(double y) {
            return y - below * STEP / 2;
        }
    }

    /**
     * The lines under one heading.
     *
     * @param right whether they are what only the server reaches
     * @param title how wide the heading is
     * @param ys    the middle of each line, none when they are folded: their calls go to the heading
     */
    record Group(boolean right, double head, double title, double[] ys, List<Row> rows) {
    }

    /** Several lines of one program, held together where their calls start. */
    record Bracket(double x, double top, double bottom) {
    }

    /** The mark a line's calls start at, and the end of the words it belongs to. */
    record Start(int group, int line, double from, double x, double y) {
    }

    /** From one line of words to the next. */
    static final double STEP = 16;
    /** What holds several lines together stands this far from their names, and is this wide. */
    private static final double HOLD = 7;
    private static final double HELD = 5;

    /** Which line each end of a call is on the picture, once folded groups are counted as one. */
    private record Joint(int from, int to, int out, Object hue) {
    }

    private final Wires wires;
    private final List<Wires.Wire> lines;
    private final List<List<Integer>> links = new ArrayList<>();
    private final List<Bracket> brackets = new ArrayList<>();
    private final List<Start> starts = new ArrayList<>();

    /**
     * @param hues the colour of each call
     * @param outs the middle of each line that leaves the server
     * @param door where those end
     */
    Inside(Across at, List<Group> groups, List<ServerLines.Link> calls, List<?> hues, double[] outs, double door) {
        List<Wires.Spot> spots = new ArrayList<>();
        List<int[]> lineOf = new ArrayList<>();
        Map<List<Integer>, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < groups.size(); i++) {
            Group group = groups.get(i);
            int column = at.two() && group.right() ? 1 : 0;
            double title = (group.right() ? at.chips() : at.side() + Across.INDENT) + group.title();
            index.put(List.of(i, -1), spots.size());
            lineOf.add(new int[]{i, -1});
            spots.add(new Wires.Spot(column, at.chips() - 5, group.head(), group.head(), title, group.head(), title));
            double words = group.right() ? at.inner() : at.names();
            double most = group.right() ? at.innerEnds() : at.ends();
            for (int j = 0; j < group.ys().length; j++) {
                Row row = group.rows().get(j);
                double y = group.ys()[j];
                double name = row.name(y);
                double end = Math.min(most, words + row.name());
                boolean second = row.below() > 0 && row.under() > 0;
                index.put(List.of(i, j), spots.size());
                lineOf.add(new int[]{i, j});
                spots.add(new Wires.Spot(column, at.chips(), y, name, end, second ? name + STEP : name,
                        second ? Math.min(most, words + row.under()) : end));
            }
            for (int j = 0; j < group.ys().length; j++) {
                if (group.rows().get(j).joined() > 1) {
                    hold(i, j, group, index, spots, lineOf);
                }
            }
        }
        List<Joint> joints = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            ServerLines.Link link = calls.get(i);
            int from = at(index, link.from(), true);
            int to = link.to() == null ? -1 : at(index, link.to(), false);
            Joint joint = new Joint(from, to, link.out(), hues.get(i));
            if (from == to) {
                // Both are in the same folded group.
                continue;
            }
            if (!joints.contains(joint)) {
                joints.add(joint);
                links.add(new ArrayList<>());
            }
            links.get(joints.indexOf(joint)).add(i);
        }
        this.wires = new Wires(spots, joints.stream().map(one -> new Wires.Call(one.from(), one.to(), one.out(),
                one.hue())).toList(), outs);
        Wires.Rails rails = at.rails(door);
        this.lines = wires.wires(rails);
        for (Wires.Ring ring : wires.rings(rails)) {
            Wires.Spot spot = spots.get(ring.spot());
            int[] line = lineOf.get(ring.spot());
            starts.add(new Start(line[0], line[1], ring.left() ? spot.left() : spot.end() + HOLD, ring.x(), ring.y()));
        }
    }

    /** The lines of one program: a mark that holds them, which its calls leave from its middle. */
    private void hold(int i, int j, Group group, Map<List<Integer>, Integer> index, List<Wires.Spot> spots,
                      List<int[]> lineOf) {
        int last = j + group.rows().get(j).joined() - 1;
        double x = 0;
        for (int k = j; k <= last; k++) {
            x = Math.max(x, spots.get(index.get(List.of(i, k))).end());
        }
        x += HOLD;
        double top = spots.get(index.get(List.of(i, j))).name();
        double bottom = spots.get(index.get(List.of(i, last))).name();
        brackets.add(new Bracket(x, top, bottom));
        for (int k = j; k <= last; k++) {
            int at = index.get(List.of(i, k));
            Wires.Spot spot = spots.get(at);
            spots.set(at, new Wires.Spot(spot.column(), spot.left(), spot.port(), spot.name(), x + HELD, spot.under(),
                    spot.under() == spot.name() ? x + HELD : Math.max(x + HELD, spot.last())));
        }
        double middle = (top + bottom) / 2;
        index.put(List.of(i, j, 0), spots.size());
        lineOf.add(new int[]{i, j});
        spots.add(new Wires.Spot(spots.get(index.get(List.of(i, j))).column(), 0, middle, middle, x + HELD - HOLD,
                middle, x + HELD - HOLD));
    }

    private static int at(Map<List<Integer>, Integer> index, ServerLines.Place place, boolean calls) {
        Integer held = calls ? index.get(List.of(place.group(), place.line(), 0)) : null;
        Integer own = held != null ? held : index.get(List.of(place.group(), place.line()));
        return own != null ? own : index.get(List.of(place.group(), -1));
    }

    /** How many lanes the calls of each column need, wherever its lines stand: only their order counts. */
    static Across.Need need(List<Group> groups, List<ServerLines.Link> calls, List<?> hues, int outs, boolean two,
                            double left, double inner, double bare, double chip) {
        double[] y = {0, 0};
        List<Group> placed = new ArrayList<>();
        for (Group group : groups) {
            int column = two && group.right() ? 1 : 0;
            y[column] += 40;
            double head = y[column];
            double[] ys = new double[group.rows().size()];
            for (int i = 0; i < ys.length; i++) {
                y[column] += 40;
                ys[i] = y[column];
            }
            placed.add(new Group(group.right(), head, 0, ys, group.rows()));
        }
        double[] leaving = new double[outs];
        for (int i = 0; i < outs; i++) {
            leaving[i] = Math.max(y[0], y[1]) + (i + 1) * 40;
        }
        Wires wires = new Inside(new Across(two, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), placed, calls, hues, leaving, 0).wires;
        return new Across.Need(left, inner, bare, chip, new int[]{wires.lanes(0), wires.lanes(1)}, wires.crossing());
    }

    List<Wires.Wire> lines() {
        return lines;
    }

    /** Which column a call goes along, 0 or 1; meaningless for one that goes from one to the other. */
    int lane(Wires.Wire wire) {
        return wires.spots().get(wires.calls().get(wire.call()).from()).column();
    }

    /** The calls a line of the picture stands for. */
    List<Integer> links(Wires.Wire wire) {
        return links.get(wire.call());
    }

    List<Bracket> brackets() {
        return brackets;
    }

    List<Start> starts() {
        return starts;
    }
}
