package com.kubo.databases.sql;

import com.kubo.databases.Db.Engine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The words of SQL, those both engines share and those of each. It only shows as what is proposed, and as colours. */
public final class SqlBook {

    /** @param needs what it is given, as it is written */
    public record Call(String name, String needs, String gives) {
    }

    private static final Set<String> RESERVED = Set.of(("all analyse analyze and any array as asc asymmetric both by case cast check collate column "
            + "constraint create cross current_date current_time current_timestamp current_user database default deferrable delete desc describe "
            + "distinct do drop else end except exists false fetch for foreign freeze from full function grant group groups having if ilike in index "
            + "initially inner insert intersect into is isnull join key keys lateral leading left like limit localtime localtimestamp lock match "
            + "natural not notnull null offset on only or order outer overlaps placing primary procedure range rank read references release rename "
            + "repeat replace returning revoke right row rows schema select session_user set show similar some symmetric system table tables "
            + "tablesample then to trailing trigger true truncate union unique update usage user using values variadic verbose virtual when where "
            + "while window with write").split(" "));

    private static final Set<String> WORDS = new HashSet<>(List.of(("add after alter always before begin between cascade cascaded change close "
            + "comment commit concurrently conflict copy count cube current cursor data day declare domain duplicate each enable enum event exclude "
            + "execute explain extension extract filter first following format generated global hour identity ignore immutable include increment "
            + "inherits instead interval language last level local locked logged materialized maxvalue merge minute minvalue modify month next no "
            + "nothing nowait nulls of off open operator option over overriding owned owner partition password policy preceding prepare privileges "
            + "public recursive refresh reindex reset restart restrict return returns role rollback rollup savepoint scroll second security sequence "
            + "sequences serializable session sets share skip start statement storage stored sql strict temp temporary ties time timestamp "
            + "transaction type unbounded unlogged until vacuum valid value varying view volatile without work year zone "
            + "auto_increment engine charset character optimize straight_join force regexp rlike xor div mod unsigned zerofill low_priority "
            + "high_priority delayed procedures functions triggers grants status variables processlist warnings call use").split(" ")));

    static final List<String> TYPES_POSTGRES = List.of("bigint", "integer", "smallint", "numeric(12,2)", "text", "varchar(255)", "boolean",
            "timestamptz", "date", "time", "interval", "uuid", "jsonb", "bytea", "inet", "double precision", "text[]",
            "bigint generated always as identity");
    static final List<String> TYPES_MYSQL = List.of("bigint", "int", "smallint", "tinyint(1)", "decimal(12,2)", "varchar(255)", "text", "longtext",
            "datetime", "timestamp", "date", "time", "json", "char(36)", "blob", "double", "enum('a','b')", "bigint unsigned auto_increment");

    private static final List<Call> CALLS = List.of(call("count(*)"), call("sum(figure)"), call("avg(figure)"), call("min(value)"),
            call("max(value)"), call("coalesce(value, other)"), call("nullif(value, other)"), call("lower(text)"), call("upper(text)"),
            call("trim(text)"), call("length(text)"), call("substring(text, from, many)"), call("replace(text, what, with)"),
            call("concat(text, text)"), call("round(figure, places)"), call("ceil(figure)"), call("floor(figure)"), call("abs(figure)"),
            call("greatest(value, value)"), call("least(value, value)"), call("cast(value as type)"), call("now()"), call("row_number() over ()"),
            call("rank() over ()"), call("lag(value) over ()"), call("lead(value) over ()"), call("left(text, many)"), call("right(text, many)"),
            call("md5(text)"), call("abs(figure)"), call("exists (select)"));
    private static final List<Call> POSTGRES = List.of(call("date_trunc('day', moment)"), call("extract(epoch from moment)"),
            call("to_char(moment, 'YYYY-MM-DD')"), call("age(moment)"), call("string_agg(text, ', ')"), call("array_agg(value)"),
            call("jsonb_agg(value)"), call("jsonb_build_object('key', value)"), call("jsonb_set(json, '{key}', value)"),
            call("jsonb_array_elements(json)"), call("unnest(array)"), call("generate_series(from, to)"), call("split_part(text, ',', 1)"),
            call("regexp_replace(text, pattern, with, 'g')"), call("random()"), call("gen_random_uuid()"), call("pg_size_pretty(bytes)"),
            call("pg_total_relation_size('table')"), call("to_tsvector(text)"), call("plainto_tsquery(text)"),
            call("percentile_cont(0.95) within group (order by value)"),
            call("make_interval(days => 1)"), call("current_setting('name')"));
    private static final List<Call> MYSQL = List.of(call("date_format(moment, '%Y-%m-%d')"), call("date_add(moment, interval 1 day)"),
            call("date_sub(moment, interval 1 day)"), call("datediff(moment, moment)"), call("timestampdiff(second, moment, moment)"),
            call("unix_timestamp(moment)"), call("from_unixtime(figure)"), call("curdate()"), call("group_concat(text separator ', ')"),
            call("json_extract(json, '$.key')"), call("json_object('key', value)"), call("json_arrayagg(value)"),
            call("json_set(json, '$.key', value)"),
            call("ifnull(value, other)"), call("if(condition, value, other)"), call("find_in_set(text, list)"), call("uuid()"), call("rand()"),
            call("last_insert_id()"), call("char_length(text)"), call("inet_aton(text)"));

    private SqlBook() {
    }

    private static Call call(String whole) {
        int open = whole.indexOf('(');
        return new Call(whole.substring(0, open).strip(), whole.substring(open), "");
    }

    static boolean reserved(String word) {
        return RESERVED.contains(word.toLowerCase(Locale.ROOT));
    }

    /** Whether it is a word of the language rather than the name of something. */
    public static boolean word(String word) {
        String low = word.toLowerCase(Locale.ROOT);
        return RESERVED.contains(low) || WORDS.contains(low);
    }

    public static List<Call> calls(Engine engine) {
        List<Call> all = new ArrayList<>(CALLS);
        all.addAll(engine == Engine.POSTGRES ? POSTGRES : MYSQL);
        return all;
    }

    /** Those a column is usually given. */
    public static List<String> types(Engine engine) {
        return engine == Engine.POSTGRES ? TYPES_POSTGRES : TYPES_MYSQL;
    }

    /** What the first word of a statement goes on with, as the engine writes it. */
    public static String shape(Engine engine, String first, String second) {
        boolean postgres = engine == Engine.POSTGRES;
        return switch (first) {
            case "select" -> "SELECT columns FROM table JOIN other ON … WHERE … GROUP BY … HAVING … ORDER BY … LIMIT n";
            case "insert" -> "INSERT INTO table (columns) VALUES (…), (…)" + (postgres ? " ON CONFLICT (column) DO UPDATE SET … RETURNING …"
                    : " ON DUPLICATE KEY UPDATE …");
            case "update" -> "UPDATE table SET column = value, … WHERE …" + (postgres ? " RETURNING …" : "");
            case "delete" -> "DELETE FROM table WHERE …" + (postgres ? " RETURNING …" : "");
            case "with" -> "WITH name AS (SELECT …) SELECT … FROM name";
            case "truncate" -> "TRUNCATE table" + (postgres ? " RESTART IDENTITY CASCADE" : "");
            case "alter" -> second.equals("table") ? "ALTER TABLE table ADD COLUMN name type | DROP COLUMN name | RENAME COLUMN name TO other" : "";
            case "create" -> switch (second) {
                case "table" -> "CREATE TABLE table (column type NOT NULL DEFAULT value, …, PRIMARY KEY (column))";
                case "index", "unique" -> "CREATE [UNIQUE] INDEX " + (postgres ? "[CONCURRENTLY] " : "") + "name ON table (column, …)";
                case "view" -> "CREATE [OR REPLACE] VIEW name AS SELECT …";
                case "user", "role" -> postgres ? "CREATE ROLE name LOGIN PASSWORD '…'" : "CREATE USER 'name'@'%' IDENTIFIED BY '…'";
                default -> "";
            };
            case "grant" -> postgres ? "GRANT SELECT, INSERT ON table TO role" : "GRANT SELECT, INSERT ON database.table TO 'user'@'%'";
            case "explain" -> postgres ? "EXPLAIN (ANALYZE, BUFFERS) SELECT …" : "EXPLAIN SELECT …";
            default -> "";
        };
    }
}
