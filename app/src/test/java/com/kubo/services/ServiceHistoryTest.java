package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.Host;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** What a service takes of the processor, told from two readings. */
class ServiceHistoryTest {

    private static ServicesReport read(String boot, long up, long worked, long busy, long all) {
        ServiceUnit unit = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running");
        return new ServicesReport(List.of(unit), Map.of(unit.name(), new UnitFacts(Map.of("CPUUsageNSec", String.valueOf(worked)))),
                Map.of(), List.of(), null, new Host(Instant.EPOCH, ZoneOffset.UTC, boot, 4, 0, 0, 1, up, busy, all), List.of());
    }

    @Test
    void oneReadingSaysNothing() {
        ServiceHistory history = new ServiceHistory();
        assertTrue(history.add(read("b1", 100_000, 5_000_000_000L, 100, 1000)));
        assertEquals(-1, history.cores("shop-api.service"));
        assertEquals(-1, history.busy());
    }

    @Test
    void twoReadingsSayWhatItTookBetweenThem() {
        ServiceHistory history = new ServiceHistory();
        history.add(read("b1", 100_000, 5_000_000_000L, 100, 1000));
        history.add(read("b1", 110_000, 20_000_000_000L, 400, 1400));
        assertEquals(1.5, history.cores("shop-api.service"), 1e-9, "a core and a half");
        assertEquals(0.75, history.busy(), 1e-9);
        assertArrayEquals(new double[]{150}, history.past("shop-api.service"), 1e-9);
    }

    @Test
    void startedAgainItIsCountedFromThere() {
        ServiceHistory history = new ServiceHistory();
        history.add(read("b1", 100_000, 50_000_000_000L, 100, 1000));
        history.add(read("b1", 110_000, 1_000_000_000L, 400, 1400));
        assertEquals(0.1, history.cores("shop-api.service"), 1e-9);
    }

    @Test
    void readingsTooCloseAreLeftOutAndAnotherStartBeginsAgain() {
        ServiceHistory history = new ServiceHistory();
        history.add(read("b1", 100_000, 5_000_000_000L, 100, 1000));
        assertFalse(history.add(read("b1", 100_400, 5_300_000_000L, 110, 1010)));
        history.add(read("b1", 110_000, 20_000_000_000L, 400, 1400));
        history.add(read("b2", 9_000, 1_000_000_000L, 40, 140));
        assertEquals(-1, history.cores("shop-api.service"));
        assertEquals(-1, history.busy());
    }
}
