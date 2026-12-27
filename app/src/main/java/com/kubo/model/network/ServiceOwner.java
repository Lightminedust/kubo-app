package com.kubo.model.network;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Who holds a listening socket, once the PID has been matched against PM2, Docker and the system.
 *
 * @param label  what to call it on screen, e.g. "gemmie-api"
 * @param detail a second line, e.g. the image of a container or the PM2 status
 * @param handle what an action needs to address it: the PM2 app name, the container id, the service of systemd, or the
 *               empty string
 */
public record ServiceOwner(Kind kind, String label, String detail, String handle, int pid) {

    public enum Kind {
        /** A Node application PM2 keeps running. */
        PM2,
        /** A process inside a Docker container. */
        DOCKER,
        /** A plain system daemon: sshd, nginx, postgres… */
        SYSTEM,
        /** {@code ss} could not name the process, which needs root. */
        UNKNOWN
    }

    /** How a program is run or what it is for, not which one it is: what systemd calls it says that. */
    private static final Pattern GENERIC = Pattern.compile("(python|node|nodejs|ruby|perl|php|java|dotnet|mono|deno|bun)[0-9.]*"
            + "|(ba|da|z|k|c|fi)?sh|(node-)?MainThread|next-server.*|(gunicorn|hypercorn|uvicorn|uwsgi|unicorn|puma|celery"
            + "|daphne|npm|npx|yarn|pnpm|tsx|ts-node|beam\\.smp|curl|wget)\\b.*|master|main|server|app|api|worker|run|start");
    /** The services that run the programs of others: what they are called says nothing of those. */
    private static final Pattern RUNNERS = Pattern.compile("(cron|crond|cronie|anacron|atd|sshd?(@.*)?|docker|containerd|podman"
            + "|snapd|supervisord?|monit|rc-local|pm2-.*|user@.*|(serial-)?getty@.*)\\.(service|socket)");
    /** Programs known by another name than their service. */
    private static final Map<String, String> KNOWN = Map.of("ssh", "sshd", "postgresql", "postgres", "mysql", "mysqld",
            "mariadb", "mariadbd", "redis", "redis-server");
    /** The kernel keeps no more letters of the name of a process. */
    private static final int CUT = 15;

    public ServiceOwner {
        Objects.requireNonNull(kind, "kind");
        label = label == null ? "" : label;
        detail = detail == null ? "" : detail;
        handle = handle == null ? "" : handle;
    }

    public static ServiceOwner unknown() {
        return new ServiceOwner(Kind.UNKNOWN, "unnamed process", "run Kubo as root to see who owns it", "",
                ListeningSocket.UNKNOWN_PID);
    }

    public static ServiceOwner system(String name, int pid) {
        return new ServiceOwner(Kind.SYSTEM, name.isBlank() ? "unnamed process" : name, "system process", "", pid);
    }

    /**
     * The program that holds a socket or a connection, by the name of its process and by the service it is part of.
     *
     * @param process empty when the account may not read it
     * @param unit    the service or the socket of systemd, empty when there is none
     */
    public static ServiceOwner of(String process, String unit, int pid) {
        String name = called(process, unit);
        return name.isEmpty() ? unknown() : new ServiceOwner(Kind.SYSTEM, name, "system process", unit, pid);
    }

    /** What to call it, empty when neither says: what Docker holds is a container's, and only Docker says whose. */
    static String called(String process, String unit) {
        if (process.isBlank()) {
            return unit.isEmpty() || unit.matches("(docker|user@.*)\\.(service|socket)") ? "" : plain(unit);
        }
        if (unit.isEmpty() || RUNNERS.matcher(unit).matches()) {
            return process;
        }
        String plain = plain(unit);
        return GENERIC.matcher(process).matches() || process.length() == CUT && plain.startsWith(process) ? plain : process;
    }

    /** A service as people say it: without what kind of unit it is. */
    public static String plain(String unit) {
        String name = unit.replaceFirst("\\.(service|socket)$", "").replace("\\x2d", "-");
        return KNOWN.getOrDefault(name.replaceFirst("@.*$", ""), name);
    }

    /**
     * True when Kubo can restart or stop it through PM2 or Docker rather than only killing the process.
     */
    public boolean isManaged() {
        return kind == Kind.PM2 || kind == Kind.DOCKER;
    }
}
