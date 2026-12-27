package com.kubo.model.tasks;

import java.time.Duration;
import java.time.Instant;

/**
 * One time a task ran, or should have.
 *
 * @param at     when it started, or was due
 * @param end    when it ended, null when nobody said
 * @param code   what it exited with, -1 when that is not known
 * @param how    the word systemd has for a bad end: exit-code, timeout, oom-kill, signal
 * @param reason the last thing it wrote before it ended badly, empty when nothing was kept
 * @param log    where what it wrote is found again, see {@link com.kubo.tasks.TaskCommands#output}; empty when it is not
 */
public record Run(Instant at, Instant end, Result result, int code, String how, String reason, String log) {

    public enum Result {
        OK,
        FAILED,
        /** It started and never said how it ended, and it is not running any more: killed, or the machine went off. */
        CUT,
        RUNNING,
        /** Somebody stopped it before its end. */
        STOPPED,
        /** It started while the one before still ran, and gave up, as it was asked to: see {@link Single}. */
        SKIPPED,
        /** All that cron says: it was started. How it went is known to nobody. */
        STARTED,
        /** It was due and nothing shows it ran. */
        MISSED,
        /** It was due while the machine was off. */
        ASLEEP
    }

    public Run {
        how = how == null ? "" : how;
        reason = reason == null ? "" : reason;
        log = log == null ? "" : log;
    }

    /** All that cron logs of it, and when it ended when that could be told. */
    public static Run started(Instant at, Instant end) {
        return new Run(at, end, Result.STARTED, -1, "", "", "");
    }

    public static Run due(Instant at, boolean machineOff) {
        return new Run(at, null, machineOff ? Result.ASLEEP : Result.MISSED, -1, "", "", "");
    }

    public Duration took() {
        return end == null ? null : Duration.between(at, end);
    }

    /** Whether it really started. */
    public boolean ran() {
        return result != Result.MISSED && result != Result.ASLEEP && result != Result.SKIPPED;
    }

    public boolean bad() {
        return result == Result.FAILED || result == Result.CUT || result == Result.MISSED || result == Result.ASLEEP;
    }

    /** The same, still going. */
    Run going() {
        return new Run(at, null, Result.RUNNING, -1, "", "", log);
    }

    /** The same, which did nothing because the one before was still at it. */
    Run skipped() {
        return new Run(at, end, Result.SKIPPED, code, "", "", log);
    }

    /** The same, which ended without a word. */
    Run cut() {
        return new Run(at, null, Result.CUT, -1, how, reason, log);
    }
}
