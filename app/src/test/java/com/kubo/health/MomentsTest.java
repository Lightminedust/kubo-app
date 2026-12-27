package com.kubo.health;

import com.kubo.model.users.Login;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What happened lately, from what the screens read. */
class MomentsTest {

    private static Login login(String user, String from, int at, boolean ok) {
        return new Login(user, from, Instant.ofEpochSecond(at), ok, "publickey", "");
    }

    @Test
    void whoCameFromSomewhereElseIsToldOnce() {
        UsersReport report = new UsersReport(Instant.ofEpochSecond(1000), ZoneOffset.UTC, "nell", null, List.of(), SshdSettings.UNKNOWN,
                List.of(login("nell", "203.0.113.5", 990, true), login("nell", "203.0.113.5", 500, true),
                        login("deploy", "198.51.100.24", 400, true), login("deploy", "198.51.100.24", 700, true),
                        login("nell", "198.51.100.9", 300, true), login("root", "192.0.2.1", 800, false)), List.of(), true, "sudo", List.of());
        List<Moment> all = Moments.of(report);
        assertEquals(List.of("deploy signed in from 198.51.100.24", "nell signed in from 198.51.100.9"),
                all.stream().map(one -> one.said() + " " + one.why()).toList());
        assertEquals(Instant.ofEpochSecond(700), all.get(0).at());
        assertEquals("198.51.100.24", all.get(0).from());
    }
}
