package com.kubo.model.apps;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * What the journals of PM2 and supervisor say of every application, and what decides which come back with the server.
 *
 * @param lives      by the key of each application
 * @param now        the time on the server when it was asked, null while it was not read
 * @param heard      the time on this computer then
 * @param booted     when the server last started, null when it does not say
 * @param auto       for each program of supervisor, by its name, whether it is started by itself
 * @param supervisor whether supervisor starts with the server: "enabled", "disabled", empty when not known
 */
public record Lives(Map<String, AppLife> lives, OffsetDateTime now, Instant heard, LocalDateTime booted,
                    Map<String, Boolean> auto, String supervisor) {

    public static final Lives NONE = new Lives(Map.of(), null, null, null, Map.of(), "");

    public Lives {
        lives = Map.copyOf(lives);
        auto = Map.copyOf(auto);
        supervisor = supervisor == null ? "" : supervisor;
    }

    /** What happened to one application; nothing when its journal is silent about it. */
    public AppLife of(App app) {
        return app == null ? AppLife.NONE : lives.getOrDefault(app.key(), AppLife.NONE);
    }

    /** Whether it falls again and again: its manager says it runs, or that it is about to. */
    public boolean falling(App app, Instant at) {
        return app != null && app.state() != App.State.FAILED && app.state() != App.State.STOPPED && of(app).falling(clock(at));
    }

    /** What the clock of the server says at this moment of this computer, which may not have the same. */
    public LocalDateTime clock(Instant at) {
        return now == null || heard == null ? LocalDateTime.ofInstant(at, ZoneId.systemDefault())
                : LocalDateTime.ofInstant(now.toInstant().plusMillis(at.toEpochMilli() - heard.toEpochMilli()), now.getOffset());
    }

    /** The same when it is not what the clock here says, null when the two agree to the minute. */
    public LocalDateTime otherClock(Instant at) {
        LocalDateTime there = clock(at);
        return Math.abs(ChronoUnit.SECONDS.between(LocalDateTime.ofInstant(at, ZoneId.systemDefault()), there)) < 60 ? null
                : there;
    }

    /** What the clock of the server says for a moment it gave itself. */
    public LocalDateTime local(Instant given) {
        return LocalDateTime.ofInstant(given, now == null ? ZoneId.systemDefault() : now.getOffset());
    }
}
