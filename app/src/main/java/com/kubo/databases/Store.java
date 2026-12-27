package com.kubo.databases;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One database server: on the server itself, in one of its containers, or somewhere else.
 *
 * @param name    what it is called: its container, its program, or its address
 * @param called  the same without what everything around it has in common: "db" of "shop-db-1"
 * @param id      of its container, empty for one that is in none
 * @param project the stack it is part of, empty for none
 * @param folder  where the file of that stack is
 * @param address where it answers, as the server sees it
 * @param port    the one it listens on, there
 * @param doors   the ports of the server that lead to it
 * @param keeps   where its data are on the server, empty when that is not known
 * @param volume  the Docker volume they are in, empty for a folder
 * @param config  the file its settings are read from, on the server, empty when none is known
 * @param own     what its container was told about itself: user, database; never a password
 * @param secret  whether a password was given to it as it was made
 */
public record Store(Kind kind, Where where, String name, String called, String id, String image, String project, String folder,
                    String address, int port, List<Door> doors, String keeps, String volume, String config, int pid, Instant since,
                    boolean runs, Map<String, String> own, boolean secret) {

    /** What answers. Each has a screen of its own. */
    public enum Kind {
        POSTGRES("postgres", 5432), MYSQL("mysql", 3306), REDIS("redis", 6379), MONGO("mongodb", 27017);

        private final String word;
        private final int port;

        Kind(String word, int port) {
            this.word = word;
            this.port = port;
        }

        public String word() {
            return word;
        }

        /** The one it listens on when nobody says otherwise. */
        public int port() {
            return port;
        }

        public boolean sql() {
            return this == POSTGRES || this == MYSQL;
        }

        /** What an image runs, null for what is no database Kubo knows; what only measures or copies one is not one. */
        public static Kind of(String image) {
            String path = image.contains("@") ? image.substring(0, image.indexOf('@')) : image;
            String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            int tag = name.indexOf(':');
            name = tag < 0 ? name : name.substring(0, tag);
            for (String other : List.of("exporter", "backup", "operator", "express", "commander", "insight", "admin", "proxy", "sentinel")) {
                if (name.contains(other)) {
                    return null;
                }
            }
            for (String one : List.of("postgres", "postgis", "timescaledb", "pgvector", "pgvecto")) {
                if (name.startsWith(one)) {
                    return POSTGRES;
                }
            }
            for (String one : List.of("mysql", "mariadb", "percona-server")) {
                if (name.startsWith(one) && !name.contains("mongodb")) {
                    return MYSQL;
                }
            }
            for (String one : List.of("redis", "valkey", "keydb", "dragonfly")) {
                if (name.startsWith(one)) {
                    return REDIS;
                }
            }
            return name.startsWith("mongo") || name.startsWith("percona-server-mongodb") ? MONGO : null;
        }
    }

    public enum Where { HOST, CONTAINER, OUTSIDE }

    /** @param on the address of the server it is open on, empty for all of them */
    public record Door(String on, int port) {

        /** Whether whoever reaches the server reaches it. */
        public boolean everywhere() {
            return on.isEmpty() || on.equals("0.0.0.0") || on.equals("::") || on.equals("*") || on.equals("[::]");
        }

        public boolean here() {
            return on.startsWith("127.") || on.equals("::1") || on.equals("[::1]");
        }
    }

    public Store {
        doors = List.copyOf(doors);
        own = Map.copyOf(own);
    }

    public boolean docker() {
        return where == Where.CONTAINER;
    }

    /** Its name with the one of its stack: two stacks may each have a "cache". */
    public String full() {
        return project.isEmpty() || called.startsWith(project) ? called : project + " " + called;
    }

    /** What tells it from the others, the same from one reading to the next. */
    public String key() {
        return switch (where) {
            case HOST -> kind.word() + ":" + port;
            case CONTAINER -> name;
            case OUTSIDE -> "outside " + address + ":" + port;
        };
    }

    /** The version its image is named after, empty when it says none. */
    public String tag() {
        int colon = image.lastIndexOf(':');
        String tag = colon > image.lastIndexOf('/') ? image.substring(colon + 1) : "";
        return tag.equals("latest") ? "" : tag;
    }

    /** The door anyone who reaches the server may knock at, null for none. */
    public Door wide() {
        return doors.stream().filter(Door::everywhere).findFirst().orElse(null);
    }

    /** What the older part of Kubo calls it, null for what it does not read. */
    public Db.Instance instance() {
        if (!kind.sql()) {
            return null;
        }
        Db.Engine engine = kind == Kind.POSTGRES ? Db.Engine.POSTGRES : Db.Engine.MYSQL;
        return new Db.Instance(engine, docker() ? name : "", docker() || port == kind.port() ? 0 : port);
    }
}
