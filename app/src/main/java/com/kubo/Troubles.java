package com.kubo;

import com.kubo.command.NoAnswer;

import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * What Kubo writes where it was started from: what went wrong. A reading it stopped itself, because the screen that asked for it was closed, is none of
 * that.
 */
public final class Troubles {

    private Troubles() {
    }

    /** Writes nothing else from now on. */
    public static void only() {
        for (Handler one : Logger.getLogger("").getHandlers()) {
            one.setFilter(Troubles::wrong);
        }
    }

    static boolean wrong(LogRecord said) {
        for (Throwable why = said.getThrown(); why != null; why = why.getCause()) {
            if (why instanceof NoAnswer unanswered && unanswered.stopped()) {
                return false;
            }
        }
        return true;
    }
}
