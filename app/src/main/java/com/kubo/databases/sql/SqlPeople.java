package com.kubo.databases.sql;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.SqlTalk.Person;
import java.util.ArrayList;
import java.util.List;

/** The statements that let somebody in, and what they may do in one database. */
public final class SqlPeople {

    /** What somebody may do in a database, each with what the one before allows. */
    public enum Right { NOTHING, READ, WRITE, ALL }

    private SqlPeople() {
    }

    /** Somebody as the statements name them. */
    static String who(Engine engine, String name, String from) {
        return engine == Engine.POSTGRES ? SqlText.name(engine, name) : SqlText.value(engine, name) + "@"
                + SqlText.value(engine, from.isEmpty() ? "%" : from);
    }

    public static List<String> create(Engine engine, String name, String from, String password, boolean all) {
        String who = who(engine, name, from);
        if (engine == Engine.POSTGRES) {
            return List.of("create role " + who + " login" + (all ? " superuser" : "") + " password " + SqlText.value(engine, password));
        }
        List<String> its = new ArrayList<>(List.of("create user " + who + " identified by " + SqlText.value(engine, password)));
        if (all) {
            its.add("grant all privileges on *.* to " + who + " with grant option");
        }
        return its;
    }

    public static String password(Engine engine, Person its, String password) {
        String who = who(engine, its.name(), its.from());
        return engine == Engine.POSTGRES ? "alter role " + who + " login password " + SqlText.value(engine, password) : "alter user " + who
                + " identified by "
                + SqlText.value(engine, password);
    }

    /** What takes them away. What is theirs in the database that is open goes to whoever does it, on a PostgreSQL. */
    public static List<String> drop(Engine engine, Person its) {
        String who = who(engine, its.name(), its.from());
        return engine == Engine.POSTGRES ? List.of("reassign owned by " + who + " to current_user", "drop owned by " + who, "drop role " + who)
                : List.of("drop user " + who);
    }

    /** What the person may do now, out of the word the server was asked for. */
    public static Right of(Person its, String base) {
        if (its.all()) {
            return Right.ALL;
        }
        return switch (its.rights().getOrDefault(base, "")) {
            case "owner", "create" -> Right.ALL;
            case "write" -> Right.WRITE;
            case "read" -> Right.READ;
            default -> Right.NOTHING;
        };
    }

    /**
     * What makes it so for all the tables there are, and those that come later.
     *
     * @param schemas where the tables are; nothing for a MySQL
     */
    public static List<String> give(Engine engine, String base, List<String> schemas, Person its, Right now) {
        String who = who(engine, its.name(), its.from());
        String on = SqlText.name(engine, base);
        List<String> all = new ArrayList<>();
        if (engine == Engine.MYSQL) {
            // A name in a grant is a pattern: "_" would let in the neighbours too.
            String name = "`" + base.replace("`", "``").replace("_", "\\_").replace("%", "\\%") + "`.*";
            if (!its.rights().getOrDefault(base, "").isEmpty()) {
                all.add("revoke all privileges on " + name + " from " + who);
            }
            switch (now) {
                case NOTHING -> { }
                case READ -> all.add("grant select, show view on " + name + " to " + who);
                case WRITE -> all.add("grant select, show view, insert, update, delete, execute, lock tables on " + name + " to " + who);
                case ALL -> all.add("grant all privileges on " + name + " to " + who);
            }
            return all;
        }
        all.add("revoke all privileges on database " + on + " from " + who);
        for (String one : schemas) {
            String schema = SqlText.name(engine, one);
            all.add("revoke all privileges on all tables in schema " + schema + " from " + who);
            all.add("revoke all privileges on all sequences in schema " + schema + " from " + who);
            all.add("revoke all privileges on schema " + schema + " from " + who);
            all.add("alter default privileges in schema " + schema + " revoke all privileges on tables from " + who);
            all.add("alter default privileges in schema " + schema + " revoke all privileges on sequences from " + who);
        }
        if (now == Right.NOTHING) {
            return all;
        }
        all.add("grant " + (now == Right.ALL ? "all privileges" : "connect") + " on database " + on + " to " + who);
        for (String one : schemas) {
            String schema = SqlText.name(engine, one);
            String what = now == Right.READ ? "select" : now == Right.WRITE ? "select, insert, update, delete" : "all privileges";
            all.add("grant " + (now == Right.ALL ? "all privileges" : "usage") + " on schema " + schema + " to " + who);
            all.add("grant " + what + " on all tables in schema " + schema + " to " + who);
            all.add("alter default privileges in schema " + schema + " grant " + what + " on tables to " + who);
            if (now != Right.READ) {
                all.add("grant usage, select on all sequences in schema " + schema + " to " + who);
                all.add("alter default privileges in schema " + schema + " grant usage, select on sequences to " + who);
            }
        }
        return all;
    }
}
