package com.kubo.model.network;

import com.kubo.model.server.ListeningPort;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * What stands between this server and the internet: nothing for a rented one, the router of a home or an office for
 * the others. And the ways in that do not go through its ports: the private networks it is part of, and the tunnels
 * it opened itself to somebody who receives visitors in its place.
 *
 * <p>What the router lets in cannot be read from here. It is only known for the ports somebody was seen coming
 * through, and never said to be closed for the others.
 *
 * @param behind   true when a router is in front
 * @param lan      the local network the server is on, such as {@code 192.168.1.0/24}, empty when it is not known
 * @param router   the router's address on it, empty when there is none
 * @param seen     the ports reached from an address of the internet, as far as Kubo saw
 * @param privates the private networks laid over the internet this server is part of
 * @param tunnels  the ways in kept open from the inside
 */
public record Edge(boolean behind, String lan, String router, Set<Integer> seen, List<Private> privates,
                   List<Tunnel> tunnels) {

    /** Nothing in front, and no other way in. */
    public static final Edge OPEN = new Edge(false, "", "", Set.of(), List.of(), List.of());

    /** Who makes the private network. */
    public enum Maker { TAILSCALE, WIREGUARD, NETBIRD, ZEROTIER }

    /**
     * One private network.
     *
     * @param link    the interface it arrives on
     * @param address the server's address on it
     * @param name    the name the others call it by, empty when it has none
     * @param serves  what is published to its members only
     */
    public record Private(Maker maker, String link, String address, String name, List<Passage> serves) {
        public Private {
            serves = List.copyOf(serves);
        }
    }

    /**
     * One tunnel: a program here that calls out, and hands over the visitors received at the other end.
     *
     * @param by       who receives the visitors: cloudflare, ngrok, tailscale…
     * @param passages the names it publishes and what each leads to
     * @param told     false when the program runs and what it publishes could not be read
     * @param cut      true when the program runs and says it reaches nobody at the other end: no visitor comes
     */
    public record Tunnel(String by, List<Passage> passages, boolean told, boolean cut) {
        public Tunnel {
            passages = List.copyOf(passages);
        }

        public Tunnel(String by, List<Passage> passages, boolean told) {
            this(by, passages, told, false);
        }
    }

    /** True when this name is published by a tunnel that reaches nobody now. */
    public boolean cut(Passage passage) {
        return tunnels.stream().anyMatch(one -> one.cut() && one.passages().contains(passage));
    }

    /**
     * One name published, and what it leads to.
     *
     * @param host   what a visitor types
     * @param target the machine or container behind it, empty for this server itself
     * @param port   the port there, or -1 when it is not a port
     */
    public record Passage(String host, String target, int port) {

        /** Where it leads, in the few characters a line has room for. */
        public String to() {
            return (target.isEmpty() ? "" : target) + (port > 0 ? ":" + port : "");
        }

        public String url() {
            return host.contains("://") ? host : "https://" + host;
        }
    }

    public Edge {
        lan = lan == null ? "" : lan;
        router = router == null ? "" : router;
        seen = java.util.Collections.unmodifiableSet(new TreeSet<>(seen));
        privates = List.copyOf(privates);
        tunnels = List.copyOf(tunnels);
    }

    public Edge with(Set<Integer> seen) {
        return new Edge(behind, lan, router, seen, privates, tunnels);
    }

    /**
     * How far a port open on every address goes, once what is in front of the server is counted: no further than the
     * local network behind a router, unless somebody came through it from outside.
     */
    public Endpoint judge(Endpoint endpoint) {
        if (!behind || endpoint.reach() != Endpoint.Reach.OPEN || seen.contains(endpoint.port())) {
            return endpoint;
        }
        return new Endpoint(endpoint.socket(), endpoint.owner(), endpoint.servedBy(), Endpoint.Reach.LAN);
    }

    /**
     * Whether the server sits behind a router: no address of the internet of its own, and a session that came from
     * the same side. A rented machine often has only a private address too, its provider translating the public one
     * whole: those are told by who made the machine, or by a session that came straight from the internet.
     *
     * @param client the address this session came from, as the server sees it, empty when it is not known
     * @param maker  what the machine says of who made it
     */
    public static boolean behindARouter(Identity identity, String client, String maker) {
        if (client.isEmpty() || rented(maker)) {
            return false;
        }
        boolean own = identity.realLinks().stream().flatMap(link -> link.addresses().stream())
                .anyMatch(address -> !address.ipv6()
                        && address.exposure() == ListeningPort.Exposure.PUBLIC);
        return !own && (ListeningPort.exposureOf(client) != ListeningPort.Exposure.PUBLIC || near(identity, client));
    }

    private static final java.util.regex.Pattern PROVIDERS = java.util.regex.Pattern.compile("(?is).*(amazon|ec2|"
            + "google|7783-7084-3265-9085-8269-3286-77|oraclecloud|alibaba|tencent|openstack|scaleway|digitalocean|"
            + "hetzner|vultr|linode|akamai|upcloud|exoscale|ibm:cloud|huawei cloud|yandex).*");

    private static boolean rented(String maker) {
        return PROVIDERS.matcher(maker).matches();
    }

    /** The network the server's way out is on. */
    public static String lanOf(Identity identity) {
        Route out = identity.defaultRoute().orElse(null);
        for (Link link : identity.realLinks()) {
            if (out == null ? !link.up() : !link.name().equals(out.device())) {
                continue;
            }
            for (Link.Address address : link.addresses()) {
                if (!address.ipv6() && address.exposure() == ListeningPort.Exposure.INTERNAL) {
                    return network(address.address(), address.prefix());
                }
            }
        }
        return "";
    }

    /**
     * True for an address on a network the server is directly on. In IPv6 every machine of a home has an address of
     * the internet: what says it is a neighbour is that it shares the server's own network.
     */
    public static boolean near(Identity identity, String address) {
        byte[] other = bytes(address);
        if (other == null) {
            return false;
        }
        for (Link link : identity.realLinks()) {
            for (Link.Address own : link.addresses()) {
                byte[] mine = bytes(own.address());
                if (mine != null && mine.length == other.length && own.prefix() > 0
                        && masked(mine, own.prefix()).equals(masked(other, own.prefix()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String network(String address, int prefix) {
        byte[] bytes = bytes(address);
        if (bytes == null) {
            return "";
        }
        byte[] kept = new byte[bytes.length];
        byte[] masked = masked(bytes, prefix).toByteArray();
        for (int i = 0; i < Math.min(kept.length, masked.length); i++) {
            kept[kept.length - 1 - i] = masked[masked.length - 1 - i];
        }
        try {
            return InetAddress.getByAddress(kept).getHostAddress() + "/" + prefix;
        } catch (UnknownHostException never) {
            return "";
        }
    }

    private static BigInteger masked(byte[] address, int prefix) {
        int drop = address.length * 8 - prefix;
        return new BigInteger(1, address).shiftRight(drop).shiftLeft(drop);
    }

    /** Only an address written in figures: nothing is ever looked up. */
    private static byte[] bytes(String address) {
        String plain = address == null ? "" : address.replaceAll("[\\[\\]]|%.*$", "");
        plain = plain.regionMatches(true, 0, "::ffff:", 0, 7) && plain.contains(".") ? plain.substring(7) : plain;
        if (!plain.matches("\\d{1,3}(\\.\\d{1,3}){3}|[0-9a-fA-F:]*:[0-9a-fA-F:.]*")) {
            return null;
        }
        try {
            return InetAddress.getByName(plain).getAddress();
        } catch (UnknownHostException wrong) {
            return null;
        }
    }
}
