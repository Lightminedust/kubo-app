package com.kubo.wiring;

import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.wiring.Paths.Path;
import com.kubo.wiring.Paths.Way;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a drawing would do to those that are at work, before anything is done. */
public sealed interface Fallout {

    /** How much it weighs: something stops working, somebody has to look at it, it is good to know. */
    enum Weight { BAD, WARN, GOOD }

    Weight weight();

    /** Whether something that works stops working. */
    default boolean cuts() {
        return false;
    }

    /** One that called another, or needs it, no longer reaches it. */
    record Cut(Call call) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.BAD;
        }

        @Override
        public boolean cuts() {
            return true;
        }
    }

    /** It still reaches it, by another address: its settings have to say that one. */
    record Moved(Call call, Path was, Path now) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** They still reach it, by another network: the lines they have open there are closed, and they call again. */
    record Anew(Node to, List<String> from) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** A tie that was drawn, and what the one that calls has to be told. */
    record Tied(Call call, Path path) implements Fallout {
        @Override
        public Weight weight() {
            return path.there() ? Weight.GOOD : Weight.BAD;
        }
    }

    /** A network is made again: whoever is on it loses its connections for a moment. */
    record Blink(Net net, List<Node> on) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** Docker gives another port only to a container that is made again. */
    record Again(Node node) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** A network goes, and Docker starts nobody that was made on it any more: they are made again on another. */
    record Reborn(Net net, List<Node> nodes) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** It no longer reaches the internet. */
    record Offline(Node node) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** A port of the server leads nowhere, everything its container is on being closed. @param led whether it led to it before */
    record Dead(Node node, Door door, boolean led) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.BAD;
        }

        @Override
        public boolean cuts() {
            return led;
        }
    }

    /** Whoever comes as far as the server can come in there. */
    record Bared(Node node, Door door) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    /** Nobody but those on its networks comes in there any more. */
    record Hidden(Node node, Door door) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.GOOD;
        }
    }

    /** The way Kubo comes in is kept for this address alone, which may be another one tomorrow. */
    record Narrow(Door door, List<String> from) implements Fallout {
        @Override
        public Weight weight() {
            return Weight.WARN;
        }
    }

    static List<Fallout> of(Wiring was, Wiring now) {
        List<Fallout> all = new ArrayList<>();
        List<Shift> shifts = Shift.between(was, now);
        Set<Call> calls = new LinkedHashSet<>(now.calls());
        was.calls().stream().filter(call -> calls.stream().noneMatch(call::same)).forEach(calls::add);
        Map<String, List<String>> anew = new LinkedHashMap<>();
        for (Call call : calls) {
            Path before = path(was, call);
            Path after = path(now, call);
            boolean drawn = call.drawn() && now.calls().contains(call);
            if (drawn) {
                all.add(new Tied(call, after));
            } else if (before.there() && !after.there()) {
                all.add(new Cut(call));
            } else if (before.there() && call.port() > 0 && !before.where().equals(after.where()) && before.way() != Way.BARE) {
                all.add(new Moved(call, before, after));
            } else if (before.way() == Way.NET && after.way() == Way.NET && parted(was, now, call)) {
                anew.computeIfAbsent(call.to(), any -> new ArrayList<>()).add(call.from());
            }
        }
        anew.forEach((to, from) -> all.add(new Anew(now.node(to), from.stream().distinct().toList())));
        for (Shift shift : shifts) {
            if (shift instanceof Shift.Turned its) {
                List<Node> on = now.on(its.net().name()).stream().filter(node -> node.runs() && was.node(node.name()) != null
                        && was.node(node.name()).on(its.net().name())).toList();
                if (!on.isEmpty()) {
                    all.add(new Blink(its.net(), on));
                }
            }
        }
        Set<String> made = new LinkedHashSet<>();
        Map<String, List<Node>> reborn = new LinkedHashMap<>();
        for (Node node : Shift.orphans(was, now)) {
            made.add(node.name());
            String home = node.bodies().stream().map(Node.Body::home).filter(one -> now.net(one) == null && was.net(one) != null).findFirst()
                    .orElse("");
            if (home.isEmpty()) {
                all.add(new Again(node));
            } else {
                reborn.computeIfAbsent(home, any -> new ArrayList<>()).add(node);
            }
        }
        reborn.forEach((home, nodes) -> all.add(new Reborn(was.net(home), nodes)));
        for (Node node : now.nodes()) {
            Node old = was.node(node.name());
            if (old == null) {
                continue;
            }
            for (int i = 0; i < node.doors().size(); i++) {
                Door door = node.doors().get(i);
                Door its = i < old.doors().size() ? old.doors().get(i) : Door.inside(door.port(), door.protocol());
                Who before = Paths.who(was, old, its);
                Who after = Paths.who(now, node, door);
                if (node.container() && !(door.who() == its.who() && door.outside() == its.outside() && door.from().equals(its.from()))
                        && made.add(node.name())) {
                    all.add(new Again(node));
                }
                boolean led = its.published() && before != Who.NETS;
                if (door.published() && door.who() != Who.NETS && after == Who.NETS && (led || !its.published() || its.who() == Who.NETS)) {
                    all.add(new Dead(node, door, led));
                } else if (after == Who.WORLD && before != Who.WORLD) {
                    all.add(new Bared(node, door));
                } else if (before == Who.WORLD && after != Who.WORLD) {
                    all.add(new Hidden(node, door));
                }
                if (!node.container() && door.port() == now.site().ssh() && after == Who.SOME && before != Who.SOME) {
                    all.add(new Narrow(door, door.from()));
                }
            }
            if (node.container() && Paths.outside(was, old) && !Paths.outside(now, node)) {
                all.add(new Offline(node));
            }
        }
        all.sort(java.util.Comparator.comparing(Fallout::weight));
        return all;
    }

    /** Whether they share no network any more of those they had. */
    private static boolean parted(Wiring was, Wiring now, Call call) {
        List<Net> after = now.shared(now.node(call.from()), now.node(call.to()));
        return was.shared(was.node(call.from()), was.node(call.to())).stream().noneMatch(net -> after.stream().anyMatch(one ->
                one.name().equals(net.name())));
    }

    /** By which way a call goes in a drawing. */
    static Path path(Wiring all, Call call) {
        Node from = all.node(call.from());
        Node to = all.node(call.to());
        if (from == null || to == null) {
            return Path.NONE;
        }
        Door door = null;
        if (call.port() > 0) {
            door = to.door(call.port(), "tcp");
            if (door == null) {
                door = to.door(call.port(), "udp");
            }
            if (door == null) {
                door = Door.inside(call.port(), "tcp");
            }
        }
        Path best = Paths.between(all, from, to, door);
        if (door != null && !best.there()) {
            // The same port may be led to by several of the server.
            for (Door other : to.doors()) {
                if (other.port() == call.port() && !best.there()) {
                    best = Paths.between(all, from, to, other);
                }
            }
        }
        return best;
    }
}
