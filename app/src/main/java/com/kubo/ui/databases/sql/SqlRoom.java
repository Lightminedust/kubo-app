package com.kubo.ui.databases.sql;

import com.kubo.databases.Db;
import com.kubo.databases.Held;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.SqlFlaw;
import java.util.List;

/**
 * What is known of a server that speaks SQL while somebody looks at it.
 *
 * @param base     the database that is open, empty for none
 * @param overview null as long as it was not read
 * @param weights  null as long as they were not read
 */
public record SqlRoom(Held held, String base, List<Db.Database> bases, Scheme scheme, Db.Overview overview, Db.Tables weights, List<SqlFlaw> flaws) {

    static SqlRoom of(Held held) {
        return new SqlRoom(held, "", List.of(), Scheme.EMPTY, null, null, List.of());
    }

    List<SqlFlaw> flaws(Scheme.Table table) {
        return flaws.stream().filter(one -> one.table() != null && one.table().called().equals(table.called())).toList();
    }

    Db.Table weight(Scheme.Table table) {
        return weights == null ? null : weights.tables().stream().filter(one -> one.name().equals(table.name())
                && (table.schema().isEmpty() || one.schema().equals(table.schema()))).findFirst().orElse(null);
    }
}
