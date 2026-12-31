package com.kubo.wiring;

import com.kubo.files.ShellQuote;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * What UFW is told so that its rules say what was drawn. The rules that go are taken out by their number, the last first, since each one
 * that goes gives its number to the next; those that come are put before the others, the ones that let in before the ones that do not.
 */
final class WallWork {

    private final Wiring was;
    private final Wiring now;
    private final Firewall wall;
    private final TreeSet<Integer> gone = new TreeSet<>(Collections.reverseOrder());
    private final Set<String> bars = new LinkedHashSet<>();
    private final Set<String> lets = new LinkedHashSet<>();

    private WallWork(Wiring was, Wiring now) {
        this.was = was;
        this.now = now;
        this.wall = was.site().wall();
    }

    /** The orders, as somebody would type them; none when no rule changes. */
    static List<String> orders(Wiring was, Wiring now, List<Shift> shifts) {
        if (!was.site().steers()) {
            return List.of();
        }
        WallWork work = new WallWork(was, now);
        for (Shift shift : shifts) {
            if (shift instanceof Shift.Opened its && !its.node().container()) {
                work.door(its.node(), its.was(), its.now());
            } else if (shift instanceof Shift.Let its) {
                work.let(its);
            }
        }
        return work.told();
    }

    private List<String> told() {
        List<String> all = new ArrayList<>();
        gone.forEach(number -> all.add("ufw --force delete " + number));
        bars.forEach(rule -> all.add("ufw prepend " + rule));
        lets.forEach(rule -> all.add("ufw prepend " + rule));
        return all;
    }

    private void door(Node node, Door old, Door door) {
        int port = door.port();
        String protocol = door.protocol();
        boolean shared = false;
        for (FirewallRule rule : wall.rules()) {
            if (!rule.covers(port) || !rule.speaks(protocol) || !rule.place().links().isEmpty() && door.who() != Who.SHUT) {
                continue;
            }
            boolean anywhere = rule.anySource();
            String source = rule.source();
            boolean own = own(rule, port, protocol);
            if (door.who() == Who.WORLD) {
                if (own && (!rule.action().letsThrough() && anywhere || old.from().contains(source))) {
                    gone.add(rule.index());
                }
                shared |= !own && !rule.action().letsThrough() && anywhere;
            } else if (rule.action().letsThrough()) {
                boolean stays = !anywhere && (door.from().contains(source) || ofNets(door, source));
                if (own && !stays) {
                    gone.add(rule.index());
                } else if (!own && !stays) {
                    shared = true;
                }
            }
        }
        if (door.who() == Who.WORLD) {
            lets.add("allow " + port + "/" + protocol);
            return;
        }
        if (shared || wall.defaults().letsEverythingIn()) {
            // Other ports are let in by the same rule, or everything is: this one is refused before.
            bars.add("deny " + port + "/" + protocol);
            door.from().stream().filter(old.from()::contains).forEach(from -> lets.add(from(from, door, "")));
            door.nets().stream().filter(old.nets()::contains).forEach(net -> lets.add(from(range(net), door, net)));
        }
        door.from().stream().filter(from -> !old.from().contains(from) && !from.matches("[a-z][a-z0-9.-]*\\d*"))
                .forEach(from -> lets.add(from(from, door, "")));
    }

    private void let(Shift.Let its) {
        Door door = its.door();
        String range = range(its.net());
        if (range.isEmpty() || its.in() && door.who() == Who.WORLD) {
            return;
        }
        if (its.in()) {
            lets.add(from(range, door, its.net()));
            return;
        }
        boolean wider = false;
        for (FirewallRule rule : wall.rules()) {
            if (rule.covers(door.port()) && rule.speaks(door.protocol()) && rule.action().letsThrough() && !rule.anySource()) {
                if (rule.source().equals(range) && own(rule, door.port(), door.protocol())) {
                    gone.add(rule.index());
                } else if (Ranges.holds(rule.source(), range)) {
                    wider = true;
                }
            }
        }
        if (wider && now.net(its.net()) != null) {
            bars.add("deny proto " + door.protocol() + " from " + range + " to any port " + door.port());
        }
    }

    private boolean ofNets(Door door, String source) {
        return door.nets().stream().map(this::range).anyMatch(range -> !range.isEmpty() && Ranges.holds(source, range));
    }

    private String range(String name) {
        Net net = now.net(name) == null ? was.net(name) : now.net(name);
        return net == null ? "" : net.range();
    }

    private static String from(String source, Door door, String net) {
        return "allow proto " + door.protocol() + " from " + source + " to any port " + door.port()
                + (net.isEmpty() ? "" : " comment " + ShellQuote.quote("kubo " + net));
    }

    /** Whether a rule is about this port alone, so that it can go without closing anything else. */
    private boolean own(FirewallRule rule, int port, String protocol) {
        if (rule.ports().size() != 1 || rule.ports().get(0) != port) {
            return false;
        }
        String to = rule.to().toLowerCase(Locale.ROOT);
        String other = protocol.equals("tcp") ? "udp" : "tcp";
        return to.contains("/" + protocol) || was.nodes().stream().noneMatch(node -> !node.container() && node.door(port, other) != null);
    }
}
