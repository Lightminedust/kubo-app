package com.kubo.model.services;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Every service of the server, read in one go.
 *
 * @param facts    what else is known of each, by its name
 * @param doors    the ports each answers on, the lowest first; those of containers are not Docker's
 * @param starters what starts a service without anybody asking
 * @param boot     how long the last start of the server took, null when it did not say
 */
public record ServicesReport(List<ServiceUnit> units, Map<String, UnitFacts> facts, Map<String, List<Door>> doors,
                             List<Starter> starters, BootTimes boot, Host host, List<String> unreadable) {

    /** Said of a server that systemd does not run. */
    public static final String NO_SYSTEMD = "no systemd";
    /** Said when some ports are held by nobody the account may name: one of its services may answer on more than is known. */
    public static final String PORTS = "some ports";

    public static final ServicesReport EMPTY = new ServicesReport(List.of(), Map.of(), Map.of(), List.of(), null,
            Host.UNKNOWN, List.of());

    private static final Comparator<ServiceUnit> BY_NAME = Comparator.comparing(ServiceUnit::shortName,
            String.CASE_INSENSITIVE_ORDER).thenComparing(ServiceUnit::shortName);

    public ServicesReport {
        units = List.copyOf(units);
        facts = Map.copyOf(facts);
        doors = Map.copyOf(doors);
        starters = List.copyOf(starters);
        host = host == null ? Host.UNKNOWN : host;
        unreadable = List.copyOf(unreadable);
    }

    /** Only the services and how they stand. */
    public static ServicesReport of(List<ServiceUnit> units) {
        return new ServicesReport(units, Map.of(), Map.of(), List.of(), null, Host.UNKNOWN, List.of());
    }

    /** The same reading with other services in it, which is how a change shows before it is read again. */
    public ServicesReport with(List<ServiceUnit> others) {
        return new ServicesReport(others, facts, doors, starters, boot, host, unreadable);
    }

    /** True when systemd does not run this server: there is nothing to show, and that is no fault. */
    public boolean absent() {
        return units.isEmpty() && unreadable.contains(NO_SYSTEMD);
    }

    /** Whether every port that is open is known to be of this service or of that one. */
    public boolean knowsPorts() {
        return !unreadable.contains(PORTS);
    }

    public ServiceUnit unit(String name) {
        return units.stream().filter(unit -> unit.name().equals(name)).findFirst().orElse(null);
    }

    public UnitFacts facts(String unit) {
        return UnitFacts.of(facts, unit);
    }

    public List<Door> doors(String unit) {
        return doors.getOrDefault(unit, List.of());
    }

    /** What starts it without anybody asking, those that wait for their moment first. */
    public List<Starter> starters(String unit) {
        return starters.stream().filter(one -> one.starts().equals(unit)).sorted(Comparator.comparing(one -> !one.armed()))
                .toList();
    }

    /**
     * It falls again and again, and systemd starts it again each time: whether it is up or down at the moment it is read says
     * nothing of that.
     */
    public boolean falling(ServiceUnit unit) {
        UnitFacts facts = facts(unit.name());
        if (unit.subState().startsWith("auto-restart")) {
            // One that ends well and is started again after a pause does its work that way.
            return !facts.result().equals("success");
        }
        return unit.active() && facts.restarts() >= 3 && facts.since() != null && host.now() != null
                && Duration.between(facts.since(), host.now()).toMinutes() < 5;
    }

    /** By name, and nothing else: what anybody does with a hundred of anything is look for one of them by its name. */
    public List<ServiceUnit> of(Standing standing) {
        return units.stream().filter(unit -> unit.standing() == standing).sorted(BY_NAME).toList();
    }

    public int count(Standing standing) {
        return (int) units.stream().filter(unit -> unit.standing() == standing).count();
    }

    /** Those that took the longest to start with the server, the longest first. */
    public List<ServiceUnit> slowest(int most) {
        List<ServiceUnit> timed = new ArrayList<>(units.stream().filter(unit -> unit.startup() != null).toList());
        timed.sort(Comparator.comparing(ServiceUnit::startup, Comparator.<Duration>reverseOrder()).thenComparing(BY_NAME));
        return List.copyOf(timed.subList(0, Math.min(most, timed.size())));
    }
}
