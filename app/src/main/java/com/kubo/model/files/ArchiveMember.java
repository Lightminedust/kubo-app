package com.kubo.model.files;

import java.time.Instant;
import java.util.Objects;

/**
 * One entry of an archive, as the archive lists it.
 *
 * @param path        where it sits inside the archive, cleaned up: "site/css/main.css", never with a leading "./"
 *                    or "/" nor a trailing "/"
 * @param stored      the name exactly as the archive holds it, which is what extracting it must be asked for
 * @param size        bytes once extracted; 0 when not known
 * @param sizeKnown   false for a compressed file whose size only reading it whole would tell
 * @param permissions symbolic mode such as "-rw-r--r--", empty when the archive keeps none (a zip made on Windows)
 * @param linkTarget  where a link points, or what a hard link repeats; empty otherwise
 * @param hardLink    a second name for another entry of the archive, whose content it shares
 * @param encrypted   a zip entry that needs a password to be read
 * @param packed      bytes it takes in the archive, for a zip entry; -1 when the archive does not say
 */
public record ArchiveMember(
        String path,
        String stored,
        RemoteEntry.Type type,
        long size,
        boolean sizeKnown,
        Instant modified,
        String permissions,
        String owner,
        String group,
        String linkTarget,
        boolean hardLink,
        boolean encrypted,
        long packed
) {

    public ArchiveMember {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(stored, "stored");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(modified, "modified");
        Objects.requireNonNull(permissions, "permissions");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(linkTarget, "linkTarget");
        if (path.isEmpty()) {
            throw new IllegalArgumentException("path cannot be empty");
        }
        if (size < 0) {
            throw new IllegalArgumentException("size cannot be negative");
        }
    }

    /** A folder the archive holds only through what is inside it, with no entry of its own. */
    public static ArchiveMember folder(String path, String stored) {
        return new ArchiveMember(path, stored, RemoteEntry.Type.DIRECTORY, 0, true, Instant.EPOCH, "", "", "", "",
                false, false, -1);
    }

    public boolean isDirectory() {
        return type == RemoteEntry.Type.DIRECTORY;
    }

    /** The last part of its path. */
    public String name() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /** The path of the folder holding it inside the archive, empty at the top. */
    public String parent() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /**
     * A path as an archive stores it, cleaned up the way {@link #path} is: empty when nothing is left, as for "./".
     * A ".." stays, so it can be told.
     */
    public static String clean(String stored) {
        StringBuilder clean = new StringBuilder();
        for (String part : stored.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (!clean.isEmpty()) {
                clean.append('/');
            }
            clean.append(part);
        }
        return clean.toString();
    }
}
