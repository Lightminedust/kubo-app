package com.kubo.ui.users;

import com.kubo.model.users.Login;
import com.kubo.model.users.RootAct;
import com.kubo.model.users.UsersReport;

import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

/**
 * How often something came, on each day of the two weeks the logs are read for, or in each hour of the last day. The last one is
 * now.
 *
 * @param from the first of them that was read: a log with too much in it is not read to its beginning
 */
record Tally(int[] values, int from) {

    private static final int DAYS = 14;
    private static final int HOURS = 24;

    int sum() {
        int sum = 0;
        for (int value : values) {
            sum += value;
        }
        return sum;
    }

    /** @param since from when it was read, null for all of the two weeks */
    static Tally days(UsersReport report, Stream<Instant> all, Instant since) {
        long today = day(report, report.now());
        int[] values = new int[DAYS];
        all.forEach(at -> {
            long ago = today - day(report, at);
            if (ago >= 0 && ago < DAYS) {
                values[(int) (DAYS - 1 - ago)]++;
            }
        });
        return new Tally(values, since == null ? 0 : (int) Math.max(0, Math.min(DAYS - 1, DAYS - 1 - (today - day(report, since)))));
    }

    private static long day(UsersReport report, Instant at) {
        return at.atOffset(report.offset()).toLocalDate().toEpochDay();
    }

    private static Tally hours(UsersReport report, Stream<Instant> all, Instant since) {
        int[] values = new int[HOURS];
        all.forEach(at -> {
            long ago = Duration.between(at, report.now()).toHours();
            if (ago >= 0 && ago < HOURS) {
                values[(int) (HOURS - 1 - ago)]++;
            }
        });
        return new Tally(values, since == null ? 0 : (int) Math.max(0, HOURS - 1 - Duration.between(since, report.now()).toHours()));
    }

    /** How often somebody came in as this account. */
    static Tally comings(UsersReport report, String account) {
        return days(report, report.logins().stream().filter(one -> one.ok() && one.user().equals(account)).map(Login::at), report.comings()
                .since());
    }

    /** How often a key of this account let somebody in. */
    static Tally key(UsersReport report, String account, String fingerprint) {
        return days(report, report.logins().stream().filter(one -> one.ok() && one.user().equals(account) && one.key().equals(fingerprint)).map(
                Login::at), report.comings().since());
    }

    /** How often root was asked for something, what Kubo asked for left out. */
    static Tally acts(UsersReport report, Stream<RootAct> acts) {
        return days(report, acts.filter(one -> !one.kubo()).map(RootAct::at), report.comings().actsSince());
    }

    /** How often somebody was refused, hour by hour. */
    static Tally refused(UsersReport report) {
        return hours(report, report.failures().stream().map(Login::at), report.comings().since());
    }
}
