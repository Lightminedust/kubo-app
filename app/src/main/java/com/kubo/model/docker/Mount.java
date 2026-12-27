package com.kubo.model.docker;

import java.util.Objects;

/**
 * A folder or volume mounted into a container.
 *
 * @param type        "bind" for a host folder, "volume" for a named Docker volume, etc.
 * @param source      the host folder or the volume name
 * @param destination where it appears inside the container
 * @param readWrite   true when the container may write to it
 */
public record Mount(String type, String source, String destination, boolean readWrite) {

    private static final java.util.regex.Pattern NAMELESS = java.util.regex.Pattern
            .compile("(?:.*/volumes/)?[0-9a-f]{64}(?:/_data)?");

    public Mount {
        type = type == null || type.isBlank() ? "volume" : type;
        Objects.requireNonNull(destination, "destination");
        source = source == null ? "" : source;
    }

    public boolean isBind() {
        return type.equalsIgnoreCase("bind");
    }

    /** True for a volume Docker keeps, not for one held in memory. */
    public boolean isVolume() {
        return type.equalsIgnoreCase("volume");
    }

    /**
     * True for a volume nobody named, which the image asked for: Docker calls it by sixty-four figures, and gives
     * another one to the next container.
     */
    public boolean isNameless() {
        return isVolume() && (source.isEmpty() || NAMELESS.matcher(source).matches());
    }

    private static final java.util.regex.Pattern KEPT = java.util.regex.Pattern.compile(".*/volumes/([^/]+)/_data/?");
    /** What containers are given of the server for another reason than to keep something: its clock, its sockets, its devices. */
    private static final java.util.regex.Pattern PLUMBING = java.util.regex.Pattern.compile(
            ".*\\.sock|/(?:etc/(?:localtime|timezone|hosts|resolv\\.conf|passwd|group|machine-id|os-release|ssl/certs.*)"
                    + "|usr/share/zoneinfo.*|proc|sys|dev|run|var/run|lib/modules|boot)(?:/.*)?|/");

    /** The name of the volume, whether Docker gave it or the folder it keeps it in. */
    public String volume() {
        java.util.regex.Matcher kept = KEPT.matcher(source);
        return kept.matches() ? kept.group(1) : source;
    }

    /** True for a folder or a file of the server that is there for the container to work, and holds none of its data. */
    public boolean isPlumbing() {
        return isBind() && PLUMBING.matcher(source).matches();
    }
}
