package com.kubo.databases;

import com.kubo.files.ShellQuote;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finding PostgreSQL and MySQL on a server, and what Kubo asks them.
 *
 * <p>Every question is a fixed script sent on standard input, never in the command line, so it does not sit in the
 * journal and needs no quoting. The only values that change are a database name and a connection number: the
 * number is checked to be one, the name is quoted for the shell and, for MySQL where it lands inside the SQL,
 * checked against a strict pattern first. No password ever passes: PostgreSQL on the host is asked as its own
 * postgres account, MySQL on the host as root over its socket, and inside a container the password stays in the
 * container's own environment.
 */
public final class DbCommands {

    private static final Pattern CONTAINER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}");
    private static final Pattern MYSQL_NAME = Pattern.compile("[A-Za-z0-9_$-]{1,64}");

    private DbCommands() {
    }

    /** What is installed, what is running, and the containers Docker runs, in one round trip. */
    public static final String DETECT = "echo '@@bin'; command -v psql >/dev/null 2>&1 && echo psql; "
            + "{ command -v mariadb || command -v mysql; } >/dev/null 2>&1 && echo mysql; "
            + "echo '@@running'; pgrep -x postgres >/dev/null 2>&1 && echo postgres; "
            + "{ pgrep -x mysqld || pgrep -x mariadbd; } >/dev/null 2>&1 && echo mysql; "
            + "echo '@@docker'; " + dockerPs() + "; true";

    /** The running containers, name and image, for when the plain docker command was refused. */
    public static String dockerPs() {
        return "docker ps --format '{{.Names}}\t{{.Image}}' 2>&1 | head -n 80";
    }

    /** What the answer to {@link #DETECT} says. */
    public record Found(boolean postgresHere, boolean mysqlHere, List<Db.Instance> containers,
                        boolean dockerRefused) {
    }

    public static Found parseDetect(String output) {
        String bin = section(output, "bin");
        String running = section(output, "running");
        boolean postgres = lines(running).contains("postgres") && lines(bin).contains("psql");
        boolean mysql = lines(running).contains("mysql") && lines(bin).contains("mysql");
        String docker = section(output, "docker");
        return new Found(postgres, mysql, parseContainers(docker), refused(docker));
    }

    /** True when Docker answered that this account may not talk to it. */
    public static boolean refused(String dockerOutput) {
        return dockerOutput.contains("permission denied") && dockerOutput.contains("docker");
    }

    /** The containers whose image is a database Kubo reads. */
    public static List<Db.Instance> parseContainers(String output) {
        List<Db.Instance> found = new ArrayList<>();
        for (String line : lines(output)) {
            String[] parts = line.split("\t", 2);
            if (parts.length < 2 || !CONTAINER.matcher(parts[0]).matches()) {
                continue;
            }
            String image = parts[1].toLowerCase(java.util.Locale.ROOT);
            String name = image.contains("/") ? image.substring(image.lastIndexOf('/') + 1) : image;
            if (name.startsWith("postgres") || name.startsWith("postgis") || name.startsWith("timescaledb")
                    || name.startsWith("pgvector")) {
                found.add(new Db.Instance(Db.Engine.POSTGRES, parts[0]));
            } else if (name.startsWith("mysql") || name.startsWith("mariadb") || name.startsWith("percona")) {
                found.add(new Db.Instance(Db.Engine.MYSQL, parts[0]));
            }
        }
        return found;
    }

    // Reaching an instance

    /**
     * The command that runs a script against an instance; the script goes on standard input.
     *
     * @param database the database to connect to, or null for the server's own
     */
    public static String client(Db.Instance instance, String database) {
        if (instance.docker()) {
            String container = container(instance.container());
            String inside = instance.engine() == Db.Engine.POSTGRES
                    ? "exec psql -X -q -A -t -F \"$(printf '\\037')\" -U \"${POSTGRES_USER:-postgres}\" -d "
                    + (database == null ? "\"${POSTGRES_DB:-${POSTGRES_USER:-postgres}}\"" : ShellQuote.quote(name(database)))
                    : "m=\"$(command -v mariadb || command -v mysql)\"; "
                    + "MYSQL_PWD=\"${MARIADB_ROOT_PASSWORD:-$MYSQL_ROOT_PASSWORD}\" exec \"$m\" -uroot --batch "
                    + "--skip-column-names";
            return "docker exec -i " + ShellQuote.quote(container) + " sh -c " + ShellQuote.quote(inside);
        }
        if (instance.engine() == Db.Engine.POSTGRES) {
            return "cd /tmp && runuser -u postgres -- psql -X -q -A -t -F \"$(printf '\\037')\" -d "
                    + ShellQuote.quote(database == null ? "postgres" : name(database));
        }
        return "cd /tmp && m=\"$(command -v mariadb || command -v mysql)\" && \"$m\" --batch --skip-column-names";
    }

    /** The sizes, the connections and the slowest queries, in one script. */
    public static String overview(Db.Engine engine) {
        if (engine == Db.Engine.POSTGRES) {
            return String.join("\n",
                    "select '@@version', current_setting('server_version'), "
                            + "extract(epoch from now() - pg_postmaster_start_time())::bigint, "
                            + "current_setting('max_connections');",
                    "select '@@db', datname, pg_database_size(datname), (select count(*) from pg_stat_activity a "
                            + "where a.datname = d.datname) from pg_database d where not datistemplate and datallowconn "
                            + "order by 3 desc;",
                    "select '@@conn', pid, coalesce(usename, ''), coalesce(datname, ''), "
                            + "coalesce(host(client_addr), 'local'), coalesce(state, ''), "
                            + "coalesce(extract(epoch from now() - coalesce(query_start, backend_start))::bigint, 0), "
                            + "left(regexp_replace(coalesce(query, ''), '\\s+', ' ', 'g'), 400) from pg_stat_activity "
                            + "where pid <> pg_backend_pid() and backend_type = 'client backend' order by 7 desc "
                            + "limit 300;",
                    "select '@@slow-on', count(*) from pg_stat_statements;",
                    "select '@@slow', calls, round(total_exec_time)::bigint, round(mean_exec_time::numeric, 1), "
                            + "left(regexp_replace(query, '\\s+', ' ', 'g'), 400) from pg_stat_statements "
                            + "order by total_exec_time desc limit 20;",
                    "select '@@slow', calls, round(total_time)::bigint, round(mean_time::numeric, 1), "
                            + "left(regexp_replace(query, '\\s+', ' ', 'g'), 400) from pg_stat_statements "
                            + "order by total_time desc limit 20;",
                    "");
        }
        return String.join("\n",
                "select '@@version', version(), @@max_connections;",
                "show global status like 'Uptime';",
                "select '@@db', s.schema_name, coalesce(sum(t.data_length + t.index_length), 0), count(t.table_name) "
                        + "from information_schema.schemata s left join information_schema.tables t "
                        + "on t.table_schema = s.schema_name group by s.schema_name order by 3 desc;",
                "select '@@conn', id, user, coalesce(db, ''), host, command, time, "
                        + "left(replace(replace(coalesce(info, ''), '\\n', ' '), '\\t', ' '), 400) "
                        + "from information_schema.processlist where id <> connection_id() order by time desc "
                        + "limit 300;",
                "select '@@slow-on', count(*) from performance_schema.events_statements_summary_by_digest;",
                "select '@@slow', count_star, round(sum_timer_wait / 1000000000), "
                        + "round(avg_timer_wait / 1000000000, 1), left(digest_text, 400) "
                        + "from performance_schema.events_statements_summary_by_digest where digest_text is not null "
                        + "order by sum_timer_wait desc limit 20;",
                "");
    }

    /** The largest tables of one database. */
    public static String tables(Db.Engine engine, String database) {
        if (engine == Db.Engine.POSTGRES) {
            return "select '@@table', schemaname, relname, pg_total_relation_size(relid), n_live_tup "
                    + "from pg_stat_user_tables order by 4 desc limit 40;\n";
        }
        return "select '@@table', table_schema, table_name, coalesce(data_length + index_length, 0), "
                + "coalesce(table_rows, 0) from information_schema.tables where table_schema = '"
                + mysqlName(database) + "' order by 4 desc limit 40;\n";
    }

    /** Ends one connection: the server rolls back what it had not committed. */
    public static String end(Db.Engine engine, long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Not a connection number: " + id);
        }
        return engine == Db.Engine.POSTGRES ? "select pg_terminate_backend(" + id + ");\n" : "kill " + id + ";\n";
    }

    /**
     * @throws IllegalArgumentException for a name with a control character, or one too long to be a database
     */
    public static String name(String database) {
        if (database == null || database.isEmpty() || database.length() > 128
                || database.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Not a database name: " + database);
        }
        return database;
    }

    /**
     * @throws IllegalArgumentException unless the name can sit inside MySQL quotes as it is
     */
    public static String mysqlName(String database) {
        if (database == null || !MYSQL_NAME.matcher(database).matches()) {
            throw new IllegalArgumentException("Kubo only reads MySQL databases named with letters, digits, _ $ -");
        }
        return database;
    }

    static String container(String name) {
        if (name == null || !CONTAINER.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a container name: " + name);
        }
        return name;
    }

    private static String section(String output, String name) {
        return com.kubo.network.LinkCommands.section(output, name);
    }

    private static List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) {
                lines.add(line.strip());
            }
        }
        return lines;
    }
}
