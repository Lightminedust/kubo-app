package com.kubo.wiring;

import com.kubo.model.network.FirewallRule;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.ZoneOrders;
import com.kubo.network.ZoneOrders.Order;
import java.util.List;

/** What firewalld is told so that its zones say what was drawn: the one everybody comes by, and the one Docker puts its networks in. */
final class ZoneWork {

    private final Wiring was;
    private final Wiring now;
    private final ZoneOrders orders;

    private ZoneWork(Wiring was, Wiring now) {
        this.was = was;
        this.now = now;
        this.orders = new ZoneOrders(was.site().wall());
    }

    static List<Order> orders(Wiring was, Wiring now, List<Shift> shifts) {
        if (!was.site().steers()) {
            return List.of();
        }
        ZoneWork work = new ZoneWork(was, now);
        for (Shift shift : shifts) {
            switch (shift) {
                case Shift.Opened its when !its.node().container() -> work.door(its.was(), its.now());
                case Shift.Let its -> work.let(its);
                case Shift.Dropped its -> work.gone(its.net());
                default -> { }
            }
        }
        return work.orders.orders();
    }

    private void door(Door old, Door door) {
        boolean world = door.who() == Who.WORLD;
        orders.let(orders.outside(), "", door.port(), door.protocol(), world, 0);
        for (String from : old.from()) {
            if (door.from().contains(from)) {
                continue;
            }
            if (!Ranges.ok(from) && !from.contains(":")) {
                // A way in, by its interface or by its zone.
                orders.let(way(from), "", door.port(), door.protocol(), world, 0);
            } else if (world || door.from().stream().anyMatch(one -> Ranges.holds(one, from))) {
                orders.forget(orders.of(from), from, door.port(), door.protocol());
            } else {
                orders.let(orders.of(from), from, door.port(), door.protocol(), false, 0);
            }
        }
        if (world) {
            return;
        }
        door.from().stream().filter(from -> Ranges.ok(from) || from.contains(":"))
                .forEach(from -> orders.let(orders.of(from), from, door.port(), door.protocol(), true, 0));
        door.nets().stream().filter(old.nets()::contains).map(this::net).filter(net -> net != null && !net.range().isEmpty())
                .forEach(net -> orders.let(zone(net), net.range(), door.port(), door.protocol(), true, 0));
    }

    private void let(Shift.Let its) {
        Net net = net(its.net());
        if (net == null || net.range().isEmpty()) {
            return;
        }
        Door door = its.door();
        if (its.in()) {
            orders.let(zone(net), net.range(), door.port(), door.protocol(), true, 0);
        } else if (door.within() || now.net(its.net()) == null) {
            orders.forget(zone(net), net.range(), door.port(), door.protocol());
        } else {
            orders.let(zone(net), net.range(), door.port(), door.protocol(), false, 0);
        }
    }

    /** What was said of the addresses of a network goes with it: another one may be given them. */
    private void gone(Net net) {
        String zone = zone(net);
        for (FirewallRule rule : orders.rules()) {
            if (rule.place().zone().equals(zone) && !net.range().isEmpty() && rule.source().equals(net.range())
                    && !rule.place().element().isEmpty()) {
                orders.out(rule);
            }
        }
    }

    private Net net(String name) {
        return now.net(name) == null ? was.net(name) : now.net(name);
    }

    private String zone(Net net) {
        return orders.by(WiringBook.bridge(net));
    }

    private String way(String name) {
        return was.site().wall().zones().stream().anyMatch(zone -> zone.name().equals(name)) ? name : orders.by(name);
    }
}
