package com.kubo.services;

import com.kubo.model.services.Host;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What each service took of the processor at each reading. systemd counts how long processors worked for it since it
 * started: what it takes is told from two readings, never from one.
 */
public final class ServiceHistory {

    /** How many readings are kept. */
    private static final int KEPT = 90;
    /** Closer than this, two readings say nothing: one of them took as long. */
    private static final long LEAST = 900;

    private final Map<String, Deque<Double>> cores = new HashMap<>();
    private ServicesReport last;
    private double busy = -1;

    /** @return false when it came too soon after the one before to say anything */
    public boolean add(ServicesReport report) {
        Host now = report.host();
        Host then = last == null ? Host.UNKNOWN : last.host();
        boolean same = then.up() > 0 && now.up() > then.up() && now.boot().equals(then.boot());
        if (same && now.up() - then.up() < LEAST) {
            return false;
        }
        if (same) {
            double millis = now.up() - then.up();
            busy = now.all() > then.all() ? Math.max(0, now.busy() - then.busy()) / (double) (now.all() - then.all()) : -1;
            for (ServiceUnit unit : report.units()) {
                Duration before = last.facts(unit.name()).worked();
                UnitFacts facts = report.facts(unit.name());
                Duration after = facts.worked();
                if (after == null || !unit.active()) {
                    cores.remove(unit.name());
                    continue;
                }
                // Started again since: what it is counted from is its last start.
                boolean again = before == null || after.compareTo(before) < 0;
                Deque<Double> past = cores.computeIfAbsent(unit.name(), any -> new ArrayDeque<>());
                past.addLast((after.toNanos() - (again ? 0 : before.toNanos())) / 1e6 / millis);
                while (past.size() > KEPT) {
                    past.removeFirst();
                }
            }
        } else if (last != null) {
            cores.clear();
            busy = -1;
        }
        last = report;
        return true;
    }

    /** How busy the processors of the server are, from 0 to 1; -1 before the second reading. */
    public double busy() {
        return busy;
    }

    /** How many processors it takes now, -1 when that is not known. */
    public double cores(String unit) {
        Deque<Double> past = cores.get(unit);
        return past == null || past.isEmpty() ? -1 : past.peekLast();
    }

    /** The same at each reading, in percent of one processor, the last at the end. */
    public double[] past(String unit) {
        return List.copyOf(cores.getOrDefault(unit, new ArrayDeque<>())).stream().mapToDouble(one -> one * 100).toArray();
    }
}
