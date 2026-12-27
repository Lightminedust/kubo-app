package com.kubo.databases;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What PostgreSQL and MySQL said, read from the answers to {@link DbCommands}.
 *
 * <p>Every answer is a list of rows whose first field says what the row is: "@@db", "@@conn". Parsers keep the
 * rows they can read and leave the others out; they never throw on what a server printed.
 */
public final class Db {

    private static final ObjectMapper JSON = new ObjectMapper();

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
     * @param port      the port of its own on the host, 0 for the usual one
     */
    public record Instance(Engine engine, String container, int port) {

        public Instance(Engine engine, String container) {
            this(engine, container, 0);
        }

        public boolean docker() {
            return !container.isEmpty();
        }

        /** What to call it: its container, or the engine and its port when it is not the usual one. */
        public String label() {
            return docker() ? container : engine.word() + (port > 0 ? " :" + port : "");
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

    /**
     * One connection to the server, and what it is doing.
     *
     * @param app       the name the program gave itself, often empty
     * @param seconds   how long it has been in this state
     * @param open      how long its transaction has been open, -1 when it has none
     * @param blockedBy the connections that hold what this one waits for
     */
    public record Session(long id, String user, String database, String client, String app, String state,
                          long seconds, long open, List<Long> blockedBy, String query) {

        /** Running a query right now, as opposed to waiting for its client. */
        public boolean active() {
            String value = state.toLowerCase(Locale.ROOT);
            return value.equals("active") || value.equals("query") || value.equals("execute");
        }

        /** Holding a transaction open while doing nothing: what blocks everyone else's writes. */
        public boolean stuck() {
            return !active() && open >= 0;
        }

        public boolean blocked() {
            return !blockedBy.isEmpty();
        }

        /** How long this has been going on: the transaction when there is one, else the state. */
        public long since() {
            return stuck() ? Math.max(open, seconds) : seconds;
        }
    }

    /**
     * A query the server spent the most time on, all its runs together.
     *
     * @param rows how many rows one run gives back, -1 when the engine does not say
     */
    public record Slow(long calls, long totalMs, double meanMs, double rows, String database, String query) {
    }

    /**
     * One index of a table.
     *
     * @param uses how many times a query went through it since the statistics began, -1 when unknown
     */
    public record Index(String schema, String table, String name, long bytes, long uses, boolean unique,
                        boolean primary, String columns) {

        /** Kept up to date on every write and never read. One that forbids duplicates still does its work. */
        public boolean idle() {
            return uses == 0 && !unique && !primary;
        }
    }

    /**
     * One table, with what it takes on disk.
     *
     * @param data      its rows, and what is stored beside them
     * @param index     all its indexes together
     * @param spare     of {@code data}, what deleted and replaced rows still hold
     * @param dead      how many such rows there are, -1 when the engine does not count them
     * @param fullReads how many times it was read from one end to the other, -1 when unknown
     * @param lookups   how many times an index was used instead, -1 when unknown
     * @param cleaned   when its dead rows were last cleaned, in seconds since 1970, 0 when never
     */
    public record Table(String schema, String name, long data, long index, long rows, long spare, long dead,
                        long fullReads, long lookups, long cleaned, List<Index> indexes) {

        public long bytes() {
            return data + index;
        }

        /** Large, and mostly read whole: a query on it lacks an index. */
        public boolean readWhole() {
            return rows >= 10_000 && fullReads >= 50 && fullReads > lookups;
        }

        /** A fifth of it or more is dead rows. */
        public boolean dirty() {
            return dead >= 1_000 && dead * 5 >= Math.max(1, rows);
        }
    }

    /**
     * The tables of one database, the largest first.
     *
     * @param count how many there are in all
     * @param since when the counts of reads began, in seconds since 1970, 0 when unknown
     */
    public record Tables(List<Table> tables, long count, long bytes, long since) {

        private static final long WEEK = 7 * 86_400L;

        /** Whether reads were counted long enough for "never read" to mean anything: a week, or since the start. */
        public boolean settled(long now) {
            return since == 0 || now - since >= WEEK;
        }
    }

    /** Whether the engine measures its queries, and what it takes when it does not. */
    public enum Statistics {
        ON,
        /** Loaded already: one statement turns it on. */
        EXTENSION,
        /** Has to be loaded as the server starts. */
        RESTART,
        /** Not installed. */
        MISSING
    }

    /**
     * A server as the screen shows it.
     *
     * @param cacheHit   the share of reads answered from memory, 0 to 1, -1 when unknown
     * @param standby    true for a copy that follows another server
     * @param replicas   how many copies follow this one
     * @param preloaded  what PostgreSQL loads as it starts, as its setting writes it
     */
    public record Overview(String version, long uptimeSeconds, int maxConnections, double cacheHit, boolean standby,
                           int replicas, List<Database> databases, List<Session> sessions, List<Slow> slow,
                           Statistics statistics, String preloaded) {

        public long bytes() {
            return databases.stream().mapToLong(Database::bytes).sum();
        }

        /** The same without those connections. */
        public Overview without(Set<Long> ids) {
            List<Session> gone = sessions.stream().filter(one -> ids.contains(one.id())).toList();
            return gone.isEmpty() ? this : new Overview(version, uptimeSeconds, maxConnections, cacheHit, standby, replicas,
                    databases.stream().map(one ->
                    new Database(one.name(), one.bytes(), one.tables(), Math.max(0, one.connections() - (int) gone.stream()
                            .filter(its -> its.database().equals(one.name())).count()), one.system())).toList(),
                    sessions.stream().filter(one -> !ids.contains(one.id())).toList(), slow, statistics, preloaded);
        }

        /** The connections others wait for, in no order. */
        public Set<Long> blockers() {
            Set<Long> blockers = new java.util.HashSet<>();
            sessions.forEach(session -> blockers.addAll(session.blockedBy()));
            return blockers;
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
        double hit = -1;
        boolean standby = false;
        int replicas = 0;
        long asked = -1;
        long missed = -1;
        Statistics statistics = Statistics.MISSING;
        String preloaded = "";
        List<Database> databases = new ArrayList<>();
        List<Session> sessions = new ArrayList<>();
        List<Slow> slow = new ArrayList<>();
        Map<Long, Long> open = new HashMap<>();
        Map<Long, List<Long>> waits = new HashMap<>();
        for (String line : lines(output)) {
            String[] f = split(line, separator);
            switch (f[0]) {
                case "@@version" -> {
                    version = clean(field(f, 1));
                    max = (int) Math.max(0, number(field(f, 2)));
                    if (engine == Engine.POSTGRES) {
                        uptime = number(field(f, 3));
                        long thousandths = number(field(f, 4));
                        hit = thousandths < 0 ? -1 : thousandths / 1000.0;
                        standby = field(f, 5).equals("t");
                        replicas = (int) Math.max(0, number(field(f, 6)));
                    }
                }
                case "Uptime" -> uptime = number(field(f, 1));
                case "Innodb_buffer_pool_read_requests" -> asked = number(field(f, 1));
                case "Innodb_buffer_pool_reads" -> missed = number(field(f, 1));
                case "@@db" -> {
                    String name = field(f, 1);
                    if (!name.isEmpty()) {
                        databases.add(new Database(name, Math.max(0, number(field(f, 2))), (int) number(field(f, 3)),
                                (int) Math.max(0, number(field(f, 4))),
                                engine == Engine.MYSQL ? MYSQL_SYSTEM.contains(name.toLowerCase(Locale.ROOT))
                                        : name.equals("postgres")));
                    }
                }
                case "@@conn" -> {
                    if (f.length >= 11) {
                        sessions.add(new Session(number(field(f, 1)), field(f, 2), field(f, 3), client(field(f, 4)),
                                field(f, 5), field(f, 6), Math.max(0, number(field(f, 7))), number(field(f, 8)),
                                ids(field(f, 9)), unescape(field(f, 10)).strip()));
                    }
                }
                case "@@trx" -> open.put(number(field(f, 1)), Math.max(0, number(field(f, 2))));
                case "@@wait" -> waits.computeIfAbsent(number(field(f, 1)), id -> new ArrayList<>())
                        .add(number(field(f, 2)));
                case "@@stats" -> {
                    statistics = switch (field(f, 1)) {
                        case "on" -> Statistics.ON;
                        case "extension" -> Statistics.EXTENSION;
                        case "restart" -> Statistics.RESTART;
                        default -> Statistics.MISSING;
                    };
                    preloaded = field(f, 2);
                }
                case "@@slow" -> {
                    if (f.length >= 7) {
                        slow.add(new Slow(number(field(f, 1)), number(field(f, 2)), decimal(field(f, 3)),
                                decimal(field(f, 4)), field(f, 5), unescape(field(f, 6)).strip()));
                    }
                }
                default -> { }
            }
        }
        if (engine == Engine.MYSQL) {
            // Just started, nearly everything still comes from the disk: that says nothing yet.
            hit = asked >= 10_000 && missed >= 0 && missed <= asked ? 1 - missed / (double) asked : -1;
            // MySQL says who waits and who holds a transaction in lists of their own.
            sessions.replaceAll(one -> new Session(one.id(), one.user(), one.database(), one.client(), one.app(),
                    one.state(), one.seconds(), open.getOrDefault(one.id(), -1L),
                    List.copyOf(waits.getOrDefault(one.id(), List.of())), one.query()));
            databases.replaceAll(one -> new Database(one.name(), one.bytes(), one.tables(), (int) sessions.stream()
                    .filter(session -> session.database().equals(one.name())).count(), one.system()));
        }
        return new Overview(version, uptime, max, hit, standby, replicas, List.copyOf(databases),
                List.copyOf(sessions), List.copyOf(slow), statistics, preloaded);
    }

    /** The answer to a tables script. */
    public static Tables parseTables(Engine engine, String output) {
        char separator = separator(engine);
        List<Table> tables = new ArrayList<>();
        Map<String, List<Index>> indexes = new LinkedHashMap<>();
        Map<String, Long> uses = new HashMap<>();
        Map<String, Long> sizes = new HashMap<>();
        long count = 0;
        long bytes = 0;
        long since = 0;
        long started = 0;
        for (String line : lines(output)) {
            String[] f = split(line, separator);
            switch (f[0]) {
                case "@@table" -> {
                    if (f.length >= 11) {
                        tables.add(new Table(field(f, 1), field(f, 2), Math.max(0, number(field(f, 3))),
                                Math.max(0, number(field(f, 4))), number(field(f, 5)), Math.max(0,
                                number(field(f, 6))), number(field(f, 7)), number(field(f, 8)), number(field(f, 9)),
                                Math.max(0, number(field(f, 10))), List.of()));
                    }
                }
                case "@@all" -> {
                    count = Math.max(0, number(field(f, 1)));
                    bytes = Math.max(0, number(field(f, 2)));
                    since = Math.max(0, number(field(f, 3)));
                }
                // MySQL counts from its start, and says how long ago that was.
                case "Uptime" -> started = java.time.Instant.now().getEpochSecond() - Math.max(0, number(field(f, 1)));
                case "@@index" -> {
                    if (f.length >= 9) {
                        indexes.computeIfAbsent(field(f, 1) + "\n" + field(f, 2), key -> new ArrayList<>())
                                .add(new Index(field(f, 1), field(f, 2), field(f, 3), number(field(f, 4)),
                                        number(field(f, 5)), field(f, 6).equals("t") || field(f, 6).equals("1"),
                                        field(f, 7).equals("t") || field(f, 7).equals("1"), field(f, 8)));
                    }
                }
                case "@@uses" -> uses.put(field(f, 1) + "\n" + field(f, 2), number(field(f, 3)));
                case "@@isize" -> sizes.put(field(f, 1) + "\n" + field(f, 2), number(field(f, 3)));
                default -> { }
            }
        }
        if (engine == Engine.MYSQL) {
            indexes.values().forEach(list -> list.replaceAll(one -> new Index(one.schema(), one.table(), one.name(),
                    sizes.getOrDefault(one.table() + "\n" + one.name(), one.bytes()),
                    uses.getOrDefault(one.table() + "\n" + one.name(), one.uses()), one.unique(), one.primary(),
                    one.columns())));
        }
        tables.replaceAll(one -> {
            List<Index> own = new ArrayList<>(indexes.getOrDefault(one.schema() + "\n" + one.name(), List.of()));
            own.sort(Comparator.comparingLong(Index::bytes).reversed());
            return new Table(one.schema(), one.name(), one.data(), one.index(), one.rows(), one.spare(), one.dead(),
                    one.fullReads(), one.lookups(), one.cleaned(), List.copyOf(own));
        });
        tables.sort(Comparator.comparingLong(Table::bytes).reversed());
        return new Tables(List.copyOf(tables), Math.max(count, tables.size()), Math.max(bytes, tables.stream()
                .mapToLong(Table::bytes).sum()), Math.max(since, started));
    }

    /** True for a column whose name says it holds a secret: its values are not shown until asked. */
    public static boolean secret(String column) {
        return SECRET.matcher(column).find();
    }

    private static final Pattern SECRET = Pattern.compile(
            "(?i)passw|passphrase|(^|_)pass($|_)|pwd|secret|token|api_?key|private_?key|hash|salt|otp|cvv|iban|card_?number|credential");

    private static List<Long> ids(String text) {
        List<Long> ids = new ArrayList<>();
        for (String part : text.split(",")) {
            long id = number(part);
            if (id > 0) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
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
                return text;
            }
        }
        return "";
    }

    static char separator(Engine engine) {
        return engine == Engine.POSTGRES ? '\u001f' : '\t';
    }

    private static List<String> lines(String output) {
        return output == null ? List.of() : List.of(output.split("\r?\n"));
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
