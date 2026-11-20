package com.kubo.model.tasks;

import java.util.Objects;

/**
 * One line of a crontab or of a system cron file.
 *
 * @param line     the line's index in its source, so it can be changed in place
 * @param user     the user it runs as
 * @param schedule the schedule as written: five fields or a shortcut
 * @param title    the comment written just above it, when there is one, or a name taken from the command
 * @param off      true when Kubo turned it off: the line is kept, behind {@link #OFF}
 */
public record CronJob(CronSource source, int line, String user, String schedule, String command, String title,
                      boolean off) {

    /** What Kubo writes in front of a line it turns off, so it can tell its own from any other comment. */
    public static final String OFF = "#kubo-off ";

    public CronJob {
        Objects.requireNonNull(source, "source");
        user = user == null ? "" : user;
        schedule = schedule == null ? "" : schedule;
        command = command == null ? "" : command;
        title = title == null ? "" : title;
    }

    /** Stable across readings while the line is the same. */
    public String key() {
        return "cron:" + source.kind() + ":" + source.name() + ":" + schedule + ":" + command;
    }

    /** The schedule, or null when cron would not take it. */
    public CronSchedule parsedSchedule() {
        try {
            return CronSchedule.parse(schedule);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * True when the command holds a {@code %} cron would turn into a line break. Running such a line by hand
     * would not do what cron does, so Kubo does not offer it.
     */
    public boolean usesPercent() {
        return command.replace("\\%", "").contains("%");
    }
}
