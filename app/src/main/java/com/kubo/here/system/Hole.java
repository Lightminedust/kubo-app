package com.kubo.here.system;

/**
 * A socket, listening or in talk.
 *
 * @param state as {@code ss} says it: LISTEN, ESTAB, UNCONN…
 * @param peer  who is at the other end, or {@code *}
 * @param pid   the process that holds it, 0 when it is not known
 */
public record Hole(boolean tcp, String state, String local, int port, String peer, int peerPort, long pid) {
}
