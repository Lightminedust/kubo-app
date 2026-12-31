package com.kubo.ui.network;

import com.kubo.ui.network.ServerLines.Group;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Place;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Where each program of a server stands on its map, in columns and rows, before anything is measured. A program
 * nobody calls is in the first column, what it calls in the next one, and so on: every call goes to the right. What
 * only the server reaches stands beside who calls it; what is reached from outside, or held back, stays under its own
 * heading, and so does who is on a network that was set apart. A program that talks to nobody comes last under its
 * heading, where there is room.
 *
 * <p>A call follows the rows, and goes up or down between two columns only, where nothing is written. Calls from one
 * program, or to one, share the same lane there, and no lane ever holds calls that have neither end in common: what is
 * joined on the map is joined on the server.
 */
final class ServerGrid {

    /** What a band of the map holds. */
    enum Sort { OUT, HEADING, ROW, QUIET }

    /**
     * One height of the map.
     *
     * @param index which of what is called outside, or which group
     * @param quiet the lines that talk to nobody, one after the other, for a band of those
     */
    record Band(Sort sort, int index, List<Place> quiet) {

        Band {
            quiet = List.copyOf(quiet);
        }
    }

    /** Where a line of the server is, or a heading that calls. */
    record Cell(Place place, int column, int band) {
    }

    /**
     * Where calls go up or down.
     *
     * @param gutter the column it is on the right of, -1 on the left of the first
     * @param order  its place there, from the left
     * @param top    the highest band it goes to; half a band is the gap over the next one
     */
    record Lane(int gutter, int order, double top, double bottom) {
    }

    /**
     * The way one call goes.
     *
     * @param back    the call the other way between the same two, or -1
     * @param to      what answers, null when it is outside
     * @param column  where that is
     * @param lanes   none when it is straight; two when something stands in its way, or when it goes back
     * @param passage from the first lane to the second, which of the gaps over what answers it takes; -1 without
     */
    record Route(int link, int back, Cell from, Place to, int column, int band, List<Lane> lanes, int passage) {

        Route {
            lanes = List.copyOf(lanes);
        }
    }

    /** The lines of one program under one heading: they stay together. */
    private static final class Unit {
        private final Group group;
        private final boolean heading;
        private final List<Place> places = new ArrayList<>();
        private final Set<Unit> calls = new LinkedHashSet<>();
        private final Set<Unit> callers = new LinkedHashSet<>();
        private boolean talks;
        private boolean open;
        private boolean seen;
        private boolean placed;
        private int column = -1;

        private Unit(Group group, boolean heading) {
            this.group = group;
            this.heading = heading;
        }

        /** Whether it stands beside who calls it rather than under its heading. */
        private boolean beside() {
            return group.kind().inside() && !callers.isEmpty() && (group.of() == null || callers.stream().allMatch(from ->
                    from.group == group));
        }

        private int port() {
            return heading ? 0 : group.lines().get(places.get(0).line()).port();
        }

        private String name() {
            Line line = heading ? null : group.lines().get(places.get(0).line());
            return line == null || line.program() == null ? "" : line.program().name();
        }
    }

    /** One piece of a call that goes up or down. */
    private static final class Rise {
        private final int route;
        private final int gutter;
        private final double from;
        private final double to;
        private final boolean fromLeft;
        private final boolean toRight;
        private final Object source;
        private final Object target;

        private Rise(int route, int gutter, double from, double to, boolean fromLeft, boolean toRight, Object source,
                     Object target) {
            this.route = route;
            this.gutter = gutter;
            this.from = from;
            this.to = to;
            this.fromLeft = fromLeft;
            this.toRight = toRight;
            this.source = source;
            this.target = target;
        }
    }

    /** Pieces drawn as one line. */
    private static final class Track {
        private final List<Rise> rises;
        private final double top;
        private final double bottom;
        /** The heights something joins it at, on each side. */
        private final Set<Double> onLeft = new HashSet<>();
        private final Set<Double> onRight = new HashSet<>();

        private Track(List<Rise> rises) {
            this.rises = rises;
            this.top = rises.stream().mapToDouble(rise -> Math.min(rise.from, rise.to)).min().orElse(0);
            this.bottom = rises.stream().mapToDouble(rise -> Math.max(rise.from, rise.to)).max().orElse(0);
            for (Rise rise : rises) {
                (rise.fromLeft ? onLeft : onRight).add(rise.from);
                (rise.toRight ? onRight : onLeft).add(rise.to);
            }
        }

        private boolean spans(double height) {
            return height > top && height < bottom;
        }
    }

    /** A call before its lanes are known. */
    private record Path(int link, int back, Cell from, int column, int band, int passage) {
    }

    private final ServerLines lines;
    private final List<?> hues;
    private final List<Unit> units = new ArrayList<>();
    private final Map<Place, Unit> unitOf = new HashMap<>();
    private final List<Band> bands = new ArrayList<>();
    private final Map<Place, Cell> cells = new LinkedHashMap<>();
    private final Set<List<Integer>> taken = new HashSet<>();
    private final Map<Integer, List<Object>> passages = new HashMap<>();
    private final List<Path> paths = new ArrayList<>();
    private final List<Rise> rises = new ArrayList<>();
    private final Map<Integer, List<Lane>> lanes = new HashMap<>();
    private final List<Route> routes = new ArrayList<>();
    private final int columns;
    private final int outColumn;
    private final int sky;

    /**
     * @param hues   the colour of each call, or anything that tells them apart: a lane has one
     * @param folded whether the programs of a group that talk to nobody are put away
     */
    ServerGrid(ServerLines lines, List<?> hues, IntPredicate folded) {
        this.lines = lines;
        this.hues = hues;
        gather();
        units.forEach(ServerGrid::cut);
        units.forEach(ServerGrid::column);
        List<Integer> outs = outs();
        outs.forEach(out -> bands.add(new Band(Sort.OUT, out, List.of())));
        this.sky = bands.size();
        for (int i = 0; i < lines.groups().size(); i++) {
            group(i, folded.test(i));
        }
        this.columns = cells.values().stream().mapToInt(Cell::column).max().orElse(0) + 1;
        this.outColumn = 1 + lines.links().stream().filter(link -> link.out() >= 0)
                .mapToInt(link -> unitOf.get(link.from()).column).max().orElse(0);
        for (int i = 0; i < lines.links().size(); i++) {
            route(i);
        }
        lay();
    }

    // Who is where

    private void gather() {
        for (int i = 0; i < lines.groups().size(); i++) {
            Group group = lines.groups().get(i);
            Map<Object, Unit> by = new HashMap<>();
            for (int j = 0; j < group.lines().size(); j++) {
                Line line = group.lines().get(j);
                Object who = line.program() != null && line.program().known() ? line.program() : j;
                Unit unit = by.computeIfAbsent(who, any -> {
                    Unit made = new Unit(group, false);
                    units.add(made);
                    return made;
                });
                Place place = new Place(i, j);
                unit.places.add(place);
                unitOf.put(place, unit);
            }
        }
        for (Link link : lines.links()) {
            Unit from = unitOf.computeIfAbsent(link.from(), place -> {
                Unit heading = new Unit(lines.groups().get(place.group()), true);
                heading.places.add(place);
                units.add(heading);
                return heading;
            });
            from.talks = true;
            Unit to = link.to() == null ? null : unitOf.get(link.to());
            if (to != null) {
                to.talks = true;
                if (to != from) {
                    from.calls.add(to);
                    to.callers.add(from);
                }
            }
        }
    }

    /** Lets go of the calls that come back to where they started: they go against the others. */
    private static void cut(Unit unit) {
        if (unit.seen) {
            return;
        }
        unit.seen = true;
        unit.open = true;
        for (Unit to : List.copyOf(unit.calls)) {
            if (to.open) {
                unit.calls.remove(to);
                to.callers.remove(unit);
            } else {
                cut(to);
            }
        }
        unit.open = false;
    }

    /** After everybody who calls it. */
    private static int column(Unit unit) {
        if (unit.column < 0) {
            unit.column = unit.callers.stream().mapToInt(ServerGrid::column).max().orElse(-1) + 1;
        }
        return unit.column;
    }

    /** What is called outside, from the top: what the first columns call goes over what the next ones do. */
    private List<Integer> outs() {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < lines.outs().size(); i++) {
            all.add(i);
        }
        all.sort(Comparator.comparingInt(out -> lines.links().stream().filter(link -> link.out() == out)
                .mapToInt(link -> unitOf.get(link.from()).column).max().orElse(0)));
        return all;
    }

    private void group(int index, boolean folded) {
        Group group = lines.groups().get(index);
        List<Unit> mine = units.stream().filter(unit -> unit.group == group && !unit.beside()).toList();
        if (mine.isEmpty() && group.way() == null) {
            // Every one of them stands beside who calls it.
            return;
        }
        int heading = bands.size();
        bands.add(new Band(Sort.HEADING, index, List.of()));
        int rows = 0;
        List<Place> quiet = new ArrayList<>();
        for (Unit unit : mine.stream().sorted(Comparator.comparing(unit -> !unit.heading)).toList()) {
            if (unit.heading) {
                rows += place(unit, heading) - 1;
            } else if (unit.talks || group.way() != null) {
                rows += place(unit, heading + 1 + rows);
            } else {
                quiet.addAll(unit.places);
            }
        }
        for (int i = 0; i < rows; i++) {
            bands.add(new Band(Sort.ROW, index, List.of()));
        }
        if (!quiet.isEmpty() && !folded) {
            bands.add(new Band(Sort.QUIET, index, quiet));
        }
    }

    /** Puts a program on a row, and what it calls beside it. Gives back how many rows all of it takes. */
    private int place(Unit unit, int band) {
        unit.placed = true;
        for (int i = 0; i < unit.places.size(); i++) {
            cells.put(unit.places.get(i), new Cell(unit.places.get(i), unit.column, band + i));
            taken.add(List.of(band + i, unit.column));
        }
        List<Unit> beside = unit.calls.stream().filter(to -> to.beside() && !to.placed
                && to.column == unit.column + 1).sorted(Comparator.comparing((Unit to) -> to.callers.size() > 1)
                .thenComparingInt(Unit::port).thenComparing(Unit::name)).toList();
        beside.forEach(to -> to.placed = true);
        // Who calls from further on the left comes along the row: that one cannot stand behind this program.
        Unit level = unit.heading ? null : beside.stream().filter(to -> to.callers.stream()
                .allMatch(from -> from.column == unit.column)).findFirst().orElse(null);
        int next = band + (level == null ? unit.places.size() : place(level, band));
        for (Unit to : beside) {
            if (to != level) {
                next += place(to, next);
            }
        }
        return Math.max(next - band, unit.places.size());
    }

    // Which way each call goes

    private void route(int index) {
        Link link = lines.links().get(index);
        Unit caller = unitOf.get(link.from());
        Cell from = cells.get(caller.places.get(0));
        if (link.to() == null) {
            int band = 0;
            while (bands.get(band).index() != link.out()) {
                band++;
            }
            forward(index, -1, from, outColumn, band);
            return;
        }
        Unit answers = unitOf.get(link.to());
        if (answers == caller) {
            return;
        }
        int back = between(link.to(), link.from());
        Cell to = cells.get(link.to());
        if (caller.calls.contains(answers)) {
            forward(index, back, from, to.column(), to.band());
        } else if (back < 0) {
            // Against the others: out on the right, over what answers, and in on its left.
            int passage = passage(to.band(), link.to());
            int path = path(new Path(index, -1, from, to.column(), to.band(), passage));
            Object of = List.of(caller, hues.get(index));
            rises.add(new Rise(path, from.column(), from.band(), to.band() - 0.5, true, false, of, List.of(path)));
            rises.add(new Rise(path, to.column() - 1, to.band() - 0.5, to.band(), false, true, List.of(path),
                    link.to()));
        }
    }

    /** The call from one program to the other, whichever of its ports it goes to; -1 for none. */
    private int between(Place from, Place to) {
        for (int i = 0; i < lines.links().size(); i++) {
            Link link = lines.links().get(i);
            if (link.to() != null && unitOf.get(link.from()) == unitOf.get(from)
                    && unitOf.get(link.to()) == unitOf.get(to)) {
                return i;
            }
        }
        return -1;
    }

    private void forward(int index, int back, Cell from, int column, int band) {
        Object of = List.of(unitOf.get(from.place()), hues.get(index));
        Link link = lines.links().get(index);
        Object to = link.to() == null ? link.out() : link.to();
        int first = from.column();
        int last = column - 1;
        if (from.band() == band && free(band, first + 1, last)) {
            path(new Path(index, back, from, column, band, -1));
            return;
        }
        // Along the row of who calls as far as it can, so that all who call the same port come together beside it.
        for (int gutter = last; gutter >= first; gutter--) {
            if (free(from.band(), first + 1, gutter) && free(band, gutter + 1, last)) {
                int path = path(new Path(index, back, from, column, band, -1));
                rises.add(new Rise(path, gutter, from.band(), band, true, true, of, to));
                return;
            }
        }
        int passage = passage(band, to);
        int path = path(new Path(index, back, from, column, band, passage));
        rises.add(new Rise(path, first, from.band(), band - 0.5, true, true, of, List.of(path)));
        rises.add(new Rise(path, last, band - 0.5, band, true, true, List.of(path), to));
    }

    private int path(Path path) {
        paths.add(path);
        return paths.size() - 1;
    }

    private boolean free(int band, int from, int to) {
        for (int column = from; column <= to; column++) {
            if (taken.contains(List.of(band, column))) {
                return false;
            }
        }
        return true;
    }

    /** The gap over a band the calls to one of its programs go by. */
    private int passage(int band, Object to) {
        List<Object> over = passages.computeIfAbsent(band, any -> new ArrayList<>());
        if (!over.contains(to)) {
            over.add(to);
        }
        return over.indexOf(to);
    }

    // The lanes

    private void lay() {
        Map<Integer, List<Lane>> of = new HashMap<>();
        Map<Integer, List<Rise>> by = new LinkedHashMap<>();
        rises.forEach(rise -> by.computeIfAbsent(rise.gutter, any -> new ArrayList<>()).add(rise));
        Map<Rise, Lane> found = new HashMap<>();
        by.forEach((gutter, all) -> {
            List<Track> tracks = ordered(bundled(all));
            List<Lane> beside = new ArrayList<>();
            for (Track track : tracks) {
                Lane lane = new Lane(gutter, beside.size(), track.top, track.bottom);
                beside.add(lane);
                track.rises.forEach(rise -> found.put(rise, lane));
            }
            lanes.put(gutter, List.copyOf(beside));
        });
        for (Rise rise : rises) {
            of.computeIfAbsent(rise.route, any -> new ArrayList<>()).add(found.get(rise));
        }
        for (int i = 0; i < paths.size(); i++) {
            Path path = paths.get(i);
            routes.add(new Route(path.link(), path.back(), path.from(), lines.links().get(path.link()).to(),
                    path.column(), path.band(), of.getOrDefault(i, List.of()), path.passage()));
        }
    }

    /** What most of them have in common first: one line for all who call it, or for all it calls. */
    private static List<Track> bundled(List<Rise> all) {
        List<Track> tracks = new ArrayList<>();
        List<Rise> left = new ArrayList<>(all);
        while (!left.isEmpty()) {
            Map<Object, List<Rise>> by = new LinkedHashMap<>();
            for (Rise rise : left) {
                by.computeIfAbsent(List.of("to", rise.target), any -> new ArrayList<>()).add(rise);
                by.computeIfAbsent(List.of("from", rise.source), any -> new ArrayList<>()).add(rise);
            }
            Collection<List<Rise>> ways = by.values();
            List<Rise> most = ways.stream().max(Comparator.comparingInt(List::size)).orElseThrow();
            tracks.add(new Track(most));
            left.removeAll(most);
        }
        return tracks;
    }

    /** Each where it is crossed the least, until none is better anywhere else. */
    private static List<Track> ordered(List<Track> tracks) {
        List<Track> order = new ArrayList<>();
        for (Track track : tracks) {
            order.add(best(order, track), track);
        }
        for (int pass = 0; pass < 6; pass++) {
            List<Track> before = List.copyOf(order);
            for (Track track : before) {
                order.remove(track);
                order.add(best(order, track), track);
            }
            if (order.equals(before)) {
                break;
            }
        }
        return order;
    }

    private static int best(List<Track> order, Track track) {
        int cost = 0;
        for (Track other : order) {
            cost += cost(track, other);
        }
        int least = cost;
        int at = 0;
        for (int i = 0; i < order.size(); i++) {
            cost += cost(order.get(i), track) - cost(track, order.get(i));
            if (cost < least) {
                least = cost;
                at = i + 1;
            }
        }
        return at;
    }

    /**
     * How much two lanes are in each other's way when the first is on the left. Where what goes out of the first is at
     * the height of what comes to the second, the two would look like one line.
     */
    private static int cost(Track left, Track right) {
        int cost = 0;
        for (double height : left.onRight) {
            cost += right.onLeft.contains(height) ? 100 : right.spans(height) ? 1 : 0;
        }
        for (double height : right.onLeft) {
            cost += left.spans(height) ? 1 : 0;
        }
        return cost;
    }

    // What is drawn

    /** From the top: what is called outside, then the server. */
    List<Band> bands() {
        return bands;
    }

    /** How many of them are outside. */
    int sky() {
        return sky;
    }

    /** Every line that has a row, and every heading that calls. */
    Collection<Cell> cells() {
        return cells.values();
    }

    Cell cell(Place place) {
        return cells.get(place);
    }

    /** How many columns the programs take. */
    int columns() {
        return columns;
    }

    /** Where what is called outside is. */
    int outColumn() {
        return outColumn;
    }

    List<Lane> lanes(int gutter) {
        return lanes.getOrDefault(gutter, List.of());
    }

    /** How many gaps calls take over a band. */
    int passages(int band) {
        return passages.getOrDefault(band, List.of()).size();
    }

    List<Route> routes() {
        return routes;
    }

    /** Whether it stands beside who calls it, and not on a row of its own under its heading. */
    boolean beside(Place place) {
        Unit unit = unitOf.get(place);
        return unit != null && unit.beside();
    }

    /** Whether this line calls, or is called. */
    boolean talks(Place place) {
        Unit unit = unitOf.get(place);
        return unit != null && unit.talks;
    }
}
