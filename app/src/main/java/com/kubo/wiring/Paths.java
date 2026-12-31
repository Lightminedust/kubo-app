package com.kubo.wiring;

import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import java.util.List;

/** Who reaches whom on the networks of a server, worked out from what Docker and the firewall do: nothing is asked of the server. */
public final class Paths {

    /** How somebody comes to a door. */
    public enum Way {
        /** On a network both are on. */
        NET,
        /** By the address the server has on a network of the one that calls. */
        GATE,
        /** By a port of the server that leads to it. */
        PORT,
        /** By the address a container has now: the server goes there by itself, and it may be another one tomorrow. */
        BARE,
        /** Both are on the server. */
        SELF,
        NONE
    }

    /**
     * @param net     the network it goes by, empty when it goes by none
     * @param address what the one that calls has to call, a name or an address; empty when it cannot
     * @param sure    false when a firewall Kubo cannot read may be in the way
     */
    public record Path(Way way, String net, String address, int port, boolean sure) {
        public static final Path NONE = new Path(Way.NONE, "", "", 0, true);

        public boolean there() {
            return way != Way.NONE;
        }

        /** What is written in the settings of the one that calls. */
        public String where() {
            return address.isEmpty() ? "" : port == 0 ? address : (address.contains(":") ? "[" + address + "]" : address) + ":" + port;
        }
    }

    private static final String HERE = "127.0.0.1";

    private Paths() {
    }

    /** Whether it reaches the internet, and the ports of the server reach it. */
    public static boolean outside(Wiring all, Node node) {
        return !node.container() || node.nets().stream().map(all::net).anyMatch(net -> net != null && !net.closed());
    }

    /** Whether a port of the server really leads to it: it does not when all its networks are closed. */
    public static boolean leads(Wiring all, Node node, Door door) {
        return !node.container() || door.published() && outside(all, node);
    }

    /** Who may come from outside, once it is known whether the port leads anywhere. */
    public static Who who(Wiring all, Node node, Door door) {
        return node.container() && door.published() && !outside(all, node) ? Who.NETS : door.who();
    }

    /** @param door null for any: only the file of the stack says they need one another */
    public static Path between(Wiring all, Node from, Node to, Door door) {
        if (from == null || to == null) {
            return Path.NONE;
        }
        int port = door == null ? 0 : door.port();
        if (!to.container()) {
            return from.container() ? gate(all, from, door, port) : new Path(Way.SELF, "", HERE, port, true);
        }
        if (door != null && door.within()) {
            return Path.NONE;
        }
        if (from.container()) {
            List<Net> shared = all.shared(from, to);
            if (!shared.isEmpty()) {
                Net net = shared.get(0);
                return new Path(Way.NET, net.name(), net.names() ? to.called() : address(to, net.name()), port, true);
            }
            if (door == null) {
                return Path.NONE;
            }
            // By the server and back in: a closed network does not go as far as a port of the server that leads elsewhere.
            Net out = open(all, from);
            if (out != null && leads(all, to, door) && (door.who() == Who.WORLD || door.who() == Who.AT)) {
                return new Path(Way.PORT, out.name(), door.who() == Who.AT ? first(door.from()) : out.gate(), door.outside(), !all.site().guarded());
            }
            return Path.NONE;
        }
        if (door != null && leads(all, to, door)) {
            return new Path(Way.PORT, "", door.who() == Who.AT ? first(door.from()) : HERE, door.outside(), true);
        }
        for (String name : to.nets()) {
            Net net = all.net(name);
            if (net != null && net.ours()) {
                return new Path(Way.BARE, name, address(to, name), port, true);
            }
        }
        return Path.NONE;
    }

    private static Path gate(Wiring all, Node from, Door door, int port) {
        Net by = null;
        boolean sure = true;
        for (String name : from.nets()) {
            Net net = all.net(name);
            if (net == null || !net.ours()) {
                continue;
            }
            boolean let = door != null && door.nets().contains(name);
            boolean open = door == null || !door.within() && (door.who() == Who.WORLD && !all.site().apart() || all.site().bare());
            if (let || open) {
                return new Path(Way.GATE, name, net.gate(), port, true);
            }
            if (!door.within() && !all.site().steers()) {
                by = net;
                sure = false;
            }
        }
        return by == null ? Path.NONE : new Path(Way.GATE, by.name(), by.gate(), port, sure);
    }

    private static Net open(Wiring all, Node node) {
        return node.nets().stream().map(all::net).filter(net -> net != null && !net.closed() && net.ours()).findFirst().orElse(null);
    }

    static String address(Node node, String net) {
        return node.bodies().stream().map(body -> body.on(net)).filter(seat -> seat != null && !seat.address().isEmpty())
                .map(Node.Seat::address).findFirst().orElse("");
    }

    private static String first(List<String> all) {
        return all.isEmpty() ? "" : all.get(0);
    }
}
