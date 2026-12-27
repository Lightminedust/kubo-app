package com.kubo.model.network;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One port that answers, with everybody who is on it right now. The question is almost never what one address does,
 * but who is on 443.
 *
 * @param answers the program of the server that answers there, null when it is outside
 * @param where   this server, or what kind of place it is at outside
 * @param within  true when only containers reach that port
 * @param parties who is on it, the busiest first
 */
public record Traffic(int port, Program answers, Naming.Place where, boolean within, List<Conversation> parties) {

    private record Key(int port, Program answers, Naming.Place where, boolean within) {
    }

    public Traffic {
        parties = List.copyOf(parties);
    }

    /**
     * Gathers them by who answers. Who came off the internet is first: on an incident the question is who got in, and
     * it should not be under a program that happens to hold more connections. What is called outside is last.
     */
    public static List<Traffic> group(List<Conversation> conversations) {
        Map<Key, List<Conversation>> by = new LinkedHashMap<>();
        for (Conversation one : conversations) {
            by.computeIfAbsent(new Key(one.port(), one.answers(), one.leaves() ? one.where()
                    : Naming.Place.THIS_SERVER, one.within()), any -> new ArrayList<>()).add(one);
        }
        List<Traffic> all = new ArrayList<>();
        by.forEach((key, parties) -> all.add(new Traffic(key.port(), key.answers(), key.where(), key.within(),
                parties.stream().sorted(Comparator.comparing(Conversation::comes).reversed()
                        .thenComparing(Comparator.comparingInt(Conversation::count).reversed())
                        .thenComparing(Conversation::address)).toList())));
        all.sort(Comparator.comparingInt(Traffic::rank)
                .thenComparing(Comparator.comparingInt(Traffic::connections).reversed())
                .thenComparingInt(Traffic::port));
        return List.copyOf(all);
    }

    private int rank() {
        return fromTheInternet() ? 0 : visited() ? 1 : leaves() ? 3 : 2;
    }

    public int connections() {
        return parties.stream().mapToInt(Conversation::count).sum();
    }

    /** Whether it answers outside of the server. */
    public boolean leaves() {
        return answers == null;
    }

    /** Whether somebody outside is on it. */
    public boolean visited() {
        return parties.stream().anyMatch(Conversation::comes);
    }

    public boolean fromTheInternet() {
        return parties.stream().anyMatch(one -> one.comes() && one.far());
    }

    /** The programs of the server that are on it, the busiest first. */
    public List<Program> callers() {
        return parties.stream().map(Conversation::caller).filter(Objects::nonNull).distinct().toList();
    }

    /** How many addresses outside are on it, or answer there. */
    public int addresses() {
        return (int) parties.stream().map(Conversation::address).filter(one -> !one.isEmpty()).distinct().count();
    }
}
