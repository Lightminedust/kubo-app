package com.kubo.model.tasks;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A cron line whose runs are kept. Cron says when it starts a command, throws away what it writes when the server
 * sends no mail, and never says how it ended. Written this way, both go to the journal of the server, with nothing
 * installed: {@code systemd-cat} is part of systemd.
 *
 * <pre>systemd-cat -t cron-backup sh -c 'trap : TERM; echo start; "$SHELL" -c "$1"; echo "exit $?"' cron-backup '/opt/backup.sh'</pre>
 *
 * <p>The command is given whole, as one word, so that nothing in it, a comment, an {@code &}, an {@code exit}, can
 * meet what is around it, and so that it is found again as it was written. Asked to stop, the command does and what is
 * around it stays the time to say so.
 *
 * @param name    the name its runs have in the journal
 * @param command the command, as it was before
 */
public record Kept(String name, String command) {

    private static final String PREFIX = "cron-";
    /** What is said before and after it: read back in the journal, and in what is running. */
    public static final String AROUND = "echo start; \"$SHELL\" -c \"$1\"; echo \"exit $?\"";
    private static final String BODY = "trap : TERM; " + AROUND;
    /** What a command ends with when it was asked to stop. */
    public static final int STOPPED = 143;
    private static final Pattern WRITTEN = Pattern.compile("^systemd-cat -t (" + PREFIX + "[A-Za-z0-9_-]+) sh -c "
            + "'[^']*" + Pattern.quote(AROUND + "'") + " \\1 ('(?:[^']|'\\\\'')*')(.*)$");
    /** Debian's cron reads no more than this of a command, and takes the rest for another line. */
    public static final int LONGEST = 990;

    /** The line that keeps the runs of this command under this name. */
    public static String wrap(String name, String command) {
        String[] parts = split(command);
        return words(name, parts[0]) + parts[1];
    }

    /** What is run to keep what this command writes and how it ends, under this name. */
    public static String words(String name, String command) {
        return "systemd-cat -t " + name + " " + said(name, command);
    }

    /** The same with nothing to keep it: the one who listens hears when it starts and how it ends. */
    public static String said(String name, String command) {
        return "sh -c '" + BODY + "' " + name + " '" + command.replace("'", "'\\''") + "'";
    }

    /** The command inside a line that keeps its runs, or null when it is any other line. */
    public static Kept read(String written) {
        Matcher match = WRITTEN.matcher(written.strip());
        if (!match.matches()) {
            return null;
        }
        String quoted = match.group(2);
        return new Kept(match.group(1), quoted.substring(1, quoted.length() - 1).replace("'\\''", "'")
                + match.group(3).stripTrailing());
    }

    /** A name for the runs of a task, from its own. */
    public static String nameFor(String title) {
        String plain = java.text.Normalizer.normalize(title.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("\\.(?:sh|py|js|php|rb|pl)$", "").replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (plain.length() > 40) {
            plain = plain.substring(0, 40).replaceAll("-+$", "");
        }
        return PREFIX + (plain.isEmpty() ? "task" : plain);
    }

    /**
     * What cron runs, and what it gives it to read: a {@code %} ends the command, and the ones after it are the line
     * breaks of its input, unless a {@code \} is before it. The second part keeps its {@code %}.
     */
    static String[] split(String command) {
        for (int i = 0; i < command.length(); i++) {
            char at = command.charAt(i);
            if (at == '\\' && i + 1 < command.length() && command.charAt(i + 1) == '%') {
                i++;
            } else if (at == '%') {
                return new String[]{command.substring(0, i).stripTrailing(), command.substring(i)};
            }
        }
        return new String[]{command, ""};
    }
}
