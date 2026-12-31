package com.kubo.ui.home;

import com.kubo.model.server.ServerMetrics;

import java.time.Duration;
import java.time.Instant;

/** Whether the machine has been at its limit for a while, from its figures as they come: for a moment it may be, that is what it is for. */
final class Strain {

    private static final double HIGH = 95;
    /** Once it was that high, it is over only under that. */
    private static final double EASED = 88;
    private static final Duration LONG = Duration.ofMinutes(1);
    /** Nobody read them for longer than that: what it did in between is not known. */
    private static final Duration GAP = Duration.ofSeconds(30);

    private Instant since;
    private Instant last;
    private double processor;
    private double memory;

    void read(ServerMetrics now) {
        Instant at = now.timestamp();
        if (at.equals(last)) {
            return;
        }
        if (last == null || Duration.between(last, at).compareTo(GAP) > 0) {
            since = null;
            memory = 0;
        }
        last = at;
        processor = now.cpuPercent();
        since = processor >= HIGH ? since == null ? at : since : processor < EASED ? null : since;
        double held = now.memory().usagePercentage();
        memory = held >= HIGH || memory > 0 && held >= EASED + 4 ? held : 0;
    }

    /** How long the processors have had no rest, null when they have. */
    Duration busy() {
        Duration its = since == null ? Duration.ZERO : Duration.between(since, last);
        return its.compareTo(LONG) < 0 ? null : its;
    }

    /** In percent, as they were last read. */
    double processor() {
        return processor;
    }

    /** How full it is in percent, 0 while there is room. */
    double memory() {
        return memory;
    }
}
