package com.kubo.model.tasks;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/**
 * Everything one reading of the scheduled tasks says.
 *
 * @param now      the server's clock when it was read
 * @param offset   the server's offset from UTC: cron reads its schedules on the server's clock
 * @param login    the account this session signed in as
 * @param runs     the cron runs found in the journal or the syslog
 * @param logFrom  the oldest run found, from which on a missing run means something; null without a log
 * @param logClosed true when the log was there but closed to this account
 * @param periodic the scripts of /etc/cron.hourly, daily, weekly and monthly, as "daily /etc/cron.daily/x"
 */
public record TasksReport(Instant now, ZoneOffset offset, String login, List<CronSource> sources, List<CronJob> cron,
                          List<TimerTask> timers, List<CronRun> runs, Instant logFrom, boolean logClosed,
                          List<String> periodic, List<String> notes) {

    public static final TasksReport EMPTY = new TasksReport(Instant.EPOCH, ZoneOffset.UTC, "", List.of(), List.of(),
            List.of(), List.of(), null, false, List.of(), List.of());

    public TasksReport {
        Objects.requireNonNull(now, "now");
        offset = offset == null ? ZoneOffset.UTC : offset;
        login = login == null ? "" : login;
        sources = List.copyOf(sources);
        cron = List.copyOf(cron);
        timers = List.copyOf(timers);
        runs = List.copyOf(runs);
        periodic = List.copyOf(periodic);
        notes = List.copyOf(notes);
    }

    /** The source with this kind and name, as read, or null. */
    public CronSource source(CronSource.Kind kind, String name) {
        for (CronSource source : sources) {
            if (source.kind() == kind && source.name().equals(name)) {
                return source;
            }
        }
        return null;
    }

    /** The scripts a run-parts line of this period runs, by file name. */
    public List<String> scripts(String period) {
        return periodic.stream().filter(line -> line.startsWith(period + " "))
                .map(line -> line.substring(line.lastIndexOf('/') + 1)).toList();
    }
}
