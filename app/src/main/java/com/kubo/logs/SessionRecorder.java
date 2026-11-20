package com.kubo.logs;

import com.kubo.command.CommandService.Logged;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Takes every command from the moment a session starts, and writes them to its log once the server's vault is open.
 *
 * <p>The vault's key is read from the server, which takes a round trip; the first commands are sent meanwhile.
 * They wait here in memory, in order, and go into the log the moment it opens. If it never does, because the
 * server has no machine id to seal with, they are dropped and nothing at all is written on this computer.
 */
public final class SessionRecorder implements AutoCloseable {

    /** A vault that takes longer than this many commands to open is not opening. */
    private static final int MOST_WAITING = 2_000;

    private final List<Logged> waiting = new ArrayList<>();
    private SessionLog log;
    private boolean refused;
    private boolean closed;

    public synchronized void append(Logged logged) {
        Objects.requireNonNull(logged, "logged");
        if (closed || refused) {
            return;
        }
        if (log != null) {
            log.append(logged);
        } else if (waiting.size() < MOST_WAITING) {
            waiting.add(logged);
        }
    }

    /** The log is open: what waited is written first, in the order it came. */
    public synchronized void open(SessionLog opened) {
        Objects.requireNonNull(opened, "opened");
        if (closed || refused || log != null) {
            opened.close();
            return;
        }
        log = opened;
        for (Logged logged : waiting) {
            log.append(logged);
        }
        waiting.clear();
    }

    /** Nothing will be written for this session: what waited is dropped. */
    public synchronized void refuse() {
        refused = true;
        waiting.clear();
    }

    /** The log being written, or null while there is none. */
    public synchronized Path path() {
        return log == null ? null : log.path();
    }

    @Override
    public synchronized void close() {
        closed = true;
        waiting.clear();
        if (log != null) {
            log.close();
        }
    }
}
