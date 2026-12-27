package com.kubo.tasks;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Single;
import com.kubo.model.tasks.TasksReport;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A cron line while it is being chosen: what it runs, when, as whom, and what is put around it.
 *
 * @param title  its name, written above the line; one is made from the command when it is empty
 * @param kept   true when what it writes and how it ends go to the journal, see {@link Kept}
 * @param single true when it gives up while the one before still runs, see {@link Single}
 */
public record Draft(String title, String user, CronSchedule schedule, String command, boolean kept, boolean single) {

    /** What throws away everything a command says: with it, keeping what it writes keeps nothing. */
    private static final Pattern THROWN = Pattern.compile("\\s*(?:&>\\s*/dev/null|>\\s*/dev/null\\s+2>\\s*(?:&1|/dev/null))\\s*$");

    public Draft {
        title = title == null ? "" : title.strip();
        user = Objects.requireNonNull(user, "user");
        Objects.requireNonNull(schedule, "schedule");
        command = command == null ? "" : command.strip();
    }

    /** The one a line of the server is now. */
    public static Draft of(CronJob job) {
        CronSchedule schedule = job.parsedSchedule();
        return new Draft(job.title(), job.user(), schedule == null ? CronSchedule.parse("0 3 * * *") : schedule,
                Single.bare(job.command()), job.isKept(), Single.read(job.command()) != null);
    }

    public Draft keeping(boolean on) {
        return new Draft(title, user, schedule, on ? said(command) : command, on, single);
    }

    public Draft alone(boolean on) {
        return new Draft(title, user, schedule, command, kept, on);
    }

    /** The command without what throws away what it says, when that is the last thing it does. */
    public static String said(String command) {
        return THROWN.matcher(command).replaceFirst("");
    }

    public boolean thrown() {
        return !said(command).equals(command);
    }

    /**
     * What is written after its schedule.
     *
     * @param name the name its runs and its lock have, see {@link #name}
     */
    public String written(String name) {
        String run = single ? Single.wrap(name, command) : command;
        return kept ? Kept.wrap(name, run) : run;
    }

    /** The whole line, the way the file it goes to has them. */
    public String line(String name, CronSource.Kind kind) {
        return Crontab.line(schedule.expression(), kind == CronSource.Kind.FILE ? user : null, written(name));
    }

    /**
     * A name for its runs that no other line of the server has.
     *
     * @param itself the line it is about to replace, null for a new one: it keeps the name it had
     */
    public String name(TasksReport report, CronJob itself) {
        if (itself != null && itself.isKept()) {
            return itself.kept();
        }
        String wanted = Kept.nameFor(title.isEmpty() ? Doing.nameOf(command) : title);
        List<String> taken = report.cron().stream().filter(job -> itself == null || job.line() != itself.line()
                || !job.source().name().equals(itself.source().name())).map(CronJob::kept).toList();
        String name = wanted;
        for (int again = 2; taken.contains(name); again++) {
            name = wanted + "-" + again;
        }
        return name;
    }

    /** What keeps it from being written, in words for a person; null when nothing does. */
    public String problem(String name) {
        if (command.isEmpty()) {
            return Words.context("task", "what it runs");
        }
        return written(name).length() > Kept.LONGEST ? Words.t("too long for a line of cron") : null;
    }
}
