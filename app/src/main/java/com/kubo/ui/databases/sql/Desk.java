package com.kubo.ui.databases.sql;

import com.kubo.databases.Db;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlShape.Wish;
import java.util.List;
import java.util.Map;

/** What the pages beside a table ask of the screen. */
interface Desk {

    Db.Engine engine();

    SqlRoom room();

    Table table();

    /** What the table weighs and its indexes, null as long as it was not read. */
    Db.Table weight();

    // The row that is picked

    /** Every value of it, whole; null for a new one. */
    List<String> row();

    /** Which column of it was clicked, empty for none. */
    String column();

    void save(Map<String, String> values);

    void add(Map<String, String> values);

    void copy();

    void remove();

    void follow(Link link, String value);

    /** The rows of another table that lead to this one. */
    void those(Table other, Link link);

    // The table

    void write(SqlPaper.Kind kind, boolean shown);

    void bring();

    void column(Wish was);

    /** Statements that change its shape. @param words what is said once it is done */
    void shape(String words, List<String> statements);

    void dropColumn(String name);

    void index(List<String> columns, boolean unique);

    void dropIndex(Db.Index index);

    void rename(String name);

    void clean();

    void empty();

    void drop();

    void clip(String words);

    /** What makes it, put in the editor. */
    void written();
}
