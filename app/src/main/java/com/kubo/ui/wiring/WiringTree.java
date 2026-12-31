package com.kubo.ui.wiring;

import com.kubo.model.wiring.Call;
import com.kubo.ui.wiring.WiringItem.Chip;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Those of one network from the left to the right, each before those it calls. The lines go straight where they can, one above the other
 * where they turn, and between the lines of names where somebody stands in the way.
 */
final class WiringTree {

    /** @param fate what becomes of the tie in what is drawn */
    record Edge(Call call, WiringItem from, WiringItem to, Fate fate) {

        Edge between(WiringItem from, WiringItem to) {
            return new Edge(call, from, to, fate);
        }

        Chip at() {
            return to.chip(call.port());
        }
    }

    enum Fate {
        PLAIN,
        /** Drawn by somebody. */
        NEW,
        /** Drawn, and it does not get there. */
        VAIN,
        /** What was there no longer is. */
        CUT,
        /** It never was: the file of the stack says they need one another. */
        MISSING,
        /** A firewall may be in the way. */
        UNSURE,
        /** It gets there by another address: who calls has to be told. */
        MOVED;

        /** Whether nothing goes by it. */
        boolean bad() {
            return this == VAIN || this == CUT || this == MISSING;
        }
    }

    record Cable(Edge edge, double[] points) {
    }

    /** A line that turns between two columns. */
    private static final class Bend {
        final Edge edge;
        final double from;
        final double to;
        double x;

        Bend(Edge edge, double from, double to) {
            this.edge = edge;
            this.from = from;
            this.to = to;
        }
    }

    /** The way of a line, before one knows where each column stands. */
    private record Way(Edge edge, Bend first, Bend second, double run) {
    }

    private static final double PITCH = WiringItem.PITCH;
    private static final double LANE = 7;
    private static final double BEFORE = 12;
    private static final double AFTER = 19;
    private static final double TIP = 1;
    private static final double APART = 30;
    private static final double NARROWEST = 96;

    final List<WiringItem> items = new ArrayList<>();
    final List<Cable> cables = new ArrayList<>();
    double wide;
    double tall;

    private WiringTree() {
    }

    /** @param most how wide it may be */
    static WiringTree of(List<WiringItem> all, List<Edge> edges, double most) {
        WiringTree tree = new WiringTree();
        all.forEach(one -> one.within(most));
        Set<WiringItem> tied = new HashSet<>();
        edges.forEach(edge -> {
            tied.add(edge.from());
            tied.add(edge.to());
        });
        List<WiringItem> rest = new ArrayList<>(all.stream().filter(tied::contains).toList());
        List<Edge> left = new ArrayList<>(edges);
        int row = 0;
        for (int band = 0; band < 60 && !rest.isEmpty(); band++) {
            row = tree.new Band(rest, left).lay(row, most);
        }
        List<WiringItem> loose = all.stream().filter(one -> !tied.contains(one)).toList();
        row = tree.loose(loose, row, most);
        tree.tall = row * PITCH;
        return tree;
    }

    /** Those that call nobody and that nobody calls: lines and columns. */
    private int loose(List<WiringItem> loose, int row, double most) {
        if (loose.isEmpty()) {
            return row;
        }
        double column = loose.stream().mapToDouble(one -> one.wide).max().orElse(0) + APART - 8;
        int fits = (int) Math.max(1, Math.floor((most + APART) / column));
        int lines = (int) Math.ceil(loose.size() / (double) fits);
        int across = (int) Math.ceil(loose.size() / (double) lines);
        int tallest = 1;
        int line = 0;
        for (int i = 0; i < loose.size(); i++) {
            WiringItem one = loose.get(i);
            if (i > 0 && i % across == 0) {
                line += tallest;
                tallest = 1;
            }
            one.x = i % across * column;
            one.leads = i % across == 0;
            one.y = (row + line) * PITCH;
            tallest = Math.max(tallest, one.rows());
            wide = Math.max(wide, one.x + one.wide);
            items.add(one);
        }
        return row + line + tallest;
    }

    /** One group of columns. What is too deep for the width there is starts again under it. */
    private final class Band {
        private final List<WiringItem> rest;
        private final List<Edge> left;
        private final Map<WiringItem, Integer> column = new HashMap<>();
        private final Map<WiringItem, Integer> row = new HashMap<>();
        private final List<WiringItem> mine = new ArrayList<>();
        private final List<Edge> edges = new ArrayList<>();
        private double[] widths;
        /** Who stands on each line of each column. */
        private final Map<Integer, Set<Integer>> taken = new HashMap<>();
        /** Which lines run between two lines of names, and over which columns. */
        private final Map<Integer, List<Object[]>> runs = new HashMap<>();

        Band(List<WiringItem> rest, List<Edge> left) {
            this.rest = rest;
            this.left = left;
        }

        /** @return the first line that is free under it */
        int lay(int top, double most) {
            Set<Edge> back = columns();
            int fit = fits(most);
            split(fit);
            int rows = rows(back);
            List<Way> ways = new ArrayList<>();
            Map<Integer, List<Bend>> bends = new TreeMap<>();
            reserve();
            for (Edge edge : edges) {
                ways.add(way(edge, bends));
            }
            double[] starts = new double[widths.length + 1];
            starts[0] = lanes(bends.getOrDefault(-1, List.of()), 0);
            double[] after = new double[widths.length];
            for (int i = 0; i < widths.length; i++) {
                double channel = lanes(bends.getOrDefault(i, List.of()), 0);
                after[i] = i < widths.length - 1 ? Math.max(BEFORE + AFTER + 8, channel) : Math.max(0, channel - AFTER);
            }
            narrow(most - starts[0] - java.util.Arrays.stream(after).sum());
            for (int i = 0; i < widths.length; i++) {
                double end = starts[i] + widths[i];
                lanes(bends.getOrDefault(i, List.of()), end);
                starts[i + 1] = end + after[i];
            }
            wide = Math.max(wide, starts[widths.length]);
            double shift = top * PITCH;
            for (WiringItem one : mine) {
                one.x = starts[column.get(one)];
                one.leads = column.get(one) == 0;
                one.y = row.get(one) * PITCH + shift;
                items.add(one);
            }
            for (Way way : ways) {
                cables.add(new Cable(way.edge(), points(way, shift)));
            }
            return top + rows;
        }

        /** The longest names are cut for the columns to stand in the room there is. */
        private void narrow(double room) {
            double most = java.util.Arrays.stream(widths).max().orElse(0);
            if (java.util.Arrays.stream(widths).sum() <= room) {
                return;
            }
            while (most > NARROWEST && all(most) > room) {
                most -= 2;
            }
            double[] now = new double[widths.length];
            for (WiringItem one : mine) {
                one.within(most);
                now[column.get(one)] = Math.max(now[column.get(one)], one.wide);
            }
            widths = now;
        }

        private double all(double most) {
            return java.util.Arrays.stream(widths).map(one -> Math.min(one, most)).sum();
        }

        // Which column

        /** The longest way to each of them. Gives back the calls that go round in circles. */
        private Set<Edge> columns() {
            Map<WiringItem, List<Edge>> out = new LinkedHashMap<>();
            rest.forEach(one -> out.put(one, new ArrayList<>()));
            Set<WiringItem> called = new HashSet<>();
            for (Edge edge : left) {
                out.get(edge.from()).add(edge);
                called.add(edge.to());
            }
            Set<Edge> back = new HashSet<>();
            List<WiringItem> done = new ArrayList<>();
            Set<WiringItem> seen = new HashSet<>();
            List<WiringItem> order = new ArrayList<>(rest.stream().filter(one -> !called.contains(one)).toList());
            rest.stream().filter(called::contains).forEach(order::add);
            for (WiringItem one : order) {
                visit(one, out, seen, new HashSet<>(), back, done);
            }
            rest.forEach(one -> column.put(one, 0));
            for (int i = done.size() - 1; i >= 0; i--) {
                WiringItem from = done.get(i);
                for (Edge edge : out.get(from)) {
                    if (!back.contains(edge)) {
                        column.merge(edge.to(), column.get(from) + 1, Math::max);
                    }
                }
            }
            return back;
        }

        private void visit(WiringItem one, Map<WiringItem, List<Edge>> out, Set<WiringItem> seen, Set<WiringItem> above, Set<Edge> back,
                List<WiringItem> done) {
            if (!seen.add(one)) {
                return;
            }
            above.add(one);
            for (Edge edge : out.get(one)) {
                if (above.contains(edge.to())) {
                    back.add(edge);
                } else {
                    visit(edge.to(), out, seen, above, back, done);
                }
            }
            above.remove(one);
            done.add(one);
        }

        /** How many columns there is room for. */
        private int fits(double most) {
            int many = column.values().stream().mapToInt(Integer::intValue).max().orElse(0) + 1;
            widths = new double[many];
            column.forEach((one, at) -> widths[at] = Math.max(widths[at], one.wide));
            double all = 0;
            for (int i = 0; i < many; i++) {
                all += widths[i] + (i == 0 ? 0 : BEFORE + AFTER + 2 * LANE);
                if (all > most && i > 1) {
                    return i;
                }
            }
            return many;
        }

        /** Keeps the columns that fit; the others wait for the next group, behind those that call them. */
        private void split(int fit) {
            Map<WiringItem, WiringItem> again = new HashMap<>();
            List<WiringItem> later = new ArrayList<>();
            List<Edge> next = new ArrayList<>();
            for (Edge edge : left) {
                boolean from = column.get(edge.from()) < fit;
                boolean to = column.get(edge.to()) < fit;
                if (from && to) {
                    edges.add(edge);
                } else {
                    next.add(edge);
                }
            }
            for (WiringItem one : rest) {
                if (column.get(one) < fit) {
                    mine.add(one);
                    Set<Integer> ports = new LinkedHashSet<>();
                    next.stream().filter(edge -> edge.to() == one).forEach(edge -> ports.add(edge.call().port()));
                    if (!ports.isEmpty() || next.stream().anyMatch(edge -> edge.from() == one)) {
                        WiringItem its = one.again(!ports.isEmpty(), ports);
                        its.calls = one.calls;
                        again.put(one, its);
                        later.add(its);
                    }
                } else {
                    later.add(one);
                }
            }
            next.replaceAll(edge -> edge.between(again.getOrDefault(edge.from(), edge.from()), again.getOrDefault(edge.to(), edge.to())));
            rest.clear();
            rest.addAll(later);
            left.clear();
            left.addAll(next);
            widths = java.util.Arrays.copyOf(widths, Math.min(fit, widths.length));
        }

        // Which line

        private int rows(Set<Edge> back) {
            Map<WiringItem, List<WiringItem>> under = new LinkedHashMap<>();
            Map<WiringItem, WiringItem> over = new HashMap<>();
            for (Edge edge : edges) {
                if (!back.contains(edge) && !over.containsKey(edge.to()) && column.get(edge.from()) == column.get(edge.to()) - 1) {
                    over.put(edge.to(), edge.from());
                    under.computeIfAbsent(edge.from(), any -> new ArrayList<>()).add(edge.to());
                }
            }
            List<WiringItem> roots = new ArrayList<>(mine.stream().filter(one -> !over.containsKey(one)).toList());
            int next = 0;
            while (!roots.isEmpty()) {
                WiringItem root = roots.remove(0);
                next = place(root, next, under);
                // Whoever calls the same ones stands beside it.
                Set<WiringItem> placed = row.keySet();
                List<WiringItem> close = roots.stream().filter(one -> edges.stream().anyMatch(edge -> edge.from() == one
                        && placed.contains(edge.to()))).toList();
                roots.removeAll(close);
                roots.addAll(0, close);
            }
            for (WiringItem one : mine) {
                for (int i = 0; i < one.rows(); i++) {
                    taken.computeIfAbsent(column.get(one), any -> new HashSet<>()).add(row.get(one) + i);
                }
            }
            return next;
        }

        private int place(WiringItem one, int at, Map<WiringItem, List<WiringItem>> under) {
            row.put(one, at);
            int next = at;
            for (WiringItem child : under.getOrDefault(one, List.of())) {
                next = place(child, next, under);
            }
            return Math.max(next, at + one.rows());
        }

        // Which way

        private boolean free(int line, int from, int to) {
            for (int i = from; i <= to; i++) {
                if (taken.getOrDefault(i, Set.of()).contains(line)) {
                    return false;
                }
            }
            return true;
        }

        /** What comes from the internet to one that does not stand first goes over the names. */
        private void reserve() {
            for (WiringItem one : mine) {
                if (one.open() != null && (column.get(one) > 0 || one.open() != one.chips.get(0))) {
                    runs.computeIfAbsent(row.get(one), any -> new ArrayList<>()).add(new Object[]{one, -1, column.get(one)});
                }
            }
        }

        private double line(Edge edge) {
            Chip chip = edge.at();
            return row.get(edge.to()) * PITCH + (chip == null ? 0 : chip.y);
        }

        private Bend bend(Map<Integer, List<Bend>> bends, int channel, Edge edge, double from, double to) {
            if (from == to) {
                return null;
            }
            Bend bend = new Bend(edge, from, to);
            bends.computeIfAbsent(channel, any -> new ArrayList<>()).add(bend);
            return bend;
        }

        private Way way(Edge edge, Map<Integer, List<Bend>> bends) {
            int from = column.get(edge.from());
            int to = column.get(edge.to());
            double y = row.get(edge.from()) * PITCH;
            double end = line(edge);
            int last = (int) Math.round(end / PITCH);
            if (to == from + 1 || to > from && free(last, from + 1, to - 1)) {
                return new Way(edge, bend(bends, from, edge, y, end), null, end);
            }
            if (to > from && free(row.get(edge.from()), from + 1, to - 1)) {
                return new Way(edge, null, bend(bends, to - 1, edge, y, end), y);
            }
            double run = gap(edge, Math.min(from + 1, to), Math.max(from, to - 1), last) * PITCH - PITCH / 2;
            return new Way(edge, bend(bends, from, edge, y, run), bend(bends, to - 1, edge, run, end), run);
        }

        /** Between which lines of names it runs: the nearest one that nobody else runs over. */
        private int gap(Edge edge, int from, int to, int near) {
            for (int i = 0; i < 8; i++) {
                int line = i % 2 == 0 ? near - i / 2 : near + 1 + i / 2;
                if (line < 0) {
                    continue;
                }
                List<Object[]> there = runs.computeIfAbsent(line, any -> new ArrayList<>());
                boolean clear = there.stream().allMatch(one -> one[0] == edge.to() && (int) one[1] >= 0 || (int) one[2] < from || (int) one[1] > to);
                if (clear) {
                    there.add(new Object[]{edge.to(), from, to});
                    return line;
                }
            }
            return near + 1;
        }

        // Where the lines turn

        /** Gives each line of a channel its own place to turn, with as few crossings as can be, and says how wide the channel is. */
        private double lanes(List<Bend> bends, double from) {
            if (bends.isEmpty()) {
                return 0;
            }
            List<Object> best = null;
            boolean bySource = false;
            int least = Integer.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                boolean source = i < 2;
                List<Object> keys = keys(bends, source, i % 2 == 0);
                int cost = crossings(bends, keys, source) * 4 + keys.size() * 2 + i % 2;
                if (cost < least) {
                    least = cost;
                    best = keys;
                    bySource = source;
                }
            }
            for (Bend bend : bends) {
                bend.x = from + BEFORE + best.indexOf(bySource ? bend.edge.from() : key(bend.edge)) * LANE;
            }
            return BEFORE + (best.size() - 1) * LANE + AFTER;
        }

        private static Object key(Edge edge) {
            Chip chip = edge.at();
            return chip == null ? edge.to() : chip;
        }

        private static List<Object> keys(List<Bend> bends, boolean source, boolean down) {
            Map<Object, Double> all = new LinkedHashMap<>();
            for (Bend bend : bends) {
                all.merge(source ? bend.edge.from() : key(bend.edge), source ? bend.from : bend.to, Math::min);
            }
            List<Object> keys = new ArrayList<>(all.keySet());
            keys.sort((one, two) -> down ? Double.compare(all.get(one), all.get(two)) : Double.compare(all.get(two), all.get(one)));
            return keys;
        }

        private static int crossings(List<Bend> bends, List<Object> keys, boolean source) {
            int many = 0;
            for (Bend one : bends) {
                int at = keys.indexOf(source ? one.edge.from() : key(one.edge));
                for (Bend two : bends) {
                    int its = keys.indexOf(source ? two.edge.from() : key(two.edge));
                    if (at >= its || one.edge.from() == two.edge.from() || key(one.edge) == key(two.edge)) {
                        continue;
                    }
                    if (within(one.to, two.from, two.to)) {
                        many++;
                    }
                    if (within(two.from, one.from, one.to)) {
                        many++;
                    }
                }
            }
            return many;
        }

        private static boolean within(double y, double from, double to) {
            return y > Math.min(from, to) && y < Math.max(from, to);
        }

        private double[] points(Way way, double shift) {
            Edge edge = way.edge();
            Chip chip = edge.at();
            double x = edge.from().x + edge.from().leaves();
            double y = edge.from().y;
            double end = edge.to().x + (chip == null ? edge.to().nameX - 4 : chip.x) - TIP;
            double last = edge.to().y + (chip == null ? 0 : chip.y);
            List<Double> all = new ArrayList<>(List.of(x, y));
            if (way.first() != null) {
                all.addAll(List.of(way.first().x, y, way.first().x, way.first().to + shift));
            }
            if (way.second() != null) {
                all.addAll(List.of(way.second().x, way.second().from + shift, way.second().x, last));
            }
            all.addAll(List.of(end, last));
            return all.stream().mapToDouble(Double::doubleValue).toArray();
        }
    }
}
