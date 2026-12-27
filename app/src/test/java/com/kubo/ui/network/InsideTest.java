package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.network.Across.Need;
import com.kubo.ui.network.Inside.Bracket;
import com.kubo.ui.network.Inside.Group;
import com.kubo.ui.network.Inside.Row;
import com.kubo.ui.network.Inside.Start;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Place;
import com.kubo.ui.network.Wires.Wire;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

class InsideTest {

    private static final double[] NONE = {};
    /** How tall a line is, and one with words under its own. */
    private static final double ROW = 26;
    private static final double TWO = 34;
    /** Two columns: names from 134 to 240, ports from 320, names after them from 372 to 520. */
    private static final Across AT = new Across(true, 100, 134, 240, 320, 44, 372, 520, 560, 256, 535);

    private static Row row(double name) {
        return new Row(ROW, name, 0, 0, 1);
    }

    private static Link link(int group, int line, int other, int its) {
        return new Link(new Place(group, line), new Place(other, its), -1, 1);
    }

    private static List<String> hues(int count) {
        return Collections.nCopies(count, "one colour");
    }

    private static Group wall(double... ys) {
        return new Group(false, 40, 100, ys, java.util.Arrays.stream(ys).mapToObj(y -> row(80)).toList());
    }

    private static Group inside(double... ys) {
        return new Group(true, 40, 100, ys, java.util.Arrays.stream(ys).mapToObj(y -> row(90)).toList());
    }

    @Test
    void aCallGoesFromLineToLine() {
        Inside inside = new Inside(AT, List.of(wall(60, 90), inside(60, 90)), List.of(link(0, 1, 1, 0)), hues(1), NONE,
                0);
        Wire wire = inside.lines().get(0);
        assertEquals(90, wire.whole().at(0)[1], 0.01);
        assertEquals(60, wire.y(), 0.01);
        assertEquals(AT.chips(), wire.x(), 0.01, "to the port of who answers");
        Start start = inside.starts().get(0);
        assertEquals(new Place(0, 1), new Place(start.group(), start.line()));
        assertTrue(start.from() > AT.names() + 80 && start.from() < start.x(), "a line from the name to the mark");
    }

    @Test
    void aFoldedGroupIsCalledByItsHeadingAndOnlyOnce() {
        Inside inside = new Inside(AT, List.of(wall(60, 90), new Group(true, 40, 100, NONE, List.of())),
                List.of(link(0, 1, 1, 0), link(0, 1, 1, 2), link(0, 0, 1, 1)), hues(3), NONE, 0);
        assertEquals(2, inside.lines().size(), "one from each that calls");
        assertEquals(40, inside.lines().get(0).y(), 0.01);
        assertEquals(List.of(0, 1), inside.links(inside.lines().get(0)));
        assertEquals(List.of(2), inside.links(inside.lines().get(1)));
    }

    @Test
    void whatCallsWithinAFoldedGroupIsNotDrawn() {
        assertEquals(List.of(), new Inside(AT, List.of(new Group(true, 40, 100, NONE, List.of())),
                List.of(link(0, 0, 0, 2)), hues(1), NONE, 0).lines());
    }

    @Test
    void thePortsOfOneProgramCallAsOne() {
        Group wall = new Group(false, 40, 100, new double[]{60, 90, 120}, List.of(new Row(ROW, 60, 0, 0, 2),
                row(100), row(40)));
        Inside inside = new Inside(AT, List.of(wall, inside(60)), List.of(link(0, 0, 1, 0), link(0, 2, 1, 0)), hues(2),
                NONE, 0);
        assertEquals(1, inside.brackets().size());
        Bracket held = inside.brackets().get(0);
        assertEquals(60, held.top(), 0.01);
        assertEquals(90, held.bottom(), 0.01);
        assertTrue(held.x() > AT.names() + 100, "after the longest of their names");
        assertEquals(75, inside.lines().get(0).whole().at(0)[1], 0.01, "from between them");
        assertEquals(120, inside.lines().get(1).whole().at(0)[1], 0.01);
    }

    /** Under a name there may be its other ports, which nobody calls: an arrow on them would say somebody does. */
    @Test
    void aCallComesToTheNameAndNotToTheOtherPortsUnderIt() {
        Row ports = new Row(TWO, 90, 0, 1, 1);
        Row words = new Row(TWO, 90, 120, 1, 1);
        for (Row own : List.of(ports, words)) {
            Group right = new Group(true, 40, 100, new double[]{60, 100, 140}, List.of(row(90), own, row(90)));
            // The one in the middle is called by the first, and calls the last.
            Inside inside = new Inside(AT, List.of(right), List.of(link(0, 0, 0, 1), link(0, 1, 0, 2)), hues(2), NONE, 0);
            Wire wire = inside.lines().get(0);
            double name = own.name(100);
            assertTrue(own == ports ? Math.abs(wire.y() - name) < 8 : wire.y() == name + Inside.STEP,
                    "on the line of its name, or on the words said of it");
            assertEquals(AT.inner() + (own == ports ? 90 : 120) + Wires.SHORT, wire.x(), 0.01);
        }
    }

    @Test
    void aNameTooLongForItsColumnEndsWhereTheColumnDoes() {
        Group wall = new Group(false, 40, 100, new double[]{60, 90}, List.of(row(900), row(80)));
        Inside inside = new Inside(AT, List.of(wall), List.of(link(0, 1, 0, 0)), hues(1), NONE, 0);
        assertEquals(AT.ends() + Wires.SHORT, inside.lines().get(0).x(), 0.01);
    }

    @Test
    void whatLeavesEndsAtTheDoorLevelWithWhatItCalls() {
        Inside inside = new Inside(AT, List.of(wall(60)), List.of(new Link(new Place(0, 0), null, 1, 1)), hues(1),
                new double[]{200, 230}, 70);
        assertEquals(70, inside.lines().get(0).x(), 0.01);
        assertEquals(230, inside.lines().get(0).y(), 0.01);
    }

    @Test
    void theLanesAreCountedBeforeAnythingHasItsPlace() {
        List<Group> groups = List.of(wall(60, 90, 120, 150), inside(60, 90));
        List<Link> calls = List.of(link(0, 0, 0, 2), link(0, 1, 0, 3), link(0, 0, 1, 0), link(1, 0, 1, 1));
        Need two = Inside.need(groups, calls, List.of("a", "b", "c", "d"), 0, true, 80, 90, 90, 44);
        assertEquals(2, two.lanes()[0]);
        assertEquals(1, two.lanes()[1]);
        assertTrue(two.crossing());
        Need one = Inside.need(groups, calls, List.of("a", "b", "c", "d"), 0, false, 80, 90, 90, 44);
        assertEquals(0, one.lanes()[1], "there is one column");
        assertTrue(one.lanes()[0] >= 3);
    }

    // Where the columns stand

    private static Need need(double left, double inner, int first, int second, boolean crossing) {
        return new Need(left, inner, inner * 0.6, 44, new int[]{first, second}, crossing);
    }

    private static void ordered(Across at, Need need, double least, double right, String where) {
        assertTrue(at.side() >= least - 0.01, "the wall is too near, " + where);
        assertEquals(right, at.right(), 0.01, where);
        assertEquals(at.side() + Across.INSET, at.names(), 0.01, where);
        assertTrue(at.ends() > at.names(), "no room for a name, " + where);
        assertEquals(at.chip() + 8, at.inner() - at.chips(), 0.01, where);
        assertTrue(at.innerEnds() > at.inner() && at.innerEnds() <= right, where);
        double last = need.lanes()[0] == 0 ? at.ends() : at.firstLane() + (need.lanes()[0] - 1) * Wires.LANE;
        assertTrue(at.firstLane() > at.ends() && last <= right - 2, "the lanes are out of the server, " + where);
        if (at.two()) {
            assertTrue(at.chips() - last >= (need.lanes()[0] > 0 && need.crossing() ? 25 : 0),
                    "the lanes touch the ports, " + where);
            assertTrue(need.lanes()[1] == 0 || at.secondLane() > at.innerEnds()
                    && at.secondLane() + (need.lanes()[1] - 1) * Wires.LANE < right - 1, where);
        }
    }

    @Test
    void theColumnsAreSideBySideWhenTheWordsFitAndOneOverTheOtherWhenTheyDoNot() {
        boolean[] seen = new boolean[2];
        for (double w = 400; w <= 1300; w += 10) {
            for (double left : new double[]{60, 130, 240}) {
                for (double inner : new double[]{80, 200, 340}) {
                    for (int lanes = 0; lanes < 5; lanes++) {
                        Need need = need(left, inner, lanes, 4 - lanes, lanes % 2 == 0);
                        double least = w * 0.36;
                        String where = need + " in " + w;
                        Across two = Across.two(need, least, w - 10, w);
                        Across at = two == null ? Across.one(need, least, w - 10, w) : two;
                        ordered(at, need, least, w - 10, where);
                        seen[two == null ? 0 : 1] = true;
                    }
                }
            }
        }
        assertTrue(seen[0] && seen[1], "both happen");
    }

    @Test
    void withNothingInOneOfThemThereIsOneColumn() {
        assertNull(Across.two(need(0, 120, 0, 1, false), 200, 900, 920));
        assertNull(Across.two(need(120, 0, 1, 0, false), 200, 900, 920));
    }

    @Test
    void allOfItMovesTogether() {
        Across moved = AT.moved(12);
        assertEquals(new Across(true, 112, 146, 252, 332, 44, 384, 532, 572, 268, 547), moved);
    }
}
