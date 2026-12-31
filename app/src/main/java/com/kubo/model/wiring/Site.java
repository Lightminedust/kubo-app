package com.kubo.model.wiring;

import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.network.Firewall;
import java.util.List;

/**
 * What is around the networks and does not change while they are drawn.
 *
 * @param from      the address this computer comes from, as the server sees it; empty when it does not say
 * @param ssh       the port Kubo came in by
 * @param addresses those of the server that are not of the internet, each with its network: 192.168.1.10/24
 * @param taken     the ranges something already uses on the server
 * @param ports     the ports of the server something holds, as 443/tcp
 * @param engine    whether Docker answers, and what keeps it from answering
 * @param relays    whether the server can hand what comes to one address over to another: systemd with its proxy
 * @param guarded   somebody gave Docker rules of their own: a published port is not open just because it is published
 */
public record Site(Firewall wall, String from, int ssh, List<String> addresses, List<String> taken, List<String> ports, Availability engine,
                   boolean relays, boolean guarded) {

    public Site {
        wall = wall == null ? Firewall.unchecked() : wall;
        addresses = List.copyOf(addresses);
        taken = List.copyOf(taken);
        ports = List.copyOf(ports);
    }

    /** @param docker whether there is one that answers */
    public Site(Firewall wall, String from, int ssh, List<String> addresses, List<String> taken, List<String> ports, boolean docker, boolean relays,
                boolean guarded) {
        this(wall, from, ssh, addresses, taken, ports, docker ? Availability.USABLE : Availability.ABSENT, relays, guarded);
    }

    /** Whether there is a Docker, and it answers. */
    public boolean docker() {
        return engine == Availability.USABLE;
    }

    /** Whether Kubo can tell the firewall who may come in. */
    public boolean steers() {
        return wall.takesRules() && wall.isEnforcing();
    }

    /** Whether the firewall asks those on the networks of Docker apart: what whoever comes is told says nothing of them. */
    public boolean apart() {
        return wall.isEnforcing() && wall.zones().stream().anyMatch(zone -> zone.name().equals("docker") && !zone.outside());
    }

    /** Whether a network that is made may come to every port of the server at once. */
    public boolean welcomes() {
        return apart() && wall.rules().stream().anyMatch(rule -> rule.place().zone().equals("docker") && rule.everything() && rule.anySource()
                && rule.action().letsThrough());
    }

    /** Whether nothing keeps anybody out. */
    public boolean bare() {
        return wall.state() == Firewall.State.ABSENT || wall.state() == Firewall.State.INACTIVE;
    }
}
