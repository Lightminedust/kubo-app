package com.kubo.model.network;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The connections as the card draws them: who calls this server, the programs inside it that answer or call, and
 * who they call.
 *
 * <p>A connection between two programs of the same server is in the socket list twice: once as node calling
 * 127.0.0.1:6379, once as docker-proxy called on 6379 from 127.0.0.1. Read as two lines it says "redis calls out to
 * this server" and "redis is called in from this server", which is the same thing said twice and neither time
 * plainly. Matched on the port, it is one link inside the server: node to docker-proxy, on 6379.
 *
 * @param programs the programs holding a connection, the ones the internet calls first; empty for one the server
 *                 would not name
 * @param callers  the other ends that called in, under the program they called
 * @param called   the other ends the programs called out to
 * @param locals   one program calling another on this server
 */
public record ConnectionSketch(List<String> programs, List<Party> callers, List<Party> called,
                               List<Local> locals) {

    /**
     * One other end, on one port of one program.
     *
     * @param place where the address is in words, such as "Docker redis_default", empty when only the address is
     *              known
     */
    public record Party(String address, String place, Naming.Place where, boolean fromTheInternet, String program,
                        int port, String service, int count) {
    }

    /** One program of this server calling another of it. */
    public record Local(String from, String to, int port, String service, int count) {
    }

    public ConnectionSketch {
        programs = List.copyOf(programs);
        callers = List.copyOf(callers);
        called = List.copyOf(called);
        locals = List.copyOf(locals);
    }

    public static ConnectionSketch of(List<Conversation> conversations) {
        List<Conversation> all = new ArrayList<>(conversations == null ? List.of() : conversations);
        // Off the internet first, then the busiest: the programs are listed in the order they are met.
        all.sort(Comparator.comparing(Conversation::fromTheInternet).reversed()
                .thenComparing(Comparator.comparing(Conversation::inbound).reversed())
                .thenComparing(Comparator.comparingInt(Conversation::count).reversed()));

        // The two halves of a call between two programs of this server, matched on the port.
        Map<String, Local> locals = new LinkedHashMap<>();
        Set<Conversation> matched = new HashSet<>();
        for (Conversation answer : all) {
            if (!answer.inbound() || !local(answer)) {
                continue;
            }
            for (Conversation call : all) {
                if (call.inbound() || !local(call) || call.servicePort() != answer.servicePort()
                        || matched.contains(call)) {
                    continue;
                }
                String key = call.process() + "|" + answer.process() + "|" + answer.servicePort();
                Local before = locals.get(key);
                int count = Math.max(answer.count(), call.count()) + (before == null ? 0 : before.count());
                locals.put(key, new Local(call.process(), answer.process(), answer.servicePort(),
                        answer.serviceName(), count));
                matched.add(call);
                matched.add(answer);
                break;
            }
        }

        List<String> programs = new ArrayList<>();
        List<Party> callers = new ArrayList<>();
        List<Party> called = new ArrayList<>();
        for (Conversation conversation : all) {
            if (!programs.contains(conversation.process())) {
                programs.add(conversation.process());
            }
            if (matched.contains(conversation)) {
                continue;
            }
            Party party = new Party(conversation.remoteAddress(), conversation.remotePlace(), conversation.where(),
                    conversation.fromTheInternet(), conversation.process(), conversation.servicePort(),
                    conversation.serviceName(), conversation.count());
            (conversation.inbound() ? callers : called).add(party);
        }
        // A program called by another is drawn right under it, so the call between them is short.
        for (Local local : locals.values()) {
            int from = programs.indexOf(local.from());
            int to = programs.indexOf(local.to());
            if (from >= 0 && to >= 0 && to != from + 1 && !local.from().equals(local.to())) {
                programs.remove(to);
                programs.add(programs.indexOf(local.from()) + 1, local.to());
            }
        }
        // Each side in the order of its programs, so its lines do not cross on the way.
        Comparator<Party> byProgram = Comparator.comparingInt((Party party) -> programs.indexOf(party.program()))
                .thenComparingInt(Party::port)
                .thenComparing(Comparator.comparingInt(Party::count).reversed())
                .thenComparing(Party::address);
        callers.sort(byProgram);
        called.sort(byProgram);
        return new ConnectionSketch(programs, callers, called, List.copyOf(locals.values()));
    }

    /** True when the other end is this server itself. */
    private static boolean local(Conversation conversation) {
        return conversation.where() == Naming.Place.LOOPBACK || conversation.where() == Naming.Place.THIS_SERVER;
    }

    /** The ports a program is called on, once each, in order. */
    public List<Integer> portsIn(String program) {
        return callers.stream().filter(party -> party.program().equals(program)).map(Party::port).distinct()
                .sorted().toList();
    }

    /** The ports a program calls out to, once each, in order. */
    public List<Integer> portsOut(String program) {
        return called.stream().filter(party -> party.program().equals(program)).map(Party::port).distinct()
                .sorted().toList();
    }

    public boolean empty() {
        return programs.isEmpty();
    }
}
