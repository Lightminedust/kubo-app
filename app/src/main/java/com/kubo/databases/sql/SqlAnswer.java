package com.kubo.databases.sql;

import java.time.Duration;
import java.util.Collections;
import java.util.List;

/**
 * What came back for one statement.
 *
 * @param names   of its columns, empty when it gives no rows
 * @param rows    each value as the database writes it, null for none
 * @param touched how many rows it changed or gave, -1 when that was not said
 * @param wrong   why it was refused, empty when it was not
 * @param line    where in the statement it stumbled, counted from 1, 0 when that was not said
 * @param column  the same on that line
 * @param notes   what the database said beside it
 * @param more    whether there were more rows than were asked for
 */
public record SqlAnswer(List<String> names, List<List<String>> rows, long touched, String wrong, int line, int column, List<String> notes,
                        Duration took, boolean more) {

    public SqlAnswer {
        names = List.copyOf(names);
        rows = Collections.unmodifiableList(rows);
        notes = List.copyOf(notes);
    }

    public boolean refused() {
        return !wrong.isEmpty();
    }

    /** The first value of the first row, null when there is none. */
    public String one() {
        return rows.isEmpty() || rows.get(0).isEmpty() ? null : rows.get(0).get(0);
    }

    SqlAnswer rows(List<List<String>> kept, boolean more) {
        return new SqlAnswer(names, kept, touched, wrong, line, column, notes, took, more);
    }

    /** The same, its place counted from further down: the statement was sent inside of another one. */
    SqlAnswer under(int lines) {
        return new SqlAnswer(names, rows, touched, wrong, line > lines ? line - lines : line, column, notes, took, more);
    }
}
