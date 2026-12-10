package com.kubo.files;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The archives Kubo opens like folders and can write: tar alone or compressed, zip, and one file compressed on its
 * own. Known by name first, so the tree can draw them as archives before anything is read; by their first bytes once
 * read, so a misnamed one is still read for what it is.
 */
public enum ArchiveFormat {

    TAR("tar", "", ".tar"),
    TAR_GZ("tar.gz", "gzip", ".tar.gz"),
    TAR_BZ2("tar.bz2", "bzip2", ".tar.bz2"),
    TAR_XZ("tar.xz", "xz", ".tar.xz"),
    TAR_ZST("tar.zst", "zstd", ".tar.zst"),
    ZIP("zip", "", ".zip"),
    /** One file compressed on its own, such as a rotated log. */
    GZ("gz", "gzip", ".gz"),
    BZ2("bz2", "bzip2", ".bz2"),
    XZ("xz", "xz", ".xz"),
    ZST("zst", "zstd", ".zst");

    /** What Kubo can write, the most useful first: tar.gz keeps owners and modes and opens everywhere. */
    public static final List<ArchiveFormat> WRITABLE = List.of(TAR_GZ, ZIP, TAR_XZ, TAR_ZST, TAR_BZ2, TAR);

    /** Name endings, the longest first, so "a.tar.gz" is a compressed tar and not a compressed file. */
    private static final List<Map.Entry<String, ArchiveFormat>> ENDINGS = List.of(
            Map.entry(".tar.gz", TAR_GZ), Map.entry(".tgz", TAR_GZ),
            Map.entry(".tar.bz2", TAR_BZ2), Map.entry(".tbz2", TAR_BZ2), Map.entry(".tbz", TAR_BZ2),
            Map.entry(".tar.xz", TAR_XZ), Map.entry(".txz", TAR_XZ),
            Map.entry(".tar.zst", TAR_ZST), Map.entry(".tzst", TAR_ZST),
            Map.entry(".tar", TAR),
            Map.entry(".zip", ZIP), Map.entry(".jar", ZIP), Map.entry(".war", ZIP), Map.entry(".ear", ZIP),
            Map.entry(".whl", ZIP),
            Map.entry(".gz", GZ), Map.entry(".bz2", BZ2), Map.entry(".xz", XZ), Map.entry(".zst", ZST));

    private final String tag;
    private final String compressor;
    private final String extension;

    ArchiveFormat(String tag, String compressor, String extension) {
        this.tag = tag;
        this.compressor = compressor;
        this.extension = extension;
    }

    /** How it is written in the tree: "tar.gz", "zip". */
    public String tag() {
        return tag;
    }

    /** The program that compresses and decompresses it, empty for a plain tar and for zip. */
    public String compressor() {
        return compressor;
    }

    /** The ending a new archive of this kind is given. */
    public String extension() {
        return extension;
    }

    public boolean isTar() {
        return this == TAR || this == TAR_GZ || this == TAR_BZ2 || this == TAR_XZ || this == TAR_ZST;
    }

    public boolean isZip() {
        return this == ZIP;
    }

    /** One compressed file, not a collection of them. */
    public boolean isSingle() {
        return this == GZ || this == BZ2 || this == XZ || this == ZST;
    }

    /** The program that must be on the server to read it. */
    public String reader() {
        return isZip() ? "unzip" : compressor.isEmpty() ? "tar" : compressor;
    }

    /** The program that must be on the server to write it. */
    public String writer() {
        return isZip() ? "zip" : compressor.isEmpty() ? "tar" : compressor;
    }

    /**
     * Decompresses standard input to standard output; empty when there is nothing to decompress.
     */
    public String decompress() {
        return switch (compressor) {
            case "gzip" -> "gzip -dc";
            case "bzip2" -> "bzip2 -dc";
            case "xz" -> "xz -dc";
            case "zstd" -> "zstd -dcq";
            default -> "";
        };
    }

    /**
     * Compresses standard input to standard output; empty when there is nothing to compress. xz and zstd use every
     * core, which is most of the time they take on a large folder.
     */
    public String compress() {
        return switch (compressor) {
            case "gzip" -> "gzip -c";
            case "bzip2" -> "bzip2 -c";
            case "xz" -> "xz -c -T0";
            case "zstd" -> "zstd -q -c -T0";
            default -> "";
        };
    }

    /** The same compression around a tar: a compressed file found to hold a tar is read as one. */
    public ArchiveFormat withTar() {
        return switch (this) {
            case GZ -> TAR_GZ;
            case BZ2 -> TAR_BZ2;
            case XZ -> TAR_XZ;
            case ZST -> TAR_ZST;
            default -> this;
        };
    }

    /** The kind a name says it is, or empty when it says nothing Kubo can open. */
    public static Optional<ArchiveFormat> ofName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, ArchiveFormat> ending : ENDINGS) {
            if (lower.length() > ending.getKey().length() && lower.endsWith(ending.getKey())) {
                return Optional.of(ending.getValue());
            }
        }
        return Optional.empty();
    }

    /** The kind its tag names, as the server writes it back. */
    public static Optional<ArchiveFormat> ofTag(String tag) {
        for (ArchiveFormat format : values()) {
            if (format.tag.equals(tag)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }

    /**
     * The name without what makes it an archive: "site.tar.gz" gives "site", "access.log.gz" gives "access.log".
     * Never empty.
     */
    public static String baseName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, ArchiveFormat> ending : ENDINGS) {
            if (lower.length() > ending.getKey().length() && lower.endsWith(ending.getKey())) {
                return name.substring(0, name.length() - ending.getKey().length());
            }
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
