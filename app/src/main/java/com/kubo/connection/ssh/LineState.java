package com.kubo.connection.ssh;

import java.time.Duration;
import java.time.Instant;

/**
 * Where the line to a server stands: it answers, nothing is heard on it any more, it is cut and being opened again, or
 * it is lost for good.
 *
 * @param cause   how it broke, once it is cut or lost; null while it holds
 * @param said    what was said as it broke, or why it could not be opened again; may be empty
 * @param since   when that began: for a line gone quiet or cut, the last moment something was heard on it
 * @param attempt which try this is, while it is being opened again
 * @param next    when the next try starts; null while one is going on
 * @param trip    how long the server takes to answer, there and back; null until it is measured
 */
public record LineState(Stage stage, LinkLoss.Cause cause, String said, Instant since, int attempt, Instant next,
                        Duration trip) {

    public enum Stage {
        /** It answers. */
        UP,
        /** Open as far as anybody knows, and nothing has been heard on it for a few seconds. */
        QUIET,
        /** Broken, and being opened again. */
        CUT,
        /** Broken, and nothing opens it again by itself. */
        LOST
    }

    public LineState {
        said = said == null ? "" : said.strip();
        since = since == null ? Instant.now() : since;
    }

    public static LineState up(Duration trip) {
        return new LineState(Stage.UP, null, "", Instant.now(), 0, null, trip);
    }

    /** True while commands can be sent. */
    public boolean up() {
        return stage == Stage.UP;
    }
}
