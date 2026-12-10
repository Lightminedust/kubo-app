package com.kubo.files;

import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * An archive read once and browsed like folders: its entries arranged by the folders their paths name, including
 * the folders it only holds through what is inside them.
 *
 * <p>Inside the tree, an entry of the archive has the path of the archive followed by its own, so
 * "/srv/site.tar.gz/css/main.css" is "css/main.css" in "/srv/site.tar.gz". A file never has children on the
 * server, so such a path can never mean something else.
 */
public final class ArchiveIndex {

    /** Entries shown at once in one folder of an archive, as for a folder of the server. */
    public static final int MAX_SHOWN = ListingParser.MAX_ENTRIES;

    /** Why an entry is not written as it is. */
    public enum Risk {
        NONE,
        /** Its path climbs out with "..": it would land outside where it is extracted. */
        PARENT,
        /** It sits under a link of the same archive, so writing it would follow the link wherever it points. */
        THROUGH_LINK,
        /** A link pointing outside the archive: harmless written alone, said all the same. */
        LINK_OUT,
        /** An absolute path: tar and unzip write it inside the destination all the same. */
        ABSOLUTE
    }

    private final String path;
    private final ArchiveListing listing;
    private final Map<String, ArchiveMember> byPath = new LinkedHashMap<>();
    private final Map<String, List<ArchiveMember>> children = new HashMap<>();
    private final Map<String, Risk> risks = new HashMap<>();
    private final List<ArchiveMember> risky = new ArrayList<>();
    private final Set<String> implicit = new HashSet<>();
    private int files;
    private int folders;
    private int links;
    private int encrypted;
    private long bytes;
    private long packed;

    private ArchiveIndex(String path, ArchiveListing listing) {
        this.path = Objects.requireNonNull(path, "path");
        this.listing = Objects.requireNonNull(listing, "listing");
        for (ArchiveMember member : listing.members()) {
            Risk risk = riskOf(member);
            if (risk == Risk.PARENT) {
                risks.put(member.path(), risk);
                risky.add(member);
                continue;
            }
            // The last one of a path wins, as tar extracts the last one.
            ArchiveMember previous = byPath.put(member.path(), member);
            if (previous != null && previous.isDirectory() && !member.isDirectory()) {
                byPath.put(member.path(), previous);
            }
        }
        for (ArchiveMember member : List.copyOf(byPath.values())) {
            addFolders(member);
        }
        for (ArchiveMember member : byPath.values()) {
            if (throughLink(member)) {
                risks.put(member.path(), Risk.THROUGH_LINK);
                // A folder only named by the entries under it is not an entry of its own to refuse.
                if (!implicit.contains(member.path())) {
                    risky.add(member);
                }
                continue;
            }
            Risk risk = riskOf(member);
            if (risk != Risk.NONE) {
                risks.put(member.path(), risk);
                if (risk == Risk.LINK_OUT) {
                    risky.add(member);
                }
            }
            children.computeIfAbsent(member.parent(), key -> new ArrayList<>()).add(member);
            if (member.isDirectory()) {
                folders++;
            } else if (member.type() == RemoteEntry.Type.LINK) {
                links++;
            } else {
                files++;
                bytes += member.size();
            }
            if (member.encrypted()) {
                encrypted++;
            }
            packed += Math.max(0, member.packed());
        }
        Comparator<ArchiveMember> order = Comparator.comparing((ArchiveMember member) -> !member.isDirectory())
                .thenComparing(member -> member.name().toLowerCase(Locale.ROOT));
        children.values().forEach(list -> list.sort(order));
    }

    /**
     * @param path where the archive is in the tree: its path on the server, or inside another archive
     */
    public static ArchiveIndex of(String path, ArchiveListing listing) {
        return new ArchiveIndex(path, listing);
    }

    public String path() {
        return path;
    }

    public ArchiveListing listing() {
        return listing;
    }

    public ArchiveFormat format() {
        return listing.format();
    }

    /**
     * The path inside the archive of a path of the tree: "" for the archive itself, empty when the path is not in
     * it.
     */
    public Optional<String> inner(String treePath) {
        if (treePath.equals(path)) {
            return Optional.of("");
        }
        return treePath.startsWith(path + "/") ? Optional.of(treePath.substring(path.length() + 1)) : Optional.empty();
    }

    /** The tree path of an entry. */
    public String treePath(ArchiveMember member) {
        return path + "/" + member.path();
    }

    public Optional<ArchiveMember> member(String inner) {
        return Optional.ofNullable(byPath.get(inner));
    }

    /** What a folder of the archive holds directly; the archive's top for "". */
    public List<ArchiveMember> children(String inner) {
        return children.getOrDefault(inner, List.of());
    }

    /** A folder of the archive as the tree reads a folder of the server. */
    public DirectoryListing listing(String inner) {
        if (!inner.isEmpty() && !member(inner).map(ArchiveMember::isDirectory).orElse(false)) {
            return DirectoryListing.failed(inner.isEmpty() ? path : path + "/" + inner, "Not a folder of the archive");
        }
        List<ArchiveMember> inside = children(inner);
        List<RemoteEntry> entries = new ArrayList<>(Math.min(inside.size(), MAX_SHOWN));
        for (ArchiveMember member : inside) {
            if (entries.size() >= MAX_SHOWN) {
                break;
            }
            entries.add(entry(member));
        }
        return new DirectoryListing(inner.isEmpty() ? path : path + "/" + inner, entries,
                inside.size() > MAX_SHOWN, "");
    }

    /** An entry of the archive as the tree draws an entry of the server. */
    public RemoteEntry entry(ArchiveMember member) {
        int count = member.isDirectory() ? children(member.path()).size() : RemoteEntry.UNKNOWN;
        String linkTarget = member.linkTarget();
        return new RemoteEntry(member.name(), treePath(member), member.type(), member.size(), member.modified(),
                member.permissions(), member.owner(), member.group(), linkTarget, count, true);
    }

    public Risk risk(ArchiveMember member) {
        return risks.getOrDefault(member.path(), Risk.NONE);
    }

    /** Entries not written as they are, or not shown: climbing out, under a link, links pointing out. */
    public List<ArchiveMember> risky() {
        return List.copyOf(risky);
    }

    /** Entries whose path climbs out of the archive or runs through one of its links: never shown, never written. */
    public List<ArchiveMember> refused() {
        return risky.stream().filter(member -> {
            Risk risk = risks.get(member.path());
            return risk == Risk.PARENT || risk == Risk.THROUGH_LINK;
        }).toList();
    }

    public int files() {
        return files;
    }

    public int folders() {
        return folders;
    }

    public int links() {
        return links;
    }

    public int encrypted() {
        return encrypted;
    }

    /** Bytes once everything is extracted. */
    public long bytes() {
        return bytes;
    }

    /** Bytes the entries take inside a zip; 0 for a tar, which does not say. */
    public long packed() {
        return packed;
    }

    /** True when every size is known, which is not the case for a compressed file read without being decompressed. */
    public boolean sizesKnown() {
        return byPath.values().stream().allMatch(ArchiveMember::sizeKnown);
    }

    /** Everything in a folder of the archive, at every depth, the folder itself first; the whole archive for "". */
    public List<ArchiveMember> under(String inner) {
        List<ArchiveMember> found = new ArrayList<>();
        if (inner.isEmpty()) {
            found.addAll(byPath.values().stream().filter(member -> risk(member) != Risk.THROUGH_LINK).toList());
            return found;
        }
        member(inner).ifPresent(found::add);
        String prefix = inner + "/";
        for (ArchiveMember member : byPath.values()) {
            if (member.path().startsWith(prefix) && risk(member) != Risk.THROUGH_LINK) {
                found.add(member);
            }
        }
        return found;
    }

    /** Bytes of the files under a folder of the archive, or of one file. */
    public long bytesUnder(String inner) {
        return under(inner).stream().filter(member -> member.type() == RemoteEntry.Type.FILE)
                .mapToLong(ArchiveMember::size).sum();
    }

    /** The name of the one entry at the top of the archive, or empty when there are several or none. */
    public Optional<String> singleTop() {
        List<ArchiveMember> top = children("");
        return top.size() == 1 ? Optional.of(top.get(0).name()) : Optional.empty();
    }

    /**
     * Entries whose path contains the text, case aside, folders first then by path, at most {@code most}.
     */
    public List<ArchiveMember> search(String text, int most) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return List.of();
        }
        List<ArchiveMember> found = new ArrayList<>();
        for (ArchiveMember member : byPath.values()) {
            if (risk(member) == Risk.THROUGH_LINK) {
                continue;
            }
            if (member.path().toLowerCase(Locale.ROOT).contains(wanted)) {
                found.add(member);
                if (found.size() >= most) {
                    break;
                }
            }
        }
        // Names matching ahead of paths that only pass through a matching folder.
        found.sort(Comparator.comparing((ArchiveMember member) -> !member.name().toLowerCase(Locale.ROOT)
                .contains(wanted)).thenComparing(ArchiveMember::path));
        return found;
    }

    /** How many entries hold the text in their path. */
    public int count(String text) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (ArchiveMember member : byPath.values()) {
            if (risk(member) != Risk.THROUGH_LINK && member.path().toLowerCase(Locale.ROOT).contains(wanted)) {
                count++;
            }
        }
        return count;
    }

    /**
     * What a link of the archive points to inside it, following links along the way, or empty when it leaves the
     * archive or goes round in circles.
     */
    public Optional<ArchiveMember> resolve(ArchiveMember link) {
        ArchiveMember current = link;
        for (int hops = 0; hops < 40 && current != null; hops++) {
            if (current.hardLink()) {
                current = byPath.get(ArchiveMember.clean(current.linkTarget()));
                continue;
            }
            if (current.type() != RemoteEntry.Type.LINK) {
                return Optional.of(current);
            }
            String target = current.linkTarget();
            if (target.startsWith("/")) {
                return Optional.empty();
            }
            String joined = current.parent().isEmpty() ? target : current.parent() + "/" + target;
            String normal = normalize(joined);
            if (normal == null) {
                return Optional.empty();
            }
            current = byPath.get(normal);
        }
        return Optional.empty();
    }

    // Building

    private void addFolders(ArchiveMember member) {
        String parent = member.parent();
        while (!parent.isEmpty() && !byPath.containsKey(parent)) {
            byPath.put(parent, ArchiveMember.folder(parent, storedPrefix(member.stored(), depth(parent))));
            implicit.add(parent);
            parent = parent.contains("/") ? parent.substring(0, parent.lastIndexOf('/')) : "";
        }
    }

    private boolean throughLink(ArchiveMember member) {
        String parent = member.parent();
        while (!parent.isEmpty()) {
            ArchiveMember above = byPath.get(parent);
            if (above != null && above.type() == RemoteEntry.Type.LINK) {
                return true;
            }
            parent = parent.contains("/") ? parent.substring(0, parent.lastIndexOf('/')) : "";
        }
        return false;
    }

    static Risk riskOf(ArchiveMember member) {
        for (String part : member.path().split("/")) {
            if (part.equals("..")) {
                return Risk.PARENT;
            }
        }
        if (member.type() == RemoteEntry.Type.LINK || member.hardLink()) {
            String target = member.linkTarget();
            if (target.startsWith("/")) {
                return Risk.LINK_OUT;
            }
            String joined = member.hardLink() || member.parent().isEmpty() ? target : member.parent() + "/" + target;
            if (!target.isEmpty() && normalize(joined) == null) {
                return Risk.LINK_OUT;
            }
        }
        return member.stored().startsWith("/") ? Risk.ABSOLUTE : Risk.NONE;
    }

    /** A relative path with its "." and ".." worked out, or null when it climbs above its start. */
    static String normalize(String relative) {
        List<String> parts = new ArrayList<>();
        for (String part : relative.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null;
                }
                parts.remove(parts.size() - 1);
            } else {
                parts.add(part);
            }
        }
        return String.join("/", parts);
    }

    private static int depth(String inner) {
        return inner.isEmpty() ? 0 : inner.split("/").length;
    }

    /**
     * The first {@code parts} parts of a stored name, as stored: "./site/css" for two parts of "./site/css/a.css".
     * A folder with no entry of its own is extracted by this, which is what the archive holds before its files.
     */
    static String storedPrefix(String stored, int parts) {
        int seen = 0;
        int i = 0;
        while (i < stored.length()) {
            int slash = stored.indexOf('/', i);
            int end = slash < 0 ? stored.length() : slash;
            String part = stored.substring(i, end);
            if (!part.isEmpty() && !part.equals(".")) {
                seen++;
                if (seen == parts) {
                    return stored.substring(0, end);
                }
            }
            if (slash < 0) {
                break;
            }
            i = slash + 1;
        }
        return stored;
    }
}
