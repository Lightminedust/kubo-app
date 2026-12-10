package com.kubo.files;

import com.kubo.model.files.ArchiveMember;

import java.util.List;
import java.util.Objects;

/**
 * What an archive holds, as the server listed it, or why it could not be listed.
 *
 * @param format    the kind its first bytes say it is, which may not be what its name says
 * @param engine    what listed it: "gnu" or "busybox" tar, "zipinfo" or "python" for a zip, "single" for one
 *                  compressed file. Reading a member later goes through the same.
 * @param truncated more entries than Kubo keeps
 * @param unread    lines of the listing that could not be understood
 * @param warning   what went wrong after some entries were read, such as a damaged end; empty otherwise
 * @param error     why nothing could be listed; empty on success
 * @param missing   the program the server lacks to read it, such as "unzip"; empty otherwise
 */
public record ArchiveListing(ArchiveFormat format, String engine, List<ArchiveMember> members, boolean truncated,
                             int unread, String warning, String error, String missing) {

    public ArchiveListing {
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(warning, "warning");
        Objects.requireNonNull(error, "error");
        Objects.requireNonNull(missing, "missing");
        members = members == null ? List.of() : List.copyOf(members);
    }

    public static ArchiveListing failed(String error) {
        return new ArchiveListing(null, "", List.of(), false, 0, "", error, "");
    }

    public static ArchiveListing needs(String program) {
        return new ArchiveListing(null, "", List.of(), false, 0, "", "", program);
    }

    public boolean failed() {
        return !error.isEmpty() || !missing.isEmpty();
    }
}
