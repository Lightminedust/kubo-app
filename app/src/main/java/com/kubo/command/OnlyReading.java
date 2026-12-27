package com.kubo.command;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Says of a piece of work that all it sends only reads the server. The connection may then stop a command on the server
 * once its time is up, and ask it again when the line broke under it: it does neither to anything else, which may be
 * changing something. Said once, by the method that reads, for all it sends.
 */
public final class OnlyReading {

    /** Written in a command where the seconds it is given belong, which only the connection that sends it knows. */
    public static final String SECONDS = "KUBO_SECONDS";

    private static final ThreadLocal<Boolean> HERE = new ThreadLocal<>();

    public static <T> T of(Supplier<T> work) {
        boolean already = here();
        HERE.set(true);
        try {
            return work.get();
        } finally {
            if (!already) {
                HERE.remove();
            }
        }
    }

    /** Whether what this thread sends now only reads. */
    public static boolean here() {
        return HERE.get() != null;
    }

    /** The command with the seconds it is given in the place kept for them, one more than what is waited here. */
    public static String within(String command, Duration limit) {
        return command.contains(SECONDS) ? command.replace(SECONDS, String.valueOf(limit.plusMillis(1_999).toSeconds())) : command;
    }

    private OnlyReading() {
    }
}
