package com.kubo.model.wiring;

import java.util.List;
import java.util.Objects;

/**
 * A port somebody answers on, and who may come as far as it.
 *
 * @param port    the port the program answers on: in its container when it has one
 * @param outside the port of the server that leads to it, 0 when none does
 * @param who     who may come from outside of its networks
 * @param from    the addresses that may, for {@link Who#SOME}; the address of the server it is on, for {@link Who#AT}
 * @param nets    the networks whose members are let in, for a program of the server
 * @param ear     whom the program itself listens to
 */
public record Door(int port, String protocol, int outside, Who who, List<String> from, List<String> nets, Ear ear) {

    public enum Ear {
        /** Whoever comes. */
        ANY,
        /** Those beside it: the server alone for a program of the server, nobody else for a container. */
        WITHIN,
        /** Nobody answers on this port in the container it leads to. */
        NOBODY
    }

    public enum Who {
        /** Whoever comes as far as the server. */
        WORLD,
        /** The addresses the firewall names. */
        SOME,
        /** Whoever comes by one address of the server: the local network, a private one. */
        AT,
        /** The firewall keeps everybody out: it answers on every address, to the server alone. */
        SHUT,
        /** The server alone. */
        SERVER,
        /** Those on its networks, and nobody else. */
        NETS,
        /** What the firewall does could not be read. */
        UNKNOWN
    }

    public Door {
        Objects.requireNonNull(who, "who");
        from = List.copyOf(from);
        nets = List.copyOf(nets);
        ear = ear == null ? Ear.ANY : ear;
    }

    /** One of a container. */
    public static Door inside(int port, String protocol) {
        return new Door(port, protocol, 0, Who.NETS, List.of(), List.of(), Ear.ANY);
    }

    public boolean within() {
        return ear == Ear.WITHIN;
    }

    /** Whether a port of the server leads to it. */
    public boolean published() {
        return outside > 0;
    }

    /** Whether somebody who is not on the server can come in. */
    public boolean open() {
        return who == Who.WORLD || who == Who.SOME || who == Who.AT;
    }

    public Door who(Who now, List<String> its) {
        return new Door(port, protocol, now == Who.NETS ? 0 : outside, now, its, nets, ear);
    }

    public Door outside(int now) {
        return new Door(port, protocol, now, who, from, nets, ear);
    }

    public Door nets(List<String> now) {
        return new Door(port, protocol, outside, who, from, now, ear);
    }

}
