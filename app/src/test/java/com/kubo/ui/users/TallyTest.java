package com.kubo.ui.users;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.model.users.UsersReport;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

/** The small charts of the users screen: a day, or an hour, for each bar. */
class TallyTest {

    /** It is 15:32 where this server is. */
    private static final UsersReport REPORT = UsersPreview.report(true);
    private static final Instant NOW = REPORT.now();

    @Test
    void theLastBarIsTodayWhereTheServerIs() {
        Tally tally = Tally.days(REPORT, Stream.of(NOW, NOW.minus(Duration.ofHours(1)), NOW.minus(Duration.ofHours(16)), NOW.minus(Duration
                .ofDays(13)), NOW.minus(Duration.ofDays(14)), NOW.plus(Duration.ofDays(2))), null);

        assertArrayEquals(new int[]{1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 2}, tally.values(), "yesterday evening is yesterday");
        assertEquals(0, tally.from());
        assertEquals(4, tally.sum(), "what is older is not counted, nor what a wrong clock wrote ahead");
    }

    @Test
    void theDaysBeforeTheLogStartsAreNotSaidToBeEmpty() {
        assertEquals(10, Tally.days(REPORT, Stream.of(NOW), NOW.minus(Duration.ofDays(3))).from());
        assertEquals(13, Tally.days(REPORT, Stream.of(NOW), NOW.minus(Duration.ofMinutes(5))).from());
        assertEquals(0, Tally.days(REPORT, Stream.of(NOW), NOW.minus(Duration.ofDays(40))).from());
    }

    @Test
    void aKeyIsCountedForItsAccountAlone() {
        String laptop = REPORT.account("alex").keys().get(0).fingerprint();
        assertEquals(1, Tally.key(REPORT, "root", laptop).sum());
        assertEquals(Tally.comings(REPORT, "alex").sum(), REPORT.account("alex").keys().stream().mapToInt(key -> Tally.key(REPORT, "alex", key
                .fingerprint()).sum()).sum());
        assertEquals(24, Tally.refused(REPORT).values().length);
    }
}
