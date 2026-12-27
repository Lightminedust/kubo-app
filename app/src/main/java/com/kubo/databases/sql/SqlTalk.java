package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.Pipe;
import com.kubo.databases.Db;
import com.kubo.databases.Db.Engine;
import com.kubo.databases.DbCommands;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlText.Act;
import com.kubo.databases.sql.SqlText.Statement;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * What Kubo asks one PostgreSQL or one MySQL, and what it does to it. A row that is changed can be put back as it was; what somebody
 * writes by hand is done in a transaction that is kept or taken back once they saw what it changes.
 *
 * <p>Methods block: they are called off the window's thread. A line is kept open for each database that is looked at, and one more for
 * what is written by hand, so that what is held there holds nothing else.
 */
public final class SqlTalk implements AutoCloseable {

    /** It wants a password, or refused the one it was given. */
    public static final class Locked extends RuntimeException {
        Locked(String why) {
            super(why);
        }
    }

    /** What is started at the other end. */
    public enum Tool {
        /** One session, asked one thing after the other. */
        LINE,
        /** Does what a file of statements says. */
        LOAD,
        /** The same for a copy pg_dump made in its own way. */
        RESTORE,
        /** Writes a whole database out. */
        SAVE,
        /** The same without its rows. */
        SHAPE
    }

    /** What starts one for one of its databases, null for its own. */
    @FunctionalInterface
    public interface Way {
        Pipe open(String database, Tool tool) throws IOException;
    }

    /** What is run on the server to reach one of its databases. */
    public static String command(Db.Instance instance, String database, Tool tool) {
        return SqlCommands.line(instance, database, tool);
    }

    /** The same for one that is elsewhere: its password is the first line it is given. @param container whose client is used, empty for none */
    public static String command(com.kubo.databases.Elsewhere.Place place, String database, String container, Tool tool) {
        return SqlCommands.far(place, database, container, tool);
    }

    /** @param text what is looked for: words, or a condition on a column; empty for every row */
    public record Look(String text, String sort, boolean down) {
        public static final Look ALL = new Look("", "", false);
    }

    /**
     * Some rows of a table.
     *
     * @param tells what tells each from the others, empty when nothing does
     * @param where the condition they meet, empty for none
     */
    public record Page(Table table, Look look, String where, List<List<String>> rows, List<List<String>> tells, boolean more) {
    }

    /** What puts back what was changed. */
    public record Undo(String database, String words, List<String> statements) {
    }

    /** @param held it waits to be kept or taken back */
    public record Ran(SqlAnswer answer, boolean held) {
    }

    /** How many rows are read at once. */
    public static final int PAGE = 200;
    private static final int COUNTED = 200_000;
    /** Up to this many bytes a table is counted rather than guessed. */
    private static final long SMALL = 6L << 20;
    private static final int COUNTED_AT_ONCE = 120;
    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final Duration LONG = Duration.ofMinutes(30);
    private static final Pattern CONDITION = Pattern.compile("(?is)^\\s*[\"`]?([\\w$]+)[\"`]?\\s*(::\\s*\\w+\\s*)?(->>?.*)?(=|<|>|!=|~|\\bis\\b|\\bin\\b|\\blike\\b|\\bilike\\b"
            + "|\\bbetween\\b|\\bnot\\b).+");

    private final Engine engine;
    private final Way way;
    /** What the server calls the line of what is written by hand, 0 while there is none. */
    private volatile long handId;
    /** Kubo's own connections to a MySQL, which cannot be told by a name of theirs. */
    private final Set<Long> own = ConcurrentHashMap.newKeySet();
    private volatile boolean halted;
    /** How the same is reached in a shell, for the journal. */
    private final String shell;
    private final CommandService journal;
    private final Map<String, SqlLine> lines = new ConcurrentHashMap<>();
    private volatile SqlLine hand;
    private String handOf = "";
    private boolean holds;
    private boolean typed;
    /** Something was set by hand, for as long as the line lasts. */
    private boolean set;
    private volatile boolean closed;
    private final SqlSeats seats;

    public SqlTalk(Engine engine, Way way, String shell, CommandService journal) {
        this(engine, way, shell, journal, new SqlSeats());
    }

    /** @param seats shared by all that are asked through the same server */
    public SqlTalk(Engine engine, Way way, String shell, CommandService journal, SqlSeats seats) {
        this.seats = seats;
        this.engine = engine;
        this.way = way;
        this.shell = shell;
        this.journal = journal;
    }

    public Engine engine() {
        return engine;
    }

    // The lines

    private SqlLine opened(String database) {
        seats.room();
        try {
            SqlLine line = new SqlLine(engine, way.open(database, Tool.LINE));
            seats.used(line);
            List<String> first = engine == Engine.POSTGRES ? List.of("set statement_timeout = '30min'; set lock_timeout = '6s'")
                    : List.of("set session lock_wait_timeout = 6", "set session innodb_lock_wait_timeout = 6",
                    "set session group_concat_max_len = 1000000",
                    // Sizes are those of now on MySQL 8; MariaDB does not know the word.
                    "set session information_schema_stats_expiry = 0");
            for (String one : first) {
                line.ask(one, WAIT);
            }
            if (engine == Engine.MYSQL) {
                own.add(figure(line.ask("select connection_id()", WAIT).one(), 0));
            }
            return line;
        } catch (IOException refused) {
            String why = refused.getMessage() == null ? t("no answer") : refused.getMessage();
            if (SqlLine.locked(why)) {
                throw new Locked(why);
            }
            throw new IllegalStateException(why, refused);
        }
    }

    private SqlLine line(String database) {
        if (closed) {
            throw new IllegalStateException(t("cancelled"));
        }
        String key = database == null ? "" : database;
        SqlLine its = lines.get(key);
        if (its == null || !its.open()) {
            its = opened(database);
            SqlLine before = lines.put(key, its);
            if (before != null) {
                before.close();
            }
        } else {
            seats.used(its);
        }
        return its;
    }

    /** Every line but the one of this database: one that is open keeps the database from being renamed or dropped. */
    private void leave(String database) {
        lines.entrySet().removeIf(one -> {
            if (one.getKey().equals(database)) {
                one.getValue().close();
                return true;
            }
            return false;
        });
        if (handOf.equals(database) && hand != null) {
            hand.close();
            hand = null;
        }
    }

    @Override
    public void close() {
        closed = true;
        lines.values().forEach(SqlLine::close);
        lines.clear();
        SqlLine its = hand;
        if (its != null) {
            its.close();
        }
    }

    /** How many lines are open. */
    public int lines() {
        SqlLine its = hand;
        return (int) lines.values().stream().filter(SqlLine::open).count() + (its != null && its.open() ? 1 : 0);
    }

    /** Whether what it said is that nobody comes in this way without another password. */
    public static boolean locked(String said) {
        return said != null && SqlLine.locked(said);
    }

    /** Another password or another user from now on: the lines there are were opened with the one before. */
    public void again() {
        lines.values().forEach(SqlLine::close);
        lines.clear();
    }

    /** One question that changes nothing. Asked again once when the line had gone. */
    private SqlAnswer read(String database, String statement) {
        for (int i = 0; ; i++) {
            boolean had = lines.containsKey(database == null ? "" : database);
            try {
                // Said to be of Kubo, so that it does not come out among the queries of the programs.
                SqlAnswer answer = line(database).ask(statement.startsWith("select ") ? "select /* kubo */ " + statement.substring(7) : statement,
                        WAIT);
                if (answer.refused()) {
                    throw new IllegalStateException(answer.wrong());
                }
                return answer;
            } catch (IOException broken) {
                if (i > 0 || !had || closed) {
                    throw new IllegalStateException(broken.getMessage(), broken);
                }
            }
        }
    }

    /** The same for what may not be there in this version: nothing rather than a refusal. */
    private List<List<String>> maybe(String database, String statement) {
        try {
            return read(database, statement).rows();
        } catch (Locked locked) {
            throw locked;
        } catch (IllegalStateException unknown) {
            return List.of();
        }
    }

    private void note(Instant at, String database, String statement, String why, boolean byHand) {
        if (journal != null) {
            journal.add(new CommandEntry(at, shell + (database == null || database.isEmpty() ? "" : " " + database) + "  "
                    + SqlText.masked(engine, statement), false, why.isEmpty() ? 0 : 1, "", why, Duration.between(at, Instant.now())),
                    CommandService.Origin.DATABASES, byHand);
        }
    }

    // What there is

    public List<String> databases() {
        return read(null, SqlCommands.databases(engine)).rows().stream().map(one -> one.get(0)).toList();
    }

    public Scheme scheme(String database) {
        Instant at = Instant.now();
        List<List<String>> tables = read(database, SqlCommands.tables(engine, database)).rows();
        Map<String, List<Column>> columns = new HashMap<>();
        for (List<String> one : read(database, SqlCommands.columns(engine, database)).rows()) {
            String choices = one.get(7) == null ? "" : one.get(7);
            columns.computeIfAbsent(one.get(0), id -> new ArrayList<>()).add(new Column(one.get(1), one.get(2), yes(one.get(3)), plain(one.get(4)),
                    "counted".equals(one.get(5)) ? Made.COUNTED : "computed".equals(one.get(5)) ? Made.COMPUTED : Made.NO, plain(one.get(6)),
                    !choices.isEmpty() ? List.of(choices.split(SqlCommands.AND)) : choices(one.get(2))));
        }
        Map<String, List<Link>> links = new HashMap<>();
        Map<String, List<String>> keys = new HashMap<>();
        for (List<String> one : read(database, SqlCommands.keys(engine, database)).rows()) {
            List<String> its = List.of(plain(one.get(3)).split(SqlCommands.AND));
            if (one.get(1).equals("p")) {
                keys.put(one.get(0), its);
            } else if (!plain(one.get(5)).isEmpty()) {
                links.computeIfAbsent(one.get(0), id -> new ArrayList<>()).add(new Link(one.get(2), its, plain(one.get(4)), one.get(5),
                        List.of(plain(one.get(6)).split(SqlCommands.AND)), gone(plain(one.get(7)))));
            }
        }
        List<Table> all = new ArrayList<>();
        for (List<String> one : tables) {
            String id = one.get(0);
            all.add(new Table(plain(one.get(1)), one.get(2), kind(one.get(3)), figure(one.get(4), -1), figure(one.get(5), 0), plain(one.get(6)),
                    columns.getOrDefault(id, List.of()), links.getOrDefault(id, List.of()), keys.getOrDefault(id, List.of())));
        }
        note(at, database, "schema", "", false);
        return new Scheme(database, counted(database, all), tables.size() >= SqlCommands.TABLES);
    }

    /** The small ones counted for good, which costs nothing; the others keep what the database guesses. */
    private List<Table> counted(String database, List<Table> all) {
        List<Table> small = all.stream().filter(one -> one.kind() == Kind.TABLE && one.bytes() < SMALL).limit(COUNTED_AT_ONCE).toList();
        if (small.isEmpty()) {
            return all;
        }
        Map<Table, Long> rows = new java.util.IdentityHashMap<>();
        maybe(database, SqlCommands.counted(engine, small)).forEach(one -> rows.put(small.get((int) figure(one.get(0), 0)), figure(one.get(1), -1)));
        return all.stream().map(one -> rows.containsKey(one) ? one.weighed(rows.get(one), one.bytes()) : one).toList();
    }

    private static Kind kind(String said) {
        return switch (said) {
            case "v", "VIEW", "SYSTEM VIEW" -> Kind.VIEW;
            case "m" -> Kind.STORED;
            case "f" -> Kind.FOREIGN;
            default -> Kind.TABLE;
        };
    }

    /** What happens to those that lead to a row that goes, in the words of SQL. */
    private static String gone(String said) {
        return switch (said) {
            case "c", "CASCADE" -> "cascade";
            case "n", "SET NULL" -> "set null";
            case "d", "SET DEFAULT" -> "set default";
            default -> "";
        };
    }

    /** The values of an enum of MySQL, out of its type. */
    private static List<String> choices(String type) {
        if (!type.toLowerCase(java.util.Locale.ROOT).startsWith("enum(")) {
            return List.of();
        }
        return SqlText.cut(Engine.MYSQL, type).stream().filter(one -> one.kind() == SqlText.Kind.TEXT)
                .map(one -> one.text().substring(1, one.text().length() - 1).replace("''", "'")).toList();
    }

    private static boolean yes(String said) {
        return "t".equals(said) || "1".equals(said);
    }

    private static String plain(String said) {
        return said == null ? "" : said;
    }

    static long figure(String said, long none) {
        try {
            return said == null || said.isEmpty() ? none : (long) Double.parseDouble(said);
        } catch (NumberFormatException e) {
            return none;
        }
    }

    // Rows

    /** The condition somebody means: what they wrote when it is one, or their words in any column. */
    public String where(Table table, String text) {
        String its = text.strip();
        if (its.isEmpty()) {
            return "";
        }
        java.util.regex.Matcher condition = CONDITION.matcher(its);
        if (condition.matches() && table.column(condition.group(1)) != null) {
            List<SqlText.Token> tokens = SqlText.cut(engine, its);
            String why = SqlText.unfinished(tokens);
            if (!why.isEmpty() || tokens.stream().anyMatch(one -> one.sign(";"))) {
                throw new IllegalStateException(why.isEmpty() ? t("one condition, without a semicolon") : why);
            }
            return its;
        }
        return SqlCommands.holding(engine, table, its);
    }

    public Page page(String database, Table table, Look look, long from) {
        String where = where(table, look.text());
        int tells = SqlCommands.tells(engine, table).size();
        List<List<String>> all = read(database, SqlCommands.page(engine, table, where, look.sort(), look.down(), from, PAGE + 1)).rows();
        List<List<String>> rows = new ArrayList<>();
        List<List<String>> keys = new ArrayList<>();
        for (List<String> one : all.subList(0, Math.min(PAGE, all.size()))) {
            keys.add(one.subList(0, tells));
            rows.add(one.subList(tells, one.size()));
        }
        return new Page(table, look, where, rows, keys, all.size() > PAGE);
    }

    /** How many rows meet it, counted up to a limit; beyond, minus that limit. */
    public long count(String database, Table table, String where) {
        long many = figure(read(database, "select count(*) from (select 1 from " + SqlCommands.whole(engine, table)
                + (where.isEmpty() ? "" : " where " + where)
                + " limit " + (COUNTED + 1) + ") counted").one(), 0);
        return many > COUNTED ? -COUNTED : many;
    }

    /** Every value of one row, whole. Null when it is not there any more. */
    public List<String> row(String database, Table table, List<String> tell) {
        List<List<String>> rows = read(database, SqlCommands.row(engine, table, tell)).rows();
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** The values a column holds most, with how many times each. */
    public List<List<String>> common(String database, Table table, Column column) {
        String name = SqlCommands.said(engine, column, false);
        return read(database, "select v, count(*) from (select " + name + " as v from " + SqlCommands.whole(engine, table)
                + " limit 50000) some group by v "
                + "order by 2 desc limit 12").rows();
    }

    // What it does and what it weighs

    /** What it says of itself: its databases, who is connected, what it spent its time on. */
    public Db.Overview overview() {
        StringBuilder said = new StringBuilder();
        String script = DbCommands.overview(engine);
        if (engine == Engine.POSTGRES) {
            List<String> how = read(null, "select position('pg_stat_statements' in current_setting('shared_preload_libraries')) > 0, "
                    + "to_regclass('pg_stat_statements') is not null, exists (select 1 from pg_available_extensions where name = 'pg_stat_statements'), "
                    + "current_setting('server_version_num')::int >= 130000, current_setting('shared_preload_libraries')").rows().get(0);
            boolean on = yes(how.get(0)) && yes(how.get(1));
            String spent = yes(how.get(3)) ? "s.total_exec_time" : "s.total_time";
            script = script.lines().filter(one -> !one.startsWith("\\") && !one.contains("\\gset") && !one.contains(":'")
                    && (!one.contains("'@@slow'") || on && one.contains(spent))).collect(java.util.stream.Collectors.joining("\n"));
            said.append(String.join("\u001f", "@@stats", on ? "on" : !yes(how.get(2)) ? "missing" : yes(how.get(0)) ? "extension" : "restart",
                    plain(how.get(4)))).append('\n');
        }
        return Db.parseOverview(engine, said + script(null, script)).without(own);
    }

    /** The largest tables of a database, what they hold for nothing, and how often each index was read. */
    public Db.Tables weights(String database) {
        return Db.parseTables(engine, script(database, DbCommands.tables(engine, database)));
    }

    /** Several questions, one on each line, answered as the client of the database would have written it. What is not known here is left out. */
    private String script(String database, String script) {
        String between = engine == Engine.POSTGRES ? "\u001f" : "\t";
        StringBuilder all = new StringBuilder();
        for (String one : script.lines().filter(line -> !line.isBlank()).toList()) {
            for (List<String> row : maybe(database, one.strip().replaceAll(";$", ""))) {
                all.append(String.join(between, row.stream().map(value -> plain(value).replaceAll("[\r\n\t]+", " ")).toList())).append('\n');
            }
        }
        return all.toString();
    }

    /** Ends a connection for good. */
    public void end(long id) {
        acts(null, DbCommands.end(engine, id));
    }

    /** Stops the query it runs, and leaves the connection. */
    public void cancel(long id) {
        acts(null, DbCommands.cancel(engine, id));
    }

    /** Takes away for good what deleted rows still hold. */
    public void clean(String database, Table table) {
        acts(database, DbCommands.clean(engine, table.schema().isEmpty() ? database : table.schema(), table.name()));
    }

    public void dropIndex(String database, Db.Index index) {
        acts(database, DbCommands.dropIndex(engine, index));
    }

    private void acts(String database, String script) {
        script.lines().filter(one -> !one.isBlank()).forEach(one -> act(database, one.strip().replaceAll(";$", ""), false));
    }

    // Changing rows

    /** Changes these columns of one row. */
    public Undo change(String database, Table table, List<String> tell, Map<String, String> values) {
        List<String> before = row(database, table, tell);
        if (before == null) {
            throw new IllegalStateException(t("this row is not there any more"));
        }
        Map<String, String> back = new LinkedHashMap<>();
        values.keySet().forEach(name -> back.put(name, before.get(table.columns().indexOf(table.column(name)))));
        List<String> after = new ArrayList<>(tell);
        for (int i = 0; i < table.key().size(); i++) {
            if (values.containsKey(table.key().get(i))) {
                after.set(i, values.get(table.key().get(i)));
            }
        }
        // A row without a key is found by where it lies, which a change moves.
        String moved = one(database, update(table, tell, values), table.key().isEmpty());
        return new Undo(database, t("changed"), List.of(update(table, table.key().isEmpty() ? List.of(moved) : after, back)));
    }

    private String update(Table table, List<String> tell, Map<String, String> values) {
        List<String> all = new ArrayList<>();
        values.forEach((name, value) -> all.add(SqlText.name(engine, name) + " = " + SqlCommands.value(engine, table.column(name), value)));
        return "update " + SqlCommands.whole(engine, table) + " set " + String.join(", ", all) + " where " + SqlCommands.itself(engine, table, tell);
    }

    /** @param values the columns that are given; the others take what they take by themselves */
    public Undo add(String database, Table table, Map<String, String> values) {
        String into = insert(table, values);
        if (engine == Engine.POSTGRES) {
            List<String> tells = SqlCommands.tells(engine, table);
            SqlAnswer answer = act(database, into + (tells.isEmpty() ? "" : " returning " + String.join(", ", tells)), false);
            return tells.isEmpty() || answer.rows().isEmpty() ? null : new Undo(database, t("added"), List.of(remove(table, answer.rows().get(0))));
        }
        act(database, into, false);
        List<String> tell = new ArrayList<>();
        for (String key : table.key()) {
            String its = values.get(key);
            tell.add(its != null ? its : table.column(key).made() == Made.COUNTED ? read(database, "select last_insert_id()").one() : null);
        }
        return tell.isEmpty() || tell.contains(null) ? null : new Undo(database, t("added"), List.of(remove(table, tell)));
    }

    private String insert(Table table, Map<String, String> values) {
        String whole = SqlCommands.whole(engine, table);
        if (values.isEmpty()) {
            return "insert into " + whole + (engine == Engine.POSTGRES ? " default values" : " () values ()");
        }
        List<String> all = new ArrayList<>();
        values.forEach((name, value) -> all.add(SqlCommands.value(engine, table.column(name), value)));
        boolean counted = engine == Engine.POSTGRES && values.keySet().stream().anyMatch(name -> table.column(name).made() == Made.COUNTED
                && table.column(name).byDefault().isEmpty());
        return "insert into " + whole + " (" + SqlText.names(engine, List.copyOf(values.keySet())) + ")" + (counted ? " overriding system value" : "")
                + " values (" + String.join(", ", all) + ")";
    }

    public Undo remove(String database, Table table, List<String> tell) {
        List<String> before = row(database, table, tell);
        if (before == null) {
            throw new IllegalStateException(t("this row is not there any more"));
        }
        one(database, remove(table, tell), false);
        Map<String, String> back = new LinkedHashMap<>();
        for (int i = 0; i < before.size(); i++) {
            if (table.columns().get(i).made() != Made.COMPUTED) {
                back.put(table.columns().get(i).name(), before.get(i));
            }
        }
        return new Undo(database, t("deleted"), List.of(insert(table, back)));
    }

    private String remove(Table table, List<String> tell) {
        return "delete from " + SqlCommands.whole(engine, table) + " where " + SqlCommands.itself(engine, table, tell);
    }

    /** Does what is about one row, and takes it back when it was about more. Gives where the row lies now when that is asked for. */
    private String one(String database, String statement, boolean where) {
        SqlLine line = line(database);
        Instant at = Instant.now();
        try {
            line.ask("begin", WAIT);
            SqlAnswer answer = line.ask(statement + (where && engine == Engine.POSTGRES ? " returning ctid::text" : ""), WAIT);
            String why = answer.refused() ? answer.wrong() : answer.touched() > 1 ? t("it is about {0} rows, not one", answer.touched()) : "";
            line.ask(why.isEmpty() ? "commit" : "rollback", WAIT);
            note(at, database, statement, why, false);
            if (!why.isEmpty()) {
                throw new IllegalStateException(why);
            }
            return answer.one();
        } catch (IOException broken) {
            note(at, database, statement, broken.getMessage(), false);
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    public void undo(Undo undo) {
        all(undo.database(), undo.statements());
    }

    /** Several statements, all of them or none. */
    public void all(String database, List<String> statements) {
        SqlLine line = line(database);
        Instant at = Instant.now();
        String now = "";
        try {
            line.ask("begin", WAIT);
            for (String one : statements) {
                now = one;
                SqlAnswer answer = line.ask(one, LONG);
                if (answer.refused()) {
                    line.ask("rollback", WAIT);
                    note(at, database, one, answer.wrong(), false);
                    throw new IllegalStateException(answer.wrong());
                }
            }
            SqlAnswer kept = line.ask("commit", LONG);
            note(at, database, statements.size() == 1 ? now : statements.size() + " × " + now, kept.wrong(), false);
            if (kept.refused()) {
                throw new IllegalStateException(kept.wrong());
            }
        } catch (IOException broken) {
            note(at, database, now, broken.getMessage(), false);
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    /** One statement that is not about rows, such as one that makes a table or an index. */
    public SqlAnswer act(String database, String statement, boolean byHand) {
        Instant at = Instant.now();
        try {
            SqlAnswer answer = line(database).ask(statement, LONG);
            note(at, database, statement, answer.wrong(), byHand);
            if (answer.refused()) {
                throw new IllegalStateException(answer.wrong());
            }
            return answer;
        } catch (IOException broken) {
            note(at, database, statement, broken.getMessage(), byHand);
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    /** One that is about a whole database: nobody of Kubo may be in it. */
    public void about(String database, String statement) {
        leave(database);
        // The one it opens by itself may be this very one: PostgreSQL drops none from the inside.
        String from = engine != Engine.POSTGRES ? null : database.equals("postgres") ? "template1" : "postgres";
        // A line that was just closed may not be gone at the other end yet.
        String others = "select pg_terminate_backend(pid) from pg_stat_activity where application_name = 'kubo' and pid <> pg_backend_pid() and datname = "
                + SqlText.value(engine, database);
        if (engine == Engine.POSTGRES) {
            maybe(null, others);
        }
        try {
            act(null, statement, false);
        } catch (IllegalStateException refused) {
            if (from == null || !refused.getMessage().contains("currently open")) {
                throw refused;
            }
            leave("");
            maybe(from, others);
            act(from, statement, false);
        }
    }

    /** Every row of what is asked, as it comes, on a line of its own. */
    public SqlAnswer each(String database, String query, Consumer<List<String>> row) {
        SqlLine line = opened(database);
        Instant at = Instant.now();
        try (line) {
            if (engine == Engine.POSTGRES) {
                // psql then goes through what it is asked by steps, instead of holding all of it.
                line.ask("\\set FETCH_COUNT 2000\nselect 1", WAIT);
            }
            SqlAnswer answer = line.ask(query, LONG, row);
            note(at, database, query, answer.wrong(), false);
            if (answer.refused()) {
                throw new IllegalStateException(answer.wrong());
            }
            return answer;
        } catch (IOException broken) {
            note(at, database, query, broken.getMessage(), false);
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    /** Sends one statement of many. */
    @FunctionalInterface
    public interface Send {
        /** @param from the first row it is about @return how many rows it was about */
        long apply(String statement, long from);
    }

    /**
     * Many statements on a line of their own, all of them or none.
     *
     * @param first what makes the table they are for: MySQL keeps it whatever happens next, so it is taken away when nothing came of it
     */
    void together(String database, List<String> first, Consumer<Send> all) {
        SqlLine line = opened(database);
        Instant at = Instant.now();
        String[] now = {""};
        try (line) {
            line.ask("begin", WAIT);
            try {
                for (String one : first) {
                    now[0] = one;
                    refused(line.ask(one, LONG), 0);
                }
                all.accept((statement, from) -> {
                    now[0] = statement;
                    try {
                        SqlAnswer answer = line.ask(statement, LONG);
                        refused(answer, from);
                        if (engine == Engine.MYSQL && answer.touched() < 0) {
                            throw new IllegalStateException(from > 0 ? t("from row {0} on: {1}", from, t("refused")) : t("refused"));
                        }
                        return answer.touched();
                    } catch (IOException broken) {
                        throw new IllegalStateException(broken.getMessage(), broken);
                    }
                });
                refused(line.ask("commit", LONG), 0);
                note(at, database, now[0], "", false);
            } catch (RuntimeException stopped) {
                String why = stopped.getMessage() == null ? "" : stopped.getMessage();
                note(at, database, now[0], why, false);
                if (line.open()) {
                    line.ask("rollback", WAIT);
                    if (engine == Engine.MYSQL && !first.isEmpty()) {
                        line.ask(first.get(0).replaceFirst("(?s)^create table (\\S+) .*", "drop table if exists $1"), WAIT);
                    }
                }
                throw stopped;
            }
        } catch (IOException broken) {
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    private static void refused(SqlAnswer answer, long from) {
        if (answer.refused()) {
            throw new IllegalStateException(from > 0 ? t("from row {0} on: {1}", from, answer.wrong()) : answer.wrong());
        }
    }

    // By hand

    private static final Set<String> ROWS = Set.of("select", "with", "values", "table");

    /** Whether something waits to be kept or taken back. */
    public boolean holds() {
        return holds;
    }

    /**
     * Sends what somebody wrote. What it changes is held back until they say so, where the engine can.
     *
     * @param most how many rows are brought
     */
    public Ran run(String database, Statement statement, int most) {
        Instant at = Instant.now();
        String text = statement.text();
        Act act = statement.act();
        String first = SqlText.word(statement.tokens(), 0);
        halted = false;
        SqlLine line = null;
        try {
            line = hand(database);
            line.hold(true);
            if (halted) {
                throw new IllegalStateException(t("cancelled"));
            }
            if (act == Act.SESSION) {
                typed = first.equals("begin") || first.equals("start") || typed && !Set.of("commit", "rollback", "end", "abort").contains(first);
                holds = holds && typed;
            }
            SqlAnswer answer;
            if (act == Act.READ && engine == Engine.POSTGRES && ROWS.contains(first)) {
                answer = some(line, text, most);
            } else if (act == Act.READ || act == Act.SESSION) {
                answer = cut(guarded(line, text), most);
            } else if (typed || statement.alone() || engine == Engine.MYSQL && act != Act.WRITE) {
                answer = guarded(line, text);
            } else {
                if (!holds) {
                    line.ask("begin", WAIT);
                    holds = true;
                    answer = guarded(line, text);
                    if (answer.refused() || answer.touched() == 0 && act == Act.WRITE) {
                        line.ask("rollback", WAIT);
                        holds = false;
                    }
                } else {
                    answer = guarded(line, text);
                }
                note(at, database, text, answer.wrong(), true);
                return new Ran(cut(answer, most), holds && !answer.refused());
            }
            note(at, database, text, answer.wrong(), true);
            return new Ran(answer, false);
        } catch (IOException broken) {
            holds = false;
            typed = false;
            note(at, database, text, broken.getMessage(), true);
            throw new IllegalStateException(broken.getMessage(), broken);
        } finally {
            if (line != null) {
                // What was set for the session goes with its line.
                set |= act == Act.SESSION;
                line.hold(holds || typed || set);
            }
        }
    }

    /** One that is refused does not take what was done before with it. */
    private SqlAnswer guarded(SqlLine line, String text) throws IOException {
        boolean inside = engine == Engine.POSTGRES && (holds || typed);
        if (inside) {
            line.ask("savepoint kubo", WAIT);
        }
        SqlAnswer answer = line.ask(text, LONG);
        if (inside && answer.refused()) {
            line.ask("rollback to savepoint kubo", WAIT);
        }
        return answer;
    }

    private static SqlAnswer cut(SqlAnswer answer, int most) {
        return answer.rows().size() <= most ? answer : answer.rows(answer.rows().subList(0, most), true);
    }

    /** The first rows only: the server does not go through the others. */
    private SqlAnswer some(SqlLine line, String text, int most) throws IOException {
        boolean own = !holds && !typed;
        line.ask(own ? "begin" : "savepoint kubo", WAIT);
        SqlAnswer made = line.ask("declare kubo no scroll cursor for\n" + text, LONG);
        if (made.refused()) {
            line.ask(own ? "rollback" : "rollback to savepoint kubo", WAIT);
            return made.under(1);
        }
        SqlAnswer rows = line.ask("fetch forward " + (most + 1) + " from kubo", LONG);
        if (rows.refused()) {
            line.ask(own ? "rollback" : "rollback to savepoint kubo", WAIT);
        } else {
            line.ask("close kubo", WAIT);
            if (own) {
                line.ask("commit", WAIT);
            }
        }
        SqlAnswer its = new SqlAnswer(rows.names(), rows.rows(), rows.rows().size(), rows.wrong(), 0, 0, made.notes(), made.took().plus(rows.took()),
                false);
        return cut(its, most);
    }

    private SqlLine hand(String database) throws IOException {
        if (hand == null || !hand.open() || !handOf.equals(database)) {
            if (hand != null) {
                hand.close();
            }
            holds = false;
            typed = false;
            set = false;
            hand = opened(database);
            handOf = database;
            handId = figure(hand.ask(engine == Engine.POSTGRES ? "select pg_backend_pid()" : "select connection_id()", WAIT).one(), 0);
            if (engine == Engine.MYSQL) {
                hand.ask("set session sql_select_limit = 501", WAIT);
            }
        } else {
            seats.used(hand);
        }
        return hand;
    }

    /** Stops what was sent by hand and does not end: it is asked on another line, as that one waits. */
    public void stop() {
        halted = true;
        long its = handId;
        if (its > 0) {
            cancel(its);
        }
    }

    // Whole copies

    /** Does all a file says. @see SqlPour */
    public long pour(String database, java.nio.file.Path file, java.util.function.LongConsumer sent, java.util.function.BooleanSupplier cancelled) {
        leave(database);
        Instant at = Instant.now();
        String why = "";
        try {
            return SqlPour.pour(engine, tool -> way.open(database, tool), file, sent, cancelled);
        } catch (IOException | RuntimeException failed) {
            why = failed.getMessage() == null ? t("no answer") : failed.getMessage();
            throw failed instanceof RuntimeException its ? its : new IllegalStateException(why, failed);
        } finally {
            note(at, database, "< " + file.getFileName(), why, true);
        }
    }

    /** Writes a whole database out, compressed. @param shape without its rows */
    public void save(String database, boolean shape, java.io.OutputStream out, java.util.function.LongConsumer got,
            java.util.function.BooleanSupplier cancelled) {
        Instant at = Instant.now();
        String why = "";
        try {
            SqlPour.save(way.open(database, shape ? Tool.SHAPE : Tool.SAVE), out, got, cancelled);
        } catch (IOException | RuntimeException failed) {
            why = failed.getMessage() == null ? t("no answer") : failed.getMessage();
            throw failed instanceof RuntimeException its ? its : new IllegalStateException(why, failed);
        } finally {
            note(at, database, engine == Engine.POSTGRES ? "pg_dump" : "mysqldump", why, true);
        }
    }

    /** What was held is kept, or taken back. */
    public void settle(boolean keep) {
        if (!holds || hand == null) {
            return;
        }
        Instant at = Instant.now();
        holds = false;
        try {
            SqlAnswer answer = hand.ask(keep ? "commit" : "rollback", LONG);
            hand.hold(typed || set);
            note(at, handOf, keep ? "commit" : "rollback", answer.wrong(), true);
            if (answer.refused()) {
                throw new IllegalStateException(answer.wrong());
            }
        } catch (IOException broken) {
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    /** How it would go about it. @param run whether it is done for good to be measured, and taken back */
    public SqlPlan plan(String database, Statement statement, boolean run) {
        String text = statement.text();
        try {
            SqlLine line = hand(database);
            boolean own = !holds && !typed;
            if (engine == Engine.POSTGRES) {
                line.ask(own ? "begin" : "savepoint kubo", WAIT);
            } else if (run && own) {
                line.ask("begin", WAIT);
            }
            SqlAnswer answer = line.ask((engine == Engine.POSTGRES ? "explain (format json" + (run ? ", analyze, buffers" : "") + ")\n"
                    : "explain format=json\n") + text,
                    LONG);
            if (engine == Engine.POSTGRES) {
                line.ask(own ? "rollback" : "rollback to savepoint kubo", WAIT);
            } else if (run && own) {
                line.ask("rollback", WAIT);
            }
            if (answer.refused()) {
                throw new IllegalStateException(answer.wrong());
            }
            return SqlPlan.of(engine, String.join("\n", answer.rows().stream().map(one -> plain(one.get(0))).toList()));
        } catch (IOException broken) {
            throw new IllegalStateException(broken.getMessage(), broken);
        }
    }

    // Its settings and its people

    /**
     * @param unit    what its figure counts in, empty for none
     * @param restart whether it is only read as the server starts
     * @param own     whether somebody set it
     * @param started whether it is started with it: that counts more than what it is told afterwards
     */
    public record Setting(String name, String value, String unit, String type, List<String> choices, boolean restart, boolean own, boolean waiting,
                          boolean started, String said) {
    }

    public List<Setting> settings() {
        List<Setting> all = new ArrayList<>();
        if (engine == Engine.POSTGRES) {
            for (List<String> one : read(null,
                    "select name, setting, coalesce(unit, ''), vartype, coalesce(array_to_string(enumvals, chr(28)), ''), context, "
                    + "source, pending_restart, short_desc from pg_settings order by name").rows()) {
                all.add(new Setting(one.get(0), plain(one.get(1)), one.get(2), one.get(3), one.get(4).isEmpty() ? List.of()
                        : List.of(one.get(4).split(SqlCommands.AND)), one.get(5).equals("postmaster"),
                        !Set.of("default", "override").contains(one.get(6)),
                        yes(one.get(7)), one.get(6).equals("command line"), one.get(5).equals("internal") ? "" : plain(one.get(8))));
            }
            return all;
        }
        for (List<String> one : read(null, "show global variables").rows()) {
            all.add(new Setting(one.get(0), plain(one.get(1)), "", plain(one.get(1)).matches("ON|OFF") ? "bool" : plain(one.get(1)).matches("-?\\d+")
                    ? "integer" : "string", List.of(), false, false, false, false, one.get(0)));
        }
        return all;
    }

    /** @return whether it only counts once the server has started again */
    public boolean set(Setting setting, String value) {
        if (engine == Engine.POSTGRES) {
            act(null, "alter system set " + SqlText.name(engine, setting.name()) + " = " + SqlText.value(engine, value), false);
            act(null, "select pg_reload_conf()", false);
            return setting.restart();
        }
        String its = value.matches("-?\\d+(\\.\\d+)?|ON|OFF") ? value : SqlText.value(engine, value);
        try {
            act(null, "set persist " + setting.name() + " = " + its, false);
            return false;
        } catch (IllegalStateException refused) {
            if (refused.getMessage().contains("read only")) {
                act(null, "set persist_only " + setting.name() + " = " + its, false);
                return true;
            }
            // MariaDB keeps none by itself: it counts until it starts again.
            act(null, "set global " + setting.name() + " = " + its, false);
            return false;
        }
    }

    /**
     * Somebody it lets in.
     *
     * @param from   where they may come from, empty for anywhere
     * @param all    whether nothing is refused to them
     * @param rights the databases they may use, with what they may do there
     */
    public record Person(String name, String from, boolean enters, boolean all, boolean makes, String until, Map<String, String> rights) {
    }

    /** @param base the one that is open: there, what they may do with its tables is told too; null for none */
    public List<Person> people(String base) {
        List<Person> all = new ArrayList<>();
        if (engine == Engine.POSTGRES) {
            Map<String, Map<String, String>> rights = new HashMap<>();
            for (List<String> one : maybe(null,
                    "select r.rolname, d.datname, d.datdba = r.oid, has_database_privilege(r.oid, d.oid, 'create') from pg_roles r, "
                    + "pg_database d where not d.datistemplate and d.datallowconn and r.rolname !~ '^pg_' and has_database_privilege(r.oid, d.oid, 'connect')")) {
                rights.computeIfAbsent(one.get(0), name -> new LinkedHashMap<>())
                        .put(one.get(1), yes(one.get(2)) ? "owner" : yes(one.get(3)) ? "create" : "connect");
            }
            if (base != null && !base.isEmpty()) {
                for (List<String> one : maybe(base, "select r.rolname, bool_or(has_table_privilege(r.oid, c.oid, 'select')), "
                        + "bool_or(has_table_privilege(r.oid, c.oid, 'insert') or has_table_privilege(r.oid, c.oid, 'update')) from pg_roles r, pg_class c "
                        + "join pg_namespace n on n.oid = c.relnamespace where c.relkind in ('r', 'p') and n.nspname not in ('pg_catalog', 'information_schema') "
                        + "and n.nspname !~ '^pg_(toast|temp)' and r.rolname !~ '^pg_' and has_schema_privilege(r.oid, n.oid, 'usage') group by 1")) {
                    Map<String, String> its = rights.computeIfAbsent(one.get(0), name -> new LinkedHashMap<>());
                    if (!Set.of("owner", "create").contains(its.getOrDefault(base, "")) && yes(one.get(1))) {
                        its.put(base, yes(one.get(2)) ? "write" : "read");
                    }
                }
            }
            for (List<String> one : read(null,
                    "select rolname, rolcanlogin, rolsuper, rolcreatedb or rolcreaterole, coalesce(rolvaliduntil::text, '') "
                    + "from pg_roles where rolname !~ '^pg_' order by rolsuper desc, rolname").rows()) {
                all.add(new Person(one.get(0), "", yes(one.get(1)), yes(one.get(2)), yes(one.get(3)), plain(one.get(4)),
                        rights.getOrDefault(one.get(0), Map.of())));
            }
            return all;
        }
        Map<String, Map<String, String>> rights = new HashMap<>();
        for (List<String> one : maybe(null,
                "select user, host, replace(db, '\\\\', ''), if(create_priv = 'Y', 'owner', if(insert_priv = 'Y', 'write', 'read')) "
                + "from mysql.db")) {
            rights.computeIfAbsent(one.get(0) + "@" + one.get(1), name -> new LinkedHashMap<>()).put(one.get(2), one.get(3));
        }
        for (List<String> one : read(null,
                "select user, host, super_priv = 'Y' and grant_priv = 'Y', create_user_priv = 'Y' from mysql.user where user not in "
                + "('mysql.sys', 'mysql.session', 'mysql.infoschema', 'mariadb.sys', 'PUBLIC') order by 3 desc, user, host").rows()) {
            all.add(new Person(one.get(0), one.get(1).equals("%") ? "" : one.get(1), true, yes(one.get(2)), yes(one.get(3)), "",
                    rights.getOrDefault(one.get(0) + "@" + one.get(1), Map.of())));
        }
        return all;
    }
}
