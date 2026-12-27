package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.network.ServerGrid.Band;
import com.kubo.ui.network.ServerGrid.Cell;
import com.kubo.ui.network.ServerGrid.Lane;
import com.kubo.ui.network.ServerGrid.Route;
import com.kubo.ui.network.ServerGrid.Sort;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Place;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** In which column and on which row each program stands, and the way each call goes between them. */
class ServerGridTest {

    private static ServerGrid grid(AnyServer server) {
        ServerLines lines = server.lines();
        return new ServerGrid(lines, hues(lines), group -> false);
    }

    /** One colour for what is outside, and one for each heading. */
    private static List<?> hues(ServerLines lines) {
        return lines.links().stream().map(link -> link.to() == null ? "out" : lines.groups().get(link.to().group())
                .kind()).toList();
    }

    /** Where a line stands, as "column,row under its heading". */
    private static String where(ServerGrid grid, AnyServer server, String line) {
        Cell cell = grid.cell(server.place(line));
        return cell == null ? "quiet" : cell.column() + "," + (cell.band() - grid.sky());
    }

    @Test
    void whatIsCalledIsBesideWhoCallsIt() {
        AnyServer server = AnyServer.shop();
        ServerGrid grid = grid(server);
        assertEquals("0,1", where(grid, server, "nginx"), "who talks is first");
        assertEquals("1,4", where(grid, server, "shop"), "under its own heading, one column further");
        assertEquals("2,4", where(grid, server, "shop-redis"), "only the server reaches it: beside who calls it");
        assertEquals("0,7", where(grid, server, "shop-core"));
        assertEquals(List.of("1,8", "1,7", "1,9"), List.of(where(grid, server, "shop-local-redis"),
                where(grid, server, "shop-local-postgres"), where(grid, server, "shop-local-mongo")));
        assertEquals("quiet", where(grid, server, "mariadbd"));
        assertEquals(3, grid.columns());
        assertEquals(2, grid.outColumn(), "one column further than who calls it");
        assertEquals(1, grid.sky());
        assertEquals(List.of(Sort.OUT, Sort.HEADING, Sort.ROW, Sort.QUIET, Sort.HEADING, Sort.ROW, Sort.QUIET,
                Sort.HEADING, Sort.ROW, Sort.ROW, Sort.ROW, Sort.QUIET), grid.bands().stream().map(Band::sort).toList());
    }

    @Test
    void aHeadingWhoseLinesAllStandElsewhereIsNotWritten() {
        AnyServer server = AnyServer.shop();
        ServerGrid grid = grid(server);
        assertTrue(grid.bands().stream().noneMatch(band -> band.sort() == Sort.HEADING && band.index() == 3),
                "the containers are beside who calls them");
    }

    @Test
    void whatTalksToNobodyCanBePutAway() {
        ServerLines lines = AnyServer.shop().lines();
        ServerGrid folded = new ServerGrid(lines, hues(lines), group -> group == 2);
        assertEquals(List.of(0, 1), folded.bands().stream().filter(band -> band.sort() == Sort.QUIET).map(Band::index)
                .toList());
        assertEquals(grid(AnyServer.shop()).cells().size(), folded.cells().size(), "those that talk stay");
    }

    @Test
    void whoCallsEachOtherIsOneLine() {
        AnyServer server = new AnyServer().group(Kind.LOCAL, "mongo:27017", "redis:6379")
                .call("mongo", "redis:6379").call("redis", "mongo:27017");
        ServerGrid grid = grid(server);
        assertEquals(1, grid.routes().size());
        assertEquals(1, grid.routes().get(0).back(), "the call the other way is on the same line");
    }

    @Test
    void aCallThatComesBackGoesOverWhoAnswers() {
        AnyServer server = new AnyServer().group(Kind.LOCAL, "a:1", "b:2", "c:3").call("a", "b:2").call("b", "c:3")
                .call("c", "a:1");
        ServerGrid grid = grid(server);
        Route back = grid.routes().stream().filter(route -> route.link() == 2).findFirst().orElseThrow();
        assertEquals(List.of(2, -1), back.lanes().stream().map(Lane::gutter).toList());
        assertEquals(0, back.passage());
        assertEquals(1, grid.passages(back.band()));
    }

    @Test
    void whoCallsTheSamePortShareItsLane() {
        AnyServer server = new AnyServer().group(Kind.OPEN, "a:1", "b:2", "c:3").group(Kind.LOCAL, "base:5432")
                .call("a", "base:5432").call("b", "base:5432").call("c", "base:5432");
        ServerGrid grid = grid(server);
        assertEquals("1,1", where(grid, server, "base"), "beside the first of them");
        assertEquals(1, grid.lanes(0).size());
    }

    @Test
    void everythingHasOnePlaceWhateverTheServer() {
        Random random = new Random(7);
        int met = 0;
        int routes = 0;
        for (int i = 0; i < 1500; i++) {
            AnyServer server = AnyServer.random(random, 4 + random.nextInt(60));
            ServerLines lines = server.lines();
            ServerGrid grid = grid(server);
            String where = "server " + i;
            onePlace(lines, grid, where);
            Set<List<Integer>> taken = new HashSet<>();
            grid.cells().forEach(cell -> taken.add(List.of(cell.band(), cell.column())));
            for (Route route : grid.routes()) {
                theWay(lines, grid, route, taken, where + " " + route);
            }
            everyCall(lines, grid, where);
            sharedWithReason(lines, grid, where);
            met += met(grid);
            routes += grid.routes().size();
        }
        assertTrue(met * 200 <= routes, met + " of " + routes + " calls look like the end of another one");
    }

    private static void onePlace(ServerLines lines, ServerGrid grid, String where) {
        Set<List<Integer>> taken = new HashSet<>();
        Set<Place> seen = new HashSet<>();
        for (Cell cell : grid.cells()) {
            assertTrue(taken.add(List.of(cell.band(), cell.column())), "two on " + cell + ", " + where);
            assertTrue(seen.add(cell.place()), where);
            assertTrue(cell.column() < grid.columns(), where);
            assertEquals(cell.place().line() < 0 ? Sort.HEADING : Sort.ROW, grid.bands().get(cell.band()).sort(), where);
        }
        for (Band band : grid.bands()) {
            band.quiet().forEach(place -> assertTrue(seen.add(place), "twice " + place + ", " + where));
        }
        for (int i = 0; i < lines.groups().size(); i++) {
            for (int j = 0; j < lines.groups().get(i).lines().size(); j++) {
                assertTrue(seen.contains(new Place(i, j)), i + "," + j + " is nowhere, " + where);
            }
        }
    }

    /** It leaves from who calls, arrives at what answers, and passes over nobody. */
    private static void theWay(ServerLines lines, ServerGrid grid, Route route, Set<List<Integer>> taken, String where) {
        Link link = lines.links().get(route.link());
        if (link.to() != null) {
            Cell to = grid.cell(link.to());
            assertEquals(to.band(), route.band(), where);
            assertEquals(to.column(), route.column(), where);
        } else {
            assertEquals(link.out(), grid.bands().get(route.band()).index(), where);
        }
        int column = route.from().column();
        double height = route.from().band();
        for (Lane lane : route.lanes()) {
            clear(taken, height, column + 1, lane.gutter(), where);
            assertTrue(lane.top() <= height && lane.bottom() >= height, "it does not reach its lane, " + where);
            boolean last = lane == route.lanes().get(route.lanes().size() - 1);
            height = last ? route.band() : route.band() - 0.5;
            assertTrue(lane.top() <= height && lane.bottom() >= height, "it leaves its lane too soon, " + where);
            column = lane.gutter();
        }
        assertEquals(route.band(), height, where);
        assertTrue(column < route.column(), "it comes in on the left, " + where);
        clear(taken, height, column + 1, route.column() - 1, where);
        assertEquals(route.lanes().size() == 2, route.passage() >= 0, where);
        assertTrue(route.passage() < grid.passages(route.band()), where);
    }

    private static void clear(Set<List<Integer>> taken, double height, int from, int to, String where) {
        for (int column = from; column <= to; column++) {
            assertTrue(height % 1 != 0 || !taken.contains(List.of((int) height, column)),
                    "it goes over column " + column + ", " + where);
        }
    }

    /** Each call is on the picture, by itself or on the line of the one the other way. */
    private static void everyCall(ServerLines lines, ServerGrid grid, String where) {
        Set<Integer> drawn = new HashSet<>();
        for (Route route : grid.routes()) {
            assertTrue(drawn.add(route.link()), where);
        }
        for (int i = 0; i < lines.links().size(); i++) {
            Link link = lines.links().get(i);
            boolean other = grid.routes().stream().anyMatch(route -> route.back() >= 0 && link.to() != null
                    && who(lines, lines.links().get(route.link()).to()).equals(who(lines, link.from()))
                    && who(lines, lines.links().get(route.link()).from()).equals(who(lines, link.to())));
            assertTrue(drawn.contains(i) || other, "the call " + link + " is not drawn, " + where);
        }
    }

    private static Object who(ServerLines lines, Place place) {
        return lines.at(place) == null || lines.at(place).program() == null ? place
                : List.of(place.group(), lines.at(place).program());
    }

    /** On one line there are only calls of one program, or calls to one. */
    private static void sharedWithReason(ServerLines lines, ServerGrid grid, String where) {
        Map<Lane, List<Route>> by = new HashMap<>();
        grid.routes().forEach(route -> route.lanes().forEach(lane -> by.computeIfAbsent(lane, any -> new ArrayList<>())
                .add(route)));
        by.forEach((lane, all) -> {
            Set<Object> from = new HashSet<>();
            Set<Object> to = new HashSet<>();
            for (Route route : all) {
                from.add(who(lines, route.from().place()));
                to.add(List.of(route.band(), route.column()));
            }
            assertTrue(from.size() == 1 || to.size() == 1, all + " share a lane, " + where);
        });
    }

    /** How many times a call leaves its lane to the right where another one comes to its own, further to the right. */
    private static int met(ServerGrid grid) {
        int met = 0;
        Map<Lane, Set<Double>> out = new HashMap<>();
        Map<Lane, Set<Double>> in = new HashMap<>();
        for (Route route : grid.routes()) {
            double height = route.from().band();
            for (int i = 0; i < route.lanes().size(); i++) {
                Lane lane = route.lanes().get(i);
                in.computeIfAbsent(lane, any -> new HashSet<>()).add(height);
                height = i == route.lanes().size() - 1 ? route.band() : route.band() - 0.5;
                out.computeIfAbsent(lane, any -> new HashSet<>()).add(height);
            }
        }
        for (Lane left : out.keySet()) {
            for (Lane right : in.keySet()) {
                if (left.gutter() == right.gutter() && left.order() < right.order()) {
                    met += (int) out.get(left).stream().filter(in.get(right)::contains).count();
                }
            }
        }
        return met;
    }

    @Test
    void anEmptyServerIsEmpty() {
        ServerGrid grid = grid(new AnyServer());
        assertEquals(List.of(), grid.bands());
        assertEquals(List.of(), grid.routes());
        assertNull(grid.cell(new Place(0, 0)));
    }
}
