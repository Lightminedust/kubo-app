package com.kubo.model.services;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The services of a server sorted by what somebody looks for: those that need something done first, then what was
 * written on this server, what it serves, what lets in and guards, and what the system runs for itself. What does not
 * run and is not expected to comes last, with why.
 */
public record Cabinet(Kind kind, List<ServiceUnit> units) {

    public enum Kind {
        /** Something is to be done about it. */
        LOOK,
        /** Written on this server. */
        WRITTEN,
        /** Web, databases, containers, applications, mail. */
        SERVERS,
        /** SSH, VPN, firewall, bans. */
        DOORS, OTHERS,
        /** What the system runs for itself. */
        SYSTEM,
        /** Turned off: it could be started. */
        OFF,
        /** Ran once and ended well. */
        FINISHED,
        /** Started by something else when it is needed. */
        ON_DEMAND,
        /** Meant for another kind of machine. */
        ELSEWHERE,
        /** Forbidden to start. */
        MASKED,
        /** Named by another service, and not on this server. */
        MISSING;

        /** At rest, and nobody expects it to run. */
        public boolean rest() {
            return compareTo(OFF) >= 0;
        }
    }

    private static final Comparator<ServiceUnit> BY_NAME = Comparator.comparing(ServiceUnit::shortName,
            String.CASE_INSENSITIVE_ORDER).thenComparing(ServiceUnit::shortName);

    public Cabinet {
        units = List.copyOf(units);
    }

    /**
     * All of them, without those that would be empty.
     *
     * @param changes what was written since each service started
     */
    public static List<Cabinet> of(ServicesReport report, Map<String, List<Change>> changes) {
        Map<Kind, List<ServiceUnit>> sorted = new EnumMap<>(Kind.class);
        for (ServiceUnit unit : report.units()) {
            Kind kind = report.falling(unit) ? Kind.LOOK : kind(unit, report.facts(unit.name()), changes.getOrDefault(unit.name(),
                    List.of()));
            sorted.computeIfAbsent(kind, any -> new ArrayList<>()).add(unit);
        }
        List<Cabinet> cabinets = new ArrayList<>();
        sorted.forEach((kind, units) -> {
            // By name, which is how anybody looks for one of many. Those that need something done, the worst first; and
            // those written here that run before those that wait for their hour.
            units.sort(kind == Kind.LOOK ? Comparator.comparingInt((ServiceUnit unit) -> worst(unit, report)).thenComparing(BY_NAME)
                    : kind == Kind.WRITTEN ? Comparator.comparing((ServiceUnit unit) -> !unit.active()).thenComparing(BY_NAME)
                    : BY_NAME);
            cabinets.add(new Cabinet(kind, units));
        });
        return cabinets;
    }

    private static int worst(ServiceUnit unit, ServicesReport report) {
        return switch (unit.standing()) {
            case FAILED -> 0;
            case NOT_RUNNING -> report.falling(unit) ? 1 : 2;
            case WILL_NOT_RETURN -> report.falling(unit) ? 1 : 3;
            case RUNNING, IDLE -> report.falling(unit) ? 1 : 4;
        };
    }

    static Kind kind(ServiceUnit unit, UnitFacts facts, List<Change> changes) {
        boolean system = ServiceKind.of(unit.name()) == ServiceKind.SYSTEM && !facts.written(unit.name());
        // What the system runs for itself is started again with the server: an update of it is told with the updates.
        if (unit.standing().wrong() || !changes.isEmpty() && !system) {
            return Kind.LOOK;
        }
        return unit.active() && !unit.subState().equals("exited") ? running(unit, facts) : idle(unit, facts);
    }

    private static Kind running(ServiceUnit unit, UnitFacts facts) {
        if (facts.written(unit.name())) {
            return Kind.WRITTEN;
        }
        return switch (ServiceKind.of(unit.name())) {
            case WEB, DATA, CONTAINERS, APP, MAIL -> Kind.SERVERS;
            case WAY_IN, GUARD -> Kind.DOORS;
            case SYSTEM -> Kind.SYSTEM;
            case FILES, NETWORK, WATCH, GAUGE, OTHER -> Kind.OTHERS;
        };
    }

    private static Kind idle(ServiceUnit unit, UnitFacts facts) {
        if (unit.load().equals("not-found")) {
            return Kind.MISSING;
        }
        if (unit.boot() == BootState.MASKED || unit.load().equals("masked")) {
            return Kind.MASKED;
        }
        if (facts.written(unit.name())) {
            return Kind.WRITTEN;
        }
        if (unit.spared() == ServiceUnit.Spared.UNMET) {
            return Kind.ELSEWHERE;
        }
        // One that a timer starts waits for the next time.
        if (unit.subState().equals("exited") || unit.oneShot() && facts.stopped() != null && facts.starters().isEmpty()) {
            return Kind.FINISHED;
        }
        return unit.boot() == BootState.DISABLED ? Kind.OFF : Kind.ON_DEMAND;
    }
}
