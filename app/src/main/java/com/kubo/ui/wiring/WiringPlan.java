package com.kubo.ui.wiring;

import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.wiring.WiringItem.Chip;
import com.kubo.ui.wiring.WiringItem.Role;
import com.kubo.ui.wiring.WiringItem.State;
import com.kubo.ui.wiring.WiringTree.Edge;
import com.kubo.ui.wiring.WiringTree.Fate;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Paths;
import com.kubo.wiring.Paths.Path;
import com.kubo.wiring.Paths.Way;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where everything stands on the drawing of the networks: the programs of the server under its wall, then each network in a frame of its
 * own with those that are on it, each before those it calls.
 */
final class WiringPlan {

    /** Where the networks begin, right of what comes down from the internet. */
    static final double LEFT = 50;
    /** From the upper edge of a network to its first line, and from its last one to the lower edge. */
    static final double HEADER = 29;
    static final double FOOTER = 19;
    static final double PAD = 20;
    static final double BESIDE = 24;
    static final double UNDER = 32;
    /** Where the signs of the ways into the server stand, and what they are called. */
    static final double RING = 54;
    static final double NAMED = 68;
    private static final double PITCH = WiringItem.PITCH;
    private static final double LEAST = 156;

    /** A network, or those that are on none. */
    static final class Zone {
        /** Null for those that are on none. */
        final Net net;
        final State state;
        /** It is opened or closed. */
        final boolean turned;
        final int members;
        WiringTree tree;
        double x;
        double y;
        double wide;
        double tall;

        Zone(Net net, State state, boolean turned, int members) {
            this.net = net;
            this.state = state;
            this.turned = turned;
            this.members = members;
        }

        String name() {
            return net == null ? "" : net.name();
        }
    }

    /** The programs of the server somebody comes to in one way. */
    record Group(Who who, double y, double last, List<WiringItem> items) {
    }

    /** From outside to a port. @param points the first one is on what comes down from the internet, or on the edge of the network */
    record Entry(WiringItem item, Chip chip, double[] points) {
    }

    final List<Group> groups = new ArrayList<>();
    final List<Zone> zones = new ArrayList<>();
    final List<Entry> entries = new ArrayList<>();
    /**
     * The lines that are crossed where they leave, everything that leaves from there being cut: at their other end the cross would lie
     * over the lines that are still good.
     */
    final Set<Edge> early = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /** Between two programs of the server: seen when one of them is looked at. */
    final List<Edge> near = new ArrayList<>();
    double names;
    double tall;

    private final Wiring was;
    private final Wiring now;
    private final double w;
    private final Map<String, String> homes = new HashMap<>();
    private final Map<Wiring, Map<String, Set<String>>> doorsteps = new IdentityHashMap<>();

    private WiringPlan(Wiring was, Wiring now, double w) {
        this.was = was;
        this.now = now;
        this.w = w;
    }

    /** @param was what the server has; the same as what is drawn when nothing is compared; @param top where the first line is */
    static WiringPlan of(Wiring was, Wiring now, double w, double top) {
        WiringPlan plan = new WiringPlan(was, now, w);
        double y = plan.programs(top);
        plan.networks(y);
        return plan;
    }

    // The server itself

    private double programs(double top) {
        Map<Who, List<WiringItem>> all = new LinkedHashMap<>();
        for (Who who : List.of(Who.WORLD, Who.SOME, Who.UNKNOWN, Who.SHUT, Who.SERVER)) {
            all.put(who, new ArrayList<>());
        }
        for (Node node : now.programs()) {
            Map<Who, List<Door>> doors = new LinkedHashMap<>();
            for (Door door : node.doors()) {
                Who who = door.who() == Who.AT ? Who.SOME : door.who() == Who.NETS ? Who.SERVER : door.who();
                doors.computeIfAbsent(who, any -> new ArrayList<>()).add(door);
            }
            doors.forEach((who, its) -> {
                WiringItem item = new WiringItem(node, null, Role.HOME, State.PLAIN);
                item.fill(its, Set.of(), Door::who);
                changed(item);
                all.get(who).add(item);
            });
        }
        all.values().removeIf(List::isEmpty);
        names = all.keySet().stream().mapToDouble(who -> Flow.width(WiringWords.who(who), FineSigns.STRONG)).max().orElse(0);
        double from = NAMED + names + 20;
        double room = w - from;
        all.values().forEach(items -> items.forEach(item -> item.within(room)));
        double widest = all.values().stream().flatMap(List::stream).mapToDouble(item -> item.wide).max().orElse(0);
        int across = (int) Math.max(1, Math.floor(room / Math.max(112, Math.min(168, widest + 14))));
        double column = room / across;
        double y = top;
        for (Map.Entry<Who, List<WiringItem>> one : all.entrySet()) {
            double first = y;
            int at = 0;
            for (WiringItem item : one.getValue()) {
                int span = (int) Math.min(across, Math.ceil((item.wide + 8) / column));
                if (at + span > across) {
                    at = 0;
                    y += PITCH;
                }
                item.x = from + at * column;
                item.y = y;
                item.calls = now.calls().stream().anyMatch(call -> call.from().equals(item.node.name()));
                at += span;
            }
            groups.add(new Group(one.getKey(), first, y, one.getValue()));
            y += PITCH + 2;
        }
        return groups.isEmpty() ? top - 8 : y;
    }

    private void changed(WiringItem item) {
        Node old = was.node(item.node.name());
        for (Chip chip : item.chips) {
            chip.changed = old == null || old.doors().stream().noneMatch(door -> door.port() == chip.door.port()
                    && door.protocol().equals(chip.door.protocol()) && door.outside() == chip.door.outside() && door.who() == chip.door.who()
                    && door.from().equals(chip.door.from()));
        }
    }

    // The networks

    private List<Zone> order() {
        List<Zone> all = new ArrayList<>();
        for (Net net : now.nets()) {
            if (was.net(net.name()) == null) {
                all.add(new Zone(net, State.NEW, false, now.on(net.name()).size()));
            }
        }
        List<Zone> there = new ArrayList<>();
        for (Net net : was.nets()) {
            Net its = now.net(net.name());
            int many = (its == null ? was : now).on(net.name()).size();
            if (net.usual() && many == 0 && was.on(net.name()).isEmpty()) {
                continue;
            }
            there.add(new Zone(its == null ? net : its, its == null ? State.GONE : State.PLAIN, its != null && its.closed() != net.closed(), many));
        }
        // By what they are on the server, for nothing to jump about while one draws.
        there.sort(Comparator.comparing((Zone zone) -> was.on(zone.name()).isEmpty()).thenComparing(zone -> zone.net.usual())
                .thenComparing(zone -> !entered(zone.name())).thenComparing(zone -> -was.on(zone.name()).size()).thenComparing(Zone::name));
        all.addAll(there);
        if (!now.alone().isEmpty()) {
            all.add(new Zone(null, State.PLAIN, false, now.alone().size()));
        }
        return all;
    }

    private boolean entered(String net) {
        return was.on(net).stream().anyMatch(node -> net.equals(home(was, node)) && node.doors().stream().anyMatch(door -> door.open()
                && door.published()));
    }

    /** Where all that is known of one is shown: the network its ports are reached by, for a port to be drawn once. */
    private String home(Wiring all, Node node) {
        List<String> nets = node.nets();
        if (nets.isEmpty()) {
            return "";
        }
        boolean published = node.doors().stream().anyMatch(Door::published);
        return nets.stream().min(Comparator.comparing((String name) -> all.net(name) == null || published && all.net(name).closed())
                .thenComparing(name -> all.net(name) == null || node.stack().isEmpty() || !all.net(name).stack().equals(node.stack()))
                .thenComparing(name -> !doorstep(all, node).contains(name))
                .thenComparing(name -> all.net(name) == null || all.net(name).closed()))
                .orElse("");
    }

    /** The networks one is called by. */
    private Set<String> doorstep(Wiring all, Node node) {
        return doorsteps.computeIfAbsent(all, any -> {
            Map<String, Set<String>> by = new HashMap<>();
            for (Call call : all.calls()) {
                by.computeIfAbsent(call.to(), its -> new HashSet<>()).add(Fallout.path(all, call).net());
            }
            return by;
        }).getOrDefault(node.name(), Set.of());
    }

    private void networks(double top) {
        // One stays at home where it was as long as it is there.
        for (Node node : now.nodes()) {
            Node old = was.node(node.name());
            String before = old == null ? "" : home(was, old);
            boolean stays = node.on(before) && (now.net(before) != null && (!now.net(before).closed() || !Paths.outside(now, node)
                    || node.doors().stream().noneMatch(Door::published)));
            homes.put(node.name(), stays ? before : home(now, node));
        }
        Map<String, List<Tie>> ties = ties();
        double most = w - LEFT - 2 * PAD;
        List<Zone> all = order();
        for (Zone zone : all) {
            zone.tree = tree(zone, ties.getOrDefault(zone.name(), List.of()), most);
            double title = zone.net == null ? 0 : 26 + Flow.width(zone.name(), FineSigns.STRONG) + 10 + Flow.width(zone.net.range(), FineSigns.SAID)
                    + 14 + Flow.width(WiringWords.state(zone.net), FineSigns.SAID) + 30;
            zone.wide = Math.min(w - LEFT, Math.max(LEAST, Math.max(title, zone.tree.wide + 2 * PAD)));
            zone.tall = HEADER + Math.max(PITCH, zone.tree.tall) - PITCH + FOOTER;
        }
        double y = top + 14;
        for (int i = 0; i < all.size(); ) {
            int end = i;
            double wide = -BESIDE;
            while (end < all.size() && (end == i || wide + BESIDE + all.get(end).wide <= w - LEFT)) {
                wide += BESIDE + all.get(end++).wide;
            }
            List<Zone> line = all.subList(i, end);
            double tallest = line.stream().mapToDouble(zone -> zone.tall).max().orElse(0);
            double more = (w - LEFT - wide) / line.size();
            double x = LEFT;
            for (Zone zone : line) {
                zone.x = x;
                zone.y = y;
                zone.wide += more;
                zone.tall = tallest;
                x += zone.wide + BESIDE;
                settle(zone);
            }
            y += tallest + UNDER;
            i = end;
        }
        zones.addAll(all);
        tall = y - UNDER + 14;
        for (Zone zone : all) {
            List<Edge> edges = zone.tree.cables.stream().map(WiringTree.Cable::edge).toList();
            for (Edge edge : edges) {
                if (edge.fate().bad() && edge.from() != null && (edge.to() == null || edge.to().state != State.GONE)
                        && edges.stream().allMatch(one -> one.from() != edge.from() || one.fate().bad())) {
                    early.add(edge);
                }
            }
        }
    }

    /** Puts what is in a network where the network is, and leads the internet to its ports. */
    private void settle(Zone zone) {
        double dx = zone.x + PAD;
        double dy = zone.y + HEADER;
        for (WiringItem item : zone.tree.items) {
            item.x += dx;
            item.y += dy;
        }
        for (WiringTree.Cable cable : zone.tree.cables) {
            for (int i = 0; i < cable.points().length; i += 2) {
                cable.points()[i] += dx;
                cable.points()[i + 1] += dy;
            }
        }
        boolean first = zone.x == LEFT;
        for (WiringItem item : zone.tree.items) {
            Chip chip = item.open();
            if (chip != null) {
                boolean above = !item.leads || chip != item.chips.get(0);
                double run = above ? item.y - PITCH / 2 : item.y;
                List<Double> all = new ArrayList<>();
                if (!first) {
                    all.addAll(List.of(zone.x - 10, zone.y - 17, zone.x - 10, run));
                } else {
                    all.addAll(List.of(0.0, run));
                }
                if (above) {
                    double middle = item.x + chip.x + chip.wide / 2;
                    all.addAll(List.of(middle, run, middle, item.y + chip.y - 10));
                } else {
                    all.addAll(List.of(item.x + chip.x - 1, item.y));
                }
                entries.add(new Entry(item, chip, all.stream().mapToDouble(Double::doubleValue).toArray()));
            }
        }
    }

    // Who calls whom

    /** A call where it goes by. @param guest the one that is not on this network */
    private record Tie(Call call, Fate fate) {
    }

    private Map<String, List<Tie>> ties() {
        Map<String, List<Tie>> all = new HashMap<>();
        List<Call> calls = new ArrayList<>(now.calls());
        was.calls().stream().filter(call -> calls.stream().noneMatch(call::same)).forEach(calls::add);
        Set<String> seen = new HashSet<>();
        for (Call call : calls) {
            if (!seen.add(call.from() + "\n" + call.to() + "\n" + call.port())) {
                continue;
            }
            Node from = now.node(call.from());
            Node to = now.node(call.to());
            if (from == null || to == null) {
                continue;
            }
            boolean kept = now.calls().stream().anyMatch(call::same);
            Path after = kept ? Fallout.path(now, call) : Path.NONE;
            Path before = Fallout.path(was, call);
            boolean drawn = call.drawn() && kept && was.calls().stream().noneMatch(call::same);
            Path path = after.there() ? after : before;
            Fate fate = drawn ? after.there() ? Fate.NEW : Fate.VAIN : !after.there() ? before.there() ? Fate.CUT : Fate.MISSING
                    : !after.sure() ? Fate.UNSURE : before.there() && before.way() != Way.BARE && call.port() > 0
                    && !before.where().equals(after.where()) ? Fate.MOVED : Fate.PLAIN;
            if (path.way() == Way.SELF) {
                near.add(new Edge(call, null, null, fate));
                continue;
            }
            String where = path.way() == Way.PORT || !path.there() ? homes.get((to.container() ? to : from).name()) : path.net();
            all.computeIfAbsent(where == null ? "" : where, any -> new ArrayList<>()).add(new Tie(call, fate));
        }
        return all;
    }

    private WiringTree tree(Zone zone, List<Tie> ties, double most) {
        String net = zone.name();
        Map<String, Set<Integer>> called = new HashMap<>();
        ties.forEach(tie -> called.computeIfAbsent(tie.call().to(), any -> new HashSet<>()).add(tie.call().port()));
        Map<String, WiringItem> items = new LinkedHashMap<>();
        for (Node node : now.nodes()) {
            Node old = was.node(node.name());
            boolean on = zone.net == null ? node.container() && node.nets().isEmpty() : node.on(net) && zone.state != State.GONE;
            boolean before = zone.net == null ? on : old != null && old.on(net);
            if (!on && !before) {
                continue;
            }
            State state = !on ? State.GONE : before ? State.PLAIN : State.NEW;
            Role role = zone.net == null || on && net.equals(homes.get(node.name())) ? Role.HOME : on ? Role.ECHO : Role.HOME;
            items.put(node.name(), item(node, zone.net, role, state, called.getOrDefault(node.name(), Set.of())));
        }
        for (Tie tie : ties) {
            for (String name : List.of(tie.call().from(), tie.call().to())) {
                if (!items.containsKey(name)) {
                    items.put(name, item(now.node(name), zone.net, Role.GUEST, State.PLAIN, called.getOrDefault(name, Set.of())));
                }
            }
        }
        List<Edge> edges = new ArrayList<>();
        for (Tie tie : ties) {
            WiringItem from = items.get(tie.call().from());
            from.calls = true;
            edges.add(new Edge(tie.call(), from, items.get(tie.call().to()), tie.fate()));
        }
        return WiringTree.of(List.copyOf(items.values()), edges, most);
    }

    private WiringItem item(Node node, Net net, Role role, State state, Set<Integer> called) {
        WiringItem item = new WiringItem(node, net, role, state);
        List<Door> doors = new ArrayList<>(node.doors());
        for (int port : called) {
            if (port > 0 && doors.stream().noneMatch(door -> door.port() == port)) {
                doors.add(Door.inside(port, "tcp"));
            }
        }
        if (role != Role.HOME || state == State.GONE) {
            doors.removeIf(door -> !called.contains(door.port()));
        }
        // A server knows many ports it never uses: those somebody comes to first.
        doors.sort(Comparator.comparingInt((Door door) -> rank(Paths.who(now, node, door))).thenComparing(door -> door.ear() == Door.Ear.NOBODY)
                .thenComparingInt(Door::port));
        item.fill(doors, called, door -> Paths.who(now, node, door));
        if (role == Role.HOME && state != State.GONE) {
            changed(item);
        }
        return item;
    }

    private static int rank(Who who) {
        return switch (who) {
            case WORLD -> 0;
            case SOME, AT -> 1;
            case SERVER -> 2;
            default -> 3;
        };
    }

    // Finding again

    Zone zone(String net) {
        return zones.stream().filter(one -> one.name().equals(net)).findFirst().orElse(null);
    }

    /** Everywhere one of them stands. */
    List<WiringItem> places(String node) {
        List<WiringItem> all = new ArrayList<>();
        groups.forEach(group -> group.items().stream().filter(item -> item.is(node)).forEach(all::add));
        zones.forEach(zone -> zone.tree.items.stream().filter(item -> item.is(node)).forEach(all::add));
        return all;
    }

    int open() {
        return (int) groups.stream().filter(group -> group.who() == Who.WORLD).flatMap(group -> group.items().stream())
                .mapToLong(item -> item.chips.size() + item.more).sum() + (int) zones.stream().flatMap(zone -> zone.tree.items.stream())
                .flatMap(item -> item.role == Role.HOME && item.state != State.GONE ? item.chips.stream() : java.util.stream.Stream.empty())
                .filter(chip -> chip.who == Who.WORLD).count();
    }
}
