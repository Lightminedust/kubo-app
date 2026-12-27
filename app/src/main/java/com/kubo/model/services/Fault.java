package com.kubo.model.services;

import com.kubo.model.services.Trouble.Around;
import com.kubo.model.services.Trouble.Needed;
import com.kubo.model.services.Trouble.State;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Why a service does not run, as far as the server says it. What is only likely is not said: a program that ended with
 * an error is said to have ended with an error.
 *
 * @param about the file, the account, the service or the words it is about, empty when it is about none
 * @param other the program a script is started with, or the account that may not
 * @param code  the port, the exit code or the number of the signal
 */
public record Fault(Kind kind, String about, String other, int code) {

    public enum Kind {
        /** Its program is not there. */
        NO_PROGRAM,
        /** Its program is there, and nobody may run it. */
        NOT_EXECUTABLE,
        /** Its program is there, and the account it runs as may not run it. */
        NOT_ALLOWED,
        /** Its program is a script, and what it is started with is not there. */
        NO_INTERPRETER,
        /** The same, for having been written on Windows: the end of its first line is taken for a part of that name. */
        WINDOWS_LINES,
        /** Its program is no program, or one made for other processors. */
        NOT_A_PROGRAM,
        /** Its program could not be started, and nothing says why. */
        NOT_STARTED,
        /** The folder it works in is not there. */
        NO_FOLDER,
        /** The account it runs as may not go in the folder it works in. */
        FOLDER_CLOSED,
        NO_ACCOUNT, NO_GROUP,
        /** The file it writes to cannot be opened. */
        NO_LOG,
        /** Something else systemd does before it starts a program, by its own name. */
        NOT_PREPARED,
        /** What is run before its program failed. */
        BEFORE,
        /** Its program finds a fault in its own settings. */
        SETTINGS,
        /** Another program answers on its port already. */
        PORT_TAKEN,
        /** What it does not run without is not running. */
        NEEDS,
        /** It was not up in the time it is given. */
        TOO_SLOW,
        /** It did not say it was alive any more. */
        SILENT,
        /** The system ended it, for the memory it took. */
        TOO_BIG,
        /** It was not started the way systemd was told it would be. */
        NOT_AS_SAID,
        /** Its program ended with an error. */
        CODE,
        /** A signal ended its program. */
        SIGNAL,
        /** It fell too many times in a row, and nothing says why. */
        GAVE_UP
    }

    private static final Pattern STEP_NAME = Pattern.compile("[A-Z_]+");
    private static final Pattern TAKEN = Pattern.compile("(?i)address already in use|eaddrinuse|port \\d+ (is|was) already"
            + "|connection in use|port is already allocated|already in use");
    /** After an address or after the word: "0.0.0.0:80", "port 80", "('127.0.0.1', 8000)". */
    private static final Pattern PORT = Pattern.compile("(?i)(?:[:\\])]|port:? |['\"], ?)(\\d{2,5})(?![\\d.])");

    private static Fault of(Kind kind) {
        return new Fault(kind, "", "", 0);
    }

    private static Fault of(Kind kind, String about) {
        return new Fault(kind, about, "", 0);
    }

    /**
     * What stopped it, null for one that runs or that nobody expects to.
     *
     * @param trouble what was looked at for it, {@link Trouble#NONE} before that
     * @param written what it wrote last in the journal, the last line at the end; nothing when that was not read
     */
    public static Fault of(ServiceUnit unit, ServicesReport report, Trouble trouble, List<String> written) {
        UnitFacts facts = report.facts(unit.name());
        if (!unit.failed() && !waits(unit, facts)) {
            // Up between two falls: what it wrote is all there is to tell why.
            int taken = report.falling(unit) ? taken(written) : -1;
            return taken >= 0 ? new Fault(Kind.PORT_TAKEN, "", "", taken) : unit.standing() == Standing.NOT_RUNNING
                    ? missing(facts, report) : null;
        }
        String result = facts.result();
        int status = facts.status();
        String program = facts.program();
        if (!facts.killed() && status >= 200 && status <= 245) {
            return prepared(facts, trouble, program, status);
        }
        int taken = taken(written);
        if (taken >= 0) {
            return new Fault(Kind.PORT_TAKEN, "", "", taken);
        }
        if (!trouble.wrong().isEmpty()) {
            return of(Kind.SETTINGS, trouble.wrong());
        }
        // Its program was not started at all: what comes before it failed.
        if (status == 0 && !trouble.around().isEmpty()) {
            Around first = trouble.around().get(0);
            return new Fault(Kind.BEFORE, first.command(), "", first.status());
        }
        return switch (result) {
            case "timeout" -> of(Kind.TOO_SLOW);
            case "watchdog" -> of(Kind.SILENT);
            case "oom-kill" -> of(Kind.TOO_BIG);
            case "protocol" -> of(Kind.NOT_AS_SAID, facts.text("Type"));
            default -> facts.killed() ? new Fault(Kind.SIGNAL, "", "", status) : status > 0 ? new Fault(Kind.CODE, "", "", status)
                    : of(result.equals("start-limit-hit") ? Kind.GAVE_UP : Kind.NOT_STARTED);
        };
    }

    /** It fell and systemd is about to start it again: what it knows of the fall is still there. */
    public static boolean waits(ServiceUnit unit, UnitFacts facts) {
        return unit.subState().startsWith("auto-restart") && !facts.result().equals("success");
    }

    /** One that should run and does not: something it does not run without does not either. */
    private static Fault missing(UnitFacts facts, ServicesReport report) {
        return facts.needs().stream().map(report::unit).filter(need -> need != null && !need.active()
                && !need.oneShot()).findFirst().map(need -> of(Kind.NEEDS, need.name())).orElse(null);
    }

    /** What systemd does before a program runs has a number for each step, which is what it ends with when it cannot. */
    private static Fault prepared(UnitFacts facts, Trouble trouble, String program, int status) {
        String answer = trouble.answer();
        return switch (status) {
            case 200 -> trouble.file(facts.folder()).state() == State.MISSING || answer.startsWith("No such file")
                    ? of(Kind.NO_FOLDER, facts.folder()) : answer.startsWith("Permission denied")
                    ? new Fault(Kind.FOLDER_CLOSED, facts.folder(), facts.account(), 0) : new Fault(Kind.NOT_PREPARED, "CHDIR",
                    answer, status);
            case 203 -> program(facts, trouble, trouble.path().isEmpty() ? program : trouble.path());
            case 209, 222 -> of(Kind.NO_LOG, answer);
            case 216 -> of(Kind.NO_GROUP, facts.text("Group"));
            case 217 -> of(Kind.NO_ACCOUNT, facts.account());
            default -> new Fault(Kind.NOT_PREPARED, STEP_NAME.matcher(trouble.step()).matches() ? trouble.step() : "", answer, status);
        };
    }

    private static Fault program(UnitFacts facts, Trouble trouble, String path) {
        Needed file = trouble.file(path);
        String answer = trouble.answer();
        if (file.state() == State.MISSING) {
            return of(Kind.NO_PROGRAM, path);
        }
        if (file.runs().endsWith("\\r")) {
            return new Fault(Kind.WINDOWS_LINES, path, file.runs().substring(0, file.runs().length() - 2), 0);
        }
        if (!file.runs().isEmpty() && file.with() == State.MISSING) {
            return new Fault(Kind.NO_INTERPRETER, path, file.runs(), 0);
        }
        if (file.state() == State.THERE && file.inert()) {
            return of(Kind.NOT_EXECUTABLE, path);
        }
        return answer.startsWith("Permission denied") ? new Fault(Kind.NOT_ALLOWED, path, facts.account(), 0)
                : answer.startsWith("Exec format") ? of(Kind.NOT_A_PROGRAM, path)
                : answer.startsWith("No such file") && file.state() == State.CLOSED ? of(Kind.NO_PROGRAM, path)
                : of(Kind.NOT_STARTED, path);
    }

    /** The port its program found taken, 0 when it does not say which, -1 when it says nothing of the kind. */
    static int taken(List<String> written) {
        // Only what it wrote as it fell: further back is another day.
        List<String> last = written.subList(Math.max(0, written.size() - 40), written.size());
        for (int i = last.size() - 1; i >= 0; i--) {
            if (TAKEN.matcher(last.get(i)).find()) {
                for (int j = i; j < Math.min(last.size(), i + 4); j++) {
                    int port = port(last.get(j));
                    if (port > 0) {
                        return port;
                    }
                }
                return 0;
            }
        }
        return -1;
    }

    private static int port(String line) {
        // The number of the error is no port: "(98: Address already in use)".
        Matcher port = PORT.matcher(line.replaceAll("(?i)\\(?(errno )?98[]:) ]", " ").replaceAll("\\d{1,2}:\\d{2}:\\d{2}", " "));
        while (port.find()) {
            int number = Integer.parseInt(port.group(1));
            if (number > 0 && number < 65536) {
                return number;
            }
        }
        return 0;
    }
}
