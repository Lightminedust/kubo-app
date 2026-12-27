package com.kubo.ui.network;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where each thing of the connections' picture stands. On the left who comes from outside, each address with a line to
 * the port it is on; on the right the server, with those ports in its wall and who calls whom inside it, as on the
 * network map; under who comes, what the server calls outside. Everything is in pixels, from the top of the picture.
 */
final class ConnectionsPlan {

    /** @param right whether these lines are what nobody comes to from outside */
    record Group(boolean right, List<Inside.Row> rows) {

        Group {
            rows = List.copyOf(rows);
        }
    }

    /**
     * A row of words for somebody who comes. Those off the internet are given first, and each kind in the order of the
     * lines they are on.
     *
     * @param group the group of the line it is on
     * @param line  its place there
     */
    record Comer(boolean far, int group, int line) {
    }

    /**
     * The calls between the lines.
     *
     * @param links the calls, by group and line
     * @param hues  the colour of each
     * @param outs  how many things are called outside, for each kind of place
     */
    record Calls(List<ServerLines.Link> links, List<?> hues, List<Integer> outs) {

        static final Calls NONE = new Calls(List.of(), List.of(), List.of());
    }

    /**
     * What is called at one kind of place: a cabinet outside, with a line for each port.
     *
     * @param rows the middle of each, which is where the calls to it leave the server too
     */
    record Abroad(double top, double bottom, double[] rows) {

        private Abroad moved(double by) {
            return new Abroad(top + by, bottom + by, Arrays.stream(rows).map(y -> y + by).toArray());
        }
    }

    /**
     * Where each thing stands across.
     *
     * @param from   the middle of the Earth, and of what else people come from
     * @param list   where the words of those who come start
     * @param abroad the wall of what is called outside, which its ports are in
     * @param left   how far to the left it can go
     * @param inside where everything is in the server
     */
    record Columns(double from, double list, double abroad, double left, Across inside) {

        /**
         * @param origins how wide the words are under what people come from
         * @param comers  how wide the longest words of those who come are, 0 when nobody does
         * @param outs    how wide the longest of what is called outside are, 0 when nothing is
         */
        static Columns of(double w, Across.Need two, Across.Need one, double origins, double comers, double outs) {
            double left = 8;
            double from = left + Math.max(4 + GLOBE, origins / 2);
            double list = from + GLOBE + 26;
            double least = left + SOCKET / 2;
            if (comers > 0) {
                least = Math.max(least, list + comers + AFTER + REACH + SOCKET / 2);
            }
            if (outs > 0) {
                least = Math.max(least, left + outs + 18 + SOCKET + APART);
            }
            double right = w - left;
            Across inside = Across.two(two, least, right, w);
            if (inside == null) {
                inside = Across.one(one, least, right, w);
            }
            if (comers == 0 && outs == 0) {
                // Nothing outside: the server is in the middle.
                inside = inside.moved((left - (inside.side() - SOCKET / 2)) / 2);
            }
            double side = inside.side();
            return new Columns(from, list, side - SOCKET / 2 - Math.max(APART, Math.min(100, (side - left) * 0.2)),
                    left, inside);
        }

        double side() {
            return inside.side();
        }

        /** Where a line from outside is plugged in the server. */
        double plug() {
            return side() - SOCKET / 2;
        }

        /** Where the lines from the Earth part from one another. */
        private double stem() {
            return from + GLOBE + 9;
        }
    }

    /** How large the Earth is, from its middle: at its best, and when there is no room to spare. */
    static final double GLOBE = 32;
    private static final double SMALLER = 25;
    /** From one address to the next. */
    static final double STEP = 19;
    /** From the end of an address to where its line starts. */
    static final double AFTER = 9;
    private static final double SOCKET = MapSigns.SOCKET;
    /** The least a line from an address to a port needs to be seen, and one from the server to what it calls. */
    private static final double REACH = 40;
    private static final double APART = 44;
    /** From one thing called outside to the next. */
    private static final double OUT = 25;
    /** From the loosest to the tightest: what each line has over what it needs, and what is between two groups. */
    private static final double[][] LOOSE = {{4, 18}, {2, 14}, {0, 12}, {-2, 8}, {-3, 5}};
    /** From the edge of the server to its first line, and under its last one. */
    private static final double INSIDE = 18;
    private static final double BOTTOM = 10;
    private static final double MARGIN = 6;

    private final Columns at;
    private final double[][] lines;
    private final double[] comers;
    private final Inside inside;
    private List<Abroad> abroad = List.of();
    private double bottom;
    private double top;
    private double globe = GLOBE;
    private double globeY = Double.NaN;
    private double nearY = Double.NaN;
    private double tall;

    /**
     * @param calls who calls whom, in the order of the groups
     * @param words how many lines of words there are under the Earth
     * @param h     the room there is, or 0 to take what the picture needs at its most comfortable
     */
    ConnectionsPlan(Columns at, List<Group> groups, Calls calls, List<Comer> who, int words, double h) {
        this.at = at;
        this.lines = new double[groups.size()][];
        this.comers = new double[who.size()];
        for (double[] loose : LOOSE) {
            globe = loose[0] < 0 ? SMALLER : GLOBE;
            place(groups, calls, who, words, loose);
            if (h <= 0 || tall <= h) {
                break;
            }
        }
        move(Math.max(0, (h - tall) / 2));
        List<Inside.Group> placed = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            placed.add(new Inside.Group(groups.get(i).right(), lines[i][0] - 20, 0, lines[i], groups.get(i).rows()));
        }
        this.inside = new Inside(at.inside(), placed, calls.links(), calls.hues(), abroad.stream()
                .flatMapToDouble(one -> Arrays.stream(one.rows())).toArray(), at.abroad() + SOCKET / 2);
    }

    /**
     * Where everything stands across, for these lines and the calls between them.
     *
     * @param left  the longest name of the left column
     * @param inner the longest of the right one
     * @param chip  the widest port there
     */
    static Columns columns(double w, List<Group> groups, Calls calls, double origins, double comers, double outs,
                           double left, double inner, double chip) {
        List<Inside.Group> all = groups.stream().map(group -> new Inside.Group(group.right(), 0, 0, new double[0],
                group.rows())).toList();
        int out = calls.outs().stream().mapToInt(Integer::intValue).sum();
        return Columns.of(w, Inside.need(all, calls.links(), calls.hues(), out, true, left, inner, inner, chip),
                Inside.need(all, calls.links(), calls.hues(), out, false, left, inner, inner, chip), origins, comers,
                outs);
    }

    private void place(List<Group> groups, Calls calls, List<Comer> who, int words, double[] loose) {
        double[] y = {INSIDE, INSIDE};
        for (int i = 0; i < lines.length; i++) {
            Group group = groups.get(i);
            int column = at.inside().two() && group.right() ? 1 : 0;
            y[column] += y[column] > INSIDE ? loose[1] : 0;
            lines[i] = new double[group.rows().size()];
            for (int j = 0; j < lines[i].length; j++) {
                double needed = group.rows().get(j).tall() + loose[0];
                lines[i][j] = y[column] + needed / 2;
                y[column] += needed;
            }
        }
        top = 0;
        bottom = Math.max(Math.max(y[0], y[1]) + BOTTOM, 44);
        double low = come(who, words, loose[1]);
        boolean across = calls.links().stream().anyMatch(link -> link.out() >= 0
                && groups.get(link.from().group()).right());
        abroad = abroad(calls.outs(), Math.max(low + Math.min(14, loose[1] + 2),
                (across ? Math.max(y[0], y[1]) : y[0]) - 2));
        double deepest = Math.max(bottom, low);
        if (!abroad.isEmpty()) {
            bottom = Math.max(bottom, abroad.get(abroad.size() - 1).bottom());
            deepest = Math.max(deepest, bottom);
        }
        double highest = Math.min(top - 8, Double.isNaN(globeY) ? 0 : globeY - globe);
        highest = comers.length == 0 ? highest : Math.min(highest, comers[0] - STEP / 2);
        move(MARGIN - highest);
        tall = deepest - highest + 2 * MARGIN;
    }

    /** One cabinet for each kind of place, under one another from there. */
    private static List<Abroad> abroad(List<Integer> outs, double from) {
        List<Abroad> all = new ArrayList<>();
        for (int count : outs) {
            double[] rows = new double[count];
            for (int i = 0; i < count; i++) {
                rows[i] = from + 22 + i * OUT;
            }
            all.add(new Abroad(from, rows[count - 1] + 17, rows));
            from = rows[count - 1] + 34;
        }
        return all;
    }

    /**
     * Those who come, each level with the port it is on as far as there is room.
     *
     * @param apart what is between two things
     * @return where all of it ends
     */
    private double come(List<Comer> who, int words, double apart) {
        int far = (int) who.stream().filter(Comer::far).count();
        globeY = Double.NaN;
        nearY = Double.NaN;
        double low = 0;
        if (far > 0) {
            level(who, 0, far, -Double.MAX_VALUE);
            globeY = (comers[0] + comers[far - 1]) / 2;
            low = Math.max(comers[far - 1] + STEP / 2, globeY + globe + 10 + words * MapSigns.WORDS);
        }
        if (far < who.size()) {
            double sign = MapSigns.ROUTER_TALL / 2;
            level(who, far, who.size(), far == 0 ? -Double.MAX_VALUE : low + Math.min(16, apart) + sign);
            nearY = (comers[far] + comers[who.size() - 1]) / 2;
            low = Math.max(comers[who.size() - 1] + STEP / 2, nearY + sign + 10 + MapSigns.WORDS);
        }
        return low;
    }

    /** As near as they can be to where each would be alone, in their order and none over another. */
    private void level(List<Comer> who, int first, int last, double floor) {
        List<double[]> blocks = new ArrayList<>();
        double[] offsets = new double[last - first];
        for (int i = first; i < last; i++) {
            Comer one = who.get(i);
            boolean same = i > first && on(who.get(i - 1)) == on(one);
            offsets[i - first] = i == first ? 0 : offsets[i - first - 1] + STEP + (same ? 0 : 5);
            int before = (int) who.subList(first, i).stream().filter(other -> on(other) == on(one)).count();
            int all = (int) who.subList(first, last).stream().filter(other -> on(other) == on(one)).count();
            blocks.add(new double[]{on(one) + (before - (all - 1) / 2.0) * STEP - offsets[i - first], 1});
            while (blocks.size() > 1 && blocks.get(blocks.size() - 2)[0] > blocks.get(blocks.size() - 1)[0]) {
                double[] lower = blocks.remove(blocks.size() - 1);
                double[] upper = blocks.remove(blocks.size() - 1);
                double count = upper[1] + lower[1];
                blocks.add(new double[]{(upper[0] * upper[1] + lower[0] * lower[1]) / count, count});
            }
        }
        int at = first;
        for (double[] block : blocks) {
            for (int i = 0; i < block[1]; i++, at++) {
                comers[at] = Math.max(floor, block[0]) + offsets[at - first];
            }
        }
    }

    private double on(Comer comer) {
        return lines[comer.group()][comer.line()];
    }

    private void move(double by) {
        top += by;
        bottom += by;
        globeY += by;
        nearY += by;
        abroad = abroad.stream().map(one -> one.moved(by)).toList();
        for (double[] all : lines) {
            for (int i = 0; i < all.length; i++) {
                all[i] += by;
            }
        }
        for (int i = 0; i < comers.length; i++) {
            comers[i] += by;
        }
    }

    // The ways

    /** From the Earth, or from what is nearer, to the words of one who comes. */
    Strand from(int comer, boolean far) {
        double x = far ? at.from() + globe : at.from() + MapSigns.ROUTER_WIDE / 2;
        return Strand.fan(x, far ? globeY : nearY, at.stem(), at.list() - 7, comers[comer]);
    }

    /** From one who comes, whose words end at x, to the port it is on. */
    Strand in(int comer, double x, double y) {
        double bend = Math.max(x, at.plug() - 70);
        double middle = (bend + at.plug()) / 2;
        return Strand.join(Strand.line(x, comers[comer], bend, comers[comer]),
                Strand.cubic(bend, comers[comer], middle, comers[comer], middle, y, at.plug(), y));
    }

    Columns at() {
        return at;
    }

    /** The middle of a line of the server. */
    double line(int group, int line) {
        return lines[group][line];
    }

    /** The middle of the words of one who comes. */
    double comer(int comer) {
        return comers[comer];
    }

    List<Abroad> abroad() {
        return abroad;
    }

    Inside inside() {
        return inside;
    }

    double top() {
        return top;
    }

    double bottom() {
        return bottom;
    }

    /** How large the Earth is, from its middle. */
    double globe() {
        return globe;
    }

    /** The middle of the Earth, not a number when nobody comes from the internet. */
    double globeY() {
        return globeY;
    }

    /** The middle of what is nearer, not a number when nobody comes from there. */
    double nearY() {
        return nearY;
    }

    double tall() {
        return tall;
    }
}
