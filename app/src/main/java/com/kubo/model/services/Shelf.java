package com.kubo.model.services;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The services of one standing, sorted into the few shelves somebody looks on: what was written on this machine
 * first, what it serves, what lets in and what guards, and the system's own last.
 *
 * @param away put away: shown only when asked for, because it is seldom what is looked for
 */
public record Shelf(Kind kind, List<ServiceUnit> units, boolean away) {

    public enum Kind {
        /** The standings with few units in them are one list. */
        ALL,
        /** Written on this machine. */
        WRITTEN,
        /** Web, databases, containers, applications, mail. */
        SERVERS,
        /** SSH, VPN, firewall, bans. */
        DOORS, OTHERS,
        /** What the system runs for itself. */
        SYSTEM,
        /** Idle: turned off, could be started. */
        OFF,
        /** Idle: ran once and ended well. */
        FINISHED,
        /** Idle: started by something else when it is needed. */
        ON_DEMAND,
        /** Idle: forbidden to start. */
        MASKED,
        /** Idle: named by another unit, not on the machine. */
        MISSING
    }

    public Shelf {
        units = List.copyOf(units);
    }

    /** The shelves of one standing, in the order they are read. Empty ones are left out. */
    public static List<Shelf> of(Standing standing, List<ServiceUnit> units, Map<String, UnitFacts> facts) {
        Map<Kind, List<ServiceUnit>> sorted = new LinkedHashMap<>();
        for (Kind kind : Kind.values()) {
            sorted.put(kind, new ArrayList<>());
        }
        for (ServiceUnit unit : units) {
            Kind kind = switch (standing) {
                case RUNNING -> running(unit, UnitFacts.of(facts, unit.name()));
                case IDLE -> idle(unit, UnitFacts.of(facts, unit.name()));
                default -> Kind.ALL;
            };
            sorted.get(kind).add(unit);
        }
        List<Shelf> shelves = new ArrayList<>();
        for (Map.Entry<Kind, List<ServiceUnit>> entry : sorted.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                Kind kind = entry.getKey();
                shelves.add(new Shelf(kind, entry.getValue(), kind == Kind.SYSTEM || kind == Kind.ON_DEMAND
                        || kind == Kind.MASKED || kind == Kind.MISSING));
            }
        }
        // One shelf alone is a list: putting it away would leave nothing to see.
        if (shelves.size() == 1) {
            Shelf only = shelves.get(0);
            return List.of(new Shelf(only.kind(), only.units(), false));
        }
        return shelves;
    }

    private static Kind running(ServiceUnit unit, UnitFacts facts) {
        if (facts.written(unit.name())) {
            return Kind.WRITTEN;
        }
        return switch (ServiceKind.of(unit.name())) {
            case WEB, DATA, CONTAINERS, APP, MAIL -> Kind.SERVERS;
            case WAY_IN, GUARD -> Kind.DOORS;
            case SYSTEM -> Kind.SYSTEM;
            case OTHER -> Kind.OTHERS;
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
        if (unit.subState().equals("exited")) {
            return Kind.FINISHED;
        }
        return unit.boot() == BootState.DISABLED ? Kind.OFF : Kind.ON_DEMAND;
    }
}
