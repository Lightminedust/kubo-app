package com.kubo.model.files;

import java.util.Objects;

/**
 * What a folder or a file of a server is for, as the server says it: a site is served from it, a service runs in it.
 *
 * @param path   the folder or the file
 * @param name   what uses it: the site's address, the service, the container, the disk
 * @param detail what else is known: the port a program answers on, how full a disk is, a task's schedule
 * @param state  how it stands now
 */
public record Place(Kind kind, String path, String name, String detail, State state) {

    /** What uses it, the one that says the most about a folder first. */
    public enum Kind { SITE, SERVICE, PROGRAM, COMPOSE, CONTAINER, TASK, DISK }

    public enum State { RUNNING, STOPPED, FAILED, UNKNOWN }

    public Place {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(state, "state");
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("not a path: " + path);
        }
        path = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    /** The same thing seen from another of its folders. */
    public boolean same(Place other) {
        return kind == other.kind && name.equals(other.name);
    }
}
