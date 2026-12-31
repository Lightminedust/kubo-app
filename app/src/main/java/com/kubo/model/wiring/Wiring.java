package com.kubo.model.wiring;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** The networks of a server at one moment, or as somebody draws them: who is on each, which doors they have, who calls whom. */
public record Wiring(List<Net> nets, List<Node> nodes, List<Call> calls, Site site) {

    public Wiring {
        nets = List.copyOf(nets);
        nodes = List.copyOf(nodes);
        calls = List.copyOf(calls);
    }

    public Net net(String name) {
        return nets.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    public Node node(String name) {
        return nodes.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    public List<Node> on(String net) {
        return nodes.stream().filter(one -> one.on(net)).toList();
    }

    /** The programs of the server itself. */
    public List<Node> programs() {
        return nodes.stream().filter(one -> !one.container()).toList();
    }

    /** The containers that are on no network at all. */
    public List<Node> alone() {
        return nodes.stream().filter(one -> one.container() && one.nets().isEmpty()).toList();
    }

    /** The networks both are on, the closed ones first, the usual one of Docker last: names do not work there. */
    public List<Net> shared(Node one, Node two) {
        return nets.stream().filter(net -> one.on(net.name()) && two.on(net.name()))
                .sorted((a, b) -> Integer.compare(rank(a), rank(b))).toList();
    }

    private static int rank(Net net) {
        return net.usual() ? 2 : net.closed() ? 0 : 1;
    }

    public Wiring nets(List<Net> now) {
        return new Wiring(now, nodes, calls, site);
    }

    public Wiring calls(List<Call> now) {
        return new Wiring(nets, nodes, now, site);
    }

    public Wiring node(String name, UnaryOperator<Node> change) {
        List<Node> all = new ArrayList<>(nodes);
        all.replaceAll(one -> one.name().equals(name) ? change.apply(one) : one);
        return new Wiring(nets, all, calls, site);
    }

    public Wiring nodes(UnaryOperator<Node> change) {
        List<Node> all = new ArrayList<>(nodes);
        all.replaceAll(change);
        return new Wiring(nets, all, calls, site);
    }

    public Wiring net(String name, UnaryOperator<Net> change) {
        List<Net> all = new ArrayList<>(nets);
        all.replaceAll(one -> one.name().equals(name) ? change.apply(one) : one);
        return nets(all);
    }
}
