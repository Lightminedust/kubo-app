package com.kubo.model.docker;

import java.util.List;

/**
 * Who talks to whom among the containers, and what they talk to outside, from the connections each of them has open.
 *
 * <p>A container is told by its name, which stays when it is made again.
 */
public record BoxTalks(List<Call> calls, List<Away> away, List<Came> came) {

    public static final BoxTalks NONE = new BoxTalks(List.of(), List.of(), List.of());

    /**
     * One container that calls another.
     *
     * @param port    the port that answers, 0 when only its Compose file says that it needs it
     * @param open    how many connections are open now
     * @param waiting how many are asked for and not answered
     */
    public record Call(String from, String to, int port, int open, int waiting) {
    }

    /**
     * What a container calls that is not a container.
     *
     * @param here it is the server itself
     */
    public record Away(String from, String address, int port, boolean here, int open, int waiting) {
    }

    /**
     * Who comes to a container and is not one.
     *
     * @param address empty when it comes through the server itself: Docker's own relay, or a proxy that runs there
     */
    public record Came(String to, String address, int port, int open) {
    }

    public BoxTalks {
        calls = List.copyOf(calls);
        away = List.copyOf(away);
        came = List.copyOf(came);
    }

    public List<Call> of(String from) {
        return calls.stream().filter(call -> call.from().equals(from)).toList();
    }

    public List<Call> to(String to) {
        return calls.stream().filter(call -> call.to().equals(to)).toList();
    }
}
