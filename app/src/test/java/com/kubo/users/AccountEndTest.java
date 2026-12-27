package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.kubo.model.users.Account;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** An account ends with a day of UTC, whatever the clock of the server says. */
class AccountEndTest {

    private static final Account DEPLOY = new Account("deploy", 1001, "/home/deploy", "/bin/bash", true, false, Account.Password.SET, List.of(),
            true, "");

    private static UsersReport at(String now, int hours) {
        return new UsersReport(Instant.parse(now), ZoneOffset.ofHours(hours), "deploy", null, List.of(DEPLOY), SshdSettings.of(Map.of(), true, ""),
                List.of(), List.of(), true, "sudo", List.of(), true, "", List.of(), List.of(), Map.of(), List.of(), Map.of(), true, null);
    }

    @Test
    void inTheEveningInAmericaTheDayIsOverForAccountsAlready() {
        UsersReport evening = at("2026-12-26T01:00:00Z", -5);
        assertEquals(LocalDate.of(2026, 12, 26), evening.expiryDay());
        assertNotNull(Lockout.expiring(evening, DEPLOY, LocalDate.of(2026, 12, 26)), "Kubo's own account would be shut at once");
        assertNull(Lockout.expiring(evening, DEPLOY, LocalDate.of(2026, 12, 27)));
        assertEquals(LocalDate.of(2027, 1, 1), evening.lastDay(LocalDate.of(2027, 1, 3)), "it stops at seven in the evening of the 2nd");
    }

    @Test
    void afterMidnightInAsiaItIsStillTheDayBefore() {
        UsersReport night = at("2026-12-25T16:16:00Z", 8);
        assertEquals(LocalDate.of(2026, 12, 25), night.expiryDay());
        assertNull(Lockout.expiring(night, DEPLOY, LocalDate.of(2026, 12, 26)), "it still gets in for eight hours");
        assertEquals(LocalDate.of(2027, 1, 1), night.lastDay(LocalDate.of(2027, 1, 2)));
    }

    @Test
    void onAServerInUtcTheLastDayIsTheOneBefore() {
        UsersReport noon = at("2026-12-25T12:00:00Z", 0);
        assertEquals(LocalDate.of(2027, 1, 1), noon.lastDay(LocalDate.of(2027, 1, 2)));
    }
}
