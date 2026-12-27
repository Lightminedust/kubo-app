package com.kubo.model.network;

import java.util.Objects;

/**
 * One program of a server, as people call it: an application PM2 keeps, a container, a service.
 *
 * @param name  what it is called, a container by its whole name; empty when the server would not say
 * @param apart tells programs of the same name from one another, 0 for the only one called so
 */
public record Program(ServiceOwner.Kind kind, String name, int apart) {

    /** Somebody on the server, and nobody can say who without root. */
    public static final Program UNKNOWN = new Program(ServiceOwner.Kind.UNKNOWN, "", 0);

    public Program {
        Objects.requireNonNull(kind, "kind");
        name = name == null ? "" : name;
    }

    public static Program container(String name) {
        return new Program(ServiceOwner.Kind.DOCKER, name, 0);
    }

    public boolean known() {
        return kind != ServiceOwner.Kind.UNKNOWN;
    }
}
