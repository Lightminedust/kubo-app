package com.kubo.wiring;

import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import java.util.List;
import java.util.Map;

/**
 * What only the network editor asks of a server: how each network of Docker was made, the place each container has on them, which ports
 * are really answered inside.
 *
 * @param seats  the places of each container, by its id
 * @param homes  the network each container was made on, by its id: without it, Docker starts it no more
 * @param ears   the ports each container answers on, by its process; those that were not read are not there
 * @param routes the networks the server already knows a way to
 * @param relay  the program that hands a connection over, empty when there is none
 * @param links  the relays Kubo made
 * @param root   whether it was read as root
 */
public record Cabling(List<Net> nets, Map<String, List<Node.Seat>> seats, Map<String, String> homes, Map<Integer, List<Ear>> ears,
                      List<String> routes, String relay, List<Link> links, boolean guarded, boolean root) {

    /** @param within only from inside the container */
    public record Ear(int port, boolean within) {
    }

    /** A port of the server that answers to itself alone, handed over to a network. */
    public record Link(String net, int port) {
    }

    public static final Cabling NONE = new Cabling(List.of(), Map.of(), Map.of(), Map.of(), List.of(), "", List.of(), false, false);

    public Cabling {
        nets = List.copyOf(nets);
        seats = Map.copyOf(seats);
        homes = Map.copyOf(homes);
        ears = Map.copyOf(ears);
        routes = List.copyOf(routes);
        links = List.copyOf(links);
    }
}
