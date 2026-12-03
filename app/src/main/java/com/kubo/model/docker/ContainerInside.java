package com.kubo.model.docker;

import java.util.List;

/**
 * What {@code docker inspect} says of how a container has been doing and of what it is allowed: how it ended, what
 * its health check answered, what it may take, and the walls it does not have.
 *
 * @param exitCode     how it ended last, 0 while it runs
 * @param oomKilled    the kernel ended it for want of memory
 * @param error        why Docker could not start it, empty when it could
 * @param startedAt    as Docker writes it, in UTC
 * @param finishedAt   the same, empty when it never ended
 * @param restarts     how many times Docker brought it back
 * @param healthStreak how many health checks failed in a row
 * @param healthOutput what the last health check printed
 * @param memoryLimit  in bytes, 0 for none
 * @param privileged   it may do what root does on the server
 * @param networkMode  "host" when it has no network of its own
 * @param user         who it runs as, empty for root
 * @param plugs        the networks it is on, with its address on each
 * @param folder       the folder Compose started it from, empty for one started by hand
 */
public record ContainerInside(int exitCode, boolean oomKilled, String error, String startedAt, String finishedAt,
                              int restarts, int healthStreak, String healthOutput, long memoryLimit,
                              boolean privileged, String networkMode, String user, List<Plug> plugs, String folder) {

    public ContainerInside(int exitCode, boolean oomKilled, String error, String startedAt, String finishedAt,
                           int restarts, int healthStreak, String healthOutput, long memoryLimit, boolean privileged,
                           String networkMode, String user, List<Plug> plugs) {
        this(exitCode, oomKilled, error, startedAt, finishedAt, restarts, healthStreak, healthOutput, memoryLimit,
                privileged, networkMode, user, plugs, "");
    }

    /** A network it is on, and its address there, empty while it is stopped. */
    public record Plug(String network, String address) {

        public Plug {
            network = network == null ? "" : network;
            address = address == null ? "" : address;
        }
    }

    public static final ContainerInside UNKNOWN = new ContainerInside(0, false, "", "", "", 0, 0, "", 0, false, "", "",
            List.of());

    public ContainerInside {
        error = error == null ? "" : error;
        startedAt = startedAt == null ? "" : startedAt;
        finishedAt = finishedAt == null ? "" : finishedAt;
        healthOutput = healthOutput == null ? "" : healthOutput;
        networkMode = networkMode == null ? "" : networkMode;
        user = user == null ? "" : user;
        plugs = List.copyOf(plugs == null ? List.of() : plugs);
        folder = folder == null ? "" : folder;
    }

    /** It uses the server's own network: none of its ports has to be published to be reached. */
    public boolean onHostNetwork() {
        return networkMode.equals("host");
    }
}
