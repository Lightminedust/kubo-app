package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.Visits;
import com.kubo.github.Git;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.connection.Passage.Mark;
import com.kubo.ui.connection.WayPlan.Band;
import com.kubo.ui.connection.WayPlan.Net;
import com.kubo.ui.connection.WayPlan.Size;
import com.kubo.ui.connection.WayPlan.Spot;
import com.kubo.ui.docker.BoxSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * This computer, what it has to open doors with, and every server it can reach: under the network that leads there, with what signs in and
 * the port it enters by drawn on its line, whether it answers, and how it was left.
 */
final class WayMap extends ClickMap {

    interface Hands {
        void pick(String id);

        void connect(String id);

        void cancel();

        /** Points at the key file that is no longer where it was. */
        void find(String id);

        /** One that is not known yet. */
        void fresh();

        /** Looks for the servers of this computer's own network. */
        void search();

        void keys();
    }

    /**
     * One thing that opens servers.
     *
     * @param many how many it opens
     * @param kept for how many of them nothing has to be typed
     */
    record Opener(String name, boolean key, int many, int kept) {
    }

    private static final double TRUNK = 44;
    private static final double NODE = 80;
    private static final double SIGN = 112;
    private static final double PORT = 156;
    private static final double BOX = 232;
    private static final double BOX_WIDE = 34;
    /** How far to the right those reached through another one stand. */
    private static final double DEEPER = 90;
    private static final double HOUSE = 262;
    private static final double PC = 38;

    private List<Way> ways = List.of();
    private List<Opener> openers = List.of();
    private int more;
    /** The network this computer is plugged in, how far the search on it went or -1, and whether there was one. */
    private Net house;
    private int searched = -1;
    private boolean looked;
    private String me = "";
    private String mine = "";
    private String chosen = "";
    /** What is typed for one that is not saved yet; null while the form shows another. */
    private String typed;
    private String moving = "";
    private Passage passage;
    private boolean opening;
    private Hands hands;
    private WayPlan plan;
    private double planned = -1;

    WayMap() {
        super(true);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            }
        });
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    /** What an attempt goes through, drawn on the line of the one it is for. */
    void setPassage(Passage passage) {
        this.passage = passage;
    }

    /** @param mine this computer's own address, or empty */
    void computer(String me, String mine) {
        this.me = me;
        this.mine = mine;
        paint();
    }

    /** @param opening true while the saved ones are still being opened */
    void show(List<Way> ways, List<Opener> openers, boolean opening) {
        this.ways = List.copyOf(ways);
        List<Opener> keys = openers.stream().filter(Opener::key).sorted(Comparator.comparingInt(Opener::many).reversed()).toList();
        List<Opener> others = openers.stream().filter(one -> !one.key()).toList();
        int shown = keys.size() + others.size() <= 3 ? keys.size() : 2 - others.size();
        this.openers = Stream.concat(keys.stream().limit(shown), others.stream()).toList();
        more = keys.size() - shown;
        this.opening = opening;
        plan = null;
        paint();
    }

    /**
     * The network this computer is plugged in, that has its place even with no server on it.
     *
     * @param net      its addresses, or null when there is none
     * @param searched how far the search on it went, in hundredths, or -1
     * @param looked   true once there was one
     */
    void house(String net, int searched, boolean looked) {
        Net its = net == null ? null : new Net(Road.Kind.HOUSE, net);
        if (!Objects.equals(its, house)) {
            house = its;
            plan = null;
        }
        this.searched = searched;
        this.looked = looked;
        paint();
    }

    /** @param typed what is typed for a new one, or null when {@code id} is one of the map */
    void choose(String id, String typed) {
        boolean another = !id.equals(chosen);
        chosen = id;
        this.typed = typed;
        if (another && !id.isEmpty()) {
            follow();
        }
        paint();
    }

    /** The one an attempt goes to, or empty; "+" for one that is not saved. */
    void moving(String id) {
        moving = id;
        paint();
    }

    /** Picks the one drawn first. */
    void first() {
        chosen = "";
        step(1);
    }

    private void step(int by) {
        List<String> all = plan().bands().stream().flatMap(band -> band.spots().stream()).map(Spot::way)
                .filter(one -> one.sort() != Way.Sort.BETWEEN).map(Way::id).toList();
        int next = all.indexOf(chosen) + by;
        if (hands != null && next >= 0 && next < all.size()) {
            hands.pick(all.get(next));
        }
    }

    // Where everything is

    private WayPlan plan() {
        return plan(getWidth(), getHeight());
    }

    private WayPlan plan(double w, double h) {
        if (plan == null || plan.w() != w || planned != h) {
            plan = WayPlan.of(ways, house, w, h);
            planned = h;
        }
        return plan;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return plan(width, getHeight()).tall();
    }

    @Override
    protected double[] picked() {
        Spot spot = plan().spot(chosen);
        return spot == null ? null : new double[]{spot.top() - 34, spot.bottom() + 8};
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        WayPlan its = plan(w, h);
        double up = -Math.round(offset());
        FineSigns.hook(gc, TRUNK, up + PC + 28, up + its.fresh(), NODE - 7, FineSigns.UNDER, 1.4);
        for (int i = its.bands().size() - 1; i >= 0; i--) {
            Band band = its.bands().get(i);
            boolean dashed = band.net().kind() == null;
            if (dashed) {
                gc.setLineDashes(3, 4);
            }
            FineSigns.hook(gc, TRUNK, up + PC + 28, up + band.y(), NODE - 6, colour(band.net().kind()), 1.6);
            gc.setLineDashes();
        }
        computer(gc, w, up);
        for (Band band : its.bands()) {
            if (up + band.y() - 40 < h) {
                band(gc, band, w, h, up, t);
            }
        }
        fresh(gc, up + its.fresh(), w, t);
    }

    private void computer(GraphicsContext gc, double w, double up) {
        MapSigns.laptop(gc, TRUNK, up + PC, 78, false, false);
        double x = 98;
        double left = Math.max(370, Math.round(w * 0.46));
        double name = Math.min(150, width(me, FineSigns.WHO));
        write(gc, cut(me, FineSigns.WHO, name), x, up + 20, Color.WHITE, FineSigns.WHO);
        write(gc, mine, x, up + 39, MUTED, FineSigns.SAID);
        if (hands != null) {
            word(gc, t("my keys"), x, up + 60, MapSigns.CYAN, hands::keys);
        }
        double y = up + 18;
        int most = openers.stream().mapToInt(Opener::many).max().orElse(0);
        for (Opener one : openers) {
            opener(gc, one, left, y, w, most, left - x - name - 44);
            y += 23;
        }
        if (more > 0) {
            writeTo(gc, more == 1 ? t("1 more key") : t("{0} more keys", more), left, y, QUIET, FineSigns.SAID);
        }
    }

    /** One mark for each server it opens, dim for those it is still asked for something. */
    private void opener(GraphicsContext gc, Opener one, double left, double y, double w, int most, double room) {
        Color colour = one.key() ? FineSigns.VIOLET : MapSigns.CYAN;
        boolean hot = hands != null && hit(left - 200, y - 11, w - left + 200, 22, hands::keys);
        String name = cut(one.name(), FineSigns.SAID, room);
        double wide = writeTo(gc, name, left, y, hot ? TEXT : MapSigns.DIM, FineSigns.SAID);
        Glyph.drawThin(gc, one.key() ? Glyph.Kind.KEY : Glyph.Kind.LOCK, Math.round(left - wide - 20), Math.round(y - 7), 13, colour);
        double from = left + 14;
        int marks = Math.min((int) Math.floor((w - 34 - from) / 6), Math.max(12, most));
        // One mark for several of them once there are more than fit.
        double each = Math.max(1, most / (double) marks);
        for (int i = 0; i < marks; i++) {
            gc.setFill(i * each < one.kept() ? MapSigns.faded(colour, 0.9) : i * each < one.many() ? MapSigns.faded(colour, 0.38)
                    : Color.web("#17171f"));
            gc.fillRect(from + i * 6, y - 5, 3.5, 10);
        }
        write(gc, String.valueOf(one.many()), from + marks * 6 + 8, y, one.many() == 0 ? QUIET : Color.WHITE, one.many() == 0 ? FineSigns.LINE
                : FineSigns.WHO);
    }

    // A network and those on it

    private static Color colour(Road.Kind kind) {
        return kind == null ? FineSigns.VIOLET : switch (kind) {
            case INTERNET -> MapSigns.MAGENTA;
            case HOUSE -> MapSigns.HOUSE;
            case MEMBERS -> MapSigns.SAPPHIRE;
            case INSIDE -> MapSigns.VIOLET;
            case ELSEWHERE, UNKNOWN -> MapSigns.MUTED;
        };
    }

    private String title(Net net, boolean looked) {
        return net.kind() == null ? "~/.ssh/config" : switch (net.kind()) {
            case INTERNET -> t("internet");
            case HOUSE -> t("local network");
            case MEMBERS -> net.name().split(" ")[0];
            case INSIDE -> net.name().isEmpty() ? "localhost" : t("virtual network");
            case ELSEWHERE -> t("another network");
            case UNKNOWN -> looked ? t("no address") : t("looking");
        };
    }

    private void band(GraphicsContext gc, Band band, double w, double h, double up, double t) {
        double y = up + band.y();
        Net net = band.net();
        Color colour = colour(net.kind());
        // The rail those of this network hang from.
        double last = band.spots().stream().filter(one -> one.from() < 0 && one.size() != Size.SMALL).mapToDouble(one -> one.size() == Size.WHOLE
                ? one.top() + 34 : one.y()).max().orElse(0);
        if (last > 0) {
            line(gc, NODE, y, NODE, up + last - FineSigns.ROUND, MapSigns.faded(colour, 0.55));
        }
        boolean looked = band.spots().stream().allMatch(one -> one.way().road() != null);
        sign(gc, net, y, colour, t);
        double x = 110;
        x += write(gc, title(net, looked), x, y, colour, FineSigns.HEAD) + 10;
        String more = net.kind() == Road.Kind.MEMBERS ? net.name().contains(" ") ? net.name().substring(net.name().indexOf(' ') + 1) : ""
                : net.kind() == null ? "" : net.name();
        x += more.isEmpty() ? 0 : write(gc, more, x, y, MUTED, FineSigns.LINE) + 10;
        List<Way> saved = band.spots().stream().map(Spot::way).filter(one -> one.sort() == Way.Sort.SAVED && one.knock() != null).toList();
        long answers = saved.stream().filter(one -> one.knock().answers()).count();
        double end = w;
        if (saved.size() > 1) {
            end -= writeTo(gc, t("{0} of {1} answer", answers, saved.size()), w, y, answers == saved.size() ? MUTED : MapSigns.AMBER, FineSigns.LINE)
                    + 10;
        }
        if (net.equals(house) && hands != null && moving.isEmpty()) {
            end -= search(gc, end < w ? end - 8 : end, y, t) + (end < w ? 20 : 12);
        }
        line(gc, x, y, end, y, RULE);
        for (Spot spot : band.spots()) {
            double middle = up + spot.y();
            if (middle + spot.tall() < 0 || middle - spot.tall() > h) {
                continue;
            }
            // While one is being reached, the others step back.
            gc.setGlobalAlpha(moving.isEmpty() || moving.equals(spot.way().id()) ? 1 : 0.32);
            switch (spot.size()) {
                case WHOLE -> whole(gc, spot, middle, w, colour, t);
                case SMALL -> small(gc, spot, middle);
                default -> row(gc, spot, band, middle, up, w, colour, t);
            }
            gc.setGlobalAlpha(1);
        }
    }

    /** What looks for the servers of this network, and how far it went. */
    private double search(GraphicsContext gc, double end, double y, double t) {
        if (searched < 0) {
            String words = looked ? t("look again") : t("look for servers");
            double wide = width(words, FineSigns.SAID);
            word(gc, words, end - wide, y, MapSigns.CYAN, hands::search);
            return wide;
        }
        String words = t("looking") + "  " + searched + " %";
        double alpha = gc.getGlobalAlpha();
        gc.setGlobalAlpha(Passage.breath(t));
        double wide = writeTo(gc, words, end, y, MapSigns.AMBER, FineSigns.SAID);
        gc.setGlobalAlpha(alpha);
        BoxSigns.ribs(gc, end - wide - 100, y - 4, 90, 8, List.of(new BoxSigns.Part(searched / 100.0, MapSigns.AMBER, 0.9, "", MapSigns.AMBER,
                false)), 1, 6);
        return wide + 104;
    }

    private void sign(GraphicsContext gc, Net net, double y, Color colour, double t) {
        gc.setFill(WELL);
        gc.fillRect(NODE - 20, y - 14, 40, 28);
        if (net.kind() == null) {
            FineSigns.sign(gc, NODE - 13, y, 26, 24, Glyph.Kind.FILE, colour, true);
            return;
        }
        switch (net.kind()) {
            case INTERNET -> Earth.draw(gc, NODE, y, 17, t, colour);
            case HOUSE -> {
                gc.save();
                gc.translate(NODE, y);
                gc.scale(0.62, 0.62);
                MapSigns.router(gc, 0, 0, false, false);
                gc.restore();
            }
            case MEMBERS -> MapSigns.mesh(gc, NODE, y, 38, false, false);
            case INSIDE -> {
                gc.save();
                gc.translate(NODE, y);
                gc.scale(0.66, 0.66);
                MapSigns.inside(gc, 0, 0, false, false);
                gc.restore();
            }
            case ELSEWHERE -> MapSigns.apart(gc, NODE, y, true, false, false);
            case UNKNOWN -> MapSigns.apart(gc, NODE, y, false, false, false);
        }
    }

    // The line to a server

    private Mark mark(Way way, int step) {
        return passage == null || !way.id().equals(moving) && !(passage.phase() == Passage.Phase.FAILED && way.id().equals(chosen))
                || passage.phase() == Passage.Phase.IDLE ? null : passage.mark(step);
    }

    /** A piece of the line: quiet, or as far as the attempt that goes through it. */
    private void piece(GraphicsContext gc, double from, double to, double y, Color colour, Mark mark, double t) {
        if (mark == null || mark == Mark.WAITING) {
            FineSigns.cable(gc, Strand.line(from, y, to, y), MapSigns.faded(colour, mark == null ? 0.6 : 0.25), 1.3);
            return;
        }
        double alpha = gc.getGlobalAlpha();
        gc.setGlobalAlpha(mark == Mark.ACTIVE ? Passage.breath(t) : 1);
        FineSigns.cable(gc, Strand.line(from, y, to, y), Passage.colour(mark), 2);
        gc.setGlobalAlpha(alpha);
        if (mark == Mark.FAILED) {
            stop(gc, (from + to) / 2, y, FineSigns.FAULT);
        }
    }

    /**
     * What signs in, the port, and the server at the end.
     *
     * @param port where the chip of the port starts, or less than 0 for none
     */
    private void line(GraphicsContext gc, Way way, double from, double sign, double port, double box, double y, Color colour, double t) {
        Mark key = mark(way, Passage.KEY);
        Mark reach = mark(way, Passage.REACH);
        Mark trust = mark(way, Passage.HOST_KEY);
        Mark in = mark(way, Passage.SIGN_IN);
        Color opens = way.lost() ? FineSigns.FAULT : way.key() ? FineSigns.VIOLET : MapSigns.CYAN;
        piece(gc, from, sign, y, colour, key, t);
        FineSigns.sign(gc, sign, y, 26, 22, way.key() ? Glyph.Kind.KEY : Glyph.Kind.LOCK, opens, way.kept() || key != null);
        double end = box - 4;
        Mark door = in != null && in != Mark.WAITING ? in : trust;
        if (port >= 0) {
            double wide = MapSigns.port(String.valueOf(way.target().port()));
            piece(gc, sign + 26, port, y, colour, reach, t);
            MapSigns.port(gc, String.valueOf(way.target().port()), port, y, wide, reach == null ? way.colour() : Passage.colour(reach), false, false,
                    false);
            piece(gc, port + wide, end - 5, y, colour, door, t);
        } else {
            Mark both = door != null && door != Mark.WAITING ? door : reach;
            piece(gc, sign + 26, end - 5, y, colour, both, t);
        }
        MapSigns.arrow(gc, end, y, 1, door == null ? MapSigns.faded(colour, 0.9) : Passage.colour(door));
    }

    // What is said of a server

    /** Whether it answers, in words. */
    private static String said(Way way) {
        Knock knock = way.knock();
        if (knock == null) {
            return way.asking() ? t("asked") : "";
        }
        return switch (knock.found()) {
            case SSH -> t("answers in {0} ms", knock.millis());
            case OTHER -> t("no ssh there");
            case REFUSED -> t("port {0} closed", way.target().port());
            case SILENT -> t("no answer");
            case NO_NAME -> t("unknown name");
        };
    }

    private static String runs(Way way) {
        Knock knock = way.knock();
        String program = knock == null ? "" : knock.program();
        String system = way.last() != null && !way.last().system().isEmpty() ? way.last().system().replace("GNU/Linux ", "")
                .replaceAll("\\s*\\(.*\\)", "") : knock == null ? "" : knock.system();
        return program.isEmpty() ? system : system.isEmpty() ? program : program + " · " + system;
    }

    /** What it runs, as much of it as there is room for, never half a word. */
    private static String runs(Way way, Font font, double room) {
        String all = runs(way);
        String system = all.contains(" · ") ? all.substring(all.indexOf(" · ") + 3) : all;
        String some = width(all, font) <= room ? all : system;
        while (width(some, font) > room && some.contains(" ")) {
            some = some.substring(0, some.lastIndexOf(' '));
        }
        return cut(some, font, room);
    }

    /** The disk that was the fullest, or null. */
    private static Map.Entry<String, Double> fullest(Visits.Visit last) {
        return last == null ? null : last.disks().entrySet().stream().filter(one -> last.sizes().getOrDefault(one.getKey(), 0L) > 0)
                .map(one -> Map.entry(one.getKey(), one.getValue() / (double) last.sizes().get(one.getKey())))
                .max(Map.Entry.comparingByValue()).orElse(null);
    }

    private static String faults(Visits.Visit last) {
        return last == null || last.faults() == null ? "" : last.faults() == 0 ? t("nothing to fix") : t("{0} to fix", last.faults());
    }

    private static Color ink(double share) {
        return share >= 0.9 ? FineSigns.FAULT : share >= 0.8 ? MapSigns.AMBER : MapSigns.GREEN;
    }

    private String address(Way way) {
        if (way.sort() == Way.Sort.FOUND) {
            return way.target().host();
        }
        return way.target().username() + "@" + way.target().host() + (way.target().port() == 22 ? "" : ":" + way.target().port());
    }

    private String act(Way way) {
        return way.sort() == Way.Sort.BETWEEN ? "" : way.id().equals(moving) ? passage != null && passage.phase() == Passage.Phase.CONNECTED
                ? t("disconnect") : t("cancel") : way.lost() ? t("find it") : t("connect");
    }

    private void go(Way way) {
        if (way.id().equals(moving)) {
            hands.cancel();
        } else if (way.lost()) {
            hands.find(way.id());
        } else {
            hands.connect(way.id());
        }
    }

    // One of a few: all that is known of it

    private void whole(GraphicsContext gc, Spot spot, double y, double w, Color colour, double t) {
        Way way = spot.way();
        double top = Math.round(y - spot.tall() / 2);
        double line = top + 34;
        boolean lit = way.id().equals(chosen);
        boolean hot = hands != null && hit(HOUSE, top, w - HOUSE, spot.tall(), () -> hands.pick(way.id()), () -> hands.connect(way.id()));
        Color edge = lit ? MapSigns.CYAN : hot ? MapSigns.DIM : FineSigns.WALL;
        FineSigns.hook(gc, NODE, line - 30, line, NODE + FineSigns.ROUND + 1, MapSigns.faded(colour, 0.6), 1.3);
        FineSigns.box(gc, HOUSE, top, w - HOUSE - 1, spot.tall(), MapSigns.CYAN, lit ? 0.05 : 0.02, edge, 1.2);
        double sign = 122;
        double wide = MapSigns.port(String.valueOf(way.target().port()));
        line(gc, way, NODE + FineSigns.ROUND, sign, HOUSE - wide - 24, HOUSE, line, colour, t);
        String with = way.key() ? way.with() : t("password");
        write(gc, cut(with, FineSigns.SAID, HOUSE - sign - 12), sign, line + 23, way.lost() ? FineSigns.FAULT : MapSigns.DIM, FineSigns.SAID);
        write(gc, way.lost() ? t("file not there") : !way.kept() ? t("asked each time") : way.key() ? "" : t("remembered"), sign, line + 38,
                way.lost() ? FineSigns.FAULT : QUIET, FineSigns.SMALLEST);

        double x = HOUSE + 24;
        MapSigns.rack(gc, x, line + 3, 40, 40, way.colour(), lit || hot, false);
        x += 54;
        String act = act(way);
        double button = FineSigns.chip(act) + 14;
        double room = w - 20 - button - x - 14;
        write(gc, whole(way.title(), FineSigns.TITLE, room), x, line - 8, Color.WHITE, FineSigns.TITLE);
        if (!way.title().equals(way.target().host()) || !way.target().username().isEmpty()) {
            write(gc, fit(address(way), FineSigns.LINE, room), x, line + 13, MUTED, FineSigns.LINE);
        }
        boolean cancels = way.id().equals(moving);
        double left = w - 20 - button;
        boolean on = hands != null && hit(left, line - 14, button, 28, () -> go(way));
        FineSigns.chip(gc, left, line, button, 28, act, cancels ? MapSigns.AMBER : way.lost() ? FineSigns.FAULT : MapSigns.CYAN, on);

        double said = line + 41;
        String answers = said(way);
        double after = x + write(gc, answers, x, said, way.colour(), FineSigns.LINE) + (answers.isEmpty() ? 0 : 14);
        write(gc, runs(way, FineSigns.LINE, w - 20 - after), after, said, MUTED, FineSigns.LINE);
        if (way.last() == null) {
            return;
        }
        line(gc, HOUSE + 24, said + 18, w - 20, said + 18, FineSigns.HAIR);
        left(gc, way.last(), HOUSE + 24, said + 36, w - 20);
    }

    /** How it was left: when, what had to be repaired then, and its disks. */
    private void left(GraphicsContext gc, Visits.Visit last, double x, double y, double end) {
        LocalDateTime at = LocalDateTime.ofInstant(Instant.ofEpochMilli(last.at()), ZoneId.systemDefault());
        write(gc, t("left {0}", Figures.when(at, LocalDateTime.now())), x, y, MUTED, FineSigns.SAID);
        String faults = faults(last);
        write(gc, faults, x, y + 19, last.faults() == null ? MUTED : last.faults() == 0 ? MapSigns.GREEN : MapSigns.AMBER, FineSigns.STRONG);
        double from = x + 176;
        List<Map.Entry<String, Long>> disks = last.disks().entrySet().stream().filter(one -> last.sizes().getOrDefault(one.getKey(), 0L) > 0)
                .sorted(Comparator.comparingDouble(one -> -one.getValue() / (double) last.sizes().get(one.getKey()))).limit(2).toList();
        for (int i = 0; i < disks.size(); i++) {
            double share = disks.get(i).getValue() / (double) last.sizes().get(disks.get(i).getKey());
            double line = y + i * 19;
            double names = from + 92;
            write(gc, whole(disks.get(i).getKey(), FineSigns.SAID, 84), from, line, MapSigns.DIM, FineSigns.SAID);
            BoxSigns.ribs(gc, names, line - 5, end - 46 - names, 10, List.of(new BoxSigns.Part(share, ink(share), 0.9, "", ink(share), false)), 1, 6);
            writeTo(gc, Math.round(share * 100) + " %", end, line, ink(share), FineSigns.STRONG);
        }
    }

    // One of several

    private void row(GraphicsContext gc, Spot spot, Band band, double y, double up, double w, Color colour, double t) {
        Way way = spot.way();
        boolean deep = spot.from() >= 0;
        double box = BOX + (deep ? DEEPER : 0);
        boolean lit = way.id().equals(chosen);
        boolean known = way.sort() != Way.Sort.BETWEEN;
        double back = (deep ? SIGN + DEEPER + 48 : SIGN) - 8;
        boolean hot = known && hands != null && hit(back, y - spot.tall() / 2 + 2, w - back, spot.tall() - 4, () -> hands.pick(way.id()),
                () -> hands.connect(way.id()));
        if (lit || hot) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(back, y - spot.tall() / 2 + 2, w - back, spot.tall() - 4, 6, 6);
        }
        if (deep) {
            // It hangs from the server it is reached through.
            Spot from = band.spots().get(spot.from());
            double rail = from.size() == Size.WHOLE ? HOUSE + 44 : BOX + BOX_WIDE / 2;
            double start = up + (from.size() == Size.WHOLE ? from.bottom() : from.y() + 13);
            FineSigns.hook(gc, rail, start, y, rail + FineSigns.ROUND + 1, MapSigns.faded(MapSigns.GREEN, 0.5), 1.3);
            if (from.size() == Size.WHOLE) {
                box += 60;
            }
            line(gc, way, rail + FineSigns.ROUND, rail + 22, -1, box, y, MapSigns.GREEN, t);
        } else {
            FineSigns.hook(gc, NODE, y - 14, y, NODE + FineSigns.ROUND + 1, MapSigns.faded(colour, 0.6), 1.3);
            line(gc, way, NODE + FineSigns.ROUND, SIGN, PORT, box, y, colour, t);
        }
        MapSigns.rack(gc, box, y, BOX_WIDE, 26, way.colour(), lit || hot, way.sort() != Way.Sort.SAVED);

        double name = box + BOX_WIDE + 12;
        boolean wide = w >= 720;
        double answers = wide ? Math.round(w * 0.62) : Math.round(name + (w - name) * 0.52);
        double visit = wide ? Math.round(w * 0.8) : w;
        String act = act(way);
        double acts = act.isEmpty() ? 0 : width(act, FineSigns.SAID);
        // With nothing found of it, its name has that place too.
        boolean silent = said(way).isEmpty() && runs(way).isEmpty();
        double room = (!silent ? answers : wide && way.last() != null ? visit : w - acts) - name - 12;
        write(gc, cut(way.title(), FineSigns.WHO, room), name, y - 8, lit || hot ? Color.WHITE : known ? TEXT : MUTED, FineSigns.WHO);
        String under = way.lost() ? t("file not there") + " · " + way.with() : known ? address(way) : t("not saved");
        write(gc, fit(under, FineSigns.SAID, room), name, y + 8, way.lost() ? FineSigns.FAULT : QUIET, FineSigns.SAID);

        double most = (wide ? visit : w - acts) - answers - 14;
        String runs = runs(way, FineSigns.SMALLEST, most);
        String said = said(way);
        if (width(said, FineSigns.SAID) > most && way.knock() != null && way.knock().answers()) {
            said = way.knock().millis() + " ms";
        }
        write(gc, cut(said, FineSigns.SAID, most), answers, runs.isEmpty() ? y : y - 8, way.colour(), FineSigns.SAID);
        write(gc, runs, answers, y + 8, QUIET, FineSigns.SMALLEST);
        if (wide && way.last() != null) {
            String faults = faults(way.last());
            Map.Entry<String, Double> disk = fullest(way.last());
            write(gc, faults, visit, disk == null ? y : y - 8, way.last().faults() != null && way.last().faults() > 0 ? MapSigns.AMBER : QUIET,
                    FineSigns.SAID);
            if (disk != null) {
                BoxSigns.ribs(gc, visit, y + 4, 48, 8, List.of(new BoxSigns.Part(disk.getValue(), ink(disk.getValue()), 0.9, "",
                        ink(disk.getValue()), false)), 1, 6);
                write(gc, Math.round(disk.getValue() * 100) + " %", visit + 52, y + 8, ink(disk.getValue()), FineSigns.SMALLEST);
            }
        }
        if (!act.isEmpty() && hands != null) {
            boolean cancels = way.id().equals(moving);
            word(gc, act, w - acts, y - 9, way.lost() ? FineSigns.FAULT : cancels ? MapSigns.AMBER : MapSigns.CYAN, () -> go(way));
        }
        if (way.used() > 0) {
            writeTo(gc, Git.age(Instant.ofEpochMilli(way.used()), Instant.now()), w, y + 10, QUIET, FineSigns.SMALLEST);
        }
    }

    private void small(GraphicsContext gc, Spot spot, double y) {
        Way way = spot.way();
        boolean lit = way.id().equals(chosen);
        boolean known = way.sort() != Way.Sort.BETWEEN;
        boolean hot = known && hands != null && hit(spot.x(), y - spot.tall() / 2, spot.wide(), spot.tall(), () -> hands.pick(way.id()),
                () -> hands.connect(way.id()));
        if (lit || hot) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(spot.x() - 4, y - spot.tall() / 2, spot.wide(), spot.tall(), 6, 6);
        }
        MapSigns.rack(gc, spot.x(), y, 24, 20, way.colour(), lit || hot, !known);
        double room = spot.wide() - 40;
        write(gc, whole(way.title(), FineSigns.STRONG, room), spot.x() + 32, y - 7, lit || hot ? Color.WHITE : TEXT, FineSigns.STRONG);
        String under = way.lost() ? t("file not there") : way.knock() != null && !way.knock().answers() ? said(way) : way.target().username()
                + "@" + way.target().host();
        write(gc, fit(under, FineSigns.SMALLEST, room), spot.x() + 32, y + 7, way.lost() || way.knock() != null && !way.knock().answers()
                ? way.colour() : QUIET, FineSigns.SMALLEST);
    }

    /** One that is not known yet: what is typed for it takes its place as it is typed. */
    private void fresh(GraphicsContext gc, double y, double w, double t) {
        boolean lit = typed != null;
        boolean hot = hands != null && moving.isEmpty() && hit(NODE - 16, y - 16, w - NODE + 16, 32, hands::fresh);
        Color colour = lit || hot ? MapSigns.CYAN : MUTED;
        gc.setFill(WELL);
        gc.fillOval(NODE - 9, y - 9, 18, 18);
        FineSigns.ring(gc, NODE, y, 9, colour);
        FineSigns.plus(gc, NODE, y, colour);
        if (opening) {
            write(gc, t("opening saved servers"), 110, y, QUIET, FineSigns.LINE);
            return;
        }
        double x = 110 + write(gc, t("new server"), 110, y, lit || hot ? TEXT : MUTED, lit ? FineSigns.HEAD : FineSigns.PLAIN) + 14;
        if (lit && !typed.isBlank()) {
            Mark mark = passage == null || !moving.equals("+") && passage.phase() != Passage.Phase.FAILED ? null : passage.phase()
                    == Passage.Phase.IDLE ? null : passage.phase() == Passage.Phase.FAILED ? Mark.FAILED : passage.phase()
                    == Passage.Phase.CONNECTED ? Mark.DONE : Mark.ACTIVE;
            double box = Math.max(BOX, x + 24);
            if (mark == null) {
                FineSigns.dashed(gc, Strand.line(x, y, box - 5, y), MapSigns.faded(colour, 0.6), 1.2);
            } else {
                piece(gc, x, box - 5, y, colour, mark, t);
            }
            MapSigns.rack(gc, box, y, BOX_WIDE, 26, mark == null ? MapSigns.CYAN : Passage.colour(mark), true, true);
            write(gc, fit(typed, FineSigns.WHO, w - box - BOX_WIDE - 12), box + BOX_WIDE + 12, y, Color.WHITE, FineSigns.WHO);
        }
    }

    private void word(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, FineSigns.SAID);
        boolean hot = hit(x - 5, y - 10, wide + 10, 20, act);
        write(gc, words, x, y, hot ? Color.WHITE : colour, FineSigns.SAID);
        line(gc, x, y + 9, x + wide, y + 9, hot ? colour : FineSigns.UNDER);
    }
}
