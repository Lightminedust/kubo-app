package com.kubo.services;

import com.kubo.command.Script;
import com.kubo.files.ShellQuote;
import com.kubo.model.services.Action;
import com.kubo.model.services.Resource;
import com.kubo.model.services.Signal;

/**
 * What Kubo asks systemd to do, and the reading of a journal; the rest is read by {@link ServiceReading}.
 *
 * <p>Every command is a fixed template, and every one is prefixed with {@code LC_ALL=C}: systemd translates
 * part of its output, and a server set to another language would otherwise be read wrong rather than not at
 * all.
 */
public final class ServiceCommands {

    private static final String JOURNAL = Script.of(ServiceCommands.class, "journal.sh");

    private ServiceCommands() {
    }

    /**
     * The last lines of one unit's journal, from its newest files first. Reading it needs no root on most servers, and
     * where it does journalctl says so; Kubo does not quietly elevate a reading.
     *
     * @param since   only what was written since then, in seconds; 0 for all of it
     * @param until   only what was written before then, in seconds; 0 for up to now
     * @param seconds how long it may go further back
     */
    static String journal(String unit, int lines, long since, long until, int seconds) {
        return "set -- " + ShellQuote.quote(unit) + " " + most(lines) + " " + since + " " + until + " " + seconds + "\n" + JOURNAL;
    }

    /** The command that says the same to somebody who reads Kubo's log. */
    static String journalSaid(String unit, int lines, long since, long until) {
        return "LC_ALL=C journalctl --unit " + ShellQuote.quote(unit) + " --lines " + most(lines) + " --output=short-iso"
                + (since == 0 ? "" : " --since @" + since) + (until == 0 ? "" : " --until @" + until);
    }

    private static int most(int lines) {
        return Math.max(1, Math.min(lines, 2000));
    }

    /**
     * One of the verbs, on one unit. The verb comes from {@link Action}, so it is a fixed string and never
     * anything a user typed; only the unit name is a value, and it is quoted.
     */
    public static String act(Action action, String unit) {
        return "LC_ALL=C systemctl " + action.verb() + " " + ShellQuote.quote(unit);
    }

    /** What the server answers when the settings are wrong and the service was left as it is. */
    static final int WRONG = 97;

    /**
     * The same, with what has to be done before: its files are read again when they were written since, what is remembered of
     * its falls is cleared for it to be started, and its program looks at its settings first: when it finds them wrong, the
     * service is left as it is.
     *
     * @param check what {@link ServiceSettings#check} gives, null to go without
     */
    static String act(Action action, String unit, boolean stale, boolean failed, String check) {
        return (check == null ? "" : "said=$( ( " + check + " ) 2>&1 ); case $? in 0|12[4-7]) ;; *) printf '%s\\n' \"$said\" >&2; exit "
                + WRONG + " ;; esac\n") + said(action, unit, stale, failed);
    }

    /** What of it is worth reading in Kubo's own log. */
    static String said(Action action, String unit, boolean stale, boolean failed) {
        return (stale ? DAEMON_RELOAD + " && " : "") + (failed ? "{ LC_ALL=C systemctl reset-failed " + ShellQuote.quote(unit)
                + " 2>/dev/null; " + act(action, unit) + "; }" : act(action, unit));
    }

    /**
     * The shape of a unit name, with the backslash systemd writes a dash of its own with. Anything else never reaches a
     * path or a command.
     */
    private static final java.util.regex.Pattern UNIT_NAME =
            java.util.regex.Pattern.compile("^[A-Za-z0-9:_.@\\\\\\-]{1,255}\\.service$");

    /**
     * Checks a name is one systemd could have given.
     *
     * <p>Every name Kubo uses comes from systemd's own listing, so this should never fire. It is here because
     * the next few commands build a path out of it, and a path built out of something unchecked is exactly
     * the kind of thing that turns out to matter later.
     *
     * @throws IllegalArgumentException when the name is not the shape of a unit name
     */
    public static String checked(String unit) {
        if (unit == null || !UNIT_NAME.matcher(unit).matches()) {
            throw new IllegalArgumentException("Not the name of a service unit: " + unit);
        }
        return unit;
    }

    /** Where a service Kubo creates is written. */
    public static String unitPath(String unit) {
        return "/etc/systemd/system/" + checked(unit);
    }

    /**
     * Writes a new unit from whatever arrives on standard input, and refuses to write over one that is
     * already there.
     *
     * <p>The guard is in the command, not only in the screen: {@code cat >} truncates whatever it opens, and
     * a screen that checked a moment earlier is not the same thing as a check that cannot be raced.
     */
    public static String createUnit(String unit) {
        String path = ShellQuote.quote(unitPath(unit));
        return "test ! -e " + path + " && cat > " + path + " && chmod 0644 " + path;
    }

    /** Whether a unit of that name is already on the machine, wherever it came from. */
    public static String unitExists(String unit) {
        return "test -e " + ShellQuote.quote(unitPath(unit))
                + " && echo YES || LC_ALL=C systemctl cat " + ShellQuote.quote(unit)
                + " >/dev/null 2>&1 && echo YES || echo NO";
    }

    /** Where a service's own settings live, which is never the file its package shipped. */
    public static String dropInDirectory(String unit) {
        return "/etc/systemd/system/" + checked(unit) + ".d";
    }

    /** The one file in there Kubo writes, and the only one it will ever remove. */
    public static String dropInFile(String unit) {
        return dropInDirectory(unit) + "/kubo.conf";
    }

    /**
     * Writes that file from whatever arrives on standard input.
     *
     * <p>The content never appears in the command, which is what keeps it out of the process list and out of
     * sudo's log however long or however strange it is.
     */
    public static String writeDropIn(String unit) {
        return "mkdir -p " + ShellQuote.quote(dropInDirectory(unit))
                + " && cat > " + ShellQuote.quote(dropInFile(unit))
                + " && chmod 0644 " + ShellQuote.quote(dropInFile(unit));
    }

    /**
     * Takes a unit file away.
     *
     * <p>The path is built here from a checked name and a fixed directory, never from anything the user
     * typed: this command can only ever reach one file in /etc/systemd/system, and never the file a package
     * installed elsewhere. Whether this particular unit may be deleted at all is
     * {@link com.kubo.model.services.Removal}'s question, asked before this is ever run.
     */
    public static String removeUnit(String unit) {
        return "rm -f " + ShellQuote.quote(unitPath(unit));
    }

    /**
     * Clears what systemd still remembers of a unit that failed.
     *
     * <p>Without this a deleted service keeps a failed entry in the listing, which is a service that does not
     * exist being reported as broken. It is allowed to fail: there is nothing to clear when it never failed.
     */
    public static String resetFailed(String unit) {
        return "LC_ALL=C systemctl reset-failed " + ShellQuote.quote(unit) + " 2>/dev/null ; true";
    }

    /** Takes Kubo's file away again, and the directory with it when nothing else is left in it. */
    public static String removeDropIn(String unit) {
        return "rm -f " + ShellQuote.quote(dropInFile(unit))
                + " ; rmdir " + ShellQuote.quote(dropInDirectory(unit)) + " 2>/dev/null ; true";
    }

    /** systemd does not notice a file changing on its own. */
    public static final String DAEMON_RELOAD = "LC_ALL=C systemctl daemon-reload";

    /**
     * Puts a limit on a running service.
     *
     * <p>The property is one of two fixed strings. The value is typed by a person, so it is checked against
     * the shape systemd takes before it is allowed anywhere near this, and quoted on the way.
     *
     * @throws IllegalArgumentException when the value is not one systemd would accept
     */
    public static String setLimit(Resource resource, String value, String unit) {
        String wanted = value == null ? "" : value.trim();
        if (!resource.accepts(wanted)) {
            throw new IllegalArgumentException(resource.label() + " does not take " + wanted
                    + ". " + resource.meaning());
        }
        return "LC_ALL=C systemctl set-property " + ShellQuote.quote(unit) + " "
                + ShellQuote.quote(resource.property() + "=" + wanted);
    }

    /**
     * Sends one signal, either to the one process that is the service or to everything in its group.
     *
     * <p>{@code --kill-who} rather than the newer {@code --kill-whom}: the old spelling is still taken by
     * every systemd in the field, and the new one is not there before 252.
     */
    public static String signal(Signal signal, boolean everything, String unit) {
        return "LC_ALL=C systemctl kill --signal=" + signal.signalName()
                + " --kill-who=" + (everything ? "all" : "main") + " " + ShellQuote.quote(unit);
    }
}
