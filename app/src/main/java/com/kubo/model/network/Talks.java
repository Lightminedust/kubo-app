package com.kubo.model.network;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who talks to whom: who comes to the server, which of its programs call one another, and what they call outside.
 *
 * <p>A connection between two programs of a server is in its socket list twice, three times more when Docker's own
 * proxy stands between them, and once again inside the container. Here it is one call, from the program that makes it
 * to the port of the one that answers.
 *
 * @param visits who comes from outside, on which port of which program
 * @param calls  the programs of the server that call another of it
 * @param away   what they call outside of the server
 * @param units  the programs seen at work in each service of systemd: most have one, and several services can have the
 *               same one
 */
public record Talks(List<Visit> visits, List<Call> calls, List<Away> away, Map<String, Set<Program>> units) {

    /**
     * @param place where the address is in words, empty when only the address is known
     * @param port  the port of the server it came by
     * @param count how many connections it has open
     */
    public record Visit(String address, String place, Naming.Place where, Program to, int port, int count) {

        /** Off the internet: from an address of it, or from one nobody can place. */
        public boolean far() {
            return where == Naming.Place.INTERNET;
        }
    }

    /**
     * @param port   the port of the server that answers, or the container's own when the server does not publish it
     * @param within true when only containers reach that port
     * @param count  how many connections are open now; 0 for a call known without one: written in the settings of a
     *               proxy, or seen earlier
     */
    public record Call(Program from, Program to, int port, boolean within, int count) {
    }

    /**
     * What a program calls outside: one port, at one kind of place.
     *
     * @param spots the addresses that answer, the busiest first
     */
    public record Away(Program from, int port, Naming.Place where, List<Spot> spots) {

        public Away {
            spots = List.copyOf(spots);
        }

        public int count() {
            return spots.stream().mapToInt(Spot::count).sum();
        }
    }

    /** One address outside; no connection when it was seen earlier. */
    public record Spot(String address, String place, int count) {
    }

    public static final Talks NONE = new Talks(List.of(), List.of(), List.of());

    public Talks {
        visits = List.copyOf(visits);
        calls = List.copyOf(calls);
        away = List.copyOf(away);
        units = Map.copyOf(units);
    }

    public Talks(List<Visit> visits, List<Call> calls, List<Away> away) {
        this(visits, calls, away, Map.of());
    }

    /** Only what is connected right now, without what is known from before or from the settings of a proxy. */
    public Talks now() {
        return new Talks(visits, calls.stream().filter(call -> call.count() > 0).toList(), away.stream()
                .map(one -> new Away(one.from(), one.port(), one.where(), one.spots().stream()
                        .filter(spot -> spot.count() > 0).toList())).filter(one -> !one.spots().isEmpty()).toList(),
                units);
    }
}
