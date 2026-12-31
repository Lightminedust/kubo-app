package com.kubo.wiring;

import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import java.util.ArrayList;
import java.util.List;

/** One thing that is not the same in two drawings of the networks. */
public sealed interface Shift {

    /** @return the same change on another drawing, or null when what it is about is not there any more */
    Wiring on(Wiring all);

    record Made(Net net) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            if (all.net(net.name()) != null) {
                return null;
            }
            List<Net> nets = new ArrayList<>(all.nets());
            nets.add(net);
            return welcomed(all.nets(nets), net.name());
        }
    }

    record Dropped(Net net) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            return all.nets(all.nets().stream().filter(one -> !one.name().equals(net.name())).toList()).nodes(node -> node.with(node.doors()
                    .stream().map(door -> door.nets(door.nets().stream().filter(name -> !name.equals(net.name())).toList())).toList()));
        }
    }

    record Turned(Net net) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            return all.net(net.name()) == null ? null : all.net(net.name(), one -> one.closed(net.closed()));
        }
    }

    record Plugged(Node node, Net net) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            return all.node(node.name()) == null || all.net(net.name()) == null ? null : all.node(node.name(), one -> {
                List<String> nets = new ArrayList<>(one.nets());
                nets.remove(net.name());
                nets.add(net.name());
                return one.on(nets);
            });
        }
    }

    record Unplugged(Node node, Net net) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            return all.node(node.name()) == null ? null : all.node(node.name(), one -> one.on(one.nets().stream()
                    .filter(name -> !name.equals(net.name())).toList()));
        }
    }

    /** Who may come in by a port, or by which one. */
    record Opened(Node node, Door was, Door now) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            Node its = all.node(node.name());
            if (its == null) {
                return null;
            }
            for (Door door : its.doors()) {
                if (door.port() == was.port() && door.protocol().equals(was.protocol()) && door.outside() == was.outside()) {
                    return all.node(node.name(), one -> one.with(door, now.nets(door.nets())));
                }
            }
            return was.published() ? null : all.node(node.name(), one -> one.with(was, now));
        }
    }

    /** A port of a program of the server, opened to a network or closed to it. */
    record Let(Node node, Door door, String net, boolean in) implements Shift {
        @Override
        public Wiring on(Wiring all) {
            Node its = all.node(node.name());
            Door now = its == null ? null : its.door(door.port(), door.protocol());
            if (now == null) {
                return null;
            }
            List<String> nets = new ArrayList<>(now.nets());
            nets.remove(net);
            if (in) {
                nets.add(net);
            }
            return all.node(node.name(), one -> one.with(now, now.nets(nets)));
        }
    }

    /** Those on a new network come at once to what answers on the whole server, where the firewall lets all of Docker in. */
    static Wiring welcomed(Wiring all, String net) {
        return !all.site().welcomes() ? all : all.nodes(node -> node.container() ? node : node.with(node.doors().stream()
                .map(door -> !wide(door) || door.nets().contains(net) ? door : door.nets(java.util.stream.Stream.concat(door.nets().stream(),
                        java.util.stream.Stream.of(net)).toList())).toList()));
    }

    /** Whether it answers on every address of the server: the firewall alone keeps somebody from it. */
    private static boolean wide(Door door) {
        return !door.within() && (door.who() == Door.Who.WORLD || door.who() == Door.Who.SOME || door.who() == Door.Who.SHUT);
    }

    /** The networks that would come to a door if nobody said anything of them: those that did, and are still there. */
    private static List<String> usual(Wiring was, Wiring now, Door door) {
        if (!was.site().welcomes() || !wide(door)) {
            return door.nets();
        }
        return java.util.stream.Stream.concat(door.nets().stream().filter(net -> now.net(net) != null),
                now.nets().stream().map(Net::name).filter(net -> was.net(net) == null)).toList();
    }

    /** In the order they are done: what is made first, what goes last. */
    static List<Shift> between(Wiring was, Wiring now) {
        List<Shift> all = new ArrayList<>();
        now.nets().stream().filter(net -> was.net(net.name()) == null).forEach(net -> all.add(new Made(net)));
        for (Net net : now.nets()) {
            Net old = was.net(net.name());
            if (old != null && old.closed() != net.closed()) {
                all.add(new Turned(net));
            }
        }
        List<Shift> plugs = new ArrayList<>();
        List<Shift> doors = new ArrayList<>();
        List<Shift> lets = new ArrayList<>();
        List<Shift> unplugs = new ArrayList<>();
        for (Node node : now.nodes()) {
            Node old = was.node(node.name());
            if (old == null) {
                continue;
            }
            node.nets().stream().filter(net -> !old.nets().contains(net) && now.net(net) != null)
                    .forEach(net -> plugs.add(new Plugged(node, now.net(net))));
            old.nets().stream().filter(net -> !node.nets().contains(net) && was.net(net) != null)
                    .forEach(net -> unplugs.add(new Unplugged(node, was.net(net))));
            for (int i = 0; i < node.doors().size(); i++) {
                Door door = node.doors().get(i);
                Door its = i < old.doors().size() ? old.doors().get(i) : Door.inside(door.port(), door.protocol());
                if (door.who() != its.who() || door.outside() != its.outside() || !door.from().equals(its.from())) {
                    doors.add(new Opened(node, its, door));
                }
                List<String> usual = node.container() ? its.nets() : usual(was, now, its);
                door.nets().stream().filter(net -> !usual.contains(net)).forEach(net -> lets.add(new Let(node, door, net, true)));
                usual.stream().filter(net -> !door.nets().contains(net)).forEach(net -> lets.add(new Let(node, door, net, false)));
            }
        }
        all.addAll(doors);
        all.addAll(plugs);
        all.addAll(lets);
        all.addAll(unplugs);
        was.nets().stream().filter(net -> now.net(net.name()) == null).forEach(net -> all.add(new Dropped(net)));
        return all;
    }

    /**
     * Those Docker would start no more once this is done, and says nothing of it before: the network they were made on is gone. When it
     * was gone already, it puts them on no other one either. They have to be made again. One that is on no network at all needs none.
     */
    static List<Node> orphans(Wiring was, Wiring now) {
        return now.nodes().stream().filter(node -> {
            Node old = was.node(node.name());
            return old != null && !node.nets().isEmpty() && node.bodies().stream().map(Node.Body::home).anyMatch(home -> !home.isEmpty()
                    && now.net(home) == null && (was.net(home) != null || moves(was, now, old, node)));
        }).toList();
    }

    /** Whether it has to be put on a network: another one, or one of its own that is made again. */
    private static boolean moves(Wiring was, Wiring now, Node old, Node node) {
        return node.nets().stream().anyMatch(net -> !old.nets().contains(net) || was.net(net) != null && now.net(net) != null
                && was.net(net).closed() != now.net(net).closed());
    }

    /** The same changes on what the server is now, null when one of them is about something that went. */
    static Wiring again(Wiring fresh, List<Shift> shifts) {
        Wiring now = fresh;
        for (Shift shift : shifts) {
            now = shift.on(now);
            if (now == null) {
                return null;
            }
        }
        return now;
    }
}
