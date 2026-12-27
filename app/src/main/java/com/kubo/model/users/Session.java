package com.kubo.model.users;

import java.time.Instant;
import java.util.List;

/**
 * Somebody who is on the server now.
 *
 * @param pid       the process sshd keeps for it, which ends with it; 0 at the console
 * @param from      the address it comes from, empty when that could not be read
 * @param since     when it began, null when that is not known
 * @param method    how it signed in, as sshd names it; empty when the log does not go back that far
 * @param key       the fingerprint of the key it signed in with, or empty
 * @param terminals the ones it has, as pts/0 or tty1; none when it only moves files or runs a command
 * @param runs      what is in front in it, its shell aside
 * @param kubo      true for the one the reading came through
 */
public record Session(int pid, String user, String from, Instant since, String method, String key, List<String> terminals,
                      List<String> runs, boolean kubo) {

    public Session {
        user = user == null ? "" : user;
        from = from == null ? "" : from;
        method = method == null ? "" : method;
        key = key == null ? "" : key;
        terminals = terminals == null ? List.of() : List.copyOf(terminals);
        runs = runs == null ? List.of() : List.copyOf(runs);
    }

    /** At the keyboard of the machine itself. */
    public boolean console() {
        return pid == 0;
    }
}
