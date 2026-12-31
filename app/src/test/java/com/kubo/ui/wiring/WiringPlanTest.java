package com.kubo.ui.wiring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.wiring.WiringItem.Chip;
import com.kubo.ui.wiring.WiringItem.Role;
import com.kubo.ui.wiring.WiringItem.State;
import com.kubo.ui.wiring.WiringPlan.Zone;
import com.kubo.wiring.Draft;
import com.kubo.wiring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Where everything stands on the drawing: read without a line through a word, whatever the server and whatever is drawn. */
class WiringPlanTest {

    /** The map in windows of 1100, 1366 and 1920. */
    private static final double[] WIDTHS = {590, 836, 1390};

    private record Box(WiringItem item, String what, double left, double top, double right, double bottom) {
        private boolean meets(Box other) {
            return left < other.right - 0.1 && other.left < right - 0.1 && top < other.bottom - 0.1 && other.top < bottom - 0.1;
        }

        /** Whether a straight piece of a line goes through it. */
        private boolean crossed(double x1, double y1, double x2, double y2) {
            return Math.min(x1, x2) < right - 0.5 && Math.max(x1, x2) > left + 0.5 && Math.min(y1, y2) < bottom - 0.5 && Math.max(y1, y2) > top + 0.5;
        }
    }

    /** All that is written of one of them: its ports, then its name. */
    private static List<Box> boxes(WiringItem item) {
        List<Box> all = new ArrayList<>();
        for (Chip chip : item.chips) {
            all.add(new Box(item, item.node.name() + ":" + chip.words, item.x + chip.x, item.y + chip.y - 8.5, item.x + chip.x + chip.wide,
                    item.y + chip.y + 8.5));
        }
        all.add(new Box(item, item.node.name(), item.x + item.nameX, item.y - 7, item.x + item.wide - 11, item.y + 6));
        return all;
    }

    private static List<WiringItem> items(WiringPlan plan) {
        List<WiringItem> all = new ArrayList<>();
        plan.groups.forEach(group -> all.addAll(group.items()));
        plan.zones.forEach(zone -> all.addAll(zone.tree.items));
        return all;
    }

    private static void check(String what, Wiring was, Wiring now) {
        for (double w : WIDTHS) {
            String where = what + " at " + w;
            WiringPlan plan = WiringPlan.of(was, now, w, 60);
            List<Box> all = new ArrayList<>();
            items(plan).forEach(item -> all.addAll(boxes(item)));
            for (int i = 0; i < all.size(); i++) {
                Box one = all.get(i);
                assertTrue(one.left() >= 0 && one.right() <= w + 0.1, one + " is out of the map, " + where);
                for (int k = i + 1; k < all.size(); k++) {
                    assertTrue(!one.meets(all.get(k)), one + " lies on " + all.get(k) + ", " + where);
                }
            }
            for (Zone zone : plan.zones) {
                for (WiringItem item : zone.tree.items) {
                    assertTrue(item.x >= zone.x && item.x + item.wide <= zone.x + zone.wide + 0.1 && item.y >= zone.y + 12
                            && item.y + (item.rows() - 1) * WiringItem.PITCH <= zone.y + zone.tall - 8, item.node.name() + " is out of "
                            + zone.name() + ", " + where);
                }
                for (WiringTree.Cable cable : zone.tree.cables) {
                    straight(cable.points(), cable.edge().from(), cable.edge().to(), all, where);
                    for (int i = 0; i < cable.points().length; i += 2) {
                        assertTrue(cable.points()[i] > zone.x && cable.points()[i] < zone.x + zone.wide, "a line goes out of " + zone.name() + ", "
                                + where);
                    }
                }
                for (Zone other : plan.zones) {
                    assertTrue(zone == other || zone.x + zone.wide <= other.x || other.x + other.wide <= zone.x || zone.y + zone.tall <= other.y
                            || other.y + other.tall <= zone.y, zone.name() + " lies on " + other.name() + ", " + where);
                }
            }
            for (WiringPlan.Entry entry : plan.entries) {
                straight(entry.points(), entry.item(), entry.item(), all, where);
            }
        }
    }

    /** No piece of a line goes through a word, but for the two it ties. */
    private static void straight(double[] points, WiringItem from, WiringItem to, List<Box> all, String where) {
        for (int i = 0; i + 3 < points.length; i += 2) {
            double x1 = points[i];
            double y1 = points[i + 1];
            double x2 = points[i + 2];
            double y2 = points[i + 3];
            assertTrue(x1 == x2 || y1 == y2 || Math.abs(y1 - y2) < 0.01 || Math.abs(x1 - x2) < 0.01, "a line that slants, " + where);
            for (Box box : all) {
                assertTrue(box.item() == from || box.item() == to || !box.crossed(x1, y1, x2, y2), "the line of " + from.node.name() + " to "
                        + to.node.name() + " goes through " + box.what() + ", " + where);
            }
        }
    }

    @Test
    void theInventedServersAreClean() {
        check("shop", WiringSample.shop(), WiringSample.shop());
        check("bare", WiringSample.bare(), WiringSample.bare());
        check("few", WiringSample.few(), WiringSample.few());
        check("plain", WiringSample.plain(), WiringSample.plain());
        check("crowd", WiringSample.crowd(), WiringSample.crowd());
    }

    @Test
    void anyServerIsAndAnyDrawing() {
        for (int seed = 0; seed < 220; seed++) {
            Random random = new Random(seed);
            Wiring was = any(random);
            check("server " + seed, was, was);
            check("drawing " + seed, was, drawn(was, random));
        }
    }

    /** One with up to a dozen networks and sixty containers. */
    private static Wiring any(Random random) {
        int nets = 1 + random.nextInt(random.nextBoolean() ? 4 : 12);
        int boxes = 1 + random.nextInt(random.nextBoolean() ? 9 : 60);
        StringBuilder told = new StringBuilder();
        for (int i = 0; i < nets; i++) {
            told.append("net ").append(name(random, "net" + i)).append(random.nextInt(4) == 0 ? " closed" : " open").append(" 172.").append(20 + i)
                    .append(".0.0/16 stack").append(i / 2).append('\n');
        }
        List<String> names = told.toString().lines().map(line -> line.split(" ")[1]).toList();
        List<String> all = new ArrayList<>();
        for (int i = 0; i < boxes; i++) {
            List<String> on = new ArrayList<>();
            for (int k = random.nextInt(12) == 0 ? 0 : 1 + random.nextInt(random.nextInt(3) == 0 ? 3 : 1); k > 0; k--) {
                on.add(names.get(random.nextInt(nets)));
            }
            List<String> ports = new ArrayList<>();
            for (int k = random.nextInt(random.nextInt(8) == 0 ? 7 : 3); k > 0; k--) {
                ports.add((1000 + random.nextInt(9000)) + (random.nextInt(3) == 0 ? ":" + (10_000 + i * 10 + k) + (random.nextBoolean() ? "@world"
                        : "@server") : ""));
            }
            String name = name(random, "box" + i);
            all.add(name);
            told.append("box ").append(name).append(" postgres ").append(on.isEmpty() || random.nextInt(5) == 0 ? "-" : "stack"
                    + random.nextInt(nets))
                    .append(' ').append(on.isEmpty() ? "-" : String.join(",", on.stream().distinct().toList())).append(' ')
                    .append(ports.isEmpty() ? "-" : String.join(",", ports)).append(random.nextInt(9) == 0 ? " off" : "").append('\n');
        }
        for (int i = random.nextInt(14); i > 0; i--) {
            String name = name(random, "app" + i);
            all.add(name);
            told.append("app ").append(name).append(' ').append(3000 + i).append(List.of("@world", "@server", "@shut", "@some:10.8.0.0/24")
                    .get(random.nextInt(4))).append(random.nextInt(4) == 0 ? "," + (3100 + i) + "@world" : "").append('\n');
        }
        for (int i = random.nextInt(2 + all.size() * 3 / 2); i > 0; i--) {
            String from = all.get(random.nextInt(all.size()));
            String to = all.get(random.nextInt(all.size()));
            if (!from.equals(to)) {
                told.append("call ").append(from).append(' ').append(to).append(' ').append(random.nextInt(4) == 0 ? 0 : 1000 + random.nextInt(9000))
                        .append(' ').append(random.nextInt(9)).append('\n');
            }
        }
        return WiringSample.read(told.toString(), random.nextInt(5) == 0 ? "off" : "ufw");
    }

    private static String name(Random random, String name) {
        return name + (random.nextInt(4) == 0 ? "-" + "with-a-rather-long-name-indeed".substring(0, 3 + random.nextInt(27)) : "");
    }

    /** What somebody may do to it. */
    private static Wiring drawn(Wiring was, Random random) {
        Draft draft = new Draft(was);
        List<Node> boxes = was.nodes().stream().filter(Node::container).toList();
        for (int i = 1 + random.nextInt(12); i > 0; i--) {
            Node one = boxes.get(random.nextInt(boxes.size()));
            Node two = was.nodes().get(random.nextInt(was.nodes().size()));
            Net net = draft.now().nets().get(random.nextInt(draft.now().nets().size()));
            try {
                switch (random.nextInt(8)) {
                    case 0 -> draft.gather("new" + i, random.nextBoolean(), List.of(one.name()));
                    case 1 -> draft.plug(one.name(), net.name());
                    case 2 -> draft.unplug(one.name(), net.name());
                    case 3 -> draft.turn(net.name(), !net.closed());
                    case 4 -> draft.drop(net.name());
                    case 5, 6 -> {
                        if (!two.doors().isEmpty()) {
                            draft.link(one.name(), two.name(), two.doors().get(0).port(), "tcp", random.nextBoolean() ? null : Draft.Tie.APART);
                        }
                    }
                    default -> {
                        if (!was.calls().isEmpty()) {
                            draft.cut(was.calls().get(random.nextInt(was.calls().size())));
                        }
                    }
                }
            } catch (Refusal refusal) {
                // Another gesture then.
            }
            if (draft.now().nets().isEmpty()) {
                break;
            }
        }
        return draft.now();
    }

    // Who is where

    @Test
    void everybodyStandsOnEachOfTheirNetworks() {
        Wiring crowd = WiringSample.crowd();
        WiringPlan plan = WiringPlan.of(crowd, crowd, 836, 60);
        for (Node node : crowd.nodes()) {
            if (!node.container()) {
                assertTrue(!plan.places(node.name()).isEmpty(), node.name());
                continue;
            }
            for (String net : node.nets()) {
                assertEquals(1, plan.zone(net).tree.items.stream().filter(item -> item.is(node.name()) && item.role != Role.AGAIN).count(),
                        node.name() + " on " + net);
            }
            assertEquals(1, plan.places(node.name()).stream().filter(item -> item.role == Role.HOME).count(), node.name() + " is at home once");
        }
    }

    @Test
    void whatIsDrawnIsSeenBesideWhatIsThere() throws Refusal {
        Draft draft = new Draft(WiringSample.shop());
        draft.gather("private", true, List.of("db", "worker"));
        draft.unplug("db", "shop_back");
        draft.drop("old_default");
        WiringPlan plan = WiringPlan.of(draft.was(), draft.now(), 836, 60);
        assertEquals("private", plan.zones.get(0).name(), "a new one is seen first");
        assertEquals(State.NEW, plan.zones.get(0).state);
        assertEquals(State.GONE, plan.zone("old_default").state);
        assertEquals(State.GONE, plan.zone("shop_back").tree.items.stream().filter(item -> item.is("db")).findFirst().orElseThrow().state,
                "where it was");
        assertEquals(State.NEW, plan.zone("private").tree.items.stream().filter(item -> item.is("db")).findFirst().orElseThrow().state);
        List<String> before = WiringPlan.of(draft.was(), draft.was(), 836, 60).zones.stream().map(Zone::name).toList();
        assertEquals(before, plan.zones.stream().map(Zone::name).filter(before::contains).toList(), "nothing jumps about while one draws");
    }

    @Test
    void theProgramsOfTheServerStandByWhoComesToThem() {
        WiringPlan plan = WiringPlan.of(WiringSample.shop(), WiringSample.shop(), 836, 60);
        assertEquals(List.of(Who.WORLD, Who.SOME, Who.SHUT, Who.SERVER), plan.groups.stream().map(WiringPlan.Group::who).toList());
        assertEquals(2, plan.places("nginx").stream().filter(item -> item.net == null).count(), "one of its ports is open, the other is not");
    }

    @Test
    void aSmallServerIsSeenWithoutScrolling() {
        assertTrue(WiringPlan.of(WiringSample.shop(), WiringSample.shop(), 836, 60).tall <= 610);
        assertTrue(WiringPlan.of(WiringSample.few(), WiringSample.few(), 836, 60).tall <= 400);
    }
}
