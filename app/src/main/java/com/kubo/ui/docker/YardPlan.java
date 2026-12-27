package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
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

/**
 * Where everything of the map of Docker stands: the stacks one under the other, in each the containers from the one that is entered
 * by to the ones they call, and what they keep at the end. When there are too many, the worst stays open and the others take a line.
 */
final class YardPlan {

    /** How far a port may be reached from. */
    enum Reach {
        /** Everybody, by the way the firewall leaves open. */
        OPEN,
        /** Everybody, although the firewall says no. */
        AROUND,
        /** A network of its own. */
        NEAR,
        /** This server only. */
        HERE
    }

    /** What a call is now. */
    enum Call { LIVE, QUIET, CUT }

    /** One container, or several of the same service, or one of another stack that these call. */
    static final class Unit {
        final Box box;
        final List<Box> same;
        /** One of another stack; {@code box} is null when it stands for several of them. */
        final boolean guest;
        final int others;
        int col;
        int row;
        double x;
        double y;
        List<String> name = List.of();
        String beside = "";
        String under = "";
        /** Whether what is under its name says how it is, and not what it runs. */
        boolean told;
        boolean wrong;
        boolean newer;
        double end;

        private Unit(Box box, List<Box> same, boolean guest, int others) {
            this.box = box;
            this.same = List.copyOf(same);
            this.guest = guest;
            this.others = others;
        }

        String key() {
            return (guest ? "→" : "") + (box == null ? "" : box.name());
        }

        boolean is(String name) {
            return same.stream().anyMatch(one -> one.name().equals(name));
        }
    }

    /** One way in, by the ports that lead to one container. */
    static final class Door {
        final Unit unit;
        final PortMapping port;
        final Reach reach;
        final int more;
        final double y;

        private Door(Unit unit, PortMapping port, Reach reach, int more, double y) {
            this.unit = unit;
            this.port = port;
            this.reach = reach;
            this.more = more;
            this.y = y;
        }

        String words() {
            return more > 0 ? "+" + more : String.valueOf(port.hostPort());
        }
    }

    /** One line from a container to what it calls, or to what it keeps. */
    record Wire(Unit from, Unit to, Store store, Call call, int port, int open, double[] points) {
    }

    /** Something a container keeps. */
    static final class Store {
        final Unit unit;
        final Mount mount;
        final int more;
        final double y;
        final String name;
        final long size;

        private Store(Unit unit, Mount mount, int more, double y, long size) {
            this.unit = unit;
            this.mount = mount;
            this.more = more;
            this.y = y;
            this.size = size;
            name = mount == null ? t("{0} others", more) : mount.isNameless() ? t("no name") : BoxStore.name(mount, unit.box.stack());
        }

        boolean nameless() {
            return mount != null && mount.isNameless();
        }
    }

    /** One stack, open. */
    static final class Group {
        final String stack;
        final List<Box> all;
        final double y;
        final List<Unit> units = new ArrayList<>();
        final List<Door> doors = new ArrayList<>();
        /** The proxies that lead to a container without a port of its own, by its name. */
        final Map<Unit, Box> callers = new LinkedHashMap<>();
        final List<Store> stores = new ArrayList<>();
        final List<Wire> wires = new ArrayList<>();
        List<Way> ways = List.of();
        int asleep;
        boolean unfolded;
        double end;

        private Group(String stack, List<Box> all, double y) {
            this.stack = stack;
            this.all = all;
            this.y = y;
        }

        /** The furthest anybody comes from by its own ports, null when it has none. */
        Reach reach() {
            Reach best = null;
            for (Door door : doors) {
                best = best == null || door.reach.ordinal() < best.ordinal() ? door.reach : best;
            }
            return best;
        }

        /** Whether what people come in by is in trouble. */
        boolean wrong() {
            return doors.stream().anyMatch(door -> door.unit.wrong) || callers.keySet().stream().anyMatch(unit -> unit.wrong);
        }
    }

    /** One stack among many, on a line. */
    record Cell(String stack, List<Box> boxes, String name, PortMapping port, Reach reach, Way way, String under, boolean wrong, double x,
                double y, double wide) {
        /** One started by hand is a cell of its own. */
        boolean alone() {
            return stack.isEmpty();
        }

        /** Where it is told: one that a name leads to is open to all, wherever its port is. */
        Reach shelf() {
            return way != null || reach == Reach.AROUND ? Reach.OPEN : reach;
        }
    }

    /** A heading over some of them. */
    record Shelf(Reach reach, int many, double y, List<Cell> cells) {
    }

    /** What has nothing running, by its name: a stack, or one container started by hand. */
    record Quiet(String name, String stack, Box box, double x, double y) {
    }

    /** Some of those, on a line or two. */
    record Rest(String title, double x, double y, List<Quiet> all) {
    }

    static final double TRUNK = 44;
    static final double NODE = 74;
    static final double NAME = 88;
    static final double PORT = 95;
    static final double FIRST = 158;
    static final double DATA = 136;
    static final double TOP = 142;
    static final double LANE = 23;
    private static final double GUTTER = 22;
    private static final double SLOT = 8;
    /** The least a name is given before it goes on two lines. */
    private static final double LEAST = 78;
    private static final double SIZE = Flow.width("000 MB", FineSigns.SMALLEST);
    private static final int MOST_STORES = 3;
    private static final int MOST_GUESTS = 3;

    /** How far apart things stand: closer when that is what it takes for all of them to be seen at length. */
    private enum Pace {
        WIDE(34, 46, 42, 44, 31, 28, 31), CLOSE(31, 42, 38, 35, 26, 25, 28);

        private final double titled;
        private final double row;
        /** Between containers that call nobody. */
        private final double calm;
        private final double after;
        private final double extra;
        /** From the last container to what stands under all of them. */
        private final double under;
        /** Between those that only have a line. */
        private final double line;

        Pace(double titled, double row, double calm, double after, double extra, double under, double line) {
            this.titled = titled;
            this.row = row;
            this.calm = calm;
            this.after = after;
            this.extra = extra;
            this.under = under;
            this.line = line;
        }
    }

    final double w;
    private final Pace pace;
    final List<Group> groups = new ArrayList<>();
    final List<Shelf> shelves = new ArrayList<>();
    final List<Rest> rests = new ArrayList<>();
    double tall;
    /** Where the three columns of containers start, and where what they keep does. */
    final double[] columns = new double[3];
    final double data;

    private final Yard yard;
    private final Set<String> news;
    private final Map<String, String> words;
    private final Set<String> unfolded;
    private final Map<String, Unit> byName = new HashMap<>();

    /**
     * What the map is asked to show.
     *
     * @param news     the images there is a newer version of
     * @param words    the last thing those in trouble said, by their name
     * @param unfolded the stacks whose stopped containers are shown
     * @param chosen   the stack that stays open whatever happens, or null
     * @param only     whether that one alone is shown, without what is above
     */
    record Asked(Set<String> news, Map<String, String> words, Set<String> unfolded, String chosen, boolean only) {
        static final Asked NOTHING = new Asked(Set.of(), Map.of(), Set.of(), null, false);
    }

    private YardPlan(Yard yard, Asked asked, Pace pace, double w) {
        this.yard = yard;
        this.pace = pace;
        this.news = asked.news();
        this.words = asked.words();
        this.unfolded = asked.unfolded();
        this.w = w;
        data = w - DATA;
    }

    /** @param order the stacks as they follow each other, the worst first */
    static YardPlan of(Yard yard, List<String> order, Asked asked, double w, double h) {
        List<String> all = new ArrayList<>(order);
        if (asked.only()) {
            YardPlan plan = new YardPlan(yard, asked, Pace.WIDE, w);
            plan.lay(all.stream().filter(stack -> stack.equals(asked.chosen())).toList(), List.of(), 12);
            return plan;
        }
        if (asked.chosen() != null && all.remove(asked.chosen())) {
            // It is where it was as long as all of them are open.
            for (Pace pace : Pace.values()) {
                YardPlan whole = made(yard, order, order.size(), asked, pace, w);
                if (whole.tall <= h) {
                    return whole;
                }
            }
            all.add(0, asked.chosen());
        }
        for (int open = all.size(); ; open--) {
            for (Pace pace : Pace.values()) {
                YardPlan plan = made(yard, all, open, asked, pace, w);
                if (plan.tall <= h || open <= 1 && pace == Pace.CLOSE) {
                    return plan;
                }
            }
        }
    }

    /** @param open how many of them are at length, from the first */
    private static YardPlan made(Yard yard, List<String> order, int open, Asked asked, Pace pace, double w) {
        YardPlan plan = new YardPlan(yard, asked, pace, w);
        plan.lay(order.subList(0, open), order.subList(open, order.size()), TOP);
        return plan;
    }

    /** The stacks, those with the worst trouble first, then those the internet comes in by; the ones started by hand after their equals. */
    static List<String> order(Yard yard, List<Trouble> troubles) {
        Map<String, Integer> weight = new HashMap<>();
        for (Trouble trouble : troubles) {
            if (trouble.box() != null) {
                weight.merge(trouble.box().stack(), trouble.kind().ordinal(), Math::min);
            }
        }
        Map<String, List<Box>> stacks = yard.stacks();
        return stacks.keySet().stream().sorted(Comparator.<String>comparingInt(stack -> weight.getOrDefault(stack, 99))
                .thenComparing(stack -> stacks.get(stack).stream().noneMatch(Box::runs))
                .thenComparing(stack -> stacks.get(stack).stream().noneMatch(box -> open(yard, box)))
                .thenComparing(String::isEmpty).thenComparing(String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private static boolean open(Yard yard, Box box) {
        return box.runs() && (box.doors().stream().anyMatch(port -> port.exposure() == Exposure.PUBLIC) || !yard.ways(box.name()).isEmpty());
    }

    static Reach reach(Yard yard, PortMapping port) {
        return switch (port.exposure()) {
            case PUBLIC -> yard.aroundTheWall(port) ? Reach.AROUND : Reach.OPEN;
            case INTERNAL -> Reach.NEAR;
            case LOCAL -> Reach.HERE;
        };
    }

    // Laying out

    private void lay(List<String> open, List<String> closed, double top) {
        Map<String, List<Box>> stacks = yard.stacks();
        double y = top;
        List<Group> made = new ArrayList<>();
        for (String stack : open) {
            Group group = new Group(stack, stacks.getOrDefault(stack, List.of()), 0);
            fill(group);
            made.add(group);
        }
        measure(made);
        for (Group group : made) {
            Group placed = new Group(group.stack, group.all, y);
            placed.units.addAll(group.units);
            placed.callers.putAll(group.callers);
            placed.ways = group.ways;
            placed.asleep = group.asleep;
            placed.unfolded = group.unfolded;
            place(placed);
            groups.add(placed);
            y = placed.end;
        }
        y = shelves(closed, stacks, y);
        if (top == TOP) {
            y = rest(t("not started"), yard.asleep().stream().map(one -> new Quiet(one.name(), one.name(), null, 0, 0)).toList(), y);
        }
        tall = Math.max(top + 40, y - 8);
    }

    /** Who is in it, who calls whom, and so in which column and on which row each one is. */
    private void fill(Group group) {
        Set<String> called = new HashSet<>();
        for (BoxTalks.Call call : yard.talks().calls()) {
            Box from = yard.named(call.from());
            if (from != null && from.runs() && from.stack().equals(group.stack)) {
                called.add(call.to());
            }
        }
        group.unfolded = unfolded.contains(group.stack);
        Map<String, List<Box>> services = new LinkedHashMap<>();
        List<Box> sorted = group.all.stream().sorted(Comparator.comparing((Box box) -> box.doors().isEmpty())
                .thenComparing(box -> yard.ways(box.name()).isEmpty()).thenComparing(box -> !box.broken()).thenComparing(Box::called)).toList();
        for (Box box : sorted) {
            // One that was stopped is out of the way, unless something still calls it.
            if (box.asleep() && !group.unfolded && !called.contains(box.name())) {
                group.asleep++;
            } else {
                boolean one = box.stack().isEmpty() || box.container().service().isEmpty() || box.facts().place().job();
                services.computeIfAbsent(one ? box.name() : "\n" + box.container().service(), any -> new ArrayList<>()).add(box);
            }
        }
        services.values().forEach(same -> group.units.add(new Unit(same.stream().filter(Box::broken).findFirst().orElse(same.get(0)), same,
                false, 0)));
        group.units.forEach(unit -> unit.same.forEach(box -> byName.put(box.name(), unit)));
        Map<Unit, Set<Unit>> calls = calls(group);
        columns(group, calls);
        rows(group, calls);
        LinkedHashSet<Way> ways = new LinkedHashSet<>();
        group.units.stream().filter(unit -> !unit.guest).forEach(unit -> unit.same.forEach(box -> ways.addAll(yard.ways(box.name()))));
        group.ways = List.copyOf(ways);
        for (Unit unit : group.units) {
            if (!unit.guest && unit.col == 0 && unit.box.doors().isEmpty()) {
                caller(group, unit);
            }
        }
    }

    /** What comes to it from another stack: the proxy when a name leads there, or else whoever calls it. */
    private void caller(Group group, Unit unit) {
        for (BoxTalks.Call call : yard.talks().calls()) {
            Box from = yard.named(call.from());
            if (from != null && unit.is(call.to()) && !from.stack().equals(group.stack)) {
                boolean named = yard.ways(call.to()).stream().anyMatch(way -> way.through().equals(from.name()));
                if (named || !group.callers.containsKey(unit)) {
                    group.callers.put(unit, from);
                }
            }
        }
        yard.ways(unit.box.name()).stream().map(way -> yard.named(way.through())).filter(java.util.Objects::nonNull)
                .filter(box -> !box.stack().equals(group.stack)).findFirst().ifPresent(box -> group.callers.put(unit, box));
    }

    private Map<Unit, Set<Unit>> calls(Group group) {
        Map<Unit, Set<Unit>> calls = new LinkedHashMap<>();
        Map<Unit, Set<Box>> away = new LinkedHashMap<>();
        for (BoxTalks.Call call : yard.talks().calls()) {
            Unit from = unit(group, call.from());
            Box to = yard.named(call.to());
            if (from == null || to == null) {
                continue;
            }
            Unit its = unit(group, call.to());
            if (its != null) {
                if (its != from) {
                    calls.computeIfAbsent(from, any -> new LinkedHashSet<>()).add(its);
                }
            } else if (!to.stack().equals(group.stack) || group.stack.isEmpty()) {
                away.computeIfAbsent(from, any -> new LinkedHashSet<>()).add(to);
            }
        }
        long guests = away.values().stream().flatMap(Collection::stream).distinct().count();
        Map<Box, Unit> there = new HashMap<>();
        away.forEach((from, all) -> {
            if (guests <= MOST_GUESTS) {
                all.forEach(box -> calls.computeIfAbsent(from, any -> new LinkedHashSet<>()).add(there.computeIfAbsent(box, any -> {
                    Unit guest = new Unit(box, List.of(box), true, 0);
                    group.units.add(guest);
                    return guest;
                })));
            } else {
                Unit many = new Unit(all.size() == 1 ? all.iterator().next() : null, List.copyOf(all), true, all.size() == 1 ? 0 : all.size());
                group.units.add(many);
                calls.computeIfAbsent(from, any -> new LinkedHashSet<>()).add(many);
            }
        });
        return calls;
    }

    private static Unit unit(Group group, String name) {
        return group.units.stream().filter(one -> !one.guest && one.is(name)).findFirst().orElse(null);
    }

    /** Each one a column after the last of those that call it; one that is called in a circle stays where it was met first. */
    private static void columns(Group group, Map<Unit, Set<Unit>> calls) {
        Set<Unit> called = new HashSet<>();
        calls.values().forEach(called::addAll);
        List<Unit> first = new ArrayList<>(group.units.stream().filter(one -> !called.contains(one)).toList());
        first.addAll(group.units.stream().filter(one -> called.contains(one) && !one.guest && !one.box.doors().isEmpty()).toList());
        first.addAll(group.units);
        Set<Unit> met = new HashSet<>();
        for (Unit unit : first) {
            deeper(unit, unit.col, calls, new ArrayList<>(), met);
        }
        group.units.forEach(one -> one.col = Math.min(2, one.col));
    }

    private static void deeper(Unit unit, int col, Map<Unit, Set<Unit>> calls, List<Unit> way, Set<Unit> met) {
        if (way.contains(unit) || met.contains(unit) && unit.col >= col) {
            return;
        }
        met.add(unit);
        unit.col = Math.max(unit.col, col);
        way.add(unit);
        for (Unit next : calls.getOrDefault(unit, Set.of())) {
            deeper(next, unit.col + 1, calls, way, met);
        }
        way.remove(unit);
    }

    /** Each one on the row of the one that calls it when it is free, or else on the next one down. */
    private static void rows(Group group, Map<Unit, Set<Unit>> calls) {
        List<Set<Integer>> taken = List.of(new HashSet<>(), new HashSet<>(), new HashSet<>());
        for (int col = 0; col < 3; col++) {
            int at = col;
            List<Unit> its = new ArrayList<>(group.units.stream().filter(one -> one.col == at).toList());
            Map<Unit, Integer> wanted = new HashMap<>();
            Map<Unit, Double> middle = new HashMap<>();
            for (Unit unit : its) {
                java.util.IntSummaryStatistics from = calls.entrySet().stream().filter(entry -> entry.getValue().contains(unit)
                        && entry.getKey().col < at).mapToInt(entry -> entry.getKey().row).summaryStatistics();
                wanted.put(unit, from.getCount() == 0 ? 0 : from.getMin());
                middle.put(unit, from.getAverage());
            }
            if (col > 0) {
                its.sort(Comparator.comparingInt((Unit unit) -> wanted.get(unit)).thenComparing(unit -> middle.get(unit))
                        .thenComparing(unit -> unit.guest));
            }
            for (Unit unit : its) {
                int row = wanted.get(unit);
                while (taken.get(col).contains(row)) {
                    row++;
                }
                unit.row = row;
                taken.get(col).add(row);
            }
        }
    }

    /** What is written beside each one, and so where the columns start: the same in every stack. */
    private void measure(List<Group> made) {
        double[] need = new double[3];
        double[] least = new double[3];
        int last = made.stream().flatMap(group -> group.units.stream()).mapToInt(unit -> unit.col).max().orElse(0);
        for (Group group : made) {
            for (Unit unit : group.units) {
                write(unit, Double.MAX_VALUE);
                double end = lead(unit) + (unit.col == last ? 0 : 12);
                need[unit.col] = Math.max(need[unit.col], end + unit.end);
                least[unit.col] = Math.max(least[unit.col], end + Math.max(LEAST, unit.told ? Flow.width(unit.under, FineSigns.SAID) : 0));
            }
        }
        double room = data - 26 - FIRST;
        double sum = GUTTER * last;
        for (int i = 0; i <= last; i++) {
            sum += need[i];
        }
        double[] wide = new double[3];
        if (sum <= room) {
            // What is left is shared, but a column is no wider than a third for that.
            double left = room - sum;
            for (int i = 0; i <= last; i++) {
                wide[i] = Math.max(need[i] + GUTTER, Math.min(need[i] + GUTTER + left / (last + 1), room / 3));
            }
        } else {
            double over = sum - room;
            double slack = 0;
            for (int i = 0; i <= last; i++) {
                slack += Math.max(0, need[i] - least[i]);
            }
            for (int i = 0; i <= last; i++) {
                wide[i] = need[i] - (slack <= 0 ? 0 : Math.min(1, over / slack) * Math.max(0, need[i] - least[i])) + GUTTER;
            }
        }
        columns[0] = FIRST;
        columns[1] = Math.round(FIRST + wide[0]);
        columns[2] = Math.round(columns[1] + wide[1]);
        for (Group group : made) {
            for (Unit unit : group.units) {
                double end = unit.col == last ? data - 26 : columns[unit.col + 1] - GUTTER - 12;
                write(unit, end - columns[unit.col] - lead(unit));
            }
        }
    }

    private static double lead(Unit unit) {
        return unit.guest ? 40 : BoxSigns.WIDE + 10;
    }

    /** The words beside it, on as many lines as they need; {@code end} is how wide they are until it is placed. */
    private void write(Unit unit, double room) {
        Box box = unit.box;
        if (box == null) {
            unit.name = List.of(t("{0} containers", unit.others));
            unit.end = Flow.width(unit.name.get(0), FineSigns.PLAIN);
            return;
        }
        String name = box.called() + (unit.same.size() > 1 ? " ×" + unit.same.size() : "");
        if (unit.guest) {
            unit.name = BoxStore.folded(name, FineSigns.PLAIN, room, 2);
            unit.under = box.stack().isEmpty() || box.stack().equals(box.called()) ? "" : box.stack();
            unit.end = wide(unit.name, unit.under, FineSigns.PLAIN);
            return;
        }
        long memory = unit.same.stream().mapToLong(Box::memory).sum();
        String state = BoxWords.state(yard, box);
        unit.wrong = box.broken();
        unit.newer = news.contains(box.facts().image());
        unit.beside = memory > 0 ? BoxWords.size(memory) : "";
        unit.told = !state.isEmpty() || box.facts().commandsDocker();
        unit.under = !state.isEmpty() ? state : unit.told ? t("commands docker") : BoxWords.runs(box);
        double first = Flow.width(name, FineSigns.HEAD);
        // As wide as any size is, so that nothing moves each time it changes.
        double beside = unit.beside.isEmpty() ? 0 : 8 + Math.max(SIZE, Flow.width(unit.beside, FineSigns.SMALLEST));
        double sign = unit.newer ? 14 : 0;
        if (!unit.told && !unit.beside.isEmpty() && first + beside > Math.max(first, Flow.width(box.version() + " · 000 MB", FineSigns.SAID)) + sign
                + 12) {
            // Next to a long name it would take too much room: it goes under it.
            unit.under = (box.version() + " · " + unit.beside).replaceFirst("^ · ", "");
            unit.beside = "";
            beside = 0;
        } else if (!unit.told && Flow.width(unit.under, FineSigns.SAID) + sign > room) {
            // The version says more than the name of what it runs.
            unit.under = box.version();
        }
        if (first + beside > room) {
            unit.beside = "";
            beside = 0;
        }
        unit.name = BoxStore.folded(name, FineSigns.HEAD, room, 2);
        unit.end = Math.max(wide(unit.name, "", FineSigns.HEAD) + beside, Flow.width(unit.under, FineSigns.SAID) + sign);
    }

    private static double wide(List<String> name, String under, javafx.scene.text.Font font) {
        return Math.max(name.stream().mapToDouble(one -> Flow.width(one, font)).max().orElse(0), Flow.width(under, FineSigns.SAID));
    }

    private void place(Group group) {
        double first = group.y + pace.titled;
        boolean calm = group.units.stream().allMatch(one -> one.col == 0 && one.name.size() == 1);
        double pitch = calm ? pace.calm : pace.row;
        int last = -1;
        for (Unit unit : group.units) {
            unit.x = columns[unit.col];
            unit.y = first + unit.row * pitch;
            unit.end = unit.x + lead(unit) + unit.end;
            last = Math.max(last, unit.row);
        }
        double[] extra = {last < 0 ? group.y - 2 : first + last * pitch, last, 0};
        double low = extra[0];
        for (Unit unit : group.units.stream().filter(one -> !one.guest).toList()) {
            low = Math.max(low, doors(group, unit, extra));
        }
        wires(group);
        // What a container keeps is on its own line when nothing is drawn after it, or else on a line under all of them.
        for (Unit unit : group.units.stream().filter(one -> !one.guest).sorted(Comparator.comparingInt((Unit one) -> -one.col)
                .thenComparingInt(one -> one.row)).toList()) {
            low = Math.max(low, stores(group, unit, pitch, extra));
        }
        boolean more = extra[0] > first + Math.max(0, last) * pitch;
        group.end = last < 0 ? group.y + 36 : Math.max(extra[0] + (more ? pace.extra : pace.after), low + pace.extra);
    }

    /** One more line under all of them, lower than whatever hangs beside the last one. */
    private double under(double[] extra) {
        extra[0] = Math.max(extra[0] + (extra[1] >= 0 ? pace.under : LANE + 1), extra[2] + LANE);
        extra[1] = -1;
        return extra[0];
    }

    /** Its ports, each once, the ones everybody reaches first. Gives back how low they come. */
    private double doors(Group group, Unit unit, double[] extra) {
        Map<Integer, PortMapping> ports = new LinkedHashMap<>();
        for (Box box : unit.same) {
            if (box.runs() || box.broken()) {
                box.doors().stream().sorted(Comparator.comparing((PortMapping port) -> reach(yard, port)).thenComparing(PortMapping::hostPort))
                        .forEach(port -> ports.putIfAbsent(port.hostPort(), port));
            }
        }
        List<PortMapping> all = List.copyOf(ports.values());
        if (all.isEmpty()) {
            return 0;
        }
        if (unit.col == 0) {
            boolean one = all.size() == 1;
            group.doors.add(new Door(unit, all.get(0), reach(yard, all.get(0)), 0, one ? unit.y : unit.y - 11));
            if (!one) {
                boolean two = all.size() == 2;
                group.doors.add(new Door(unit, all.get(1), reach(yard, all.get(1)), two ? 0 : all.size() - 1, unit.y + 11));
            }
            return unit.y + (one ? 0 : 11);
        }
        // Called by another one of the stack and open too: its port is on a line of its own, with a cable to it.
        double y = under(extra);
        group.doors.add(new Door(unit, all.get(0), reach(yard, all.get(0)), 0, y));
        return y;
    }

    // Cables

    /** Which gutters have a cable in them, by what it comes from: two that come from the same one share it. */
    private final Map<String, List<Object>> gutters = new HashMap<>();

    private double gutter(Group group, int before, Object from) {
        List<Object> its = gutters.computeIfAbsent(group.stack + "\n" + before, any -> new ArrayList<>());
        if (!its.contains(from)) {
            its.add(from);
        }
        double right = before > 2 ? data - 12 : columns[before];
        return right - GUTTER + 2 - SLOT * Math.min(2, its.indexOf(from));
    }

    private void wires(Group group) {
        Map<String, BoxTalks.Call> together = new LinkedHashMap<>();
        for (BoxTalks.Call call : yard.talks().calls()) {
            Unit from = unit(group, call.from());
            if (from == null) {
                continue;
            }
            Unit to = unit(group, call.to());
            if (to == null) {
                to = group.units.stream().filter(one -> one.guest && one.is(call.to())).findFirst().orElse(null);
            }
            if (to == null || to == from) {
                continue;
            }
            String key = group.units.indexOf(from) + ">" + group.units.indexOf(to);
            together.merge(key, call, (a, b) -> new BoxTalks.Call(a.from(), a.to(), a.port() == 0 ? b.port() : a.port(), a.open() + b.open(),
                    a.waiting() + b.waiting()));
        }
        Map<Unit, List<Unit>> arriving = new HashMap<>();
        together.forEach((key, call) -> {
            Unit from = group.units.get(Integer.parseInt(key.substring(0, key.indexOf('>'))));
            Unit to = group.units.get(Integer.parseInt(key.substring(key.indexOf('>') + 1)));
            arriving.computeIfAbsent(to, any -> new ArrayList<>()).add(from);
        });
        arriving.forEach((to, from) -> from.sort(Comparator.comparingInt((Unit one) -> one.row)));
        together.forEach((key, call) -> {
            Unit from = group.units.get(Integer.parseInt(key.substring(0, key.indexOf('>'))));
            Unit to = group.units.get(Integer.parseInt(key.substring(key.indexOf('>') + 1)));
            List<Unit> all = arriving.get(to);
            double by = all.size() == 1 ? 0 : (all.indexOf(from) - (all.size() - 1) / 2.0) * Math.min(10, 16.0 / (all.size() - 1));
            group.wires.add(new Wire(from, to, null, state(call, from, to), call.port(), call.open(), route(group, from, to, by)));
        });
    }

    private Call state(BoxTalks.Call call, Unit from, Unit to) {
        if (call.open() > 0) {
            return Call.LIVE;
        }
        if (to.box != null && !to.box.runs() || call.waiting() > 0) {
            return Call.CUT;
        }
        // In its own words: "connect ECONNREFUSED cache:6379".
        String said = words.getOrDefault(call.from(), "").toLowerCase(java.util.Locale.ROOT);
        return from.wrong && to.box != null && !said.isEmpty() && java.util.regex.Pattern.compile("\\b"
                + java.util.regex.Pattern.quote(to.box.called().toLowerCase(java.util.Locale.ROOT)) + "\\b").matcher(said).find() ? Call.CUT
                : Call.QUIET;
    }

    private boolean free(Group group, int row, int from, int to) {
        return group.units.stream().noneMatch(one -> one.row == row && one.col > from && one.col < to);
    }

    private double[] route(Group group, Unit from, Unit to, double by) {
        double x1 = from.end + 12;
        double x2 = to.x - 9;
        double y1 = from.y;
        double y2 = to.y + by;
        if (to.col > from.col && free(group, from.row, from.col, to.col)) {
            if (from.row == to.row) {
                return new double[]{x1, y2, x2, y2};
            }
            double turn = gutter(group, to.col, from);
            return new double[]{x1, y1, turn, y1, turn, y2, x2, y2};
        }
        double turn = gutter(group, from.col + 1, from);
        double lane = to.row > from.row ? to.y - LANE : from.row > to.row ? to.y + LANE : from.y + LANE;
        double last = to.col == 0 ? to.x - 20 : gutter(group, to.col, from);
        return new double[]{x1, y1, turn, y1, turn, lane, last, lane, last, y2, x2, y2};
    }

    /** What it keeps, the biggest first. Gives back how low it comes. */
    private double stores(Group group, Unit unit, double pitch, double[] extra) {
        List<Mount> all = unit.same.stream().flatMap(box -> box.data().stream()).filter(Mount::readWrite).filter(distinct())
                .sorted(Comparator.comparing(Mount::isBind).thenComparingLong(mount -> -yard.size(mount.volume()))).toList();
        boolean last = group.units.stream().noneMatch(one -> one.row == unit.row && one.col > unit.col)
                && group.wires.stream().noneMatch(wire -> crosses(wire, unit));
        int shown = all.size() <= MOST_STORES ? all.size() : MOST_STORES - 1;
        double low = 0;
        for (int i = 0; i < shown + (shown < all.size() ? 1 : 0); i++) {
            Mount mount = i < shown ? all.get(i) : null;
            double y = last && i * LANE < pitch - 10 ? unit.y + i * LANE : under(extra);
            Store store = new Store(unit, mount, mount == null ? all.size() - shown : 0, y, mount == null || mount.isBind() ? -1
                    : yard.size(mount.volume()));
            extra[2] = Math.max(extra[2], y);
            group.stores.add(store);
            double x1 = unit.end + 12;
            double x2 = data - 12;
            double turn = last ? data - 34 : gutter(group, unit.col + 1, "data of " + unit.key());
            group.wires.add(new Wire(unit, null, store, Call.QUIET, 0, 0, y == unit.y ? new double[]{x1, y, x2, y}
                    : new double[]{x1, unit.y, turn, unit.y, turn, y, x2, y}));
            low = Math.max(low, y);
        }
        return low;
    }

    /** Whether a cable runs along the line of this container, further right than it. */
    private static boolean crosses(Wire wire, Unit unit) {
        double[] p = wire.points();
        for (int i = 0; i + 3 < p.length; i += 2) {
            if (p[i + 1] == p[i + 3] && Math.abs(p[i + 1] - unit.y) < 8 && Math.max(p[i], p[i + 2]) > unit.end + 14 && wire.from() != unit) {
                return true;
            }
        }
        return wire.from() == unit && wire.to() != null && wire.to().row == unit.row && wire.to().col > unit.col;
    }

    private static java.util.function.Predicate<Mount> distinct() {
        Set<String> seen = new HashSet<>();
        return mount -> seen.add(mount.source() + mount.destination());
    }

    // The others, a line each

    private double shelves(List<String> closed, Map<String, List<Box>> stacks, double from) {
        double y = from;
        Map<Reach, List<Cell>> kinds = new java.util.EnumMap<>(Reach.class);
        List<Quiet> asleep = new ArrayList<>();
        for (String stack : closed) {
            List<List<Box>> cells = new ArrayList<>();
            if (stack.isEmpty()) {
                stacks.get(stack).forEach(box -> cells.add(List.of(box)));
            } else {
                cells.add(stacks.get(stack));
            }
            for (List<Box> boxes : cells) {
                Cell cell = cell(stack, boxes);
                if (boxes.stream().allMatch(Box::asleep)) {
                    asleep.add(new Quiet(cell.name() + (boxes.size() > 1 ? " " + boxes.size() : ""), stack, stack.isEmpty() ? boxes.get(0) : null,
                            0, 0));
                } else {
                    kinds.computeIfAbsent(cell.shelf(), any -> new ArrayList<>()).add(cell);
                }
            }
        }
        for (Map.Entry<Reach, List<Cell>> kind : kinds.entrySet()) {
            y = shelf(kind.getKey(), kind.getValue(), y);
        }
        return rest(t("stopped ones"), asleep, y);
    }

    private double shelf(Reach reach, List<Cell> cells, double y) {
        int across = w - PORT > 1040 ? 3 : 2;
        double wide = Math.floor((w - PORT + 18) / across);
        List<Cell> placed = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            Cell one = cells.get(i);
            placed.add(new Cell(one.stack(), one.boxes(), one.name(), one.port(), one.reach(), one.way(), one.under(), one.wrong(),
                    PORT + i % across * wide, y + pace.line + i / across * pace.line, wide - 18));
        }
        shelves.add(new Shelf(reach, cells.size(), y, List.copyOf(placed)));
        return y + pace.line + (cells.size() - 1) / across * pace.line + pace.line + 4;
    }

    private Cell cell(String stack, List<Box> boxes) {
        PortMapping best = null;
        for (Box box : boxes) {
            for (PortMapping port : box.runs() ? box.doors() : List.<PortMapping>of()) {
                best = best == null || reach(yard, port).ordinal() < reach(yard, best).ordinal()
                        || reach(yard, port) == reach(yard, best) && port.hostPort() == 443 ? port : best;
            }
        }
        Way way = boxes.stream().flatMap(box -> yard.ways(box.name()).stream()).findFirst().orElse(null);
        Reach reach = best != null ? reach(yard, best) : Reach.HERE;
        Box wrong = boxes.stream().filter(Box::broken).findFirst().orElse(null);
        String under = wrong != null ? (boxes.size() > 1 ? wrong.called() + " " : "") + BoxWords.state(yard, wrong) : way != null ? way.host()
                : boxes.size() == 1 ? boxes.get(0).facts().commandsDocker() ? t("commands docker") : BoxWords.runs(boxes.get(0))
                : String.join(", ", boxes.stream().map(Box::called).distinct().toList());
        return new Cell(stack, boxes, stack.isEmpty() ? boxes.get(0).called() : stack, best, reach, way, under, wrong != null, 0, 0, 0);
    }

    /** Those with nothing running, their names on the last lines. */
    private double rest(String title, List<Quiet> all, double from) {
        if (all.isEmpty()) {
            return from;
        }
        double named = Flow.width(title, FineSigns.HEAD) + 24;
        double names = all.stream().mapToDouble(one -> Flow.width(one.name(), FineSigns.LINE) + 22).sum();
        Rest before = rests.isEmpty() ? null : rests.get(rests.size() - 1);
        Quiet last = before == null ? null : before.all().get(before.all().size() - 1);
        double beside = last == null ? w : last.x() + Flow.width(last.name(), FineSigns.LINE) + 44 + (NAME - NODE);
        if (last != null && last.y() == before.y() && beside + named + names - 22 <= w) {
            // Both are short: they go on the same line.
            List<Quiet> placed = new ArrayList<>();
            double x = beside + named;
            for (Quiet one : all) {
                placed.add(new Quiet(one.name(), one.stack(), one.box(), x, before.y()));
                x += Flow.width(one.name(), FineSigns.LINE) + 22;
            }
            rests.add(new Rest(title, beside, before.y(), placed));
            return from;
        }
        double left = NAME + named;
        double x = left;
        double y = from;
        List<Quiet> placed = new ArrayList<>();
        for (Quiet one : all) {
            double wide = Flow.width(one.name(), FineSigns.LINE);
            if (x > left && x + wide > w) {
                x = left;
                y += 24;
            }
            placed.add(new Quiet(one.name(), one.stack(), one.box(), x, y));
            x += wide + 22;
        }
        rests.add(new Rest(title, NAME, from, placed));
        return y + 28;
    }

    // Finding

    Unit unit(String name) {
        return groups.stream().flatMap(group -> group.units.stream()).filter(one -> !one.guest && one.is(name)).findFirst().orElse(null);
    }

    Group group(String stack) {
        return groups.stream().filter(one -> one.stack.equals(stack)).findFirst().orElse(null);
    }
}
