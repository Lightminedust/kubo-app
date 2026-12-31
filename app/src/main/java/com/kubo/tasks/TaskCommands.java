package com.kubo.tasks;

import com.kubo.command.JournalFiles;
import com.kubo.files.ShellQuote;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.TasksReport;

import java.util.regex.Pattern;

/**
 * The commands that change scheduled tasks, start them and stop them.
 *
 * <p>Every command here is a fixed template. What comes from the server, a unit name or a user name, is checked against
 * the shape such a name has before it goes anywhere near a command, and quoted on the way. A crontab is a file, so its
 * content travels on standard input and never in a command.
 */
public final class TaskCommands {

    /** A unit name as systemd writes one. */
    private static final Pattern UNIT = Pattern.compile("^[A-Za-z0-9@._:\\\\-]{1,200}\\.(timer|service)$");
    /** A user name the system takes. */
    private static final Pattern USER = Pattern.compile("^[a-z_][a-z0-9_.-]{0,31}\\$?$");
    /** The system cron files Kubo writes: /etc/crontab and the files of /etc/cron.d. */
    private static final Pattern CRON_FILE = Pattern.compile("^/etc/crontab$|^/etc/cron\\.d/[A-Za-z0-9_.-]{1,100}$");
    private static final Pattern PERIODIC = Pattern.compile("^/etc/cron\\.(?:hourly|daily|weekly|monthly|yearly)$");
    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9_.-]{1,100}$");
    private static final Pattern KEPT = Pattern.compile("^cron-[A-Za-z0-9_-]{1,60}$");
    private static final Pattern LOG = Pattern.compile("^[0-9a-f]{32}$");
    /** A path Kubo asks about: absolute, one line, no shell in it. It is quoted or sent on stdin all the same. */
    private static final Pattern PATH = Pattern.compile("^/[A-Za-z0-9._@%+=:,~/ -]{0,400}$");
    /** What Kubo writes beside a timer a package brought, last of all so nothing comes after it. */
    private static final String DROP_IN = "zz-kubo.conf";

    private TaskCommands() {
    }

    static String checkedUnit(String unit) {
        return checked(unit, UNIT, "Not a unit name Kubo sends: ");
    }

    static String checkedUser(String user) {
        return checked(user, USER, "Not a user name Kubo sends: ");
    }

    static String checkedFile(String path) {
        return checked(path, CRON_FILE, "Kubo only writes /etc/crontab and the files of /etc/cron.d: ");
    }

    private static String checkedPath(String path) {
        if (path != null && path.contains("/../")) {
            throw new IllegalArgumentException("Not a path Kubo reads: " + path);
        }
        return checked(path, PATH, "Not a path Kubo reads: ");
    }

    private static String checked(String text, Pattern shape, String problem) {
        if (text == null || !shape.matcher(text).matches()) {
            throw new IllegalArgumentException(problem + text);
        }
        return text;
    }

    private static String q(String text) {
        return ShellQuote.quote(text);
    }

    // Running

    /**
     * Starts what a line runs, now, the way cron would. It goes on by itself once started, whatever becomes of this
     * session, and what it writes goes to the journal under its name. Prints the server's clock, from which on to look
     * for it.
     */
    public static String runNow(CronJob job, String name, TasksReport.Host host, boolean asSomebodyElse) {
        return "date +%s; " + asCron(job, host, asSomebodyElse) + " " + Kept.words(checked(name, KEPT, "Not a name Kubo gives: "),
                job.shell()) + " > /dev/null 2>&1 &";
    }

    /** A crontab of this line and what is set for it, whatever its hours. */
    static String alone(CronJob job) {
        StringBuilder text = new StringBuilder();
        job.env().forEach((key, value) -> text.append(key).append("=\"").append(value).append("\"\n"));
        return text + "* * * * * " + job.shell().replace("%", "\\%") + "\n";
    }

    /** The same on a server whose journal takes nothing: attached, what it writes coming back as it does. */
    public static String runHere(CronJob job, String name, TasksReport.Host host, boolean asSomebodyElse) {
        return asCron(job, host, asSomebodyElse) + " " + Kept.said(checked(name, KEPT, "Not a name Kubo gives: "), job.shell())
                + " 2>&1";
    }

    /** As its user, from their home, with what the line gives it to read and the few settings cron gives. */
    private static String asCron(CronJob job, TasksReport.Host host, boolean asSomebodyElse) {
        String home = host.homes().getOrDefault(job.user(), "/");
        StringBuilder env = new StringBuilder("env -i HOME=").append(q(home)).append(" LOGNAME=").append(q(job.user()))
                .append(" SHELL=").append(q(job.env().getOrDefault("SHELL", "/bin/sh"))).append(" PATH=")
                .append(q(job.env().getOrDefault("PATH", host.path()))).append(" ${l:+LANG=\"$l\"}");
        job.env().forEach((key, value) -> {
            if (!java.util.Set.of("SHELL", "PATH", "HOME", "LOGNAME", "MAILTO", "CRON_TZ").contains(key)) {
                env.append(' ').append(key).append('=').append(q(value));
            }
        });
        String who = asSomebodyElse ? "runuser -u " + q(checkedUser(job.user())) + " -- " : "";
        return "cd " + q(home) + " 2>/dev/null || cd /; l=$(cat /etc/default/locale /etc/locale.conf 2>/dev/null"
                + " | sed -n 's/^LANG=\"*\\([^\"]*\\)\"*$/\\1/p' | head -n 1); printf '%s' " + q(job.input()) + " | "
                + (asSomebodyElse ? "LC_ALL=C setsid " : "setsid ") + who + env;
    }

    /** Starts the service a timer starts, now, outside its hours, without waiting for its end. */
    public static String startUnit(String unit) {
        return "date +%s; LC_ALL=C systemctl start --no-block " + q(checkedUnit(unit));
    }

    public static String stopUnit(String unit) {
        return "LC_ALL=C systemctl stop " + q(checkedUnit(unit));
    }

    /**
     * Stops what a line started, and everything that started in turn. Only if it is still that one, and saying 3 when it
     * is still there after a few seconds: it is asked to end, and forced to only the second time.
     */
    public static String stop(Findings.Alive one, boolean force) {
        // The kill of dash takes no "--" before a group.
        return "g=" + one.group() + "; [ \"$(ps -o pgid= -p " + one.pid() + " | tr -d ' ')\" = \"$g\" ] || exit 0; kill -"
                + (force ? "KILL" : "TERM") + " -$g || exit 1; for i in 1 2 3 4 5 6 7 8; do kill -0 -$g 2>/dev/null"
                + " || exit 0; sleep 0.5; done; exit 3";
    }

    // What it wrote

    /**
     * What one run wrote, by the place its journal has for it.
     *
     * @param from when it started, in seconds
     * @param to   when it ended, 0 when it has not
     */
    public static String output(String log, boolean unit, int lines, long from, long to) {
        String id = checked(log, LOG, "Not a run: ");
        String where = unit ? "_SYSTEMD_INVOCATION_ID=" + id + " + INVOCATION_ID=" + id : "_STREAM_ID=" + id;
        return JournalFiles.between(from, to) + "; " + journal("-n " + Math.max(1, Math.min(lines, 5_000)) + " " + where);
    }

    /**
     * What the run started since then under this name has written, before its place in the journal is known: it is where
     * the first one said that it started. Nothing while none has.
     */
    public static String outputSince(String name, long since) {
        return JournalFiles.between(since, 0) + "; s=$(LC_ALL=C journalctl $j -q --no-pager -o json -t "
                + q(checked(name, KEPT, "Not a name Kubo gives: "))
                + " MESSAGE=start --since @" + since + " 2>/dev/null | sed -n 's/.*\"_STREAM_ID\" *: *\"\\([0-9a-f]*\\)\".*/\\1/p'"
                + " | head -n 1); [ -z \"$s\" ] || { " + journal("-n 2000 _STREAM_ID=\"$s\"") + "; }";
    }

    /** With the moment of each line to the thousandth, where journalctl is recent enough to say it. */
    private static String journal(String asked) {
        String read = "LC_ALL=C journalctl $j -q --no-pager -o ";
        return read + "short-iso-precise " + asked + " 2>/dev/null || " + read + "short-iso " + asked;
    }

    /** The end of the file its output goes to. */
    public static String tail(String path, int lines) {
        return "tail -n " + Math.max(1, Math.min(lines, 5_000)) + " -- " + q(checkedPath(path));
    }

    /**
     * The beginning of a file to look at: its text, or a word saying it is not text or not readable. The path is checked
     * and quoted; nothing of it is run.
     */
    public static String peek(String path) {
        return "p=" + q(checkedPath(path)) + "; if [ ! -r \"$p\" ]; then echo '@@closed';"
                + " elif [ -s \"$p\" ] && ! grep -Iq . -- \"$p\" 2>/dev/null; then echo \"@@binary $(stat -c %s -- \"$p\")\";"
                + " else head -c 65536 -- \"$p\"; fi";
    }

    // Changing a crontab

    /** Reads one crontab again, just before writing it, to check nobody changed it since. */
    public static String readCrontab(String user, boolean own) {
        return own ? "crontab -l 2>/dev/null; true" : "crontab -l -u " + q(checkedUser(user)) + " 2>/dev/null; true";
    }

    /** Writes a crontab: its whole content comes on standard input. */
    public static String writeCrontab(String user, boolean own) {
        return own ? "crontab -" : "crontab -u " + q(checkedUser(user)) + " -";
    }

    public static String readFile(String path) {
        return "cat " + q(checkedFile(path));
    }

    /** Writes a system cron file whole, from standard input, keeping it root's and readable. */
    public static String writeFile(String path) {
        String file = q(checkedFile(path));
        return "cat > " + file + " && chmod 644 " + file;
    }

    // Timers

    /** Turns a timer on, now and at every boot, or off, now and at boot. */
    public static String timerSwitch(String timer, boolean on) {
        return "LC_ALL=C systemctl " + (on ? "enable --now " : "disable --now ") + q(checkedUnit(timer));
    }

    /** What a timer counts now it will count after the server restarts too. */
    public static String timerAtBoot(String timer) {
        return "LC_ALL=C systemctl enable " + q(checkedUnit(timer));
    }

    /** Gives a timer other hours, beside its own file, which stays the one its package brought: they come on stdin. */
    public static String timerHours(String timer) {
        String folder = "/etc/systemd/system/" + checkedUnit(timer) + ".d";
        return "mkdir -p " + q(folder) + " && cat > " + q(folder + "/" + DROP_IN) + " && " + restarted(timer);
    }

    /** What goes in it: none of the hours it had, and these. */
    public static String hours(String calendar) {
        return "[Timer]\nOnBootSec=\nOnCalendar=\nOnCalendar=" + calendar + "\n";
    }

    /** Whether a timer has other hours than its own, given from here. */
    public static boolean hasHours(String dropIns) {
        return dropIns.contains("/" + DROP_IN);
    }

    /** The hours it came with, again. */
    public static String timerOwnHours(String timer) {
        String folder = "/etc/systemd/system/" + checkedUnit(timer) + ".d";
        return "rm -f -- " + q(folder + "/" + DROP_IN) + "; rmdir -- " + q(folder) + " 2>/dev/null; " + restarted(timer);
    }

    private static String restarted(String timer) {
        return "LC_ALL=C systemctl daemon-reload && LC_ALL=C systemctl restart " + q(checkedUnit(timer));
    }

    // Curing

    /** Starts cron, now and at every boot, under the name it has here; put in first when the server has none. */
    public static String startCron(boolean absent) {
        String apt = "DEBIAN_FRONTEND=noninteractive apt-get install -y cron";
        String install = "if command -v apt-get >/dev/null 2>&1; then " + apt + " || { apt-get update && " + apt + "; };"
                + " elif command -v dnf >/dev/null 2>&1; then dnf install -y cronie;"
                + " elif command -v yum >/dev/null 2>&1; then yum install -y cronie;"
                + " elif command -v zypper >/dev/null 2>&1; then zypper --non-interactive install cronie;"
                + " elif command -v pacman >/dev/null 2>&1; then pacman -S --noconfirm cronie; else exit 9; fi && ";
        return (absent ? install : "") + "for u in cron crond cronie; do LC_ALL=C systemctl cat $u.service >/dev/null 2>&1"
                + " && { LC_ALL=C systemctl enable --now $u.service; exit $?; }; done; exit 9";
    }

    /** The name a file of /etc/cron.d can have on Debian: no dot in it. */
    public static String plainName(String path) {
        int slash = path.lastIndexOf('/') + 1;
        return path.substring(0, slash) + path.substring(slash).replaceAll("\\.(?:sh|cron|conf|txt)$", "")
                .replaceAll("[^A-Za-z0-9_-]", "-").replaceAll("^-+|-+$", "");
    }

    /** Gives a file another name, unless one has it already. */
    public static String rename(String path) {
        String to = q(checkedFile(plainName(checkedFile(path))));
        return "[ ! -e " + to + " ] || { echo " + q("there is already a " + plainName(path)) + " >&2; exit 1; }; mv -- "
                + q(path) + " " + to;
    }

    /** Root's, and nobody else's to write: what cron asks of its files. */
    public static String ownedByRoot(String path) {
        String file = q(checkedFile(path));
        return "chown root:root " + file + " && chmod 644 " + file;
    }

    /** An end to its last line, when it has none. */
    public static String endLine(String path) {
        String file = q(checkedFile(path));
        return "[ -z \"$(tail -c 1 " + file + ")\" ] || echo >> " + file;
    }

    /** Whoever may read it may run it. */
    public static String executable(String path) {
        return "f=" + q(checkedPath(path)) + "; m=$(stat -c %a -- \"$f\") && chmod \"$(printf '%o' $((0$m | ((0$m & 0444) >> 2))))\""
                + " -- \"$f\"";
    }

    /** The ends of its lines the way the shell wants them; nothing else of it changes. */
    public static String withoutReturns(String path) {
        return "sed -i 's/\\r$//' " + q(checkedPath(path));
    }

    /** The scripts of a folder that are left out, given a name and the right that let them run. */
    public static String letIn(String folder, java.util.List<String> scripts) {
        String path = checked(folder, PERIODIC, "Not a folder of cron: ");
        StringBuilder command = new StringBuilder("cd ").append(q(path)).append(" || exit 1");
        for (String script : scripts) {
            String plain = plainName("/" + checked(script, NAME, "Not a name Kubo sends: ")).substring(1);
            command.append("; chmod 755 -- ").append(q(script));
            if (!plain.equals(script)) {
                command.append("; [ -e ").append(q(plain)).append(" ] || mv -- ").append(q(script)).append(' ').append(q(plain));
            }
        }
        return command.toString();
    }
}
