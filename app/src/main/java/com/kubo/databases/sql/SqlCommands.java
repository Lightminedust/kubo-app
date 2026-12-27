package com.kubo.databases.sql;

import com.kubo.databases.Db;
import com.kubo.databases.Db.Engine;
import com.kubo.databases.Elsewhere.Place;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlTalk.Tool;
import com.kubo.files.ShellQuote;
import java.util.List;
import java.util.stream.Collectors;

/** What the clients are started with, and what they are asked about a schema. */
final class SqlCommands {

    private static final String PSQL = "psql -X -q -A -F \"$(printf '\\037')\" -R \"$(printf '\\036')\" -P \"null=$(printf '\\035')\" -P footer=off "
            + "-P pager=off -P \"title=$(printf '\\002')\"";
    private static final String MYSQL = "--xml --unbuffered --quick --force --loose-binary-as-hex --default-character-set=utf8mb4 --delimiter="
            + SqlLine.STOP;
    private static final String MY_CLIENT = "m=\"$(command -v mariadb || command -v mysql)\"; ";
    private static final String MY_PASSWORD = "MYSQL_PWD=\"${MARIADB_ROOT_PASSWORD:-${MYSQL_ROOT_PASSWORD:-$(cat "
            + "\"${MARIADB_ROOT_PASSWORD_FILE:-${MYSQL_ROOT_PASSWORD_FILE:-/dev/null}}\" 2>/dev/null)}}\"; export MYSQL_PWD; ";
    /** Before the exit status of what ran, and before what was said beside a copy. */
    static final String ENDED = "kubo-end ";
    static final String SAID = "kubo-said ";
    /** Between the names of several columns in one field. */
    static final String AND = "\u001c";

    private SqlCommands() {
    }

    // The clients

    /** @param database null for the one of the server itself */
    static String line(Db.Instance its, String database, Tool tool) {
        boolean postgres = its.engine() == Engine.POSTGRES;
        if (its.docker()) {
            String inside = postgres ? postgres(tool, "-U \"${POSTGRES_USER:-postgres}\" -d " + (database == null
                    ? "\"${POSTGRES_DB:-${POSTGRES_USER:-postgres}}\"" : ShellQuote.quote(database)))
                    : MY_PASSWORD + mysql(tool, "-uroot", database);
            return "docker exec -i " + ShellQuote.quote(its.container()) + " sh -c " + ShellQuote.quote(inside);
        }
        if (postgres) {
            return "cd /tmp && exec runuser -u postgres -- sh -c " + ShellQuote.quote(postgres(tool,
                    (its.port() > 0 ? "-p " + its.port() + " " : "") + "-d "
                    + ShellQuote.quote(database == null ? "postgres" : database)));
        }
        return "cd /tmp && " + mysql(tool, "", database);
    }

    /**
     * To one that is elsewhere, with a client of this server. Its password is the first line it is given: it stands in no command.
     *
     * @param container the one whose client is used, empty for the one of the server itself
     */
    static String far(Place place, String database, String container, Tool tool) {
        String base = database == null ? place.base() : database;
        String its;
        if (place.kind() == com.kubo.databases.Store.Kind.POSTGRES) {
            String to = "host=" + told(place.host()) + " port=" + place.port() + (place.user().isEmpty() ? "" : " user=" + told(place.user()))
                    + " dbname=" + told(base.isEmpty() ? "postgres" : base) + " connect_timeout=8 sslmode=" + (!place.encrypted() ? "prefer"
                    : place.trusting() ? "require" : "verify-full");
            // The word for the certificates of the system is only known since version 16: their file is named instead.
            its = "IFS= read -r PGPASSWORD; export PGPASSWORD; " + (place.encrypted() && !place.trusting()
                    ? "for f in /etc/ssl/certs/ca-certificates.crt "
                    + "/etc/pki/tls/certs/ca-bundle.crt /etc/ssl/ca-bundle.pem /etc/ssl/cert.pem; do [ -s \"$f\" ] && export PGSSLROOTCERT=\"$f\" && break; done; " : "")
                    + postgres(tool, "-d " + ShellQuote.quote(to));
        } else {
            its = "IFS= read -r MYSQL_PWD; export MYSQL_PWD; " + MY_CLIENT + "case \"$m\" in *mariadb) s="
                    + (!place.encrypted() ? "--ssl-verify-server-cert=0" : "--ssl" + (place.trusting()
                    ? "\\ --ssl-verify-server-cert=0" : "")) + ";; *) s=" + (place.encrypted() ? place.trusting() ? "--ssl-mode=REQUIRED"
                    : "--ssl-mode=VERIFY_IDENTITY" : "") + ";; esac; " + mysql(tool, "-h " + ShellQuote.quote(place.host()) + " -P " + place.port()
                    + " --protocol=TCP " + (tool == Tool.LINE || tool == Tool.LOAD ? "--connect-timeout=8 " : "") + "-u "
                    + ShellQuote.quote(place.user().isEmpty()
                    ? "root" : place.user()) + " $s", base.isEmpty() ? null : base);
        }
        return container.isEmpty() ? "sh -c " + ShellQuote.quote(its) : "docker exec -i " + ShellQuote.quote(container) + " sh -c "
                + ShellQuote.quote(its);
    }

    private static String postgres(Tool tool, String to) {
        String told = "PGCLIENTENCODING=UTF8 PGAPPNAME=kubo ";
        return switch (tool) {
            case LINE -> told + "exec " + PSQL + " " + to + " 2>&1";
            case LOAD -> told + "exec psql -X -q -A -t -v ON_ERROR_STOP=1 " + to + " 2>&1";
            case RESTORE -> told + "pg_restore --no-owner --no-acl --single-transaction --exit-on-error " + to + " 2>&1; echo \"" + ENDED + "$?\"";
            case SAVE, SHAPE -> written(told + "pg_dump -Z 6 " + (tool == Tool.SHAPE ? "--schema-only " : "") + to + "; echo \"" + ENDED
                    + "$?\" >&2");
        };
    }

    private static String mysql(Tool tool, String to, String database) {
        String base = database == null ? "" : " " + ShellQuote.quote(database);
        return switch (tool) {
            case LINE -> MY_CLIENT + "exec \"$m\" " + to + " " + MYSQL + base + " 2>&1";
            case LOAD, RESTORE -> MY_CLIENT + "exec \"$m\" " + to + " --batch --skip-column-names --unbuffered --default-character-set=utf8mb4" + base
                    + " 2>&1";
            case SAVE, SHAPE -> "d=\"$(command -v mariadb-dump || command -v mysqldump)\"; "
                    + written("{ \"$d\" " + to + " --single-transaction --quick --routines "
                    + "--triggers " + (tool == Tool.SHAPE ? "--no-data " : "") + base + "; echo \"" + ENDED + "$?\" >&2; } | gzip -6");
        };
    }

    /** What is written on standard output comes first; what was said beside it, and how it ended, after it. */
    private static String written(String command) {
        return "{ e=\"$( { " + command + "; } 2>&1 >&3 )\"; } 3>&1; printf '\\n" + SAID + "%s' \"$e\"";
    }

    /** A value of what psql is told to connect to. */
    private static String told(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    // The schema

    private static final String OWN = "n.nspname not in ('pg_catalog', 'information_schema') and n.nspname !~ '^pg_(toast|temp)' "
            + "and not c.relispartition and not exists (select 1 from pg_depend x where x.objid = c.oid and x.deptype = 'e')";
    static final int TABLES = 1_500;

    static String tables(Engine engine, String database) {
        return engine == Engine.POSTGRES ? "select c.oid, n.nspname, c.relname, c.relkind, case when c.relkind in ('v', 'f') then -1 else "
                + "greatest(pg_stat_get_live_tuples(c.oid), c.reltuples::bigint, 0) end, pg_total_relation_size(c.oid), "
                + "coalesce(obj_description(c.oid, 'pg_class'), '') from pg_class c join pg_namespace n on n.oid = c.relnamespace "
                + "where c.relkind in ('r', 'p', 'v', 'm', 'f') and " + OWN + " order by 2, 3 limit " + TABLES
                : "select table_name, '', table_name, table_type, coalesce(table_rows, -1), coalesce(data_length + index_length, 0), "
                + "if(table_type = 'VIEW', '', table_comment) from information_schema.tables where table_schema = " + my(database)
                + " order by table_name limit " + TABLES;
    }

    static String columns(Engine engine, String database) {
        return engine == Engine.POSTGRES ? "select a.attrelid, a.attname, format_type(a.atttypid, a.atttypmod), a.attnotnull, "
                + "coalesce(pg_get_expr(d.adbin, d.adrelid), ''), case when coalesce(to_jsonb(a) ->> 'attgenerated', '') <> '' then 'computed' when a.attidentity <> '' or "
                + "pg_get_expr(d.adbin, d.adrelid) like 'nextval(%' then 'counted' else '' end, coalesce(col_description(a.attrelid, a.attnum), ''), "
                + "coalesce((select string_agg(e.enumlabel, chr(28) order by e.enumsortorder) from pg_enum e where e.enumtypid = a.atttypid), '') "
                + "from pg_attribute a join pg_class c on c.oid = a.attrelid join pg_namespace n on n.oid = c.relnamespace "
                + "left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum "
                + "where a.attnum > 0 and not a.attisdropped and c.relkind in ('r', 'p', 'v', 'm', 'f') and " + OWN + " order by a.attrelid, a.attnum"
                : "select table_name, column_name, column_type, is_nullable = 'NO', coalesce(column_default, ''), case when extra like '%auto_increment%' "
                + "then 'counted' when extra like '%VIRTUAL GENERATED%' or extra like '%STORED GENERATED%' or extra like '%PERSISTENT%' then 'computed' "
                + "else '' end, column_comment, '' from information_schema.columns where table_schema = " + my(database)
                + " order by table_name, ordinal_position";
    }

    /** Which columns tell a row from the others, and which lead to another table: table, kind, name, columns, schema, table, columns, on delete. */
    static String keys(Engine engine, String database) {
        String names = "(select string_agg(a.attname, chr(28) order by k.o) from unnest(%s) with ordinality k(n, o) join pg_attribute a "
                + "on a.attrelid = %s and a.attnum = k.n)";
        return engine == Engine.POSTGRES ? "select con.conrelid, con.contype, con.conname, " + names.formatted("con.conkey", "con.conrelid")
                + ", coalesce(fn.nspname, ''), coalesce(f.relname, ''), coalesce(" + names.formatted("con.confkey", "con.confrelid") + ", ''), "
                + "con.confdeltype from pg_constraint con join pg_class c on c.oid = con.conrelid join pg_namespace n on n.oid = c.relnamespace "
                + "left join pg_class f on f.oid = con.confrelid left join pg_namespace fn on fn.oid = f.relnamespace "
                + "where con.contype in ('p', 'f') and " + OWN + " order by con.conrelid, con.conname"
                : "select k.table_name, if(k.constraint_name = 'PRIMARY', 'p', 'f'), k.constraint_name, group_concat(k.column_name order by "
                + "k.ordinal_position separator '" + AND + "'), '', coalesce(max(k.referenced_table_name), ''), coalesce(group_concat("
                + "k.referenced_column_name order by k.ordinal_position separator '" + AND + "'), ''), coalesce(max(r.delete_rule), '') "
                + "from information_schema.key_column_usage k left join information_schema.referential_constraints r on r.constraint_schema = "
                + "k.constraint_schema and r.constraint_name = k.constraint_name and r.table_name = k.table_name where k.table_schema = "
                + my(database) + " and (k.constraint_name = 'PRIMARY' or k.referenced_table_name is not null) group by k.table_name, k.constraint_name";
    }

    /** Every database of the server, its own aside. */
    static String databases(Engine engine) {
        return engine == Engine.POSTGRES ? "select datname from pg_database where not datistemplate and datallowconn order by datname"
                : "select schema_name from information_schema.schemata where schema_name not in ('mysql', 'sys', 'information_schema', "
                + "'performance_schema') order by schema_name";
    }

    private static String my(String text) {
        return SqlText.value(Engine.MYSQL, text);
    }

    // Rows

    /** How much of a value is brought for a cell. */
    static final int CELL = 240;

    static String whole(Engine engine, Table table) {
        return table.schema().isEmpty() ? SqlText.name(engine, table.name()) : SqlText.name(engine, table.schema()) + "."
                + SqlText.name(engine, table.name());
    }

    /** How many rows these hold, counted: what the database keeps of it is a guess. */
    static String counted(Engine engine, List<Table> tables) {
        return java.util.stream.IntStream.range(0, tables.size()).mapToObj(i -> "select " + i + ", count(*) from " + whole(engine, tables.get(i)))
                .collect(Collectors.joining(" union all "));
    }

    /** A value as text, whole or only its beginning. */
    static String said(Engine engine, Column column, boolean whole) {
        String name = SqlText.name(engine, column.name());
        if (engine == Engine.POSTGRES) {
            return whole ? name + "::text" : column.bytes() ? "'\\x' || encode(substring(" + name + " from 1 for 60), 'hex')" : "left(" + name
                    + "::text, " + CELL
                    + ")";
        }
        if (column.bytes()) {
            return whole ? name : "concat('0x', hex(substring(" + name + ", 1, 60)))";
        }
        if (column.place()) {
            return "st_astext(" + name + ")";
        }
        if (column.bits()) {
            return "bin(" + name + " + 0)";
        }
        return whole ? "cast(" + name + " as char)" : "left(cast(" + name + " as char), " + CELL + ")";
    }

    /** What tells one row from the others: its key, or for want of one where it lies. Empty when nothing does. */
    static List<String> tells(Engine engine, Table table) {
        return !table.key().isEmpty() ? table.key().stream().map(one -> said(engine, table.column(one), true)).toList()
                : engine == Engine.POSTGRES && table.kind() == Scheme.Kind.TABLE ? List.of("ctid::text") : List.of();
    }

    static String page(Engine engine, Table table, String where, String sort, boolean down, long from, int many) {
        List<String> tells = tells(engine, table);
        String what = java.util.stream.Stream.concat(tells.stream(), table.columns().stream().map(one -> said(engine, one, false)))
                .collect(Collectors.joining(", "));
        // Said with its table: alone, its name is the text that is shown, and 100 would come before 2
        String its = SqlText.name(engine, table.name()) + ".";
        String order = !sort.isEmpty() ? its + SqlText.name(engine, sort) + (down ? " desc" : " asc")
                + (engine == Engine.POSTGRES ? " nulls last" : "")
                : table.key().stream().map(one -> its + SqlText.name(engine, one)).collect(Collectors.joining(", "));
        return "select " + what + " from " + whole(engine, table) + (where.isEmpty() ? "" : " where " + where)
                + (order.isEmpty() ? "" : " order by " + order)
                + " limit " + many + " offset " + from;
    }

    /** Every row, each value whole. */
    static String every(Engine engine, Table table, List<Column> columns, String where) {
        return "select " + columns.stream().map(one -> said(engine, one, true)).collect(Collectors.joining(", ")) + " from " + whole(engine, table)
                + (where.isEmpty() ? "" : " where " + where);
    }

    /** One row by what tells it from the others, each value whole. */
    static String row(Engine engine, Table table, List<String> tell) {
        return "select " + table.columns().stream().map(one -> said(engine, one, true)).collect(Collectors.joining(", ")) + " from "
                + whole(engine, table) + " where " + itself(engine, table, tell);
    }

    /** The condition only this row meets. */
    static String itself(Engine engine, Table table, List<String> tell) {
        if (table.key().isEmpty()) {
            return "ctid = " + SqlText.value(engine, tell.get(0)) + "::tid";
        }
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < table.key().size(); i++) {
            all.append(i > 0 ? " and " : "").append(SqlText.name(engine, table.key().get(i))).append(" = ")
                    .append(value(engine, table.column(table.key().get(i)), tell.get(i)));
        }
        return all.toString();
    }

    /** A value somebody typed or that was read, as it is written for this column. */
    static String value(Engine engine, Column column, String value) {
        if (value == null) {
            return "null";
        }
        if (engine == Engine.MYSQL && column.bytes() && value.matches("0x([0-9A-Fa-f]{2})+")) {
            return value;
        }
        if (engine == Engine.MYSQL && column.bits() && value.matches("[01]+")) {
            return "b'" + value + "'";
        }
        if (engine == Engine.MYSQL && column.place()) {
            return "st_geomfromtext(" + SqlText.value(engine, value) + ")";
        }
        return column.figure() && value.matches("-?\\d+(\\.\\d+)?") ? value : SqlText.value(engine, value);
    }

    /** Every row in which these words are, in whichever column. */
    static String holding(Engine engine, Table table, String words) {
        String like = SqlText.value(engine, "%" + words.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        List<String> all = table.columns().stream().filter(one -> !one.bytes() && !one.place()).map(one -> SqlText.name(engine, one.name())
                + (engine == Engine.POSTGRES ? "::text" : "")).limit(60).toList();
        return "concat_ws(' ', " + String.join(", ", all) + ") " + (engine == Engine.POSTGRES ? "ilike " : "like ") + like;
    }
}
