package com.kubo.model.packages;

import java.util.List;

/**
 * Something apt is asked for.
 *
 * @param names what it is about, empty for what is about everything; with their version for {@link Kind#BACK}
 */
public record Job(Kind kind, List<String> names) {

    public enum Kind {
        /** Reads again what the sources offer. */
        READ,
        /** Installs all that waits, with what comes along, and removes nothing. */
        UPGRADE,
        /** Installs what is kept back too, even when something has to leave for it. */
        ALL,
        /** Installs what waits of one program. */
        ONE,
        INSTALL, REMOVE,
        /** Removes it with its settings. */
        PURGE,
        /** Deletes the settings that were left by what is not there any more, and nothing else. */
        SETTINGS,
        /** Removes what nothing needs any more. */
        SPARE,
        /** Goes back to versions that were there before. */
        BACK,
        /** Puts its files again as they came. */
        AGAIN,
        /** Finishes what was stopped half way. */
        REPAIR
    }

    public Job {
        names = List.copyOf(names);
    }

    public Job(Kind kind) {
        this(kind, List.of());
    }

    /** Versions change, or programs come and go. */
    public boolean changes() {
        return kind != Kind.READ;
    }
}
