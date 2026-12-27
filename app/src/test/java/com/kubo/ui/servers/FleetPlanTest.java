package com.kubo.ui.servers;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FleetPlanTest {

    private static final double WIDE = 889;
    private static final double HIGH = 500;
    private static final double SMALL = 598;
    private static final double PC_ABOVE = 26;
    private static final double PC_BELOW = 60;
    private static final FleetPlan.Words WORDS = new FleetPlan.Words(41, 50);
    private static final FleetPlan.Net GLOBE = new FleetPlan.Net(38, 38, 80);
    private static final FleetPlan.Net ROUTER = new FleetPlan.Net(31, 27, 50);
    private static final FleetPlan.Net SIGN = new FleetPlan.Net(29, 13, 49);
    /** How far under its top the socket of a server is. */
    private static final double SOCKET = 23;

    private static FleetPlan.Item server(String id, int net) {
        return server(id, net, 90);
    }

    private static FleetPlan.Item server(String id, int net, double tall) {
        return new FleetPlan.Item(id, net, tall, Map.of(FleetPlan.SSH, SOCKET, "tcp:5432", 53.0, "if:wg0", 77.0));
    }

    private static FleetPlan.Tie link(String from, String to) {
        return new FleetPlan.Tie("link", from, null, to, FleetPlan.SSH);
    }

    private static FleetPlan.Tie flow(String from, String to) {
        return new FleetPlan.Tie("flow", from, null, to, "tcp:5432");
    }

    private static FleetPlan.Tie bridge(String from, String to) {
        return new FleetPlan.Tie("bridge", from, "if:wg0", to, "if:wg0");
    }

    /** Drawn only when somebody asks who calls whom. */
    private static FleetPlan.Tie quiet(String from, String to) {
        return new FleetPlan.Tie("calls", from, null, to, "tcp:9100", true);
    }

    /** Every way the servers can be set out, from the fewest columns to the most. */
    private static List<FleetPlan> plans(List<FleetPlan.Net> nets, boolean chained, List<FleetPlan.Item> items,
                                         List<FleetPlan.Tie> ties, double w, double h) {
        List<FleetPlan> all = new ArrayList<>();
        for (FleetPlan.Across at : FleetPlan.Across.all(items.stream().map(FleetPlan.Item::id).toList(), Set.of(), ties,
                w, WORDS, FleetPlan.fitsUnder(nets.size(), chained))) {
            for (boolean tight : new boolean[]{false, true}) {
                for (FleetPlan.Stack stack : FleetPlan.Stack.values()) {
                    all.add(new FleetPlan(at, nets, chained, PC_ABOVE, PC_BELOW, items, ties, tight, stack, h));
                }
            }
        }
        return all;
    }

    private static FleetPlan plan(List<FleetPlan.Net> nets, boolean chained, List<FleetPlan.Item> items,
                                  List<FleetPlan.Tie> ties) {
        return plans(nets, chained, items, ties, WIDE, HIGH).get(0);
    }

    // What holds whatever there is to draw

    /** A line, points along it near enough to one another to miss nothing, and the room it takes. */
    private record Drawn(Strand strand, List<double[]> points, double left, double right, double top,
                         double bottom) {
        static Drawn of(Strand strand) {
            List<double[]> all = new ArrayList<>();
            for (double at = 0; at < strand.length(); at += 2) {
                all.add(strand.at(at));
            }
            all.add(strand.at(strand.length()));
            return new Drawn(strand, all, all.stream().mapToDouble(point -> point[0]).min().orElseThrow() - 2,
                    all.stream().mapToDouble(point -> point[0]).max().orElseThrow() + 2,
                    all.stream().mapToDouble(point -> point[1]).min().orElseThrow() - 2,
                    all.stream().mapToDouble(point -> point[1]).max().orElseThrow() + 2);
        }

        /** Whether it passes this near a point. What is out of its room is far from it, without measuring. */
        boolean passes(double[] point, double near) {
            return point[0] > left - near && point[0] < right + near && point[1] > top - near
                    && point[1] < bottom + near && strand.distanceTo(point[0], point[1]) < near;
        }
    }

    private static boolean inside(FleetPlan.Box box, double[] point) {
        return point[0] > box.x + 1 && point[0] < box.right() - 1 && point[1] > box.y + 1 && point[1] < box.bottom() - 1;
    }

    private static void holds(FleetPlan plan, List<FleetPlan.Net> nets, double w, double h, String which) {
        List<FleetPlan.Box> boxes = plan.boxes();
        for (int i = 0; i < boxes.size(); i++) {
            FleetPlan.Box one = boxes.get(i);
            assertTrue(one.x >= 0 && one.right() <= plan.at().total + 0.5 + Math.max(0, w - plan.at().total),
                    which + one.item.id() + " is beside the picture");
            assertTrue(one.y >= 0 && one.bottom() <= Math.max(h, plan.tall()), which + one.item.id() + " is out of it");
            for (int j = i + 1; j < boxes.size(); j++) {
                FleetPlan.Box other = boxes.get(j);
                boolean beside = one.right() + 40 <= other.x || other.right() + 40 <= one.x;
                boolean apart = one.bottom() + 26 <= other.y + 0.01 || other.bottom() + 26 <= one.y + 0.01;
                assertTrue(beside || apart, () -> which + one.item.id() + " and " + other.item.id() + " touch");
            }
        }
        signsStandApart(plan, nets, h, which);
        Map<Strand, Drawn> drawn = new IdentityHashMap<>();
        plan.pieces().forEach(piece -> drawn.put(piece.strand(), Drawn.of(piece.strand())));
        plan.wires().forEach(wire -> drawn.put(wire.strand, Drawn.of(wire.strand)));
        for (FleetPlan.Piece piece : plan.pieces()) {
            for (double[] point : drawn.get(piece.strand()).points()) {
                boxes.forEach(box -> assertFalse(inside(box, point), () -> which + "the line to " + piece.to()
                        + " goes through " + box.item.id()));
            }
        }
        for (FleetPlan.Wire wire : plan.wires()) {
            for (double[] point : drawn.get(wire.strand).points()) {
                boxes.forEach(box -> assertFalse(inside(box, point), () -> which + "the line from "
                        + wire.from.item.id() + " to " + wire.to.item.id() + " goes through " + box.item.id()));
            }
        }
        for (FleetPlan.Wire wire : plan.quiets()) {
            for (double[] point : Drawn.of(wire.strand).points()) {
                boxes.forEach(box -> assertFalse(inside(box, point), () -> which + "the call from "
                        + wire.from.item.id() + " to " + wire.to.item.id() + " goes through " + box.item.id()));
            }
        }
        boxes.stream().filter(box -> box.item.net() >= 0).forEach(box -> arrives(plan, nets, box, which));
        doNotMeet(plan, drawn, which);
        for (FleetPlan.Wire wire : plan.wires()) {
            String line = "the line from " + wire.from.item.id() + " to " + wire.to.item.id();
            // Two that arrive at one socket come together at the end. Where each column has its own line, a server can
            // be left at the very height another one is entered at.
            double most = plan.stacked() == FleetPlan.Stack.COLUMNS ? 56 : 24;
            plan.pieces().forEach(piece -> assertTrue(together(drawn.get(wire.strand), drawn.get(piece.strand()))
                    < (piece.socket() == wire.to ? 70 : most), which + line + " lies on the one to " + piece.to()));
            plan.wires().stream().filter(other -> wire.from.column != wire.to.column
                    && other.from.column != other.to.column
                    && !Set.of(other.from, other.to).equals(Set.of(wire.from, wire.to)))
                    .forEach(other -> assertTrue(together(drawn.get(wire.strand), drawn.get(other.strand)) < 60,
                            which + line + " lies on the one from " + other.from.item.id() + " to "
                            + other.to.item.id()));
        }
    }

    /** How far two lines run on top of one another. */
    private static double together(Drawn one, Drawn other) {
        double most = 0;
        double run = 0;
        for (double[] point : one.points()) {
            run = other.passes(point, 2.5) ? run + 2 : 0;
            most = Math.max(most, run);
        }
        return most;
    }

    private static void signsStandApart(FleetPlan plan, List<FleetPlan.Net> nets, double h, String which) {
        double end = Math.max(h, plan.tall()) + 0.01;
        for (int i = 0; i < nets.size(); i++) {
            double top = plan.sign(i) - nets.get(i).above();
            double bottom = plan.sign(i) + nets.get(i).below();
            assertTrue(top >= 0 && bottom <= end, which + "the sign of network " + i + " is cut");
            if (i > 0) {
                assertTrue(top >= plan.sign(i - 1) + nets.get(i - 1).below() + 5, which + "two signs touch");
            }
            if (plan.at().under) {
                assertTrue(plan.pc() - PC_ABOVE >= bottom + 5 || plan.pc() + PC_BELOW + 5 <= top,
                        which + "this computer stands on a sign");
            }
        }
        assertTrue(plan.pc() - PC_ABOVE >= 0 && plan.pc() + PC_BELOW <= end, which + "this computer is cut");
    }

    /** The pieces that lead to a server follow each other, from the sign of its network to its socket. */
    private static void arrives(FleetPlan plan, List<FleetPlan.Net> nets, FleetPlan.Box box, String which) {
        List<FleetPlan.Piece> way = plan.pieces().stream().filter(piece -> piece.to().contains(box.item.id())).toList();
        assertFalse(way.isEmpty(), which + "nothing leads to " + box.item.id());
        double[] here = {plan.at().net + nets.get(box.item.net()).half(), plan.sign(box.item.net())};
        for (FleetPlan.Piece piece : way) {
            assertEquals(box.item.net(), piece.net());
            double[] start = piece.strand().at(0);
            assertEquals(here[0], start[0], 0.6, which + "a hole in the way to " + box.item.id());
            assertEquals(here[1], start[1], 0.6, which + "a hole in the way to " + box.item.id());
            here = piece.strand().at(piece.strand().length());
        }
        assertEquals(box, way.get(way.size() - 1).socket());
        assertEquals(box.x - MapSigns.SOCKET / 2, here[0], 0.01, which + box.item.id());
        assertEquals(box.at(FleetPlan.SSH), here[1], 0.01, which + box.item.id());
    }

    /** What goes from two networks never meets. */
    private static void doNotMeet(FleetPlan plan, Map<Strand, Drawn> drawn, String which) {
        List<FleetPlan.Piece> all = plan.pieces();
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                if (all.get(i).net() == all.get(j).net()) {
                    continue;
                }
                Drawn other = drawn.get(all.get(j).strand());
                int net = all.get(j).net();
                for (double[] point : drawn.get(all.get(i).strand()).points()) {
                    assertFalse(other.passes(point, 3), () -> which + "the lines of networks "
                            + all.get(0).net() + " and " + net + " meet");
                }
            }
        }
    }

    @Test
    void nothingTouchesAndNoLineGoesThroughAServer() {
        Random random = new Random(42);
        for (int turn = 0; turn < 260; turn++) {
            int count = 1 + random.nextInt(turn % 3 == 0 ? 26 : 9);
            int most = 1 + random.nextInt(5);
            boolean chained = most > 1 && random.nextBoolean();
            List<FleetPlan.Net> nets = new ArrayList<>(List.of(GLOBE, ROUTER, SIGN, SIGN, SIGN).subList(0, most));
            List<FleetPlan.Tie> ties = new ArrayList<>();
            Set<String> beyond = new HashSet<>();
            for (int i = random.nextInt(4) == 0 ? 0 : random.nextInt(count); i > 0; i--) {
                String from = "s" + random.nextInt(count);
                String to = "s" + random.nextInt(count);
                ties.add(switch (random.nextInt(3)) {
                    case 0 -> link(from, to);
                    case 1 -> flow(from, to);
                    default -> bridge(from, to);
                });
                if (random.nextInt(3) == 0 && !from.equals(to) && !beyond.contains(from)) {
                    beyond.add(to);
                }
            }
            for (int i = turn % 4 == 0 ? random.nextInt(count) : 0; i > 0; i--) {
                ties.add(quiet("s" + random.nextInt(count), "s" + random.nextInt(count)));
            }
            List<FleetPlan.Item> items = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                // Every network leads somewhere: the ones without a server are not drawn.
                items.add(server("s" + i, i < most ? i : beyond.contains("s" + i) ? -1 : random.nextInt(most),
                        88 + random.nextInt(170)));
            }
            while (nets.size() > count) {
                nets.remove(nets.size() - 1);
            }
            double w = new double[]{SMALL, WIDE, 1370}[random.nextInt(3)];
            double h = new double[]{380, HIGH, 740}[random.nextInt(3)];
            for (FleetPlan plan : plans(nets, chained && nets.size() > 1, items, ties, w, h)) {
                holds(plan, nets, w, h, "turn " + turn + ", " + plan.at().count() + " columns, " + plan.stacked()
                        + ": ");
            }
        }
    }

    // What each picture has to be

    @Test
    void oneServerStandsLevelWithThisComputerAndItsNetwork() {
        for (FleetPlan plan : plans(List.of(ROUTER), false, List.of(server("home", 0, 300)), List.of(), WIDE, HIGH)) {
            FleetPlan.Box home = plan.box("home");
            assertEquals(plan.sign(0), plan.pc());
            assertEquals(plan.sign(0), home.at(FleetPlan.SSH), 0.01);
            assertTrue(plan.at().pc < plan.at().net && plan.at().net < home.x);
            assertFalse(plan.at().under);
            assertEquals(HIGH, home.y + home.bottom(), 20, "in the middle of the tile");
        }
    }

    @Test
    void whatUsesAnotherServerStandsLeftOfItAndLevelWithIt() {
        FleetPlan plan = plan(List.of(GLOBE), false, List.of(server("web", 0), server("db", -1), server("copy", -1)),
                List.of(link("web", "db"), link("db", "copy")));

        assertTrue(plan.box("web").right() < plan.box("db").x && plan.box("db").right() < plan.box("copy").x);
        assertEquals(plan.box("web").y, plan.box("db").y);
        assertEquals(plan.box("db").y, plan.box("copy").y);
        FleetPlan.Wire link = plan.wires().get(0);
        assertEquals(plan.box("db").at(FleetPlan.SSH), link.y2);
        assertEquals(link.y2, link.y1, "flat, since the wall it leaves is there");
        assertEquals(1, plan.pieces().stream().filter(piece -> piece.socket() != null).count(),
                "this computer only goes to the first");
    }

    @Test
    void aCircleStillReadsFromLeftToRight() {
        List<FleetPlan.Tie> ties = List.of(link("a", "b"), link("b", "c"), link("c", "a"));
        assertEquals(Map.of("a", 0, "b", 1, "c", 2), FleetPlan.depths(List.of("a", "b", "c"), ties));

        FleetPlan plan = plan(List.of(GLOBE), false, List.of(server("a", 0), server("b", 0), server("c", 0)), ties);
        assertEquals(3, plan.wires().size());
        assertTrue(plan.box("a").x < plan.box("b").x && plan.box("b").x < plan.box("c").x);
    }

    @Test
    void theServersOfANetworkFillTheirRowsBeforeTheNextOnes() {
        List<FleetPlan.Item> items = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            items.add(server("web-" + i, 0));
        }
        items.add(server("nas", 1));
        List<FleetPlan> plans = plans(List.of(GLOBE, ROUTER), true, items, List.of(), WIDE, 2000);
        FleetPlan one = plans.get(0);
        assertEquals(1, one.at().count());
        FleetPlan three = plans.stream().filter(plan -> plan.at().count() == 3).findFirst().orElseThrow();

        assertEquals(three.box("web-0").y, three.box("web-2").y, "level");
        assertTrue(three.box("web-3").y > three.box("web-0").bottom());
        assertEquals(three.box("web-0").x, three.box("web-6").x);
        assertTrue(three.box("nas").y > three.box("web-6").bottom(), "the next network starts under the first");
        assertTrue(three.tall() < one.tall());
        for (FleetPlan plan : List.of(one, three)) {
            assertTrue(plan.sign(0) < plan.sign(1), "the internet is over the router it is reached through");
        }
    }

    @Test
    void aPlaceLeftUnderAServerIsTakenByAnother() {
        List<FleetPlan.Item> items = List.of(server("web", 0), server("db", -1), server("copy", -1), server("shop", 0),
                server("mail", 0));
        List<FleetPlan.Tie> ties = List.of(link("web", "db"), link("web", "copy"));
        FleetPlan plan = plan(List.of(GLOBE), false, items, ties);

        assertEquals(plan.box("web").x, plan.box("shop").x);
        assertEquals(plan.box("copy").y, plan.box("shop").y, "beside the second one the first leads to");
        assertTrue(plan.box("mail").y > plan.box("shop").y);

        // One as tall as the two it leads to keeps the place.
        FleetPlan tall = plan(List.of(GLOBE), false, List.of(server("web", 0, 190), server("db", -1), server("copy", -1),
                server("shop", 0)), ties);
        assertTrue(tall.box("shop").y > tall.box("copy").y);
        assertTrue(tall.box("web").bottom() < tall.box("shop").y);
    }

    @Test
    void aChainLongerThanTheTileIsWideGoesOnUnderItself() {
        List<FleetPlan.Item> items = List.of(server("web", 0), server("db", -1), server("copy", -1), server("far", -1));
        List<FleetPlan.Tie> ties = List.of(link("web", "db"), link("db", "copy"), link("copy", "far"));

        FleetPlan plan = plans(List.of(GLOBE), false, items, ties, SMALL, HIGH).get(0);
        assertEquals(2, plan.at().count());
        assertTrue(plan.at().total <= SMALL, "nothing to move sideways");
        assertEquals(plan.box("db").x, plan.box("copy").x);
        assertTrue(plan.box("copy").y > plan.box("db").bottom());
        assertEquals(4, plans(List.of(GLOBE), false, items, ties, 1370, HIGH).get(0).at().count());
    }

    @Test
    void thisComputerGoesUnderTheNetworksWhenThereIsNoRoomBesideThem() {
        List<FleetPlan.Item> items = List.of(server("web", 0), server("db", -1), server("copy", -1), server("nas", 1));
        List<FleetPlan.Tie> ties = List.of(link("web", "db"), link("db", "copy"));
        FleetPlan narrow = plan(List.of(GLOBE, ROUTER), true, items, ties);
        assertTrue(narrow.at().under);
        assertEquals(narrow.at().net, narrow.at().pc);
        assertTrue(narrow.pc() > narrow.sign(1), "under the router");

        FleetPlan wide = plans(List.of(GLOBE, ROUTER), true, items, ties, 1370, HIGH).get(0);
        assertFalse(wide.at().under);
        assertEquals(wide.sign(1), wide.pc(), "level with the router");

        // With more networks its lines would cross a sign.
        assertTrue(FleetPlan.fitsUnder(3, true));
        assertFalse(FleetPlan.fitsUnder(3, false));
        assertFalse(FleetPlan.fitsUnder(4, true));
    }

    @Test
    void aMachineOnlyKnownByNameTakesLittleRoom() {
        List<String> ids = List.of("web", "db", "stranger");
        List<FleetPlan.Tie> ties = List.of(link("web", "db"), bridge("db", "stranger"));
        FleetPlan.Across at = FleetPlan.Across.all(ids, Set.of("stranger"), ties, WIDE, WORDS, true).get(0);
        assertEquals(FleetPlan.SLIM, at.wides[2]);
        assertTrue(at.wides[0] > FleetPlan.SLIM && at.wides[0] == at.wides[1]);
        assertFalse(at.takes(2), "no server fits there");

        FleetPlan.Across all = FleetPlan.Across.all(ids, Set.of(), ties, WIDE, WORDS, true).get(0);
        assertTrue(all.wide < at.wide);
    }

    @Test
    void manyServersShareOneLineAndAFewHaveTheirOwn() {
        List<FleetPlan.Item> few = new ArrayList<>();
        for (int i = 0; i < FleetPlan.FAN; i++) {
            few.add(server("s" + i, 0, 66));
        }
        FleetPlan parting = plan(List.of(GLOBE), false, few, List.of());
        assertEquals(1 + few.size(), parting.pieces().size());
        assertEquals(few.size(), parting.pieces().stream().filter(piece -> piece.socket() != null).count());

        List<FleetPlan.Item> many = new ArrayList<>(few);
        many.add(server("last", 0, 66));
        FleetPlan shared = plans(List.of(GLOBE), false, many, List.of(), WIDE, 700).get(0);
        assertTrue(shared.pieces().stream().filter(piece -> piece.socket() == null).count() > 2);
    }

    @Test
    void whatScrollsStartsWithTheSignsInSight() {
        List<FleetPlan.Item> items = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            items.add(server("s" + i, i < 20 ? 0 : 1, 140));
        }
        for (FleetPlan plan : plans(List.of(GLOBE, ROUTER), true, items, List.of(), WIDE, HIGH)) {
            assertTrue(plan.tall() > HIGH);
            assertTrue(plan.sign(1) + ROUTER.below() <= HIGH, "the router is in sight");
            assertTrue(plan.pc() + PC_BELOW <= HIGH, "and so is this computer");
        }
    }

    @Test
    void aLineLeavesAWallAwayFromWhatIsPluggedInIt() {
        FleetPlan plan = plan(List.of(GLOBE), false, List.of(server("web", 0, 160), server("db", -1, 160)),
                List.of(bridge("web", "db"), flow("web", "db"), link("web", "db")));

        FleetPlan.Box web = plan.box("web");
        double ring = web.at("if:wg0");
        for (FleetPlan.Wire wire : plan.wires()) {
            if (wire.tie.what().equals("bridge")) {
                assertEquals(ring, wire.y1, 0.01, "a bridge leaves by its ring");
            } else {
                assertTrue(Math.abs(wire.y1 - ring) >= 11.9, "the others stay off it");
                assertTrue(wire.y1 > web.y && wire.y1 < web.bottom());
            }
        }
    }

    @Test
    void aTieToNobodyIsLeftOut() {
        FleetPlan plan = plan(List.of(GLOBE), false, List.of(server("web", 0)), List.of(link("web", "gone"),
                link("web", "web")));
        assertTrue(plan.wires().isEmpty());
        assertTrue(plan(List.of(), false, List.of(), List.of()).boxes().isEmpty());
    }
}
