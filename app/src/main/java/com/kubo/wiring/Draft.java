package com.kubo.wiring;

import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.wiring.Refusal.Why;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The networks of a server as somebody redraws them. Nothing here touches the server: each gesture gives another drawing, and the one
 * before is kept to come back to.
 */
public final class Draft {

    /** How two of them are tied. */
    public enum Tie {
        /** On a network both are on: the one that calls joins one the other is on. */
        JOIN,
        /** On a closed network of their own. */
        APART,
        /** By a port of the server. */
        PORT
    }

    private static final int KEPT = 200;

    private final Wiring was;
    private Wiring now;
    private final Deque<Wiring> before = new ArrayDeque<>();

    public Draft(Wiring was) {
        this.was = was;
        this.now = was;
    }

    /** One that begins with something drawn already: the same again on what the server is now, or what was done the other way round. */
    public Draft(Wiring was, Wiring now) {
        this.was = was;
        this.now = now;
    }

    public Wiring was() {
        return was;
    }

    public Wiring now() {
        return now;
    }

    public boolean touched() {
        return !Shift.between(was, now).isEmpty();
    }

    public boolean undoes() {
        return !before.isEmpty();
    }

    public void undo() {
        if (!before.isEmpty()) {
            now = before.pop();
        }
    }

    /** All of it is thrown away, which can be undone like any other gesture. */
    public void again() {
        take(was);
    }

    private void take(Wiring next) {
        if (!next.equals(now)) {
            before.push(now);
            if (before.size() > KEPT) {
                before.removeLast();
            }
            now = next;
        }
    }

    // Networks

    /** One more network, whose range is the first that is free. */
    public Net make(String name, boolean closed) throws Refusal {
        Wiring next = made(now, name, closed);
        take(next);
        return next.net(name);
    }

    private static Wiring made(Wiring all, String name, boolean closed) throws Refusal {
        check(all, name);
        List<String> taken = new ArrayList<>(all.site().taken());
        all.nets().forEach(net -> taken.add(net.range()));
        String range = Ranges.free(taken);
        if (range.isEmpty()) {
            throw new Refusal(Why.FULL, name);
        }
        List<Net> nets = new ArrayList<>(all.nets());
        nets.add(new Net(name, closed, range, Ranges.gate(range), null));
        return Shift.welcomed(all.nets(nets), name);
    }

    private static void check(Wiring all, String name) throws Refusal {
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,62}") || Set.of("bridge", "host", "none", "default").contains(name)) {
            throw new Refusal(Why.NAME, name);
        }
        if (all.net(name) != null) {
            throw new Refusal(Why.TAKEN, name);
        }
    }

    /** Only a new one: Docker renames none. */
    public void name(String net, String another) throws Refusal {
        Net its = now.net(net);
        if (its == null || another.equals(net)) {
            return;
        }
        if (!its.fresh()) {
            throw new Refusal(Why.NOT_OURS, net);
        }
        check(now, another);
        take(now.net(net, one -> one.called(another)).nodes(node -> node.on(swap(node.nets(), net, another))
                .with(node.doors().stream().map(door -> door.nets(swap(door.nets(), net, another))).toList())));
    }

    private static List<String> swap(List<String> all, String one, String other) {
        return all.stream().map(its -> its.equals(one) ? other : its).toList();
    }

    /** The addresses a new one gives. */
    public void range(String net, String range) throws Refusal {
        Net its = now.net(net);
        if (its == null || !its.fresh()) {
            throw new Refusal(Why.NOT_OURS, net);
        }
        int bits = Ranges.bits(range);
        if (bits < 8 || bits > 29) {
            throw new Refusal(Why.ADDRESS, range);
        }
        String clean = Ranges.of(range);
        for (String taken : now.site().taken()) {
            if (Ranges.overlap(taken, clean)) {
                throw new Refusal(Why.TAKEN, taken);
            }
        }
        for (Net other : now.nets()) {
            if (!other.name().equals(net) && Ranges.overlap(other.range(), clean)) {
                throw new Refusal(Why.TAKEN, other.name());
            }
        }
        take(now.net(net, one -> new Net(one.name(), one.closed(), clean, Ranges.gate(clean), null)));
    }

    /** Closes an open one, opens a closed one. */
    public void turn(String net, boolean closed) throws Refusal {
        Net its = now.net(net);
        if (its == null || its.usual() || !its.ours()) {
            throw new Refusal(Why.NOT_OURS, net);
        }
        take(now.net(net, one -> one.closed(closed)));
    }

    /** Takes a network away, and everybody off it. */
    public void drop(String net) throws Refusal {
        Net its = now.net(net);
        if (its == null || its.usual() || !its.ours()) {
            throw new Refusal(Why.NOT_OURS, net);
        }
        take(now.nets(now.nets().stream().filter(one -> !one.name().equals(net)).toList())
                .nodes(node -> node.on(without(node.nets(), net))
                        .with(node.doors().stream().map(door -> door.nets(without(door.nets(), net))).toList())));
    }

    /** What was taken away stays after all, with nobody on it. */
    public void keep(String net) {
        Net old = was.net(net);
        if (old != null && now.net(net) == null) {
            List<Net> nets = new ArrayList<>(now.nets());
            nets.add(old);
            take(now.nets(nets));
        }
    }

    /** What was taken away comes back, with those that were on it. */
    public void back(String net) {
        Net old = was.net(net);
        if (old == null || now.net(net) != null) {
            return;
        }
        List<Net> nets = new ArrayList<>(now.nets());
        nets.add(old);
        take(now.nets(nets).nodes(node -> {
            Node its = was.node(node.name());
            Node on = its != null && its.on(net) ? node.on(and(node.nets(), net)) : node;
            return on.with(on.doors().stream().map(door -> {
                Door before = its == null ? null : its.door(door.port(), door.protocol());
                return before != null && before.nets().contains(net) ? door.nets(and(door.nets(), net)) : door;
            }).toList());
        }));
    }

    private static List<String> without(List<String> all, String one) {
        return all.contains(one) ? all.stream().filter(its -> !its.equals(one)).toList() : all;
    }

    private static List<String> and(List<String> all, String one) {
        if (all.contains(one)) {
            return all;
        }
        List<String> more = new ArrayList<>(all);
        more.add(one);
        return more;
    }

    // Who is on them

    /** Puts a container on a network. A program of the server cannot be on one: its ports are opened to those that are. */
    public void plug(String node, String net) throws Refusal {
        take(plugged(now, node, net));
    }

    private static Wiring plugged(Wiring all, String name, String net) throws Refusal {
        Node node = all.node(name);
        Net its = all.net(net);
        if (node == null || its == null || !node.free()) {
            throw new Refusal(Why.BORROWED, name);
        }
        if (!its.ours() && !its.made().attachable()) {
            throw new Refusal(Why.NOT_OURS, net);
        }
        return all.node(name, one -> one.on(and(one.nets(), net)));
    }

    public void unplug(String node, String net) throws Refusal {
        Node its = now.node(node);
        if (its == null || !its.free()) {
            throw new Refusal(Why.BORROWED, node);
        }
        take(now.node(node, one -> one.on(without(one.nets(), net))));
    }

    /** From one network to another, in one gesture. */
    public void move(String node, String from, String to) throws Refusal {
        take(plugged(now, node, to).node(node, one -> one.on(without(one.nets(), from))));
    }

    /** A new network with these on it: what is drawn by dropping one beside the others. */
    public Net gather(String name, boolean closed, List<String> nodes) throws Refusal {
        Wiring next = made(now, name, closed);
        for (String node : nodes) {
            next = plugged(next, node, name);
        }
        take(next);
        return next.net(name);
    }

    /** Off every network but this one, which is made: nobody else reaches it. */
    public Net seclude(String node, String name, boolean closed) throws Refusal {
        Wiring next = plugged(made(now, name, closed), node, name).node(node, one -> one.on(List.of(name)));
        take(next);
        return next.net(name);
    }

    // Who calls whom

    /** The network a container joins to call another: one of its own rather than the usual one of Docker, closed rather than open. */
    static Net joined(Wiring all, Node to) {
        return all.nets().stream().filter(net -> to.on(net.name()) && !net.usual() && net.ours())
                .min(java.util.Comparator.comparing((Net net) -> net.closed() ? 0 : 1)).orElse(null);
    }

    /**
     * Lets one of them call another, and does what it takes: puts both on a network, or opens a port of the server to a network.
     *
     * @param how null for the way that changes least
     */
    public void link(String from, String to, int port, String protocol, Tie how) throws Refusal {
        Node one = now.node(from);
        Node two = now.node(to);
        if (one == null || two == null || from.equals(to)) {
            return;
        }
        Door door = two.door(port, protocol);
        Wiring next = drawn(now, new Call(from, to, port, 0, true));
        if (how == null && Paths.between(now, one, two, door).there()
                && Paths.between(now, one, two, door).way() != Paths.Way.BARE) {
            take(next);
            return;
        }
        if (!two.container()) {
            next = one.container() ? let(next, one, two, door) : next;
        } else if (!one.container() || how == Tie.PORT) {
            next = lead(next, one, two, door);
        } else {
            Net its = how == Tie.APART ? null : joined(next, two);
            if (its == null) {
                next = pair(next, one, two);
            } else {
                next = plugged(next, one.name(), its.name());
            }
        }
        take(next);
    }

    /** The same tie another way, in one gesture: the way there is goes. */
    public void tie(Call call, String protocol, Tie how) throws Refusal {
        Wiring start = now;
        int kept = before.size();
        Wiring next = null;
        try {
            cut(call);
            link(call.from(), call.to(), call.port(), protocol, how);
            next = now;
        } finally {
            now = start;
            while (before.size() > kept) {
                before.pop();
            }
        }
        take(next);
    }

    private static Wiring drawn(Wiring all, Call call) {
        if (all.calls().stream().anyMatch(call::same)) {
            return all;
        }
        List<Call> calls = new ArrayList<>(all.calls());
        calls.add(call);
        return all.calls(calls);
    }

    /** A closed network for the two of them. */
    private static Wiring pair(Wiring all, Node one, Node two) throws Refusal {
        String name = free(all, plain(one.called()) + "-" + plain(two.called()));
        return plugged(plugged(made(all, name, true), one.name(), name), two.name(), name);
    }

    static String plain(String name) {
        String plain = name.replaceAll("[^A-Za-z0-9_.-]+", "-").replaceAll("^[^A-Za-z0-9]+", "");
        return plain.isEmpty() ? "net" : plain.length() > 26 ? plain.substring(0, 26) : plain;
    }

    /** This name, or the same with a number when one is called so. */
    public static String free(Wiring all, String name) {
        String free = name;
        for (int i = 2; all.net(free) != null || Set.of("bridge", "host", "none", "default").contains(free); i++) {
            free = name + "-" + i;
        }
        return free;
    }

    /** Lets a network of the first one come to a program of the server. */
    private static Wiring let(Wiring all, Node one, Node two, Door door) throws Refusal {
        if (door == null) {
            throw new Refusal(Why.WITHIN, two.name());
        }
        Wiring next = all;
        Net by = one.nets().stream().map(all::net).filter(net -> net != null && net.ours() && !net.usual()).min(
                java.util.Comparator.comparing((Net net) -> net.closed() ? 0 : 1)).orElse(null);
        if (by == null) {
            String name = free(all, plain(one.called()) + "-" + plain(two.called()));
            next = plugged(made(all, name, true), one.name(), name);
            by = next.net(name);
        }
        return let(next, two.name(), door, by.name(), true);
    }

    /** Opens a port of a program of the server to those on a network, or closes it to them. */
    public void let(String node, Door door, String net, boolean on) throws Refusal {
        take(let(now, node, door, net, on));
    }

    private static Wiring let(Wiring all, String node, Door door, String net, boolean on) throws Refusal {
        Site site = all.site();
        if (door.within() && on && !site.relays()) {
            throw new Refusal(Why.WITHIN, node);
        }
        if (!door.within() && site.bare()) {
            throw new Refusal(Why.NO_WALL, node);
        }
        if (!door.within() && !site.steers()) {
            throw new Refusal(Why.WALL, site.wall().title());
        }
        return all.node(node, one -> one.with(door, door.nets(on ? and(door.nets(), net) : without(door.nets(), net))));
    }

    /** Makes a port of the server lead to a container, for the server itself. */
    private static Wiring lead(Wiring all, Node one, Node two, Door door) throws Refusal {
        if (door == null) {
            throw new Refusal(Why.WITHIN, two.name());
        }
        Wiring next = all;
        if (!Paths.outside(all, two)) {
            // The ports of the server lead to nobody whose networks are all closed.
            String name = free(all, plain(two.called()) + "-out");
            next = plugged(made(all, name, false), two.name(), name);
        }
        boolean far = one.container();
        if (door.who() == Who.NETS || far && door.who() == Who.SERVER) {
            Who who = far ? Who.WORLD : Who.SERVER;
            next = next.node(two.name(), its -> its.with(door, door.outside(door.published() ? door.outside() : port(all, door))
                    .who(who, List.of())));
        }
        return next;
    }

    /** The port of the server that is given to one of a container: the same when nobody has it. */
    public static int port(Wiring all, Door door) {
        int port = door.port();
        while (held(all, port, door.protocol(), null)) {
            port = port >= 65535 ? 1024 : port + (port < 1024 ? 8000 : 1);
        }
        return port;
    }

    /** Whether something of the server holds this port, but for this door. */
    static boolean held(Wiring all, int port, String protocol, Door but) {
        boolean drawn = all.nodes().stream().flatMap(node -> node.doors().stream()).anyMatch(door -> door != but
                && door.outside() == port && door.protocol().equals(protocol));
        return drawn || but == null && all.site().ports().contains(port + "/" + protocol);
    }

    /**
     * One no longer reaches the other. The one that calls leaves the networks they share, when nothing else keeps it there; otherwise the
     * other one leaves with those that still need it.
     */
    public void cut(Call call) throws Refusal {
        Node from = now.node(call.from());
        Node to = now.node(call.to());
        if (from == null || to == null) {
            return;
        }
        Wiring next = now.calls(now.calls().stream().filter(one -> !(one.drawn() && one.same(call))).toList());
        if (from.container() && to.container()) {
            for (Net net : next.shared(from, to)) {
                next = parted(next, call.from(), call.to(), net);
            }
            Door door = to.door(call.port(), "tcp");
            if (door != null && Paths.between(next, next.node(call.from()), next.node(call.to()), door).way() == Paths.Way.PORT) {
                next = next.node(call.to(), one -> one.with(door, door.who(Who.SERVER, List.of())));
            }
        } else if (from.container()) {
            for (Door door : to.doors()) {
                if (door.port() == call.port() || call.port() == 0) {
                    for (String net : from.nets()) {
                        if (door.nets().contains(net)) {
                            next = let(next, to.name(), next.node(to.name()).door(door.port(), door.protocol()), net, false);
                        }
                    }
                }
            }
        } else if (to.container()) {
            for (Door door : to.doors()) {
                if (door.port() == call.port() && door.published()) {
                    next = next.node(to.name(), one -> one.with(door, door.who(Who.NETS, List.of())));
                }
            }
        }
        take(next);
    }

    private static Wiring parted(Wiring all, String from, String to, Net net) throws Refusal {
        Node one = all.node(from);
        Node two = all.node(to);
        Set<String> needs = new LinkedHashSet<>();
        Set<String> callers = new LinkedHashSet<>();
        for (Call call : all.calls()) {
            boolean on = all.node(call.from()) != null && all.node(call.from()).on(net.name()) && all.node(call.to()) != null
                    && all.node(call.to()).on(net.name());
            if (!on || all.shared(all.node(call.from()), all.node(call.to())).size() > 1) {
                // They do not meet there, or they still do elsewhere.
                continue;
            }
            if (call.from().equals(from) && !call.to().equals(to) || call.to().equals(from) && !call.from().equals(to)) {
                needs.add(call.from().equals(from) ? call.to() : call.from());
            }
            if (call.to().equals(to) && !call.from().equals(from) || call.from().equals(to) && !call.to().equals(from)) {
                callers.add(call.from().equals(to) ? call.to() : call.from());
            }
        }
        if (needs.isEmpty()) {
            return left(all, one, net);
        }
        if (callers.isEmpty()) {
            return left(all, two, net);
        }
        // Both are needed there by others: the one that answers goes elsewhere with those.
        String name = free(all, plain(two.called()) + "-private");
        Wiring next = plugged(made(all, name, true), to, name);
        for (String caller : callers) {
            next = plugged(next, caller, name);
        }
        return left(next, next.node(to), net);
    }

    /** Off a network. Whoever reached the internet by it alone keeps it, on an open one of its own. */
    private static Wiring left(Wiring all, Node node, Net net) throws Refusal {
        Wiring next = all.node(node.name(), one -> one.on(without(one.nets(), net.name())));
        Node its = next.node(node.name());
        if (Paths.outside(all, node) && !Paths.outside(next, its)) {
            String name = free(next, plain(node.called()) + "-net");
            next = plugged(made(next, name, false), node.name(), name);
        }
        return next;
    }

    // Doors

    /**
     * Who may come in by a port.
     *
     * @param outside the port of the server that leads there, for a container
     */
    public void open(String node, Door door, Who who, List<String> from, int outside) throws Refusal {
        Node its = now.node(node);
        if (its == null) {
            return;
        }
        Site site = now.site();
        Door next;
        if (its.container()) {
            if (its.mode().startsWith("container:")) {
                throw new Refusal(Why.BORROWED, node);
            }
            if (who == Who.SOME || who == Who.SHUT || who == Who.UNKNOWN) {
                throw new Refusal(Why.WALL, node);
            }
            int port = who == Who.NETS ? 0 : outside > 0 ? outside : door.published() ? door.outside() : port(now, door);
            if (port > 65535 || port < 0) {
                throw new Refusal(Why.PORT, String.valueOf(port));
            }
            if (port > 0 && port != door.outside() && held(now, port, door.protocol(), null)) {
                throw new Refusal(Why.PORT, String.valueOf(port));
            }
            next = door.outside(port).who(who, who == Who.AT ? from : List.of());
        } else {
            next = door(site, node, door, who, from);
        }
        take(now.node(node, one -> one.with(door, next)));
    }

    private static Door door(Site site, String node, Door door, Who who, List<String> from) throws Refusal {
        if (door.within()) {
            throw new Refusal(Why.WITHIN, node);
        }
        if (!site.steers()) {
            throw new Refusal(site.bare() ? Why.NO_WALL : Why.WALL, site.wall().title());
        }
        if (who != Who.WORLD && who != Who.SOME && who != Who.SHUT) {
            throw new Refusal(Why.WALL, node);
        }
        List<String> all = who == Who.SOME ? from.stream().map(String::strip).filter(one -> !one.isEmpty()).distinct().toList() : List.of();
        for (String one : all) {
            if (!Ranges.ok(one) && !one.matches("[0-9a-fA-F:]*:[0-9a-fA-F:.]*(/\\d{1,3})?") && !door.from().contains(one)) {
                throw new Refusal(Why.ADDRESS, one);
            }
        }
        Who really = who == Who.SOME && all.isEmpty() ? Who.SHUT : who;
        if (door.port() == site.ssh() && door.protocol().equals("tcp") && really != Who.WORLD && !lets(all, site.from())) {
            throw new Refusal(Why.SSH, String.valueOf(door.port()));
        }
        return door.who(really, all);
    }

    /** Whether one of these lets this address in. */
    static boolean lets(List<String> from, String address) {
        return !address.isEmpty() && from.stream().anyMatch(one -> one.equals(address) || Ranges.holds(one, address));
    }

    /** One more port of a container, which nothing said it had. */
    public Door add(String node, int port, String protocol) throws Refusal {
        Node its = now.node(node);
        if (its == null || !its.container() || port < 1 || port > 65535) {
            throw new Refusal(Why.PORT, String.valueOf(port));
        }
        Door door = its.door(port, protocol);
        if (door == null) {
            door = Door.inside(port, protocol);
            Door made = door;
            List<Door> all = new ArrayList<>(its.doors());
            all.add(made);
            take(now.node(node, one -> one.with(all)));
        }
        return door;
    }
}
