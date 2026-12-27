package com.kubo.model.users;

import java.time.Instant;

/**
 * Something an account asked sudo or su, as their log tells it.
 *
 * @param as      who it was to run as, root most of the time
 * @param command what was to run; empty for su, which opens a session
 * @param folder  where it was asked from, or empty
 * @param kubo    true when it is a change Kubo made for somebody
 */
public record RootAct(Instant at, String user, String as, String command, String folder, Outcome outcome, boolean kubo) {

    public enum Outcome {
        /** It was let through; whether it then worked is not in the log. */
        RAN,
        WRONG_PASSWORD,
        /** This account may not, or not this. */
        NOT_ALLOWED,
        /** Asked by a program that could not give the password. */
        NO_PASSWORD
    }

    public RootAct {
        user = user == null ? "" : user;
        as = as == null || as.isEmpty() ? "root" : as;
        command = command == null ? "" : command;
        folder = folder == null ? "" : folder;
    }

    public boolean refused() {
        return outcome != Outcome.RAN;
    }

    /** A whole session as somebody else: what is done in it is written nowhere. */
    public boolean opens() {
        return command.isEmpty() || command.matches("(\\S*/)?(su|bash|dash|zsh|fish|ksh|sh)( -l| -i| -| --login)?");
    }
}
