package com.kubo.ui.servers;

import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.LiveTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The session drawn as a network of neurons, the server this screen belongs to in the middle. The others sit around
 * it, as near as their words allow, the ones reached through another beyond it; the way back to this computer is on
 * the left.
 *
 * <p>A machine is a body with its name and how it stands, and dendrites around it: the ports it listens on and the
 * interfaces lines leave from, each named. A line is a strand of fibre from one dendrite to another, so an SSH link
 * lands on port 22 and a bridge joins two wg-kubo interfaces; light runs along it while something goes through it
 * now. Under each body: who Kubo is there and what it is; the middle one, and the one pointed at, say everything.
 *
 * <p>The wheel zooms, a drag moves, a double click fits everything back in. A click picks a machine, a port or a
 * line; what is not part of the pick dims.
 */
final class NeuralMap extends Pane {

    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font NAME_CENTRE = Font.font("Consolas", FontWeight.BOLD, 15);
    private static final Font SMALL = Font.font("Consolas", 11);
    private static final Font TINY = Font.font("Consolas", 10);
    private static final Color WELL = Color.web("#08080d");
    private static final Color TEXT = Color.web("#f0f0f5");
    private static final Color MUTED = Color.web("#8a8ca0");
    private static final Color QUIET = Color.web("#6b6b80");
    /** The shortest beat, and the rest after the signal has gone through everything. */
    private static final double MIN_BEAT = 3;
    private static final double REST = 1.2;
    /** How long a machine's ring stays lit once the signal reached it. */
    private static final double FIRE = 0.8;
    /** The dark ground behind words, so the lines passing behind them do not cut them. */
    private static final Color GROUND = Color.web("#09090e", 0.92);

    private static final double STUB = 15;
    /** The sector under each body, kept for its words, in degrees: no dendrite grows there. */
    private static final double KEEP_FROM = 40;
    private static final double KEEP_TO = 140;
    /** Room kept between two machines and their words, for the lines and their names to pass. */
    private static final double APART_X = 56;
    private static final double APART_Y = 34;

    private final Canvas canvas = new Canvas();
    private final Consumer<ServersMap.Item> pick;
    private Network network;
    private ServersMap.Item picked;
    private ServersMap.Item hovered;
    private final Map<String, Placed> placed = new LinkedHashMap<>();
    /** Where each machine was put, by id: x, y. Kept while the network keeps its shape, so nothing jumps. */
    private final Map<String, double[]> spots = new HashMap<>();
    private String laidOut = "";
    private final List<Drawn> drawn = new ArrayList<>();
    /** When, in each beat, the signal reaches each machine, in seconds. */
    private final Map<String, Double> reached = new HashMap<>();
    /** How long a beat lasts: the signal's whole way through the network, then a rest. */
    private double beat = MIN_BEAT;
    /** Where the clock is in the current beat, for the machines to light as the signal reaches them. */
    private double beatNow = -1;
    /** Where each dendrite's name is written, by machine, dendrite and whether it is said whole: x, y. */
    private final Map<String, double[]> names = new HashMap<>();
    /** The room the names said short take, for the lines' names to keep clear of. */
    private final List<double[]> nameRooms = new ArrayList<>();
    private double scale = 1;
    private double offsetX;
    private double offsetY;
    private boolean moved;
    private String shape = "";
    private double pressX;
    private double pressY;
    private double pressOffsetX;
    private double pressOffsetY;
    private boolean dragging;
    private double frozen = -1;

    /** A machine where the map put it, with the angle of each dendrite and the room it takes. */
    private static final class Placed {
        final Network.Node node;
        final double x;
        final double y;
        final double r;
        final double angle;
        /** True when its words are written over it, away from the centre below. */
        final boolean up;
        /** The room its body, dendrites and words take around it: left, right, top, bottom. */
        final double[] box;
        final Map<String, Double> angles = new HashMap<>();

        Placed(Network.Node node, double x, double y, double r) {
            this.node = node;
            this.x = x;
            this.y = y;
            this.r = r;
            this.angle = node.kind() == Network.Kind.CENTRE || x == 0 && y == 0 ? -90
                    : Math.toDegrees(Math.atan2(y, x));
            this.up = upward(node, x, y);
            this.box = box(node, full(node), up);
        }

        double[] tip(String terminal) {
            Double at = angles.get(terminal);
            if (at == null) {
                return null;
            }
            double a = Math.toRadians(at);
            return new double[]{x + Math.cos(a) * (r + STUB), y + Math.sin(a) * (r + STUB), Math.cos(a),
                    Math.sin(a)};
        }
    }

    /**
     * A line where the map put it; index tells lines between the same two machines apart. Run is the line the way
     * the signal goes along it; a bridge's two cores are go, the way the signal comes, and back, its answer. Start is
     * when, in each beat, the signal enters the line.
     */
    private record Drawn(Network.Edge edge, Flow.Strand strand, int index, Flow.Strand run, Flow.Strand go,
                         Flow.Strand back, double start) {
    }

    /** One line of words under a body; tags when it is the row of tags. */
    private record Words(List<Piece> pieces, double height, double width) {
    }

    /** Words of one font and one colour, in a line of words. */
    private record Piece(String text, Font font, Color colour) {
    }

    NeuralMap(Consumer<ServersMap.Item> pick) {
        this.pick = pick;
        canvas.setManaged(false);
        getChildren().add(canvas);
        getStyleClass().add("kdiagram");
        setMinSize(0, 0);
        new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint()).start();
        canvas.setOnMousePressed(this::press);
        canvas.setOnMouseDragged(this::drag);
        canvas.setOnMouseReleased(this::release);
        canvas.setOnMouseMoved(event -> {
            ServersMap.Item over = hit(event.getX(), event.getY());
            canvas.setCursor(over != null ? Cursor.HAND : Cursor.DEFAULT);
            if (!same(over, hovered)) {
                hovered = over;
                paint();
            }
        });
        canvas.setOnMouseExited(event -> {
            hovered = null;
            paint();
        });
        canvas.setOnScroll(this::wheel);
    }

    void show(Network network, ServersMap.Item picked) {
        this.network = network;
        this.picked = picked;
        place();
        String now = String.join(",", placed.keySet());
        if (!now.equals(shape)) {
            shape = now;
            moved = false;
        }
        if (!moved) {
            fitNow();
        }
        paint();
    }

    /** Only for the previews: the light stopped where it is at this many seconds. */
    void freeze(double seconds) {
        frozen = seconds;
        paint();
    }

    /** How long a beat lasts, in seconds. */
    double beat() {
        return beat;
    }

    void fit() {
        moved = false;
        fitNow();
        paint();
    }

    void zoomIn() {
        zoomAround(1.2, getWidth() / 2, getHeight() / 2);
    }

    void zoomOut() {
        zoomAround(1 / 1.2, getWidth() / 2, getHeight() / 2);
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        if (network != null && !laidOut.startsWith(bucket() + "|")) {
            // The map changed shape: the machines are spread again for it.
            place();
        }
        if (!moved) {
            fitNow();
        }
        paint();
    }

    // Where everything goes

    private void place() {
        placed.clear();
        drawn.clear();
        reached.clear();
        names.clear();
        nameRooms.clear();
        if (network == null) {
            return;
        }
        String key = layoutKey();
        if (!key.equals(laidOut)) {
            laidOut = key;
            lay();
        }
        for (Network.Node node : network.nodes) {
            double[] at = spots.get(node.id());
            if (at != null) {
                placed.put(node.id(), new Placed(node, at[0], at[1], radius(node)));
            }
        }
        for (Placed one : placed.values()) {
            growDendrites(one);
        }
        lines();
        placeNames();
    }

    /**
     * Every line as a strand from dendrite to dendrite; two lines between the same machines bend apart. Then the
     * beat: once per beat a signal leaves this computer and goes the way Kubo goes, along its SSH, its links and the
     * bridges, at one speed, so each machine is reached in turn. What comes into a machine, an account or traffic
     * open now, runs toward it and arrives as the signal does. A line that does not answer carries nothing.
     */
    private void lines() {
        drawn.clear();
        reached.clear();
        List<Network.Edge> edges = new ArrayList<>();
        List<Flow.Strand> strands = new ArrayList<>();
        List<Integer> indexes = new ArrayList<>();
        Map<String, Integer> pairs = new HashMap<>();
        for (Network.Edge edge : network.edges) {
            Placed from = placed.get(edge.from());
            Placed to = placed.get(edge.to());
            if (from == null || to == null) {
                continue;
            }
            String pair = edge.from().compareTo(edge.to()) < 0 ? edge.from() + "|" + edge.to()
                    : edge.to() + "|" + edge.from();
            int index = pairs.merge(pair, 1, Integer::sum) - 1;
            edges.add(edge);
            strands.add(strand(from, edge.fromEnd(), to, edge.toEnd(), index));
            indexes.add(index);
        }
        String origin = placed.containsKey(Network.PC) ? Network.PC : centre();
        if (origin != null) {
            reached.put(origin, 0.0);
        }
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int i = 0; i < edges.size(); i++) {
                Network.Edge edge = edges.get(i);
                if (edge.live() && !incoming(edge)) {
                    double travel = strands.get(i).length() / Flow.LIGHT_SPEED;
                    changed |= reach(edge.from(), edge.to(), travel) | reach(edge.to(), edge.from(), travel);
                }
            }
        }
        double[] starts = new double[edges.size()];
        boolean[] against = new boolean[edges.size()];
        for (int i = 0; i < edges.size(); i++) {
            Network.Edge edge = edges.get(i);
            if (!edge.live() || !incoming(edge)) {
                continue;
            }
            double travel = strands.get(i).length() / Flow.LIGHT_SPEED;
            Double from = reached.get(edge.from());
            Double to = reached.get(edge.to());
            starts[i] = to != null ? to - travel : from != null ? from : 0;
            reached.merge(edge.from(), starts[i], Math::min);
            reached.merge(edge.to(), starts[i] + travel, Math::min);
        }
        for (int i = 0; i < edges.size(); i++) {
            Network.Edge edge = edges.get(i);
            if (incoming(edge)) {
                continue;
            }
            Double from = reached.get(edge.from());
            Double to = reached.get(edge.to());
            against[i] = to != null && (from == null || to < from);
            starts[i] = against[i] ? to : from != null ? from : 0;
        }
        double earliest = 0;
        for (double start : starts) {
            earliest = Math.min(earliest, start);
        }
        for (double at : reached.values()) {
            earliest = Math.min(earliest, at);
        }
        double shift = -earliest;
        reached.replaceAll((id, at) -> at + shift);
        beat = MIN_BEAT;
        for (int i = 0; i < edges.size(); i++) {
            Network.Edge edge = edges.get(i);
            Flow.Strand strand = strands.get(i);
            double start = starts[i] + shift;
            double length = strand.length();
            double end = start + (length + Flow.tail(length)) / Flow.LIGHT_SPEED;
            Flow.Strand go = null;
            Flow.Strand back = null;
            if (edge.way() == Network.Way.BRIDGE) {
                // Two cores: one runs from the first server to the other, the other back.
                Flow.Strand one = strand.offset(2.4);
                Flow.Strand other = strand.offset(-2.4).reversed();
                go = against[i] ? other : one;
                back = against[i] ? one : other;
                end += length / Flow.LIGHT_SPEED;
            } else {
                end += (pulses(edge) - 1) * train(length);
            }
            if (edge.live()) {
                beat = Math.max(beat, end + REST);
            }
            drawn.add(new Drawn(edge, strand, indexes.get(i), against[i] ? strand.reversed() : strand, go, back,
                    start));
        }
    }

    /** True when the signal reaches b through a and that is sooner than it did. */
    private boolean reach(String a, String b, double travel) {
        Double from = reached.get(a);
        if (from == null) {
            return false;
        }
        Double to = reached.get(b);
        if (to != null && to <= from + travel + 1e-6) {
            return false;
        }
        reached.put(b, from + travel);
        return true;
    }

    /** A line of what comes into a machine: an account entering, traffic open now. */
    private static boolean incoming(Network.Edge edge) {
        return edge.way() == Network.Way.PEER || edge.way() == Network.Way.FLOW;
    }

    /** How many signals follow one another on a line: one, or one per connection open now, up to three. */
    private static int pulses(Network.Edge edge) {
        return edge.way() == Network.Way.FLOW ? Math.min(3, Math.max(1, edge.count())) : 1;
    }

    /** The time between two signals following one another on a line this long. */
    private static double train(double length) {
        return (Flow.tail(length) + 14) / Flow.LIGHT_SPEED;
    }

    private String centre() {
        for (Placed one : placed.values()) {
            if (one.node.kind() == Network.Kind.CENTRE) {
                return one.node.id();
            }
        }
        return null;
    }

    /**
     * Where each dendrite's name goes: of a few places beside its tip, the one that covers the least of the bodies,
     * the words, the other names and the lines, its own line included, so a name never sits on what it names. The
     * middle one's names are said whole; each other machine's are placed twice, short as always shown, and whole for
     * when it is pointed at.
     */
    private void placeNames() {
        names.clear();
        nameRooms.clear();
        List<double[]> fixed = new ArrayList<>();
        for (Placed one : placed.values()) {
            fixed.add(new double[]{one.x - one.r - 4, one.x + one.r + 4, one.y - one.r - 4, one.y + one.r + 4, 4});
            double[] words = wordsRoom(one);
            if (words != null) {
                fixed.add(words);
            }
            for (Network.Terminal terminal : one.node.terminals()) {
                double[] tip = one.tip(terminal.id());
                if (tip == null) {
                    continue;
                }
                for (double k = 0.35; k <= 1.01; k += 0.325) {
                    double px = one.x + tip[2] * (one.r + STUB * k);
                    double py = one.y + tip[3] * (one.r + STUB * k);
                    fixed.add(new double[]{px - 3, px + 3, py - 3, py + 3, 2});
                }
            }
        }
        for (Drawn line : drawn) {
            double length = line.strand().length();
            for (double d = 0; d <= length; d += 6) {
                double[] point = line.strand().at(d);
                fixed.add(new double[]{point[0] - 2, point[0] + 2, point[1] - 2, point[1] + 2, 2});
            }
        }
        Map<String, List<double[]>> shortByMachine = new HashMap<>();
        List<double[]> taken = new ArrayList<>(fixed);
        for (Placed one : placed.values()) {
            List<double[]> mine = new ArrayList<>();
            for (Network.Terminal terminal : one.node.terminals()) {
                double[] spot = placeName(one, terminal, full(one.node), taken);
                if (spot != null) {
                    names.put(nameKey(one, terminal, false), spot);
                    double[] room = {spot[0] - 3, spot[0] + spot[2] + 3, spot[1] - 8, spot[1] + 8, 3};
                    taken.add(room);
                    mine.add(room);
                    nameRooms.add(room);
                }
            }
            shortByMachine.put(one.node.id(), mine);
        }
        for (Placed one : placed.values()) {
            if (full(one.node)) {
                continue;
            }
            List<double[]> around = new ArrayList<>(fixed);
            shortByMachine.forEach((id, rooms) -> {
                if (!id.equals(one.node.id())) {
                    around.addAll(rooms);
                }
            });
            for (Network.Terminal terminal : one.node.terminals()) {
                double[] spot = placeName(one, terminal, true, around);
                if (spot != null) {
                    names.put(nameKey(one, terminal, true), spot);
                    around.add(new double[]{spot[0] - 3, spot[0] + spot[2] + 3, spot[1] - 8, spot[1] + 8, 3});
                }
            }
        }
    }

    private static String nameKey(Placed one, Network.Terminal terminal, boolean whole) {
        return one.node.id() + "|" + terminal.id() + "|" + whole;
    }

    /** The best of the places beside a dendrite's tip for its name: x, y of the words, and their width. */
    private static double[] placeName(Placed one, Network.Terminal terminal, boolean whole, List<double[]> taken) {
        double[] tip = one.tip(terminal.id());
        if (tip == null) {
            return null;
        }
        double width = terminalWidth(terminal, whole);
        double dx = tip[2];
        double dy = tip[3];
        List<double[]> spots = new ArrayList<>();
        for (double push : new double[]{0, 16}) {
            double tx = tip[0] + dx * push;
            double ty = tip[1] + dy * push;
            if (Math.abs(dx) > 0.3) {
                spots.add(new double[]{dx > 0 ? tx + 7 : tx - 7 - width, ty});
            } else {
                spots.add(new double[]{tx - width / 2, ty + (dy < 0 ? -11 : 11)});
            }
            for (int side = -1; side <= 1; side += 2) {
                double nx = -dy * side;
                double ny = dx * side;
                double ax = tx + nx * 10;
                double ay = ty + ny * 10;
                double x = Math.abs(nx) < 0.35 ? (dx > 0 ? ax + 1 : ax - 1 - width)
                        : (nx > 0 ? ax + 2 : ax - 2 - width);
                spots.add(new double[]{x, ay});
            }
        }
        double[] best = null;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < spots.size(); i++) {
            double[] spot = spots.get(i);
            double[] room = {spot[0] - 2, spot[0] + width + 2, spot[1] - 7, spot[1] + 7};
            double score = i * 6;
            for (double[] other : taken) {
                double w = Math.min(room[1], other[1]) - Math.max(room[0], other[0]);
                double h = Math.min(room[3], other[3]) - Math.max(room[2], other[2]);
                if (w > 0 && h > 0) {
                    score += w * h * other[4];
                }
            }
            if (score < bestScore) {
                bestScore = score;
                best = new double[]{spot[0], spot[1], width};
            }
        }
        return best;
    }

    /** The room a machine's words take under it, or over it: left, right, top, bottom, and how much it counts. */
    private static double[] wordsRoom(Placed one) {
        List<Words> lines = words(one.node, full(one.node));
        if (lines.isEmpty()) {
            return null;
        }
        double height = 0;
        double width = 0;
        for (Words line : lines) {
            height += line.height();
            width = Math.max(width, line.width());
        }
        double near = one.r + 7;
        return one.up ? new double[]{one.x - width / 2 - 6, one.x + width / 2 + 6, one.y - near - height - 2,
                one.y - near, 3}
                : new double[]{one.x - width / 2 - 6, one.x + width / 2 + 6, one.y + near, one.y + near + height + 2,
                3};
    }

    /** Everything the places depend on: when none of it moved, nothing moves. */
    private String layoutKey() {
        StringBuilder key = new StringBuilder(bucket()).append('|');
        for (Network.Node node : network.nodes) {
            key.append(node.id()).append(':').append(node.kind()).append(':').append(node.hop()).append(':')
                    .append(node.name()).append(':').append(node.stateWord()).append(':').append(node.under())
                    .append(':').append(node.system()).append(':').append(node.local()).append(':');
            node.tags().forEach(tag -> key.append(tag.words()).append(','));
            key.append(':');
            node.terminals().forEach(one -> key.append(one.id()).append('=').append(one.label()).append(' ')
                    .append(one.sub()).append(','));
            key.append(';');
        }
        for (Network.Edge edge : network.edges) {
            key.append(edge.from()).append('>').append(edge.to()).append(';');
        }
        return key.toString();
    }

    /** The map's shape, coarsely: wider or taller maps spread the machines differently. */
    private String bucket() {
        return String.valueOf(Math.round(aspect() * 4));
    }

    private double aspect() {
        double w = getWidth();
        double h = getHeight();
        return w > 40 && h > 40 ? Math.max(0.8, Math.min(3.2, w / h)) : 2;
    }

    /**
     * Puts each machine, nearest the middle first: around its wanted angle, at the first place along the way out
     * where it takes no one's room, choosing the one that keeps the whole map the smallest in this map's shape.
     */
    private void lay() {
        spots.clear();
        double aspect = aspect();
        Map<String, String> parents = parents();
        Map<String, Double> wanted = wanted(parents);
        List<Network.Node> order = new ArrayList<>(network.nodes);
        order.sort(Comparator.comparingInt(Network.Node::hop)
                .thenComparingDouble(node -> order(wanted.getOrDefault(node.id(), 0.0))));
        List<double[]> taken = new ArrayList<>();
        double[] bounds = null;
        for (Network.Node node : order) {
            double[] box = box(node, full(node), false);
            double[] over = box(node, full(node), true);
            if (bounds == null) {
                spots.put(node.id(), new double[]{0, 0});
                // The middle one keeps more room around it: every line fans out from it.
                taken.add(new double[]{box[0] - 18, box[1] + 18, box[2] - 22, box[3] + 16});
                bounds = box.clone();
                continue;
            }
            String parent = parents.get(node.id());
            double[] anchor = node.hop() > 1 && parent != null && spots.containsKey(parent) ? spots.get(parent)
                    : new double[]{0, 0};
            double want = wanted.getOrDefault(node.id(), 0.0);
            double reach = node.hop() > 1 ? 84 : 120;
            double[] best = null;
            double bestCost = Double.MAX_VALUE;
            for (double turn = 0; turn <= reach; turn += 4) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    if (turn == 0 && sign > 0) {
                        continue;
                    }
                    double a = Math.toRadians(want + sign * turn);
                    double cos = Math.cos(a);
                    double sin = Math.sin(a);
                    for (double d = 24; d < 4000; d += 8) {
                        double x = anchor[0] + cos * d;
                        double y = anchor[1] + sin * d;
                        double[] at = shifted(upward(node, x, y) ? over : box, x, y);
                        if (!free(at, taken)) {
                            continue;
                        }
                        double width = Math.max(bounds[1], at[1]) - Math.min(bounds[0], at[0]);
                        double height = Math.max(bounds[3], at[3]) - Math.min(bounds[2], at[2]);
                        double cost = Math.max(width / aspect, height) * 0.6 + Math.hypot(x / aspect, y) * 0.8
                                + turn * 1.1 + d * 0.1;
                        if (cost < bestCost) {
                            bestCost = cost;
                            best = new double[]{x, y};
                        }
                        break;
                    }
                }
            }
            if (best == null) {
                best = new double[]{bounds[1] + 200, 0};
            }
            spots.put(node.id(), best);
            double[] at = shifted(upward(node, best[0], best[1]) ? over : box, best[0], best[1]);
            taken.add(at);
            bounds = new double[]{Math.min(bounds[0], at[0]), Math.max(bounds[1], at[1]),
                    Math.min(bounds[2], at[2]), Math.max(bounds[3], at[3])};
        }
    }

    /** The angle each machine would like, from the centre or from the one it is reached through. */
    private Map<String, Double> wanted(Map<String, String> parents) {
        Map<String, Double> wanted = new HashMap<>();
        Map<Integer, List<Network.Node>> rings = new java.util.TreeMap<>();
        for (Network.Node node : network.nodes) {
            rings.computeIfAbsent(node.hop(), key -> new ArrayList<>()).add(node);
        }
        for (Map.Entry<Integer, List<Network.Node>> ring : rings.entrySet()) {
            int hop = ring.getKey();
            List<Network.Node> on = new ArrayList<>(ring.getValue());
            if (hop == 0) {
                on.forEach(node -> wanted.put(node.id(), -90.0));
            } else if (hop == 1) {
                // The way back to this computer goes left; the others share the rest of the turn.
                // Spread evenly around an ellipse as wide as the map: more of them to the sides, where the room is.
                on.sort((a, b) -> Boolean.compare(towardPc(b.id(), parents), towardPc(a.id(), parents)));
                double step = 2 * Math.PI / on.size();
                double wide = aspect() * 0.9;
                for (int i = 0; i < on.size(); i++) {
                    double a = Math.PI + i * step;
                    wanted.put(on.get(i).id(), Math.toDegrees(Math.atan2(Math.sin(a), Math.cos(a) * wide)));
                }
            } else {
                Map<String, List<Network.Node>> children = new LinkedHashMap<>();
                for (Network.Node node : on) {
                    children.computeIfAbsent(parents.getOrDefault(node.id(), ""), key -> new ArrayList<>())
                            .add(node);
                }
                for (Map.Entry<String, List<Network.Node>> family : children.entrySet()) {
                    double base = wanted.getOrDefault(family.getKey(), 0.0);
                    List<Network.Node> kids = family.getValue();
                    for (int i = 0; i < kids.size(); i++) {
                        wanted.put(kids.get(i).id(), base + (i - (kids.size() - 1) / 2.0) * 30);
                    }
                }
            }
        }
        return wanted;
    }

    /** Machines are put in turn from the left, the way back to this computer first. */
    private static double order(double angle) {
        double a = (angle - 180) % 360;
        return a < 0 ? a + 360 : a;
    }

    private static double[] shifted(double[] box, double x, double y) {
        return new double[]{x + box[0], x + box[1], y + box[2], y + box[3]};
    }

    private static boolean free(double[] at, List<double[]> taken) {
        for (double[] other : taken) {
            if (at[0] < other[1] + APART_X && at[1] > other[0] - APART_X && at[2] < other[3] + APART_Y
                    && at[3] > other[2] - APART_Y) {
                return false;
            }
        }
        return true;
    }

    /**
     * True when a machine stands above the centre: its words go over it, so the side facing the centre is left to its
     * dendrites and the lines.
     */
    private static boolean upward(Network.Node node, double x, double y) {
        if (node.kind() == Network.Kind.CENTRE || y >= 0) {
            return false;
        }
        double angle = Math.toDegrees(Math.atan2(y, x));
        return angle > -150 && angle < -30;
    }

    /** The middle one always says everything: the others say who Kubo is there and what they are. */
    private static boolean full(Network.Node node) {
        return node.kind() == Network.Kind.CENTRE;
    }

    /** The body's size says what the machine is, whatever its name. */
    private static double radius(Network.Node node) {
        return switch (node.kind()) {
            case CENTRE -> 30;
            case SERVER -> 21;
            case PC -> 19;
            case GHOST -> 17;
        };
    }

    /** The room a machine takes: its body, its dendrites and their names, and its words under it or over it. */
    private static double[] box(Network.Node node, boolean full, boolean up) {
        double r = radius(node);
        double side = r + 6;
        double top = r + 6;
        if (!node.terminals().isEmpty()) {
            double label = 0;
            for (Network.Terminal terminal : node.terminals()) {
                label = Math.max(label, terminalWidth(terminal, full));
            }
            side = r + STUB + 10 + label;
            top = r + STUB + 20;
        }
        double bottom = r + 8;
        for (Words line : words(node, full)) {
            bottom += line.height();
            side = Math.max(side, line.width() / 2 + 7);
        }
        return up ? new double[]{-side, side, -bottom, top} : new double[]{-side, side, -top, bottom};
    }

    private static double terminalWidth(Network.Terminal terminal, boolean full) {
        return Flow.width(terminal.label(), SMALL)
                + (full && !terminal.sub().isEmpty() ? Flow.width(terminal.sub(), TINY) + 6 : 0);
    }

    /**
     * The words under a body, in the order they are written: its name and its state, who Kubo is there, what it is,
     * its tags, and for the middle one the ports only it reaches.
     */
    private static List<Words> words(Network.Node node, boolean full) {
        List<Words> lines = new ArrayList<>();
        boolean centre = node.kind() == Network.Kind.CENTRE;
        Font font = centre ? NAME_CENTRE : NAME;
        List<Piece> name = new ArrayList<>();
        name.add(new Piece(Flow.fit(node.name(), font, 200), font,
                node.kind() == Network.Kind.GHOST ? MUTED : TEXT));
        if (!node.stateWord().isEmpty()) {
            name.add(new Piece("  " + node.stateWord(), SMALL, node.state()));
        }
        lines.add(line(name, centre ? 21 : 19));
        if (!node.under().isEmpty()) {
            lines.add(line(List.of(new Piece(Flow.fit(node.under(), SMALL, 250), SMALL, MUTED)), 15));
        }
        if (full && !node.system().isEmpty()) {
            lines.add(line(List.of(new Piece(Flow.fit(node.system(), TINY, 270), TINY, QUIET)), 14));
        }
        if (!node.tags().isEmpty()) {
            List<Piece> tags = new ArrayList<>();
            for (Network.Tag tag : node.tags()) {
                if (!tags.isEmpty()) {
                    tags.add(new Piece("  ·  ", TINY, QUIET));
                }
                tags.add(new Piece(tag.words(), TINY, tag.colour()));
            }
            lines.add(line(tags, 15));
        }
        String local = node.local() + (node.more() > 0 ? (node.local().isEmpty() ? "" : "   ") + "+" + node.more()
                : "");
        if (full && !local.isEmpty()) {
            lines.add(line(List.of(new Piece(Flow.fit(local, TINY, 270), TINY, QUIET)), 14));
        }
        return lines;
    }

    private static Words line(List<Piece> pieces, double height) {
        double width = 0;
        for (Piece piece : pieces) {
            width += Flow.width(piece.text(), piece.font());
        }
        return new Words(List.copyOf(pieces), height, width);
    }

    /** The machine each one is reached through on the way out from the centre. */
    private Map<String, String> parents() {
        Map<String, String> parents = new HashMap<>();
        Map<String, Integer> hops = new HashMap<>();
        network.nodes.forEach(node -> hops.put(node.id(), node.hop()));
        for (Network.Node node : network.nodes) {
            for (Network.Edge edge : network.edges) {
                String other = edge.from().equals(node.id()) ? edge.to() : edge.to().equals(node.id())
                        ? edge.from() : null;
                if (other != null && hops.getOrDefault(other, 99) == node.hop() - 1) {
                    parents.putIfAbsent(node.id(), other);
                }
            }
        }
        return parents;
    }

    private boolean towardPc(String id, Map<String, String> parents) {
        for (String at = Network.PC; at != null; at = parents.get(at)) {
            if (at.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The dendrites of a machine: each one lines arrive at points to where they come from; the others fill the widest
     * gaps left, on the side away from the centre first. None grows under the body, where its words are.
     */
    private void growDendrites(Placed spot) {
        Map<String, List<Double>> toward = new LinkedHashMap<>();
        for (Network.Edge edge : network.edges) {
            boolean leaves = edge.from().equals(spot.node.id());
            boolean arrives = edge.to().equals(spot.node.id());
            String end = leaves ? edge.fromEnd() : arrives ? edge.toEnd() : null;
            if (end == null) {
                continue;
            }
            Placed other = placed.get(leaves ? edge.to() : edge.from());
            if (other == null) {
                continue;
            }
            toward.computeIfAbsent(end, key -> new ArrayList<>())
                    .add(Math.toDegrees(Math.atan2(other.y - spot.y, other.x - spot.x)));
        }
        List<double[]> fixed = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, List<Double>> one : toward.entrySet()) {
            double sx = 0;
            double sy = 0;
            for (double a : one.getValue()) {
                sx += Math.cos(Math.toRadians(a));
                sy += Math.sin(Math.toRadians(a));
            }
            names.add(one.getKey());
            fixed.add(new double[]{names.size() - 1, allowed(Math.toDegrees(Math.atan2(sy, sx)), spot.up)});
        }
        double gap = spot.node.kind() == Network.Kind.CENTRE ? 24 : 26;
        for (int round = 0; round < 40 && fixed.size() > 1; round++) {
            fixed.sort((a, b) -> Double.compare(norm(a[1]), norm(b[1])));
            for (int i = 0; i + 1 < fixed.size(); i++) {
                double apart = norm(fixed.get(i + 1)[1]) - norm(fixed.get(i)[1]);
                if (apart < gap) {
                    fixed.get(i)[1] = allowed(norm(fixed.get(i)[1]) - (gap - apart) / 2, spot.up);
                    fixed.get(i + 1)[1] = allowed(norm(fixed.get(i + 1)[1]) + (gap - apart) / 2, spot.up);
                }
            }
        }
        List<Double> taken = new ArrayList<>();
        for (double[] one : fixed) {
            spot.angles.put(names.get((int) one[0]), one[1]);
            taken.add(one[1]);
        }
        double outward = spot.angle;
        for (Network.Terminal terminal : spot.node.terminals()) {
            if (spot.angles.containsKey(terminal.id())) {
                continue;
            }
            double best = outward;
            double bestRoom = -1;
            for (double a = -180; a < 180; a += 3) {
                if (inKept(a, spot.up)) {
                    continue;
                }
                double room = 360;
                for (double other : taken) {
                    room = Math.min(room, distance(a, other));
                }
                double score = Math.min(room, 60) - distance(a, outward) * 0.08;
                if (score > bestRoom) {
                    bestRoom = score;
                    best = a;
                }
            }
            spot.angles.put(terminal.id(), best);
            taken.add(best);
        }
    }

    /** True when the angle falls where the words are: under the body, or over it when they are written up. */
    private static boolean inKept(double angle, boolean up) {
        double a = up ? -norm(angle) : norm(angle);
        return a > KEEP_FROM && a < KEEP_TO;
    }

    /** The angle moved out of the sector kept for the words, to its nearer edge. */
    private static double allowed(double angle, boolean up) {
        double a = up ? -norm(angle) : norm(angle);
        if (a > KEEP_FROM && a < KEEP_TO) {
            a = a < 90 ? KEEP_FROM : KEEP_TO;
        }
        return up ? -a : a;
    }

    /** An angle between -180 and 180. */
    private static double norm(double angle) {
        double a = angle % 360;
        if (a > 180) {
            a -= 360;
        }
        if (a <= -180) {
            a += 360;
        }
        return a;
    }

    private static double distance(double a, double b) {
        return Math.abs(norm(a - b));
    }

    // The camera

    private void fitNow() {
        double w = getWidth();
        double h = getHeight();
        if (w < 40 || h < 40 || placed.isEmpty()) {
            return;
        }
        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        for (Placed one : placed.values()) {
            left = Math.min(left, one.x + one.box[0]);
            right = Math.max(right, one.x + one.box[1]);
            top = Math.min(top, one.y + one.box[2]);
            bottom = Math.max(bottom, one.y + one.box[3]);
        }
        // The counts take the top edge, the camera the bottom one.
        double fit = Math.min((w - 28) / (right - left), (h - 66) / (bottom - top));
        scale = Math.max(0.3, Math.min(1.45, fit));
        offsetX = w / 2 - scale * (left + right) / 2;
        offsetY = 30 + (h - 66) / 2 - scale * (top + bottom) / 2;
    }

    private void zoomAround(double factor, double x, double y) {
        double next = Math.max(0.3, Math.min(2.4, scale * factor));
        double worldX = (x - offsetX) / scale;
        double worldY = (y - offsetY) / scale;
        scale = next;
        offsetX = x - worldX * scale;
        offsetY = y - worldY * scale;
        moved = true;
        paint();
    }

    private void wheel(ScrollEvent event) {
        if (event.getDeltaY() == 0) {
            return;
        }
        zoomAround(event.getDeltaY() > 0 ? 1.12 : 1 / 1.12, event.getX(), event.getY());
        event.consume();
    }

    private void press(MouseEvent event) {
        pressX = event.getX();
        pressY = event.getY();
        pressOffsetX = offsetX;
        pressOffsetY = offsetY;
        dragging = false;
    }

    private void drag(MouseEvent event) {
        if (!dragging && Math.hypot(event.getX() - pressX, event.getY() - pressY) < 4) {
            return;
        }
        dragging = true;
        canvas.setCursor(Cursor.MOVE);
        offsetX = pressOffsetX + event.getX() - pressX;
        offsetY = pressOffsetY + event.getY() - pressY;
        moved = true;
        paint();
    }

    private void release(MouseEvent event) {
        if (dragging) {
            dragging = false;
            canvas.setCursor(Cursor.DEFAULT);
            return;
        }
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        ServersMap.Item item = hit(event.getX(), event.getY());
        if (item == null && event.getClickCount() == 2) {
            fit();
            return;
        }
        if (item != null) {
            pick.accept(item);
        }
    }

    // The pointer

    private ServersMap.Item hit(double screenX, double screenY) {
        if (network == null) {
            return null;
        }
        double x = (screenX - offsetX) / scale;
        double y = (screenY - offsetY) / scale;
        for (Placed one : placed.values()) {
            for (Network.Terminal terminal : one.node.terminals()) {
                double[] tip = one.tip(terminal.id());
                if (tip != null && Math.hypot(x - tip[0], y - tip[1]) < 9) {
                    return terminal.item();
                }
            }
        }
        for (Placed one : placed.values()) {
            boolean words = one.up ? y < one.y - one.r && y > one.y + one.box[2]
                    : y > one.y + one.r && y < one.y + one.box[3];
            if (Math.hypot(x - one.x, y - one.y) < one.r + 4
                    || Math.abs(x - one.x) < Math.min(130, -one.box[0]) && words) {
                return one.node.item();
            }
        }
        Drawn best = null;
        double bestDistance = 7 / scale;
        for (Drawn line : drawn) {
            double d = line.strand().distanceTo(x, y);
            if (d < bestDistance) {
                bestDistance = d;
                best = line;
            }
        }
        return best == null ? null : best.edge().item();
    }

    private static boolean same(ServersMap.Item a, ServersMap.Item b) {
        return a == null ? b == null : a.equals(b);
    }

    // Drawing

    private void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setTransform(1, 0, 0, 1, 0, 0);
        gc.clearRect(0, 0, w, h);
        if (network == null || w < 40 || h < 40) {
            return;
        }
        double t = frozen >= 0 ? frozen : System.nanoTime() / 1e9;
        beatNow = (t % beat + beat) % beat;
        gc.setTransform(scale, 0, 0, scale, offsetX, offsetY);
        gc.setTextBaseline(VPos.CENTER);

        Focus focus = focus(picked != null ? picked : hovered);
        for (Drawn line : drawn) {
            gc.setGlobalAlpha(focus == null || focus.edges.contains(line.edge()) ? 1 : 0.16);
            edge(gc, line, beatNow);
        }
        gc.setGlobalAlpha(1);
        List<double[]> labels = new ArrayList<>(nameRooms);
        for (Drawn line : drawn) {
            gc.setGlobalAlpha(focus == null || focus.edges.contains(line.edge()) ? 1 : 0.2);
            edgeLabel(gc, line.edge(), line.strand(), labels);
        }
        // The machine pointed at or picked says everything, over the others.
        List<Placed> last = new ArrayList<>();
        for (Placed one : placed.values()) {
            if (told(one, focus)) {
                last.add(one);
                continue;
            }
            gc.setGlobalAlpha(focus == null || focus.nodes.contains(one.node.id()) ? 1 : 0.22);
            node(gc, one, focus, full(one.node));
        }
        for (Placed one : last) {
            gc.setGlobalAlpha(1);
            node(gc, one, focus, true);
        }
        gc.setGlobalAlpha(1);
        gc.setTransform(1, 0, 0, 1, 0, 0);
    }

    /** True when this machine is the one pointed at or picked, and is not the middle one: it says everything. */
    private boolean told(Placed one, Focus focus) {
        if (full(one.node)) {
            return false;
        }
        return focus != null && one.node.id().equals(focus.machine)
                || hovered != null && hovered.equals(one.node.item());
    }

    /** What the pick or the pointer is about: the rest dims. */
    private record Focus(Set<String> nodes, Set<Network.Edge> edges, String machine, String terminal) {
    }

    private Focus focus(ServersMap.Item item) {
        if (item == null) {
            return null;
        }
        Set<String> nodes = new HashSet<>();
        Set<Network.Edge> edges = new HashSet<>();
        String machine = null;
        String terminal = null;
        if (item instanceof ServersMap.Machine m && placed.containsKey(m.id())) {
            machine = m.id();
        } else if (item instanceof ServersMap.Port port) {
            machine = port.id();
            terminal = "tcp:" + port.port();
        } else {
            for (Placed one : placed.values()) {
                if (item.equals(one.node.item())) {
                    machine = one.node.id();
                }
            }
        }
        for (Network.Edge edge : network.edges) {
            boolean touches = machine != null && (edge.from().equals(machine) || edge.to().equals(machine));
            if (terminal != null) {
                touches = edge.to().equals(machine) && terminal.equals(edge.toEnd())
                        || edge.from().equals(machine) && terminal.equals(edge.fromEnd());
            }
            if (item.equals(edge.item()) || touches) {
                edges.add(edge);
                nodes.add(edge.from());
                nodes.add(edge.to());
            }
        }
        if (machine != null) {
            nodes.add(machine);
        }
        return new Focus(nodes, edges, machine, terminal);
    }

    /** A strand between two machines: out of one dendrite in its direction, into the other the same way. */
    private static Flow.Strand strand(Placed from, String fromEnd, Placed to, String toEnd, int index) {
        double[] a = from.tip(fromEnd);
        double[] b = to.tip(toEnd);
        if (a == null) {
            a = edgePoint(from, to);
        }
        if (b == null) {
            b = edgePoint(to, from);
        }
        double distance = Math.hypot(b[0] - a[0], b[1] - a[1]);
        double reach = Math.max(28, Math.min(150, distance * 0.34));
        double bend = index == 0 ? 0 : (index % 2 == 1 ? 1 : -1) * (14 + 10 * (index / 2));
        double nx = -(b[1] - a[1]) / Math.max(1, distance);
        double ny = (b[0] - a[0]) / Math.max(1, distance);
        return Flow.Strand.cubic(a[0], a[1], a[0] + a[2] * reach + nx * bend, a[1] + a[3] * reach + ny * bend,
                b[0] + b[2] * reach + nx * bend, b[1] + b[3] * reach + ny * bend, b[0], b[1]);
    }

    /** Where a line without a dendrite leaves a body: its edge, facing the other machine. */
    private static double[] edgePoint(Placed from, Placed to) {
        double a = Math.atan2(to.y - from.y, to.x - from.x);
        return new double[]{from.x + Math.cos(a) * (from.r + 3), from.y + Math.sin(a) * (from.r + 3), Math.cos(a),
                Math.sin(a)};
    }

    /** A line: its sheath, its core or two, and the signal running along it when it is in the beat. */
    private void edge(GraphicsContext gc, Drawn line, double now) {
        Network.Edge edge = line.edge();
        Flow.Strand strand = line.strand();
        boolean lit = edge.live();
        Color colour = edge.colour();
        double tail = Flow.tail(strand.length());
        double since = now - line.start();
        if (edge.way() == Network.Way.BRIDGE) {
            sheath(gc, strand, colour, lit, 7);
            core(gc, line.go(), colour, lit, edge.dashed());
            core(gc, line.back(), colour, lit, edge.dashed());
            if (lit) {
                signal(gc, line.go(), colour, since, tail);
                signal(gc, line.back(), colour, since - strand.length() / Flow.LIGHT_SPEED, tail);
            }
            if (colour.equals(Network.colour(com.kubo.bridge.Bridge.State.DOWN))) {
                double[] middle = strand.middle();
                Flow.stop(gc, middle[0], middle[1] - 12, colour);
            }
            return;
        }
        sheath(gc, strand, colour, lit, 3.6);
        core(gc, strand, colour, lit, edge.dashed());
        if (lit) {
            double gap = train(strand.length());
            for (int i = 0; i < pulses(edge); i++) {
                signal(gc, line.run(), colour, since - i * gap, tail);
            }
        }
    }

    /** The signal this many seconds after it entered a line: nothing before it enters or once it has left. */
    private static void signal(GraphicsContext gc, Flow.Strand strand, Color colour, double seconds, double tail) {
        double head = seconds * Flow.LIGHT_SPEED;
        if (head > 0 && head < strand.length() + tail) {
            Flow.pulse(gc, strand, head, tail, colour);
        }
    }

    private static void sheath(GraphicsContext gc, Flow.Strand strand, Color colour, boolean lit, double width) {
        gc.setLineDashes();
        gc.setStroke(colour.deriveColor(0, 1, 1, lit ? 0.09 : 0.05));
        gc.setLineWidth(width);
        strand.stroke(gc);
    }

    private static void core(GraphicsContext gc, Flow.Strand strand, Color colour, boolean lit, boolean dashed) {
        gc.setStroke(colour.deriveColor(0, 1, 1, lit ? 0.62 : 0.34));
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(4, 5);
        }
        strand.stroke(gc);
        gc.setLineDashes();
    }

    /** How lit a machine's ring is: fully when the signal has just reached it, fading after. */
    private double fire(String id) {
        Double at = reached.get(id);
        if (at == null || beatNow < 0) {
            return 0;
        }
        double since = beatNow - at;
        return since >= 0 && since < FIRE ? 1 - since / FIRE : 0;
    }

    /**
     * A line's name in its pill, on the line where it covers no machine and no other name: as near its middle as
     * that allows.
     */
    private void edgeLabel(GraphicsContext gc, Network.Edge edge, Flow.Strand strand, List<double[]> labels) {
        // A bridge is named by the interfaces at its two ends, an SSH line by the port it lands on.
        if (edge.label().isEmpty() || edge.way() == Network.Way.SSH || edge.way() == Network.Way.BRIDGE) {
            return;
        }
        gc.setFont(TINY);
        double width = Flow.width(edge.label(), TINY) + 12;
        double lift = edge.way() == Network.Way.BRIDGE ? 13 : 0;
        double[] at = null;
        double[] first = null;
        for (int step = 0; step <= 8 && at == null; step++) {
            for (int sign = -1; sign <= 1 && at == null; sign += 2) {
                if (step == 0 && sign > 0) {
                    continue;
                }
                double[] point = strand.at(strand.length() * (0.5 + sign * step * 0.05));
                double[] pill = {point[0] - width / 2, point[0] + width / 2, point[1] - lift - 8,
                        point[1] - lift + 8};
                if (first == null) {
                    first = pill;
                }
                if (clear(pill, labels)) {
                    at = pill;
                }
            }
        }
        if (at == null) {
            at = first;
        }
        labels.add(at);
        double x = (at[0] + at[1]) / 2;
        double y = (at[2] + at[3]) / 2;
        gc.setFill(WELL);
        gc.fillRoundRect(at[0], at[2], width, 16, 3, 3);
        gc.setStroke(edge.colour().deriveColor(0, 1, 1, 0.55));
        gc.setLineWidth(1);
        gc.strokeRoundRect(at[0] + 0.5, at[2] + 0.5, width - 1, 15, 3, 3);
        gc.setFill(edge.colour());
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(edge.label(), x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    /** True when a pill covers no machine, no dendrite's name and no other pill. */
    private boolean clear(double[] pill, List<double[]> labels) {
        for (double[] other : labels) {
            if (pill[0] < other[1] + 4 && pill[1] > other[0] - 4 && pill[2] < other[3] + 3
                    && pill[3] > other[2] - 3) {
                return false;
            }
        }
        for (Placed one : placed.values()) {
            double[] box = shifted(one.box, one.x, one.y);
            if (pill[0] < box[1] && pill[1] > box[0] && pill[2] < box[3] && pill[3] > box[2]) {
                return false;
            }
        }
        return true;
    }

    private void node(GraphicsContext gc, Placed one, Focus focus, boolean full) {
        Network.Node node = one.node;
        boolean ghost = node.kind() == Network.Kind.GHOST;
        boolean picks = picked != null && (picked.equals(node.item()) || picked instanceof ServersMap.Machine m
                && m.id().equals(node.id()));
        boolean pointed = hovered != null && hovered.equals(node.item());

        // Dendrites first, under the body.
        for (Network.Terminal terminal : node.terminals()) {
            double[] tip = one.tip(terminal.id());
            if (tip == null) {
                continue;
            }
            boolean on = focus != null && terminal.id().equals(focus.terminal) && node.id().equals(focus.machine)
                    || hovered != null && hovered.equals(terminal.item());
            Color colour = terminal.colour();
            double sx = one.x + tip[2] * (one.r + 1);
            double sy = one.y + tip[3] * (one.r + 1);
            gc.setStroke(colour.deriveColor(0, 1, 1, on ? 0.95 : 0.5));
            gc.setLineWidth(on ? 1.4 : 1);
            gc.strokeLine(sx, sy, tip[0], tip[1]);
            if (terminal.id().startsWith("tcp:")) {
                gc.setFill(WELL);
                gc.fillOval(tip[0] - 3.2, tip[1] - 3.2, 6.4, 6.4);
                gc.setStroke(colour);
                gc.strokeOval(tip[0] - 3.2, tip[1] - 3.2, 6.4, 6.4);
            } else {
                gc.setFill(WELL);
                gc.fillRect(tip[0] - 3, tip[1] - 3, 6, 6);
                gc.setStroke(colour);
                gc.strokeRect(tip[0] - 3, tip[1] - 3, 6, 6);
            }
            boolean whole = full || on;
            double[] spot = names.get(nameKey(one, terminal, whole && !full(node)));
            terminalWords(gc, spot, terminal, on, whole);
        }

        // The body: a ring in its state's colour around a thin sign of what the machine is. The middle one has a
        // second ring; another lights for a moment as the signal reaches it.
        Color state = node.state();
        double r = one.r;
        boolean centre = node.kind() == Network.Kind.CENTRE;
        gc.setFill(WELL);
        gc.fillOval(one.x - r, one.y - r, r * 2, r * 2);
        if (picks || pointed) {
            gc.setFill(state.deriveColor(0, 1, 1, picks ? 0.16 : 0.08));
            gc.fillOval(one.x - r, one.y - r, r * 2, r * 2);
        }
        double fire = fire(node.id());
        double halo = (centre ? 0.3 : 0) + 0.5 * fire * fire;
        if (halo > 0.01) {
            gc.setStroke(state.deriveColor(0, 1, 1, Math.min(1, halo)));
            gc.setLineWidth(1);
            gc.strokeOval(one.x - r - 5, one.y - r - 5, (r + 5) * 2, (r + 5) * 2);
        }
        gc.setStroke(state.deriveColor(0, 1, 1, ghost ? 0.5 : 0.95));
        gc.setLineWidth(picks ? 2 : 1.3);
        if (ghost) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeOval(one.x - r, one.y - r, r * 2, r * 2);
        gc.setLineDashes();
        double size = r * (centre ? 0.9 : 0.86);
        Glyph.drawThin(gc, node.kind() == Network.Kind.PC ? Glyph.Kind.LAPTOP : Glyph.Kind.SERVER,
                one.x - size / 2, one.y - size / 2, size, ghost ? QUIET : state);

        // Its words, under it, or over it when it stands above the centre, the name nearest the body, on one plate
        // that keeps them readable over the lines passing behind. Only the middle one says its system and its local
        // ports here; the others say them in the panel.
        List<Words> lines = words(node, full(node));
        double height = 0;
        double width = 0;
        for (Words line : lines) {
            height += line.height();
            width = Math.max(width, line.width());
        }
        double near = r + 7;
        double top = one.up ? one.y - near - height - 2 : one.y + near;
        gc.setFill(GROUND);
        gc.fillRoundRect(one.x - width / 2 - 6, top, width + 12, height + 2, 6, 6);
        double y = one.up ? one.y - near - 1 : one.y + near + 1;
        gc.setTextAlign(TextAlignment.LEFT);
        for (Words line : lines) {
            double middle = one.up ? y - line.height() / 2 : y + line.height() / 2;
            double x = one.x - line.width() / 2;
            for (Piece piece : line.pieces()) {
                gc.setFont(piece.font());
                gc.setFill(piece.colour());
                gc.fillText(piece.text(), x, middle);
                x += Flow.width(piece.text(), piece.font());
            }
            y += one.up ? -line.height() : line.height();
        }
    }

    /** A dendrite's name where it was placed, and what runs there too when it is said whole. */
    private static void terminalWords(GraphicsContext gc, double[] spot, Network.Terminal terminal, boolean on,
                                      boolean full) {
        if (spot == null) {
            return;
        }
        String main = terminal.label();
        String sub = full ? terminal.sub() : "";
        gc.setFont(SMALL);
        double mainWidth = Flow.width(main, SMALL);
        double total = mainWidth + (sub.isEmpty() ? 0 : Flow.width(sub, TINY) + 6);
        double x = spot[0];
        double y = spot[1];
        gc.setFill(GROUND);
        gc.fillRect(x - 2, y - 7, total + 4, 14);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFill(on ? TEXT : terminal.colour());
        gc.fillText(main, x, y);
        if (!sub.isEmpty()) {
            gc.setFont(TINY);
            gc.setFill(on ? MUTED : QUIET);
            gc.fillText(sub, x + mainWidth + 6, y);
        }
    }
}
