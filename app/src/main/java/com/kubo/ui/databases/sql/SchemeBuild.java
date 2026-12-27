package com.kubo.ui.databases.sql;

import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.ui.databases.sql.SchemePlan.Cable;
import com.kubo.ui.databases.sql.SchemePlan.Card;
import com.kubo.ui.databases.sql.SchemePlan.Clasp;
import com.kubo.ui.databases.sql.SchemePlan.Pin;
import com.kubo.ui.databases.sql.SchemePlan.Side;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/** How the tables that are tied to others are placed, and by where the cables go. */
final class SchemeBuild {

    /** Beyond that many linked tables, those around the others are only a line tall. */
    private static final int MANY = 34;
    private static final double GAP = 66;
    private static final double MOST = 250;
    private static final double LEAST = 158;
    /** How far what hangs from a table is moved in. */
    private static final double IN = 24;
    private static final double PITCH = 8;
    /** How far a cable may go on the outer side, in tables. */
    private static final int FAR = 4;
    private static final double FAMILY = 28;
    /** How wide a letter is where the columns are written, and in the name. */
    private static final double LETTER = 6.05;
    private static final double STRONG = 6.6;

    /** All that leads from one table to another. */
    private record Call(int from, int to, List<Link> links) {
    }

    /** Where a cable is held on the edge of a table: by the columns it comes from, or by the table itself. */
    private static final class Plug {
        private final Spot at;
        private final Call out;
        private final List<Strand> strands = new ArrayList<>();
        private int line = -1;
        private int lines = 1;
        private double y;

        private Plug(Spot at, Call out) {
            this.at = at;
            this.out = out;
        }

        private double top() {
            return line < 0 ? at.y + 9 : at.line(line);
        }

        private double bottom() {
            if (out == null && at.tall > 0 && at.edge(at.right.contains(this)).size() == 1) {
                // Nothing else is held on that side: it may come in wherever that makes it straight.
                return at.y + at.tall - 9;
            }
            return line < 0 ? at.y + at.head - (at.head < SchemePlan.HEAD ? 9 : 10) : at.line(line + lines - 1);
        }

        private double middle() {
            return line < 0 ? at.y + at.head / 2 : (top() + at.line(line + lines - 1)) / 2;
        }

        private double near(double wanted) {
            return Math.max(top(), Math.min(bottom(), wanted));
        }
    }

    /** One cable, between the one in the middle and one around it, or between two of these. */
    private static final class Strand {
        private final Call call;
        private final Plug from;
        private final Plug to;
        /** The end in the middle; for those that go outside, the one it leads to. */
        private final Plug hub;
        private int lane;

        private Strand(Call call, Plug from, Plug to, Plug hub) {
            this.call = call;
            this.from = from;
            this.to = to;
            this.hub = hub;
            from.strands.add(this);
            to.strands.add(this);
        }

        private Plug other() {
            return hub == from ? to : from;
        }
    }

    private static final class Spot {
        private final int id;
        private final Table table;
        private final boolean middle;
        private final List<Plug> left = new ArrayList<>();
        private final List<Plug> right = new ArrayList<>();
        private final List<Pin> pins = new ArrayList<>();
        private final List<Clasp> clasps = new ArrayList<>();
        private double x;
        private double y;
        private double wide;
        private double tall;
        private double head;
        private int lines;

        private Spot(int id, Table table, boolean middle) {
            this.id = id;
            this.table = table;
            this.middle = middle;
        }

        private double line(int which) {
            return y + head + which * SchemePlan.LINK + SchemePlan.LINK / 2 - 1;
        }

        private List<Plug> edge(boolean right) {
            return right ? this.right : left;
        }
    }

    /** One in the middle with those on both sides of it, from top to bottom. */
    private static final class Family {
        private final int hub;
        private final List<List<Integer>> sides = List.of(new ArrayList<>(), new ArrayList<>());
        /** Those at the edge that are also tied to the hub above, or to the one below. */
        private final int[] first = {-1, -1};
        private final int[] last = {-1, -1};
        private boolean follows;

        private Family(int hub) {
            this.hub = hub;
        }
    }

    private final Scheme scheme;
    private final ToDoubleFunction<Table> drawn;
    private final List<Table> tables;
    private final Map<Long, Call> calls = new LinkedHashMap<>();
    private final Set<Call> shown = new HashSet<>();
    private final Kin kin;
    private final Spot[] spots;
    private final int[] tints;
    private final boolean dense;
    private final boolean both;
    private final List<Card> cards = new ArrayList<>();
    private final List<Cable> cables = new ArrayList<>();
    private final Map<String, Set<String>> ties = new LinkedHashMap<>();
    private double tall;

    SchemeBuild(Scheme scheme, double w, ToDoubleFunction<Table> drawn) {
        this.scheme = scheme;
        this.drawn = drawn;
        tables = scheme.tables();
        Map<Table, Integer> ids = new IdentityHashMap<>();
        for (int i = 0; i < tables.size(); i++) {
            ids.put(tables.get(i), i);
        }
        for (Table one : tables) {
            for (Link link : one.links()) {
                Integer to = ids.get(scheme.to(link));
                if (to != null && to != ids.get(one).intValue()) {
                    calls.computeIfAbsent(key(ids.get(one), to), its -> new Call(ids.get(one), to, new ArrayList<>())).links().add(link);
                    ties.computeIfAbsent(one.called(), its -> new LinkedHashSet<>()).add(tables.get(to).called());
                    ties.computeIfAbsent(tables.get(to).called(), its -> new LinkedHashSet<>()).add(one.called());
                }
            }
        }
        kin = Kin.of(tables.size(), calls.values().stream().map(one -> new int[]{one.from(), one.to(), one.links().size()}).toList());
        dense = ties.size() > MANY;
        both = w >= 3 * LEAST + 2 * GAP;
        spots = new Spot[tables.size()];
        tints = new int[tables.size()];
        Arrays.fill(tints, -1);
        List<List<Family>> bays = bays(w);
        double each = (w - (bays.size() - 1) * 70) / Math.max(1, bays.size());
        for (int i = 0; i < bays.size(); i++) {
            bay(bays.get(i), i * (each + 70), each);
        }
        finish(bays);
    }

    List<Card> cards() {
        return cards;
    }

    List<Cable> cables() {
        return cables;
    }

    double tall() {
        return tall;
    }

    Map<String, Set<String>> ties() {
        return ties;
    }

    private static long key(int from, int to) {
        return (long) from << 32 | to;
    }

    private Call call(int from, int to) {
        return calls.get(key(from, to));
    }

    // Who stands where

    /** All of it in one, or in two next to one another where there is room for that. */
    private List<List<Family>> bays(double w) {
        List<Family> all = new ArrayList<>();
        for (List<Integer> island : kin.islands()) {
            for (int i = 0; i < island.size(); i++) {
                Family one = new Family(island.get(i));
                one.follows = i > 0;
                all.add(one);
            }
        }
        List<List<Family>> bays = new ArrayList<>();
        if (w < 2 * (3 * 200 + 2 * GAP) + 70 || all.size() < 2) {
            if (!all.isEmpty()) {
                bays.add(all);
            }
            return bays;
        }
        double sum = all.stream().mapToDouble(this::about).sum();
        double so = 0;
        int cut = 1;
        for (int i = 0; i < all.size() - 1; i++) {
            so += about(all.get(i));
            cut = i + 1;
            if (so >= sum / 2) {
                break;
            }
        }
        all.get(cut).follows = false;
        bays.add(new ArrayList<>(all.subList(0, cut)));
        bays.add(new ArrayList<>(all.subList(cut, all.size())));
        return bays;
    }

    /** About how tall a family is. */
    private double about(Family one) {
        return Math.max(60, kin.under().get(one.hub).stream().mapToDouble(this::about).sum() / 2) + FAMILY;
    }

    private double about(int one) {
        Table table = tables.get(one);
        double own = dense ? SchemePlan.SMALL : SchemePlan.HEAD + table.links().size() * SchemePlan.LINK + drawn.applyAsDouble(table);
        return own + SchemePlan.BETWEEN + kin.under().get(one).stream().mapToDouble(this::about).sum();
    }

    private void bay(List<Family> families, double x, double w) {
        // One around a hub that is also tied to the next one stands between both: one on each side at most, or they would cross.
        for (int f = 0; f + 1 < families.size(); f++) {
            Family above = families.get(f);
            Family below = families.get(f + 1);
            if (!below.follows) {
                continue;
            }
            Set<Integer> taken = new HashSet<>(List.of(above.first[0], above.first[1]));
            List<int[]> some = new ArrayList<>();
            kin.under().get(above.hub).stream().filter(one -> kin.tied(one, below.hub) && !taken.contains(one)).forEach(one ->
                    some.add(new int[]{one, 1}));
            kin.under().get(below.hub).stream().filter(one -> kin.tied(one, above.hub)).forEach(one -> some.add(new int[]{one, 0}));
            some.sort(Comparator.comparingInt((int[] one) -> kin.near().get(one[0]).get(one[1] == 1 ? below.hub : above.hub)).reversed());
            for (int i = 0; i < Math.min(some.size(), both ? 2 : 1); i++) {
                int side = both ? (f + i + 1) % 2 : 1;
                if (some.get(i)[1] == 1) {
                    above.last[side] = some.get(i)[0];
                } else {
                    below.first[side] = some.get(i)[0];
                }
            }
        }
        families.forEach(this::sides);
        // The cables first: what is written on a table is what has none.
        for (int side = 0; side < 2; side++) {
            for (int f = 0; f < families.size(); f++) {
                Family one = families.get(f);
                for (int each : one.sides.get(side)) {
                    if (each == one.first[side]) {
                        tie(each, families.get(f - 1).hub, side == 1);
                    }
                    tie(each, one.hub, side == 1);
                    if (each == one.last[side]) {
                        tie(each, families.get(f + 1).hub, side == 1);
                    }
                }
            }
        }
        List<List<Strand>> outer = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            int its = side;
            outer.add(outside(families.stream().flatMap(one -> one.sides.get(its).stream()).toList(), side == 1));
        }
        for (int f = 0; f + 1 < families.size(); f++) {
            if (families.get(f + 1).follows) {
                spine(families.get(f).hub, families.get(f + 1).hub, true);
            }
        }
        double[] margin = {margin(outer.get(0)), margin(outer.get(1))};
        double room = w - margin[0] - margin[1];
        double wide = Math.floor(both ? Math.min(MOST, (room - 2 * GAP) / 3) : Math.min(MOST, (room - GAP) / 2));
        double gap = Math.floor(both ? Math.min(130, (room - 3 * wide) / 2) : Math.min(130, room - 2 * wide));
        // With nothing on the left of any of them, they start at the left.
        int middle = both && families.stream().anyMatch(one -> !one.sides.get(0).isEmpty()) ? 1 : 0;
        double[] columns = {x + margin[0], x + margin[0] + middle * (wide + gap), x + margin[0] + (middle + 1) * (wide + gap)};
        double y = 0;
        for (Family one : families) {
            y = place(one, columns, wide, y) + FAMILY;
        }
        tall = Math.max(tall, y - FAMILY);
        for (int side = 0; side < 2; side++) {
            boolean right = side == 1;
            List<Strand> gutter = new ArrayList<>();
            for (Family one : families) {
                spot(one.hub).edge(right).forEach(plug -> gutter.addAll(plug.strands));
            }
            hold(gutter);
            int lanes = lanes(gutter, false);
            route(gutter, right, columns[1] + (right ? wide : 0), Math.min(PITCH, (gap - 28) / Math.max(1, lanes)), wide + gap);
            hold(outer.get(side));
            lanes(outer.get(side), true);
            around(outer.get(side), right);
        }
        for (int f = 0; f + 1 < families.size(); f++) {
            if (families.get(f + 1).follows) {
                spine(families.get(f).hub, families.get(f + 1).hub, false);
            }
        }
        families.forEach(one -> one.sides.forEach(side -> side.forEach(this::hung)));
    }

    /** Which of those around a hub stand on its left, and which on its right. */
    private void sides(Family its) {
        List<Integer> around = kin.under().get(its.hub);
        // Those that are tied to one another stay together.
        List<List<Integer>> groups = new ArrayList<>();
        Set<Integer> done = new HashSet<>();
        for (int one : around) {
            if (done.add(one)) {
                List<Integer> group = new ArrayList<>(List.of(one));
                for (int i = 0; i < group.size() && group.size() < 6; i++) {
                    for (int other : around) {
                        if (kin.tied(group.get(i), other) && done.add(other)) {
                            group.add(other);
                        }
                    }
                }
                groups.add(group);
            }
        }
        double[] load = new double[2];
        List<List<Integer>> free = new ArrayList<>();
        List<List<List<Integer>>> kept = List.of(new ArrayList<>(), new ArrayList<>());
        for (List<Integer> group : groups) {
            int side = side(its, group);
            if (side < 0) {
                free.add(group);
            } else {
                kept.get(side).add(group);
                load[side] += group.stream().mapToDouble(this::about).sum();
            }
        }
        free.sort(Comparator.comparingDouble((List<Integer> group) -> group.stream().mapToDouble(this::about).sum()).reversed());
        for (List<Integer> group : free) {
            int side = !both || load[1] < load[0] || load[1] == load[0] && call(group.get(0), its.hub) != null ? 1 : 0;
            kept.get(side).add(group);
            load[side] += group.stream().mapToDouble(this::about).sum();
        }
        for (int side = 0; side < 2; side++) {
            int first = its.first[side];
            int last = its.last[side];
            List<List<Integer>> all = kept.get(side);
            // Those that call come first, so that what comes in is held in one place.
            all.sort(Comparator.comparingInt((List<Integer> group) -> group.contains(first) ? 0 : group.contains(last) ? 3
                    : call(group.get(0), its.hub) != null ? 1 : 2));
            List<Integer> line = its.sides.get(side);
            all.forEach(line::addAll);
            for (int other = 0; other < 2; other++) {
                // The two that are at the edges may be tied to one another: each goes to its own side all the same.
                if (other != side) {
                    line.remove((Integer) its.first[other]);
                    line.remove((Integer) its.last[other]);
                }
            }
            if (first >= 0) {
                line.remove((Integer) first);
                line.add(0, first);
            }
            if (last >= 0) {
                line.remove((Integer) last);
                line.add(last);
            }
        }
    }

    private static int side(Family its, List<Integer> group) {
        for (int side = 0; side < 2; side++) {
            if (group.contains(its.first[side]) || group.contains(its.last[side])) {
                return side;
            }
        }
        return -1;
    }

    // What is held where

    private Spot spot(int id) {
        if (spots[id] == null) {
            spots[id] = new Spot(id, tables.get(id), kin.islands().stream().anyMatch(one -> one.contains(id)));
        }
        return spots[id];
    }

    private Plug plug(List<Plug> edge, Spot at, Call out) {
        if (out == null && !edge.isEmpty() && edge.get(edge.size() - 1).out == null) {
            return edge.get(edge.size() - 1);
        }
        Plug its = new Plug(at, out);
        edge.add(its);
        return its;
    }

    /** Between one in the middle and one that is on its left or its right. */
    private void tie(int one, int hub, boolean right) {
        Spot around = spot(one);
        Spot middle = spot(hub);
        Call out = call(hub, one);
        if (out != null) {
            shown.add(out);
            Plug from = plug(middle.edge(right), middle, out);
            new Strand(out, from, plug(around.edge(!right), around, null), from);
        }
        Call in = call(one, hub);
        if (in != null) {
            shown.add(in);
            Plug to = plug(middle.edge(right), middle, null);
            new Strand(in, plug(around.edge(!right), around, in), to, to);
        }
    }

    /** Between two of the same side, by the outside, as long as none of these cables crosses another. */
    private List<Strand> outside(List<Integer> line, boolean right) {
        List<int[]> some = new ArrayList<>();
        for (int i = 0; i < line.size(); i++) {
            for (int j = 0; j < line.size(); j++) {
                Call call = i == j || Math.abs(i - j) > FAR ? null : call(line.get(i), line.get(j));
                if (call != null && !shown.contains(call)) {
                    some.add(new int[]{i, j});
                }
            }
        }
        some.sort(Comparator.comparingInt((int[] one) -> Math.abs(one[0] - one[1])));
        List<int[]> kept = new ArrayList<>();
        for (int[] one : some) {
            int top = Math.min(one[0], one[1]);
            int end = Math.max(one[0], one[1]);
            boolean clear = kept.stream().noneMatch(its -> {
                int from = Math.min(its[0], its[1]);
                int to = Math.max(its[0], its[1]);
                return top < from && from < end && end < to || from < top && top < to && to < end || from == top && to == end;
            });
            long over = kept.stream().filter(its -> Math.min(its[0], its[1]) >= top && Math.max(its[0], its[1]) <= end).count();
            if (clear && over < 3) {
                kept.add(one);
                shown.add(call(line.get(one[0]), line.get(one[1])));
            }
        }
        // On each, from top to bottom: those that go up, the nearest first, then those that go down, the furthest first.
        Map<int[], Plug[]> plugs = new IdentityHashMap<>();
        kept.forEach(one -> plugs.put(one, new Plug[2]));
        for (int i = 0; i < line.size(); i++) {
            int at = i;
            Spot spot = spot(line.get(i));
            kept.stream().filter(one -> one[0] == at || one[1] == at).sorted(Comparator.comparingInt((int[] one) -> {
                int other = one[0] == at ? one[1] : one[0];
                return other < at ? at - other : 1_000 - (other - at);
            })).forEach(one -> plugs.get(one)[one[0] == at ? 0 : 1] = plug(spot.edge(right), spot, one[0] == at ? call(line.get(one[0]),
                    line.get(one[1])) : null));
        }
        return new ArrayList<>(kept.stream().map(one -> new Strand(call(line.get(one[0]), line.get(one[1])), plugs.get(one)[0], plugs.get(one)[1],
                plugs.get(one)[1])).toList());
    }

    private static double margin(List<Strand> outer) {
        if (outer.isEmpty()) {
            return 0;
        }
        return 14 + PITCH * Math.min(3, outer.size());
    }

    // What is written on each, and how tall that makes it

    private List<String> words(Call call, double wide) {
        List<String> all = new ArrayList<>();
        call.links().forEach(link -> all.addAll(pieces(String.join(", ", link.from()), (int) ((wide - 22) / LETTER))));
        return all;
    }

    /** A name that is too long goes on on the next line, from a place where it may be cut. */
    static List<String> pieces(String words, int most) {
        List<String> all = new ArrayList<>();
        String rest = words;
        while (rest.length() > Math.max(8, most)) {
            int at = -1;
            for (int i = Math.max(8, most) - 1; i > 3 && at < 0; i--) {
                at = ". _,".indexOf(rest.charAt(i)) >= 0 ? i + 1 : -1;
            }
            at = at < 0 ? Math.max(8, most) : at;
            all.add(rest.substring(0, at));
            rest = "  " + rest.substring(at).strip();
        }
        all.add(rest);
        return all;
    }

    private void fill(Spot its, double wide) {
        its.wide = wide;
        its.head = dense && !its.middle ? SchemePlan.SMALL : SchemePlan.HEAD;
        List<List<List<String>>> both = List.of(new ArrayList<>(), new ArrayList<>());
        int[] many = new int[2];
        for (int side = 0; side < 2; side++) {
            List<Plug> edge = its.edge(side == 1);
            for (int i = 0; i < edge.size(); i++) {
                Plug plug = edge.get(i);
                List<String> words = plug.out == null ? List.of("") : words(plug.out, wide);
                boolean beside = plug.out != null && its.head < SchemePlan.HEAD && i == 0 && words.size() == 1
                        && its.left.size() + its.right.size() == 1
                        && 9 + its.table.called().length() * STRONG + 14 + words.get(0).length() * LETTER + 10 <= wide;
                if (i == 0 && plug.out == null || beside) {
                    if (beside) {
                        its.pins.add(new Pin(words.get(0), null, plug.out.to(), Side.RIGHT, -1));
                    }
                    both.get(side).add(List.of());
                    continue;
                }
                plug.line = many[side];
                plug.lines = words.size();
                many[side] += words.size();
                both.get(side).add(words);
            }
        }
        // What leaves by the left and what leaves by the right share their lines when there is room for both.
        List<String> left = both.get(0).stream().flatMap(List::stream).toList();
        List<String> right = both.get(1).stream().flatMap(List::stream).toList();
        boolean share = true;
        for (int i = 0; i < Math.min(left.size(), right.size()); i++) {
            share &= (left.get(i).length() + right.get(i).length() + 3) * LETTER + 22 <= wide;
        }
        int line = 0;
        for (Call call : drawnFrom(its.id, true)) {
            line = written(its, call, wide, line, false);
        }
        int[] from = {line, share ? line : line + left.size()};
        for (int side = 0; side < 2; side++) {
            List<Plug> edge = its.edge(side == 1);
            for (int i = 0; i < edge.size(); i++) {
                Plug plug = edge.get(i);
                if (plug.line < 0) {
                    continue;
                }
                plug.line += from[side];
                if (plug.out == null) {
                    continue;
                }
                List<String> words = both.get(side).get(i);
                Side its0 = side == 1 ? Side.RIGHT : Side.LEFT;
                for (int j = 0; j < words.size(); j++) {
                    its.pins.add(new Pin(words.get(j), null, plug.out.to(), its0, plug.line + j));
                }
                its.clasps.add(new Clasp(plug.out.to(), its0, plug.line, plug.line + words.size() - 1));
            }
        }
        line = share ? line + Math.max(left.size(), right.size()) : line + left.size() + right.size();
        for (int one : kin.under().get(its.id)) {
            Call call = its.middle ? null : call(its.id, one);
            if (call != null && shown.contains(call)) {
                line = written(its, call, wide, line, false);
            }
        }
        for (Call call : calls.values()) {
            if (call.from() == its.id && !shown.contains(call)) {
                line = written(its, call, wide, line, true);
            }
        }
        for (Link link : its.table.links()) {
            if (scheme.to(link) == its.table && (!dense || its.middle)) {
                for (String words : pieces(String.join(", ", link.from()), (int) ((wide - 40) / LETTER))) {
                    its.pins.add(new Pin(words, its.table, -1, Side.NONE, line++));
                }
            }
        }
        for (Call call : drawnFrom(its.id, false)) {
            line = written(its, call, wide, line, false);
        }
        its.lines = line;
        its.tall = its.head + (line == 0 ? 0 : line * SchemePlan.LINK + 4) + (dense ? 0 : drawn.applyAsDouble(its.table));
    }

    /** What leads to the hub above, or to the one below. */
    private List<Call> drawnFrom(int id, boolean up) {
        return spines.stream().filter(one -> one.call().from() == id && one.up() == up).map(Spine::call).toList();
    }

    private int written(Spot its, Call call, double wide, int line, boolean named) {
        Table to = named ? tables.get(call.to()) : null;
        List<String> words = words(call, wide);
        int name = named ? to.called().length() + 2 : 0;
        if (named && words.size() == 1 && (words.get(0).length() + 2 + name) * LETTER + 20 <= wide) {
            its.pins.add(new Pin(words.get(0), to, call.to(), Side.NONE, line));
            return line + 1;
        }
        if (named && dense && !its.middle) {
            // Where it leads is what counts there; the columns are in the table.
            words = List.of();
        }
        int at = line;
        if (named) {
            its.pins.add(new Pin("", to, call.to(), Side.NONE, at++));
        }
        for (String one : words) {
            its.pins.add(new Pin(named ? "  " + one : one, null, call.to(), Side.NONE, at++));
        }
        return at;
    }

    // Where each stands

    private double place(Family its, double[] columns, double wide, double top) {
        Spot hub = spot(its.hub);
        fill(hub, wide);
        hub.x = columns[1];
        double[] high = new double[2];
        for (int side = 0; side < 2; side++) {
            double y = 0;
            for (int one : its.sides.get(side)) {
                y = stack(one, columns[side * 2], wide, y) + SchemePlan.BETWEEN;
            }
            high[side] = Math.max(0, y - SchemePlan.BETWEEN);
        }
        double all = Math.max(hub.tall, Math.max(high[0], high[1]));
        hub.y = top + Math.round((all - hub.tall) / 2);
        double[] at = {top + (all - high[0]) / 2, top + (all - high[1]) / 2};
        for (int side = 0; side < 2; side++) {
            for (int one : its.sides.get(side)) {
                move(one, Math.round(at[side]));
            }
        }
        for (int turn = 0; turn < 3; turn++) {
            for (int side = 0; side < 2; side++) {
                double by = off(hub, side);
                double now = Math.round(Math.max(top, Math.min(top + all - high[side], at[side] + by)));
                for (int one : its.sides.get(side)) {
                    move(one, now - Math.round(at[side]));
                }
                at[side] = now;
            }
            double by = -(off(hub, 0) * its.sides.get(0).size() + off(hub, 1) * its.sides.get(1).size())
                    / Math.max(1, its.sides.get(0).size() + its.sides.get(1).size());
            hub.y = Math.round(Math.max(top, Math.min(top + all - hub.tall, hub.y + by)));
        }
        return top + all;
    }

    /** By how much those of a side are too high for what holds them in the middle. */
    private double off(Spot hub, int side) {
        return hub.edge(side == 1).stream().flatMap(one -> one.strands.stream()).filter(one -> kin.under().get(hub.id).contains(one.other().at.id))
                .mapToDouble(one -> one.hub.near(one.other().middle()) - one.other().near(one.hub.middle())).average().orElse(0);
    }

    private double stack(int one, double x, double wide, double y) {
        Spot its = spot(one);
        its.x = x;
        its.y = y;
        hang(one);
        fill(its, wide);
        double end = y + its.tall;
        for (int each : kin.under().get(one)) {
            end = stack(each, x + IN, wide - IN, end + SchemePlan.BETWEEN);
        }
        return end;
    }

    private void move(int one, double by) {
        spot(one).y += by;
        kin.under().get(one).forEach(each -> move(each, by));
    }

    /** What hangs from it: those that lead to it first. */
    private void hang(int one) {
        List<Integer> under = kin.under().get(one);
        under.sort(Comparator.comparingInt((Integer each) -> call(each, one) != null ? 0 : 1).thenComparing(Comparator.naturalOrder()));
        for (int each : under) {
            Call in = call(each, one);
            Call out = in != null ? in : call(one, each);
            shown.add(out);
            Spot its = spot(each);
            plug(its.left, its, in);
        }
    }

    // By where the cables go

    private record Spine(Call call, boolean up) {
    }

    private final List<Spine> spines = new ArrayList<>();

    private void spine(int above, int below, boolean only) {
        Call down = call(above, below);
        Call up = call(below, above);
        if (only) {
            if (down != null) {
                shown.add(down);
                spines.add(new Spine(down, false));
            }
            if (up != null) {
                shown.add(up);
                spines.add(new Spine(up, true));
            }
            return;
        }
        Spot one = spot(above);
        Spot other = spot(below);
        double x = one.x + Math.floor(one.wide / 2);
        double by = down != null && up != null ? 8 : 0;
        if (down != null) {
            cable(down, x - by, one.y + one.tall, x - by, other.y - 2);
        }
        if (up != null) {
            cable(up, x + by, other.y, x + by, one.y + one.tall + 2);
        }
    }

    /** At which height each is held: the same at both ends wherever that can be. */
    private static void hold(List<Strand> strands) {
        Set<Plug> plugs = new LinkedHashSet<>();
        strands.forEach(one -> plugs.addAll(List.of(one.from, one.to)));
        plugs.forEach(one -> one.y = one.middle());
        for (Plug one : plugs) {
            if (one.strands.size() > 1) {
                one.y = Math.round(one.near(one.strands.stream().mapToDouble(its -> (its.from == one ? its.to : its.from).middle()).average()
                        .orElse(0)));
            }
        }
        for (Strand one : strands) {
            boolean from = one.from.strands.size() == 1;
            boolean to = one.to.strands.size() == 1;
            if (from && to) {
                double top = Math.max(one.from.top(), one.to.top());
                double bottom = Math.min(one.from.bottom(), one.to.bottom());
                double same = Math.round(Math.max(top, Math.min(bottom, (one.from.middle() + one.to.middle()) / 2)));
                one.from.y = Math.round(top <= bottom ? same : one.from.near(one.to.middle()));
                one.to.y = Math.round(top <= bottom ? same : one.to.near(one.from.middle()));
            } else if (from) {
                one.from.y = Math.round(one.from.near(one.to.y));
            } else if (to) {
                one.to.y = Math.round(one.to.near(one.from.y));
            }
        }
    }

    /** Which goes nearer to the middle, and which goes round it, so that they do not cross. Gives back how many go side by side. */
    private static int lanes(List<Strand> strands, boolean outside) {
        Map<Plug, List<Strand>> held = new LinkedHashMap<>();
        strands.stream().filter(one -> outside || one.from.y != one.to.y)
                .forEach(one -> held.computeIfAbsent(one.hub, its -> new ArrayList<>()).add(one));
        List<Plug> all = new ArrayList<>(held.keySet());
        int many = all.size();
        double[][] span = new double[many][];
        for (int i = 0; i < many; i++) {
            Plug one = all.get(i);
            double low = held.get(one).stream().mapToDouble(its -> its.other().y).min().orElse(one.y);
            double high = held.get(one).stream().mapToDouble(its -> its.other().y).max().orElse(one.y);
            span[i] = new double[]{Math.min(low, one.y), Math.max(high, one.y)};
        }
        boolean[][] inner = new boolean[many][many];
        for (int i = 0; i < many; i++) {
            for (int j = i + 1; j < many; j++) {
                if (Math.max(span[i][0], span[j][0]) > Math.min(span[i][1], span[j][1])) {
                    continue;
                }
                boolean near;
                if (outside) {
                    near = span[i][1] - span[i][0] < span[j][1] - span[j][0];
                } else {
                    near = clear(held.get(all.get(i)), span[i], all.get(i), held.get(all.get(j)), span[j], all.get(j));
                }
                inner[near ? i : j][near ? j : i] = true;
            }
        }
        // Two that nearly touch would look like one: they go side by side too, whichever is the inner one.
        for (int i = 0; i < many; i++) {
            for (int j = i + 1; j < many; j++) {
                double apart = Math.max(span[i][0], span[j][0]) - Math.min(span[i][1], span[j][1]);
                if (apart > 0 && apart <= PITCH) {
                    boolean near = !leads(inner, j, i, new boolean[many]);
                    inner[near ? i : j][near ? j : i] = true;
                }
            }
        }
        int[] lane = new int[many];
        int most = 0;
        boolean moved = true;
        for (int turn = 0; turn < many && moved; turn++) {
            moved = false;
            for (int i = 0; i < many; i++) {
                for (int j = 0; j < many; j++) {
                    if (inner[i][j] && lane[j] <= lane[i]) {
                        lane[j] = lane[i] + 1;
                        moved = true;
                    }
                }
            }
        }
        for (int i = 0; i < many; i++) {
            int its = lane[i];
            held.get(all.get(i)).forEach(one -> one.lane = its);
            most = Math.max(most, its + 1);
        }
        return most;
    }

    private static boolean leads(boolean[][] inner, int from, int to, boolean[] seen) {
        if (from == to) {
            return true;
        }
        seen[from] = true;
        for (int next = 0; next < inner.length; next++) {
            if (inner[from][next] && !seen[next] && leads(inner, next, to, seen)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the first may be nearer to the middle than the second. */
    private static boolean clear(List<Strand> one, double[] its, Plug at, List<Strand> other, double[] span, Plug held) {
        return one.stream().noneMatch(each -> each.other().y >= span[0] && each.other().y <= span[1]) && !(held.y >= its[0] && held.y <= its[1]);
    }

    private void route(List<Strand> strands, boolean right, double edge, double pitch, double across) {
        int way = right ? 1 : -1;
        for (Strand one : strands) {
            double hub = edge;
            double far = right ? one.other().at.x : one.other().at.x + one.other().at.wide;
            double lane = Math.round(edge + way * (14 + one.lane * pitch)) + 0.5;
            boolean in = one.hub == one.to;
            double start = in ? far : hub;
            double end = in ? hub + way * 2 : far - way * 2;
            if (one.from.y == one.to.y) {
                cable(one.call, start, one.from.y + 0.5, end, one.to.y + 0.5);
            } else {
                cable(one.call, start, one.from.y + 0.5, lane, one.from.y + 0.5, lane, one.to.y + 0.5, end, one.to.y + 0.5);
            }
        }
    }

    private void around(List<Strand> strands, boolean right) {
        int way = right ? 1 : -1;
        for (Strand one : strands) {
            double edge = one.from.at.x + (right ? one.from.at.wide : 0);
            double lane = Math.round(edge + way * (14 + one.lane * PITCH)) + 0.5;
            cable(one.call, edge, one.from.y + 0.5, lane, one.from.y + 0.5, lane, one.to.y + 0.5, edge + way * 2, one.to.y + 0.5);
        }
    }

    /** From a table to what hangs from it. */
    private void hung(int one) {
        Spot its = spot(one);
        double bottom = its.y + its.tall;
        List<Integer> under = kin.under().get(one);
        int next = under.stream().anyMatch(each -> call(each, one) != null) ? 1 : 0;
        for (int each : under) {
            Spot at = spot(each);
            Plug plug = at.left.get(0);
            double y = Math.round(plug.line < 0 ? at.y + 13 : plug.top()) + 0.5;
            Call in = call(each, one);
            double lane = its.x + IN - 6.5 - 5 * (in != null ? 0 : next++);
            if (in != null) {
                cable(in, at.x, y, lane, y, lane, bottom + 2);
            } else {
                cable(call(one, each), lane, bottom, lane, y, at.x - 2, y);
            }
            hung(each);
        }
    }

    private final List<Map.Entry<Call, double[]>> ways = new ArrayList<>();

    private void cable(Call call, double... points) {
        ways.add(Map.entry(call, points));
    }

    /** Each one something leads to has its colour: those next to one another never have the same. */
    private void finish(List<List<Family>> bays) {
        int next = 0;
        Set<Integer> called = new HashSet<>();
        calls.values().forEach(one -> called.add(one.to()));
        List<Integer> order = new ArrayList<>();
        for (List<Family> bay : bays) {
            for (Family one : bay) {
                order.add(one.hub);
                one.sides.forEach(side -> side.forEach(each -> order(each, order)));
            }
        }
        for (int one : order) {
            if (called.contains(one)) {
                tints[one] = next++;
            }
        }
        for (int one : order) {
            Spot its = spots[one];
            cards.add(new Card(its.table, its.x, its.y, its.wide, its.tall, its.head, its.pins.stream().map(pin -> new Pin(pin.words(), pin.to(),
                    pin.tint() < 0 ? -1 : tints[pin.tint()], pin.side(), pin.line())).toList(), its.clasps.stream().map(clasp ->
                    new Clasp(tints[clasp.tint()], clasp.side(), clasp.first(), clasp.last())).toList(), its.lines, tints[one]));
        }
        ways.forEach(way -> cables.add(new Cable(tables.get(way.getKey().from()), tables.get(way.getKey().to()), way.getValue(),
                tints[way.getKey().to()])));
    }

    private void order(int one, List<Integer> all) {
        all.add(one);
        kin.under().get(one).forEach(each -> order(each, all));
    }
}
