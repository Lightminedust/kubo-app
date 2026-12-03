package com.kubo.connection.ssh;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * How a session with the server ended without anybody leaving it, as far as this computer can tell: where the line
 * broke, what the server said if it said anything, when it last answered and whether this computer slept since.
 *
 * <p>Only what was seen. A connection reset is not called a server crash, and a silence is not called a network
 * fault: the drawing puts the break where the evidence puts it and no further.
 *
 * @param said       the server's own words when it closed the session, or the error seen; may be empty
 * @param lastAnswer the last time the server answered a command, or null when it never did
 * @param noticed    when the loss was noticed
 * @param slept      the time this computer spent asleep between the last answer and the loss, if it did
 */
public record LinkLoss(Cause cause, String said, Instant lastAnswer, Instant noticed, Optional<Span> slept) {

    /** Where the line broke. */
    public enum Cause {
        /** The server closed the session: it said so, or its end of the connection closed. */
        CLOSED,
        /** Nothing came back: keep-alives went unanswered, or a read timed out. */
        SILENT,
        /** The connection was reset or broken somewhere between the two. */
        CUT,
        /** Lost, for a reason that does not say where. */
        UNKNOWN
    }

    /** From one instant to another. */
    public record Span(Instant from, Instant until) {
    }

    public LinkLoss {
        cause = cause == null ? Cause.UNKNOWN : cause;
        said = said == null ? "" : said.strip();
        noticed = noticed == null ? Instant.now() : noticed;
        slept = slept == null ? Optional.empty() : slept;
    }

    /**
     * Where the line broke, from sshj's disconnect reason and the message that came with it, or from the error a
     * command met when there was no disconnect at all.
     *
     * @param reason the name of sshj's {@code DisconnectReason}, or null
     */
    public static Cause classify(String reason, String message) {
        String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if ("CONNECTION_LOST".equals(reason) || text.contains("keep-alive") || text.contains("keepalive")
                || text.contains("timed out") || text.contains("timeout expired")) {
            return Cause.SILENT;
        }
        if (text.contains("connection reset") || text.contains("broken pipe") || text.contains("connection abort")
                || text.contains("no route to host") || text.contains("network is unreachable")) {
            return Cause.CUT;
        }
        if (reason != null && !reason.equals("UNKNOWN")) {
            // Any other reason is one the server sent in its disconnect message.
            return Cause.CLOSED;
        }
        if (text.contains("eof") || text.contains("closed by") || text.contains("disconnected")) {
            return Cause.CLOSED;
        }
        return Cause.UNKNOWN;
    }
}
