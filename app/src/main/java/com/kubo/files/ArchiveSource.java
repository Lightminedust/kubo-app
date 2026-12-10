package com.kubo.files;

import com.kubo.model.files.ArchiveMember;

import java.util.Objects;

/**
 * Where an archive's bytes come from: a file of the server, or an entry of another archive, read through it without
 * anything written on the server.
 *
 * @param treePath where it is in the tree
 * @param format   what it is, by its first bytes when it is a file of the server, by its name inside another
 * @param diskPath its path on the server; empty inside another archive
 * @param parent   the archive holding it, or null
 * @param engine   how the archive holding it was listed, which is how its entries are read; empty for a file
 * @param member   the entry of the archive holding it, or null
 */
public record ArchiveSource(String treePath, ArchiveFormat format, String diskPath, ArchiveSource parent,
                            String engine, ArchiveMember member) {

    public ArchiveSource {
        Objects.requireNonNull(treePath, "treePath");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(diskPath, "diskPath");
        Objects.requireNonNull(engine, "engine");
        if (diskPath.isEmpty() == (parent == null)) {
            throw new IllegalArgumentException("an archive is either on the server or inside another one");
        }
    }

    /** An archive that is a file of the server. */
    public static ArchiveSource onDisk(String path, ArchiveFormat format) {
        return new ArchiveSource(path, format, path, null, "", null);
    }

    /** An archive that is an entry of another archive, listed by {@code engine}. */
    public static ArchiveSource inside(ArchiveSource parent, String engine, ArchiveMember member, ArchiveFormat format) {
        return new ArchiveSource(parent.treePath() + "/" + member.path(), format, "", parent, engine, member);
    }

    public boolean onDisk() {
        return parent == null;
    }

    /** How deep inside other archives it is: 0 on the server. */
    public int depth() {
        return parent == null ? 0 : parent.depth() + 1;
    }

    /** The file of the server this all comes from. */
    public String file() {
        return parent == null ? diskPath : parent.file();
    }
}
