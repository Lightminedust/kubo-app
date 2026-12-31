package com.kubo.ui.network;

import com.kubo.ui.MapSigns;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.network.ServerGrid.Band;
import com.kubo.ui.network.ServerGrid.Cell;
import com.kubo.ui.network.ServerGrid.Lane;
import com.kubo.ui.network.ServerGrid.Route;
import com.kubo.ui.network.ServerGrid.Sort;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Place;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where each thing of the network map stands, in pixels from its top left corner. A horizon crosses the picture: over
 * it is what is outside of the server, under it all it runs. The firewall stands on that line, and what goes round the
 * firewall opens beside it. The lines of each way in come down on the left, those of each heading hang from one ring,
 * and the calls go from left to right on the columns and rows of {@link ServerGrid}.
 *
 * <p>What does not fit across goes under the name it is about, then the whole picture is drawn a little smaller, then
 * names go under their ports, then it is as small as it takes, to a point: past that it is wider than its tile. What
 * does not fit down is closer together, a little smaller, then it scrolls.
 */
final class NetworkPlan {

    /** Where the words of a line are: beside its ports, what is said of it under its name, or all under its ports. */
    enum Form { BESIDE, UNDER, STACKED }

    /**
     * What a line asks for.
     *
     * @param chips how wide each of its ports is
     * @param sign  how wide the sign of its name is with the air beside it, 0 for none
     * @param name  how wide its name is
     * @param note  the same for what is said of it, 0 for nothing
     */
    record Ask(List<Double> chips, double sign, double name, double note) {

        Ask {
            chips = List.copyOf(chips);
        }
    }

    /**
     * How wide the words are that stand outside, or on the horizon.
     *
     * @param router those of the router of the house, negative without one
     * @param wall   those of the firewall
     * @param host   the name of the server
     * @param count  how much it listens to
     * @param doors  the name of each private network, 0 for a tunnel: one for each group that is one or the other
     */
    record Signs(double earth, double router, double wall, double host, double count, List<Double> doors) {

        Signs {
            doors = List.copyOf(doors);
        }
    }

    /** Everything written on the map: each line by its group, each heading with its count, what is called outside. */
    record Asked(List<List<Ask>> lines, List<Double> titles, List<Ask> outs, Signs signs) {
    }

    /** A port, from its left and by its middle. */
    record Chip(double x, double y, double wide) {
    }

    /**
     * Where a line stands.
     *
     * @param y     the middle of its first port, where calls arrive and leave
     * @param out   where those it makes start
     * @param signX the left of the sign of its name: before it, or after the ports the name is under
     * @param signY the middle of that sign
     * @param room  how much of its name can be written
     * @param noted whether there is room for what is said of it
     */
    record Node(double x, double y, double out, List<Chip> chips, double signX, double signY, double nameX, double nameY,
                double room, double noteX, double noteY, boolean noted, double right, double top, double bottom) {
    }

    /** A heading: where it is written, and where it ends. */
    record Head(double x, double y, double right) {
    }

    /** A call, from corner to corner: x, y, x, y and so on. The first is where it leaves, the last what answers. */
    record Wire(Route route, double[] points) {
    }

    /** How close things are, from the loosest: a row, a heading, what is between two groups, the Earth's radius. */
    private record Level(double row, double heading, double gap, double earth) {
    }

    /** A line laid out from the middle of its first port. */
    private record Shape(List<Chip> chips, double signX, double signY, double nameX, double nameY, double noteX, double noteY,
                         boolean noted, double out, double wide, double up, double down) {
    }

    /**
     * Where everything stands across.
     *
     * @param lanes where calls go up and down, by the column they are on the left of
     * @param wide  how wide all of it is
     */
    private record Across(Form[] forms, boolean tight, double[] columns, double[][] lanes, double wide) {
    }

    /** A line that talks to nobody: on which row of its band, and where. */
    private record Quiet(Place place, int row, double x, Shape shape, double room) {
    }

    static final double PORT = 19;
    static final double SHIELD = 34;
    static final double SHIELD_TALL = 41;
    /** From one door of the horizon to the next. */
    static final double DOOR = 18;
    /** Where the mark of what the firewall does to a way in is, under the horizon. */
    private static final double MARK = 31;
    static final double ROUND = 9;
    /** From the ring to the middle of the sign of a private network, over the horizon. */
    private static final double SIGN = 30;
    static final double SIGN_WIDE = 30;
    private static final double MARGIN = 14;
    private static final double BETWEEN = 4;
    private static final double PASSAGE = 7;
    /** From the ring of a heading to its words, and to the ports of the first column. */
    private static final double TITLE = 14;
    private static final double FIRST = 20;
    /** The most ports before a name, and how wide they are together: a range takes the place of two. */
    private static final int MOST_PORTS = 3;
    private static final double MOST_WIDE = 150;
    /** The most a wide window opens between two columns, over what the calls there need. */
    private static final double MOST_OPEN = 120;
    private static final Level[] LEVELS = {new Level(34, 30, 26, 46), new Level(32, 28, 22, 42),
            new Level(30, 26, 20, 38), new Level(28, 26, 16, 36), new Level(26, 24, 14, 34), new Level(24, 23, 12, 32),
            new Level(23, 22, 10, 30)};
    /** What scrolls is not cramped as well. */
    private static final Level SCROLLED = LEVELS[4];
    /** How small a server too large for its tile can be drawn, and what is only for one that fits in no other way. */
    private static final double[] SCALES = {1, 0.93, 0.86};
    private static final double SMALLEST = 0.8;
    /** To have all of it across, down to this: a map is read from side to side, and scrolled from top to bottom. */
    private static final double LEAST = 0.74;
    /** The least of a name that is written. */
    private static final double SHORT = 48;
    /** From a program that talks to those that do not. */
    private static final double APART = 7;
    /** From this on, what talks to nobody can have a row each under a heading of what people reach. */
    private static final double ROOMY = 26;

    private final ServerLines lines;
    private final ServerGrid grid;
    private final Asked asked;
    private final List<Integer> doors = new ArrayList<>();
    private final int columns;
    private final boolean[][] crossed;
    private final Map<Cell, Boolean> inTheWay = new HashMap<>();
    private double scale;
    private double axis;
    private double ring;
    private final Map<Place, Node> nodes = new LinkedHashMap<>();
    private final List<Node> outs = new ArrayList<>();
    private final Map<Integer, Head> heads = new LinkedHashMap<>();
    private final List<Wire> wires = new ArrayList<>();
    private final Map<Place, double[]> teeth = new LinkedHashMap<>();
    private final Map<Integer, double[]> drops = new LinkedHashMap<>();
    private Across across;
    private Level level;
    private double[] ys;
    private double[] over;
    private Map<Integer, List<Quiet>> flows = Map.of();
    private Map<Integer, double[]> flowed = Map.of();
    private Map<Integer, Double> bars = Map.of();
    private double[] skyNeeds;
    private double shift;
    private double drop;
    private double earth;
    private double earthY;
    private double routerY;
    private double horizon;
    private double tall;
    private double wide;
    private double hostX;
    private double hostRoom;
    private double countX;

    NetworkPlan(ServerLines lines, ServerGrid grid, Asked asked, double w, double h) {
        this.lines = lines;
        this.grid = grid;
        this.asked = asked;
        for (int i = 0; i < lines.groups().size(); i++) {
            if (lines.groups().get(i).way() != null) {
                doors.add(i);
            }
        }
        this.columns = Math.max(grid.columns(), asked.outs().isEmpty() ? 0 : grid.outColumn() + 1);
        this.crossed = new boolean[columns][grid.bands().size()];
        for (int i = 0; i < columns; i++) {
            for (Lane lane : grid.lanes(i)) {
                for (int band = 0; band < crossed[i].length; band++) {
                    crossed[i][band] |= lane.top() < band && lane.bottom() > band;
                }
            }
        }
        grid.cells().forEach(cell -> inTheWay.put(cell, inTheWay(cell)));
        fit(w, h);
        this.wide = Math.max(w / scale, across.wide());
        double right = Math.max(across.wide(), flows.values().stream().flatMap(List::stream)
                .mapToDouble(quiet -> quiet.x() + quiet.shape().wide() + MARGIN).max().orElse(0));
        this.shift = Math.max(0, Math.round((wide - right) / 2));
        this.drop = Math.round(Math.min(60, Math.max(0, h / scale - tall) * 0.35));
        this.tall += drop;
        settle();
        name(wide);
    }

    // What fits

    private void fit(double w, double h) {
        if (fit(w, h, Form.UNDER, SCALES) || fit(w, h, Form.STACKED, SCALES) || fit(w, h, Form.UNDER, SMALLEST)
                || fit(w, h, Form.STACKED, SMALLEST)) {
            return;
        }
        Across packed = across(w / scale, true, Form.STACKED);
        // A hair less, for the rounding of places.
        double all = Math.floor(w / packed.wide() * 500 - 1) / 500;
        if (all >= LEAST) {
            at(all, w);
            Across whole = across(w / scale, true, Form.STACKED);
            if (whole.wide() <= w / scale) {
                place(whole, SCROLLED, true, w / scale);
                return;
            }
            at(SMALLEST, w);
        }
        place(packed, SCROLLED, true, packed.wide());
    }

    /** At the first of these sizes at which it is seen whole, else it scrolls at the first it is not too wide for. */
    private boolean fit(double w, double h, Form most, double... scales) {
        double least = 0;
        for (double scale : scales) {
            at(scale, w);
            Across packed = across(w / scale, true, most);
            if (packed.wide() > w / scale) {
                continue;
            }
            least = least == 0 ? scale : least;
            if (down(packed, across(w / scale, false, most), w / scale, h / scale)) {
                return true;
            }
            // Columns far apart can leave less room for what talks to nobody: closer and closer then.
            for (Across next = across(packed.forms(), packed.tight(), 0, true); next != null; next = closer(next, most, true)) {
                if (place(next, LEVELS[LEVELS.length - 1], true, w / scale) <= h / scale
                        && down(next, next, w / scale, h / scale)) {
                    return true;
                }
            }
        }
        if (least > 0) {
            at(least, w);
            Across packed = across(w / scale, true, most);
            place(packed, SCROLLED, true, Math.max(packed.wide(), w / scale));
        }
        return least > 0;
    }

    private void at(double scale, double w) {
        this.scale = scale;
        axis = Math.round(clamp(w / scale * 0.088, 42, 66));
        // Beside the shield; beside the router too, when the line of a tunnel comes down past it.
        ring = axis + 32 + (asked.signs().router() >= 0 && !doors.isEmpty() ? 10 : 0)
                + Math.max(0, doors.size() - 1) * DOOR;
    }

    /** As loosely as the height allows; false when nothing makes it fit. */
    private boolean down(Across packed, Across rows, double w, double h) {
        for (Level level : LEVELS) {
            // One each while there is room, then side by side as wide as the rest of the picture, then all across.
            if (level.row() >= ROOMY && rows.wide() <= w && place(rows, level, false, Math.max(rows.wide(), w * 0.8)) <= h
                    || place(packed, level, true, Math.max(packed.wide(), w * 0.8)) <= h
                    || place(packed, level, true, w) <= h) {
                return true;
            }
        }
        return false;
    }

    /**
     * The words of each column as loose as the width allows, and what is left between the columns.
     *
     * @param most how far words can go under others
     */
    private Across across(double w, boolean packed, Form most) {
        Form[] forms = new Form[columns];
        Arrays.fill(forms, Form.BESIDE);
        Across at = across(forms, false, 0, packed);
        for (Across next = at; next != null && at.wide() > w; next = closer(at, most, packed)) {
            at = next;
        }
        // A pixel less for each: places are whole pixels, and what is opened is never what makes it too wide.
        double open = columns < 2 ? 0 : Math.min(MOST_OPEN, Math.floor((w - at.wide()) / (columns - 1)) - 1);
        return open <= 0 ? at : across(at.forms(), at.tight(), open, packed);
    }

    /** The next one that is not as wide: words under others in one column more, then less between the calls. */
    private Across closer(Across at, Form most, boolean packed) {
        Form next = at.tight() ? Form.STACKED : Form.UNDER;
        if (next.ordinal() > most.ordinal()) {
            return null;
        }
        Across best = null;
        for (int i = 0; i < columns; i++) {
            if (at.forms()[i].ordinal() < next.ordinal()) {
                Form[] tried = at.forms().clone();
                tried[i] = next;
                Across found = across(tried, at.tight(), 0, packed);
                if (found.wide() < (best == null ? at : best).wide() - 1) {
                    best = found;
                }
            }
        }
        return best != null || at.tight() ? best : across(at.forms(), true, 0, packed);
    }

    /**
     * @param open   what is added between two columns
     * @param packed whether what talks to nobody stands side by side, where nothing passes
     */
    private Across across(Form[] forms, boolean tight, double open, boolean packed) {
        double step = tight ? 5 : 7;
        double[] x = new double[columns + 1];
        double[][] lanes = new double[columns + 1][];
        int back = grid.lanes(-1).size();
        lanes[0] = new double[back];
        for (int i = 0; i < back; i++) {
            lanes[0][i] = ring + FIRST - 4 + i * step;
        }
        x[0] = ring + FIRST + (back == 0 ? 0 : back * step + 6);
        double furthest = Math.max(words(), wallX() + asked.signs().wall() + 24 + Math.min(90, asked.signs().host()));
        for (int i = 0; i < columns; i++) {
            double end = x[i] + 26;
            for (Cell cell : grid.cells()) {
                double right = right(cell, x, forms);
                furthest = Math.max(furthest, right);
                if (cell.column() == i && inTheWay.get(cell) || cell.column() < i && crossed[i][cell.band()]) {
                    end = Math.max(end, right);
                }
            }
            for (int band = grid.sky(); band < grid.bands().size(); band++) {
                Band one = grid.bands().get(band);
                if (one.sort() == Sort.HEADING) {
                    double right = ring + TITLE + asked.titles().get(one.index());
                    furthest = Math.max(furthest, right);
                    end = crossed[i][band] ? Math.max(end, right) : end;
                } else if (one.sort() == Sort.QUIET && !packed && tall(one.index())) {
                    for (Place place : one.quiet()) {
                        double right = x[0] + shape(ask(place), Form.BESIDE).wide();
                        furthest = Math.max(furthest, right);
                        end = crossed[i][band] ? Math.max(end, right) : end;
                    }
                } else if (one.sort() == Sort.QUIET && i == 0 && crossed[0][band]) {
                    // They go where there is room: here, there is at least enough for their ports and a few letters.
                    for (Place place : one.quiet()) {
                        end = Math.max(end, x[0] + shape(cut(ask(place), Math.min(SHORT, ask(place).name())), Form.BESIDE)
                                .wide());
                    }
                }
            }
            if (!asked.outs().isEmpty() && i == grid.outColumn()) {
                for (Ask out : asked.outs()) {
                    furthest = Math.max(furthest, x[i] + shape(out, forms[i]).wide());
                }
            }
            if (rises(i)) {
                end = Math.max(end, words());
            }
            int count = grid.lanes(i).size();
            lanes[i + 1] = new double[count];
            double first = Math.round(end + (tight ? 15 : 19) + open / 2);
            for (int j = 0; j < count; j++) {
                lanes[i + 1][j] = first + j * step;
            }
            x[i + 1] = Math.round(count > 0 ? lanes[i + 1][count - 1] + (tight ? 13 : 16) + open / 2
                    : end + (straight(i) ? tight ? 28 : 36 : tight ? 16 : 26) + open);
        }
        return new Across(forms, tight, x, lanes, furthest + MARGIN);
    }

    private double right(Cell cell, double[] x, Form[] forms) {
        return cell.place().line() < 0 ? ring + TITLE + asked.titles().get(cell.place().group())
                : x[cell.column()] + shape(ask(cell.place()), forms[cell.column()]).wide();
    }

    /** Whether something goes past the end of its words: a call, or another program on the same row. */
    private boolean inTheWay(Cell cell) {
        return grid.lanes(cell.column()).stream().anyMatch(lane -> lane.top() <= cell.band() && lane.bottom() >= cell.band())
                || grid.routes().stream().anyMatch(route -> route.from() == cell)
                || grid.cells().stream().anyMatch(other -> other.band() == cell.band() && other.column() > cell.column());
    }

    /** Whether a call goes up there to what is outside. */
    private boolean rises(int gutter) {
        return grid.lanes(gutter).stream().anyMatch(lane -> lane.top() < grid.sky() && lane.bottom() >= grid.sky());
    }

    private boolean straight(int gutter) {
        return grid.routes().stream().anyMatch(route -> route.lanes().isEmpty() && route.from().column() <= gutter
                && route.column() > gutter);
    }

    /** Where the words outside end, on the left of the sky and on the horizon. */
    private double words() {
        Signs signs = asked.signs();
        double end = Math.max(axis + LEVELS[0].earth() + 12 + signs.earth(), wallX() + signs.wall());
        for (double door : signs.doors()) {
            end = Math.max(end, door > 0 ? ring + SIGN + SIGN_WIDE / 2 + 8 + door : 0);
        }
        return Math.max(end, signs.router() < 0 ? 0 : routerWords() + signs.router());
    }

    /** Whether the lines of a group hang from its heading: something outside leads to them, or the network they are on. */
    private boolean hangs(int group) {
        return lines.groups().get(group).kind().ported() || lines.groups().get(group).of() != null;
    }

    /** Whether those that talk to nobody have a row each there, where there is room. */
    private boolean tall(int group) {
        return hangs(group) && !lines.groups().get(group).kind().inside();
    }

    private Ask ask(Place place) {
        return asked.lines().get(place.group()).get(place.line());
    }

    /** The same with only that much of its name, and nothing said of it. */
    private static Ask cut(Ask ask, double name) {
        return new Ask(ask.chips(), ask.sign(), name, 0);
    }

    private static Shape shape(Ask ask, Form form) {
        List<Chip> chips = new ArrayList<>();
        boolean stacked = form == Form.STACKED && !ask.chips().isEmpty();
        int first = 0;
        double x = 0;
        // Over a name there are no more of them than it is wide.
        double most = stacked ? ask.name() + 12 : MOST_WIDE;
        while (first < Math.min(MOST_PORTS, ask.chips().size()) && (first == 0 || x + ask.chips().get(first) <= most)) {
            chips.add(new Chip(x, 0, ask.chips().get(first)));
            x += ask.chips().get(first++) + BETWEEN;
        }
        double ports = first == 0 ? 0 : x - BETWEEN;
        double lead = first == 0 ? 0 : ports + (ask.sign() > 0 ? BETWEEN : 2 * BETWEEN);
        boolean noted = ask.note() > 0 && form != Form.STACKED;
        boolean under = noted && form == Form.UNDER;
        // After the ports a name is under, where its sign asks for no room of its own.
        double signed = stacked ? ports + ask.sign() : lead + ask.sign();
        double wide = stacked ? Math.max(signed, ask.name()) : under ? Math.max(signed + ask.name(), lead + ask.note())
                : signed + ask.name() + (noted ? 10 + ask.note() : 0);
        double out = stacked ? signed : wide;
        double down = stacked ? 23 : under ? 15 : PORT / 2;
        // The others under them, as many on a row as the words are wide.
        double room = Math.max(wide, ports);
        double y = stacked ? 38 : under ? 27 : 22;
        x = 0;
        for (double chip : ask.chips().subList(first, ask.chips().size())) {
            if (x > 0 && x + chip > room) {
                x = 0;
                y += 22;
            }
            chips.add(new Chip(x, y, chip));
            x += chip + BETWEEN;
            wide = Math.max(wide, x - BETWEEN);
            down = y + PORT / 2;
        }
        double nameY = stacked ? 16 : under ? -7 : 0;
        return new Shape(chips, stacked ? ports + ProgramSign.WIDE - ProgramSign.SIZE : lead, stacked ? 0 : nameY, stacked ? 0
                : signed, nameY, under ? lead : signed + ask.name() + 10, under ? 8 : 0, noted, out, wide, under ? 14 : PORT / 2,
                down);
    }

    // How high everything is

    /**
     * Gives every band its height.
     *
     * @param limit how far to the right what talks to nobody can go
     * @return how tall all of it is
     */
    private double place(Across at, Level level, boolean packed, double limit) {
        this.across = at;
        this.level = level;
        int count = grid.bands().size();
        ys = new double[count];
        over = new double[count];
        flows = new HashMap<>();
        flowed = new HashMap<>();
        bars = new HashMap<>();
        sky();
        double y = horizon;
        double below = 0;
        List<Double> slots = slots(at, limit - MARGIN);
        for (int i = grid.sky(); i < count; i++) {
            Band band = grid.bands().get(i);
            if (band.sort() == Sort.HEADING) {
                y += i == grid.sky() ? start(band.index()) : below + level.gap() + level.heading() / 2;
                below = level.heading() / 2;
            } else if (band.sort() == Sort.ROW) {
                double[] tall = tall(i, at.forms());
                over[i] = Math.max(level.row() / 2, tall[0] + 3);
                y += below + over[i] + PASSAGE * grid.passages(i);
                below = Math.max(level.row() / 2, tall[1] + 3);
            } else {
                boolean hangs = hangs(band.index());
                List<Quiet> flow = tall(band.index()) && !packed ? column(band, at.columns()[0]) : flow(i, hangs, slots,
                        limit - MARGIN);
                below += grid.bands().get(i - 1).sort() == Sort.ROW ? APART : 0;
                if (hangs && flow.stream().anyMatch(quiet -> quiet.x() > at.columns()[0])) {
                    below += 5;
                    bars.put(i, y + below);
                    below += 5;
                }
                flows.put(i, flow);
                double[] rows = new double[flow.stream().mapToInt(Quiet::row).max().orElse(-1) + 1];
                for (int row = 0; row < rows.length; row++) {
                    int one = row;
                    double down = flow.stream().filter(quiet -> quiet.row() == one).mapToDouble(quiet -> quiet.shape()
                            .down()).max().orElse(0);
                    y += below + level.row() / 2;
                    rows[row] = y;
                    below = Math.max(level.row() / 2, down + 3);
                }
                flowed.put(i, rows);
            }
            ys[i] = y;
        }
        tall = Math.max(horizon + 60, y + below + MARGIN);
        return tall;
    }

    /** From the horizon to the first heading: the mark of what is held back has to be seen before the line turns. */
    private double start(int group) {
        return marked(group) ? 54 : Math.max(33, level.row() + 9);
    }

    /** What is outside: the Earth over the firewall, the router of the house between them, what is called on the right. */
    private void sky() {
        boolean behind = asked.signs().router() >= 0;
        earth = Math.min(axis - 10, behind ? Math.min(25, level.earth()) : level.earth());
        earthY = MARGIN + earth;
        double y = earthY + earth;
        long networks = asked.signs().doors().stream().filter(door -> door > 0).count();
        if (behind) {
            routerY = y + 35 + MapSigns.ROUTER_TALL / 2;
            y = routerY + MapSigns.ROUTER_TALL / 2 + Math.max(0, networks - 1) * 20;
        } else {
            y += Math.max(0, networks - 1) * 20;
        }
        horizon = y + 16 + SHIELD_TALL / 2;
        skyNeeds = new double[grid.sky()];
        double needs = 0;
        for (int i = 0; i < grid.sky(); i++) {
            double[] tall = tall(i, across.forms());
            over[i] = Math.max(12, tall[0] + 3);
            skyNeeds[i] = Math.max(12, tall[1] + 3);
            needs += over[i] + PASSAGE * grid.passages(i) + skyNeeds[i];
        }
        double top = Math.max(MARGIN - 4, earthY - needs / 2);
        for (int i = 0; i < grid.sky(); i++) {
            top += over[i] + PASSAGE * grid.passages(i);
            ys[i] = top;
            top += skyNeeds[i];
        }
        horizon = Math.max(horizon, top + 18);
    }

    /** How far what stands on a band goes over its middle, and under it. */
    private double[] tall(int band, Form[] forms) {
        double up = 0;
        double down = 0;
        Band one = grid.bands().get(band);
        if (one.sort() == Sort.OUT) {
            Shape shape = shape(asked.outs().get(one.index()), forms[grid.outColumn()]);
            return new double[]{shape.up(), shape.down()};
        }
        for (Cell cell : grid.cells()) {
            if (cell.band() == band && cell.place().line() >= 0) {
                Shape shape = shape(ask(cell.place()), forms[cell.column()]);
                up = Math.max(up, shape.up());
                down = Math.max(down, shape.down());
            }
        }
        return new double[]{up, down};
    }

    // What talks to nobody

    private List<Quiet> column(Band band, double x) {
        List<Quiet> all = new ArrayList<>();
        for (Place place : band.quiet()) {
            Shape shape = shape(ask(place), Form.BESIDE);
            all.add(new Quiet(place, all.size(), x, shape, ask(place).name()));
        }
        return all;
    }

    /** Where they can start: on the columns of the others, and between them when those are far apart. */
    private List<Double> slots(Across at, double limit) {
        double widest = 0;
        for (Band band : grid.bands()) {
            for (Place place : band.quiet()) {
                widest = Math.max(widest, shape(ask(place), Form.BESIDE).wide());
            }
        }
        double pitch = Math.max(60, widest) + 26;
        List<Double> slots = new ArrayList<>();
        for (int i = 0; i < grid.columns(); i++) {
            double x = at.columns()[i];
            boolean last = i == grid.columns() - 1;
            double room = (last ? limit + 26 : at.columns()[i + 1]) - x;
            int many = Math.max(1, (int) (room / pitch));
            for (int j = 0; j < many; j++) {
                slots.add(Math.round(x + j * (last ? pitch : room / many)) * 1.0);
            }
        }
        return slots;
    }

    /**
     * One after the other, on as many rows as it takes, and nothing written where a call goes past.
     *
     * @param hangs whether a line comes down beside each column of them: nothing is written across it
     */
    private List<Quiet> flow(int band, boolean hangs, List<Double> columns, double limit) {
        List<Double> walls = new ArrayList<>();
        for (int i = -1; i < this.columns; i++) {
            for (Lane lane : grid.lanes(i)) {
                if (lane.top() < band && lane.bottom() > band) {
                    walls.add(across.lanes()[i + 1][lane.order()]);
                }
            }
        }
        List<Double> slots = hangs ? comb(grid.bands().get(band), columns, walls, limit) : columns;
        List<Quiet> all = new ArrayList<>();
        int row = 0;
        double free = 0;
        for (Place place : grid.bands().get(band).quiet()) {
            Shape shape = shape(ask(place), Form.BESIDE);
            double x = -1;
            for (int tries = 0; x < 0 && tries < 2; tries++) {
                for (double slot : slots) {
                    if (slot >= free && room(slot, walls, limit) >= shape.wide()) {
                        x = slot;
                        break;
                    }
                }
                if (x < 0 && !(tries == 0 && free == 0)) {
                    row += tries == 0 ? 1 : 0;
                    free = 0;
                }
            }
            double name = ask(place).name();
            if (x < 0) {
                // Nowhere wide enough: where there is the most, its words cut.
                x = slots.stream().max(java.util.Comparator.comparingDouble(slot -> room(slot, walls, limit)))
                        .orElseThrow();
                shape = shape(cut(ask(place), name), Form.BESIDE);
                double least = shape.wide() - name;
                name = Math.max(0, Math.min(name, room(x, walls, limit) - least));
                shape = shape(cut(ask(place), name), Form.BESIDE);
            }
            all.add(new Quiet(place, row, x, shape, name));
            free = x + shape.wide() + 14;
        }
        return all;
    }

    /** Only as many columns as each has room for the widest of them. */
    private List<Double> comb(Band band, List<Double> columns, List<Double> walls, double limit) {
        double widest = band.quiet().stream().mapToDouble(place -> shape(ask(place), Form.BESIDE).wide()).max().orElse(0);
        List<Double> kept = new ArrayList<>();
        for (double x : columns) {
            if (room(x, walls, limit) >= widest && (kept.isEmpty() || x - kept.get(kept.size() - 1) >= widest + 24)) {
                kept.add(x);
            }
        }
        return kept.isEmpty() ? columns.subList(0, 1) : kept;
    }

    /** What there is from a place to the next call that goes past, or to the end. */
    private static double room(double x, List<Double> walls, double limit) {
        double end = limit;
        for (double wall : walls) {
            if (wall > x - 8) {
                end = Math.min(end, wall - 8);
            }
        }
        return end - x;
    }

    // Where everything is, once it fits

    private void settle() {
        for (int i = 0; i < ys.length; i++) {
            ys[i] += drop;
        }
        horizon += drop;
        earthY += drop;
        routerY += drop;
        for (int i = 0; i < grid.bands().size(); i++) {
            Band band = grid.bands().get(i);
            if (band.sort() == Sort.HEADING) {
                double x = shift + ring + TITLE;
                heads.put(band.index(), new Head(x, ys[i], x + asked.titles().get(band.index())));
            }
        }
        for (Cell cell : grid.cells()) {
            if (cell.place().line() >= 0) {
                nodes.put(cell.place(), node(shape(ask(cell.place()), across.forms()[cell.column()]), shift
                        + across.columns()[cell.column()], ys[cell.band()], ask(cell.place()).name()));
            }
        }
        flows.forEach((band, flow) -> flow.forEach(quiet -> nodes.put(quiet.place(), node(quiet.shape(), shift
                + quiet.x(), flowed.get(band)[quiet.row()] + drop, quiet.room()))));
        Map<Integer, Node> found = new HashMap<>();
        for (int i = 0; i < grid.sky(); i++) {
            int out = grid.bands().get(i).index();
            found.put(out, node(shape(asked.outs().get(out), across.forms()[grid.outColumn()]), shift
                    + across.columns()[grid.outColumn()], ys[i], asked.outs().get(out).name()));
        }
        for (int i = 0; i < asked.outs().size(); i++) {
            outs.add(found.get(i));
        }
        grid.routes().forEach(route -> wires.add(new Wire(route, points(route))));
        hang();
    }

    private static Node node(Shape shape, double x, double y, double name) {
        List<Chip> chips = shape.chips().stream().map(chip -> new Chip(x + chip.x(), y + chip.y(), chip.wide())).toList();
        return new Node(x, y, x + shape.out() + 9, chips, x + shape.signX(), y + shape.signY(), x + shape.nameX(),
                y + shape.nameY(), name, x + shape.noteX(), y + shape.noteY(), shape.noted(), x + shape.wide(), y - shape.up(),
                y + shape.down());
    }

    private double[] points(Route route) {
        Cell from = route.from();
        double y = ys[from.band()];
        double start = from.place().line() < 0 ? heads.get(from.place().group()).right() + 9
                : nodes.get(from.place()).out();
        double end = shift + across.columns()[route.column()] - 1;
        double to = ys[route.band()];
        List<Double> points = new ArrayList<>(List.of(start, y));
        for (int i = 0; i < route.lanes().size(); i++) {
            Lane lane = route.lanes().get(i);
            double x = shift + across.lanes()[lane.gutter() + 1][lane.order()];
            points.addAll(List.of(x, y));
            y = i == route.lanes().size() - 1 ? to : to - over[route.band()] - PASSAGE * (route.passage() + 0.5);
            points.addAll(List.of(x, y));
        }
        points.addAll(List.of(end, y));
        return points.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** The lines that come from outside: down to the heading, then one tooth for each of its lines. */
    private void hang() {
        List<Integer> through = new ArrayList<>();
        for (int group : heads.keySet()) {
            if (lines.groups().get(group).kind().ported()) {
                through.add(group);
            }
        }
        double step = through.size() < 2 ? 0 : Math.min(11, 26.0 / (through.size() - 1));
        double hang = shift + ring;
        for (int group : heads.keySet()) {
            int door = doors.indexOf(group);
            if (!hangs(group)) {
                continue;
            }
            double y = heads.get(group).y();
            if (door >= 0 || through.contains(group)) {
                double x = door >= 0 ? doorX(door) : shift + axis + ((through.size() - 1) / 2.0 - through.indexOf(group)) * step;
                drops.put(group, x == hang ? new double[]{x, horizon, x, y} : new double[]{x, horizon, x, y, hang, y});
            }
            for (int i = 0; i < lines.groups().get(group).lines().size(); i++) {
                Place place = new Place(group, i);
                Node node = nodes.get(place);
                if (node == null || grid.beside(place)) {
                    continue;
                }
                Double bar = null;
                for (Map.Entry<Integer, List<Quiet>> flow : flows.entrySet()) {
                    if (flow.getValue().stream().anyMatch(quiet -> quiet.place().equals(place)
                            && quiet.x() > across.columns()[0])) {
                        bar = bars.get(flow.getKey()) + drop;
                    }
                }
                double end = node.x() - (node.chips().isEmpty() ? 5 : 1);
                teeth.put(place, bar == null ? new double[]{hang, y, hang, node.y(), end, node.y()}
                        : new double[]{hang, y, hang, bar, node.x() - 9, bar, node.x() - 9, node.y(), end, node.y()});
            }
        }
    }

    /** The name of the server and what it listens to, on the horizon, where no call goes through it. */
    private void name(double w) {
        double from = shift + wallX() + asked.signs().wall() + 24;
        double to = Math.max(w, across.wide()) - MARGIN - 12;
        List<double[]> free = new ArrayList<>();
        List<Double> walls = new ArrayList<>();
        for (Wire wire : wires) {
            for (int i = 0; i + 3 < wire.points().length; i += 2) {
                double[] p = wire.points();
                if (p[i] == p[i + 2] && Math.min(p[i + 1], p[i + 3]) < horizon && Math.max(p[i + 1], p[i + 3]) > horizon) {
                    walls.add(p[i]);
                }
            }
        }
        walls.sort(null);
        double start = from;
        for (double wall : walls) {
            free.add(new double[]{start, wall - 12});
            start = Math.max(start, wall + 12);
        }
        free.add(new double[]{start, to});
        double host = asked.signs().host();
        double count = asked.signs().count();
        for (int i = free.size() - 1; i >= 0; i--) {
            if (free.get(i)[1] - free.get(i)[0] >= host + 12 + count) {
                countX = free.get(i)[1] - count;
                hostX = countX - 12 - host;
                hostRoom = host;
                return;
            }
        }
        countX = -1;
        for (int i = free.size() - 1; i >= 0; i--) {
            if (free.get(i)[1] - free.get(i)[0] >= host) {
                hostX = free.get(i)[1] - host;
                hostRoom = host;
                return;
            }
        }
        double[] most = free.stream().max(java.util.Comparator.comparingDouble(one -> one[1] - one[0])).orElseThrow();
        hostX = most[0];
        hostRoom = Math.max(0, most[1] - most[0]);
    }

    // What is drawn

    /** Where every line stands that has a place on the picture. */
    Map<Place, Node> nodes() {
        return nodes;
    }

    /** What is called outside, in the order it is told. */
    List<Node> outs() {
        return outs;
    }

    /** Each heading that is written, by its group. */
    Map<Integer, Head> heads() {
        return heads;
    }

    List<Wire> wires() {
        return wires;
    }

    /** What leads to each line from the ring of its heading. */
    Map<Place, double[]> teeth() {
        return teeth;
    }

    /** What leads to each heading from the horizon. */
    Map<Integer, double[]> drops() {
        return drops;
    }

    /** How much smaller than its measures the picture is drawn; everything else here is told before that. */
    double scale() {
        return scale;
    }

    /** Where the mark of what the firewall does to a way in stands: each a little under the one on its right. */
    double mark(int group) {
        long before = drops.keySet().stream().filter(one -> one < group && marked(one)).count();
        return horizon + MARK + before * 11;
    }

    private boolean marked(int group) {
        Kind kind = lines.groups().get(group).kind();
        return kind == Kind.SHIELDED || kind == Kind.TRUSTED || kind == Kind.UNREAD;
    }

    /** The middle of the Earth, of the router and of the firewall, across. */
    double axis() {
        return shift + axis;
    }

    /** Where the lines of the headings hang. */
    double ring() {
        return shift + ring;
    }

    /** Where a tunnel or a private network opens on the horizon: the first of them is the furthest to the right. */
    double doorX(int door) {
        return shift + ring - door * DOOR;
    }

    /** Which door of the horizon a group is behind, -1 for none. */
    int door(int group) {
        return doors.indexOf(group);
    }

    /** Where the sign of a private network stands: the first of them is the lowest. */
    double[] sign(int door) {
        long before = asked.signs().doors().subList(0, door).stream().filter(one -> one > 0).count();
        return new double[]{shift + ring + SIGN, horizon - 25 - before * 20};
    }

    /** The line that comes to a door of the horizon: from the sign of its network, or from the Earth for a tunnel. */
    double[] way(int door) {
        double x = doorX(door);
        if (asked.signs().doors().get(door) > 0) {
            double[] sign = sign(door);
            return new double[]{sign[0] - SIGN_WIDE / 2, sign[1], x, sign[1], x, horizon};
        }
        long before = asked.signs().doors().subList(0, door).stream().filter(one -> one <= 0).count();
        double down = Math.min(earth - 2, Math.max(15, earth * 0.6) + before * 6);
        return new double[]{axis() + Math.sqrt(earth * earth - down * down), earthY + down, x, earthY + down, x, horizon};
    }

    /** Where the words of the firewall start, and those of the router. */
    double wall() {
        return shift + wallX();
    }

    double router() {
        return shift + routerWords();
    }

    private double wallX() {
        return ring + (doors.isEmpty() ? 0 : 16);
    }

    private double routerWords() {
        return doors.isEmpty() ? axis + MapSigns.ROUTER_WIDE / 2 + 12 : Math.max(axis + MapSigns.ROUTER_WIDE / 2 + 12,
                ring + 12);
    }

    double earth() {
        return earth;
    }

    double earthY() {
        return earthY;
    }

    double routerY() {
        return routerY;
    }

    double horizon() {
        return horizon;
    }

    double hostX() {
        return hostX;
    }

    /** How much of the name of the server can be written. */
    double hostRoom() {
        return hostRoom;
    }

    /** Where it is said how much it listens to, negative when there is no room for that. */
    double countX() {
        return countX;
    }

    double tall() {
        return tall;
    }

    /** How wide the whole picture is: more than its tile when nothing makes it fit. */
    double wide() {
        return wide;
    }

    private static double clamp(double value, double least, double most) {
        return Math.max(least, Math.min(most, value));
    }
}
