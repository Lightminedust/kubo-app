package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.network.Wires.Call;
import com.kubo.ui.network.Wires.Rails;
import com.kubo.ui.network.Wires.Ring;
import com.kubo.ui.network.Wires.Spot;
import com.kubo.ui.network.Wires.Wire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

class WiresTest {

    private static final Rails RAILS = new Rails(new double[]{200, 600}, new double[]{209, 609}, 40);
    private static final double[] NONE = {};

    private static Spot left(double y) {
        return new Spot(0, 20, y, y, 150, y, 150);
    }

    private static Spot right(double y) {
        return new Spot(1, 400, y, y, 560, y, 560);
    }

    private static Call call(int from, int to) {
        return new Call(from, to, -1, "one colour");
    }

    private static Call away(int from, int out) {
        return new Call(from, -1, out, "outside");
    }

    private static double[] start(Strand strand) {
        return strand.at(0);
    }

    private static double[] end(Strand strand) {
        return strand.at(strand.length());
    }

    private static double furthest(Strand strand) {
        double most = 0;
        for (double d = 0; d <= strand.length(); d += 0.5) {
            most = Math.max(most, strand.at(d)[0]);
        }
        return most;
    }

    @Test
    void aCallToTheOtherColumnGoesFromTheNameToThePortThatAnswers() {
        Wires wires = new Wires(List.of(left(50), right(90)), List.of(call(0, 1)), NONE);
        Wire wire = wires.wires(RAILS).get(0);
        assertEquals(200, start(wire.whole())[0], 0.01);
        assertEquals(50, start(wire.whole())[1], 0.01);
        assertEquals(90, end(wire.whole())[1], 0.01);
        assertEquals(400, wire.x(), 0.01, "its arrow touches the port");
        assertEquals(1, wire.way());
        assertTrue(wires.crossing());
        assertEquals(0, wires.lanes(0) + wires.lanes(1), "it needs no lane");
    }

    @Test
    void aCallBackToTheFirstColumnLeavesFromThePortAndPointsAtTheName() {
        Wires wires = new Wires(List.of(left(50), right(90)), List.of(call(1, 0)), NONE);
        Wire wire = wires.wires(RAILS).get(0);
        assertEquals(400 - Wires.SHORT, start(wire.whole())[0], 0.01);
        assertEquals(150 + Wires.SHORT, wire.x(), 0.01);
        assertEquals(-1, wire.way());
        assertEquals(new Ring(1, true, 400 - Wires.SHORT, 90), wires.rings(RAILS).get(0));
    }

    @Test
    void aCallInsideAColumnGoesAroundItsNames() {
        Wires wires = new Wires(List.of(left(50), left(80), left(110)), List.of(call(0, 2)), NONE);
        Wire wire = wires.wires(RAILS).get(0);
        assertEquals(1, wires.lanes(0));
        assertFalse(wires.crossing());
        assertEquals(209, furthest(wire.whole()), 0.1, "along the first lane");
        assertEquals(110, end(wire.whole())[1], 0.01);
        assertEquals(150 + Wires.SHORT, wire.x(), 0.01, "it points at the end of the name");
        assertEquals(-1, wire.way());
    }

    @Test
    void whoCallsSeveralHasOneLineThatParts() {
        Wires wires = new Wires(List.of(left(50), left(80), left(110)), List.of(call(0, 1), call(0, 2)), NONE);
        assertEquals(1, wires.lanes(0));
        List<Wire> all = wires.wires(RAILS);
        assertEquals(50, start(all.get(1).own())[1], 0.01, "the longest has the whole of it");
        assertTrue(start(all.get(0).own())[0] >= 208, "the other starts where it leaves the lane");
        assertEquals(1, wires.rings(RAILS).size(), "both start at one mark");
    }

    @Test
    void whoIsCalledBySeveralIsReachedByOneLine() {
        Wires wires = new Wires(List.of(left(50), left(80), left(110)), List.of(call(0, 2), call(1, 2)), NONE);
        assertEquals(1, wires.lanes(0));
        List<Wire> all = wires.wires(RAILS);
        assertEquals(110, end(all.get(0).own())[1], 0.01);
        assertTrue(end(all.get(1).own())[0] >= 208, "the nearest joins the other on the lane");
        assertEquals(2, wires.rings(RAILS).size());
    }

    @Test
    void callsWithNothingInCommonStandSideBySideWhereTheyWouldMeet() {
        List<Spot> spots = List.of(left(50), left(80), left(110), left(140));
        assertEquals(2, new Wires(spots, List.of(call(0, 2), call(1, 3)), NONE).lanes(0));
        assertEquals(1, new Wires(spots, List.of(call(0, 1), call(2, 3)), NONE).lanes(0), "one under the other");
        Wires two = new Wires(spots, List.of(call(0, 3), call(1, 2)), NONE);
        List<Wire> all = two.wires(RAILS);
        assertEquals(209, furthest(all.get(1).whole()), 0.1, "the shortest is the nearest to the names");
        assertEquals(209 + Wires.LANE, furthest(all.get(0).whole()), 0.1);
    }

    @Test
    void twoColoursAreNeverOneLine() {
        assertEquals(2, new Wires(List.of(left(50), left(80), left(110)), List.of(new Call(0, 1, -1, "amber"),
                new Call(0, 2, -1, "cyan")), NONE).lanes(0));
    }

    @Test
    void whatLeavesTheServerGoesOutByItsWall() {
        Wires wires = new Wires(List.of(left(50), left(80)), List.of(away(0, 0), away(1, 0), away(1, 1)),
                new double[]{200, 225});
        List<Wire> all = wires.wires(RAILS);
        for (Wire wire : all) {
            assertEquals(40, wire.x(), 0.01);
            assertEquals(-1, wire.way());
        }
        assertEquals(200, all.get(0).y(), 0.01);
        assertEquals(225, all.get(2).y(), 0.01);
    }

    @Test
    void whoIsCalledAndCallsHasTheTwoApart() {
        Wires wires = new Wires(List.of(left(50), left(80), left(110)), List.of(call(0, 1), call(1, 2)), NONE);
        List<Wire> all = wires.wires(RAILS);
        double comes = all.get(0).y();
        double leaves = start(all.get(1).whole())[1];
        assertTrue(comes < 80 && leaves > 80, comes + " then " + leaves);
        Wires back = new Wires(List.of(left(50), left(80), left(110)), List.of(call(2, 1), call(1, 0)), NONE);
        assertTrue(back.wires(RAILS).get(0).y() > start(back.wires(RAILS).get(1).whole())[1],
                "from under it, the other way round: the two do not cross");
    }

    @Test
    void anArrowComesBesideTheSecondLineOfWordsWhenTheFirstOneCalls() {
        Spot both = new Spot(0, 20, 88, 80, 150, 96, 90);
        Wires wires = new Wires(List.of(left(40), both, left(140)), List.of(call(0, 1), call(1, 2)), NONE);
        Wire comes = wires.wires(RAILS).get(0);
        assertEquals(96, comes.y(), 0.01);
        assertEquals(90 + Wires.SHORT, comes.x(), 0.01, "where those words end");
        assertEquals(80, start(wires.wires(RAILS).get(1).whole())[1], 0.01);
    }

    /** Any server: each call is drawn from who calls to who answers, no piece is missing, and no lane is over a name. */
    @Test
    void whateverTheCallsNothingIsMissingAndNothingIsOverAName() {
        Random random = new Random(7);
        for (int round = 0; round < 400; round++) {
            List<Spot> spots = new ArrayList<>();
            int first = 1 + random.nextInt(8);
            int second = random.nextInt(8);
            for (int i = 0; i < first; i++) {
                spots.add(left(40 + i * 26));
            }
            for (int i = 0; i < second; i++) {
                spots.add(right(40 + i * 26));
            }
            double[] outs = new double[random.nextInt(4)];
            for (int i = 0; i < outs.length; i++) {
                outs[i] = 300 + i * 25;
            }
            List<Call> calls = new ArrayList<>();
            for (int i = random.nextInt(14); i > 0; i--) {
                int from = random.nextInt(spots.size());
                int to = random.nextInt(spots.size());
                Call call = outs.length > 0 && random.nextInt(4) == 0 ? away(from, random.nextInt(outs.length))
                        : new Call(from, to, -1, "to " + spots.get(to).column());
                if (from != to && calls.stream().noneMatch(call::equals)) {
                    calls.add(call);
                }
            }
            Wires wires = new Wires(spots, calls, outs);
            List<Wire> all = wires.wires(RAILS);
            String where = "round " + round + " " + calls;
            assertEquals(calls.size(), all.size(), where);
            for (int i = 0; i < calls.size(); i++) {
                ends(wires, all.get(i), spots, calls.get(i), outs, where);
                covered(all, calls, i, where);
            }
        }
    }

    private static void ends(Wires wires, Wire wire, List<Spot> spots, Call call, double[] outs, String where) {
        Spot from = spots.get(call.from());
        double to = call.leaves() ? outs[call.out()] : spots.get(call.to()).port();
        assertTrue(Math.abs(start(wire.whole())[1] - from.name()) <= 5.01, "it leaves another line, " + where);
        assertTrue(Math.abs(wire.y() - to) <= 5.01, "it comes to another line, " + where);
        assertTrue(Math.abs(end(wire.whole())[0] - wire.x()) <= 5.01, "its arrow is not at its end, " + where);
        boolean across = !call.leaves() && from.column() != spots.get(call.to()).column();
        if (!across) {
            double lanes = RAILS.lanes()[from.column()] + (wires.lanes(from.column()) - 1) * Wires.LANE;
            assertTrue(furthest(wire.whole()) <= lanes + 0.1, "past the lanes that were kept for it, " + where);
            for (double d = 0; d <= wire.whole().length(); d += 1) {
                double[] at = wire.whole().at(d);
                boolean level = Math.abs(at[1] - wire.y()) < 0.6 || Math.abs(at[1] - start(wire.whole())[1]) < 0.6;
                assertTrue(level || at[0] > from.end(), "over a name at " + at[0] + "," + at[1] + " " + where);
            }
        }
    }

    /** Every point of a call is on a piece somebody draws, in its own colour. */
    private static void covered(List<Wire> all, List<Call> calls, int index, String where) {
        Strand whole = all.get(index).whole();
        for (double d = 0; d <= whole.length(); d += 4) {
            double[] at = whole.at(d);
            double nearest = Double.MAX_VALUE;
            for (int i = 0; i < all.size(); i++) {
                if (calls.get(i).hue().equals(calls.get(index).hue())) {
                    nearest = Math.min(nearest, all.get(i).own().distanceTo(at[0], at[1]));
                }
            }
            assertTrue(nearest < 1.2, "a piece of " + calls.get(index) + " is missing at " + at[0] + "," + at[1] + " "
                    + where);
        }
        assertNotEquals(0, all.get(index).own().length(), where);
    }
}
