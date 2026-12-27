package com.kubo.model.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Which program each port and each process of a server belongs to, so that a call has the same name at both ends. */
public final class Programs {

    private final List<Endpoint> endpoints;
    private final Kin kin;
    /** The names several programs share, each listening on a port of its own: two servers written in node. */
    private final Set<String> shared = new HashSet<>();

    public Programs(List<Endpoint> endpoints, Kin kin) {
        this.endpoints = List.copyOf(endpoints);
        this.kin = kin;
        Map<String, Integer> first = new HashMap<>();
        for (Endpoint endpoint : endpoints) {
            if (endpoint.owner().kind() == ServiceOwner.Kind.SYSTEM && endpoint.socket().hasPid()) {
                Integer before = first.putIfAbsent(endpoint.owner().label(), endpoint.socket().pid());
                if (before != null && before != endpoint.socket().pid()) {
                    shared.add(endpoint.owner().label());
                }
            }
        }
    }

    /** What answers on a port. What nobody would name is told apart by its port. */
    public Program of(Endpoint endpoint) {
        ServiceOwner owner = endpoint.owner();
        return switch (owner.kind()) {
            case PM2, DOCKER -> new Program(owner.kind(), owner.label(), 0);
            case SYSTEM -> new Program(owner.kind(), owner.label(), shared.contains(owner.label())
                    ? endpoint.socket().pid() : 0);
            case UNKNOWN -> new Program(owner.kind(), "", -endpoint.port());
        };
    }

    /** What answers on this port of the server, over TCP first. */
    public Optional<Program> at(int port) {
        return endpointAt(port).map(this::of);
    }

    private Optional<Endpoint> endpointAt(int port) {
        return endpoints.stream().filter(endpoint -> endpoint.port() == port)
                .min(java.util.Comparator.comparing(endpoint -> endpoint.socket().protocol()));
    }

    /** The service of this name, when one listens. */
    public Optional<Program> named(String name) {
        return endpoints.stream().filter(endpoint -> endpoint.owner().kind() == ServiceOwner.Kind.SYSTEM
                && endpoint.owner().label().equals(name)).findFirst().map(this::of);
    }

    /**
     * Who holds a connection.
     *
     * @param process what {@code ss} calls it, empty when it would not say
     * @param unit    the service it is part of, empty when there is none or when that was not said
     */
    public Program of(int pid, String process, String unit) {
        Optional<PmApp> app = kin.app(pid);
        if (app.isPresent()) {
            return new Program(ServiceOwner.Kind.PM2, app.get().name(), 0);
        }
        // Each visitor of sshd has a process of its own, which newer versions call otherwise.
        String name = ServiceOwner.called(process.startsWith("sshd-") ? "sshd" : process, unit);
        if (name.isEmpty()) {
            return Program.UNKNOWN;
        }
        if (shared.contains(name)) {
            for (Endpoint endpoint : endpoints) {
                if (endpoint.owner().label().equals(name) && kin.from(pid, endpoint.socket().pid())) {
                    return of(endpoint);
                }
            }
        }
        return new Program(ServiceOwner.Kind.SYSTEM, name, 0);
    }
}
