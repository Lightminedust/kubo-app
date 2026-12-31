package com.kubo.model.network;

import java.util.List;
import java.util.Map;

/**
 * The whole path a request takes into the server, read in one pass and cross-referenced: the firewall at the edge,
 * the Nginx server blocks behind it, the listening ports they forward to, and the processes holding those ports.
 *
 * @param pm2          the PM2 applications, empty when PM2 is not installed
 * @param identity     where the server sits on the network: interfaces, routes, resolvers
 * @param rates        bytes per second per interface, empty on the first read because a rate needs two
 * @param jails        the fail2ban jails, empty when fail2ban is absent or unreadable
 * @param certificates the TLS certificates Nginx points at
 * @param naming       turns the addresses and the interfaces into places
 * @param edge         what is in front of the server, and the ways in that are not its ports
 * @param talks        who talks to whom, inside the server and with what is outside
 */
public record NetworkMap(Firewall firewall, List<Vhost> vhosts, List<Endpoint> endpoints, List<PmApp> pm2,
                         List<Risk> risks, List<String> notes, Identity identity, Map<String, Counter.Rate> rates,
                         List<Jail> jails, List<Certificate> certificates, Naming naming, Edge edge, List<Way> ways,
                         Talks talks) {

    public NetworkMap {
        firewall = firewall == null ? Firewall.absent() : firewall;
        vhosts = List.copyOf(vhosts == null ? List.of() : vhosts);
        endpoints = List.copyOf(endpoints == null ? List.of() : endpoints);
        pm2 = List.copyOf(pm2 == null ? List.of() : pm2);
        risks = List.copyOf(risks == null ? List.of() : risks);
        notes = List.copyOf(notes == null ? List.of() : notes);
        identity = identity == null ? Identity.empty() : identity;
        rates = Map.copyOf(rates == null ? Map.of() : rates);
        jails = List.copyOf(jails == null ? List.of() : jails);
        certificates = List.copyOf(certificates == null ? List.of() : certificates);
        naming = naming == null ? Naming.none() : naming;
        edge = edge == null ? Edge.OPEN : edge;
        ways = List.copyOf(ways == null ? List.of() : ways);
        talks = talks == null ? Talks.NONE : talks;
    }

    /** A server whose proxies, if it has any, were not read. */
    public NetworkMap(Firewall firewall, List<Vhost> vhosts, List<Endpoint> endpoints, List<PmApp> pm2,
                      List<Risk> risks, List<String> notes, Identity identity, Map<String, Counter.Rate> rates,
                      List<Jail> jails, List<Certificate> certificates, Naming naming, Edge edge) {
        this(firewall, vhosts, endpoints, pm2, risks, notes, identity, rates, jails, certificates, naming, edge,
                List.of(), Talks.NONE);
    }

    /** The same, with the names its proxies answer to. */
    public NetworkMap withWays(List<Way> names) {
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks, notes, identity, rates, jails, certificates,
                naming, edge, names, talks);
    }

    /** The same, with who talks to whom. */
    public NetworkMap withTalks(Talks heard) {
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks, notes, identity, rates, jails, certificates,
                naming, edge, ways, heard);
    }

    /** The names that lead to what holds this port, whether they go through the port or straight to its container. */
    public List<Way> waysTo(Endpoint endpoint) {
        boolean container = endpoint.owner().kind() == ServiceOwner.Kind.DOCKER;
        return ways.stream().filter(way -> way.container().isEmpty()
                ? way.port() == endpoint.port() && way.target().matches("(127\\.[0-9.]+|localhost|\\[?::1]?):\\d+")
                : container && way.container().equals(endpoint.owner().label())).toList();
    }

    /** The names a proxy answers to on this port. */
    public List<Way> waysThrough(Endpoint endpoint) {
        return ways.stream().filter(way -> way.through().isEmpty()
                ? endpoint.owner().kind() != ServiceOwner.Kind.DOCKER && !way.by().equals("nginx")
                        && endpoint.owner().label().startsWith(way.by())
                : endpoint.owner().kind() == ServiceOwner.Kind.DOCKER && way.through().equals(endpoint.owner().label()))
                .filter(way -> way.door() > 0 ? way.door() == endpoint.port()
                        : endpoint.port() == (way.secure() ? 443 : 80)).toList();
    }

    /** Whether a proxy answers on the first port with a name that leads to the second. */
    public boolean leads(Endpoint front, Endpoint back) {
        List<Way> to = waysTo(back);
        return !to.isEmpty() && waysThrough(front).stream().anyMatch(to::contains)
                || front.owner().label().equals("nginx") && back.servedBy().stream()
                .anyMatch(site -> site.listenPorts().contains(front.port()));
    }

    /** A server with nothing in front of it. */
    public NetworkMap(Firewall firewall, List<Vhost> vhosts, List<Endpoint> endpoints, List<PmApp> pm2,
                      List<Risk> risks, List<String> notes, Identity identity, Map<String, Counter.Rate> rates,
                      List<Jail> jails, List<Certificate> certificates, Naming naming) {
        this(firewall, vhosts, endpoints, pm2, risks, notes, identity, rates, jails, certificates, naming, Edge.OPEN);
    }

    /**
     * The shape the older half of the screen was written against, before the machine had an identity.
     */
    public NetworkMap(Firewall firewall, List<Vhost> vhosts, List<Endpoint> endpoints, List<PmApp> pm2,
                      List<Risk> risks, List<String> notes) {
        this(firewall, vhosts, endpoints, pm2, risks, notes, Identity.empty(), Map.of(), List.of(), List.of(),
                Naming.none());
    }

    public static NetworkMap empty() {
        return new NetworkMap(Firewall.absent(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * What the server listens on, counted the one way every part of the screen counts it: a port, its protocol and
     * the program holding it, at one reach. IPv4 and IPv6 of the same socket are one; TCP and UDP on 53 are two, and
     * so is a port bound to loopback and to a Docker bridge, because those are two different ways in.
     */
    public List<Endpoint> listening() {
        java.util.Map<String, Endpoint> ways = new java.util.LinkedHashMap<>();
        for (Endpoint endpoint : endpoints) {
            ways.putIfAbsent(endpoint.reach() + "|" + endpoint.port() + "|" + endpoint.socket().protocol() + "|"
                    + endpoint.owner().label(), endpoint);
        }
        return List.copyOf(ways.values());
    }

    /** Who is connected to whom, counted once for the two ends, which is the only readable form of that list. */
    public List<Conversation> conversations() {
        return Conversation.of(talks);
    }

    /** Every address banned right now, across every jail. */
    public long bannedAddresses() {
        return jails.stream().flatMap(jail -> jail.banned().stream()).distinct().count();
    }

    /** Certificates that have expired or are about to, worst first. */
    public List<Certificate> certificatesToWorryAbout(java.time.Instant now) {
        return certificates.stream()
                .filter(certificate -> certificate.expired(now) || certificate.expiringSoon(now)
                        || !certificate.readable())
                .sorted(java.util.Comparator.comparingLong(certificate -> certificate.daysLeft(now)))
                .toList();
    }

    public long alerts() {
        return risks.stream().filter(risk -> risk.level() == Risk.Level.ALERT).count();
    }

    public long openToTheNetwork() {
        return endpoints.stream().filter(endpoint -> endpoint.reach() == Endpoint.Reach.LAN).map(Endpoint::port)
                .distinct().count();
    }

    public long openToTheWorld() {
        return endpoints.stream().filter(Endpoint::isOpenToTheWorld).map(Endpoint::port).distinct().count();
    }

    /**
     * The ports the firewall lets everybody in on, in order: one that is open to an address or by one way only is not among them.
     */
    public List<Integer> openPorts() {
        return firewall.rules().stream()
                .filter(rule -> rule.comesIn() && rule.action().letsThrough() && !rule.v6())
                .flatMap(rule -> rule.ports().stream())
                .distinct()
                .filter(port -> !firewall.blocks(port))
                .sorted()
                .toList();
    }
}
