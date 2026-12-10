package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Task;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a task says of itself, in the language chosen: when it runs, how it has been going, how long until it does. */
public final class TaskWords {

    /** Cron files the packages of a distribution bring. */
    private static final Set<String> SYSTEM_FILES = Set.of("crontab", "anacron", "e2scrub_all", "sysstat", "php",
            "mdadm", "popularity-contest", "debian-security-support", "zfsutils-linux", "update-notifier", "ntpsec",
            "0hourly", "raid-check", "unattended-upgrades");
    /** Timers the same packages bring, past the ones named like a system service. */
    private static final Set<String> SYSTEM_TIMERS = Set.of("exim4-base", "phpsessionclean", "motd-news",
            "update-notifier-download", "update-notifier-motd", "ua-timer", "ntpsec-rotate-stats", "fwupd-refresh",
            "sysstat-collect", "sysstat-summary", "sysstat-rotate", "xfs_scrub_all", "mdcheck_start",
            "mdcheck_continue", "mdmonitor-oneshot", "dnf-makecache", "unbound-anchor", "raid-check", "plocate-updatedb",
            "updatedb", "mlocate");

    private static final Pattern EVERY = Pattern.compile("every (\\d+) (minutes|hours)(?: at :(\\d\\d))?");
    private static final Pattern DAYS = Pattern.compile("((?:(?:mon|tues|wednes|thurs|fri|satur|sun)days(?:, )?)+) at (.+)");
    private static final Pattern MONTHLY = Pattern.compile("the (\\d+)(?:st|nd|rd|th) of every month at (.+)");
    private static final Pattern STEP = Pattern.compile("[\\d]+-[\\d]+/(\\d+) \\* \\* \\* \\*");
    private static final Pattern WEEKDAY = Pattern.compile("(Mon|Tue|Wed|Thu|Fri|Sat|Sun) \\*-\\*-\\* (\\d{1,2}):(\\d{2})(?::\\d{2})?");

    private TaskWords() {
    }

    /** When it runs. An expression nobody says in words stays the expression. */
    static String when(Task task) {
        return when(task.when());
    }

    public static String when(String words) {
        Matcher match = EVERY.matcher(words);
        if (match.matches()) {
            String count = match.group(1);
            return match.group(2).equals("minutes") ? t("every {0} minutes", count)
                    : match.group(3) == null || match.group(3).equals("00") ? t("every {0} hours", count)
                    : t("every {0} hours at :{1}", count, match.group(3));
        }
        if (words.startsWith("every hour at :")) {
            return t("every hour at :{0}", words.substring("every hour at :".length()));
        }
        if (words.startsWith("every day at ")) {
            return t("every day at {0}", words.substring("every day at ".length()));
        }
        match = DAYS.matcher(words);
        if (match.matches()) {
            List<String> days = new ArrayList<>();
            for (String day : match.group(1).split(", ")) {
                days.add(t(day));
            }
            return t("{0} at {1}", String.join(", ", days), match.group(2));
        }
        match = MONTHLY.matcher(words);
        if (match.matches()) {
            String day = match.group(1);
            return t("the {0} of every month at {1}", Words.french() ? day.equals("1") ? "1er" : day
                    : words.substring(4, words.indexOf(" of")), match.group(2));
        }
        match = STEP.matcher(words);
        if (match.matches()) {
            return t("every {0} minutes", match.group(1));
        }
        match = WEEKDAY.matcher(words);
        if (match.matches()) {
            String hour = match.group(2);
            return t("{0} at {1}", t(switch (match.group(1)) {
                case "Mon" -> "mondays";
                case "Tue" -> "tuesdays";
                case "Wed" -> "wednesdays";
                case "Thu" -> "thursdays";
                case "Fri" -> "fridays";
                case "Sat" -> "saturdays";
                default -> "sundays";
            }), (hour.length() == 1 ? "0" : "") + hour + ":" + match.group(3));
        }
        return switch (words) {
            case "every minute", "every hour", "at every boot", "no schedule read" -> t(words);
            default -> words;
        };
    }

    static String state(Task.State state) {
        return switch (state) {
            case FAILED -> Words.context("task", "failed");
            case MISSED -> t("not seen running");
            case RUNNING -> Words.context("task", "running");
            case OK -> Words.context("task", "ran");
            case UNCHECKED -> t("not checked");
            case OFF -> Words.context("task", "off");
        };
    }

    /** How long: 9 h 12, 2 d 4 h, 40 s. */
    static String left(Duration duration) {
        long seconds = Math.max(0, duration.getSeconds());
        if (seconds < 60) {
            return seconds + " s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + " min";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return hours + " h " + String.format(Locale.ROOT, "%02d", minutes % 60);
        }
        return hours / 24 + " " + t("d") + " " + hours % 24 + " h";
    }

    static String in(Duration duration) {
        return t("in {0}", left(duration));
    }

    static String ago(Duration duration) {
        return t("{0} ago", left(duration));
    }

    /** True for what the system brought for itself: it is kept out of the way until asked for. */
    static boolean system(Task task) {
        if (task.kind() == Task.Kind.TIMER) {
            String name = task.timer().shortName();
            return ServiceKind.of(name) == ServiceKind.SYSTEM || SYSTEM_TIMERS.contains(name);
        }
        CronSource source = task.cron().source();
        return source.kind() == CronSource.Kind.FILE
                && SYSTEM_FILES.contains(source.name().substring(source.name().lastIndexOf('/') + 1));
    }
}
