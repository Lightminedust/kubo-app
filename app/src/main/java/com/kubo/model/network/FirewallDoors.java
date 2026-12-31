package com.kubo.model.network;

import com.kubo.model.server.ListeningPort;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The firewall as doors rather than rules: one door per port, whether the internet gets through it, from where, and
 * what answers behind it.
 *
 * <p>A rule list says "OpenSSH, 80, 443, Nginx Full, 3080 deny, 22/tcp" and leaves the reader to work out that this
 * is three open doors, written twice, and one refused door with nothing behind it. Every piece of that is in what was
 * read: the rules, in the order the firewall reads them, and the ports the server listens on.
 *
 * <p>Docker publishes a container's port with rules it puts before the firewall's, so a port it publishes on every
 * address is in whatever the rules say. That door goes around the wall.
 *
 * @param on    false when the firewall stops nothing: every door is open
 * @param doors one per port a rule names or the server listens on everywhere, by port
 * @param rest  what happens to every port no rule names
 */
public record FirewallDoors(boolean on, List<Door> doors, Rest rest) {

    /** How the internet meets a door. */
    public enum Entry {
        /** Let in from anywhere. */
        OPEN,
        /** Let in from the addresses named, kept out for the rest. */
        SOME,
        /** A rule refuses it. */
        REFUSED,
        /** No rule names it, and the firewall's default keeps it out. */
        WALLED,
        /** Docker publishes it past the firewall: in, whatever the rules say. */
        AROUND
    }

    /**
     * One port.
     *
     * @param service   what usually answers there, such as ssh or https; empty when nothing usual
     * @param rules     the rules that name it, as they are written: "OpenSSH", "22/tcp"
     * @param from      the addresses it is let in from when it is {@link Entry#SOME}
     * @param holder    what listens on it here, empty when nothing does or the server would not say
     * @param container true when what listens is a container
     * @param listens   false when nothing listens on it: the door opens on nothing
     * @param localOnly true when what listens there listens on loopback only: through the wall, nothing answers
     * @param sensitive a port whose service is never meant for the internet
     * @param limited   true when the rule letting it in limits how often one address may try
     */
    public record Door(int port, String service, List<String> rules, Entry entry, List<String> from, String holder,
                       boolean container, boolean listens, boolean localOnly, boolean sensitive, boolean limited) {

        public Door {
            rules = List.copyOf(rules);
            from = List.copyOf(from);
            holder = holder == null ? "" : holder;
            service = service == null ? "" : service;
        }

        /** True when the internet gets through it, from anywhere or from some. */
        public boolean letsIn() {
            return entry == Entry.OPEN || entry == Entry.SOME || entry == Entry.AROUND;
        }
    }

    /**
     * Every port no rule names.
     *
     * @param open true when the default lets them in, or nothing is enforced
     * @param from the addresses, and the ways in, a rule naming no port lets in to everything
     */
    public record Rest(boolean open, List<String> from) {

        public Rest {
            from = List.copyOf(from);
        }
    }

    public FirewallDoors {
        doors = List.copyOf(doors);
    }

    /**
     * @param rules     the rules, in the order the firewall reads them: the ones read, or the ones a change on
     *                  screen would leave
     * @param on        whether the firewall enforces them
     * @param endpoints every listening socket, with who holds it
     */
    public static FirewallDoors of(Firewall firewall, List<FirewallRule> rules, boolean on,
                                   List<Endpoint> endpoints) {
        List<Endpoint> listening = endpoints == null ? List.of() : endpoints;
        List<FirewallRule> incoming = rules.stream().filter(FirewallRule::comesIn).toList();
        Set<Integer> ports = new TreeSet<>();
        for (FirewallRule rule : incoming) {
            ports.addAll(rule.ports());
        }
        for (Endpoint endpoint : listening) {
            if (endpoint.socket().exposure() == ListeningPort.Exposure.PUBLIC) {
                ports.add(endpoint.port());
            }
        }
        boolean defaultOpen = incoming.stream().filter(rule -> rule.anybody() && rule.everything()).findFirst()
                .map(rule -> rule.action().letsThrough()).orElse(firewall.defaults().letsEverythingIn());

        List<Door> doors = new ArrayList<>();
        for (int port : ports) {
            List<FirewallRule> about = incoming.stream().filter(rule -> rule.covers(port)).toList();
            Set<String> written = new LinkedHashSet<>();
            about.stream().filter(rule -> rule.names(port)).forEach(rule -> written.add(bare(rule.to())));

            // Who answers: one listening everywhere first, then on a private address, then on loopback only.
            Endpoint holder = best(listening, port);
            boolean around = listening.stream().anyMatch(endpoint -> endpoint.port() == port
                    && endpoint.pastTheFirewall());

            // UFW reads its rules top down and the first that matches decides.
            Entry entry;
            Set<String> from = new LinkedHashSet<>();
            boolean limited = false;
            FirewallRule deciding = about.stream().filter(FirewallRule::anybody).findFirst().orElse(null);
            int stop = deciding == null ? about.size() : about.indexOf(deciding);
            for (FirewallRule rule : about.subList(0, stop)) {
                if (rule.action().letsThrough() && rule.names(port)) {
                    from.add(rule.whom());
                }
            }
            if (!on) {
                entry = Entry.OPEN;
            } else if (around) {
                entry = Entry.AROUND;
            } else if (deciding != null && deciding.action().letsThrough()) {
                entry = Entry.OPEN;
                limited = deciding.action() == FirewallRule.Action.LIMIT;
            } else if (!from.isEmpty()) {
                entry = Entry.SOME;
            } else if (deciding != null) {
                entry = Entry.REFUSED;
            } else {
                entry = defaultOpen ? Entry.OPEN : Entry.WALLED;
            }
            String service = PortNames.of(port).toLowerCase(Locale.ROOT);
            doors.add(new Door(port, service, List.copyOf(written), entry,
                    entry == Entry.SOME ? List.copyOf(from) : List.of(),
                    holder == null || holder.owner().kind() == ServiceOwner.Kind.UNKNOWN ? ""
                            : holder.owner().label(),
                    holder != null && holder.owner().kind() == ServiceOwner.Kind.DOCKER,
                    holder != null,
                    holder != null && holder.socket().exposure() == ListeningPort.Exposure.LOCAL,
                    Risk.isSensitive(port) || holder != null && !Risk.suspicion(holder).isEmpty(), limited));
        }

        List<String> everything = new ArrayList<>();
        for (FirewallRule rule : rules) {
            if (rule.everything() && rule.comesIn() && rule.action().letsThrough() && !rule.anybody()
                    && !everything.contains(rule.whom())) {
                everything.add(rule.whom());
            }
        }
        return new FirewallDoors(on, doors, new Rest(!on || defaultOpen, everything));
    }

    private static Endpoint best(List<Endpoint> listening, int port) {
        Endpoint found = null;
        for (Endpoint endpoint : listening) {
            if (endpoint.port() != port) {
                continue;
            }
            if (found == null || rank(endpoint) > rank(found)) {
                found = endpoint;
            }
        }
        return found;
    }

    private static int rank(Endpoint endpoint) {
        return switch (endpoint.socket().exposure()) {
            case PUBLIC -> 2;
            case INTERNAL -> 1;
            case LOCAL -> 0;
        };
    }

    /** How a rule names what it covers, without its comment or the (v6) UFW adds. */
    private static String bare(String text) {
        int hash = text.indexOf('#');
        return (hash >= 0 ? text.substring(0, hash) : text).replace("(v6)", "").strip();
    }
}
