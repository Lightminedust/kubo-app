package com.kubo.model.network;

import java.util.Locale;
import java.util.Objects;

/**
 * One application managed by PM2.
 *
 * @param status  PM2's own word: "online", "stopped", "errored", "launching"…
 * @param pid     the running process, or 0 when the app is stopped
 * @param uptimeMillis when the process started, as a wall-clock instant in milliseconds
 * @param cluster true when PM2 itself holds the port and hands the visitors to several processes of the application
 * @param port    the port it was told to answer on, 0 when nothing says
 */
public record PmApp(String name, int pmId, int pid, String status, double cpuPercent, long memoryBytes,
                    long uptimeMillis, int restarts, boolean cluster, int port) {

    public PmApp {
        Objects.requireNonNull(name, "name");
        status = status == null ? "" : status;
    }

    /** One process with a port of its own. */
    public PmApp(String name, int pmId, int pid, String status, double cpuPercent, long memoryBytes,
                 long uptimeMillis, int restarts) {
        this(name, pmId, pid, status, cpuPercent, memoryBytes, uptimeMillis, restarts, false, 0);
    }

    public boolean isOnline() {
        return status.equalsIgnoreCase("online");
    }

    public boolean hasFailed() {
        return status.toLowerCase(Locale.ROOT).startsWith("error");
    }
}
