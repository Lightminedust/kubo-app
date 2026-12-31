package com.kubo.model.tasks;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything one reading of the scheduled tasks says.
 *
 * @param now     the server's clock when it was read
 * @param zone    the time zone of the server: cron reads its schedules on its clock
 * @param login   the account this session signed in as
 * @param folders the folders whose scripts run every hour, day, week and month
 * @param found   what the server says of them, {@link Findings#NONE} until it has been asked
 * @param notes   what could not be read, and why
 */
public record TasksReport(Instant now, ZoneId zone, String login, Host host, List<CronSource> sources,
                          List<CronJob> cron, List<TimerTask> timers, List<Folder> folders, Findings found,
                          List<String> notes) {

    /**
     * What the server has for its tasks.
     *
     * @param debian whether its cron is Debian's: stricter with the files of /etc/cron.d, and deaf to what a crontab
     *               asks for with CRON_TZ and RANDOM_DELAY
     * @param keeps  whether what a task writes can go to the journal
     * @param mails  whether the server can send the mails cron writes
     * @param path   where cron looks for programs
     * @param homes  the home of each user it has
     */
    public record Host(Daemon daemon, boolean debian, boolean keeps, boolean mails, String path,
                       Map<String, String> homes) {

        public static final Host UNKNOWN = new Host(Daemon.UNKNOWN, true, false, false, "", Map.of());

        /** The same where what keeps the runs is Kubo itself, and what starts them is never stopped. */
        public Host kept() {
            return new Host(Daemon.RUNNING, false, true, false, path, homes);
        }

        public Host {
            path = path == null || path.isBlank() ? "/usr/bin:/bin" : path;
            homes = Map.copyOf(homes);
        }
    }

    public enum Daemon { RUNNING, STOPPED, ABSENT, UNKNOWN }

    /** Scripts that run one after the other when the folder does: {@code /etc/cron.daily}. */
    public record Folder(String period, String path, List<Script> scripts) {

        public Folder {
            scripts = List.copyOf(scripts);
        }
    }

    /**
     * @param runs       false when it is left out, for its name or because nobody may run it
     * @param executable whether it may be run
     * @param shipped    true when a package of the distribution brought it
     */
    public record Script(String name, boolean runs, boolean executable, boolean shipped) {
    }

    public static final TasksReport EMPTY = new TasksReport(Instant.EPOCH, ZoneOffset.UTC, "", Host.UNKNOWN, List.of(),
            List.of(), List.of(), List.of(), Findings.NONE, List.of());

    public TasksReport {
        Objects.requireNonNull(now, "now");
        zone = zone == null ? ZoneOffset.UTC : zone;
        login = login == null ? "" : login;
        host = host == null ? Host.UNKNOWN : host;
        sources = List.copyOf(sources);
        cron = List.copyOf(cron);
        timers = List.copyOf(timers);
        folders = List.copyOf(folders);
        found = found == null ? Findings.NONE : found;
        notes = List.copyOf(notes);
    }

    public TasksReport with(Findings findings) {
        return new TasksReport(now, zone, login, host, sources, cron, timers, folders, findings, notes);
    }

    /**
     * The clock the hours of a line are read on, its crontab setting these: the server's, unless it asks for another one.
     * Null when nobody here knows the one it asks for.
     */
    public ZoneId zone(Map<String, String> settings) {
        String asked = clock(settings);
        return asked.isEmpty() ? zone : ZoneId.getAvailableZoneIds().contains(asked) ? ZoneId.of(asked) : null;
    }

    /** The time zone a crontab asks for, as it writes it; empty when it asks for none, or in vain. */
    public String clock(Map<String, String> settings) {
        return host.debian() ? "" : settings.getOrDefault("CRON_TZ", "").replaceFirst("^:", "");
    }

    /** How long after its hour cron may start a line, when its crontab asks for its lines to be spread. */
    public Duration spread(Map<String, String> settings) {
        String asked = host.debian() ? "" : settings.getOrDefault("RANDOM_DELAY", "");
        return Duration.ofMinutes(asked.matches("\\d{1,4}") ? Integer.parseInt(asked) : 0);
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

    /** The folder a line runs, or null when it runs none. */
    public Folder folder(String command) {
        if (!command.contains("run-parts")) {
            return null;
        }
        return folders.stream().filter(folder -> command.matches(".*" + java.util.regex.Pattern.quote(folder.path())
                + "(?:[\\s);&|/].*)?")).findFirst().orElse(null);
    }
}
