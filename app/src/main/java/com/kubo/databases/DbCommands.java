package com.kubo.databases;

import com.kubo.files.ShellQuote;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finding PostgreSQL and MySQL on a server, and what Kubo asks them.
 *
 * <p>Every question is a fixed script sent on standard input, never in the command line, so it does not sit in the
 * journal. The only values that change are names and connection numbers: a number is checked to be one, a name is
 * refused when no engine would have it, then quoted for where it lands, the shell or the SQL. No password ever
 * passes: PostgreSQL on the host is asked as its own postgres account, MySQL on the host as root over its socket,
 * and inside a container the password stays in the container's own environment.
 */
public final class DbCommands {

    private static final Pattern CONTAINER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}");

    private DbCommands() {
    }


    /** The database an image runs, or null; what only measures or copies one is not one. */
    public static Db.Engine engineOf(String image) {
        String name = image.substring(image.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
        if (name.contains("exporter") || name.contains("backup") || name.contains("operator")) {
            return null;
        }
        if (name.startsWith("postgres") || name.startsWith("postgis") || name.startsWith("timescaledb")
                || name.startsWith("pgvector")) {
            return Db.Engine.POSTGRES;
        }
        return name.startsWith("mysql") || name.startsWith("mariadb") || name.startsWith("percona")
                ? Db.Engine.MYSQL : null;
    }

    // Reaching an instance

    /** The root password a MySQL container was given, from its own environment or the file it names. */
    private static final String MYSQL_PASSWORD = "MYSQL_PWD=\"${MARIADB_ROOT_PASSWORD:-${MYSQL_ROOT_PASSWORD:-$(cat "
            + "\"${MARIADB_ROOT_PASSWORD_FILE:-${MYSQL_ROOT_PASSWORD_FILE:-/dev/null}}\" 2>/dev/null)}}\"; "
            + "export MYSQL_PWD; ";

    /**
     * The command that runs a script against an instance; the script goes on standard input. Reading keeps going
     * past a statement this version does not know; {@code strict} stops at the first one refused.
     *
     * @param database the database to connect to, or null for the server's own
     */
    public static String client(Db.Instance instance, String database, boolean strict) {
        boolean postgres = instance.engine() == Db.Engine.POSTGRES;
        String psql = "psql -X -q -A -t " + (strict ? "-v ON_ERROR_STOP=1 " : "") + "-F \"$(printf '\\037')\"";
        String mysql = "--batch --skip-column-names" + (strict ? "" : " --force");
        if (instance.docker()) {
            return inside(instance, "docker exec -i ", postgres ? "exec " + psql + " -U \"${POSTGRES_USER:-postgres}\" "
                    + "-d " + (database == null ? "\"${POSTGRES_DB:-${POSTGRES_USER:-postgres}}\""
                    : ShellQuote.quote(name(database)))
                    : "m=\"$(command -v mariadb || command -v mysql)\"; " + MYSQL_PASSWORD + "exec \"$m\" -uroot "
                    + mysql);
        }
        if (postgres) {
            return "cd /tmp && runuser -u postgres -- " + psql + port(instance) + " -d "
                    + ShellQuote.quote(database == null ? "postgres" : name(database));
        }
        return "cd /tmp && m=\"$(command -v mariadb || command -v mysql)\" && \"$m\" " + mysql;
    }

    private static String inside(Db.Instance instance, String docker, String command) {
        return docker + ShellQuote.quote(container(instance.container())) + " sh -c " + ShellQuote.quote(command);
    }

    private static String port(Db.Instance instance) {
        return instance.port() > 0 ? " -p " + instance.port() : "";
    }

    // Reading

    /** Kubo's own connections say so, and are left out of the list: they come and go with the reading. */
    private static final String NAMED = "set application_name = 'kubo';";

    /** What Kubo asks says so too: the server counts it with the rest, and it is left out of the queries that cost. */
    private static final String OURS = "/* kubo */ ";

    /** The sizes, the connections, who waits for whom and the queries that cost the most, in one script. */
    public static String overview(Db.Engine engine) {
        if (engine == Db.Engine.POSTGRES) {
            String slow = "select '@@slow', s.calls, round(s.%1$s)::bigint, round(s.%2$s::numeric, 2), "
                    + "round(s.rows::numeric / greatest(s.calls, 1), 1), coalesce(d.datname, ''), "
                    + "left(regexp_replace(s.query, '\\s+', ' ', 'g'), 600) from pg_stat_statements s "
                    + "left join pg_database d on d.oid = s.dbid where s.query !~* "
                    + "'kubo \\*/|pg_stat_|pg_database|pg_blocking_pids|pg_available_extensions|"
                    + "^ *(begin|commit|rollback|set|show)' "
                    + "order by s.%1$s desc limit 25;";
            return String.join("\n",
                    NAMED,
                    "select '@@version', current_setting('server_version'), current_setting('max_connections'), "
                            + "extract(epoch from now() - pg_postmaster_start_time())::bigint, "
                            + "(select (sum(blks_hit) * 1000 / nullif(sum(blks_hit) + sum(blks_read), 0))::bigint "
                            + "from pg_stat_database), pg_is_in_recovery(), "
                            + "(select count(*) from pg_stat_replication);",
                    "select '@@db', datname, pg_database_size(datname), -1, (select count(*) from pg_stat_activity a "
                            + "where a.datname = d.datname and a.pid <> pg_backend_pid()) from pg_database d "
                            + "where not datistemplate and datallowconn order by 3 desc;",
                    "select '@@conn', pid, coalesce(usename, ''), coalesce(datname, ''), "
                            + "coalesce(host(client_addr), 'local'), coalesce(application_name, ''), "
                            + "coalesce(state, ''), greatest(0, coalesce(extract(epoch from clock_timestamp() - "
                            + "case when state = 'active' then query_start else coalesce(state_change, backend_start) "
                            + "end)::bigint, 0)), coalesce(extract(epoch from clock_timestamp() - xact_start)::bigint, "
                            + "-1), case when wait_event_type = 'Lock' then array_to_string(pg_blocking_pids(pid), ',') "
                            + "else '' end, left(regexp_replace(coalesce(query, ''), '\\s+', ' ', 'g'), 600) "
                            + "from pg_stat_activity where application_name <> 'kubo' and backend_type = "
                            + "'client backend' order by 8 desc limit 400;",
                    "select position('pg_stat_statements' in current_setting('shared_preload_libraries')) > 0 as loaded, "
                            + "to_regclass('pg_stat_statements') is not null as made, "
                            + "exists (select 1 from pg_available_extensions where name = 'pg_stat_statements') as here, "
                            + "current_setting('server_version_num')::int >= 130000 as modern \\gset",
                    "select " + OURS + "'@@stats', case when :'loaded' = 't' and :'made' = 't' then 'on' when :'here' "
                            + "<> 't' then 'missing' when :'loaded' = 't' then 'extension' else 'restart' end, "
                            + "current_setting('shared_preload_libraries');",
                    "select " + OURS + ":'loaded' = 't' and :'made' = 't' and :'modern' = 't' as now, :'loaded' = 't' "
                            + "and :'made' = 't' and :'modern' <> 't' as before \\gset",
                    "\\if :now",
                    slow.formatted("total_exec_time", "mean_exec_time"),
                    "\\elif :before",
                    slow.formatted("total_time", "mean_time"),
                    "\\endif",
                    "");
        }
        return String.join("\n",
                "select '@@version', version(), @@max_connections;",
                "show global status where variable_name in ('Uptime', 'Innodb_buffer_pool_read_requests', "
                        + "'Innodb_buffer_pool_reads');",
                "select '@@db', s.schema_name, coalesce(sum(t.data_length + t.index_length), 0), count(t.table_name), 0 "
                        + "from information_schema.schemata s left join information_schema.tables t "
                        + "on t.table_schema = s.schema_name group by s.schema_name order by 3 desc;",
                "select '@@conn', id, user, coalesce(db, ''), host, '', command, coalesce(time, 0), -1, '', "
                        + "left(replace(replace(coalesce(info, ''), '\\n', ' '), '\\t', ' '), 600) "
                        + "from information_schema.processlist where id <> connection_id() "
                        + "and command <> 'Daemon' and user not in ('system user', 'event_scheduler') "
                        + "order by time desc limit 400;",
                "select '@@trx', trx_mysql_thread_id, timestampdiff(second, trx_started, now()) "
                        + "from information_schema.innodb_trx where trx_mysql_thread_id > 0;",
                // One of the two exists: performance_schema on MySQL 8, information_schema on MariaDB.
                "select '@@wait', r.trx_mysql_thread_id, b.trx_mysql_thread_id "
                        + "from performance_schema.data_lock_waits w join information_schema.innodb_trx r "
                        + "on r.trx_id = w.requesting_engine_transaction_id join information_schema.innodb_trx b "
                        + "on b.trx_id = w.blocking_engine_transaction_id;",
                "select '@@wait', r.trx_mysql_thread_id, b.trx_mysql_thread_id "
                        + "from information_schema.innodb_lock_waits w join information_schema.innodb_trx r "
                        + "on r.trx_id = w.requesting_trx_id join information_schema.innodb_trx b "
                        + "on b.trx_id = w.blocking_trx_id;",
                "select '@@stats', if(@@performance_schema, 'on', 'restart'), '';",
                "select '@@slow', count_star, round(sum_timer_wait / 1000000000), "
                        + "round(avg_timer_wait / 1000000000, 2), round(sum_rows_sent / greatest(count_star, 1), 1), "
                        + "coalesce(schema_name, ''), left(digest_text, 600) "
                        + "from performance_schema.events_statements_summary_by_digest where digest_text is not null "
                        + "and digest_text not regexp 'information_schema|performance_schema|^(show|set|begin|commit|"
                        + "rollback)' order by sum_timer_wait desc limit 25;",
                "");
    }

    /** The largest tables of one database, their indexes, and how often each was used. */
    public static String tables(Db.Engine engine, String database) {
        if (engine == Db.Engine.POSTGRES) {
            // Weighing a table waits behind whoever changes it, when a queue of locks is what one comes to look at:
            // a table held that way is given the size of its last analysis.
            String sizes = "with held as (select relation from pg_locks where locktype = 'relation' and mode = "
                    + "'AccessExclusiveLock' and database = (select oid from pg_database where datname = "
                    + "current_database())), sized as (select s.*, case when s.relid in (select relation from held) "
                    + "then c.relpages::bigint * 8192 else pg_table_size(s.relid) end as data, case when s.relid in "
                    + "(select relation from held) then (select coalesce(sum(ic.relpages), 0)::bigint * 8192 from "
                    + "pg_index i join pg_class ic on ic.oid = i.indexrelid where i.indrelid = s.relid) else "
                    + "pg_indexes_size(s.relid) end as indexed from pg_stat_user_tables s join pg_class c on "
                    + "c.oid = s.relid) ";
            return String.join("\n",
                    NAMED,
                    "set lock_timeout = '2s';",
                    sizes + "select '@@table', schemaname, relname, data, indexed, greatest(n_live_tup, 0), "
                            + "case when n_live_tup + n_dead_tup = 0 then 0 else "
                            + "data * n_dead_tup / (n_live_tup + n_dead_tup) end, n_dead_tup, coalesce(seq_scan, 0), "
                            + "coalesce(idx_scan, 0), coalesce(extract(epoch from greatest(last_vacuum, "
                            + "last_autovacuum))::bigint, 0) from sized order by data + indexed desc limit 60;",
                    sizes + "select '@@all', count(*), coalesce(sum(data + indexed), 0), (select "
                            + "coalesce(extract(epoch from stats_reset)::bigint, 0) from pg_stat_database "
                            + "where datname = current_database()) from sized;",
                    sizes + "select '@@index', s.schemaname, s.relname, s.indexrelname, case when s.indexrelid in "
                            + "(select relation from held) then c.relpages::bigint * 8192 else "
                            + "pg_relation_size(s.indexrelid) end, s.idx_scan, i.indisunique, i.indisprimary, "
                            // Its definition in words would wait for the table too: its columns do not.
                            + "coalesce((select string_agg(coalesce(a.attname, 'expression'), ', ' order by k.n) "
                            + "from unnest(i.indkey::int2[]) with ordinality as k(attnum, n) left join pg_attribute a "
                            + "on a.attrelid = i.indrelid and a.attnum = k.attnum), '') "
                            + "from pg_stat_user_indexes s join pg_index i on i.indexrelid = s.indexrelid "
                            + "join pg_class c on c.oid = s.indexrelid where s.relid in (select relid from sized "
                            + "order by data + indexed desc limit 60);",
                    "");
        }
        String db = literal(name(database));
        return String.join("\n",
                // MySQL 8 keeps yesterday's sizes unless told otherwise; MariaDB does not know the word.
                "set session information_schema_stats_expiry = 0;",
                "set session lock_wait_timeout = 3;",
                "set session group_concat_max_len = 100000;",
                // Up to 5 MB free is what InnoDB keeps ahead for every table; in a shared file the figure is the file's.
                "select '@@table', table_schema, table_name, coalesce(data_length, 0) + free, "
                        + "coalesce(index_length, 0), coalesce(table_rows, 0), free, -1, -1, -1, 0 "
                        + "from (select *, if(@@innodb_file_per_table and data_free > 5242880, data_free, 0) as free "
                        + "from information_schema.tables where table_schema = " + db + " and table_type = "
                        + "'BASE TABLE') sized order by data_length + index_length desc limit 60;",
                "show global status where variable_name = 'Uptime';",
                "select '@@all', count(*), coalesce(sum(data_length + index_length), 0), 0 "
                        + "from information_schema.tables where table_schema = " + db + " and table_type = "
                        + "'BASE TABLE';",
                "select '@@index', table_schema, table_name, index_name, -1, -1, min(non_unique) = 0, "
                        + "index_name = 'PRIMARY', group_concat(column_name order by seq_in_index separator ', ') "
                        + "from information_schema.statistics where table_schema = " + db
                        + " group by table_schema, table_name, index_name limit 600;",
                "select '@@isize', table_name, index_name, stat_value * @@innodb_page_size "
                        + "from mysql.innodb_index_stats where stat_name = 'size' and database_name = " + db + ";",
                "select '@@uses', object_name, index_name, count_read "
                        + "from performance_schema.table_io_waits_summary_by_index_usage where object_schema = " + db
                        + " and index_name is not null;",
                "");
    }

    // Acting

    /** Ends one connection: the server rolls back what it had not committed. */
    public static String end(Db.Engine engine, long id) {
        return engine == Db.Engine.POSTGRES ? "select " + OURS + "pg_terminate_backend(" + number(id) + ");\n"
                : "kill " + number(id) + ";\n";
    }

    /** Stops the query a connection is running and leaves it connected. */
    public static String cancel(Db.Engine engine, long id) {
        return engine == Db.Engine.POSTGRES ? "select " + OURS + "pg_cancel_backend(" + number(id) + ");\n"
                : "kill query " + number(id) + ";\n";
    }

    private static long number(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Not a connection number: " + id);
        }
        return id;
    }

    /** Gives the room of dead rows back to the table. PostgreSQL does it while the table is used. */
    public static String clean(Db.Engine engine, String schema, String table) {
        return engine == Db.Engine.POSTGRES
                ? "set lock_timeout = '10s';\nvacuum " + OURS + "(analyze) " + quoted(name(schema)) + "."
                + quoted(name(table)) + ";\n"
                : "set session lock_wait_timeout = 10;\noptimize table " + ticked(name(schema)) + "." + ticked(name(table)) + ";\n";
    }

    /** Removes an index without stopping the writes on its table. */
    public static String dropIndex(Db.Engine engine, Db.Index index) {
        return engine == Db.Engine.POSTGRES
                ? "drop index concurrently " + quoted(name(index.schema())) + "." + quoted(name(index.name())) + ";\n"
                : "set session lock_wait_timeout = 10;\nalter table " + ticked(name(index.schema())) + "." + ticked(name(index.table()))
                + " drop index "
                + ticked(name(index.name())) + ";\n";
    }

    // The statistics on queries

    /** Asks PostgreSQL to load the statistics as it starts, after whatever it loads already. */
    public static String preload(String already) {
        List<String> libraries = new ArrayList<>();
        for (String one : already == null ? new String[0] : already.split(",")) {
            String library = one.strip().replace("\"", "");
            if (!library.isEmpty() && !library.equals("pg_stat_statements")) {
                libraries.add(literal(name(library)));
            }
        }
        // Each one apart: a single quoted list would be read as the name of one library, and the server would not start.
        libraries.add("'pg_stat_statements'");
        return "alter system set shared_preload_libraries = " + String.join(", ", libraries) + ";\n";
    }

    public static final String EXTENSION = "create extension if not exists pg_stat_statements;\n";

    /** Turns the statistics on in the settings of the MySQL or MariaDB of the server, read as it starts. */
    public static final String MYSQL_STATISTICS = "for d in /etc/mysql/mariadb.conf.d /etc/mysql/mysql.conf.d "
            + "/etc/mysql/conf.d /etc/my.cnf.d; do if [ -d \"$d\" ]; then printf '[mysqld]\\nperformance_schema=ON\\n' "
            + "> \"$d/zz-kubo-statistics.cnf\" && echo \"$d/zz-kubo-statistics.cnf\"; exit; fi; done; "
            + "echo 'no settings folder' >&2; exit 1";

    /** Restarts a database server, whatever starts it. */
    public static String restart(Db.Instance instance) {
        if (instance.docker()) {
            return "docker restart " + ShellQuote.quote(container(instance.container()));
        }
        if (instance.engine() == Db.Engine.POSTGRES) {
            return service("postgresql", "postgresql");
        }
        return service("mariadb", "mysql mysqld");
    }

    private static String service(String first, String others) {
        return "for s in " + first + " " + others + "; do if [ -d /run/systemd/system ]; then "
                + "systemctl cat \"$s\" >/dev/null 2>&1 && { systemctl restart \"$s\"; exit; }; "
                + "elif [ -x \"/etc/init.d/$s\" ]; then service \"$s\" restart; exit; fi; done; "
                + "echo 'no service to restart' >&2; exit 1";
    }

    // Names

    /** A text inside single quotes, for both engines. */
    static String literal(String text) {
        return "'" + text.replace("'", "''") + "'";
    }

    private static String quoted(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static String ticked(String name) {
        return "`" + name.replace("`", "``") + "`";
    }

    /**
     * @throws IllegalArgumentException for a name with a control character or a backslash, which the two engines do
     *                                  not read the same way inside quotes, or one too long to be a name
     */
    public static String name(String database) {
        if (database == null || database.isEmpty() || database.length() > 128
                || database.indexOf('\\') >= 0 || database.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Not a name Kubo writes in a query: " + database);
        }
        return database;
    }

    static String container(String name) {
        if (name == null || !CONTAINER.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a container name: " + name);
        }
        return name;
    }
}
