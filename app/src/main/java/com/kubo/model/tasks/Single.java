package com.kubo.model.tasks;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A command that never runs twice at once: started while the one before still goes, it gives up and says so by its code.
 * {@code flock} is part of every Linux Kubo knows.
 *
 * <pre>flock -n -E 75 /tmp/cron-backup.lock -c '/opt/backup.sh'</pre>
 *
 * @param name    the name of its lock
 * @param command the command, as it was before
 */
public record Single(String name, String command) {

    /** What it ends with when it gives up: "try again later", in the words of sysexits. */
    public static final int GAVE_UP = 75;
    private static final Pattern WRITTEN = Pattern.compile("^flock -n -E " + GAVE_UP
            + " /tmp/(cron-[A-Za-z0-9_-]+)\\.lock -c ('(?:[^']|'\\\\'')*')(.*)$");

    public static String wrap(String name, String command) {
        String[] parts = Kept.split(command);
        return "flock -n -E " + GAVE_UP + " /tmp/" + name + ".lock -c '" + parts[0].replace("'", "'\\''") + "'" + parts[1];
    }

    /** The command inside, or null when it is any other. */
    public static Single read(String command) {
        Matcher match = WRITTEN.matcher(command.strip());
        if (!match.matches()) {
            return null;
        }
        String quoted = match.group(2);
        return new Single(match.group(1), quoted.substring(1, quoted.length() - 1).replace("'\\''", "'")
                + match.group(3).stripTrailing());
    }

    /** The command itself, whether it is held by a lock of Kubo or not. */
    public static String bare(String command) {
        Single single = read(command);
        return single == null ? command : single.command();
    }
}
