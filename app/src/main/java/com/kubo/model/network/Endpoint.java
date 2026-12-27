package com.kubo.model.network;

import com.kubo.model.server.ListeningPort.Exposure;

import java.util.List;
import java.util.Objects;

/**
 * One listening port with everything Kubo could learn about it: who holds it, which domains reach it through
 * Nginx, whether the firewall stands in front of it, and whether that leaves it dangerously open.
 *
 * @param servedBy the Nginx server blocks that forward to this port
 */
public record Endpoint(ListeningSocket socket, ServiceOwner owner, List<Vhost> servedBy, Reach reach) {

    /**
     * How far this port can actually be reached, judged from the address it binds and the firewall in front.
     */
    public enum Reach {
        /** Loopback only: nothing outside the server can open it. */
        ISOLATED,
        /** Bound to a private network, such as a Docker bridge. */
        PRIVATE,
        /** Bound to every interface, the firewall letting in only the addresses it names. */
        TRUSTED,
        /** Bound to every interface, but the firewall stops the internet reaching it. */
        SHIELDED,
        /**
         * Bound to every interface, behind a firewall Kubo could not read: whether the internet reaches it is not
         * known. Never counted as open, never as protected.
         */
        UNKNOWN,
        /**
         * Bound to every interface with nothing in the way, on a server behind a router: open to the local network.
         * Whether the router lets the internet in as far as here is not known.
         */
        LAN,
        /** Bound to every interface with nothing in the way: open to the internet. */
        OPEN
    }

    public Endpoint {
        Objects.requireNonNull(socket, "socket");
        owner = owner == null ? ServiceOwner.unknown() : owner;
        servedBy = List.copyOf(servedBy == null ? List.of() : servedBy);
        Objects.requireNonNull(reach, "reach");
    }

    /**
     * Works out how far a socket reaches, given the firewall in front of it.
     */
    public static Reach reachOf(ListeningSocket socket, Firewall firewall) {
        Exposure exposure = socket.exposure();
        if (exposure == Exposure.LOCAL) {
            return Reach.ISOLATED;
        }
        if (exposure == Exposure.INTERNAL) {
            return Reach.PRIVATE;
        }
        if (firewall.unread()) {
            return Reach.UNKNOWN;
        }
        if (!firewall.blocks(socket.port())) {
            return Reach.OPEN;
        }
        return firewall.trusted(socket.port()).isEmpty() ? Reach.SHIELDED : Reach.TRUSTED;
    }

    /**
     * The same, knowing who holds the socket. Docker publishes a container's port with rules of its own that it
     * puts before the firewall's: a port it publishes on every address is reached from the internet whatever UFW or
     * firewalld say, so the firewall is not counted in front of it.
     */
    public static Reach reachOf(ListeningSocket socket, ServiceOwner owner, Firewall firewall) {
        return publishedByDocker(socket, owner) ? Reach.OPEN : reachOf(socket, firewall);
    }

    /** Docker's own proxy holds the port even when Docker would not say which container is behind it. */
    private static boolean publishedByDocker(ListeningSocket socket, ServiceOwner owner) {
        return socket.exposure() == Exposure.PUBLIC && (owner != null && owner.kind() == ServiceOwner.Kind.DOCKER
                || socket.processName().equals("docker-proxy"));
    }

    /** True for a port Docker publishes on every address, which no firewall rule closes. */
    public boolean pastTheFirewall() {
        return publishedByDocker(socket, owner);
    }

    public int port() {
        return socket.port();
    }

    public boolean isOpenToTheWorld() {
        return reach == Reach.OPEN;
    }

    /** True when the server itself keeps nobody out of it, whoever can come as far as the server. */
    public boolean isWideOpen() {
        return reach == Reach.OPEN || reach == Reach.LAN;
    }

    /**
     * True when a domain reaches this port through Nginx.
     */
    public boolean isBehindNginx() {
        return !servedBy.isEmpty();
    }
}
