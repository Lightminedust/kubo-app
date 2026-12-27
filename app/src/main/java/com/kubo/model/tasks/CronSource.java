package com.kubo.model.tasks;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Where cron lines are written: a user's crontab, or a system file ({@code /etc/crontab}, {@code /etc/cron.d/…})
 * whose lines name the user each one runs as.
 *
 * @param name    the user for a crontab, the path for a file
 * @param text    the whole content as it was read, so a change can be checked against it before it is written
 * @param rights  who may do what with the file, in octal: 644; empty when nobody asked
 * @param owner   whose file it is; empty when nobody asked
 * @param ended   false when its last line has no end
 * @param shipped true when a package of the distribution brought it
 * @param changed when it was last written, null when nobody could say
 */
public record CronSource(Kind kind, String name, String text, String rights, String owner, boolean ended,
                         boolean shipped, Instant changed) {

    public enum Kind { USER, FILE }

    /** What Debian's cron takes for the name of a file in /etc/cron.d. */
    private static final Pattern TAKEN = Pattern.compile("[A-Za-z0-9_-]+");

    public CronSource {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        text = text == null ? "" : text;
        rights = rights == null ? "" : rights;
        owner = owner == null ? "" : owner;
    }

    /** One nothing is known about but what is in it. */
    public CronSource(Kind kind, String name, String text) {
        this(kind, name, text, "", "", true, false, null);
    }

    public CronSource changed(Instant at) {
        return new CronSource(kind, name, text, rights, owner, ended, shipped, at);
    }

    public List<String> lines() {
        return List.of(text.split("\\R", -1));
    }

    public String shortName() {
        return name.substring(name.lastIndexOf('/') + 1);
    }

    /** Why cron reads none of it, whatever its lines say; null when nothing keeps it from it. */
    Trouble ignored(boolean debian) {
        if (kind == Kind.USER) {
            return null;
        }
        if (debian && name.startsWith("/etc/cron.d/") && !TAKEN.matcher(shortName()).matches()) {
            return Trouble.of(Trouble.Kind.FILE_NAME, name);
        }
        if (!owner.isEmpty() && !owner.equals("root")) {
            return new Trouble(Trouble.Kind.FILE_RIGHTS, name, owner, -1);
        }
        if (rights.matches("[0-7]{3,4}")) {
            int mode = Integer.parseInt(rights, 8);
            // Cronie wants more: nobody else may write it, and nobody may run it.
            if ((mode & 022) != 0 || !debian && (mode & 0111) != 0) {
                return new Trouble(Trouble.Kind.FILE_RIGHTS, name, "", -1);
            }
        }
        return ended ? null : Trouble.of(Trouble.Kind.FILE_END, name);
    }
}
