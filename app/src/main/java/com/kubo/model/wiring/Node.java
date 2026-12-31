package com.kubo.model.wiring;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Somebody on the networks of a server: a service of a stack, a container started by hand, a program of the server itself.
 *
 * @param name   what people call it, which no other one is called
 * @param kind   what it is
 * @param what   the program: postgres, nginx; what its picture is chosen by
 * @param stack  its stack, empty for one started by hand and for a program
 * @param called what the others call it by on a network: its service, or the name of its container
 * @param bodies its containers: several when its service is scaled, none for a program
 * @param mode   "host" when it has no network of its own, "none" when it was given none, "container:…" when it is on that of another
 * @param nets   the networks it is on, by their names
 * @param runs   whether it is running
 */
public record Node(String name, Kind kind, String what, String stack, String called, List<Body> bodies, String mode, List<String> nets,
                   List<Door> doors, boolean runs) {

    public enum Kind {
        CONTAINER,
        /** A program of the server, or a container that shares its network. */
        PROGRAM
    }

    /**
     * One container.
     *
     * @param pid  0 when it does not run
     * @param home the network it was made on, without which Docker starts it no more; empty when it needs none
     */
    public record Body(String id, String name, int pid, List<Seat> seats, String home) {
        public Body {
            seats = List.copyOf(seats);
        }

        public Seat on(String net) {
            return seats.stream().filter(one -> one.net().equals(net)).findFirst().orElse(null);
        }
    }

    /**
     * Its place on a network.
     *
     * @param address empty while it does not run
     * @param asked   whether this very address was asked for, rather than the next one that was free
     * @param aliases the names it answers to there, without those Docker gives by itself
     */
    public record Seat(String net, String address, String six, boolean asked, List<String> aliases) {
        public Seat {
            aliases = List.copyOf(aliases);
        }
    }

    public Node {
        Objects.requireNonNull(kind, "kind");
        bodies = List.copyOf(bodies);
        nets = List.copyOf(nets);
        doors = List.copyOf(doors);
    }

    public boolean container() {
        return kind == Kind.CONTAINER;
    }

    public boolean on(String net) {
        return nets.contains(net);
    }

    /** Whether it can be put on a network and taken off it: one that borrows the network of another cannot. */
    public boolean free() {
        return container() && !mode.startsWith("container:");
    }

    public Door door(int port, String protocol) {
        return doors.stream().filter(one -> one.port() == port && one.protocol().equals(protocol)).findFirst().orElse(null);
    }

    public Node on(List<String> all) {
        return new Node(name, kind, what, stack, called, bodies, mode, all, doors, runs);
    }

    public Node with(List<Door> all) {
        return new Node(name, kind, what, stack, called, bodies, mode, nets, all, runs);
    }

    public Node with(Door was, Door now) {
        List<Door> all = new ArrayList<>(doors);
        int at = all.indexOf(was);
        if (at < 0) {
            all.add(now);
        } else {
            all.set(at, now);
        }
        return with(all);
    }
}
