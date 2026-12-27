package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.YardPlan.Call;
import com.kubo.ui.docker.YardPlan.Cell;
import com.kubo.ui.docker.YardPlan.Door;
import com.kubo.ui.docker.YardPlan.Group;
import com.kubo.ui.docker.YardPlan.Reach;
import com.kubo.ui.docker.YardPlan.Shelf;
import com.kubo.ui.docker.YardPlan.Store;
import com.kubo.ui.docker.YardPlan.Unit;
import com.kubo.ui.docker.YardPlan.Wire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/**
 * Everything Docker runs on the server, in one drawing: where one comes in, who calls whom, where what must not be lost is, and what
 * each one takes of the memory. The way of the one that is chosen is lit.
 */
final class DockerMap extends ClickMap {

    private static final double EARTH = 37;
    private static final double DOOR = 112;
    /** The narrowest it can be read; in a smaller tile it is moved sideways. */
    private static final double LEAST = 800;
    private static final double DIM = 0.26;
    private static final double CHIP = 42;
    private static final double SMALL_WAY = 23;
    private static final Color PAPER = MapSigns.DIM;

    private Yard yard = Yard.EMPTY;
    private Set<String> news = Set.of();
    private Map<String, String> words = Map.of();
    private List<String> order = List.of();
    private Set<String> stacks = Set.of();
    private final Set<String> unfolded = new HashSet<>();
    private String chosen = "";
    /** The stack that is looked at; null when none is. */
    private String stack;
    private boolean only;
    private YardHands hands;
    private YardPlan plan;
    private double planWide;
    private double planTall;
    private final Map<Wire, Strand> strands = new IdentityHashMap<>();
    private final Set<Object> way = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    DockerMap() {
        super(true);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            }
        });
    }

    void setHands(YardHands hands) {
        this.hands = hands;
    }

    // What is known

    /**
     * @param news   the images there is a newer version of
     * @param words  the last thing those in trouble said, by their name
     * @param settle whether the stacks may change places: on their own they stay where they are
     */
    void show(Yard yard, List<Trouble> troubles, Set<String> news, Map<String, String> words, boolean settle) {
        this.yard = yard;
        this.news = news;
        this.words = words;
        Set<String> now = Set.copyOf(yard.stacks().keySet());
        if (settle || !now.equals(stacks)) {
            order = YardPlan.order(yard, troubles);
            stacks = now;
        }
        again();
    }

    private void again() {
        plan = null;
        paint();
    }

    /** Lights this one and its way, or nobody's. */
    void choose(Box box) {
        chosen = box == null ? "" : box.name();
        stack = box == null ? null : box.stack();
        if (box != null && box.asleep()) {
            unfolded.add(box.stack());
        }
        chose();
    }

    /** Lights one stack, or none. */
    void chooseStack(String name) {
        chosen = "";
        stack = name;
        chose();
    }

    private void chose() {
        plan = null;
        if (stack != null) {
            follow();
        }
        paint();
    }

    /** Only the stack that is looked at, without what is above it. */
    void only(boolean only) {
        if (this.only != only) {
            this.only = only;
            scrollTo(0);
            again();
        }
    }

    /** The next one, or the one before, as they follow each other on the map. */
    private void step(int by) {
        if (hands == null) {
            return;
        }
        List<Box> all = new ArrayList<>();
        YardPlan its = plan();
        its.groups.forEach(group -> group.units.stream().filter(unit -> !unit.guest).sorted(Comparator.comparingInt((Unit unit) -> unit.row)
                .thenComparingInt(unit -> unit.col)).forEach(unit -> all.add(unit.box)));
        its.shelves.forEach(shelf -> shelf.cells().forEach(cell -> all.add(cell.boxes().get(0))));
        int now = all.stream().map(Box::name).toList().indexOf(chosen);
        int next = now < 0 ? by > 0 ? 0 : all.size() - 1 : now + by;
        if (next >= 0 && next < all.size()) {
            hands.open(all.get(next));
        }
    }

    // Where everything is

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double across(double width) {
        return Math.max(LEAST, width);
    }

    @Override
    protected double content(double width) {
        return plan(width, getHeight()).tall;
    }

    /** How tall it is where it may be so tall at most: as what it has to tell, and no more. */
    /** How tall all of it is with nothing left out, whatever is shown of it now. */
    double whole(double width) {
        return Math.ceil(YardPlan.of(yard, order, new YardPlan.Asked(news, words, unfolded, stack, false), Math.max(LEAST, width), 100_000).tall);
    }

    double tall(double width, double most) {
        YardPlan its = YardPlan.of(yard, order, asked(), Math.max(LEAST, width), most);
        return Math.min(most, Math.ceil(its.tall));
    }

    private YardPlan.Asked asked() {
        return new YardPlan.Asked(news, words, unfolded, stack, only && stack != null);
    }

    private YardPlan plan() {
        return plan(getWidth(), getHeight());
    }

    private YardPlan plan(double width, double height) {
        double w = Math.max(LEAST, width);
        if (plan == null || planWide != w || planTall != height) {
            plan = YardPlan.of(yard, order, asked(), w, height);
            planWide = w;
            planTall = height;
            strands.clear();
            plan.groups.forEach(group -> group.wires.forEach(wire -> strands.put(wire, strand(wire))));
            light();
        }
        return plan;
    }

    private static Strand strand(Wire wire) {
        double[] p = wire.points();
        return p.length == 4 && p[1] == p[3] ? Strand.line(p[0], p[1], p[2], p[3]) : Strand.bent(FineSigns.ROUND, p);
    }

    /** The one that is chosen, those that lead to it from where one comes in, and those it calls. */
    private void light() {
        way.clear();
        Unit its = chosen.isEmpty() ? null : plan.unit(chosen);
        if (its == null) {
            return;
        }
        way.add(its);
        Group group = plan.groups.stream().filter(one -> one.units.contains(its)).findFirst().orElseThrow();
        List<Unit> before = new ArrayList<>(List.of(its));
        for (int i = 0; i < before.size(); i++) {
            for (Wire wire : group.wires) {
                if (wire.to() == before.get(i) && !before.contains(wire.from())) {
                    before.add(wire.from());
                    way.add(wire.from());
                    way.add(wire);
                } else if (wire.to() == before.get(i)) {
                    way.add(wire);
                }
            }
        }
        for (Wire wire : group.wires) {
            if (wire.from() == its) {
                way.add(wire);
                way.add(wire.to() == null ? wire.store() : wire.to());
            }
        }
        group.doors.stream().filter(door -> before.contains(door.unit)).forEach(way::add);
        way.add(group);
        // Through a proxy of another stack, it starts at the proxy's own door.
        group.callers.forEach((unit, by) -> {
            if (before.contains(unit)) {
                through(by, unit);
            }
        });
    }

    private void through(Box proxy, Unit to) {
        for (Group group : plan.groups) {
            for (Unit unit : group.units) {
                if (!unit.guest && unit.is(proxy.name())) {
                    way.add(group);
                    way.add(unit);
                    group.doors.stream().filter(door -> door.unit == unit).forEach(way::add);
                    group.wires.stream().filter(wire -> wire.from() == unit && wire.to() != null && wire.to().guest && wire.to().box != null
                            && to.is(wire.to().box.name())).forEach(wire -> {
                                way.add(wire);
                                way.add(wire.to());
                            });
                }
            }
        }
    }

    private double alpha(Group group, Object piece) {
        return stack == null ? 1 : chosen.isEmpty() ? group.stack.equals(stack) ? 1 : DIM : way.contains(piece) ? 1 : DIM;
    }

    @Override
    protected double[] picked() {
        YardPlan its = plan();
        Unit unit = chosen.isEmpty() ? null : its.unit(chosen);
        if (unit != null) {
            return new double[]{unit.row == 0 ? unit.y - 50 : unit.y - 28, unit.y + 28};
        }
        for (Group group : its.groups) {
            if (group.stack.equals(stack)) {
                return new double[]{group.y - 16, Math.min(group.end, group.y + 90)};
            }
        }
        return null;
    }

    @Override
    protected boolean menu(MouseEvent event) {
        Box box = at(event.getX() + slide(), event.getY() + offset());
        if (box == null || hands == null) {
            return false;
        }
        hands.menu(box, new double[]{event.getScreenX(), event.getScreenY()});
        return true;
    }

    private Box at(double x, double y) {
        YardPlan its = plan();
        for (Group group : its.groups) {
            for (Unit unit : group.units) {
                if (unit.box != null && x >= unit.x - 4 && x <= unit.end + 8 && Math.abs(y - unit.y) <= 21) {
                    return unit.box;
                }
            }
        }
        for (Shelf shelf : its.shelves) {
            for (Cell cell : shelf.cells()) {
                if (x >= cell.x() && x <= cell.x() + cell.wide() && Math.abs(y - cell.y()) <= 15) {
                    return cell.boxes().size() == 1 ? cell.boxes().get(0) : null;
                }
            }
        }
        return null;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double width, double h, double t) {
        YardPlan its = plan(width, h);
        double w = its.w;
        double up = -Math.round(offset());
        gc.save();
        gc.translate(-Math.round(slide()), 0);
        boolean small = only && stack != null;
        if (small) {
            entrance(gc, its, up, t);
        } else {
            trunk(gc, its, up);
            top(gc, w, up, t);
            wall(gc, w, up + DOOR);
        }
        for (Group group : its.groups) {
            if (group.end + up > -40 && group.y + up < h + 40) {
                group(gc, its, group, up, t, small);
            }
        }
        for (Shelf shelf : its.shelves) {
            shelf(gc, its, shelf, up);
        }
        its.rests.forEach(rest -> rest(gc, rest, up));
        gc.restore();
    }

    /** What a click does, where it is drawn: the picture may have been moved sideways. */
    private boolean on(double x, double y, double wide, double tall, Runnable act, Runnable twice) {
        return hit(x - Math.round(slide()), y, wide, tall, act, twice);
    }

    private boolean on(double x, double y, double wide, double tall, Runnable act) {
        return on(x, y, wide, tall, act, null);
    }

    static Color colour(Reach reach) {
        return switch (reach) {
            case OPEN -> MapSigns.AMBER;
            case AROUND -> FineSigns.FAULT;
            case NEAR -> MapSigns.CYAN;
            case HERE -> MapSigns.GREEN;
        };
    }

    // The internet, what is taken, the wall

    private void top(GraphicsContext gc, double w, double up, double t) {
        gc.setStroke(MapSigns.faded(outside(), 0.8));
        gc.setLineWidth(1.5);
        gc.strokeLine(YardPlan.TRUNK + 0.5, up + 77, YardPlan.TRUNK + 0.5, up + DOOR - 21);
        world(gc, YardPlan.TRUNK, up + 40, EARTH, t);
        write(gc, outsideSaid(), 98, up + 26, outside(), FineSigns.HEAD);
        long ways = yard.boxes().stream().filter(Box::runs).flatMap(box -> box.doors().stream()).filter(port -> YardPlan.reach(yard, port)
                .ordinal() <= Reach.AROUND.ordinal()).map(PortMapping::hostPort).distinct().count();
        write(gc, ways == 0 ? t("no way in") : ways == 1 ? t("1 way in") : t("{0} ways in", ways), 98, up + 45, QUIET, FineSigns.SAID);
        taken(gc, w, up);
    }

    /** A server without an address of the internet is only reached from the network it is on, as far as anybody can tell from it. */
    private boolean home() {
        return !yard.around().addresses().isEmpty() && !yard.around().onInternet();
    }

    private Color outside() {
        return home() ? MapSigns.CYAN : MapSigns.MAGENTA;
    }

    private String outsideSaid() {
        return home() ? t("your network") : t("internet");
    }

    private void world(GraphicsContext gc, double x, double y, double r, double t) {
        if (home()) {
            BoxSigns.hub(gc, x, y, r * 0.86, MapSigns.CYAN);
        } else {
            Earth.draw(gc, x, y, r, t, MapSigns.MAGENTA);
        }
    }

    /** The memory and the cores of the server, by who takes them. */
    private void taken(GraphicsContext gc, double w, double up) {
        Pulse.Machine machine = yard.machine();
        double x = 286;
        double wide = w - 410;
        double said = w - 108;
        List<Box> all = yard.boxes().stream().filter(box -> box.memory() > 0).sorted(Comparator.comparingLong(Box::memory).reversed()).toList();
        long memory = yard.memoryOfBoxes();
        List<BoxSigns.Part> parts = new ArrayList<>();
        List<BoxSigns.Part> cores = new ArrayList<>();
        double busy = 0;
        for (int i = 0; i < all.size(); i++) {
            Box box = all.get(i);
            Color colour = BoxWords.colour(box);
            boolean dim = !chosen.isEmpty() && !box.name().equals(chosen) || chosen.isEmpty() && stack != null && !box.stack().equals(stack);
            boolean named = i < 3 && box.memory() > machine.memory() * 0.05 || !dim && stack != null && !chosen.isEmpty();
            parts.add(new BoxSigns.Part(box.memory(), colour, i % 2 == 0 ? 1 : 0.6,
                    named ? BoxWords.among(yard, box) + " " + BoxWords.size(box.memory()) : "",
                    colour == MapSigns.GREEN ? MUTED : colour, dim));
            if (box.cores() > 0) {
                cores.add(new BoxSigns.Part(box.cores(), colour, i % 2 == 0 ? 1 : 0.6, "", MUTED, dim));
                busy += box.cores();
            }
        }
        long rest = Math.max(0, machine.used() - memory);
        parts.add(new BoxSigns.Part(rest, BoxSigns.REST, 1, t("the rest"), MUTED, stack != null));
        writeTo(gc, t("memory"), x - 12, up + 18, MUTED, FineSigns.SAID);
        BoxSigns.ribs(gc, x, up + 8, wide, 20, parts, machine.memory(), 6);
        if (machine.memory() > 0) {
            String[] used = BoxWords.size(Math.max(machine.used(), memory)).split(" ", 2);
            String[] of = BoxWords.whole(machine.memory()).split(" ", 2);
            boolean same = used.length == 2 && of.length == 2 && used[1].equals(of[1]);
            double at = said + write(gc, used[0], said, up + 18, TEXT, FineSigns.TITLE) + 6;
            write(gc, (used.length == 2 ? used[1] + " " : "") + t("of {0}", same ? of[0] : String.join(" ", of)), at, up + 20, QUIET, FineSigns.SAID);
            onRibs(x, up + 4, wide, 40, all, machine.memory());
        }
        if (machine.cores() > 0) {
            writeTo(gc, t("cores"), x - 12, up + 62, MUTED, FineSigns.SAID);
            double most = Math.max(yard.busy(), busy);
            if (most > busy) {
                cores.add(new BoxSigns.Part(most - busy, BoxSigns.REST, 1, "", MUTED, stack != null));
            }
            BoxSigns.ribs(gc, x, up + 57, wide, 9, cores, machine.cores(), 6);
            if (yard.busy() >= 0) {
                double at = said + write(gc, BoxWords.cores(most, 1), said, up + 61, TEXT, FineSigns.WHO) + 6;
                write(gc, machine.cores() == 1 ? t("of 1 core") : t("of {0} cores", machine.cores()), at, up + 62, QUIET, FineSigns.SAID);
            }
        }
    }

    /** What each one takes of the memory leads to it. */
    private void onRibs(double x, double y, double wide, double tall, List<Box> all, long memory) {
        if (hands == null) {
            return;
        }
        int ribs = (int) Math.floor(wide / 6);
        int at = 0;
        for (Box box : all) {
            int its = (int) Math.max(1, Math.round((double) box.memory() / memory * ribs));
            if (at + its > ribs) {
                return;
            }
            on(x + at * 6, y, its * 6, tall, () -> hands.open(box));
            at += its;
        }
    }

    private static Color wallColour(Around around) {
        return around.walled() ? MapSigns.GREEN : around.open() ? MapSigns.AMBER : MUTED;
    }

    /** What lets people in, and what of it Docker goes around. */
    private void wall(GraphicsContext gc, double w, double y) {
        Around around = yard.around();
        Color colour = wallColour(around);
        List<double[]> gaps = new ArrayList<>();
        gaps.add(new double[]{YardPlan.TRUNK - 21, YardPlan.TRUNK + 21});
        double from = YardPlan.NODE + 2;
        double x = from + write(gc, BoxWords.wall(yard), from, y, colour, FineSigns.HEAD) + 12;
        if (!around.walled() && !around.open()) {
            Runnable read = hands == null ? null : hands.read();
            String said = around.root() ? t("not read") : t("needs root");
            x += read == null || around.root() ? write(gc, said, x, y, QUIET, FineSigns.LINE) : link(gc, said, x, y, MUTED, FineSigns.LINE, read);
        } else {
            boolean past = around.walled() && !around.guarded() && yard.boxes().stream().filter(Box::runs).flatMap(box -> box.doors().stream())
                    .anyMatch(port -> port.exposure() == com.kubo.model.server.ListeningPort.Exposure.PUBLIC);
            String said = around.open() ? t("not on: everything comes in") : allowed(around);
            x += write(gc, said, x, y, MUTED, FineSigns.LINE);
            if (past || around.guarded()) {
                x += write(gc, " · ", x, y, MUTED, FineSigns.LINE);
                boolean out = yard.boxes().stream().filter(Box::runs).flatMap(box -> box.doors().stream()).anyMatch(yard::aroundTheWall);
                String its = around.guarded() ? t("docker has rules of its own") : t("docker goes around it");
                x += out && hands != null ? link(gc, its, x, y, MapSigns.AMBER, FineSigns.LINE, hands::wall)
                        : write(gc, its, x, y, MUTED, FineSigns.LINE);
            }
        }
        gaps.add(new double[]{from - 6, x + 8});
        Pulse.Machine machine = yard.machine();
        if (machine.cores() > 0) {
            String its = (machine.cores() == 1 ? t("1 core") : t("{0} cores", machine.cores())) + ", " + BoxWords.whole(machine.memory());
            double server = w - Flow.width(its, FineSigns.LINE) - 10 - Flow.width(t("server"), FineSigns.HEAD);
            if (server > x + 40) {
                write(gc, t("server"), server, y, MapSigns.CYAN, FineSigns.HEAD);
                writeTo(gc, its, w, y, MUTED, FineSigns.LINE);
                gaps.add(new double[]{server - 10, w});
            }
        }
        double at = 0;
        for (double[] gap : gaps) {
            if (gap[0] > at) {
                line(gc, at, y, gap[0], y, FineSigns.WALL);
            }
            at = Math.max(at, gap[1]);
        }
        MapSigns.shield(gc, YardPlan.TRUNK, y - 1, 33, 38, colour, around.walled(), around.walled() || around.open());
        if (hands != null) {
            on(YardPlan.TRUNK - 18, y - 21, 36, 42, hands::wall);
        }
    }

    private static String allowed(Around around) {
        List<Integer> let = around.let();
        return let.isEmpty() ? t("lets nobody in") : let.size() > 4 ? t("{0} allowed", let.subList(0, 3).stream().map(String::valueOf)
                .collect(Collectors.joining(", ")) + " +" + (let.size() - 3)) : t("{0} allowed", let.stream().map(String::valueOf)
                .collect(Collectors.joining(", ")));
    }

    /** From the shield to each stack the firewall lets in, and beside it to each port Docker opened around it. */
    private void trunk(GraphicsContext gc, YardPlan its, double up) {
        double from = up + DOOR + 21;
        for (int i = its.shelves.size() - 1; i >= 0; i--) {
            Shelf shelf = its.shelves.get(i);
            if (shelf.reach() == Reach.OPEN) {
                gc.setGlobalAlpha(stack == null ? 1 : DIM);
                FineSigns.hook(gc, YardPlan.TRUNK, from, up + shelf.y(), YardPlan.NODE - 6, MapSigns.AMBER, 1.6);
            }
        }
        double low = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = its.groups.size() - 1; i >= 0; i--) {
                Group group = its.groups.get(i);
                boolean lit = alpha(group, group) == 1;
                if (group.doors.stream().anyMatch(door -> door.reach == Reach.OPEN) && lit == (pass == 1)) {
                    gc.setGlobalAlpha(lit ? 1 : DIM);
                    FineSigns.hook(gc, YardPlan.TRUNK, from, up + group.y, YardPlan.NODE - 6, MapSigns.AMBER, 1.6);
                }
            }
        }
        List<Double> out = new ArrayList<>();
        List<Double> dim = new ArrayList<>();
        for (Group group : its.groups) {
            group.doors.stream().filter(door -> door.reach == Reach.AROUND).forEach(door -> (alpha(group, door) == 1 ? out : dim).add(door.y));
        }
        its.shelves.forEach(shelf -> shelf.cells().stream().filter(cell -> cell.reach() == Reach.AROUND && cell.x() == YardPlan.PORT)
                .forEach(cell -> (stack == null ? out : dim).add(cell.y())));
        around(gc, dim, up, DIM);
        around(gc, out, up, 1);
        gc.setGlobalAlpha(1);
    }

    private static void around(GraphicsContext gc, List<Double> doors, double up, double alpha) {
        if (doors.isEmpty()) {
            return;
        }
        gc.setGlobalAlpha(alpha);
        double last = doors.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        FineSigns.cable(gc, Strand.bent(7, 30.5, up + 75, 30.5, up + 82, 12.5, up + 82, 12.5, up + last, YardPlan.PORT - 6, up + last),
                FineSigns.FAULT, 1.5);
        for (double y : doors) {
            if (y != last) {
                FineSigns.hook(gc, 12.5, up + y - 12, up + y, YardPlan.PORT - 6, FineSigns.FAULT, 1.5);
            }
            MapSigns.arrow(gc, YardPlan.PORT - 1, up + y, 1, FineSigns.FAULT);
        }
    }

    /** With one stack alone the internet is right in front of its door. */
    private void entrance(GraphicsContext gc, YardPlan its, double up, double t) {
        for (Group group : its.groups) {
            List<Door> open = group.doors.stream().filter(door -> door.reach.ordinal() <= Reach.AROUND.ordinal()).toList();
            if (!open.isEmpty()) {
                double y = up + open.get(0).y;
                for (Door door : open) {
                    FineSigns.cable(gc, FineSigns.bend(SMALL_WAY + 18, y, 70, YardPlan.PORT - 1, up + door.y), MapSigns.faded(outside(), 0.8), 1.5);
                }
                world(gc, SMALL_WAY, y, 17, t);
            }
        }
    }

    // One stack

    private void group(GraphicsContext gc, YardPlan its, Group group, double up, double t, boolean small) {
        title(gc, its, group, up);
        doors(gc, group, up, small);
        for (int pass = 0; pass < 2; pass++) {
            for (Wire wire : group.wires) {
                double alpha = alpha(group, wire);
                if (alpha == 1 == (pass == 1)) {
                    gc.setGlobalAlpha(alpha);
                    wire(gc, group, wire, up, t, alpha);
                }
            }
        }
        for (Store store : group.stores) {
            gc.setGlobalAlpha(alpha(group, store));
            store(gc, its, store, up);
        }
        for (Unit unit : group.units) {
            gc.setGlobalAlpha(alpha(group, unit));
            unit(gc, unit, up);
        }
        gc.setGlobalAlpha(1);
    }

    private static Color colour(Group group) {
        Reach reach = group.reach();
        return group.wrong() ? FineSigns.FAULT : !group.ways.isEmpty() || reach == Reach.OPEN ? MapSigns.AMBER : reach == null
                || reach == Reach.AROUND ? PAPER : colour(reach);
    }

    private void title(GraphicsContext gc, YardPlan its, Group group, double up) {
        double y = up + group.y;
        gc.setGlobalAlpha(alpha(group, group));
        Color colour = colour(group);
        boolean runs = group.all.stream().anyMatch(Box::runs);
        FineSigns.node(gc, YardPlan.NODE, y, colour, runs);
        boolean alone = group.stack.isEmpty();
        String name = alone ? t("started by hand") : group.stack;
        double right = right(gc, its, group, y);
        double room = right - YardPlan.NAME - 40;
        String said = cut(name, FineSigns.HEAD, room);
        double wide = Flow.width(said, FineSigns.HEAD);
        boolean hot = !alone && hands != null && on(YardPlan.NODE - 10, y - 11, wide + 28, 22, () -> hands.stack(group.stack));
        write(gc, said, YardPlan.NAME, y, hot ? TEXT : colour, FineSigns.HEAD);
        double x = YardPlan.NAME + wide + 9;
        x += write(gc, String.valueOf(group.all.size()), x, y, QUIET, FineSigns.LINE) + 14;
        x = names(gc, group, x, y, right);
        if (alone && hands != null) {
            String make = t("make a compose file");
            if (x + Flow.width(make, FineSigns.SAID) < right) {
                link(gc, make, x, y, MUTED, FineSigns.SAID, hands::compose);
            }
        } else if (group.ways.isEmpty() && group.reach() != null && group.reach().ordinal() > Reach.AROUND.ordinal()) {
            String only = group.reach() == Reach.HERE ? t("this server only") : t("private network only");
            if (x + Flow.width(only, FineSigns.SAID) < right) {
                write(gc, only, x, y, QUIET, FineSigns.SAID);
            }
        }
        gc.setGlobalAlpha(1);
    }

    /** The addresses people type, as many as there is room for. */
    private double names(GraphicsContext gc, Group group, double from, double y, double right) {
        double x = from;
        List<Way> ways = group.ways;
        for (int i = 0; i < ways.size(); i++) {
            Way one = ways.get(i);
            double wide = Flow.width(one.host(), FineSigns.SAID);
            String more = "+" + (ways.size() - i);
            if (x + wide + (i < ways.size() - 1 ? 34 : 0) > right) {
                if (x + 20 < right) {
                    x += write(gc, more, x, y, QUIET, FineSigns.SAID) + 12;
                }
                return x;
            }
            x += (one.opens() && hands != null ? link(gc, one.host(), x, y, PAPER, FineSigns.SAID, () -> hands.visit(one))
                    : write(gc, one.host(), x, y, PAPER, FineSigns.SAID)) + 12;
        }
        if (!ways.isEmpty() && group.reach() != Reach.OPEN) {
            String by = t("through {0}", ways.get(0).by());
            if (x + Flow.width(by, FineSigns.SAID) < right) {
                x += write(gc, by, x, y, QUIET, FineSigns.SAID) + 12;
            }
        }
        return x;
    }

    /** What is at the end of the line of a stack: those that are stopped, and its file. Gives back where that starts. */
    private double right(GraphicsContext gc, YardPlan its, Group group, double y) {
        double right = its.w;
        if (group.asleep > 0 || group.unfolded) {
            long many = group.all.stream().filter(Box::asleep).count();
            String words = group.unfolded ? t("hide the stopped ones") : many == 1 ? t("1 stopped") : t("{0} stopped", group.asleep);
            double wide = Flow.width(words, FineSigns.SAID) + 18;
            boolean hot = on(right - wide, y - 11, wide, 22, () -> unfold(group.stack));
            FineSigns.box(gc, right - wide, Math.round(y - 10), wide, 20, BoxSigns.OFF, hot ? 0.3 : 0.13, BoxSigns.OFF, 1.2);
            write(gc, words, right - wide + 9, y, hot ? TEXT : MUTED, FineSigns.SAID);
            right -= wide + 14;
        }
        String file = file(group);
        if (!file.isEmpty()) {
            double room = Math.max(120, right - YardPlan.NAME - 330);
            String said = tail(file, FineSigns.SAID, room);
            double wide = Flow.width(said, FineSigns.SAID);
            boolean hot = hands != null && on(right - wide - 6, y - 11, wide + 12, 22, () -> hands.file(group.stack));
            write(gc, said, right - wide, y, hot ? TEXT : QUIET, FineSigns.SAID);
            right -= wide + 14;
        }
        return right;
    }

    private void unfold(String stack) {
        if (!unfolded.remove(stack)) {
            unfolded.add(stack);
        }
        again();
    }

    static String file(Group group) {
        return group.stack.isEmpty() ? "" : group.all.stream().map(box -> box.facts().place().file()).filter(file -> !file.isEmpty()).findFirst()
                .orElse("");
    }

    /** The end of a path, which says more than its start. */
    static String tail(String path, Font font, double room) {
        if (Flow.width(path, font) <= room) {
            return path;
        }
        String rest = path;
        while (rest.indexOf('/', 1) > 0) {
            rest = rest.substring(rest.indexOf('/', 1));
            if (Flow.width("…" + rest, font) <= room) {
                return "…" + rest;
            }
        }
        return cut(rest, font, room);
    }

    private void doors(GraphicsContext gc, Group group, double up, boolean small) {
        double y = up + group.y + 6;
        List<Door> hooked = new ArrayList<>(group.doors.stream().filter(door -> door.reach != Reach.AROUND).toList());
        hooked.sort(Comparator.comparingDouble((Door door) -> -door.y));
        for (Door door : hooked) {
            gc.setGlobalAlpha(alpha(group, door));
            boolean mixed = door.reach == Reach.HERE && group.reach() != Reach.HERE;
            FineSigns.hook(gc, YardPlan.NODE, y, up + door.y, YardPlan.PORT - 1, MapSigns.faded(mixed ? FineSigns.DEAD : colour(door.reach),
                    small && door.reach == Reach.OPEN ? 0.35 : 0.75), 1.3);
        }
        for (Map.Entry<Unit, Box> caller : group.callers.entrySet()) {
            Unit unit = caller.getKey();
            gc.setGlobalAlpha(alpha(group, unit));
            Box box = caller.getValue();
            boolean named = yard.ways(unit.box.name()).stream().anyMatch(one -> one.through().equals(box.name()));
            Color colour = named ? MapSigns.AMBER : MapSigns.GREEN;
            FineSigns.hook(gc, YardPlan.NODE, y, up + unit.y, YardPlan.PORT + 1, MapSigns.faded(named ? colour : FineSigns.DEAD, 0.75), 1.3);
            into(gc, YardPlan.PORT + 38, up + unit.y, unit, colour);
            boolean hot = hands != null && on(YardPlan.PORT, up + unit.y - 13, 38, 26, () -> hands.open(box));
            BoxSigns.small(gc, YardPlan.PORT + 4, up + unit.y, BoxWords.colour(box), BoxWords.share(yard, box), BoxWords.look(box, hot));
            if (hot) {
                beside(gc, box.called(), YardPlan.PORT + 19, up + unit.y - 21);
            }
        }
        for (Door door : group.doors) {
            gc.setGlobalAlpha(alpha(group, door));
            Color colour = colour(door.reach);
            if (door.y == door.unit.y || door.unit.col == 0) {
                into(gc, YardPlan.PORT + CHIP + 2, up + door.y, door.unit, colour);
            } else {
                double x = door.unit.x - 20;
                FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, YardPlan.PORT + CHIP + 2, up + door.y, x, up + door.y, x, up + door.unit.y + 9,
                        door.unit.x - 8, up + door.unit.y + 9), colour, 1.6);
                MapSigns.arrow(gc, door.unit.x - 2, up + door.unit.y + 9, 1, colour);
            }
            boolean hot = hands != null && on(YardPlan.PORT - 3, up + door.y - 11, CHIP + 6, 22, () -> {
                if (door.more > 0) {
                    hands.open(door.unit.box);
                } else {
                    hands.door(door.unit.box, door.port);
                }
            });
            FineSigns.chip(gc, YardPlan.PORT, up + door.y, CHIP, door.y == door.unit.y || door.unit.col > 0 ? 20 : 18, door.words(), colour, hot);
        }
        gc.setGlobalAlpha(1);
    }

    /** From what lets in to the container it lets in to. */
    private static void into(GraphicsContext gc, double x, double y, Unit unit, Color colour) {
        FineSigns.cable(gc, Strand.line(x, y, unit.x - 8, y), colour, 1.6);
        MapSigns.arrow(gc, unit.x - 2, y, 1, colour);
    }

    /** A word that only shows under the pointer, over what is there. */
    private static void beside(GraphicsContext gc, String words, double x, double y) {
        double wide = Flow.width(words, FineSigns.SAID) + 14;
        gc.setFill(Color.web("#15151f"));
        gc.fillRoundRect(x - wide / 2, y - 9, wide, 18, 6, 6);
        write(gc, words, x - wide / 2 + 7, y, TEXT, FineSigns.SAID);
    }

    private void wire(GraphicsContext gc, Group group, Wire wire, double up, double t, double alpha) {
        Strand strand = strands.get(wire);
        double[] p = wire.points();
        double x = p[p.length - 2];
        double y = p[p.length - 1];
        gc.save();
        gc.translate(0, up);
        if (wire.call() == Call.CUT) {
            gc.setLineDashes(2, 5);
            FineSigns.cable(gc, strand, FineSigns.FAULT, 1.4);
            gc.setLineDashes();
            FineSigns.dot(gc, p[0] - 1, p[1], FineSigns.FAULT, 2.6);
            BoxSigns.cross(gc, x - 1, y, 4, FineSigns.FAULT);
            gc.restore();
            return;
        }
        Color colour = wire.store() != null ? FineSigns.VIOLET : wire.call() == Call.LIVE ? MapSigns.GREEN : MapSigns.faded(MapSigns.GREEN, 0.5);
        FineSigns.cable(gc, strand, colour, 1.5);
        MapSigns.arrow(gc, x + 5, y, 1, colour);
        if (wire.call() == Call.LIVE && alpha == 1) {
            light(gc, strand, colour, 1, t, Math.abs(wire.port() * 0.37 + p[1] * 0.013) % 1);
        }
        FineSigns.dot(gc, p[0] - 1, p[1], FineSigns.START, 2.6);
        if (wire.open() > 0 && !chosen.isEmpty() && alpha == 1 && (wire.from().is(chosen) || wire.to() != null && wire.to().is(chosen))) {
            String many = String.valueOf(wire.open());
            double turn = p[p.length - 4];
            if (p.length > 4 && x - turn < Flow.width(many, FineSigns.SMALLEST) + 14) {
                write(gc, many, turn + 6, y - 20, MUTED, FineSigns.SMALLEST);
            } else {
                writeTo(gc, many, x - 7, y - 9, MUTED, FineSigns.SMALLEST);
            }
        }
        gc.restore();
    }

    private void unit(GraphicsContext gc, Unit unit, double up) {
        double y = up + unit.y;
        Box box = unit.box;
        boolean lit = box != null && !chosen.isEmpty() && unit.is(chosen);
        if (box == null) {
            for (int i = 0; i < 2; i++) {
                BoxSigns.small(gc, unit.x + 3 - i * 3, y + 2 - i * 4, MapSigns.GREEN, 0, BoxSigns.Look.PLAIN);
            }
            write(gc, unit.name.get(0), unit.x + 40, y, MUTED, FineSigns.PLAIN);
            return;
        }
        double wide = unit.end - unit.x;
        boolean hot = hands != null && on(unit.x - 3, y - 20, wide + 9, 40, () -> hands.open(box), () -> hands.log(box));
        Color colour = BoxWords.colour(box);
        if (unit.guest) {
            BoxSigns.small(gc, unit.x, y, colour, BoxWords.share(yard, box), BoxWords.look(box, lit || hot));
            boolean two = !unit.under.isEmpty();
            lines(gc, unit.name, unit.x + 40, two ? y - 7 : y, MUTED, FineSigns.PLAIN);
            if (two) {
                write(gc, unit.under, unit.x + 40, y + 7 + (unit.name.size() - 1) * 7, QUIET, FineSigns.SMALLEST);
            }
            return;
        }
        if (unit.same.size() > 1) {
            // The others of the same service stand behind it.
            BoxSigns.box(gc, unit.x + 4, y - 4, colour, 0, BoxSigns.Look.PLAIN);
        }
        BoxSigns.box(gc, unit.x, y, colour, share(unit), BoxWords.look(box, lit || hot));
        double x = unit.x + BoxSigns.WIDE + 10;
        boolean two = unit.name.size() > 1;
        lines(gc, unit.name, x, two ? y - 7.5 : y - 7, box.runs() || box.broken() ? TEXT : MUTED, FineSigns.HEAD);
        if (!unit.beside.isEmpty()) {
            write(gc, unit.beside, x + Flow.width(unit.name.get(0), FineSigns.HEAD) + 8, two ? y - 13.5 : y - 6, QUIET, FineSigns.SMALLEST);
        }
        Color ink = !unit.told ? QUIET : BoxWords.state(yard, box).isEmpty() ? MapSigns.AMBER : colour == BoxSigns.OFF ? MUTED : colour;
        double under = two ? y + 14 : y + 8;
        double end = x + write(gc, unit.under, x, under, ink, FineSigns.SAID);
        if (unit.newer) {
            boolean on = hands != null && on(end + 2, under - 9, 16, 18, () -> hands.update(box));
            BoxSigns.newer(gc, end + 9, under - 1, on ? Color.WHITE : FineSigns.VIOLET);
        }
    }

    private double share(Unit unit) {
        return unit.same.stream().mapToDouble(box -> BoxWords.share(yard, box)).max().orElse(0);
    }

    private static void lines(GraphicsContext gc, List<String> lines, double x, double y, Color ink, Font font) {
        for (int i = 0; i < lines.size(); i++) {
            write(gc, lines.get(i), x, lines.size() == 1 ? y : y - 6 + i * 13.5, ink, font);
        }
    }

    private void store(GraphicsContext gc, YardPlan its, Store store, double up) {
        double y = up + store.y;
        double x = its.data;
        if (store.mount == null) {
            write(gc, store.name, x + 24, y, QUIET, FineSigns.LINE);
            if (hands != null) {
                on(x - 4, y - 11, its.w - x + 4, 22, () -> hands.open(store.unit.box));
            }
            return;
        }
        boolean hot = hands != null && on(x - 6, y - 11, its.w - x + 6, 22, () -> hands.data(store.unit.box, store.mount));
        Color colour = store.nameless() ? MapSigns.AMBER : FineSigns.VIOLET;
        if (store.mount.isBind()) {
            FineSigns.folder(gc, x, y, colour);
        } else {
            BoxSigns.disc(gc, x, y, colour);
        }
        String size = store.size < 0 ? "" : BoxWords.size(store.size);
        double room = its.w - x - 24 - (size.isEmpty() ? 0 : Flow.width(size, FineSigns.SAID) + 8);
        write(gc, cut(store.name, FineSigns.LINE, room), x + 24, y, hot ? Color.WHITE : store.nameless() ? MapSigns.AMBER : TEXT, FineSigns.LINE);
        writeTo(gc, size, its.w, y, QUIET, FineSigns.SAID);
    }

    // The others

    private void shelf(GraphicsContext gc, YardPlan its, Shelf shelf, double up) {
        double y = up + shelf.y();
        gc.setGlobalAlpha(stack == null ? 1 : DIM);
        Color colour = colour(shelf.reach());
        FineSigns.node(gc, YardPlan.NODE, y, colour, true);
        String said = switch (shelf.reach()) {
            case OPEN, AROUND -> home() ? t("open to the network") : com.kubo.i18n.Words.context("containers", "open to the internet");
            case NEAR -> t("private network only");
            case HERE -> t("this server only");
        };
        double x = YardPlan.NAME + write(gc, said, YardPlan.NAME, y, colour, FineSigns.HEAD) + 9;
        write(gc, String.valueOf(shelf.many()), x, y, QUIET, FineSigns.LINE);
        for (Cell cell : shelf.cells()) {
            if (cell.y() == shelf.cells().get(0).y()) {
                writeTo(gc, t("memory"), cell.x() + cell.wide(), y, QUIET, FineSigns.SMALLEST);
            }
            cell(gc, cell, up + cell.y());
        }
        gc.setGlobalAlpha(1);
    }

    private void cell(GraphicsContext gc, Cell cell, double y) {
        double x = cell.x();
        Runnable open = hands == null ? null : cell.alone() ? () -> hands.open(cell.boxes().get(0)) : () -> hands.stack(cell.stack());
        boolean hot = open != null && on(x - 4, y - 15, cell.wide() + 8, 30, open);
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRoundRect(x - 6, y - 15, cell.wide() + 12, 30, 7, 7);
        }
        Box proxy = cell.way() == null ? null : yard.named(cell.way().through());
        if (cell.port() != null) {
            FineSigns.chip(gc, x, y, 40, 19, String.valueOf(cell.port().hostPort()), colour(cell.reach()), false);
        } else if (proxy != null) {
            // It is entered by the proxy.
            BoxSigns.small(gc, x + 5, y, BoxWords.colour(proxy), BoxWords.share(yard, proxy), BoxWords.look(proxy, false));
        } else {
            line(gc, x + 8, y, x + 32, y, FineSigns.UNDER);
        }
        long memory = cell.boxes().stream().mapToLong(Box::memory).sum();
        String size = memory > 0 ? BoxWords.size(memory) : "";
        double end = x + cell.wide() - Math.max(48, Flow.width(size, FineSigns.SAID)) - 12;
        int many = cell.boxes().size();
        int fit = Math.max(1, (int) Math.floor((end - x - 58 - 128) / 22));
        int shown = many <= fit ? many : Math.max(1, fit - 1);
        double from = end - (shown < many ? shown + 1 : shown) * 22 + 4;
        double room = from - x - 58;
        write(gc, cut(cell.name(), FineSigns.STRONG, room), x + 50, y - 6.5, TEXT, FineSigns.STRONG);
        write(gc, Flow.whole(cell.under(), FineSigns.SMALLEST, room), x + 50, y + 7.5, cell.wrong() ? FineSigns.FAULT : QUIET, FineSigns.SMALLEST);
        for (int i = 0; i < shown; i++) {
            Box box = cell.boxes().get(i);
            BoxSigns.tiny(gc, from + i * 22, y, BoxWords.colour(box), BoxWords.share(yard, box), BoxWords.look(box, false));
        }
        if (shown < many) {
            write(gc, "+" + (many - shown), from + shown * 22 + 2, y, QUIET, FineSigns.SMALLEST);
        }
        writeTo(gc, size, x + cell.wide(), y, MUTED, FineSigns.SAID);
    }

    private void rest(GraphicsContext gc, YardPlan.Rest rest, double up) {
        double y = up + rest.y();
        gc.setGlobalAlpha(stack == null ? 1 : DIM);
        FineSigns.node(gc, rest.x() - (YardPlan.NAME - YardPlan.NODE), y, FineSigns.DEAD, false);
        write(gc, rest.title(), rest.x(), y, MUTED, FineSigns.HEAD);
        for (YardPlan.Quiet one : rest.all()) {
            gc.setGlobalAlpha(stack == null || one.box() == null && one.stack().equals(stack) ? 1 : DIM);
            if (hands == null) {
                write(gc, one.name(), one.x(), up + one.y(), MUTED, FineSigns.LINE);
            } else {
                link(gc, one.name(), one.x(), up + one.y(), MUTED, FineSigns.LINE, () -> {
                    if (one.box() == null) {
                        hands.stack(one.stack());
                    } else {
                        hands.open(one.box());
                    }
                });
            }
        }
        gc.setGlobalAlpha(1);
    }

    /** A word that acts, underlined. Gives back how wide it is. */
    private double link(GraphicsContext gc, String words, double x, double y, Color ink, Font font, Runnable act) {
        double wide = Flow.width(words, font);
        boolean hot = on(x - 5, y - 11, wide + 10, 23, act);
        write(gc, words, x, y, hot ? TEXT : ink, font);
        line(gc, x, y + 10, x + wide, y + 10, hot ? MUTED : FineSigns.UNDER);
        return wide;
    }

    /** What is found by these letters: a container, or its stack. */
    List<Box> found(String letters) {
        String low = letters.strip().toLowerCase(Locale.ROOT);
        return low.isEmpty() ? List.of() : yard.boxes().stream().filter(box -> box.name().toLowerCase(Locale.ROOT).contains(low)
                || box.facts().image().toLowerCase(Locale.ROOT).contains(low)).toList();
    }
}
