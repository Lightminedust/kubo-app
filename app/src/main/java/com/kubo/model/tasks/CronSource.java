package com.kubo.model.tasks;

import java.util.List;
import java.util.Objects;

/**
 * Where cron lines are written: a user's crontab, or a system file ({@code /etc/crontab}, {@code /etc/cron.d/…})
 * whose lines name the user each one runs as.
 *
 * @param name the user for a crontab, the path for a file
 * @param text the whole content as it was read, so a change can be checked against it before it is written
 */
public record CronSource(Kind kind, String name, String text) {

    public enum Kind { USER, FILE }

    public CronSource {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        text = text == null ? "" : text;
    }

    public List<String> lines() {
        return List.of(text.split("\\R", -1));
    }

    /** Where it is, in the words the screen uses. */
    public String describe() {
        return kind == Kind.USER ? "crontab of " + name : name;
    }

    /** The group a line of this source is shown under. */
    public String group() {
        return kind == Kind.USER ? "cron · " + name : "cron · system";
    }
}
