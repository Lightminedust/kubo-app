package com.kubo.model.docker;

import java.util.List;
import java.util.Map;

/**
 * One look at all the containers of a server.
 *
 * @param key     what {@code facts} is known by: given back at the next look, they are not sent again when nothing changed
 * @param facts   by the id of each, or null when they are the same as at the look before
 * @param machine what the server has, and how much of it is taken
 * @param work    by the id of each that runs, what it has taken so far
 * @param sockets the connections of each, or null when they could not be read this time
 */
public record Pulse(List<DockerContainer> containers, String key, Map<String, BoxFacts> facts, Machine machine,
                    Map<String, Work> work, List<Socket> sockets) {

    /**
     * @param memory in bytes, 0 when it was not read
     * @param used   what is taken of it, for good: what the disk is kept in to go faster is not
     * @param busy   how long its cores have worked since it started, in seconds
     * @param up     how long ago it started, in seconds
     */
    public record Machine(long memory, long used, int cores, double busy, double up) {
        public static final Machine UNKNOWN = new Machine(0, 0, 0, 0, 0);
    }

    /**
     * @param memory in bytes, without what the disk is kept in, as Docker counts it
     * @param cpu    how long it has kept a core busy since it started, in nanoseconds
     * @param at     when that was read, in seconds since the server started
     */
    public record Work(long memory, long cpu, double at) {
    }

    /**
     * The connections of one process with one address on one port.
     *
     * @param in the other end came to it
     */
    public record Socket(int pid, boolean in, int port, String address, int open, int waiting) {
    }

    public Pulse {
        containers = List.copyOf(containers);
        facts = facts == null ? null : Map.copyOf(facts);
        work = Map.copyOf(work);
        sockets = sockets == null ? null : List.copyOf(sockets);
    }
}
