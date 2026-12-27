package com.kubo.model.tasks;

import java.util.Map;
import java.util.Objects;

/**
 * One line of a crontab or of a system cron file.
 *
 * @param line     the line's index in its source, so it can be changed in place
 * @param user     the user it runs as
 * @param schedule the schedule as written: five fields or a shortcut
 * @param command  what it runs, without what keeps its runs
 * @param title    the comment written just above it, when there is one, or a name taken from the command
 * @param off      true when Kubo turned it off: the line is kept, behind {@link #OFF}
 * @param kept     the name its runs have in the journal, empty when they are not kept, see {@link Kept}
 * @param env      what the lines above it set for it: PATH, SHELL, MAILTO
 */
public record CronJob(CronSource source, int line, String user, String schedule, String command, String title,
                      boolean off, String kept, Map<String, String> env) {

    /** What Kubo writes in front of a line it turns off, so it can tell its own from any other comment. */
    public static final String OFF = "#kubo-off ";

    public CronJob {
        Objects.requireNonNull(source, "source");
        user = user == null ? "" : user;
        schedule = schedule == null ? "" : schedule;
        command = command == null ? "" : command;
        title = title == null ? "" : title;
        kept = kept == null ? "" : kept;
        env = env == null ? Map.of() : Map.copyOf(env);
    }

    /** A line as it is written: what keeps its runs is taken off what it runs. */
    public CronJob(CronSource source, int line, String user, String schedule, String written, String title, boolean off) {
        this(source, line, user, schedule, bare(written), title, off, name(written), Map.of());
    }

    private static String bare(String written) {
        Kept kept = Kept.read(written == null ? "" : written);
        return kept == null ? written : kept.command();
    }

    private static String name(String written) {
        Kept kept = Kept.read(written == null ? "" : written);
        return kept == null ? "" : kept.name();
    }

    public CronJob with(Map<String, String> settings) {
        return new CronJob(source, line, user, schedule, command, title, off, kept, settings);
    }

    /** The same line, of the source with its name among these. */
    public CronJob in(java.util.List<CronSource> sources) {
        CronSource same = sources.stream().filter(one -> one.kind() == source.kind() && one.name().equals(source.name()))
                .findFirst().orElse(source);
        return new CronJob(same, line, user, schedule, command, title, off, kept, env);
    }

    public boolean isKept() {
        return !kept.isEmpty();
    }

    /** What the line has after its schedule. */
    public String written() {
        return isKept() ? Kept.wrap(kept, command) : command;
    }

    /** The same as cron writes it in its log. */
    public String logged() {
        return Kept.split(written())[0].replace("\\%", "%").strip();
    }

    /** What is run: without what a {@code %} gives it to read. */
    public String shell() {
        return Kept.split(command)[0].replace("\\%", "%").strip();
    }

    /** What it is given to read, empty for most. */
    public String input() {
        String given = Kept.split(command)[1];
        if (given.isEmpty()) {
            return "";
        }
        return given.substring(1).replace("\\%", "\0").replace('%', '\n').replace('\0', '%') + "\n";
    }

    /** Stable across readings while the line is the same, its runs kept or not. */
    public String key() {
        return "cron:" + source.kind() + ":" + source.name() + ":" + schedule + ":" + command;
    }

    /** The schedule, or null when cron would not take it. */
    public CronSchedule parsedSchedule() {
        return CronSchedule.read(schedule);
    }
}
