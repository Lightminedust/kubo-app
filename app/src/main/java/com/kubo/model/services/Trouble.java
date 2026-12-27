package com.kubo.model.services;

import java.util.List;
import java.util.Map;

/**
 * What the server says of a service that failed, for somebody to be told why.
 *
 * @param step   what systemd was doing when it could not go on, "EXEC" or "CHDIR", empty when its program was started
 * @param path   what it was to run then
 * @param answer what the system answered it
 * @param around what is run before its program or after it, and failed
 * @param files  what each file it needs is like now, as far as the account sees
 * @param wrong  what its program finds wrong in its settings, empty when it finds them right or cannot say
 */
public record Trouble(String step, String path, String answer, List<Around> around, Map<String, Needed> files, String wrong) {

    public static final Trouble NONE = new Trouble("", "", "", List.of(), Map.of(), "");

    /**
     * A command that failed.
     *
     * @param status what it ended with, or the number of the signal that ended it
     */
    public record Around(String command, int status, boolean killed) {
    }

    /** CLOSED is what the account that looked may not see. */
    public enum State { THERE, MISSING, CLOSED }

    /**
     * @param mode as {@code ls} writes it, empty when it is not there to be seen
     * @param runs the program a script is started with, empty for what is no script
     */
    public record Needed(State state, String mode, String runs, State with) {

        /** Nobody may run it, whoever asks. */
        public boolean inert() {
            return mode.startsWith("-") && mode.indexOf('x') < 0 && mode.indexOf('s') < 0;
        }
    }

    public Trouble {
        around = List.copyOf(around);
        files = Map.copyOf(files);
    }

    public Needed file(String path) {
        return files.getOrDefault(path, new Needed(State.CLOSED, "", "", State.CLOSED));
    }
}
