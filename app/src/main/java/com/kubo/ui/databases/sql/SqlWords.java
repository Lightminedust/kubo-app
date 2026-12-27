package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.sql.SqlFlaw;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import javafx.scene.paint.Color;

/** What is said of a database that speaks SQL. */
public final class SqlWords {

    private SqlWords() {
    }

    static Color ink(SqlFlaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    static String said(SqlFlaw flaw) {
        String table = flaw.table() == null ? "" : flaw.table().called();
        return switch (flaw.what()) {
            case BLOCKED -> t("{0} waits for {1}", who(flaw.session()), DataWords.lasts(flaw.figure()));
            case ASLEEP -> t("{0} left a transaction open", who(flaw.session()));
            case CROWDED -> t("nearly no place left to connect");
            case DIRTY -> t("{0}: {1} held for nothing", table, Figures.bytes(flaw.figure()));
            case BARE -> t("{0}: no index on {1}", table, String.join(", ", flaw.columns()));
            case WHOLE -> t("{0} is read whole", table);
            case IDLE -> t("{0}: an index nobody reads", table);
            case KEYLESS -> t("{0} has no key", table);
            case UNMEASURED -> t("its queries are not measured");
        };
    }

    static String detail(SqlFlaw flaw) {
        return switch (flaw.what()) {
            case BLOCKED -> t("connection {0} holds what it wants", flaw.session().blockedBy().get(0));
            case ASLEEP -> t("for {0}, nothing done in it", DataWords.lasts(flaw.figure()));
            case CROWDED -> t("{0} connections", flaw.figure());
            case DIRTY -> t("rows that were deleted or replaced");
            case BARE -> t("{0} rows read at each deletion", DataWords.brief(flaw.figure()));
            case WHOLE -> t("{0} times, more than by an index", DataWords.brief(flaw.figure()));
            case IDLE -> flaw.index().name() + "  \u00b7  " + Figures.bytes(flaw.index().bytes());
            case KEYLESS -> t("two rows alike cannot be told apart");
            case UNMEASURED -> t("nobody knows which one is slow");
        };
    }

    static String cure(SqlFlaw flaw) {
        return switch (flaw.what()) {
            case BLOCKED -> t("see it");
            case ASLEEP -> t("end it");
            case CROWDED -> t("see them");
            case DIRTY -> t("give it back");
            case BARE -> t("create it");
            case WHOLE -> t("see its indexes");
            case IDLE -> t("delete it");
            case KEYLESS -> t("choose one");
            case UNMEASURED -> t("measure them");
        };
    }

    /** @param most how many there may be, 0 when it is not known */
    public static String connections(int many, int most) {
        if (most <= 0) {
            return many == 1 ? t("1 connection") : t("{0} connections", many);
        }
        return many == 0 ? t("none of {0} connections", most) : many == 1 ? t("1 of {0} connections", most) : t("{0} of {1} connections", many, most);
    }

    static String who(Db.Session its) {
        return !its.app().isEmpty() ? its.app() : !its.user().isEmpty() ? its.user() : its.client();
    }
}
