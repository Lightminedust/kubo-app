package com.kubo.model.packages;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * The server, as far as its packages are concerned.
 *
 * @param now     its clock when it was read, null when it did not say
 * @param system  what it calls itself, "Ubuntu 26.04.1 LTS", with {@code id} "ubuntu" and {@code code} "noble" for programs
 * @param kernel  the one that runs
 * @param up      the seconds it has been up
 * @param born    when it first started, as far as the keys it made for SSH say; null when they do not
 * @param working something Kubo asked apt for is still going on there
 */
public record Machine(Instant now, ZoneOffset zone, String system, String id, String code, String arch, String kernel, String apt,
                      long up, Instant born, boolean systemd, boolean working) {

    public static final Machine UNKNOWN = new Machine(null, ZoneOffset.UTC, "", "", "", "", "", "", 0, null, false, false);

    /** An instant in the time of the server, as its own files are dated. */
    public LocalDateTime at(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, zone);
    }

    public LocalDateTime clock() {
        return at(now);
    }
}
