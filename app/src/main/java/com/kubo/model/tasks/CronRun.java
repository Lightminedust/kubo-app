package com.kubo.model.tasks;

import java.time.Instant;

/** A cron run the log saw: who it ran as, the command as cron logged it, and when. */
public record CronRun(String user, String command, Instant at) {
}
