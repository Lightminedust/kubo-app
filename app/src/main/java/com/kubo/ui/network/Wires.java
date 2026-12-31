package com.kubo.ui.network;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.look.Turns;
import com.kubo.ui.look.Worn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The calls between the programs of a server, as lines that go round its words. One from the left column to the right
 * one crosses the gap between the two. One inside a column goes along it on its right, in a lane; one that leaves the
 * server goes down a lane to the bottom, and out by the wall. Everything is in pixels.
 *
 * <p>Calls share a lane when they have an end in common, whoever calls or whoever answers: what is joined on the
 * picture is what is joined on the server, and lanes that would meet stand side by side.
 */
final class Wires {

    /**
     * Where a line of the server stands.
     *
     * @param column 0 on the left, 1 on the right
     * @param left   where its port starts, which a call from the other column is plugged in
     * @param port   the middle of its port
     * @param name   the middle of its name, where its calls leave
     * @param end    where its name ends
     * @param under  the middle of what is said under its name; its name's own when nothing is
     * @param last   where that ends
     */
    record Spot(int column, double left, double port, double name, double end, double under, double last) {
    }

    /**
     * One call.
     *
     * @param to  the line that answers, or -1 when it is outside of the server
     * @param out which of the lines that leave the server it goes by, or -1
     * @param hue tells the calls drawn in one colour from the others
     */
    record Call(int from, int to, int out, Object hue) {

        boolean leaves() {
            return out >= 0;
        }
    }

    /**
     * Where the lines beside each column stand.
     *
     * @param rings where the calls of each column start
     * @param lanes the first lane of each
     * @param door  where a line that leaves the server ends
     */
    record Rails(double[] rings, double[] lanes, double door) {
    }

    /**
     * A call as it is drawn.
     *
     * @param whole the whole way, from who calls to who answers
     * @param own   the piece no other call has already
     * @param x     the tip of its arrow
     * @param way   1 when it points to the right, -1 to the left
     */
    record Wire(int call, Strand whole, Strand own, double x, double y, int way) {
    }

    /**
     * Where the calls of a line start.
     *
     * @param left true when they leave from its port, for one of the right column that calls the left one
     */
    record Ring(int spot, boolean left, double x, double y) {
    }

    /** From one lane to the next. */
    static final double LANE = 6;
    /** From the end of a name to the arrow that points at it. */
    static final double SHORT = 7;
    private static final double ROUND = 7;
    /** How far apart what comes to a line and what leaves it stand, when both are beside its name. */
    private static final double ASIDE = 5;

    /**
     * Calls that have an end in common.
     *
     * @param caller true when it is the one who calls, false when it is the one who answers
     */
    private record Star(boolean caller, List<Integer> calls, double top, double bottom) {
        double tall() {
            return bottom - top;
        }
    }

    private record End(int column, boolean caller, int middle, Object hue) {
    }

    private final List<Spot> spots;
    private final List<Call> calls;
    private final double[] outs;
    /** Where each call leaves and where it comes, from the top. */
    private final double[] leaves;
    private final double[] arrives;
    private final int[] lanes = new int[2];
    private final int[] laneOf;
    private final Star[] starOf;
    /** How many steps beside the middle the calls from one column to the other turn, where lines only do so at right angles. */
    private final int[] turns;

    /** @param outs the middle of each line that leaves the server */
    Wires(List<Spot> spots, List<Call> calls, double[] outs) {
        this.spots = List.copyOf(spots);
        this.calls = List.copyOf(calls);
        this.outs = outs.clone();
        this.leaves = new double[calls.size()];
        this.arrives = new double[calls.size()];
        this.laneOf = new int[calls.size()];
        this.starOf = new Star[calls.size()];
        for (int i = 0; i < leaves.length; i++) {
            leaves[i] = leaves(calls.get(i));
            arrives[i] = arrives(calls.get(i));
        }
        for (int column = 0; column < 2; column++) {
            arrange(column);
        }
        turns = turns();
    }

    private int[] turns() {
        List<Integer> across = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            if (crosses(calls.get(i))) {
                across.add(i);
            }
        }
        int[] steps = Turns.of(across.stream().mapToDouble(i -> leaves[i]).toArray(), across.stream().mapToDouble(i -> arrives[i]).toArray());
        int[] all = new int[calls.size()];
        for (int i = 0; i < steps.length; i++) {
            all[across.get(i)] = steps[i];
        }
        return all;
    }

    /** How many lanes there are beside a column. */
    int lanes(int column) {
        return lanes[column];
    }

    /** Whether some calls go from one column to the other. */
    boolean crossing() {
        return calls.stream().anyMatch(this::crosses);
    }

    private boolean crosses(Call call) {
        return !call.leaves() && spots.get(call.from()).column() != spots.get(call.to()).column();
    }

    /** What is joined together: the end most calls have in common first, until none is left. */
    private List<Star> stars(int column) {
        List<Integer> left = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            if (spots.get(calls.get(i).from()).column() == column && !crosses(calls.get(i))) {
                left.add(i);
            }
        }
        List<Star> stars = new ArrayList<>();
        while (!left.isEmpty()) {
            Map<End, List<Integer>> by = new LinkedHashMap<>();
            for (int i : left) {
                Call call = calls.get(i);
                by.computeIfAbsent(new End(column, true, call.from(), call.hue()), end -> new ArrayList<>()).add(i);
                by.computeIfAbsent(new End(column, false, call.leaves() ? -1 - call.out() : call.to(), call.hue()),
                        end -> new ArrayList<>()).add(i);
            }
            Map.Entry<End, List<Integer>> best = by.entrySet().stream().max(Comparator
                    .comparingInt((Map.Entry<End, List<Integer>> one) -> one.getValue().size())
                    .thenComparing(one -> one.getKey().caller())).orElseThrow();
            List<Double> ys = new ArrayList<>();
            for (int i : best.getValue()) {
                ys.add(leaves[i]);
                ys.add(arrives[i]);
            }
            stars.add(new Star(best.getKey().caller(), best.getValue(), Collections.min(ys), Collections.max(ys)));
            left.removeAll(best.getValue());
        }
        return stars;
    }

    /** The shortest are the nearest to the names, and one that is over another takes the next lane. */
    private void arrange(int column) {
        List<List<Star>> taken = new ArrayList<>();
        for (Star star : stars(column).stream().sorted(Comparator.comparingDouble(Star::tall)).toList()) {
            int lane = 0;
            while (lane < taken.size() && taken.get(lane).stream().anyMatch(other -> star.top() < other.bottom() + 4
                    && other.top() < star.bottom() + 4)) {
                lane++;
            }
            if (lane == taken.size()) {
                taken.add(new ArrayList<>());
            }
            taken.get(lane).add(star);
            for (int call : star.calls()) {
                laneOf[call] = lane;
                starOf[call] = star;
            }
        }
        lanes[column] = taken.size();
    }

    // Where a call leaves a line, and where it comes to one

    /** A line is reached on its left when the call comes from the column before it, on its right otherwise. */
    private boolean comesLeft(Call call) {
        return !call.leaves() && spots.get(call.from()).column() < spots.get(call.to()).column();
    }

    /** A line of the right column calls one of the left column from its port, not from its name. */
    private boolean goesLeft(Call call) {
        return !call.leaves() && spots.get(call.from()).column() > spots.get(call.to()).column();
    }

    private double leaves(Call call) {
        Spot spot = spots.get(call.from());
        if (goesLeft(call)) {
            boolean both = calls.stream().anyMatch(one -> one.to() == call.from() && comesLeft(one));
            return spot.port() + (both ? ASIDE : 0);
        }
        return spot.name() + (beside(call.from()) ? aside(call.from()) : 0);
    }

    private double arrives(Call call) {
        if (call.leaves()) {
            return outs[call.out()];
        }
        Spot spot = spots.get(call.to());
        if (comesLeft(call)) {
            boolean both = calls.stream().anyMatch(one -> one.from() == call.to() && goesLeft(one));
            return spot.port() - (both ? ASIDE : 0);
        }
        if (calls(call.to()) && spot.under() != spot.name()) {
            return spot.under();
        }
        return spot.name() - (beside(call.to()) ? aside(call.to()) : 0);
    }

    /** Whether this line calls from its name. */
    private boolean calls(int spot) {
        return calls.stream().anyMatch(one -> one.from() == spot && !goesLeft(one));
    }

    /** Whether what comes to a line and what leaves it are both beside its name, with one line of words for the two. */
    private boolean beside(int spot) {
        return spots.get(spot).under() == spots.get(spot).name() && calls(spot)
                && calls.stream().anyMatch(one -> one.to() == spot && !comesLeft(one));
    }

    /** Below its middle when those who call it are above, above it otherwise: the two do not cross. */
    private double aside(int spot) {
        double from = calls.stream().filter(one -> one.to() == spot && !comesLeft(one))
                .mapToDouble(one -> spots.get(one.from()).name()).average().orElse(0);
        return from <= spots.get(spot).name() ? ASIDE : -ASIDE;
    }

    // The lines themselves

    List<Wire> wires(Rails rails) {
        List<Wire> wires = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            wires.add(wire(i, rails));
        }
        return wires;
    }

    private Wire wire(int index, Rails rails) {
        Call call = calls.get(index);
        Spot from = spots.get(call.from());
        double y1 = leaves[index];
        double y2 = arrives[index];
        if (crosses(call)) {
            Spot to = spots.get(call.to());
            boolean right = comesLeft(call);
            double x1 = right ? rails.rings()[from.column()] : from.left() - SHORT;
            double tip = right ? to.left() : end(call.to(), y2) + SHORT;
            double x2 = tip + (right ? -ASIDE : ASIDE);
            double middle = (x1 + x2) / 2;
            double bend = Math.min(8, Math.abs(x2 - x1) * 0.12) * (right ? 1 : -1);
            double turn = Math.round(middle + Math.max(-1, Math.min(1, turns[index] / 4.0)) * Math.min(Math.abs(x2 - x1) / 2 - 8, 4 * LANE));
            Strand way = Worn.square() ? Strand.bent(0, x1, y1, turn, y1, turn, y2, x2, y2)
                    : Strand.cubic(x1, y1, middle + bend, y1, middle - bend, y2, x2, y2);
            return new Wire(index, way, way, tip, y2, right ? 1 : -1);
        }
        double ring = rails.rings()[from.column()];
        double lane = rails.lanes()[from.column()] + laneOf[index] * LANE;
        double tip = call.leaves() ? rails.door() : end(call.to(), y2) + SHORT;
        return new Wire(index, along(ring, lane, tip, y1, y2, false, false, false),
                along(ring, lane, tip, y1, y2, branches(index), joins(index), shares(index, rails)), tip, y2, -1);
    }

    /** Where the words beside which an arrow comes end. */
    private double end(int spot, double y) {
        Spot one = spots.get(spot);
        return one.under() != one.name() && Math.abs(y - one.under()) < 0.01 ? one.last() : one.end();
    }

    /** Whether another call of the same line goes further the same way: this one only has the end of its own. */
    private boolean branches(int index) {
        Star star = starOf[index];
        return star.caller() && star.calls().stream().anyMatch(other -> other != index && further(other, index,
                arrives[other] - leaves[other], arrives[index] - leaves[index]));
    }

    /** Whether another call to the same line comes from further on the same side: this one only has its beginning. */
    private boolean joins(int index) {
        Star star = starOf[index];
        return !star.caller() && star.calls().stream().anyMatch(other -> other != index && further(other, index,
                leaves[other] - arrives[other], leaves[index] - arrives[index]));
    }

    private static boolean further(int other, int index, double its, double own) {
        return its * own > 0 && (Math.abs(its) > Math.abs(own) || its == own && other < index);
    }

    /** Whether a call in a lane further out already draws the line to who answers, whose lane this one meets. */
    private boolean shares(int index, Rails rails) {
        Call call = calls.get(index);
        double own = lane(index, rails);
        for (int other = 0; other < calls.size(); other++) {
            Call one = calls.get(other);
            if (other != index && !crosses(one) && starOf[other] != starOf[index] && one.out() == call.out()
                    && one.to() == call.to() && lane(other, rails) > own) {
                return true;
            }
        }
        return false;
    }

    private double lane(int index, Rails rails) {
        return rails.lanes()[spots.get(calls.get(index).from()).column()] + laneOf[index] * LANE;
    }

    /**
     * Out of a name to the lane, along it, and back to the words of who answers.
     *
     * @param branch only from where it leaves the lane
     * @param join   only as far as the lane
     * @param share  only as far as the line to who answers
     */
    private static Strand along(double ring, double lane, double tip, double y1, double y2, boolean branch,
                                boolean join, boolean share) {
        double round = Math.min(ROUND, Math.abs(y2 - y1) / 2);
        double down = Math.signum(y2 - y1);
        List<Strand> parts = new ArrayList<>();
        if (!branch) {
            parts.add(Strand.line(ring, y1, lane - round, y1));
            parts.add(Strand.quad(lane - round, y1, lane, y1, lane, y1 + down * round));
        }
        if (!join) {
            if (!branch) {
                parts.add(Strand.line(lane, y1 + down * round, lane, y2 - down * round));
            }
            parts.add(Strand.quad(lane, y2 - down * round, lane, y2, lane - round, y2));
            if (!share) {
                parts.add(Strand.line(lane - round, y2, tip + 5, y2));
            }
        }
        return Strand.join(parts.toArray(Strand[]::new));
    }

    /** Where calls start, once for each line and side. */
    List<Ring> rings(Rails rails) {
        Map<String, Ring> rings = new LinkedHashMap<>();
        for (int i = 0; i < calls.size(); i++) {
            Call call = calls.get(i);
            Spot spot = spots.get(call.from());
            boolean left = goesLeft(call);
            rings.putIfAbsent(call.from() + (left ? "<" : ">"), new Ring(call.from(), left, left
                    ? spot.left() - SHORT : rails.rings()[spot.column()], leaves[i]));
        }
        return List.copyOf(rings.values());
    }

    List<Spot> spots() {
        return spots;
    }

    List<Call> calls() {
        return calls;
    }
}
