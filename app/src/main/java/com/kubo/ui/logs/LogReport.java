package com.kubo.ui.logs;

import com.kubo.logs.Deed;
import com.kubo.logs.Deeds;
import com.kubo.logs.LogBook;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.logs.Story;
import com.kubo.logs.Story.Did;
import com.kubo.logs.Story.Reads;
import com.kubo.logs.Story.Row;
import com.kubo.logs.Story.Silent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.kubo.i18n.Words.t;

/**
 * What happened, written to be read or to be run again. What a command answered is not kept by Kubo, and what it said when it
 * failed stays out: it may hold what must not be shared.
 */
final class LogReport {

    private LogReport() {
    }

    private static List<Session> inOrder(List<Session> sessions) {
        return sessions.stream().sorted(Comparator.comparing(Session::startedAt)).toList();
    }

    /**
     * A page anybody reads: a heading for each session, a line for each thing done.
     *
     * @param readings whether what was only read is told too
     */
    static String page(String title, List<Session> sessions, boolean readings) {
        StringBuilder page = new StringBuilder("# ").append(title).append("\n");
        List<Session> all = inOrder(sessions);
        List<Command> acts = all.stream().flatMap(one -> one.commands().stream()).filter(Story::tells).toList();
        int failed = (int) acts.stream().filter(Story::failed).count();
        int read = all.stream().mapToInt(one -> one.commands().size()).sum() - acts.size();
        page.append('\n').append(LogsWords.actions(acts.size()));
        if (failed > 0) {
            page.append(", ").append(LogsWords.failures(failed));
        }
        if (readings && read > 0) {
            page.append(", ").append(LogsWords.readings(read));
        }
        page.append('\n');
        for (Session session : all) {
            page.append("\n## ").append(LogsWords.full(LogBook.day(session.startedAt()))).append(", ").append(LogsWords.minutes(session.startedAt()))
                    .append(", ").append(session.target()).append("\n\n");
            boolean none = true;
            for (Row row : Story.of(session.commands())) {
                switch (row) {
                    case Did did -> {
                        page.append(line(did));
                        none = false;
                    }
                    case Silent silent -> {
                        page.append("- ").append(LogsWords.clock(silent.at())).append(" **").append(t("the server did not answer")).append("**, ")
                                .append(LogsWords.length(silent.length())).append('\n');
                        none = false;
                    }
                    case Reads reads when readings -> {
                        page.append("- ").append(LogsWords.clock(reads.at())).append(' ').append(LogsWords.readings(reads.runs().size()))
                                .append('\n');
                        none = false;
                    }
                    default -> { }
                }
            }
            if (none) {
                page.append(t("nothing was done")).append('\n');
            }
        }
        return page.toString();
    }

    private static String line(Did did) {
        Command run = did.last();
        StringBuilder line = new StringBuilder("- ").append(LogsWords.clock(did.at())).append(" **");
        line.append(LogsWords.raw(did) ? t("typed") : (LogsWords.verb(did.deed()) + " " + LogsWords.object(did.deed())).strip()).append("**");
        if (did.runs().size() > 1) {
            line.append(' ').append(LogsWords.times(did.runs()));
        }
        if (did.asRoot()) {
            line.append(", root");
        }
        if (did.typed() && !LogsWords.raw(did)) {
            line.append(", ").append(t("typed"));
        }
        if (!run.success()) {
            line.append(", **").append(run.ran() ? t("exit {0}", run.exitCode()) : t("no answer")).append("**");
        }
        String command = run.command().strip();
        if (command.contains("\n") || command.contains("`")) {
            line.append("\n\n  ```sh\n");
            command.lines().forEach(one -> line.append("  ").append(one).append('\n'));
            return line.append("  ```\n\n").toString();
        }
        return line.append("  \n  `").append(command).append("`\n").toString();
    }

    /**
     * What was done, to be run again on a server: the ones that worked, in order. One that failed, or that was given a file Kubo
     * does not keep, is there but does nothing.
     */
    static String script(String title, List<Session> sessions) {
        List<Session> all = inOrder(sessions);
        List<Command> acts = new ArrayList<>();
        all.forEach(one -> one.commands().stream().filter(command -> Deeds.of(command.command()).acts() || command.byHand()).forEach(acts::add));
        StringBuilder script = new StringBuilder("#!/bin/sh\n# ").append(title.replace('\n', ' ')).append('\n');
        if (acts.stream().anyMatch(one -> one.asRoot() && one.success())) {
            script.append("\n[ \"$(id -u)\" -eq 0 ] || { echo \"").append(t("run it as root")).append("\" >&2; exit 1; }\n");
        }
        for (Command one : acts) {
            boolean given = given(one.command());
            script.append("\n# ").append(LogsWords.full(LogBook.day(one.at()))).append(' ').append(LogsWords.clock(one.at())).append("  ")
                    .append(LogsWords.line(one).replace('\n', ' ')).append('\n');
            if (!one.success()) {
                script.append("# ").append(t("failed that day")).append('\n');
            } else if (given) {
                script.append("# ").append(t("needs what the file held")).append('\n');
            }
            String command = one.command().strip();
            if (!one.success() || given) {
                command.lines().forEach(line -> script.append("# ").append(line).append('\n'));
            } else if (one.byHand() || !command.contains("cd ") && !command.contains("exit")) {
                script.append(command).append('\n');
            } else {
                // It leaves its folder, or stops: in a shell of its own.
                script.append("(\n").append(command).append("\n)\n");
            }
        }
        return script.toString();
    }

    /** True when the file it writes came with the command, and was not kept with it. */
    private static boolean given(String command) {
        Deed deed = Deeds.of(command);
        if (command.contains("crontab") && command.strip().endsWith(" -")) {
            return true;
        }
        return (deed.verb().equals("write") || deed.verb().equals("write in") || deed.verb().equals("restore the base"))
                && !command.contains("<<") && !command.contains("printf") && !command.contains("echo ") && !command.contains(" < ");
    }
}
