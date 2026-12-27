package com.kubo.model.tasks;

import java.time.Instant;

/**
 * One run cron logged.
 *
 * @param command as cron logs it: without what a {@code %} gives it to read, nor the {@code \} before one
 * @param end     when it ended, null when the log does not tell which end is its own
 * @param pid     the process it started as, 0 when that is not known
 */
public record CronRun(String user, String command, Instant at, Instant end, int pid) {

    public CronRun(String user, String command, Instant at) {
        this(user, command, at, null, 0);
    }
}
