package com.kubo.model.wiring;

/**
 * Somebody who calls somebody else, each by its name.
 *
 * @param port  the port that answers, 0 when only the file of the stack says that one waits for the other
 * @param open  how many connections are open now
 * @param drawn whether somebody drew it, rather than it being seen
 */
public record Call(String from, String to, int port, int open, boolean drawn) {

    public boolean same(Call other) {
        return from.equals(other.from) && to.equals(other.to) && port == other.port;
    }
}
