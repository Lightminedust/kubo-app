package com.kubo.model.network;

import com.kubo.model.server.ListeningPort;

import java.util.Objects;

/**
 * A socket waiting for connections, together with the process that holds it.
 *
 * @param pid  the owning process, or {@link #UNKNOWN_PID} when {@code ss} could not name it, which happens for
 *             other users' processes when Kubo is not root
 * @param unit the service or the socket systemd counts it in, "nginx.service", which any account may read; empty
 *             when it is in none, or when the server is too old to say
 */
public record ListeningSocket(ListeningPort listening, int pid, String unit) {

    public static final int UNKNOWN_PID = -1;

    public ListeningSocket {
        Objects.requireNonNull(listening, "listening");
        unit = unit == null ? "" : unit;
    }

    public ListeningSocket(ListeningPort listening, int pid) {
        this(listening, pid, "");
    }

    public int port() {
        return listening.port();
    }

    public String bindAddress() {
        return listening.bindAddress();
    }

    public ListeningPort.Protocol protocol() {
        return listening.protocol();
    }

    public String processName() {
        return listening.processName();
    }

    public ListeningPort.Exposure exposure() {
        return listening.exposure();
    }

    public boolean hasPid() {
        return pid > 0;
    }
}
