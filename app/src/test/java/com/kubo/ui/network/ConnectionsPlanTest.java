package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.Crossings;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.ConnectionsPlan.Abroad;
import com.kubo.ui.network.ConnectionsPlan.Comer;
import com.kubo.ui.network.ConnectionsPlan.Group;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Place;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class ConnectionsPlanTest {

    /** The card on a laptop, narrower, and wider. */
    private static final double[] WIDTHS = {700, 740, 790, 900};
    /** How long the words are: of who comes, of what is outside, of the names on the left, of those on the right. */
    private static final double[][] WORDS = {{90, 100, 60, 80}, {150, 170, 150, 190}};
    private static final double ROW = 24;

    /** A server with people on it. */
    private record Server(String name, List<Group> groups, ConnectionsPlan.Calls calls, List<Comer> who) {
    }

    /**
     * @param wall   the lines of the ports in its wall, each with how many of one program follow each other from there
     * @param only   how many programs only call
     * @param inside how many ports nobody comes to
     * @param links  who calls whom: 0 the wall, 1 those who only call, 2 inside, each followed by which of its lines;
     *               a lone last number is which of what is outside
     * @param far    how many come to each line of the wall from the internet
     * @param near   how many from nearer
     */
    private static Server server(String name, int[] wall, int only, int inside, int[][] links, List<Integer> outs,
                                 int[] far, int[] near) {
        List<Group> groups = new ArrayList<>();
        int[] at = {-1, -1, -1};
        if (wall.length > 0) {
            at[0] = groups.size();
            List<Inside.Row> rows = new ArrayList<>();
            for (int joined : wall) {
                rows.add(new Inside.Row(ROW, 60, 0, 0, joined));
            }
            groups.add(new Group(false, rows));
        }
        if (only > 0) {
            at[1] = groups.size();
            groups.add(new Group(false, java.util.Collections.nCopies(only, new Inside.Row(ROW, 60, 0, 0, 1))));
        }
        if (inside > 0) {
            at[2] = groups.size();
            groups.add(new Group(true, java.util.Collections.nCopies(inside, new Inside.Row(ROW, 80, 0, 0, 1))));
        }
        List<Link> calls = new ArrayList<>();
        List<Object> hues = new ArrayList<>();
        for (int[] link : links) {
            Place from = new Place(at[link[0]], link[1]);
            boolean leaves = link.length == 3;
            calls.add(leaves ? new Link(from, null, link[2], 1) : new Link(from, new Place(at[link[2]], link[3]), -1, 1));
            hues.add(leaves ? "outside" : "to " + link[2]);
        }
        List<Comer> who = new ArrayList<>();
        for (int[] some : List.of(far, near)) {
            for (int line = 0; line < some.length; line++) {
                for (int i = 0; i < some[line]; i++) {
                    who.add(new Comer(some == far, at[0], line));
                }
            }
        }
        return new Server(name, groups, new ConnectionsPlan.Calls(calls, hues, outs), who);
    }

    private static final int[] NOBODY = {};

    /** Somebody alone, a whole site, a house, only calls inside, only calls outside, as many as there can be. */
    private static final List<Server> SERVERS = List.of(
            server("a session", new int[]{1}, 0, 0, new int[][]{}, List.of(), new int[]{1}, NOBODY),
            server("a site", new int[]{1, 1, 1}, 1, 3, new int[][]{{0, 1, 0, 2}, {0, 2, 2, 0}, {0, 2, 2, 1},
                    {1, 0, 2, 1}, {0, 2, 0}}, List.of(1), new int[]{1, 4, 1}, new int[]{1}),
            server("one program on two ports", new int[]{1, 2, 1, 1}, 0, 2, new int[][]{{0, 1, 2, 0}, {0, 1, 2, 1},
                    {0, 3, 0, 1}}, List.of(), new int[]{0, 2, 3, 0}, NOBODY),
            server("a house", new int[]{1, 1, 1, 1}, 0, 2, new int[][]{{0, 1, 2, 0}, {0, 3, 2, 1}}, List.of(),
                    NOBODY, new int[]{3, 2, 0, 4}),
            server("a house somebody comes to from outside", new int[]{1, 1}, 0, 0, new int[][]{}, List.of(),
                    new int[]{0, 2}, new int[]{3, 1}),
            server("only inside", new int[]{}, 2, 3, new int[][]{{1, 0, 2, 0}, {1, 1, 2, 1}, {1, 1, 2, 2},
                    {2, 1, 2, 2}}, List.of(), NOBODY, NOBODY),
            server("only outside", new int[]{}, 3, 0, new int[][]{{1, 0, 0}, {1, 1, 1}, {1, 1, 0}, {1, 2, 3}},
                    List.of(2, 2), NOBODY, NOBODY),
            server("what is inside calls outside", new int[]{1}, 0, 4, new int[][]{{0, 0, 2, 3}, {2, 3, 0},
                    {2, 1, 1}}, List.of(2), new int[]{2}, NOBODY),
            server("as many as there can be", new int[]{1, 1, 1, 1, 1, 1}, 8, 10, new int[][]{{0, 1, 2, 0},
                    {0, 1, 2, 4}, {0, 5, 2, 9}, {1, 0, 2, 0}, {1, 3, 2, 2}, {1, 7, 2, 2}, {2, 3, 2, 8}, {2, 9, 0, 3},
                    {0, 0, 0}, {1, 6, 1}, {1, 7, 5}, {2, 2, 6}}, List.of(5, 2), new int[]{3, 2, 0, 1, 2, 1},
                    new int[]{0, 1, 1, 0, 0, 2}));

    private interface Check {
        /** @param room how tall the picture is */
        void on(ConnectionsPlan plan, Server server, double[] words, double w, double room, String where);
    }

    private static ConnectionsPlan plan(Server server, double w, double[] words, double h) {
        boolean near = server.who().stream().anyMatch(one -> !one.far());
        return new ConnectionsPlan(ConnectionsPlan.columns(w, server.groups(), server.calls(), near ? 86 : 0,
                server.who().isEmpty() ? 0 : words[0], server.calls().outs().isEmpty() ? 0 : words[1], words[2],
                words[3], 44), server.groups(), server.calls(), server.who(), 2, h);
    }

    private static void everywhere(Check check) {
        for (Server server : SERVERS) {
            for (double w : WIDTHS) {
                for (double[] words : WORDS) {
                    double least = plan(server, w, words, 1).tall();
                    for (double h : new double[]{0, least, least + 60}) {
                        ConnectionsPlan plan = plan(server, w, words, h);
                        check.on(plan, server, words, w, Math.max(h, plan.tall()), server.name() + " in " + w + "x"
                                + h);
                    }
                }
            }
        }
    }

    /** From the words of one who comes to the port it is on. */
    private static Strand in(ConnectionsPlan plan, Server server, double[] words, int comer) {
        Comer one = server.who().get(comer);
        return plan.in(comer, plan.at().list() + words[0] + ConnectionsPlan.AFTER, plan.line(one.group(), one.line()));
    }

    @Test
    void everyAddressIsPluggedInThePortItIsOn() {
        everywhere((plan, server, words, w, room, where) -> {
            for (int i = 0; i < server.who().size(); i++) {
                Comer one = server.who().get(i);
                Strand in = in(plan, server, words, i);
                double[] end = in.at(in.length());
                assertEquals(plan.at().plug(), end[0], 0.01, where);
                assertEquals(plan.line(one.group(), one.line()), end[1], 0.01, where);
                assertEquals(plan.comer(i), in.at(0)[1], 0.01, where);
                Strand from = plan.from(i, one.far());
                assertEquals(one.far() ? plan.globeY() : plan.nearY(), from.at(0)[1], 0.01, where);
                assertEquals(plan.at().from() + (one.far() ? plan.globe() : MapSigns.ROUTER_WIDE / 2), from.at(0)[0],
                        0.01, where);
                assertEquals(plan.comer(i), from.at(from.length())[1], 0.01, where);
                assertTrue(plan.at().plug() - in.at(0)[0] >= 39.9, "no line to be seen, " + where);
            }
        });
    }

    @Test
    void whoComesFromOnePlaceDoesNotCrossAnotherFromThere() {
        everywhere((plan, server, words, w, room, where) -> {
            for (boolean far : new boolean[]{true, false}) {
                List<Strand> from = new ArrayList<>();
                List<Strand> in = new ArrayList<>();
                for (int i = 0; i < server.who().size(); i++) {
                    if (server.who().get(i).far() == far) {
                        from.add(plan.from(i, far));
                        in.add(in(plan, server, words, i));
                    }
                }
                assertEquals("", Crossings.of(from), "to the words, " + where);
                assertEquals("", Crossings.of(in), "into the server, " + where);
            }
        });
    }

    @Test
    void noLineOfTheServerStandsOnAnother() {
        everywhere((plan, server, words, w, room, where) -> {
            double[] end = {plan.top(), plan.top()};
            for (int i = 0; i < server.groups().size(); i++) {
                Group group = server.groups().get(i);
                int column = plan.at().inside().two() && group.right() ? 1 : 0;
                for (int j = 0; j < group.rows().size(); j++) {
                    assertTrue(plan.line(i, j) - end[column] >= 10, "a line on what is above it, " + where);
                    end[column] = plan.line(i, j) + 10;
                }
                assertTrue(end[column] <= plan.bottom(), where);
            }
            assertTrue(plan.top() - 8 >= 0 && plan.bottom() + 5 <= room, "the server is cut, " + where);
        });
    }

    @Test
    void nobodyStandsOnAnotherNorOnWhatTheyComeFrom() {
        everywhere((plan, server, words, w, room, where) -> {
            int far = (int) server.who().stream().filter(Comer::far).count();
            for (int i = 0; i < server.who().size(); i++) {
                assertTrue(plan.comer(i) - 8 >= 0 && plan.comer(i) + 8 <= room, "an address is cut, " + where);
                assertTrue(i == 0 || plan.comer(i) - plan.comer(i - 1) >= ConnectionsPlan.STEP - 0.01,
                        "two on each other, " + where);
            }
            assertEquals(far == 0, Double.isNaN(plan.globeY()), where);
            assertEquals(far == server.who().size(), Double.isNaN(plan.nearY()), where);
            double under = 0;
            if (far > 0) {
                assertTrue(plan.globeY() - plan.globe() >= 4, "the Earth is cut, " + where);
                under = plan.globeY() + plan.globe() + 10 + 2 * MapSigns.WORDS;
                assertTrue(under <= room, "its words are cut, " + where);
            }
            if (far < server.who().size()) {
                assertTrue(plan.nearY() - MapSigns.ROUTER_TALL / 2 >= under, "the router on what is above it, " + where);
                assertTrue(plan.nearY() + MapSigns.ROUTER_TALL / 2 + 10 + MapSigns.WORDS <= room, where);
            }
        });
    }

    @Test
    void whatIsCalledOutsideStandsUnderWhoComesAndUnderTheLinesThatCallIt() {
        everywhere((plan, server, words, w, room, where) -> {
            assertEquals(server.calls().outs(), plan.abroad().stream().map(one -> one.rows().length).toList(), where);
            double above = server.who().isEmpty() ? 0 : plan.comer(server.who().size() - 1) + ConnectionsPlan.STEP / 2;
            above = Double.isNaN(plan.globeY()) ? above
                    : Math.max(above, plan.globeY() + plan.globe() + 10 + 2 * MapSigns.WORDS);
            for (Abroad one : plan.abroad()) {
                assertTrue(one.top() >= above, "a cabinet on what is above it, " + where);
                assertTrue(one.bottom() <= plan.bottom() + 0.01, "calls leave under the server, " + where);
                above = one.bottom();
                for (double row : one.rows()) {
                    assertTrue(row > one.top() && row < one.bottom(), where);
                    for (Link link : server.calls().links()) {
                        if (link.out() >= 0) {
                            for (int j = 0; j < server.groups().get(link.from().group()).rows().size(); j++) {
                                assertTrue(row >= plan.line(link.from().group(), j) + 8, "over a name, " + where);
                            }
                        }
                    }
                }
            }
        });
    }

    @Test
    void theColumnsKeepTheirOrder() {
        everywhere((plan, server, words, w, room, where) -> {
            ConnectionsPlan.Columns at = plan.at();
            assertTrue(at.inside().right() <= w - at.left() + 0.01, "the server is cut, " + where);
            if (!server.who().isEmpty()) {
                assertTrue(at.from() - plan.globe() >= at.left(), "the Earth is cut, " + where);
                assertTrue(at.list() - 7 - at.from() - plan.globe() >= 15, "no line from the Earth, " + where);
            }
            if (!server.calls().outs().isEmpty()) {
                assertTrue(at.abroad() - MapSigns.SOCKET / 2 - at.left() >= words[1], "words outside are cut, " + where);
                assertTrue(at.plug() - at.abroad() - MapSigns.SOCKET / 2 >= 20, "no line to be seen, " + where);
            }
        });
    }

    @Test
    void withNothingOutsideTheServerIsInTheMiddle() {
        for (Server server : SERVERS) {
            if (server.who().isEmpty() && server.calls().outs().isEmpty()) {
                for (double w : WIDTHS) {
                    ConnectionsPlan plan = plan(server, w, WORDS[0], 0);
                    assertEquals(plan.at().plug(), w - plan.at().inside().right(), 0.5, server.name() + " in " + w);
                }
            }
        }
    }

    @Test
    void itTakesTheRoomItIsGivenWheneverItCan() {
        for (Server server : SERVERS) {
            double least = plan(server, 740, WORDS[0], 1).tall();
            double tall = plan(server, 740, WORDS[0], 0).tall();
            assertTrue(least <= tall, server.name());
            for (double h = least; h <= tall + 30; h += 4) {
                assertTrue(plan(server, 740, WORDS[0], h).tall() <= h + 0.01, server.name() + " in " + h);
            }
        }
    }
}
