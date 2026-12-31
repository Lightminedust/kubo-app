package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.ProgramSign;
import com.kubo.ui.network.NetworkPlan.Ask;
import com.kubo.ui.network.NetworkPlan.Asked;
import com.kubo.ui.network.NetworkPlan.Chip;
import com.kubo.ui.network.NetworkPlan.Head;
import com.kubo.ui.network.NetworkPlan.Node;
import com.kubo.ui.network.NetworkPlan.Signs;
import com.kubo.ui.network.NetworkPlan.Wire;
import com.kubo.ui.network.ServerGrid.Lane;
import com.kubo.ui.network.ServerLines.Group;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Mark;
import com.kubo.ui.network.ServerLines.Place;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

/** Where everything stands on the map of a server: read without a line through a word, whatever the server. */
class NetworkPlanTest {

    /** The tile in windows of 1366 by 768, 1400 by 860 and 1920 by 1080, then in a narrow one and in others. */
    private static final double[][] SIZES = {{646, 572}, {680, 664}, {1200, 884}, {380, 577}, {500, 560}, {722, 705}};

    /** What is written somewhere, and what it takes. */
    private record Box(String what, double left, double top, double right, double bottom) {
        private boolean meets(Box other) {
            return left < other.right - 0.1 && other.left < right - 0.1 && top < other.bottom - 0.1
                    && other.top < bottom - 0.1;
        }
    }

    /** One picture, and what it was made from. */
    private record Picture(ServerLines lines, ServerGrid grid, Asked asked, NetworkPlan plan, double w, double h) {
    }

    /** @param home whether a router is in front of the server */
    private static Picture picture(AnyServer server, Random random, boolean home, double w, double h) {
        ServerLines lines = server.lines();
        List<Object> hues = new ArrayList<>(lines.links().stream().map(link -> link.to() == null ? "out"
                : lines.groups().get(link.to().group()).kind()).toList());
        ServerGrid grid = new ServerGrid(lines, hues, group -> false);
        List<List<Ask>> asks = lines.groups().stream().map(group -> group.lines().stream().map(line -> new Ask(line.what()
                instanceof ServerLines.Also ? List.of(12.0) : line.marks().stream().map(mark -> mark.from() == mark.to() ? 46.0
                : 90.0).toList(), signed(line) ? ProgramSign.WIDE : 0, nameOf(line).length() * 6.9, random.nextInt(3) > 0 || group.kind() == Kind.NETWORK ? 0
                : 30 + random.nextInt(110))).toList()).toList();
        List<Double> titles = lines.groups().stream().map(group -> 90.0 + random.nextInt(100)).toList();
        List<Ask> outs = lines.outs().stream().map(out -> new Ask(List.of(46.0), ProgramSign.WIDE, 40 + random.nextInt(90),
                random.nextBoolean() ? 0 : 65)).toList();
        List<Double> doors = lines.groups().stream().filter(group -> group.way() != null)
                .map(group -> group.kind() == Kind.MEMBERS ? 62.0 : 0.0).toList();
        Asked asked = new Asked(asks, titles, outs, new Signs(84, home ? 90 : -1, 110 + random.nextInt(60), 85, 70, doors));
        return new Picture(lines, grid, asked, new NetworkPlan(lines, grid, asked, w, h), w, h);
    }

    /** A program has the sign of what it is for, a name that is published has none. */
    private static boolean signed(Line line) {
        return line.program() != null && !(line.what() instanceof ServerLines.Also);
    }

    private static String nameOf(Line line) {
        return line.program() == null ? ((AnyServer.Door) line.what()).name() : line.program().name();
    }

    private static Box sign(String what, Node node) {
        return new Box(what, node.signX(), node.signY() - ProgramSign.SIZE / 2, node.signX() + ProgramSign.SIZE, node.signY()
                + ProgramSign.SIZE / 2);
    }

    private static List<Box> words(Picture picture) {
        NetworkPlan plan = picture.plan();
        List<Box> all = new ArrayList<>();
        plan.nodes().forEach((place, node) -> {
            double name = Math.min(node.room(), picture.asked().lines().get(place.group()).get(place.line()).name());
            all.add(new Box("name " + place, node.nameX(), node.nameY() - 6, node.nameX() + name, node.nameY() + 6));
            if (picture.asked().lines().get(place.group()).get(place.line()).sign() > 0) {
                all.add(sign("sign " + place, node));
            }
            if (node.noted()) {
                all.add(new Box("note " + place, node.noteX(), node.noteY() - 5, node.noteX() + picture.asked().lines()
                        .get(place.group()).get(place.line()).note(), node.noteY() + 5));
            }
            for (Chip chip : node.chips()) {
                all.add(new Box("port " + place, chip.x(), chip.y() - 9.5, chip.x() + chip.wide(), chip.y() + 9.5));
            }
        });
        plan.heads().forEach((group, head) -> all.add(new Box("heading " + group, head.x(), head.y() - 7, head.right(),
                head.y() + 7)));
        for (int i = 0; i < plan.outs().size(); i++) {
            Node node = plan.outs().get(i);
            Ask ask = picture.asked().outs().get(i);
            all.add(new Box("out " + i, node.x(), node.y() - 9.5, node.x() + 46, node.y() + 9.5));
            all.add(sign("sign of out " + i, node));
            all.add(new Box("name of out " + i, node.nameX(), node.nameY() - 6, node.nameX() + ask.name(),
                    node.nameY() + 6));
            if (node.noted()) {
                all.add(new Box("note of out " + i, node.noteX(), node.noteY() - 5, node.noteX() + ask.note(),
                        node.noteY() + 5));
            }
        }
        Signs signs = picture.asked().signs();
        double x = plan.axis() + plan.earth() + 12;
        all.add(new Box("the Earth", plan.axis() - plan.earth(), plan.earthY() - plan.earth(), plan.axis() + plan.earth(),
                plan.earthY() + plan.earth()));
        all.add(new Box("internet", x, plan.earthY() - 16, x + signs.earth(), plan.earthY() + 11));
        all.add(new Box("the shield", plan.axis() - 17, plan.horizon() - 20.5, plan.axis() + 17, plan.horizon() + 20.5));
        all.add(new Box("the firewall", plan.wall(), plan.horizon() - 7, plan.wall() + signs.wall(), plan.horizon() + 7));
        all.add(new Box("the server", plan.hostX(), plan.horizon() - 7, plan.hostX() + plan.hostRoom(),
                plan.horizon() + 7));
        if (plan.countX() >= 0) {
            all.add(new Box("how much it listens to", plan.countX(), plan.horizon() - 6, plan.countX() + signs.count(),
                    plan.horizon() + 6));
        }
        if (signs.router() >= 0) {
            all.add(new Box("the router", plan.axis() - 31, plan.routerY() - 14, plan.axis() + 31, plan.routerY() + 14));
            all.add(new Box("local network", plan.router(), plan.routerY() - 14, plan.router() + signs.router(),
                    plan.routerY() + 14));
        }
        for (int i = 0; i < signs.doors().size(); i++) {
            if (signs.doors().get(i) > 0) {
                double[] sign = plan.sign(i);
                all.add(new Box("private network " + i, sign[0] - 15, sign[1] - 9, sign[0] + 15 + 8
                        + signs.doors().get(i), sign[1] + 9));
            }
        }
        return all;
    }

    /** The pieces of a line from corner to corner. */
    private static List<Box> pieces(String what, double[] points) {
        List<Box> all = new ArrayList<>();
        for (int i = 0; i + 3 < points.length; i += 2) {
            all.add(new Box(what, Math.min(points[i], points[i + 2]), Math.min(points[i + 1], points[i + 3]),
                    Math.max(points[i], points[i + 2]), Math.max(points[i + 1], points[i + 3])));
        }
        return all;
    }

    private static boolean through(Box line, Box words) {
        return line.right > words.left + 0.1 && line.left < words.right - 0.1 && line.bottom > words.top + 0.1
                && line.top < words.bottom - 0.1;
    }

    private static void check(Picture picture, String where) {
        NetworkPlan plan = picture.plan();
        List<Box> words = words(picture);
        for (int i = 0; i < words.size(); i++) {
            Box box = words.get(i);
            assertTrue(box.left >= 5.9 && box.right <= plan.wide() - 5.9, box + " is out of " + plan.wide() + ", " + where);
            assertTrue(box.top >= 0 && box.bottom <= plan.tall(), box + " is out of " + plan.tall() + ", " + where);
            for (int j = 0; j < i; j++) {
                assertFalse(box.meets(words.get(j)), box + " over " + words.get(j) + ", " + where);
            }
        }
        List<Box> lines = new ArrayList<>();
        for (Wire wire : plan.wires()) {
            lines.addAll(pieces("call " + wire.route().link(), wire.points()));
        }
        plan.teeth().forEach((place, points) -> lines.addAll(pieces("tooth " + place, points)));
        plan.drops().forEach((group, points) -> lines.addAll(pieces("drop " + group, new double[]{points[0],
                points[1] + 21, points[2], points[3], points[points.length - 2], points[points.length - 1]})));
        for (int i = 0; i < picture.asked().signs().doors().size(); i++) {
            double[] way = plan.way(i);
            lines.addAll(pieces("way " + i, way));
        }
        for (Box line : lines) {
            for (Box box : words) {
                boolean own = line.what.startsWith("way") && (box.what.equals("the Earth") || box.what.startsWith("private"));
                assertFalse(!own && through(line, box), line + " through " + box + ", " + where);
            }
        }
        ends(picture, where);
        apart(picture, where);
    }

    /** A call leaves after the words of who makes it, and arrives on the port that answers. */
    private static void ends(Picture picture, String where) {
        NetworkPlan plan = picture.plan();
        for (Wire wire : plan.wires()) {
            Place from = wire.route().from().place();
            double[] p = wire.points();
            if (from.line() < 0) {
                Head head = plan.heads().get(from.group());
                assertEquals(head.right() + 9, p[0], 0.01, where);
                assertEquals(head.y(), p[1], 0.01, where);
            } else {
                assertEquals(plan.nodes().get(from).out(), p[0], 0.01, where);
                assertEquals(plan.nodes().get(from).y(), p[1], 0.01, where);
            }
            Node to = wire.route().to() == null ? plan.outs().get(picture.lines().links().get(wire.route().link()).out())
                    : plan.nodes().get(wire.route().to());
            assertEquals(to.x() - 1, p[p.length - 2], 0.01, where);
            assertEquals(to.y(), p[p.length - 1], 0.01, where);
            assertTrue(p[p.length - 2] - p[p.length - 4] >= 8, "no room for an arrow on " + wire.route() + ", " + where);
        }
        Set<Place> hung = new HashSet<>();
        for (int i = 0; i < picture.lines().groups().size(); i++) {
            Group group = picture.lines().groups().get(i);
            for (int j = 0; j < group.lines().size(); j++) {
                if (group.kind().ported() || group.of() != null && !picture.grid().beside(new Place(i, j))) {
                    hung.add(new Place(i, j));
                }
            }
        }
        assertEquals(hung, plan.teeth().keySet(), "each port people reach hangs from what lets them in, " + where);
        plan.teeth().forEach((place, points) -> assertEquals(plan.nodes().get(place).y(), points[points.length - 1], 0.01,
                where));
    }

    /** Two lanes side by side are two lines, and nothing is written closer than what the eye tells apart. */
    private static void apart(Picture picture, String where) {
        Map<Integer, Map<Lane, Double>> by = new HashMap<>();
        for (Wire wire : picture.plan().wires()) {
            for (int i = 0; i < wire.route().lanes().size(); i++) {
                Lane lane = wire.route().lanes().get(i);
                Double before = by.computeIfAbsent(lane.gutter(), any -> new HashMap<>()).put(lane,
                        wire.points()[2 + i * 4]);
                assertTrue(before == null || before == wire.points()[2 + i * 4], where);
            }
        }
        by.values().forEach(lanes -> {
            List<Double> xs = lanes.values().stream().sorted().toList();
            for (int i = 1; i < xs.size(); i++) {
                assertTrue(xs.get(i) - xs.get(i - 1) >= 4.9, "lanes " + (xs.get(i) - xs.get(i - 1)) + " apart, " + where);
            }
        });
    }

    @Test
    void theServerItWasThoughtUpOnFitsWithoutScrolling() {
        for (double[] size : new double[][]{{688, 577}, {722, 705}, {1240, 880}}) {
            Picture picture = picture(AnyServer.shop(), new Random(1), false, size[0], size[1]);
            check(picture, "the shop at " + size[0]);
            assertEquals(1, picture.plan().scale(), "at its own size");
            assertTrue(picture.plan().tall() <= size[1], picture.plan().tall() + " in " + size[1]);
            assertEquals(size[0], picture.plan().wide(), "nothing to slide");
        }
    }

    @Test
    void whoIsOnANetworkStandsUnderIt() {
        for (double[] size : SIZES) {
            Picture picture = picture(AnyServer.nets(), new Random(6), false, size[0], size[1]);
            check(picture, "networks at " + size[0]);
            NetworkPlan plan = picture.plan();
            for (int i = 0; i < picture.lines().groups().size(); i++) {
                int group = i;
                if (picture.lines().groups().get(i).kind() != Kind.NETWORK) {
                    continue;
                }
                assertFalse(plan.drops().containsKey(i), "nothing comes to it from outside");
                double top = plan.heads().get(i).y();
                double bottom = plan.heads().values().stream().mapToDouble(Head::y).filter(y -> y > top).min().orElse(plan.tall());
                plan.nodes().forEach((place, node) -> assertTrue(place.group() != group || node.y() > top && node.y() < bottom,
                        place + " is out of its network"));
            }
        }
    }

    @Test
    void nothingIsWrittenOverAnythingWhateverTheServer() {
        IntStream.range(0, 700).parallel().forEach(i -> {
            Random random = new Random(1100 + i);
            AnyServer server = AnyServer.random(random, 3 + random.nextInt(random.nextInt(4) == 0 ? 80 : 24));
            boolean home = random.nextInt(3) == 0;
            for (double[] size : SIZES) {
                check(picture(server, random, home, size[0], size[1]), "server " + i + (home ? " at home" : "") + " in "
                        + size[0]);
            }
        });
    }

    /** What the eye reads first: over the horizon there is nothing of the server, and under it nothing of the outside. */
    @Test
    void theHorizonPartsWhatIsOutsideFromTheServer() {
        Random random = new Random(3);
        for (int i = 0; i < 300; i++) {
            Picture picture = picture(AnyServer.random(random, 20), random, i % 2 == 0, 688, 577);
            NetworkPlan plan = picture.plan();
            plan.nodes().values().forEach(node -> assertTrue(node.top() > plan.horizon() + 8));
            plan.heads().values().forEach(head -> assertTrue(head.y() > plan.horizon() + 20));
            plan.outs().forEach(node -> assertTrue(node.bottom() < plan.horizon() - 8));
        }
    }

    @Test
    void aLargeServerIsSeenWholeOrScrollsWithoutBeingCramped() {
        Random random = new Random(5);
        for (int i = 0; i < 200; i++) {
            Picture picture = picture(AnyServer.random(random, 90), random, false, 688, 577);
            double last = Double.NaN;
            for (double y : picture.plan().nodes().values().stream().mapToDouble(Node::y).sorted().distinct().toArray()) {
                assertTrue(Double.isNaN(last) || y - last >= 21.9 || y - last < 0.01, "rows " + (y - last) + " apart");
                last = y;
            }
        }
    }

    /** What everything calls is on the right of such a server: it has to be in sight without sliding the map. */
    @Test
    void aServerThatDoesEverythingIsSeenFromSideToSide() {
        for (double[] size : new double[][]{{646, 572}, {680, 664}, {1200, 884}}) {
            Picture picture = picture(AnyServer.large(), new Random(4), false, size[0], size[1]);
            check(picture, "a large server in " + size[0]);
            assertEquals(size[0], picture.plan().wide() * picture.plan().scale(), 0.01, "nothing to slide");
        }
    }

    /** Beside a name there is room for three ordinary ports: a range goes under them, or its column would be wider. */
    @Test
    void aRangeOfPortsGoesUnderTheOthers() {
        AnyServer server = AnyServer.large();
        for (double[] size : SIZES) {
            NetworkPlan plan = picture(server, new Random(4), false, size[0], size[1]).plan();
            List<Chip> relay = plan.nodes().get(server.place("coturn")).chips();
            assertEquals(3, relay.size());
            assertEquals(relay.get(0).y(), relay.get(1).y());
            assertTrue(relay.get(2).y() > relay.get(0).y() + 19 && relay.get(2).x() == relay.get(0).x());
            assertTrue(plan.nodes().get(server.place("nginx")).chips().stream().mapToDouble(Chip::y).distinct().count() == 1);
        }
    }

    @Test
    void aWideWindowOpensTheColumnsBeforeAnythingElse() {
        NetworkPlan narrow = picture(AnyServer.shop(), new Random(1), false, 688, 577).plan();
        NetworkPlan wide = picture(AnyServer.shop(), new Random(1), false, 1100, 577).plan();
        Place shop = new Place(1, 0);
        assertTrue(wide.nodes().get(shop).x() - wide.ring() > narrow.nodes().get(shop).x() - narrow.ring() + 60);
    }

    /** Words get smaller only for want of room: what is drawn one way in a tile is no smaller in a larger one. */
    @Test
    void aLargerTileNeverMakesWordsSmaller() {
        Random random = new Random(17);
        for (int i = 0; i < 90; i++) {
            AnyServer server = AnyServer.random(random, 4 + random.nextInt(40));
            int seed = random.nextInt();
            Map<List<Boolean>, Double> last = new HashMap<>();
            for (double w = 400; w <= 1300; w += 31) {
                NetworkPlan plan = picture(server, new Random(seed), false, w, 577).plan();
                List<Boolean> way = List.of(plan.nodes().values().stream().anyMatch(node -> !node.chips().isEmpty()
                        && node.nameY() > node.y() + 10), plan.tall() * plan.scale() > 577.5,
                        plan.wide() * plan.scale() > w + 0.5);
                Double before = last.put(way, plan.scale());
                assertTrue(before == null || plan.scale() >= before, "server " + i + " is drawn at " + plan.scale()
                        + " in " + w + ", and at " + before + " in a narrower tile");
            }
        }
        for (double w = 688; w < 900; w++) {
            assertEquals(1, picture(AnyServer.shop(), new Random(1), false, w, 577).plan().scale(), "the shop in " + w);
        }
    }

    @Test
    void nothingListeningIsStillAPicture() {
        Picture picture = picture(new AnyServer(), new Random(1), true, 688, 577);
        check(picture, "an empty server");
        assertTrue(picture.plan().nodes().isEmpty());
    }

    @Test
    void portsThatFollowEachOtherAreWrittenTogether() {
        Line line = new AnyServer().group(Kind.OPEN, "relay:3478,50000,50001,50002,50003,50004,5349").lines().groups()
                .get(0).lines().get(0);
        assertEquals(List.of("3478", "5349", "50000-50004"), line.marks().stream().map(Mark::words).toList());
        assertEquals(5, line.marks().get(2).ports().size());
        Line called = new AnyServer().group(Kind.OPEN, "nginx:8080,80,443").lines().groups().get(0).lines().get(0);
        assertEquals(List.of("8080", "80", "443"), called.marks().stream().map(Mark::words).toList(),
                "the one that is called comes first");
    }
}
