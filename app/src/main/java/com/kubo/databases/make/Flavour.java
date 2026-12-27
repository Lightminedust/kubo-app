package com.kubo.databases.make;

import com.kubo.databases.Store.Kind;
import com.kubo.docker.ReadyMade;
import com.kubo.model.docker.Box;
import java.util.List;

/** A database that can be made: what its image is called, what it is told by its variables, and the versions people still run. */
public enum Flavour {
    POSTGRES("postgres", Kind.POSTGRES, List.of("17-alpine", "16-alpine", "15-alpine"), "POSTGRES_DB", "POSTGRES_USER", "POSTGRES_PASSWORD",
            "postgres"),
    MYSQL("mysql", Kind.MYSQL, List.of("8.4"), "MYSQL_DATABASE", "MYSQL_USER", "MYSQL_PASSWORD", "mysql"),
    MARIADB("mariadb", Kind.MYSQL, List.of("11.8", "10.11"), "MARIADB_DATABASE", "MARIADB_USER", "MARIADB_PASSWORD", "mysql"),
    MONGO("mongo", Kind.MONGO, List.of("7.0"), "MONGO_INITDB_DATABASE", "MONGO_INITDB_ROOT_USERNAME", "MONGO_INITDB_ROOT_PASSWORD", "mongodb"),
    REDIS("redis", Kind.REDIS, List.of("7.4-alpine"), "", "", "REDIS_PASSWORD", "redis"),
    VALKEY("valkey", Kind.REDIS, List.of("8.1-alpine"), "", "", "VALKEY_PASSWORD", "redis");

    private final String id;
    private final Kind kind;
    private final List<String> others;
    final String base;
    final String user;
    final String password;
    final String scheme;

    Flavour(String id, Kind kind, List<String> others, String base, String user, String password, String scheme) {
        this.id = id;
        this.kind = kind;
        this.others = others;
        this.base = base;
        this.user = user;
        this.password = password;
        this.scheme = scheme;
    }

    public ReadyMade ready() {
        return ReadyMade.of(id);
    }

    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    public String called() {
        return ready().name();
    }

    /** The versions that are proposed, the one it was tried with first. */
    public List<String> versions(Extra extra) {
        if (extra != Extra.NONE) {
            return extra.versions();
        }
        List<String> all = new java.util.ArrayList<>(List.of(ready().tag()));
        all.addAll(others);
        return all;
    }

    /** The port it answers on, inside. */
    public int port() {
        return ready().doors().get(0).inside();
    }

    /** Whether it holds databases with a name, and lets people in by theirs. */
    public boolean named() {
        return !base.isEmpty();
    }

    /** What an image is, null for what cannot be made here. */
    static Flavour of(String image) {
        String program = Box.program(image);
        for (Flavour one : values()) {
            if (Box.program(one.ready().image()).equals(program)) {
                return one;
            }
        }
        return Extra.of(image) != Extra.NONE ? POSTGRES : null;
    }

    /** What else a PostgreSQL knows, that comes in an image of its own. */
    public enum Extra {
        NONE("", "", List.of()),
        /** Looks for what is alike: pgvector. */
        VECTOR("pgvector/pgvector", "vector", List.of("pg18", "pg17", "pg16")),
        /** Points and roads: PostGIS. */
        PLACES("postgis/postgis", "postgis", List.of("18-3.6", "17-3.5", "16-3.5"));

        private final String image;
        private final String extension;
        private final List<String> versions;

        Extra(String image, String extension, List<String> versions) {
            this.image = image;
            this.extension = extension;
            this.versions = versions;
        }

        public String image() {
            return image;
        }

        /** What it is called once it is turned on in a database. */
        public String extension() {
            return extension;
        }

        List<String> versions() {
            return versions;
        }

        static Extra of(String image) {
            for (Extra one : values()) {
                if (one != NONE && Box.bare(image).equals(one.image)) {
                    return one;
                }
            }
            return NONE;
        }
    }
}
