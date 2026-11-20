package com.kubo.databases;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What PostgreSQL and MySQL said, read from the answers to {@link DbCommands}.
 *
 * <p>Every answer is a list of rows whose first field says what the row is: "@@db", "@@conn". Parsers keep the
 * rows they can read and leave the others out; they never throw on what a server printed.
 */
public final class Db {

    private Db() {
    }

    /** The two engines Kubo reads. MariaDB answers as MySQL. */
    public enum Engine {
        POSTGRES("postgres"), MYSQL("mysql");

        private final String word;

        Engine(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * One database server Kubo found.
     *
     * @param container the Docker container it runs in, empty when it runs on the host
     */
    public record Instance(Engine engine, String container) {

        public boolean docker() {
            return !container.isEmpty();
        }

        public String label() {
            return engine.word() + (docker() ? " · " + container : " · host");
        }
    }

    /**
     * One database.
     *
     * @param tables -1 when the engine does not say
     * @param system true for what the engine keeps for itself: mysql, sys, information_schema
     */
    public record Database(String name, long bytes, int tables, int connections, boolean system) {
    }

    /** One connection to the server, and what it is doing. */
    public record Session(long id, String user, String database, String client, String state, long seconds,
                          String query) {

        /** Running a query right now, as opposed to waiting for its client. */
        public boolean active() {
            String value = state.toLowerCase(Locale.ROOT);
            return value.equals("active") || value.equals("query") || value.equals("execute");
        }

        /** Holding a transaction open while doing nothing: what blocks everyone else's writes. */
        public boolean stuck() {
            return state.toLowerCase(Locale.ROOT).startsWith("idle in transaction");
        }
    }

    /** A query the server spent the most time on, all its runs together. */
    public record Slow(long calls, long totalMs, double meanMs, String query) {
    }

    /** One table, with what it takes on disk, its indexes included. */
    public record Table(String schema, String name, long bytes, long rows) {
    }

    /**
     * A server as the screen shows it.
     *
     * @param slowAvailable false when the engine keeps no statistics on queries
     */
    public record Overview(String version, long uptimeSeconds, int maxConnections, List<Database> databases,
                           List<Session> sessions, List<Slow> slow, boolean slowAvailable) {

        public long bytes() {
            return databases.stream().mapToLong(Database::bytes).sum();
        }
    }

    private static final Set<String> MYSQL_SYSTEM = Set.of("mysql", "sys", "information_schema",
            "performance_schema");

    /** The answer to an overview script, from either engine. */
    public static Overview parseOverview(Engine engine, String output) {
        char separator = separator(engine);
        String version = "";
        long uptime = -1;
        int max = 0;
        List<Database> databases = new ArrayList<>();
        List<Session> sessions = new ArrayList<>();
        List<Slow> slow = new ArrayList<>();
        boolean slowSeen = false;
        for (String line : lines(output)) {
            String[] f = split(line, separator);
            switch (f[0]) {
                case "@@version" -> {
                    version = clean(field(f, 1));
                    if (engine == Engine.POSTGRES) {
                        uptime = number(field(f, 2));
                        max = (int) number(field(f, 3));
                    } else {
                        max = (int) number(field(f, 2));
                    }
                }
                case "Uptime" -> uptime = number(field(f, 1));
                case "@@db" -> {
                    if (f.length >= 4) {
                        String name = field(f, 1);
                        databases.add(new Database(name, number(field(f, 2)),
                                engine == Engine.MYSQL ? (int) number(field(f, 3)) : -1,
                                engine == Engine.POSTGRES ? (int) number(field(f, 3)) : 0,
                                engine == Engine.MYSQL ? MYSQL_SYSTEM.contains(name.toLowerCase(Locale.ROOT))
                                        : name.equals("postgres")));
                    }
                }
                case "@@conn" -> {
                    if (f.length >= 8) {
                        sessions.add(new Session(number(field(f, 1)), field(f, 2), field(f, 3), client(field(f, 4)),
                                field(f, 5), Math.max(0, number(field(f, 6))), unescape(field(f, 7)).strip()));
                    }
                }
                case "@@slow" -> {
                    slowSeen = true;
                    if (f.length >= 5) {
                        slow.add(new Slow(number(field(f, 1)), number(field(f, 2)), decimal(field(f, 3)),
                                unescape(field(f, 4)).strip()));
                    }
                }
                case "@@slow-on" -> slowSeen = true;
                default -> { }
            }
        }
        if (engine == Engine.MYSQL) {
            // MySQL does not count connections per database: the list of them does.
            List<Database> counted = new ArrayList<>();
            for (Database database : databases) {
                int count = (int) sessions.stream().filter(session -> session.database().equals(database.name()))
                        .count();
                counted.add(new Database(database.name(), database.bytes(), database.tables(), count,
                        database.system()));
            }
            databases = counted;
        }
        return new Overview(version, uptime, max, List.copyOf(databases), List.copyOf(sessions), List.copyOf(slow),
                slowSeen);
    }

    /** The answer to a tables script. */
    public static List<Table> parseTables(Engine engine, String output) {
        char separator = separator(engine);
        List<Table> tables = new ArrayList<>();
        for (String line : lines(output)) {
            String[] f = split(line, separator);
            if (f[0].equals("@@table") && f.length >= 5) {
                tables.add(new Table(field(f, 1), field(f, 2), number(field(f, 3)), Math.max(-1,
                        number(field(f, 4)))));
            }
        }
        return List.copyOf(tables);
    }

    /** The first line where the engine says what went wrong, or empty when it did not complain. */
    public static String problem(String error) {
        if (error == null) {
            return "";
        }
        for (String line : error.split("\\R")) {
            String text = line.strip();
            if (text.startsWith("psql: error:")) {
                return text.substring("psql: error:".length()).strip();
            }
            if (text.startsWith("psql:") || text.startsWith("ERROR") || text.contains("ERROR ")
                    || text.startsWith("FATAL") || text.startsWith("Error response from daemon")) {
                if (text.contains("pg_stat_statements") || text.contains("events_statements_summary")
                        || text.contains("total_exec_time") || text.contains("total_time")) {
                    continue;
                }
                return text;
            }
        }
        return "";
    }

    static char separator(Engine engine) {
        return engine == Engine.POSTGRES ? '\u001f' : '\t';
    }

    private static List<String> lines(String output) {
        return output == null ? List.of() : List.of(output.split("\\R"));
    }

    private static String[] split(String line, char separator) {
        return line.split(java.util.regex.Pattern.quote(String.valueOf(separator)), -1);
    }

    private static String field(String[] fields, int index) {
        return index < fields.length ? fields[index] : "";
    }

    /** MySQL's batch mode writes a tab, a newline and a backslash inside a value as \t, \n and \\. */
    static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                out.append(switch (next) {
                    case 'n', 't', 'r' -> ' ';
                    case '0' -> ' ';
                    default -> next;
                });
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** "PostgreSQL 16.2 (Debian 16.2-1) on x86_64…" becomes "16.2"; MySQL's "8.0.36-0ubuntu0" stays as is. */
    static String clean(String version) {
        String text = version.strip();
        if (text.startsWith("PostgreSQL ")) {
            text = text.substring("PostgreSQL ".length());
        }
        int space = text.indexOf(' ');
        return space < 0 ? text : text.substring(0, space);
    }

    private static String client(String host) {
        if (host.isBlank()) {
            return "local";
        }
        // MySQL writes the client's port after a colon: the address is what matters.
        int colon = host.lastIndexOf(':');
        return colon > 0 && host.indexOf(':') == colon ? host.substring(0, colon) : host;
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            try {
                return Math.round(Double.parseDouble(text.strip()));
            } catch (NumberFormatException again) {
                return -1;
            }
        }
    }

    private static double decimal(String text) {
        try {
            return Double.parseDouble(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
