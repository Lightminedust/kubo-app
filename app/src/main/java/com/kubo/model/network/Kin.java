package com.kubo.model.network;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which application of PM2 a process works for: itself, or whichever started it. An application started with npm is
 * the grandchild of the process PM2 knows; one that runs on several processors answers on a port PM2 itself holds.
 */
public final class Kin {

    /** What PM2 calls itself, as far as the fifteen letters a process name is cut to. */
    private static final String PM2 = "PM2 v";
    /** Nobody is further from the process PM2 started. */
    private static final int FURTHEST = 12;

    private final Map<Integer, Integer> parents;
    private final List<PmApp> apps;
    private final Map<Integer, PmApp> byPid = new HashMap<>();

    /** @param parents the process that started each one, by its number; empty when that was not read */
    public Kin(Map<Integer, Integer> parents, List<PmApp> apps) {
        this.parents = Map.copyOf(parents);
        this.apps = List.copyOf(apps);
        for (PmApp app : apps) {
            if (app.pid() > 0) {
                byPid.put(app.pid(), app);
            }
        }
    }

    /** The application this process belongs to. */
    public Optional<PmApp> app(int pid) {
        int at = pid;
        for (int i = 0; i < FURTHEST && at > 1; i++) {
            PmApp app = byPid.get(at);
            if (app != null) {
                return Optional.of(app);
            }
            at = parents.getOrDefault(at, 0);
        }
        return Optional.empty();
    }

    /** Whether the first process is the second one, or was started by it, however long ago. */
    public boolean from(int pid, int other) {
        int at = pid;
        for (int i = 0; i < FURTHEST && at > 1; i++) {
            if (at == other) {
                return true;
            }
            at = parents.getOrDefault(at, 0);
        }
        return false;
    }

    /** Whether PM2 itself holds this port, for an application that runs on several processors. */
    public static boolean heldByPm2(ListeningSocket socket) {
        return socket.processName().startsWith(PM2);
    }

    /**
     * The application behind a port PM2 itself holds: the one that has somebody on that port, the one told to answer
     * on it, or the only one that was told no port.
     *
     * @param connections what is open right now
     */
    public Optional<PmApp> behind(int port, List<Connection> connections) {
        for (Connection connection : connections) {
            if (connection.localPort() == port) {
                Optional<PmApp> app = app(connection.pid()).filter(PmApp::cluster);
                if (app.isPresent()) {
                    return app;
                }
            }
        }
        List<PmApp> cluster = apps.stream().filter(PmApp::cluster).toList();
        Optional<PmApp> told = cluster.stream().filter(app -> app.port() == port).findFirst();
        if (told.isPresent()) {
            return told;
        }
        List<PmApp> silent = cluster.stream().filter(app -> app.port() == 0).toList();
        return silent.stream().map(PmApp::name).distinct().count() == 1 ? Optional.of(silent.get(0))
                : Optional.empty();
    }
}
