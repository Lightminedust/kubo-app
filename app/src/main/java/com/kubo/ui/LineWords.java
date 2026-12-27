package com.kubo.ui;

import com.kubo.connection.ssh.LineState;

import java.time.Duration;
import java.time.Instant;

import static com.kubo.i18n.Words.t;

/** Where the line to a server stands, in the few words every screen says it with. */
public final class LineWords {

    /** What it is now, with how long it has been so; empty while it answers. */
    public static String of(LineState state, Instant now) {
        if (state == null) {
            return "";
        }
        return switch (state.stage()) {
            case UP -> "";
            case QUIET -> t("no answer for {0}", length(Duration.between(state.since(), now)));
            case CUT -> t("line cut for {0}", length(Duration.between(state.since(), now)));
            case LOST -> t("connection lost");
        };
    }

    /** What is being done about it: opened again now, or in how long; empty when nothing is. */
    public static String next(LineState state, Instant now) {
        if (state == null || state.stage() != LineState.Stage.CUT) {
            return "";
        }
        if (state.next() == null) {
            return t("opening it again");
        }
        return t("next try in {0} s", left(state, now));
    }

    /** The seconds left before the next try, one at least. */
    public static long left(LineState state, Instant now) {
        return Math.max(1, (Duration.between(now, state.next()).toMillis() + 999) / 1000);
    }

    /** A length of time in its largest unit, or its two largest from an hour on. */
    public static String length(Duration span) {
        long seconds = Math.max(0, span.toSeconds());
        if (seconds < 60) {
            return seconds + " s";
        }
        if (seconds < 3600) {
            return seconds / 60 + " min";
        }
        return seconds / 3600 + " h " + String.format("%02d", (seconds % 3600) / 60);
    }

    private LineWords() {
    }
}
