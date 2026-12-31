package com.kubo.here.system;

import com.kubo.here.sh.Call;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * A session somebody opened, or tried to.
 *
 * @param at    when, in seconds since 1970
 * @param until when it ended, or 0 while it lasts
 * @param on    the seat it was opened at
 * @param from  the computer it came from, or empty for this one
 */
public record Came(String who, long at, long until, String on, String from) {

    private static final DateTimeFormatter LAST = DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss uuuu", Locale.ENGLISH).withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter WHO = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    /** How many the caller of {@code last} wants. */
    public static int most(Call call) {
        for (int i = 0; i + 1 < call.args().size(); i++) {
            if (call.args().get(i).equals("-n") && call.args().get(i + 1).matches("\\d{1,9}")) {
                return Integer.parseInt(call.args().get(i + 1));
            }
        }
        return Integer.MAX_VALUE;
    }

    /** As {@code last -F} tells them, or {@code lastb} those who were refused. */
    public static int last(Call call, List<Came> all, boolean refused) throws IOException {
        for (Came one : all.subList(0, Math.min(all.size(), most(call)))) {
            call.line(String.format("%-12s %-12s %-16s %s", one.who(), one.on(), one.from(), LAST.format(Instant.ofEpochSecond(one.at()))
                    + (refused ? "" : one.until() == 0 ? "   still logged in" : " - " + LAST.format(Instant.ofEpochSecond(one.until())))));
        }
        return 0;
    }

    /** As {@code who} tells those who are there. */
    public static int who(Call call, List<Came> all) throws IOException {
        for (Came one : all) {
            if (one.until() == 0) {
                call.line(String.format("%-12s %-12s %s", one.who(), one.on(), WHO.format(Instant.ofEpochSecond(one.at()))) + (one.from().isEmpty() ? "" : " (" + one.from() + ")"));
            }
        }
        return 0;
    }
}
