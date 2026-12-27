package com.kubo.model.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

/** The clock of a server, which is often not in the time zone of the person who looks at it. */
class LivesTest {

    private static final Instant NOW = Instant.parse("2026-12-02T14:30:00Z");
    private static final ZoneOffset HERE = ZoneId.systemDefault().getRules().getOffset(NOW);

    private static Lives heard(OffsetDateTime there) {
        return new Lives(Map.of(), there, NOW, null, Map.of(), "");
    }

    @Test
    void theClockGoesOnAfterItWasRead() {
        Lives lives = heard(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertEquals(LocalDateTime.of(2026, 12, 2, 14, 40), lives.clock(NOW.plus(Duration.ofMinutes(10))));
    }

    @Test
    void itIsSaidOnlyWhenItIsNotTheOneHere() {
        assertNull(heard(OffsetDateTime.ofInstant(NOW, HERE)).otherClock(NOW));
        assertNull(heard(OffsetDateTime.ofInstant(NOW.plusSeconds(20), HERE)).otherClock(NOW), "a few seconds are nothing");
        assertNull(Lives.NONE.otherClock(NOW), "nor is anything said before it was read");

        ZoneOffset away = ZoneOffset.ofTotalSeconds(HERE.getTotalSeconds() - 7200);
        assertEquals(LocalDateTime.ofInstant(NOW, away), heard(OffsetDateTime.ofInstant(NOW, away)).otherClock(NOW));
        assertEquals(LocalDateTime.ofInstant(NOW, HERE).minusMinutes(9),
                heard(OffsetDateTime.ofInstant(NOW.minus(Duration.ofMinutes(9)), HERE)).otherClock(NOW), "a clock that is late");
    }
}
