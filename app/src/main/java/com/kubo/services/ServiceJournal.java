package com.kubo.services;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;

import java.util.function.UnaryOperator;

/** Reads the journal of the services of one server, as the account or as root. */
public final class ServiceJournal {

    /** Sends a reading, and notes it in Kubo's own log under the words of a command that says the same. */
    interface Sender {
        CommandEntry send(String script, String said, UnaryOperator<String> told);
    }

    /** What the newest files are given, in seconds: without them there is nothing to show. */
    static final int FIRST = 20;
    /** How long it goes further back by itself, once the newest are read. */
    private static final int ALONE = 2;
    /** The same, when somebody waits for older lines. */
    private static final int ASKED = 10;
    /** An entry may take its place in the journal a little after its time. */
    private static final int MARGIN = 5;

    private final Sender sender;

    ServiceJournal(Sender sender) {
        this.sender = sender;
    }

    /** The last lines a service wrote, as far back as the server answers at once. */
    public JournalText last(String unit, int lines) {
        return ask(unit, lines, 0, 0, ALONE);
    }

    /** The same with what was written since: only that is read. */
    public JournalText newer(String unit, int lines, JournalText held) {
        long since = held.at() - MARGIN;
        if (held.alone() || since <= 0) {
            return last(unit, lines);
        }
        JournalText newer = ask(unit, lines, since, 0, ALONE);
        // Its clock was set back meanwhile: what is held says nothing of now any more.
        return newer.at() < since ? last(unit, lines) : held.then(newer, since, lines);
    }

    /** The same with older lines, looked for from where reading stopped. */
    public JournalText further(String unit, int lines, JournalText held) {
        int missing = lines - held.size();
        return held.from() == 0 || missing <= 0 ? held : held.after(ask(unit, missing, 0, held.from(), ASKED));
    }

    private JournalText ask(String unit, int lines, long since, long until, int seconds) {
        return OnlyReading.of(() -> JournalText.read(sender.send(ServiceCommands.journal(unit, lines, since, until, seconds),
                ServiceCommands.journalSaid(unit, lines, since, until), ServiceJournal::told).answered().output()));
    }

    /** What the log keeps of an answer: the lines, without the marks between them. */
    private static String told(String output) {
        try {
            return JournalText.read(output).text();
        } catch (RuntimeException e) {
            return "";
        }
    }
}
