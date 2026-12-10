package com.kubo.ui.files;

import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.ArchiveSource;
import com.kubo.files.ServerTools;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * The archives opened in the tree, read once and browsed from memory: where each one's bytes come from, what it
 * holds, which are being read, and the folders of the tree waiting for one. An archive inside another is read through
 * it, never written anywhere.
 *
 * <p>A path of the tree under an archive is not a path of the server: the archive's own path, then the path of the
 * entry inside it. A file has no children on the server, so the two never meet.
 */
final class Archives {

    /** Archives inside archives, at most: each level reads the whole of the one holding it. */
    static final int MAX_DEPTH = 3;

    /** An archive read, and the state of the file it was read from, to tell when it changed. */
    private record Read(ArchiveIndex index, ArchiveSource source, long size, Instant modified) {
    }

    /** An entry of an archive: the archive read that holds it, where that archive's bytes come from, the entry. */
    record Located(ArchiveIndex index, ArchiveSource source, ArchiveMember member) {

        String engine() {
            return index.listing().engine();
        }
    }

    private final Map<String, Read> reads = new HashMap<>();
    /** Every archive opened in the tree, kept when what was read is forgotten, to read it again. */
    private final Map<String, RemoteEntry> known = new HashMap<>();
    private final Map<String, AtomicBoolean> reading = new HashMap<>();
    private final Map<String, List<RemoteEntry>> waiting = new HashMap<>();
    private ServerTools tools = ServerTools.unknown();
    private boolean probed;

    // What opens

    /** True when the tree opens this entry like a folder: an archive Kubo can read, by its name. */
    boolean opens(RemoteEntry entry) {
        if (entry.isDirectory()) {
            return false;
        }
        Optional<ArchiveFormat> format = ArchiveFormat.ofName(entry.name());
        if (format.isEmpty()) {
            return false;
        }
        int above = above(entry.path());
        if (above == 0) {
            // On the server, a link to an archive opens too.
            return entry.type() == RemoteEntry.Type.FILE || entry.type() == RemoteEntry.Type.LINK;
        }
        // A zip is read from a file of the server only, and links inside an archive lead nowhere on the server.
        return entry.type() == RemoteEntry.Type.FILE && !format.get().isZip() && above < MAX_DEPTH;
    }

    /**
     * Where an archive's bytes come from: a file of the server, or an entry of an archive read. Empty when it is
     * inside an archive that is not in memory any more, which must be read again first.
     */
    Optional<ArchiveSource> sourceOf(RemoteEntry entry) {
        Optional<ArchiveFormat> format = ArchiveFormat.ofName(entry.name());
        if (format.isEmpty()) {
            return Optional.empty();
        }
        if (above(entry.path()) == 0) {
            return Optional.of(ArchiveSource.onDisk(entry.path(), format.get()));
        }
        return locate(entry.path()).map(located -> ArchiveSource.inside(located.source(), located.engine(),
                located.member(), format.get()));
    }

    /** How many archives opened in the tree hold a path. */
    private int above(String path) {
        int count = 0;
        for (String top : known.keySet()) {
            if (path.startsWith(top + "/")) {
                count++;
            }
        }
        return count;
    }

    // What was read

    /** An archive opened in the tree. */
    void know(RemoteEntry archive) {
        known.put(archive.path(), archive);
    }

    /** Keeps an archive read, in place of any read before. */
    void keep(String path, ArchiveIndex index, ArchiveSource source, RemoteEntry entry) {
        reads.put(path, new Read(index, source, entry.sizeBytes(), entry.modified()));
    }

    /** The archive read at this path, while the file it came from has not changed since. */
    Optional<ArchiveIndex> fresh(RemoteEntry entry) {
        Read read = reads.get(entry.path());
        return read != null && read.size() == entry.sizeBytes() && read.modified().equals(entry.modified())
                ? Optional.of(read.index()) : Optional.empty();
    }

    /** The archive read at exactly this path. */
    Optional<ArchiveIndex> at(String path) {
        Read read = reads.get(path);
        return read == null ? Optional.empty() : Optional.of(read.index());
    }

    /** Where the bytes of the archive read at exactly this path come from. */
    Optional<ArchiveSource> sourceAt(String path) {
        Read read = reads.get(path);
        return read == null ? Optional.empty() : Optional.of(read.source());
    }

    /**
     * What was read of the deepest archive opened in the tree that holds a path, the archive itself aside; null when
     * that one is not read yet, even if an archive around it is: its entries are not the outer one's.
     */
    private Read holding(String path) {
        RemoteEntry holder = knownHolder(path);
        return holder == null ? null : reads.get(holder.path());
    }

    /** The entry a path of the tree names inside an archive read, when it is one. */
    Optional<Located> locate(String path) {
        Read read = holding(path);
        if (read == null) {
            return Optional.empty();
        }
        return read.index().inner(path).flatMap(inner -> read.index().member(inner))
                .map(member -> new Located(read.index(), read.source(), member));
    }

    /** A folder of an archive read, as the tree reads a folder of the server. */
    Optional<DirectoryListing> listingAt(String path) {
        Read read = holding(path);
        if (read == null) {
            return Optional.empty();
        }
        return read.index().inner(path).map(inner -> read.index().listing(inner));
    }

    /** True for a path of the tree inside an archive, which is not a path of the server. */
    boolean inside(String path) {
        return above(path) > 0;
    }

    /** True for an archive opened in the tree, or anything in one: nothing can be written there. */
    boolean archiveOrInside(RemoteEntry entry) {
        return inside(entry.path()) || known.containsKey(entry.path()) || opens(entry);
    }

    /** The deepest archive opened in the tree that holds a path, or null. */
    RemoteEntry knownHolder(String path) {
        RemoteEntry found = null;
        for (Map.Entry<String, RemoteEntry> archive : known.entrySet()) {
            String top = archive.getKey();
            if (path.startsWith(top + "/") && (found == null || top.length() > found.path().length())) {
                found = archive.getValue();
            }
        }
        return found;
    }

    /** The kind of the deepest archive holding a path, or of the archive at it, as the tree writes it. */
    Optional<String> tagOf(String path) {
        Read exact = reads.get(path);
        if (exact != null) {
            return Optional.of(exact.index().format().tag());
        }
        Read read = holding(path);
        if (read != null) {
            return Optional.of(read.index().format().tag());
        }
        RemoteEntry archive = known.containsKey(path) ? known.get(path) : knownHolder(path);
        return archive == null ? Optional.empty() : ArchiveFormat.ofName(archive.name()).map(ArchiveFormat::tag);
    }

    /**
     * The folder of the server a path of the tree is in: the path itself on the server, else the folder holding the
     * outermost archive it is in.
     */
    String serverFolder(String path) {
        String outer = outermost(path);
        return outer == null ? path : RemoteEntry.parentOf(outer).orElse("/");
    }

    /** The outermost archive opened in the tree that is this path or holds it, or null. */
    String outermost(String path) {
        String outer = null;
        for (String top : known.keySet()) {
            if ((path.equals(top) || path.startsWith(top + "/")) && (outer == null || top.length() < outer.length())) {
                outer = top;
            }
        }
        return outer;
    }

    /** Forgets an archive read and those read through it, so they are read again. */
    void forget(String path) {
        reads.keySet().removeIf(key -> key.equals(path) || key.startsWith(path + "/"));
    }

    /**
     * Forgets the archives read in one folder of the server, and those read through them.
     *
     * @return the archives forgotten
     */
    List<String> forgetIn(String folder) {
        List<String> gone = new ArrayList<>();
        for (String top : List.copyOf(known.keySet())) {
            if (!inside(top) && RemoteEntry.parentOf(top).orElse("").equals(folder) && reads.containsKey(top)) {
                forget(top);
                gone.add(top);
            }
        }
        return gone;
    }

    // Reading

    /** Marks an archive as being read; a read already running for the same path is stopped. */
    AtomicBoolean startReading(String path) {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean previous = reading.put(path, cancelled);
        if (previous != null) {
            previous.set(true);
        }
        return cancelled;
    }

    /** The reading is over; true when it is still the one running for that path. */
    boolean doneReading(String path, AtomicBoolean token) {
        return reading.remove(path, token);
    }

    boolean isReading(String path) {
        return reading.containsKey(path);
    }

    /** The archive being read that a path of the tree is inside, the deepest, or null. */
    String pendingFor(String path) {
        String found = null;
        for (String top : reading.keySet()) {
            if (path.startsWith(top + "/") && (found == null || top.length() > found.length())) {
                found = top;
            }
        }
        return found;
    }

    /** A folder, or an archive, of the tree inside an archive being read, waiting for it. */
    void await(String archive, RemoteEntry entry) {
        List<RemoteEntry> list = waiting.computeIfAbsent(archive, key -> new ArrayList<>());
        list.removeIf(waits -> waits.path().equals(entry.path()));
        list.add(entry);
    }

    /** What waits for an archive, now it is read or failed. */
    List<RemoteEntry> waitingFor(String archive) {
        List<RemoteEntry> found = waiting.remove(archive);
        return found == null ? List.of() : found;
    }

    /** Stops reading the archives no longer open in the tree. */
    void stopUnless(Predicate<String> open) {
        reading.forEach((path, cancelled) -> {
            if (!open.test(path)) {
                cancelled.set(true);
            }
        });
    }

    // The server's programs

    ServerTools tools() {
        return tools;
    }

    /** True until the server was asked once which programs it has. */
    boolean toolsUnknown() {
        return !probed;
    }

    void setTools(ServerTools tools) {
        this.tools = tools;
        this.probed = !tools.isUnknown();
    }
}
