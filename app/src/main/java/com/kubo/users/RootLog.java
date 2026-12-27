package com.kubo.users;

import com.kubo.model.users.RootAct;
import com.kubo.model.users.RootAct.Outcome;
import com.kubo.shell.ShellSecrets;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What sudo and su were asked, from their own lines in the log. Kubo reads a server through sudo many times an hour: those
 * lines never leave it, and the changes it made for somebody are told apart by what every one of them starts with.
 */
final class RootLog {

    /** How many are kept, and how many of them may be Kubo's. */
    private static final int MOST = com.kubo.model.users.Comings.MOST_ACTS;
    private static final int MOST_OF_KUBO = 100;

    /**
     * In the awk that sorts the log, a line of sudo or su: only the ones that say something was asked, none of what Kubo
     * read. The count is {@code r}.
     */
    static final String FILTER = "/ (sudo|su)(\\[[0-9]+\\])?: / { if (r >= " + MOST
            + " || !/COMMAND=|NOT in sudoers|NOT authorized|incorrect password|\\(to |FAILED|uccessful su /"
            + " || /pam_|COMMAND=list|COMMAND=(\\/usr)?\\/bin\\/true$|command continued|timeout -k 2 9 true/"
            + " || (/export PATH=/ && /@@/) || (/-c export PATH=/ && ++k > " + MOST_OF_KUBO + ")) next;"
            + " r++; print substr($0, 1, 700); next }";

    static final String FULL = "r >= " + MOST;

    private static final Pattern KUBO = Pattern.compile("^(?:/usr)?/bin/sh -c export PATH=\"?\\$PATH:[^;]*; ?(.*)$", Pattern.DOTALL);
    private static final Pattern SU = Pattern.compile("^(FAILED SU )?\\(to (\\S+)\\) (\\S+) on \\S+");
    private static final Pattern SU_OLD = Pattern.compile("^(Successful|FAILED) su for (\\S+) by (\\S+)");

    private RootLog() {
    }

    static List<RootAct> parse(String text, Instant now, ZoneOffset offset) {
        List<RootAct> all = new ArrayList<>();
        for (String line : text.split("\\R")) {
            UserCommands.LogLine read = UserCommands.logLine(line, now, offset);
            RootAct act = read == null ? null : read.program().equals("sudo") ? sudo(read) : read.program().equals("su") ? su(read)
                    : null;
            if (act != null && !(act.user().equals("root") && act.as().equals("root"))) {
                all.add(act);
            }
        }
        all.sort(Comparator.comparing(RootAct::at).reversed());
        return List.copyOf(all);
    }

    private static RootAct sudo(UserCommands.LogLine line) {
        String said = line.message().strip();
        int command = said.indexOf("COMMAND=");
        String head = command < 0 ? said : said.substring(0, command);
        int name = head.indexOf(" : ");
        if (name <= 0) {
            return null;
        }
        String as = "root";
        String folder = "";
        Outcome outcome = Outcome.RAN;
        for (String part : head.substring(name + 3).split(" ; ")) {
            String word = part.strip();
            if (word.startsWith("USER=")) {
                as = word.substring(5);
            } else if (word.startsWith("PWD=")) {
                folder = word.substring(4);
            } else if (word.contains("incorrect password")) {
                outcome = Outcome.WRONG_PASSWORD;
            } else if (word.contains("a password is required") || word.contains("a terminal is required")) {
                outcome = Outcome.NO_PASSWORD;
            } else if (word.contains("NOT ") || word.contains("not allowed")) {
                outcome = Outcome.NOT_ALLOWED;
            }
        }
        // The log writes the end of a line as a number.
        String asked = command < 0 ? "" : said.substring(command + 8).replaceAll("#0(12|11)", " ").strip();
        Matcher kubo = KUBO.matcher(asked);
        boolean ours = kubo.matches();
        return new RootAct(line.at(), head.substring(0, name).strip(), as, ShellSecrets.mask(ours ? kubo.group(1).strip() : asked),
                folder, outcome, ours);
    }

    private static RootAct su(UserCommands.LogLine line) {
        Matcher su = SU.matcher(line.message().strip());
        if (su.find()) {
            return new RootAct(line.at(), su.group(3), su.group(2), "", "", su.group(1) == null ? Outcome.RAN : Outcome.WRONG_PASSWORD,
                    false);
        }
        Matcher old = SU_OLD.matcher(line.message().strip());
        return !old.find() ? null : new RootAct(line.at(), old.group(3), old.group(2), "", "", old.group(1).equals("FAILED")
                ? Outcome.WRONG_PASSWORD : Outcome.RAN, false);
    }
}
