package com.kubo.databases.sql;

import com.kubo.databases.Db;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Something to put right in a database that speaks SQL.
 *
 * @param table   the one it is about, null when it is about none
 * @param index   the index it is about, null for none
 * @param session the connection it is about, null for none
 * @param columns what an index is missing on
 * @param figure  what is said of it: seconds, bytes, rows or how many
 */
public record SqlFlaw(What what, Table table, Db.Index index, Db.Session session, List<String> columns, long figure) {

    public enum What {
        /** Somebody waits for what another connection holds. */
        BLOCKED(true),
        /** A transaction is open, and nothing is done in it. */
        ASLEEP(true),
        /** Nearly nobody more can connect. */
        CROWDED(true),
        /** Deleted rows still take room. */
        DIRTY(false),
        /** A link nothing helps to follow backwards: each deletion reads the whole table. */
        BARE(false),
        /** Read whole again and again. */
        WHOLE(false),
        /** Written each time, and never read. */
        IDLE(false),
        /** Nothing tells one row from another. */
        KEYLESS(false),
        /** Nobody knows what takes its time. */
        UNMEASURED(false);

        private final boolean grave;

        What(boolean grave) {
            this.grave = grave;
        }

        public boolean grave() {
            return grave;
        }
    }

    private static final long ASLEEP = 60;
    private static final long WAITS = 3;
    private static final long WEIGHS = 1 << 20;
    private static final long ROWS = 1_000;

    private static SqlFlaw of(What what, Table table, long figure) {
        return new SqlFlaw(what, table, null, null, List.of(), figure);
    }

    /** What the server itself has to be told about. */
    public static List<SqlFlaw> of(Db.Overview its) {
        List<SqlFlaw> all = new ArrayList<>();
        for (Db.Session one : its.sessions()) {
            if (one.blocked() && one.seconds() >= WAITS) {
                all.add(new SqlFlaw(What.BLOCKED, null, null, one, List.of(), one.seconds()));
            } else if (one.stuck() && one.since() >= ASLEEP) {
                all.add(new SqlFlaw(What.ASLEEP, null, null, one, List.of(), one.since()));
            }
        }
        if (its.maxConnections() > 0 && its.sessions().size() * 5 >= its.maxConnections() * 4) {
            all.add(of(What.CROWDED, null, its.sessions().size()));
        }
        if (its.statistics() == Db.Statistics.EXTENSION || its.statistics() == Db.Statistics.RESTART) {
            all.add(of(What.UNMEASURED, null, 0));
        }
        return all;
    }

    /** What its tables have to be told about. @param now in seconds since 1970 */
    public static List<SqlFlaw> of(Scheme scheme, Db.Tables weights, long now) {
        List<SqlFlaw> all = new ArrayList<>();
        for (Db.Table one : weights.tables()) {
            Table table = scheme.table(one.schema(), one.name());
            if (table == null) {
                continue;
            }
            if (one.dirty() && one.spare() >= WEIGHS) {
                all.add(of(What.DIRTY, table, one.spare()));
            }
            if (one.readWhole()) {
                all.add(of(What.WHOLE, table, one.fullReads()));
            }
            // MySQL makes one by itself for each link.
            for (Link link : table.links()) {
                if (one.rows() >= ROWS && !one.indexes().isEmpty() && one.indexes().stream().noneMatch(index -> starts(index, link.from()))) {
                    all.add(new SqlFlaw(What.BARE, table, null, null, link.from(), one.rows()));
                }
            }
            if (weights.settled(now)) {
                one.indexes().stream().filter(index -> index.idle() && index.bytes() >= WEIGHS)
                        .forEach(index -> all.add(new SqlFlaw(What.IDLE, table, index, null, List.of(), index.bytes())));
            }
        }
        for (Table one : scheme.tables()) {
            if (one.kind() == Kind.TABLE && one.key().isEmpty() && one.rows() > 0) {
                all.add(of(What.KEYLESS, one, one.rows()));
            }
        }
        all.sort(Comparator.comparing(SqlFlaw::what));
        return all;
    }

    /** Whether an index begins with these columns, in any order. */
    private static boolean starts(Db.Index index, List<String> columns) {
        List<String> its = List.of(index.columns().toLowerCase(Locale.ROOT).replaceAll("[\"`]", "").split("\\s*,\\s*"));
        return its.size() >= columns.size() && its.subList(0, columns.size())
                .containsAll(columns.stream().map(one -> one.toLowerCase(Locale.ROOT)).toList());
    }

    public boolean grave() {
        return what.grave();
    }
}
