package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.Gate;
import com.kubo.ui.network.AppRoad.In;
import com.kubo.ui.network.AppRoad.Site;
import com.kubo.ui.network.AppRoad.Stop;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * A program where it stands. From the left who comes to it: the internet, through the firewall and the program that knows
 * its name, or a program beside it. Then the program itself, a cabinet with its ports in the wall, and on the right what
 * it calls. What is inside the cabinet and what is under the picture is for whoever draws one to say.
 */
public abstract class RoadPicture extends ClickMap {

    /** The port of a way that comes by none: a timer that starts a program, or a service that stops with it. */
    public static final int NO_PORT = 0;

    /**
     * Where everything stands for one width.
     *
     * @param tight  true on a small card, where less is said and lines are short
     * @param origin the middle of where people come from, or -1 when nobody comes from outside
     * @param wall   the edge of the server
     * @param stops  where the programs on the way start, with how much room they have
     * @param left   the wall of the program, with how wide it is
     * @param calls  where what it calls starts, with how much room it has
     * @param lanes  each way in, from the top of the band
     * @param more   where it is said that there are others
     * @param body   how tall the program is
     * @param tall   how tall the band is
     */
    public record Plan(boolean tight, double origin, double wall, double stops, double stopsWide, double left, double wide,
                       double calls, double callsWide, List<Lane> lanes, double more, double body, double tall) {

        /** Where the lines arrive, in front of its ports. */
        public double door() {
            return left - HALF;
        }
    }

    /**
     * One way in, where it is drawn.
     *
     * @param y     its line
     * @param from  where it leaves for the port: the firewall, or the end of the name of the program on the way
     * @param words what is said of the firewall, on one line or two
     * @param first where the first of them is
     * @param texts all that is written on it, for the lines to go round
     */
    public record Lane(In way, double y, double from, List<String> words, Text first, List<Text> texts) {

        private Lane lower(double by) {
            return new Lane(way, y + by, from, words, first.lower(by), texts.stream().map(text -> text.lower(by)).toList());
        }
    }

    /** Where some words are: their two ends, and the middle of their line. */
    public record Text(double from, double to, double y) {

        private Text lower(double by) {
            return new Text(from, to, y + by);
        }
    }

    protected static final double TOP = 8;
    /** Under the band, before what is under the picture. */
    protected static final double APART = 10;
    /** The most that is added to it in a tile taller than the picture. */
    private static final double OPEN = 36;
    protected static final double HALF = MapSigns.SOCKET / 2;
    private static final double SITE = 14;
    private static final int SITES = 3;
    /** The line of a process among others, and that of one figure of a program that has only one. */
    protected static final double ROW = 20;
    protected static final double NEXT = 27;
    private static final int CALLS = 6;
    private static final int WAYS = 6;
    /** From one of its ports to the next, and how many are drawn. */
    private static final double DOOR = 24;
    private static final int DOORS = 6;
    private static final double MOST_WIDE = 440;
    /** The most room a name of a place gets, on one line. */
    private static final double PLACE = 110;
    /** Under this a bar or a graph says nothing any more: the number stays alone. */
    protected static final double SHORTEST = 20;
    /** The most room for what is said of the firewall before it goes on two lines, on a small card. */
    private static final double ONE_LINE = 132;
    /** Where words start after the line of the firewall. */
    private static final double BESIDE = 11;
    /** Half of the curve at the end of a line, which is shorter for one that has its words over it. */
    private static final double BEND = 60;
    private static final double BEND_SAID = 40;
    protected static final Font TITLE = Font.font("Consolas", FontWeight.BOLD, 14);

    private AppRoad road;
    private boolean reading;

    protected RoadPicture() {
        super(true);
    }

    /**
     * @param road    the way to it, null while the network is not read
     * @param reading true while it is being read, or about to be
     */
    protected final void road(AppRoad road, boolean reading) {
        this.road = road;
        this.reading = reading;
    }

    protected final AppRoad road() {
        return road;
    }

    // What is drawn

    /** False when there is no program to draw. */
    protected abstract boolean here();

    /** The ports it answers on, besides those the network was read for. */
    protected abstract List<Integer> held();

    /** The port it is told to answer on, when nothing answers there; 0 for none. */
    protected int given() {
        return 0;
    }

    /** Known to answer on nothing. */
    protected abstract boolean silent();

    /** It may answer on some port, and only root is told which. */
    protected boolean hidden() {
        return false;
    }

    /** What is said beside one of its ports in its wall, empty for nothing: that it is one of UDP. */
    protected String beside(int port) {
        return "";
    }

    /** How it is now, on the edge of its cabinet. */
    protected abstract Color ink();

    /** How much of that colour the edge has. */
    protected double edge() {
        return 0.5;
    }

    /** How tall what is in its cabinet is, at this width. */
    protected abstract double inside(double wide);

    protected abstract void inside(GraphicsContext gc, double left, double right, double y, double wide);

    /** Its name and what goes with it, on the edge of its cabinet, which starts at x and is that wide. */
    protected abstract void title(GraphicsContext gc, double x, double y, double wide);

    /** How tall what is under the picture is. */
    protected abstract double under();

    protected abstract void under(GraphicsContext gc, double left, double right, double top, double t);

    /** Goes to a program on the way, null when there is nowhere to go. */
    protected abstract Runnable to(Stop stop);

    /** Opens an address people type, null when nothing does. */
    protected abstract java.util.function.Consumer<String> opens();

    /** What reads the names the account may not see, null when there is no more to know. */
    protected abstract Runnable root();

    @Override
    protected double content(double width) {
        return here() ? plan(width).tall() + APART + under() : 0;
    }

    /** How tall it is at this width, for the screen to give it that much. */
    public final double needed(double width) {
        return content(Math.max(120, width));
    }

    // The plan

    /** The ways that are drawn: a program the whole server calls has more than there is room for. */
    private List<In> ways() {
        List<In> all = road == null ? List.of() : road.ways();
        return all.size() > WAYS ? all.subList(0, WAYS - 1) : all;
    }

    /** What is said in front of one that listens on nothing. The port it is given stays in its wall: the words lead to it. */
    private String unheard() {
        return hidden() ? t("ports") + " · " + t("needs root") : doors().isEmpty() ? t("listens on no port")
                : t("does not listen on");
    }

    /** Where these words are, in front of its wall or of the port that is in it; null when nothing is to be said. */
    public final Text front(Plan plan, double top) {
        if (road == null || !silent() && !hidden() || !ways().isEmpty()) {
            return null;
        }
        double to = doors().isEmpty() ? plan.left() - 16 : plan.door() - 10;
        return new Text(to - width(unheard(), SMALL), to, middle(plan, top));
    }

    /** Where what is inside starts: after the sockets in its wall and what is said beside them. */
    private double indent() {
        List<Integer> sockets = doors().stream().filter(port -> port != NO_PORT).toList();
        double beside = sockets.stream().mapToDouble(port -> width(beside(port), SMALL)).max().orElse(0);
        return sockets.isEmpty() ? 16 : HALF + 12 + (beside > 0 ? beside + 6 : 0);
    }

    /** How much room there is in a cabinet that wide. */
    protected final double room(double wide) {
        return wide - indent() - 14;
    }

    private double body(double wide) {
        int all = doors().size();
        return 16 + Math.max(inside(wide) + 8, DOOR * (shown(all) + (shown(all) < all ? 1 : 0)));
    }

    /** Every port it has or is given: those that ways lead to first and in the same order, for their lines not to cross. */
    private List<Integer> doors() {
        Set<Integer> all = new LinkedHashSet<>();
        ways().forEach(way -> all.add(way.port()));
        held().stream().sorted().forEach(all::add);
        if (road != null) {
            road.ways().forEach(way -> all.add(way.port()));
        }
        if (all.isEmpty() && given() > 0) {
            all.add(given());
        }
        return List.copyOf(all);
    }

    /** How many of its ports are drawn in its wall. The others are counted in the place of one, so never only one. */
    private static int shown(int ports) {
        return ports > DOORS + 1 ? DOORS : ports;
    }

    public final Plan plan(double w) {
        boolean known = road != null;
        List<In> ways = ways();
        boolean outside = ways.stream().anyMatch(way -> way.from() != From.SERVER);
        boolean through = ways.stream().anyMatch(way -> !way.by().isEmpty());
        boolean calls = known && !road.calls().isEmpty();
        boolean tight = w < 760;
        double gap = tight ? 26 : 44;

        double x = 4;
        double origin = -1;
        double wall = 0;
        if (outside) {
            double places = Math.min(PLACE, ways.stream().filter(way -> way.from() != From.SERVER)
                    .flatMap(way -> place(way, tight).stream()).mapToDouble(line -> width(line, SMALL)).max().orElse(0));
            origin = Math.max(tight ? 24 : 34, places / 2);
            wall = Math.max(tight ? 62 : 104, places + 12);
            x = wall;
        }
        double apart = wall + IntStream.range(0, ways.size()).mapToDouble(at -> apart(ways, at, tight)).max().orElse(0) - gap;
        double stops = 0;
        double stopsWide = 0;
        if (through) {
            stops = x + (!outside ? 0 : tight ? 24 : clamp(ways.stream().filter(way -> !way.by().isEmpty())
                    .mapToDouble(way -> width(said(way, false), SMALL)).max().orElse(0) + 24, 60, 190));
            stopsWide = clamp(Math.max(apart - stops, ways.stream().mapToDouble(way -> wide(way, tight)).max().orElse(0)),
                    60, tight ? 140 : 190);
            x = stops + stopsWide;
        } else if (outside) {
            x = clamp(apart, wall + 40, wall + (tight ? 140 : 232));
        } else if (!known || held().size() > 0 && ways.isEmpty()) {
            x = Math.max(Math.min(150, w * 0.2), width(t("this machine only"), SMALL) + 12);
        } else if (silent() || hidden()) {
            x = width(unheard(), SMALL) - (doors().isEmpty() ? 24 : 7);
        }
        double callsWide = calls ? clamp(road.calls().stream().mapToDouble(this::wide).max().orElse(0), 60,
                tight ? 146 : 200) : 0;
        double left = x + (x > 4 ? gap : 0) + HALF;
        double end = calls ? w - callsWide - (tight ? 34 : 58) : w - 6;
        double wide = Math.min(MOST_WIDE, end - left);
        // What is not used is shared by the lines, so that nothing is squeezed on one side of an empty one.
        double spare = Math.max(0, end - left - wide);
        if (x > 4) {
            left += calls ? spare / 2 : Math.min(60, spare / 2);
        } else {
            left += spare / 2;
        }
        double callsAt = calls ? Math.min(w - callsWide, left + wide + 58 + spare / 2) : w;
        left = Math.round(left) + 0.5;

        List<Lane> lanes = new ArrayList<>();
        double y = outside ? 30 : 2;
        double signs = 0;
        int first = 0;
        for (int i = 0; i < ways.size(); i++) {
            if (!ways.get(i).origin().equals(ways.get(first).origin())) {
                signs = under(lanes.subList(first, i), tight);
                y = ways.get(i).from() == From.SERVER ? y : Math.max(y, signs + 7);
                first = i;
            }
            Lane lane = lane(ways, i, y, tight, wall, stops, stopsWide, left - HALF);
            lanes.add(lane);
            y = Math.max(lane.y() + 18, lane.texts().stream().mapToDouble(Text::y).max().orElse(0) + 14);
        }
        double more = y + 8;
        y = Math.max(known && ways.size() < road.ways().size() ? more + 4 : y - 8, Math.max(signs, under(lanes.subList(first,
                lanes.size()), tight)));
        double body = body(wide);
        double calling = calls ? calling() : 0;
        double tall = TOP + Math.max(y, Math.max(body, calling)) + 4;
        double down = Math.round(TOP + Math.max(0, (tall - TOP - 4 - y) / 2));
        lanes.replaceAll(lane -> lane.lower(down));
        return new Plan(tight, origin, wall, stops, stopsWide, left, Math.round(wide), callsAt, callsWide, lanes, more + down,
                body, tall);
    }

    /** Where the name of the place these ways come from ends, under its sign: it stands in the middle of them. */
    private static double under(List<Lane> same, boolean tight) {
        return same.isEmpty() || same.get(0).way().from() == From.SERVER ? 0 : same.stream().mapToDouble(Lane::y).average()
                .orElse(0) + 18 + 12 * place(same.get(0).way(), tight).size();
    }

    /**
     * One way in, under what is above it. What the firewall does to it is said over its line, and in its place when it ends
     * there. A small card has no room between the firewall and a program: it is said under the names, and for one that goes
     * straight to its port on the side where its line does not turn.
     */
    private Lane lane(List<In> ways, int at, double y, boolean tight, double wall, double stops, double stopsWide,
                      double door) {
        In way = ways.get(at);
        boolean straight = way.by().isEmpty();
        boolean ends = ends(way);
        double starts = tight && !straight ? stops : wall + BESIDE;
        double room = (straight ? door - after(ways, at, tight) : tight ? stops + stopsWide : stops - 9) - starts;
        String said = said(way, tight);
        List<String> words = said.isEmpty() ? List.of() : lines(said, room).stream().map(line -> cut(line, SMALL, room)).toList();
        boolean turnsDown = 2 * at < ways.size() - 1;
        boolean over = !ends && (tight ? straight && turnsDown : true);
        double half = 6 * Math.max(0, words.size() - 1);
        double line = y + 10 + (over ? 12 * words.size() : ends ? half : 0);
        List<Text> texts = new ArrayList<>();
        double from = wall;
        double under = line + 14;
        if (!straight) {
            Stop stop = way.by().get(way.by().size() - 1);
            Text name = new Text(stops, stops + lead(stop) + width(cut(called(stop), LABEL, stopsWide - lead(stop)), LABEL), line);
            texts.add(name);
            from = name.to() + 6;
            under = line + 17;
            if (!stop.under().isEmpty()) {
                texts.add(new Text(stops + lead(stop), stops + lead(stop) + width(cut(stop.under(), SMALL, stopsWide - lead(stop)),
                        SMALL), under - 3));
                under += SITE - 3;
            }
            for (Typed site : typed(way, stopsWide)) {
                texts.add(new Text(stops, stops + width(site.words(), SMALL), under));
                under += SITE;
            }
        }
        Text first = new Text(starts, starts + widest(words), over ? line - 12 * words.size() : ends ? line - half : under);
        for (int i = 0; i < words.size(); i++) {
            texts.add(new Text(starts, starts + width(words.get(i), SMALL), first.y() + 12 * i));
        }
        return new Lane(way, line, from, words, first, texts);
    }

    /** How wide the last program on a way is, with the names people type, and on a small card what is said under them. */
    private double wide(In way, boolean tight) {
        if (way.by().isEmpty()) {
            return 0;
        }
        double sites = typed(way, (tight ? 140 : 190) - 8).stream().mapToDouble(site -> width(site.words(), SMALL)).max().orElse(0);
        return Math.max(wide(way.by().get(way.by().size() - 1)), Math.max(sites + 8, tight ? widest(lines(said(way, true),
                ONE_LINE)) : 0));
    }

    private double wide(Stop stop) {
        return lead(stop) + Math.max(width(called(stop), LABEL), width(stop.under(), SMALL)) + 8;
    }

    /** What stands before the name of a program: its port, or a dot. */
    private static double lead(Stop stop) {
        return stop.port() > 0 ? MapSigns.chip(stop.port()) + 7 : 12;
    }

    /** One line of what people type to come that way, and where it opens: null for how many others there are. */
    private record Typed(String words, Site site) {
    }

    private static List<Typed> typed(In way, double room) {
        int all = way.sites().size();
        int shown = all > SITES ? SITES - 1 : all;
        List<Typed> typed = new ArrayList<>();
        for (Site site : way.sites().subList(0, shown)) {
            host(site.host(), room).forEach(words -> typed.add(new Typed(words, site)));
        }
        if (shown < all) {
            typed.add(new Typed(t("{0} more", all - shown), null));
        }
        return typed;
    }

    /** A name people type, on two lines when it is too long: the second starts with the dot, for both to read as one name. */
    public static List<String> host(String name, double room) {
        List<String> best = List.of(name);
        for (int at = name.indexOf('.', 1); width(name, SMALL) > room && at > 0; at = name.indexOf('.', at + 1)) {
            List<String> broken = List.of(name.substring(0, at), name.substring(at));
            best = widest(broken) < widest(best) ? broken : best;
        }
        return best.stream().map(line -> cut(line, SMALL, room)).toList();
    }

    /** What the place they come from is called, on what is left of the server's edge. */
    private static List<String> place(In way, boolean tight) {
        return lines(way.place(), tight ? 50 : 92);
    }

    /** One that the firewall stops, with nothing behind it. */
    private static boolean ends(In way) {
        return way.gate() == Gate.SHUT && way.by().isEmpty();
    }

    /** What is worth saying of what the firewall does to a way: on a small card, not that it simply lets it in. */
    private static String said(In way, boolean tight) {
        return way.gate() == Gate.NONE || tight && way.gate() == Gate.PASSES ? "" : way.says();
    }

    /** How far from the firewall the port must be for the words of a way that goes straight to it to be whole. */
    private static double apart(List<In> ways, int at, boolean tight) {
        String said = ways.get(at).by().isEmpty() ? said(ways.get(at), tight) : "";
        return said.isEmpty() ? 0 : BESIDE + widest(lines(said, tight ? ONE_LINE : 180)) + 1 + after(ways, at, tight);
    }

    /** What stays free between these words and the port: the line turns there, or the lines of the others do. */
    private static double after(List<In> ways, int at, boolean tight) {
        return ends(ways.get(at)) ? 21 : !tight ? 2 * BEND_SAID + 5 : ways.size() > 1 ? 21 : 4;
    }

    private static double widest(List<String> lines) {
        return lines.stream().mapToDouble(line -> width(line, SMALL)).max().orElse(0);
    }

    /** These words on one line, or on two when it would be too long: at a comma or a dot, or where both are the shortest. */
    public static List<String> lines(String words, double room) {
        List<String> best = List.of(words);
        double widest = width(words, SMALL);
        if (widest <= room) {
            return best;
        }
        for (int at = words.indexOf(' '); at > 0; at = words.indexOf(' ', at + 1)) {
            boolean dot = words.startsWith(" · ", at);
            List<String> broken = List.of(words.substring(0, at), words.substring(dot ? at + 3 : at + 1));
            double wide = widest(broken);
            if (wide <= room && (dot || words.charAt(at - 1) == ',')) {
                return broken;
            }
            if (wide < widest) {
                best = broken;
                widest = wide;
            }
        }
        return best;
    }

    private String called(Stop stop) {
        return !stop.name().isEmpty() ? stop.name() : root() != null ? t("needs root") : t("unknown");
    }

    private double calling() {
        double tall = 0;
        int shown = 0;
        for (Stop stop : road.calls()) {
            if (shown++ == CALLS) {
                return tall + 16;
            }
            tall += stop.under().isEmpty() ? 25 : 34;
        }
        return tall;
    }

    // Drawing

    @Override
    protected final void draw(GraphicsContext gc, double w, double h, double t) {
        if (!here()) {
            return;
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        Plan plan = plan(w);
        // What the tile has more than the picture needs opens it a little; the rest stays empty under its life.
        double spare = Math.min(OPEN, Math.max(0, h - plan.tall() - APART - under()));
        double top = Math.round(spare / 2 - offset());
        Map<Integer, Double> ports = ports(plan, top);
        if (road != null) {
            ways(gc, plan, top, ports, t);
            calls(gc, plan, top, t);
        } else {
            unread(gc, plan, top, ports, t);
        }
        cabinet(gc, plan, top, ports);
        under(gc, 6, w - 4, Math.round(plan.tall() + APART + spare - offset()), t);
    }

    private double middle(Plan plan, double top) {
        return top + TOP + (plan.tall() - TOP - 4) / 2;
    }

    /** Where each of its ports is in its wall. */
    public final Map<Integer, Double> ports(Plan plan, double top) {
        List<Integer> all = doors();
        List<Integer> shown = all.subList(0, shown(all.size()));
        Map<Integer, Double> placed = new LinkedHashMap<>();
        double y = middle(plan, top) - (shown.size() - (shown.size() < all.size() ? 0 : 1)) * DOOR / 2;
        for (int port : shown) {
            placed.put(port, Math.round(y) + 0.5);
            y += DOOR;
        }
        return placed;
    }

    // Who comes to it

    private void ways(GraphicsContext gc, Plan plan, double top, Map<Integer, Double> ports, double t) {
        List<In> ways = ways();
        double door = plan.door();
        if (plan.origin() >= 0) {
            origins(gc, plan, top, t);
        } else if (ways.isEmpty() && !ports.isEmpty() && !held().isEmpty()) {
            double y = ports.values().iterator().next();
            String words = t("this machine only");
            line(gc, door - 26, y, door, y, faded(MapSigns.GREEN, 0.5));
            writeTo(gc, words, door - 32, y, MUTED, SMALL);
        }
        Text front = front(plan, top);
        if (front != null) {
            Runnable root = hidden() ? root() : null;
            boolean hot = root != null && hit(front.from() - 3, front.y() - 8, front.to() - front.from() + 6, 16, root);
            writeTo(gc, unheard(), front.to(), front.y(), hot ? TEXT : root != null ? MapSigns.AMBER : MUTED, SMALL);
            if (hot) {
                line(gc, front.from(), front.y() + 6, front.to(), front.y() + 6, MapSigns.AMBER);
            }
        }
        if (ways.size() < road.ways().size()) {
            write(gc, t("{0} more", road.ways().size() - ways.size()), plan.stops() > 0 ? plan.stops() : 8, top + plan.more(),
                    MUTED, SMALL);
        }
        for (int i = 0; i < ways.size(); i++) {
            In way = ways.get(i);
            Lane lane = plan.lanes().get(i);
            double y = top + lane.y();
            boolean outside = way.from() != From.SERVER;
            boolean shut = way.gate() == Gate.SHUT;
            if (outside) {
                gate(gc, plan.wall(), y, way);
                double line = top + lane.first().y();
                for (String words : lane.words()) {
                    write(gc, words, lane.first().from(), line, shut ? MapSigns.DIM : MUTED, SMALL);
                    line += 12;
                }
            }
            Stop last = way.by().isEmpty() ? null : way.by().get(way.by().size() - 1);
            if (last != null) {
                if (outside && !shut) {
                    fibre(gc, Strand.line(plan.wall(), y, plan.stops() - 3, y), way.colour(), way.count() > 0, t, i * 0.37);
                    MapSigns.arrow(gc, plan.stops() - 2, y, 1, way.colour());
                }
                stop(gc, last, plan.stops(), y, plan.stopsWide(), true);
                sites(gc, plan, way, y + (last.under().isEmpty() ? 0 : SITE - 3));
            }
            if (last != null || !shut) {
                double to = ports.get(way.port());
                Color colour = last == null ? way.colour() : last.colour();
                fibre(gc, line(plan, lane, top, to), colour, way.count() > 0, t, i * 0.37 + 0.2);
                MapSigns.arrow(gc, way.port() == NO_PORT ? plan.left() - 5 : door - 1, to, 1, colour);
            }
        }
    }

    /** The end of a way, to one of the ports of the program: it turns after all that is written between their heights. */
    public static Strand line(Plan plan, Lane lane, double top, double to) {
        // Without a port there is only a mark on the wall, which is further.
        double door = lane.way().port() == NO_PORT ? plan.left() - 4 : plan.door();
        double y = top + lane.y();
        double bend = Math.min(lane.way().by().isEmpty() ? BEND_SAID : BEND, (door - lane.from()) / 2);
        for (Lane one : plan.lanes()) {
            for (Text text : one.texts()) {
                double at = top + text.y();
                if (at + 6 > Math.min(y, to) && at - 6 < Math.max(y, to)) {
                    bend = Math.min(bend, (door - text.to() - 5) / turned((Math.abs(at - y) - 6) / Math.abs(to - y)));
                }
            }
        }
        bend = Math.max(8, bend);
        return Strand.join(Strand.line(lane.from(), y, door - 2 * bend, y), Strand.cubic(door - 2 * bend, y, door - bend, y,
                door - bend, to, door - 3, to));
    }

    /** How far from its end such a curve still is at this share of its height, for each pixel of its bend: 2 at first, then 0. */
    private static double turned(double share) {
        double t = 0.5 - Math.sin(Math.asin(1 - 2 * clamp(share, 0, 1)) / 3);
        double left = 1 - t;
        return left * (2 * left * left + 3 * left * t + 3 * t * t);
    }

    /** Where people come from, each once, and the edge of the server they cross. */
    private void origins(GraphicsContext gc, Plan plan, double top, double t) {
        Map<String, List<Integer>> from = new LinkedHashMap<>();
        List<In> ways = ways();
        for (int i = 0; i < ways.size(); i++) {
            In way = ways.get(i);
            if (way.from() != From.SERVER) {
                from.computeIfAbsent(way.origin(), any -> new ArrayList<>()).add(i);
            }
        }
        double low = top + plan.tall() - 6;
        double high = top + 2;
        AppRoad.Wall wall = road.wall();
        line(gc, plan.wall(), high + 12, plan.wall(), low, faded(MapSigns.HOUSE, 0.22));
        for (List<Integer> mine : from.values()) {
            In first = ways.get(mine.get(0));
            double y = mine.stream().mapToDouble(i -> top + plan.lanes().get(i).y()).average().orElse(0);
            for (int i : mine) {
                In way = ways.get(i);
                double to = top + plan.lanes().get(i).y();
                double start = plan.origin() + (plan.tight() ? 18 : 22);
                double middle = (start + plan.wall()) / 2;
                fibre(gc, Strand.cubic(start, y, middle, y, middle, to, plan.wall() - 4, to), way.colour(), way.count() > 0
                        && way.gate() != Gate.SHUT, t, i * 0.37);
            }
            sign(gc, first, plan.origin(), y, t);
            double under = y + 25;
            for (String line : place(first, plan.tight())) {
                String words = cut(line, SMALL, plan.wall() - 12);
                write(gc, words, Math.max(0, plan.origin() - width(words, SMALL) / 2), under, first.colour(), SMALL);
                under += 12;
            }
        }
        MapSigns.shield(gc, plan.wall(), high + 12, 19, 23, wall.colour(), wall.enforcing(), wall.known());
        String said = wall.name() + (wall.state().isEmpty() ? "" : " · " + wall.state());
        Runnable root = wall.known() ? null : root();
        boolean hot = root != null && hit(plan.wall() + 12, high + 1, width(said, SMALL) + 6, 14, root);
        write(gc, said, plan.wall() + 15, high + 8, hot ? TEXT : root != null ? MapSigns.AMBER : wall.colour(), SMALL);
        if (hot) {
            line(gc, plan.wall() + 15, high + 14, plan.wall() + 15 + width(said, SMALL), high + 14, MapSigns.AMBER);
        }
    }

    private static void sign(GraphicsContext gc, In way, double x, double y, double t) {
        switch (way.from()) {
            case INTERNET -> Earth.draw(gc, x, y, 14, t, way.colour());
            case HOUSE -> small(gc, x, y + 2, 0.52, () -> MapSigns.router(gc, 0, 0, false, false));
            case MEMBERS -> MapSigns.mesh(gc, x, y, 30, false, false);
            case CONTAINERS -> small(gc, x, y, 0.55, () -> MapSigns.inside(gc, 0, 0, false, false));
            case PRIVATE, SERVER -> small(gc, x, y, 0.9, () -> MapSigns.apart(gc, 0, 0, true, false, false));
        }
    }

    private static void small(GraphicsContext gc, double x, double y, double scale, Runnable draw) {
        gc.save();
        gc.translate(x, y);
        gc.scale(scale, scale);
        draw.run();
        gc.restore();
    }

    /** What the firewall does to one way, where it crosses it. */
    private static void gate(GraphicsContext gc, double x, double y, In way) {
        gc.setFill(WELL);
        gc.fillOval(x - 6, y - 6, 12, 12);
        switch (way.gate()) {
            case SHUT -> stop(gc, x, y, MapSigns.ALERT);
            case UNREAD -> write(gc, "?", x - 3, y, MapSigns.AMBER, HEADING);
            case SOME -> {
                gc.setStroke(way.colour());
                gc.setLineWidth(1.2);
                gc.strokeOval(x - 4, y - 4, 8, 8);
            }
            case PASSES -> {
                gc.setFill(way.colour());
                gc.fillOval(x - 2.5, y - 2.5, 5, 5);
            }
            case NONE -> {
                gc.setStroke(faded(way.colour(), 0.5));
                gc.setLineWidth(1);
                gc.strokeLine(x - 6, y, x + 6, y);
            }
        }
    }

    /** What people type to come that way. */
    private void sites(GraphicsContext gc, Plan plan, In way, double y) {
        double x = plan.stops();
        double line = y + 17;
        for (Typed typed : typed(way, plan.stopsWide())) {
            String url = typed.site() == null ? "" : typed.site().url();
            double wide = width(typed.words(), SMALL);
            boolean hot = !url.isEmpty() && opens() != null && hit(x - 3, line - 7, wide + 6, 14, () -> opens().accept(url));
            write(gc, typed.words(), x, line, hot ? TEXT : typed.site() == null ? MUTED : MapSigns.CYAN, SMALL);
            if (hot) {
                line(gc, x, line + 6, x + wide, line + 6, MapSigns.CYAN);
            }
            line += SITE;
        }
    }

    /**
     * A program: its port, then its name.
     *
     * @param on whether its name is on the line, and what else is said of it under the line; both are round it if not
     */
    private void stop(GraphicsContext gc, Stop stop, double x, double y, double room, boolean on) {
        Runnable root = stop.name().isEmpty() ? root() : null;
        Runnable goes = root != null ? root : to(stop);
        double wide = Math.min(room, wide(stop) - 8);
        boolean hot = goes != null && hit(x - 4, y - 10, wide + 8, 20, goes);
        double at = x + lead(stop);
        double line = on || stop.under().isEmpty() ? y : y - 6;
        if (stop.port() > 0) {
            MapSigns.chip(gc, String.valueOf(stop.port()), x, line, MapSigns.chip(stop.port()), stop.colour(), false, hot);
        } else {
            MapSigns.start(gc, x + 4, line, stop.colour());
        }
        String name = cut(called(stop), LABEL, room - lead(stop));
        write(gc, name, at, line, root != null ? MapSigns.AMBER : stop.name().isEmpty() ? MUTED : hot ? stop.colour()
                .interpolate(TEXT, 0.5) : TEXT, LABEL);
        if (hot) {
            line(gc, at, line + 8, at + width(name, LABEL), line + 8, stop.colour());
        }
        if (!stop.under().isEmpty()) {
            write(gc, cut(stop.under(), SMALL, room - lead(stop)), at, line + 14, MUTED, SMALL);
        }
    }

    /** The network is not read yet: only what the program itself says of its ports is known. */
    private void unread(GraphicsContext gc, Plan plan, double top, Map<Integer, Double> ports, double t) {
        double y = ports.isEmpty() ? middle(plan, top) : ports.values().iterator().next();
        double door = plan.left() - (ports.isEmpty() ? 4 : HALF + 2);
        if (!reading) {
            writeTo(gc, t("network not read"), door - 8, y, MUTED, SMALL);
            return;
        }
        Strand strand = Strand.line(8, y, door, y);
        fibre(gc, strand, MapSigns.DIM, true, t, 0);
        write(gc, t("reading"), 8, y - 12, MUTED, SMALL);
    }

    // What it calls

    private void calls(GraphicsContext gc, Plan plan, double top, double t) {
        List<Stop> all = road.calls();
        if (all.isEmpty()) {
            return;
        }
        double from = plan.left() + plan.wide();
        double starts = middle(plan, top);
        double y = starts - calling() / 2;
        int shown = Math.min(CALLS, all.size());
        for (int i = 0; i < shown; i++) {
            Stop stop = all.get(i);
            double tall = stop.under().isEmpty() ? 25 : 34;
            double to = Math.round(y + tall / 2) + 0.5;
            double line = stop.under().isEmpty() ? to : to - 6;
            double middle = (from + plan.calls()) / 2;
            fibre(gc, Strand.cubic(from + 5, starts, middle, starts, middle, line, plan.calls() - 4, line), stop.colour(),
                    stop.count() > 0, t, i * 0.31);
            MapSigns.arrow(gc, plan.calls() - 2, line, 1, stop.colour());
            stop(gc, stop, plan.calls() + 2, to, plan.callsWide() - 2, false);
            y += tall;
        }
        if (shown < all.size()) {
            write(gc, t("{0} more", all.size() - shown), plan.calls() + 2, y + 8, MUTED, SMALL);
        }
    }

    // The program

    private void cabinet(GraphicsContext gc, Plan plan, double top, Map<Integer, Double> ports) {
        double x = plan.left();
        double y = Math.round(middle(plan, top) - plan.body() / 2);
        double wide = plan.wide();
        MapSigns.cabinet(gc, x, y, wide, plan.body(), ink(), 0.035, edge());
        title(gc, x, y, wide);
        inside(gc, x + indent(), x + wide - 14, y + 16, wide);
        int others = doors().size() - ports.size();
        if (others > 0) {
            double line = ports.values().stream().mapToDouble(Double::doubleValue).max().orElse(0) + DOOR;
            MapSigns.socketWell(gc, x, line);
            MapSigns.socket(gc, "+" + others, x, line, MapSigns.DIM, false, false);
        }
        ports.forEach((port, line) -> {
            if (port == NO_PORT) {
                MapSigns.start(gc, x, line, MapSigns.DIM);
                return;
            }
            boolean open = held().contains(port) || road != null && road.ports().containsKey(port);
            Color colour = !open ? MUTED : road == null ? MapSigns.DIM : road.ports().getOrDefault(port, MapSigns.DIM);
            MapSigns.socketWell(gc, x, line);
            MapSigns.socket(gc, String.valueOf(port), x, line, colour, false, false);
            write(gc, beside(port), x + HALF + 6, line, MUTED, SMALL);
        });
        if (road != null && !road.calls().isEmpty()) {
            MapSigns.start(gc, x + wide, middle(plan, top), MapSigns.DIM);
        }
    }

    // What the figures of a program are drawn with

    /** How much of something it takes, on the line at y. */
    protected static void gauge(GraphicsContext gc, double x, double y, double wide, double share, Color colour) {
        if (wide < SHORTEST - 1) {
            return;
        }
        double top = Math.round(y) - 2;
        gc.setFill(RULE);
        gc.fillRect(Math.round(x), top, wide, 5);
        gc.setFill(colour);
        gc.fillRect(Math.round(x), top, clamp(wide * share, share > 0 ? 2 : 0, wide), 5);
    }

    /** What it took at each reading, the last at the right: a bar for each, the tallest for the most there can be. */
    public static void bars(GraphicsContext gc, double[] past, double left, double y, double wide, double most, Color colour) {
        int bars = wide < SHORTEST ? 0 : (int) Math.floor(wide / 4);
        double base = Math.round(y) + 6;
        for (int i = 0; i < bars; i++) {
            int at = past.length - bars + i;
            double x = Math.round(left) + i * 4;
            if (at < 0) {
                gc.setFill(RULE);
                gc.fillRect(x, base - 1, 3, 1);
                continue;
            }
            double tall = Math.max(1, Math.round(clamp(past[at] / Math.max(1, most), 0, 1) * 13));
            gc.setFill(faded(colour, i == bars - 1 ? 1 : 0.55));
            gc.fillRect(x, base - tall, 3, tall);
        }
    }

    /**
     * What a program takes: of the processor, with its last minutes, and of the memory, a line each.
     *
     * @param past   what it took of the processor at each reading, in percent of one
     * @param core   of what that is, said when there is room for it
     * @param share  how much of the memory it may have it takes, from 0 to 1
     * @param memory how much that is, and {@code of} of how much
     */
    protected static void takes(GraphicsContext gc, double left, double right, double y, double[] past, String cpu, String core,
                                double share, Color ink, String memory, String of) {
        double label = Math.max(width(t("processor"), SMALL), width(t("memory"), SMALL)) + 12;
        double values = Math.max(width(cpu, NAME), width(memory, NAME));
        double words = Math.max(width(core, SMALL), width(of, SMALL));
        double beside = right - left - label > 60 + values + words + 24 ? words + 14 : 0;
        double graph = right - left - label - values - 12 - beside;
        double first = y + NEXT / 2;
        write(gc, t("processor"), left, first, MUTED, SMALL);
        bars(gc, past, left + label, first, graph, cap(past), MapSigns.CYAN);
        writeTo(gc, cpu, left + label + graph + 12 + values, first, TEXT, NAME);
        double second = first + NEXT;
        write(gc, t("memory"), left, second, MUTED, SMALL);
        gauge(gc, left + label, second, Math.floor(graph / 4) * 4 - 1, share, ink);
        writeTo(gc, memory, left + label + graph + 12 + values, second, TEXT, NAME);
        if (beside > 0) {
            write(gc, core, right - words, first, MUTED, SMALL);
            write(gc, of, right - words, second, MUTED, SMALL);
        }
    }

    /** What 100 % is on the drawing of the processor: a whole core, or less when it never took much of one. */
    protected static double cap(double[] past) {
        double most = java.util.Arrays.stream(past).max().orElse(0);
        return most > 50 ? Math.max(100, most) : most > 20 ? 50 : 25;
    }

    protected static double clamp(double value, double least, double most) {
        return Math.max(least, Math.min(most, value));
    }
}
