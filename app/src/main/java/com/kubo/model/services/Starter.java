package com.kubo.model.services;

import java.time.Instant;

/**
 * What starts a service without anybody asking: a timer, a socket somebody calls, a file that changes.
 *
 * @param unit   its own name
 * @param starts the service it starts
 * @param armed  it waits for its moment now
 * @param boot   what becomes of it when the server starts
 * @param next   when a timer starts it next, null when that is not known
 * @param last   when it last did, null when it never did
 */
public record Starter(String unit, String starts, boolean armed, BootState boot, Instant next, Instant last) {

    public enum Kind { TIMER, SOCKET, PATH }

    public Kind kind() {
        return unit.endsWith(".timer") ? Kind.TIMER : unit.endsWith(".socket") ? Kind.SOCKET : Kind.PATH;
    }
}
