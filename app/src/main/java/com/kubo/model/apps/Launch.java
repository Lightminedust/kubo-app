package com.kubo.model.apps;

import java.util.List;
import java.util.Objects;

/**
 * What PM2 would run for an application that does not exist yet, as the server shows it to the account.
 *
 * @param sight  whether it is there to run
 * @param script the Node script PM2 can run on several cores, which then share one port: the one that was asked for, or
 *               the one {@code npm start} runs; empty when it is something else
 * @param folder where that is run from, empty when nothing says it
 * @param line   what {@code npm start} runs, in the words of its package.json; empty for a script
 * @param env    the variables that line sets, such as {@code NODE_ENV=production}
 */
public record Launch(Sight sight, String script, String folder, String line, List<String> env) {

    public enum Sight {
        THERE,
        ABSENT,
        /** This account may not read it, or may not look where it is. */
        CLOSED,
        /** A folder where a script was asked for. */
        FOLDER,
        /** Nothing here tells npm what to start. */
        NO_PACKAGE,
        /** Its package.json does not say what to start. */
        NO_START,
        /** The server did not say. */
        UNKNOWN
    }

    public static final Launch UNKNOWN = of(Sight.UNKNOWN);

    public Launch {
        Objects.requireNonNull(sight, "sight");
        env = List.copyOf(env);
    }

    public static Launch of(Sight sight) {
        return new Launch(sight, "", "", "", List.of());
    }

    /** Whether several of its processes answer on one port. */
    public boolean shares() {
        return !script.isEmpty();
    }
}
