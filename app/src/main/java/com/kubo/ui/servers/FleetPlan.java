package com.kubo.ui.servers;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Where each thing of the servers map stands, read from left to right: this computer, the networks it goes through,
 * the servers, each a box with the places lines are plugged in. What uses another server stands left of it. The
 * servers of one network are together, in rows whose tops are level or in columns when there is no room for rows, so a
 * line passes over them or between them, and never goes through a box. Everything is in pixels, counted from the top of
 * the picture.
 */
final class FleetPlan {

    /** How the servers of a network stand under one another. */
    enum Stack {
        /** In rows, as far down as it takes to be level with the sign of their network. */
        LEVEL,
        /** In rows, as near as they can be to the ones over them. */
        ROWS,
        /** Each column by itself: one line passes over them all, and goes down before each column. */
        COLUMNS
    }

    /**
     * A network servers are reached through.
     *
     * @param half  how far its sign goes sideways from its middle
     * @param above how far up
     * @param below how far down, its words included
     */
    record Net(double half, double above, double below) {
    }

    /**
     * A server.
     *
     * @param net  the network it is reached through, or -1 when another server leads to it
     * @param ends how far under its top each thing a line is plugged in stands, by its name
     */
    record Item(String id, int net, double tall, Map<String, Double> ends) {
    }

    /**
     * What goes from one server to another.
     *
     * @param leaves the end it leaves by, or null when it leaves the server as a whole
     * @param end    the end it arrives at, or null for the server as a whole
     * @param quiet  true for a line drawn only when somebody asks for it: nothing stands where it does because of it
     */
    record Tie(Object what, String from, String leaves, String to, String end, boolean quiet) {

        Tie(Object what, String from, String leaves, String to, String end) {
            this(what, from, leaves, to, end, false);
        }
    }

    /**
     * How far the words under the signs go sideways from their middle.
     *
     * @param pc   the ones under this computer
     * @param nets the widest ones under a network
     */
    record Words(double pc, double nets) {
    }

    /** Where everything stands across, which does not depend on how tall anything is. */
    static final class Across {

        private final Map<String, Integer> columns = new HashMap<>();
        final double[] lefts;
        /** How wide each column is. */
        final double[] wides;
        /** How wide the servers are. */
        final double wide;
        /** How wide they would be if there were no least. */
        private final double room;
        final double pc;
        final double pcWide;
        final double net;
        final double globe;
        /** Where the signs of the networks end, their words included. */
        final double clear;
        final double stem;
        final double total;
        /** True when this computer stands in the column of the networks, for want of room beside them. */
        final boolean under;

        /** From the fewest columns the servers can stand in to the most that leave room for their words. */
        static List<Across> all(List<String> ids, Set<String> slim, List<Tie> ties, double w, Words words,
                                boolean mayUnder) {
            Map<String, Integer> depths = depths(ids, ties.stream().filter(tie -> !tie.quiet()).toList());
            int chain = 1 + depths.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            Across first = best(depths, slim, ties, chain, w, words, mayUnder);
            for (int count = chain - 1; count > 0 && first.total > w; count--) {
                // A chain longer than the picture is wide goes on under itself.
                List<Across> all = joined(depths, ties, chain, count).stream().map(columns -> best(columns, slim, ties,
                        columns.values().stream().mapToInt(Integer::intValue).max().orElse(0) + 1, w, words, mayUnder))
                        .toList();
                first = all.get(0);
                if (all.stream().anyMatch(at -> at.total <= w)) {
                    return all.stream().filter(at -> at.total <= w).toList();
                }
            }
            List<Across> all = new ArrayList<>(List.of(first));
            for (int count = chain + 1; count <= ids.size(); count++) {
                Across at = best(depths, slim, ties, count, w, words, mayUnder);
                if (!at.comfortable()) {
                    break;
                }
                all.add(at);
            }
            return all;
        }

        /**
         * The ways to put a chain in fewer columns than it is long: some that follow each other share one. The ones
         * where the fewest lines have to come back to their own column are first.
         */
        private static List<Map<String, Integer>> joined(Map<String, Integer> depths, List<Tie> ties, int chain,
                                                         int count) {
            return shared(chain, count).stream().map(which -> {
                Map<String, Integer> columns = new LinkedHashMap<>();
                depths.forEach((id, depth) -> columns.put(id, which[depth]));
                return columns;
            }).sorted(Comparator.comparingLong(columns -> ties.stream().filter(tie -> !tie.quiet() && columns
                    .getOrDefault(tie.from(), 0).equals(columns.getOrDefault(tie.to(), 0))).count())).limit(WAYS).toList();
        }

        /** The column of each of these many ranks. */
        private static List<int[]> shared(int ranks, int count) {
            if (count == 1) {
                return List.of(new int[ranks]);
            }
            List<int[]> all = new ArrayList<>();
            for (int first = ranks - 1; first >= count - 1; first--) {
                for (int[] before : shared(first, count - 1)) {
                    int[] one = java.util.Arrays.copyOf(before, ranks);
                    java.util.Arrays.fill(one, first, ranks, count - 1);
                    all.add(one);
                }
            }
            return all;
        }

        /**
         * The widest servers this many columns leave room for: the signs and the lines give way first, then this
         * computer goes under the networks.
         *
         * @param columns  how far from the left each server stands
         * @param mayUnder whether it can stand there
         */
        static Across best(Map<String, Integer> columns, Set<String> slim, List<Tie> ties, int count, double w,
                           Words words, boolean mayUnder) {
            Across best = null;
            for (boolean snug : new boolean[]{false, true}) {
                for (boolean under : mayUnder ? new boolean[]{false, true} : new boolean[]{false}) {
                    Across at = new Across(columns, slim, ties, count, w, words, under, snug);
                    if (at.comfortable()) {
                        return at;
                    }
                    best = best == null || at.room > best.room ? at : best;
                }
            }
            return best;
        }

        /**
         * @param of    how far from the left each server stands
         * @param slim  the ones of which only the name is known: they need little room
         * @param count how many columns of servers there are
         * @param under whether this computer stands in the column of the networks
         * @param snug  whether the signs and the lines keep to the least they need
         */
        private Across(Map<String, Integer> of, Set<String> slim, List<Tie> ties, int count, double w, Words words,
                       boolean under, boolean snug) {
            columns.putAll(of);
            boolean[] crossed = new boolean[count];
            double right = 6;
            int[] loops = new int[count];
            for (Tie tie : ties) {
                int from = columns.getOrDefault(tie.from(), 0);
                int to = columns.getOrDefault(tie.to(), 0);
                if (tie.quiet()) {
                    // It may have to come back to its own column.
                    right = Math.max(right, 36);
                    continue;
                }
                if (from == to) {
                    // It leaves by the right and comes back.
                    loops[from]++;
                    right = from < count - 1 ? right : Math.max(right, Math.max(36, 26 + Math.max(edge(tie.leaves()),
                            edge(tie.end()))));
                }
                for (int i = Math.min(from, to); i < Math.max(from, to) || i == from && from == to; i++) {
                    crossed[i] = true;
                }
            }
            right += LOOP * 0.75 * Math.min(LOOPS, Math.max(0, loops[count - 1] - 2));
            this.under = under;
            pcWide = snug ? 62 : clamp(w * 0.088, 62, 88);
            globe = snug ? 38 : clamp(w * 0.056, 34, 54);
            double pcHalf = Math.max(pcWide / 2, words.pc());
            double netHalf = Math.max(globe, words.nets());
            double reach = under ? 0 : snug ? 22 : clamp(w * 0.045, 24, 44);
            double trunk = snug ? 12 : clamp(w * 0.02, 12, 18);
            double fan = snug ? 28 : clamp(w * 0.055, 32, 56);
            double[] gaps = new double[count - 1];
            double between = 0;
            for (int i = 0; i < gaps.length; i++) {
                gaps[i] = crossed[i] ? snug ? 66 : clamp(w * 0.1, 74, 104) : snug ? 52 : clamp(w * 0.065, 54, 62);
                gaps[i] += loops[i] == 0 ? 0 : 8 + LOOP * 0.75 * Math.min(LOOPS, loops[i] - 1);
                between += gaps[i];
            }
            wides = new double[count];
            for (int i = 0; i < count; i++) {
                int column = i;
                wides[i] = columns.entrySet().stream().anyMatch(one -> one.getValue() == column)
                        && columns.entrySet().stream().allMatch(one -> one.getValue() != column
                        || slim.contains(one.getKey())) ? SLIM : 0;
            }
            double narrow = java.util.Arrays.stream(wides).sum();
            long full = java.util.Arrays.stream(wides).filter(one -> one == 0).count();
            double before = 4 + (under ? Math.max(pcHalf, netHalf) : 2 * pcHalf + reach + netHalf) + netHalf + trunk
                    + fan + MapSigns.SOCKET / 2;
            room = (w - before - between - right - narrow) / Math.max(1, full);
            wide = clamp(room, LEAST, count == 1 ? ALONE : WIDEST);
            java.util.Arrays.setAll(wides, i -> wides[i] == 0 ? wide : wides[i]);
            // The boxes have all they need: the lines take a part of what is left, the sides the rest.
            double all = java.util.Arrays.stream(wides).sum();
            double spare = Math.max(0, w - before - between - right - all);
            double longer = Math.min(1, spare / 190);
            reach += under ? 0 : 44 * longer;
            fan += 50 * longer;
            before += (under ? 50 : 94) * longer;
            total = before + between + all + right;
            double left = 4 + Math.max(0, (w - total) / 2);
            pc = left + (under ? Math.max(pcHalf, netHalf) : pcHalf);
            net = under ? pc : pc + pcHalf + reach + netHalf;
            clear = net + netHalf;
            stem = clear + trunk;
            lefts = new double[count];
            lefts[0] = stem + fan + MapSigns.SOCKET / 2;
            for (int i = 1; i < count; i++) {
                lefts[i] = right(i - 1) + gaps[i - 1];
            }
        }

        int count() {
            return lefts.length;
        }

        int column(String id) {
            return columns.getOrDefault(id, 0);
        }

        double right(int column) {
            return lefts[column] + wides[column];
        }

        /** True when a server that is not tied to its place can stand in this column. */
        boolean takes(int column) {
            return wides[column] == wide;
        }

        /** True when every box is wide enough for its words. */
        boolean comfortable() {
            return wide >= FAIR;
        }
    }

    /** A server where it stands. */
    static final class Box {
        final Item item;
        /** Which column it stands in: one no line ties to another takes whichever has a place. */
        int column;
        double x;
        double y;
        double wide;
        int row = -1;
        int span = 1;
        private int band = -1;
        /** How high the line from its network comes, before it goes down to its socket. */
        private double lane;
        private final List<Box> leads = new ArrayList<>();
        private boolean led;
        private boolean tied;
        /** The ends lines arrive at or leave by, on each of its walls. */
        final Set<String> lefts = new HashSet<>();
        final Set<String> rights = new HashSet<>();

        private Box(Item item, int column) {
            this.item = item;
            this.column = column;
        }

        double right() {
            return x + wide;
        }

        double bottom() {
            return y + item.tall();
        }

        /** How high one of its ends is; its middle for a server lines reach as a whole. */
        double at(String end) {
            Double down = end == null ? null : item.ends().get(end);
            return y + (down == null ? item.tall() / 2 : down);
        }
    }

    /**
     * A piece of the way from a network to its servers. What several have in common is one line, not as many on top
     * of one another.
     *
     * @param to     the servers it leads to
     * @param socket the server it is plugged in, or null when it goes on
     */
    record Piece(int net, Set<String> to, Strand strand, Box socket) {
    }

    /** A line between two servers. */
    static final class Wire {
        final Tie tie;
        final Box from;
        final Box to;
        double y1;
        double y2;
        /** How many lines that come back to the same column pass between this one and the servers. */
        private int around;
        Strand strand;

        private boolean beside(Wire other) {
            return from.column == other.from.column && Math.min(y1, y2) < Math.max(other.y1, other.y2) + 4
                    && Math.min(other.y1, other.y2) < Math.max(y1, y2) + 4;
        }

        private Wire(Tie tie, Box from, Box to) {
            this.tie = tie;
            this.from = from;
            this.to = to;
        }

        /** Which wall it leaves by, and which it arrives at: 1 for the right one, -1 for the left one. */
        private int out() {
            return to.column >= from.column ? 1 : -1;
        }

        private int in() {
            return to.column > from.column ? -1 : 1;
        }
    }

    /** The end every line from this computer is plugged in. */
    static final String SSH = "ssh";

    static final double LEAST = 157;
    static final double FAIR = 196;
    static final double WIDEST = 330;
    /** The same when there is one column of them. */
    static final double ALONE = 390;
    /** What a machine of which only the name is known takes. */
    static final double SLIM = 138;
    /** Up to this many lines part from one another where they leave; more of them would be a rope. */
    static final int FAN = 4;
    /** A line may go down this many times as far as it goes across, and still read as a line that bends. */
    private static final double STEEP = 2.6;
    /** How round the corners of a line are. */
    private static final double ROUND = 13;
    /** The ones of a line between two columns, where there is less room. */
    private static final double TURN = 10;
    /** How far over a row its line passes. */
    private static final double OVER = 15;
    /** The least a line leaves between itself and what is over it. */
    private static final double UNDER = 9;
    /** How far apart the lines of two networks go down. */
    private static final double BESIDES = 9;
    /** How far a line stays from the end of another one, on the same wall. */
    private static final double BESIDE = 12;
    private static final double MARGIN = 10;
    /** The least there is of a line between two signs one over the other. */
    private static final double VISIBLE = 36;
    /** A sign this near to the height of a line moves to be level with it. */
    private static final double NEARLY = 8;
    /** How many ways there are to share the columns when there are too few. */
    private static final int WAYS = 6;
    /** How much further out each line that comes back to its column goes, and how many do. */
    private static final double LOOP = 9;
    private static final int LOOPS = 4;
    /** Two lines that leave a wall are this far apart. */
    private static final double STEP = 10;
    /** How far beside another one a line comes to the end both arrive at. */
    private static final double APART = 16;
    /** How far from the servers before it the line that goes down along a column is, and how round its corner is. */
    private static final double RISER = 11;
    private static final double CORNER = 10;

    private final Across at;
    private final List<Net> nets;
    private final boolean chained;
    private final Stack stack;
    private final double pcAbove;
    private final double pcBelow;
    /** Between two rows of a network, and between two networks. */
    private final double rows;
    private final double bands;
    private final Map<String, Box> boxes = new LinkedHashMap<>();
    private final List<Piece> pieces = new ArrayList<>();
    /** Where lines go straight down between two columns. */
    private final List<Run> runs = new ArrayList<>();
    private final List<Wire> wires = new ArrayList<>();
    private final List<Wire> quiets = new ArrayList<>();
    private final double[] signs;
    private double pc;
    private double tall;
    private boolean lined;

    /**
     * @param chained true when the first network is reached through the second: the internet, behind the router
     * @param pcAbove how far up this computer goes from its middle
     * @param pcBelow how far down, its words included
     * @param tight   whether the servers are as near to each other as the lines between them allow
     */
    FleetPlan(Across at, List<Net> nets, boolean chained, double pcAbove, double pcBelow, List<Item> items,
              List<Tie> ties, boolean tight, Stack stack, double h) {
        this.at = at;
        this.stack = stack;
        this.rows = tight ? 27 : 32;
        this.bands = tight ? 29 : 40;
        this.nets = nets;
        this.chained = chained && nets.size() > 1;
        this.pcAbove = pcAbove;
        this.pcBelow = pcBelow;
        this.signs = new double[nets.size()];
        for (Item item : items) {
            Box box = new Box(item, at.column(item.id()));
            box.x = at.lefts[box.column];
            box.wide = at.wides[box.column];
            boxes.put(item.id(), box);
            if (item.net() >= 0) {
                box.lefts.add(SSH);
            }
        }
        tie(ties);
        stack();
        settle(h);
    }

    /** The lines are drawn once, for the plan that is kept: none of them changes where anything stands. */
    private void lines() {
        if (!lined) {
            lined = true;
            own();
            between();
            quiets.forEach(wire -> {
                // Off what is plugged in the wall: it is not what they go to.
                wire.y1 = places(wire.from, wire.out(), new double[]{wire.from.at(null)})[0];
                wire.y2 = wire.tie.end() != null ? wire.to.at(wire.tie.end())
                        : places(wire.to, wire.in(), new double[]{wire.to.at(null)})[0];
                wire.strand = strand(wire, new ArrayList<>());
            });
        }
    }

    // Across

    /**
     * How far from the left each server stands: what uses another one is left of it, and beside it when nothing uses it
     * in its turn. Circles are cut.
     */
    static Map<String, Integer> depths(List<String> ids, List<Tie> ties) {
        Map<String, Integer> depths = new LinkedHashMap<>();
        ids.forEach(id -> depths.put(id, 0));
        Map<String, Set<String>> leads = leads(ids, ties);
        boolean moved = true;
        while (moved) {
            moved = false;
            for (Map.Entry<String, Set<String>> one : leads.entrySet()) {
                for (String to : one.getValue()) {
                    if (depths.get(to) <= depths.get(one.getKey())) {
                        depths.put(to, depths.get(one.getKey()) + 1);
                        moved = true;
                    }
                }
            }
        }
        Set<String> used = leads.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        leads.forEach((from, led) -> {
            if (!used.contains(from)) {
                depths.put(from, led.stream().mapToInt(depths::get).min().orElse(1) - 1);
            }
        });
        return depths;
    }

    /** The ties that say who is left of whom: the ones that would close a circle are left out. */
    private static Map<String, Set<String>> leads(List<String> ids, List<Tie> ties) {
        Map<String, Set<String>> leads = new LinkedHashMap<>();
        for (Tie tie : ties) {
            if (!tie.from().equals(tie.to()) && ids.contains(tie.from()) && ids.contains(tie.to())
                    && !reaches(leads, tie.to(), tie.from(), new HashSet<>())) {
                leads.computeIfAbsent(tie.from(), key -> new LinkedHashSet<>()).add(tie.to());
            }
        }
        return leads;
    }

    private static boolean reaches(Map<String, Set<String>> leads, String from, String to, Set<String> seen) {
        if (from.equals(to)) {
            return true;
        }
        return seen.add(from) && leads.getOrDefault(from, Set.of()).stream()
                .anyMatch(next -> reaches(leads, next, to, seen));
    }

    private void tie(List<Tie> all) {
        List<Tie> ties = all.stream().filter(tie -> !tie.quiet()).toList();
        all.stream().filter(tie -> tie.quiet() && boxes.containsKey(tie.from()) && boxes.containsKey(tie.to())
                && !tie.from().equals(tie.to())).forEach(tie -> quiets.add(new Wire(tie, boxes.get(tie.from()),
                boxes.get(tie.to()))));
        leads(List.copyOf(boxes.keySet()), ties).forEach((from, led) -> led.forEach(to -> {
            Box left = boxes.get(from);
            Box right = boxes.get(to);
            if (left.column < right.column) {
                left.leads.add(right);
            }
        }));
        for (Tie tie : ties) {
            Box from = boxes.get(tie.from());
            Box to = boxes.get(tie.to());
            if (from == null || to == null || from == to) {
                continue;
            }
            from.tied = true;
            to.tied = true;
            Wire wire = new Wire(tie, from, to);
            wires.add(wire);
            if (tie.end() != null) {
                (wire.in() < 0 ? to.lefts : to.rights).add(tie.end());
            }
            if (tie.leaves() != null) {
                (wire.out() < 0 ? from.lefts : from.rights).add(tie.leaves());
            }
        }
    }

    // Down

    /** The servers of each network together, under one another, and each network level with its own. */
    private void stack() {
        int count = Math.max(1, nets.size());
        for (Box box : boxes.values()) {
            box.band = box.item.net();
        }
        boolean moved = true;
        while (moved) {
            // One that no network leads to stands with what leads to it.
            moved = false;
            for (Wire wire : wires) {
                if (wire.to.band < 0 && wire.from.band >= 0) {
                    wire.to.band = wire.from.band;
                    moved = true;
                } else if (wire.from.band < 0 && wire.to.band >= 0) {
                    wire.from.band = wire.to.band;
                    moved = true;
                }
            }
        }
        double end = 0;
        for (int band = 0; band < count; band++) {
            int which = band;
            List<Box> mine = boxes.values().stream().filter(box -> box.band == which
                    || box.band < 0 && which == count - 1).toList();
            rows(mine);
            double level = level(mine, band);
            double first = Math.min(0, mine.stream().filter(box -> box.item.net() >= 0).mapToDouble(box -> box.lane - 8)
                    .min().orElse(0));
            double down = band == 0 ? -first : end + bands - first;
            if (band > 0 && stack == Stack.LEVEL) {
                down = Math.max(down, signs[band - 1] + apart(band - 1) - level);
            }
            for (Box box : mine) {
                box.y += down;
                box.lane += down;
            }
            if (band < signs.length) {
                signs[band] = level + down;
            }
            end = Math.max(end, mine.stream().mapToDouble(Box::bottom).max().orElse(end));
        }
    }

    /** The least there is between the middles of a network's sign and the next one's. */
    private double apart(int net) {
        double between = at.under && standsUnder() == net ? VISIBLE + pcAbove + pcBelow : 0;
        return nets.get(net).below() + between + gap(net + 1) + nets.get(net + 1).above();
    }

    /** The least there is over the sign of a network: a line shows when one arrives from what is over it. */
    private double gap(int net) {
        return net == 0 ? 0 : at.under && standsUnder() == net - 1 || chained && net == 1 ? VISIBLE : 14;
    }

    /** Which network this computer stands under, when it is in their column. */
    private int standsUnder() {
        return chained ? 1 : 0;
    }

    /** Whether this computer can stand in the column of the networks: no line of its own would cross a sign. */
    static boolean fitsUnder(int nets, boolean chained) {
        return nets == 1 || nets == 2 || nets == 3 && chained;
    }

    /** One server beside what it leads to, the others wherever there is a place, row after row. */
    private void rows(List<Box> mine) {
        List<Box[]> grid = new ArrayList<>();
        for (Box box : mine) {
            box.led = mine.stream().anyMatch(other -> other.leads.contains(box));
        }
        List<Box> later = new ArrayList<>();
        for (Box box : mine) {
            if (box.tied && !box.led) {
                if (!box.leads.isEmpty() && box.leads.stream().allMatch(led -> led.row >= 0)) {
                    // All it leads to stands beside something already: it takes a place left there.
                    later.add(box);
                } else {
                    plant(box, 0, grid, mine);
                }
            }
        }
        for (Box box : mine) {
            if (box.tied && box.row < 0 && !later.contains(box)) {
                place(box, box.column, box.column, grid, mine);
            }
        }
        release(grid, mine);
        later.forEach(box -> place(box, box.column, box.column, grid, mine));
        if (stack == Stack.COLUMNS) {
            columns(mine);
            return;
        }
        for (Box box : mine) {
            if (box.row < 0) {
                place(box, 0, at.count() - 1, grid, mine);
            }
        }
        double[] talls = talls(grid.size(), mine);
        mine.stream().filter(box -> box.span > 1).sorted(Comparator.comparingInt(box -> box.span)).forEach(box -> {
            double beside = (box.span - 1) * rows;
            for (int row = box.row; row < box.row + box.span; row++) {
                beside += talls[row];
            }
            talls[box.row + box.span - 1] += Math.max(0, box.item.tall() - beside);
        });
        for (Box box : mine) {
            box.y = 0;
            for (int row = 0; row < box.row; row++) {
                box.y += talls[row] + rows;
            }
        }
        for (Box box : mine) {
            box.lane = box.item.net() < 0 ? 0 : lane(mine, box);
        }
    }

    /**
     * Each server right under the one before it in its column, the ones nothing ties to a place where there are the
     * fewest. One line passes over them all.
     */
    private void columns(List<Box> mine) {
        double[] downs = new double[at.count()];
        mine.stream().filter(box -> box.row >= 0).sorted(Comparator.comparingInt(box -> box.row)).forEach(box ->
                under(box, box.column, downs));
        for (Box box : mine) {
            if (box.row < 0) {
                int column = 0;
                for (int i = 1; i < downs.length; i++) {
                    column = at.takes(i) && (!at.takes(column) || downs[i] < downs[column]) ? i : column;
                }
                under(box, column, downs);
            }
        }
        mine.stream().filter(box -> box.item.net() >= 0).forEach(box -> box.lane = box.column == 0 ? box.at(SSH) : -OVER);
    }

    private void under(Box box, int column, double[] downs) {
        stand(box, column);
        box.y = downs[column];
        downs[column] += box.item.tall() + rows;
    }

    /** In the first free place of these columns its line can go to. */
    private void place(Box box, int first, int last, List<Box[]> grid, List<Box> mine) {
        for (int row = 0; ; row++) {
            for (int column = first; column <= last; column++) {
                if (free(grid, row, column) && (first == last || at.takes(column) && passes(grid, row, column, mine))) {
                    put(grid, box, row, column);
                    return;
                }
            }
        }
    }

    /** How tall each row is, for the servers that take one alone. */
    private static double[] talls(int count, List<Box> mine) {
        double[] talls = new double[count];
        for (Box box : mine) {
            if (box.row >= 0 && box.span == 1) {
                talls[box.row] = Math.max(talls[box.row], box.item.tall());
            }
        }
        return talls;
    }

    /** What stands beside all it leads to keeps the rows it is tall enough for: the others have a place there. */
    private void release(List<Box[]> grid, List<Box> mine) {
        double[] talls = talls(grid.size(), mine);
        for (Box box : mine) {
            int span = 1;
            double beside = box.row < 0 ? 0 : talls[box.row];
            while (span < box.span && beside < box.item.tall()) {
                beside += rows + talls[box.row + span++];
            }
            while (box.span > span) {
                grid.get(box.row + --box.span)[box.column] = null;
            }
        }
    }

    private void plant(Box box, int row, List<Box[]> grid, List<Box> mine) {
        int at = row;
        while (!free(grid, at, box.column)) {
            at++;
        }
        put(grid, box, at, box.column);
        int next = at;
        for (Box led : box.leads) {
            if (led.row < 0 && mine.contains(led)) {
                plant(led, next, grid, mine);
                next = led.row + led.span;
            }
        }
        // It stands beside all it leads to: what is under it there stays free.
        for (int below = at + 1; below < next && free(grid, below, box.column); below++) {
            grid.get(below)[box.column] = box;
            box.span++;
        }
    }

    private boolean free(List<Box[]> grid, int row, int column) {
        while (grid.size() <= row) {
            grid.add(new Box[at.count()]);
        }
        return grid.get(row)[column] == null;
    }

    /** Whether a line can pass over this row up to the column: neither a server nor what links two is in its way. */
    private static boolean passes(List<Box[]> grid, int row, int column, List<Box> mine) {
        for (int i = 0; row > 0 && i < column; i++) {
            if (grid.get(row)[i] != null && grid.get(row)[i] == grid.get(row - 1)[i]) {
                return false;
            }
        }
        return mine.stream().filter(box -> box.row >= 0).noneMatch(box -> box.leads.stream().anyMatch(led ->
                led.row >= 0 && mine.contains(led) && box.column < column
                        && Math.min(box.row, led.row) < row && row <= Math.max(box.row, led.row)));
    }

    private void put(List<Box[]> grid, Box box, int row, int column) {
        free(grid, row, column);
        grid.get(row)[column] = box;
        box.row = row;
        stand(box, column);
    }

    private void stand(Box box, int column) {
        box.column = column;
        box.x = at.lefts[column];
        box.wide = at.wides[column];
    }

    /** How high the line to a server passes the ones that stand before it: level with its socket when none does. */
    private double lane(List<Box> mine, Box box) {
        double socket = box.at(SSH);
        return clear(mine, socket, socket, 0, box.column - 1);
    }

    /** The height nearest to these two where no box of these columns is; the second one when they are everywhere. */
    private static double clear(List<Box> among, double from, double to, int first, int last) {
        List<Box> there = among.stream().filter(box -> box.column >= first && box.column <= last).toList();
        if (goes(there, to)) {
            return to;
        }
        if (goes(there, from)) {
            return from;
        }
        double best = to;
        double least = Double.MAX_VALUE;
        for (Box box : among) {
            for (double y : new double[]{box.y - OVER, box.bottom() + OVER}) {
                double far = Math.abs(y - from) + Math.abs(y - to);
                if (far < least && goes(there, y)) {
                    best = y;
                    least = far;
                }
            }
        }
        return best;
    }

    /** Whether a line this high goes through none of these. */
    private static boolean goes(List<Box> there, double y) {
        for (Box box : there) {
            if (y > box.y - OVER + 2 && y < box.bottom() + UNDER) {
                return false;
            }
        }
        return true;
    }

    /** The middle of what a network leads to; level with one of its lines when there is one near enough. */
    private double level(List<Box> mine, int band) {
        List<Box> direct = mine.stream().filter(box -> box.item.net() == band).toList();
        if (direct.isEmpty()) {
            return 0;
        }
        double first = direct.stream().mapToDouble(box -> box.lane).min().orElse(0);
        double last = direct.stream().mapToDouble(box -> box.lane).max().orElse(0);
        double middle = (first + last) / 2;
        return direct.stream().filter(box -> Math.abs(box.lane - middle) < 21).min(Comparator.comparingDouble(box ->
                Math.abs(box.lane - middle) + (box.column == 0 ? 0 : 4))).map(box -> box.lane).orElse(middle);
    }

    /**
     * The signs one under another, each as near as it can be to the middle of what it leads to; this computer level
     * with them, or in their column. What is taller than the tile scrolls, and the signs are in sight before anybody
     * scrolls. The whole stands in the middle of the tile.
     */
    private void settle(double h) {
        int n = signs.length;
        double top = boxes.values().stream().filter(box -> box.item.net() >= 0).mapToDouble(box -> box.lane - 8).min()
                .orElse(0);
        top = Math.min(0, top);
        double bottom = boxes.values().stream().mapToDouble(Box::bottom).max().orElse(0);
        int over = at.under && n > 0 ? Math.min(standsUnder(), n - 1) : -1;
        double free = h - 2 * MARGIN;
        for (int i = 1; i < n; i++) {
            signs[i] = Math.max(signs[i], signs[i - 1] + apart(i - 1));
        }
        double first = n == 0 ? top : Math.min(top, signs[0] - nets.get(0).above());
        double last = n == 0 ? bottom : Math.max(bottom, signs[n - 1] + nets.get(n - 1).below()
                + (over == n - 1 ? VISIBLE + pcAbove + pcBelow : 0));
        if (last - first > free) {
            crowd(over, bottom - top > free ? top : Math.max(first, bottom - free), free, bottom - top > free);
            for (int i = 0; i < n; i++) {
                // A line that is nearly flat looks like a mistake.
                int net = i;
                signs[i] = boxes.values().stream().filter(box -> box.item.net() == net && Math.abs(box.lane
                        - signs[net]) <= NEARLY).map(box -> box.lane).findFirst().orElse(signs[i]);
            }
        }
        if (n == 0) {
            pc = bottom / 2;
        } else if (over >= 0) {
            pc = signs[over] + nets.get(over).below() + VISIBLE + pcAbove;
        } else if (chained || n == 1) {
            pc = signs[chained ? 1 : 0];
        } else {
            double middle = (signs[0] + signs[n - 1]) / 2;
            pc = java.util.Arrays.stream(signs).boxed().filter(y -> Math.abs(y - middle) < 24).min(Comparator
                    .comparingDouble(y -> Math.abs(y - middle))).orElse(middle);
        }
        top = Math.min(top, pc - pcAbove);
        bottom = Math.max(bottom, pc + pcBelow);
        for (int i = 0; i < n; i++) {
            top = Math.min(top, signs[i] - nets.get(i).above());
            bottom = Math.max(bottom, signs[i] + nets.get(i).below());
        }
        tall = bottom - top + 2 * MARGIN;
        double down = MARGIN - top + Math.max(0, (h - tall) / 2);
        for (Box box : boxes.values()) {
            box.y += down;
            box.lane += down;
        }
        for (int i = 0; i < n; i++) {
            signs[i] += down;
        }
        pc += down;
    }

    /** The signs inside this much of the picture, when they do not all fit where they would be. */
    private void crowd(int over, double top, double room, boolean scrolls) {
        int n = signs.length;
        double under = VISIBLE + pcAbove + pcBelow;
        double needed = over < 0 ? 0 : under;
        for (int i = 0; i < n; i++) {
            needed += gap(i) + nets.get(i).above() + nets.get(i).below();
        }
        double loose = Math.max(0, room - needed) / (n + 1);
        double least = top;
        for (int i = 0; i < n; i++) {
            // From the top, no nearer to one another than they can be.
            double here = least + gap(i) + nets.get(i).above();
            signs[i] = Math.max(here, scrolls ? Math.min(signs[i], here + loose) : signs[i]);
            least = signs[i] + nets.get(i).below() + (i == over ? under : 0);
        }
        double most = top + Math.max(needed, room);
        for (int i = n - 1; i >= 0; i--) {
            // And from the bottom.
            signs[i] = Math.min(signs[i], most - (i == over ? under : 0) - nets.get(i).below());
            most = signs[i] - nets.get(i).above() - gap(i);
        }
    }

    // The lines

    /** What goes from one network to its servers, by the height each line passes at. */
    private static final class Way {
        final int net;
        final double y;
        final List<List<Box>> lanes;
        /** True when one line goes along them all, and each leaves it at its height. */
        boolean trunk;
        /** How many such lines stand between this one and the servers. */
        int aside;

        Way(int net, double y, List<List<Box>> lanes) {
            this.net = net;
            this.y = y;
            this.lanes = lanes;
        }

        double first() {
            return lanes.get(0).get(0).lane;
        }

        double last() {
            return lanes.get(lanes.size() - 1).get(0).lane;
        }

        double top() {
            return Math.min(y, first());
        }

        double bottom() {
            return Math.max(y, last());
        }

        boolean passes(double height) {
            return trunk && top() < height && height < bottom();
        }
    }

    /**
     * From each network to its servers. A few part from one another where they leave, and bend to where they arrive.
     * More of them would be a rope, and one that goes far for the little room there is would be a wall: then one line
     * goes along them all.
     */
    private void own() {
        List<Way> ways = new ArrayList<>();
        double door = at.lefts[0] - MapSigns.SOCKET / 2;
        for (int net = 0; net < signs.length; net++) {
            int which = net;
            TreeMap<Long, List<Box>> levels = new TreeMap<>();
            boxes.values().stream().filter(box -> box.item.net() == which).sorted(Comparator.comparingInt((Box box) ->
                    box.column).thenComparingDouble(box -> box.y)).forEach(box -> levels.computeIfAbsent(Math.round(box
                    .lane), key -> new ArrayList<>()).add(box));
            if (!levels.isEmpty()) {
                Way way = new Way(net, signs[net], List.copyOf(levels.values()));
                double far = Math.max(way.y - way.first(), way.last() - way.y);
                way.trunk = way.lanes.size() > FAN || far > STEEP * (door - at.stem);
                ways.add(way);
            }
        }
        for (int turn = 0; turn < ways.size(); turn++) {
            for (Way way : ways) {
                // Beside one that goes straight down, one that bends would cross it.
                way.trunk |= ways.stream().anyMatch(other -> other != way && other.trunk && other.top() < way.bottom()
                        && way.top() < other.bottom());
            }
        }
        for (int turn = 0; turn < ways.size(); turn++) {
            for (int i = 0; i < ways.size(); i++) {
                for (int j = i + 1; j < ways.size(); j++) {
                    // Servers are in the order of their networks: of two lines side by side, the one whose servers are
                    // further stands left of the other, and none has to cross.
                    Way high = ways.get(i);
                    Way low = ways.get(j);
                    if (high.passes(low.y)) {
                        low.aside = Math.max(low.aside, high.aside + 1);
                    } else if (low.passes(high.y)) {
                        high.aside = Math.max(high.aside, low.aside + 1);
                    }
                }
            }
        }
        int most = ways.stream().mapToInt(way -> way.aside).max().orElse(0);
        double first = Math.max(6, (door - ROUND - at.clear) / 2 - BESIDES * most / 2);
        for (Way way : ways) {
            double leaves = at.net + nets.get(way.net).half();
            if (!way.trunk) {
                pieces.add(new Piece(way.net, all(way.lanes), Strand.line(leaves, way.y, at.stem, way.y), null));
                way.lanes.forEach(line -> along(way.net, line, Strand.fan(at.stem, way.y, at.stem, door,
                        line.get(0).lane)));
                continue;
            }
            double x = at.clear + first + BESIDES * (most - way.aside);
            double turn = x - Math.min(ROUND, x - leaves);
            pieces.add(new Piece(way.net, all(way.lanes), Strand.line(leaves, way.y, turn, way.y), null));
            List<Branch> over = new ArrayList<>(way.lanes.stream().filter(line -> line.get(0).lane < way.y - 1)
                    .map(line -> branch(way.net, line)).toList());
            java.util.Collections.reverse(over);
            trunk(way.net, over, turn, x, way.y, door);
            trunk(way.net, way.lanes.stream().filter(line -> line.get(0).lane > way.y + 1).map(line ->
                    branch(way.net, line)).toList(), turn, x, way.y, door);
            way.lanes.stream().filter(line -> Math.abs(line.get(0).lane - way.y) <= 1).forEach(line ->
                    along(way.net, line, Strand.line(turn, way.y, door, line.get(0).lane)));
        }
    }

    private static Set<String> all(List<List<Box>> lanes) {
        Set<String> all = new LinkedHashSet<>();
        lanes.forEach(boxes -> boxes.forEach(box -> all.add(box.item.id())));
        return all;
    }

    /**
     * What leaves a line that others go on along.
     *
     * @param y  how high
     * @param to the servers it leads to
     * @param on what is made of the line up to where it stands by itself
     */
    private record Branch(double y, Set<String> to, Consumer<Strand> on) {
    }

    private Branch branch(int net, List<Box> line) {
        return new Branch(line.get(0).lane, all(List.of(line)), strand -> along(net, line, strand));
    }

    private Branch branch(int net, Box box) {
        Set<String> to = Set.of(box.item.id());
        return new Branch(box.at(SSH), to, strand -> pieces.add(new Piece(net, to, strand, box)));
    }

    /**
     * What lines have in common that all go up from the same place, or all down: the nearest one leaves it first.
     *
     * @param turn where they leave the height they come at, and x where they go straight up or down
     */
    private void trunk(int net, List<Branch> branches, double turn, double x, double y, double door) {
        double from = y;
        for (int i = 0; i < branches.size(); i++) {
            Branch branch = branches.get(i);
            double lane = branch.y();
            double way = Math.signum(lane - y);
            double down = Math.min(ROUND, Math.abs(lane - from) / 2);
            double off = Math.min(down, door - x);
            Strand along = i == 0 ? Strand.join(Strand.quad(turn, y, x, y, x, y + way * down),
                    Strand.line(x, y + way * down, x, lane - way * off)) : Strand.line(x, from, x, lane - way * off);
            Strand leaves = Strand.join(Strand.quad(x, lane - way * off, x, lane, x + off, lane),
                    Strand.line(x + off, lane, door, lane));
            if (i == branches.size() - 1) {
                branch.on().accept(Strand.join(along, leaves));
            } else {
                Set<String> further = new LinkedHashSet<>();
                branches.subList(i, branches.size()).forEach(one -> further.addAll(one.to()));
                pieces.add(new Piece(net, further, along, null));
                branch.on().accept(leaves);
                from = lane - way * off;
            }
        }
    }

    /** One line over servers, or into one: to the server level with it, then down to the ones of each further column. */
    private void along(int net, List<Box> line, Strand first) {
        double lane = line.get(0).lane;
        Strand way = first;
        double from = at.lefts[0] - MapSigns.SOCKET / 2;
        List<List<Box>> columns = List.copyOf(line.stream().collect(Collectors.groupingBy(box -> box.column, TreeMap::new,
                Collectors.toList())).values());
        for (int i = 0; i < columns.size(); i++) {
            List<Box> here = columns.get(i);
            int column = here.get(0).column;
            if (column == 0) {
                pieces.add(new Piece(net, all(List.of(here)), way, here.get(0)));
                continue;
            }
            boolean apart = stack == Stack.COLUMNS;
            double riser = at.right(column - 1) + RISER;
            double turn = apart ? riser - CORNER : at.right(column - 1) + 3;
            double door = at.lefts[column] - MapSigns.SOCKET / 2;
            Strand until = Strand.line(from, lane, turn, lane);
            until = way == null ? until : Strand.join(way, until);
            if (i == columns.size() - 1 && here.size() == 1 && !apart) {
                Box box = here.get(0);
                pieces.add(new Piece(net, all(columns.subList(i, i + 1)), Strand.join(until, bend(turn, lane, door,
                        box.at(SSH))), box));
                return;
            }
            pieces.add(new Piece(net, all(columns.subList(i, columns.size())), until, null));
            if (apart) {
                trunk(net, here.stream().map(box -> branch(net, box)).toList(), turn, riser, lane, door);
                runs.add(new Run(riser, lane, here.get(here.size() - 1).at(SSH)));
            } else {
                here.forEach(box -> pieces.add(new Piece(net, Set.of(box.item.id()), bend(turn, lane, door, box.at(SSH)),
                        box)));
            }
            way = null;
            from = turn;
        }
    }

    private static Strand bend(double x1, double y1, double x2, double y2) {
        if (Math.abs(y1 - y2) < 0.5) {
            return Strand.line(x1, y1, x2, y2);
        }
        double middle = (x1 + x2) / 2;
        return Strand.cubic(x1, y1, middle, y1, middle, y2, x2, y2);
    }

    /** From each server to the ones it uses: level with where it arrives whenever the wall it leaves is there. */
    private void between() {
        wires.forEach(wire -> wire.y2 = wire.to.at(wire.tie.end()));
        for (Box box : boxes.values()) {
            for (int side : new int[]{1, -1}) {
                List<Wire> out = wires.stream().filter(wire -> wire.from == box && wire.out() == side
                        && wire.tie.leaves() == null).sorted(Comparator.comparingDouble(wire -> wire.y2)).toList();
                double[] places = places(box, side, out.stream().mapToDouble(this::wanted).toArray());
                for (int i = 0; i < places.length; i++) {
                    out.get(i).y1 = places[i];
                }
            }
        }
        List<Wire> loops = new ArrayList<>();
        wires.stream().filter(wire -> wire.from.column == wire.to.column).sorted(Comparator.comparingDouble(wire ->
                Math.abs(wire.y2 - wire.from.at(wire.tie.leaves())))).forEach(wire -> {
            wire.y1 = wire.tie.leaves() == null ? wire.y1 : wire.from.at(wire.tie.leaves());
            while (loops.stream().anyMatch(other -> other.around == wire.around && other.beside(wire))) {
                wire.around++;
            }
            loops.add(wire);
        });
        List<Level> taken = new ArrayList<>();
        boxes.values().stream().filter(box -> box.item.net() >= 0 && box.column > 0).forEach(box ->
                taken.add(new Level(0, box.column - 1, box.lane)));
        for (Wire wire : wires) {
            if (wire.tie.leaves() != null) {
                wire.y1 = wire.from.at(wire.tie.leaves());
            }
            wire.strand = strand(wire, taken);
        }
    }

    /**
     * The height a line leaves at when there is a place there: the one it comes at, and on the side it goes to of what
     * others leave by, so as not to cross them.
     */
    private double wanted(Wire wire) {
        double y = comes(wire);
        for (Wire other : wires) {
            if (other.from == wire.from && other.tie.leaves() != null && other.out() == wire.out()) {
                double end = wire.from.at(other.tie.leaves());
                double there = other.to.at(other.tie.end());
                y = wire.y2 < there ? Math.min(y, end - BESIDE) : wire.y2 > there ? Math.max(y, end + BESIDE) : y;
            }
        }
        return y;
    }

    /**
     * The height a line comes at: that of the end it arrives at, or beside it when the line from the network comes level
     * with that end too, for both to be seen.
     */
    private double comes(Wire wire) {
        if (stack != Stack.COLUMNS || wire.in() > 0 || !SSH.equals(wire.tie.end()) || wire.to.item.net() < 0) {
            return wire.y2;
        }
        boolean over = wire.y2 + APART > wire.from.bottom() - 13 && wire.y2 - APART > wire.from.y + 15;
        return wire.y2 + (over ? -APART : APART);
    }

    /** How high a line passes over these columns. */
    private record Level(int first, int last, double y) {
    }

    /** Where a line goes straight down between two columns. */
    private record Run(double x, double top, double bottom) {
        /** Whether it is nearer than this to a line that goes from one of these heights to the other. */
        boolean over(double here, double y1, double y2, double near) {
            return Math.abs(x - here) < near && top < Math.max(y1, y2) && Math.min(y1, y2) < bottom;
        }
    }

    /**
     * From one wall to the next: a bend, or straight down between them when it goes far for the room there is, the
     * sooner when another line goes down there.
     */
    private Strand across(double x1, double y1, double x2, double y2) {
        double middle = (x1 + x2) / 2;
        double room = Math.abs(x2 - x1) / 2 - TURN - 1;
        boolean alone = runs.stream().noneMatch(run -> run.over(middle, y1, y2, Math.abs(x2 - x1) / 2));
        double steep = Math.abs(y2 - y1) / Math.abs(x2 - x1);
        if (steep <= (alone ? 2 : 1) * STEEP || room < 0) {
            if (steep > STEEP) {
                runs.add(new Run(middle, Math.min(y1, y2), Math.max(y1, y2)));
            }
            return bend(x1, y1, x2, y2);
        }
        double x = free(middle, room, y1, y2);
        runs.add(new Run(x, Math.min(y1, y2), Math.max(y1, y2)));
        double side = Math.signum(x2 - x1) * TURN;
        double way = Math.signum(y2 - y1) * TURN;
        return Strand.join(Strand.line(x1, y1, x - side, y1), Strand.quad(x - side, y1, x, y1, x, y1 + way),
                Strand.line(x, y1 + way, x, y2 - way), Strand.quad(x, y2 - way, x, y2, x + side, y2),
                Strand.line(x + side, y2, x2, y2));
    }

    /** Where a line can go straight down: near the middle, and beside the ones that do, closer to them if it has to. */
    private double free(double middle, double room, double y1, double y2) {
        for (double apart : new double[]{8, 4}) {
            for (int i = 0; (i + 1) / 2 * apart <= room; i++) {
                double x = middle + (i + 1) / 2 * apart * (i % 2 == 0 ? -1 : 1);
                if (runs.stream().noneMatch(run -> run.over(x, y1, y2, apart - 1))) {
                    return x;
                }
            }
        }
        return middle;
    }

    /** As near to this height as the lines that pass there already allow. */
    private static double apart(List<Level> taken, int first, int last, double y) {
        for (double by : new double[]{0, -6, 6, -12}) {
            if (taken.stream().noneMatch(one -> one.first() <= last && first <= one.last()
                    && Math.abs(one.y() - y - by) < 5)) {
                return y + by;
            }
        }
        return y;
    }

    /** Where on a wall lines leave that go to these heights: near them, apart, and not over the ends that are there. */
    private static double[] places(Box box, int side, double[] wanted) {
        if (wanted.length == 0) {
            return wanted;
        }
        double top = box.y + 15;
        double bottom = Math.max(top, box.bottom() - 13);
        double[] ends = (side > 0 ? box.rights : box.lefts).stream().mapToDouble(box::at).sorted().toArray();
        List<Double> free = new ArrayList<>();
        for (double y = top; y <= bottom; y++) {
            double here = y;
            if (java.util.Arrays.stream(ends).noneMatch(end -> Math.abs(end - here) < BESIDE)) {
                free.add(y);
            }
        }
        double[] places = new double[wanted.length];
        if (free.isEmpty()) {
            java.util.Arrays.fill(places, (top + bottom) / 2);
            return places;
        }
        double step = Math.min(STEP, free.size() / (double) Math.max(1, wanted.length));
        double at = 0;
        for (int i = 0; i < wanted.length; i++) {
            double most = free.size() - 1 - (wanted.length - 1 - i) * step;
            double nearest = 0;
            for (int k = 1; k < free.size(); k++) {
                nearest = Math.abs(free.get(k) - wanted[i]) < Math.abs(free.get((int) nearest) - wanted[i]) ? k : nearest;
            }
            at = Math.max(0, Math.min(most, Math.max(i == 0 ? 0 : at + step, nearest)));
            // Level with where it goes, to the hair, when nothing is in the way.
            double y = free.get((int) at);
            places[i] = Math.abs(y - wanted[i]) < 1 && at == nearest ? wanted[i] : y;
        }
        return places;
    }

    /** How far out of its wall an end goes: a socket, the ring of a tunnel, or nothing. */
    private static double edge(String end) {
        return end == null ? 0 : pipe(end) ? 6.5 : MapSigns.SOCKET / 2;
    }

    static boolean pipe(String end) {
        return end.startsWith("if:");
    }

    private Strand strand(Wire wire, List<Level> taken) {
        int from = wire.from.column;
        int to = wire.to.column;
        double x1 = wire.out() > 0 ? wire.from.right() + edge(wire.tie.leaves())
                : wire.from.x - edge(wire.tie.leaves());
        double x2 = wire.in() < 0 ? wire.to.x - edge(wire.tie.end()) : wire.to.right() + edge(wire.tie.end());
        if (from == to) {
            double out = Math.max(x1, x2) + Math.min(34, 18 + Math.abs(wire.y2 - wire.y1) * 0.12)
                    + LOOP * Math.min(LOOPS, wire.around);
            if (from < at.count() - 1) {
                // It goes three quarters as far as what pulls it, and stays off the sockets of the next column.
                out = Math.min(out, (at.lefts[from + 1] - MapSigns.SOCKET / 2 - 5 - (x1 + x2) / 8) / 0.75);
            }
            return Strand.cubic(x1, wire.y1, out, wire.y1, out, wire.y2, x2, wire.y2);
        }
        if (Math.abs(from - to) == 1) {
            return across(x1, wire.y1, x2, wire.y2);
        }
        int first = Math.min(from, to) + 1;
        int last = Math.max(from, to) - 1;
        List<Box> all = List.copyOf(boxes.values());
        double comes = comes(wire);
        double lane = clear(all, wire.y1, comes, first, last);
        if (goes(all.stream().filter(box -> box.column >= first && box.column <= last).toList(), lane)) {
            return over(wire, x1, x2, wire.y1, List.of(new Level(first, last, lane)), taken);
        }
        // No height is free all the way: it goes over each column where it can.
        List<Level> ways = new ArrayList<>();
        double y = wire.y1;
        for (int column = from < to ? first : last; column >= first && column <= last; column += from < to ? 1 : -1) {
            y = clear(all, y, comes, column, column);
            ways.add(new Level(column, column, y));
        }
        return over(wire, x1, x2, wire.y1, ways, taken);
    }

    /** Over the columns between two servers, at these heights or as near to them as the lines already there allow. */
    private Strand over(Wire wire, double x1, double x2, double y1, List<Level> ways, List<Level> taken) {
        boolean rightwards = x2 > x1;
        Strand all = null;
        double x = x1;
        double y = y1;
        for (Level way : ways) {
            double lane = apart(taken, way.first(), way.last(), way.y());
            taken.add(new Level(way.first(), way.last(), lane));
            double in = rightwards ? at.lefts[way.first()] - 3 : at.right(way.last()) + 3;
            double out = rightwards ? at.right(way.last()) + 3 : at.lefts[way.first()] - 3;
            Strand next = Strand.join(across(x, y, in, lane), Strand.line(in, lane, out, lane));
            all = all == null ? next : Strand.join(all, next);
            x = out;
            y = lane;
        }
        return Strand.join(all, across(x, y, x2, wire.y2));
    }

    // What was decided

    Across at() {
        return at;
    }

    List<Box> boxes() {
        return List.copyOf(boxes.values());
    }

    Box box(String id) {
        return boxes.get(id);
    }

    List<Piece> pieces() {
        lines();
        return pieces;
    }

    List<Wire> wires() {
        lines();
        return wires;
    }

    /** The lines nobody sees until they ask for them. */
    List<Wire> quiets() {
        lines();
        return quiets;
    }

    /** The middle of each network's sign. */
    double sign(int net) {
        return signs[net];
    }

    /** The middle of this computer. */
    double pc() {
        return pc;
    }

    boolean chained() {
        return chained;
    }

    Stack stacked() {
        return stack;
    }

    double tall() {
        return tall;
    }

    static double clamp(double value, double least, double most) {
        return Math.max(least, Math.min(most, value));
    }
}
