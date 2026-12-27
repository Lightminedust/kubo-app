package com.kubo.model.packages;

import java.time.Instant;

/**
 * What the server does with its packages on its own.
 *
 * @param reads    it reads what the sources offer every day
 * @param installs it installs what they correct
 * @param tool     the program that installs them is there
 * @param all      every update, and not only those of security
 * @param next     when it will install again, null when that is not planned
 * @param last     when it last did
 */
public record Habits(boolean reads, boolean installs, boolean tool, boolean all, Instant next, Instant last) {

    public static final Habits NONE = new Habits(false, false, false, false, null, null);

    /** The corrections of security come without anybody asking. */
    public boolean secured() {
        return installs && tool && next != null;
    }
}
