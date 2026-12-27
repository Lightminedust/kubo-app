package com.kubo.databases.sql;

import java.util.ArrayList;
import java.util.List;

/**
 * The lines to the databases of one server. Its SSH takes only so many at once, for all of Kubo: when one more is opened, the one that
 * was quiet the longest goes, and is opened again when it is needed.
 */
public final class SqlSeats {

    /** Ten sessions are what a server takes unless somebody changed it, and the other screens need theirs. */
    private static final int MOST = 4;

    private final List<SqlLine> taken = new ArrayList<>();

    /** Before one more is opened. */
    synchronized void room() {
        taken.removeIf(one -> !one.open());
        for (SqlLine one : List.copyOf(taken)) {
            if (taken.size() < MOST) {
                return;
            }
            if (!one.kept()) {
                taken.remove(one);
                one.close();
            }
        }
    }

    /** It is asked something: it goes last. */
    synchronized void used(SqlLine line) {
        taken.remove(line);
        taken.add(line);
    }
}
