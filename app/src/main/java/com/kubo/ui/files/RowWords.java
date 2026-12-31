package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.files.BranchTree.Column;
import com.kubo.ui.files.BranchTree.SortKey;
import com.kubo.ui.scope.Format;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** What a row of the tree says: the name with its ending apart, and on its right what its column is sorted by. */
final class RowWords {

    private RowWords() {
    }

    /**
     * What stands on the right of a row: how long ago it changed in a column sorted by date, what it weighs
     * otherwise, a folder by its bytes once its column was weighed, by its entries until then. Nothing for a folder
     * that is closed to this account.
     */
    static String value(Column column, RemoteEntry entry, Instant now) {
        if (entry.isDirectory() && !entry.readable()) {
            return ""; // Its folder and its name in red say it.
        }
        if (column.sortKey == SortKey.DATE) {
            return age(entry.modified(), now);
        }
        Long weighed = column.weights.get(entry.path());
        return switch (entry.type()) {
            case DIRECTORY -> column.sortKey == SortKey.SIZE && !column.weights.isEmpty()
                    ? weighed == null ? t("not counted") : Format.bytes(weighed)
                    : entry.childCount() >= 0 ? Format.count(entry.childCount()) : "";
            case FILE -> Format.bytes(entry.sizeBytes());
            default -> "";
        };
    }

    /** How long ago, in the fewest letters: "12 min", "5 h", "3 d", then the day, then the month and its year. */
    static String age(Instant modified, Instant now) {
        if (modified.equals(Instant.EPOCH)) {
            return "";
        }
        Duration since = Duration.between(modified, now);
        if (!since.isNegative()) {
            if (since.toMinutes() < 1) {
                return t("now");
            }
            if (since.toHours() < 1) {
                return since.toMinutes() + " min";
            }
            if (since.toDays() < 1) {
                return since.toHours() + " h";
            }
            if (since.toDays() < 14) {
                return since.toDays() + (Words.french() ? " j" : " d");
            }
        }
        Locale locale = Words.french() ? Locale.FRANCE : Locale.ENGLISH;
        LocalDate day = LocalDate.ofInstant(modified, ZoneId.systemDefault());
        boolean near = Math.abs(since.toDays()) < 300;
        return DateTimeFormatter.ofPattern(near ? "d MMM" : "MMM yyyy", locale).format(day);
    }

    /** Where a name's ending starts, its dot included; its length when it has none. */
    static int ending(RemoteEntry entry) {
        String name = entry.name();
        if (entry.type() != RemoteEntry.Type.FILE) {
            return name.length();
        }
        String extension = entry.extension();
        if (extension.isEmpty()) {
            return name.length();
        }
        int at = name.length() - extension.length() - 1;
        // Both halves of an archive's ending belong together.
        return name.substring(0, at).toLowerCase(Locale.ROOT).endsWith(".tar") ? at - 4 : at;
    }

    /** The order a column is in, said on the word clicked to change it. */
    static String order(SortKey key, boolean ascending) {
        return switch (key) {
            case NAME -> ascending ? t("name a to z") : t("name z to a");
            case DATE -> ascending ? t("oldest first") : t("newest first");
            case SIZE -> ascending ? t("smallest first") : t("largest first");
            case TYPE -> ascending ? t("type a to z") : t("type z to a");
        };
    }
}
