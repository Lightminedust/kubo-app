package com.kubo.connection;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * When each server was last looked at from this computer, and how full its disks were then: what happened since, and how
 * fast a disk fills, are counted from there. Times and figures only; nothing of it is on the server.
 */
public final class Visits {

    /** Opening a server again within that time is the same visit. */
    static final long APART = 3_600_000;
    /** Servers nobody looked at for the longest are forgotten beyond this many. */
    private static final int MOST = 200;
    private static final int ADDRESSES = 20;

    /**
     * @param at     when it ended, in milliseconds
     * @param disks  what was used of each filesystem, in bytes, by where it is
     * @param sizes  how large each of them is
     * @param faults how many things had to be repaired, or null when that was not read
     * @param system what it runs, such as "Debian GNU/Linux 12", or empty
     */
    public record Visit(long at, Map<String, Long> disks, Map<String, Long> sizes, Integer faults, String system) {

        public Visit {
            disks = disks == null ? Map.of() : Map.copyOf(disks);
            sizes = sizes == null ? Map.of() : Map.copyOf(sizes);
            system = system == null ? "" : system;
        }

        public Visit(long at, Map<String, Long> disks) {
            this(at, disks, Map.of(), null, "");
        }
    }

    /**
     * @param before the visit that came before the last one, a while apart from it; null when there was none
     * @param from   the addresses the visits came from, the latest one last
     */
    record Kept(Visit last, Visit before, List<String> from) {

        Kept {
            from = from == null ? List.of() : List.copyOf(from);
        }
    }

    public record Document(Map<String, Kept> servers) {
    }

    private static final Object LOCK = new Object();
    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();

    public Visits(Path file) {
        this.file = file;
    }

    public static Visits standard() {
        return new Visits(Path.of(System.getProperty("user.home"), ".kubo", "visits.json"));
    }

    /** The visit before this one, or null when this is the first. */
    public Visit before(String server, long now) {
        synchronized (LOCK) {
            Kept kept = read().get(server);
            return kept == null ? null : now - kept.last().at() > APART ? kept.last() : kept.before();
        }
    }

    /** The last visit, or null when there was none. */
    public Visit last(String server) {
        synchronized (LOCK) {
            Kept kept = read().get(server);
            return kept == null ? null : kept.last();
        }
    }

    /** The addresses this server was looked at from. */
    public Set<String> from(String server) {
        synchronized (LOCK) {
            Kept kept = read().get(server);
            return kept == null ? Set.of() : Set.copyOf(kept.from());
        }
    }

    /**
     * This server is being looked at now.
     *
     * @param from the address the session comes from, empty when it is not known
     */
    public void note(String server, Visit now, String from) throws IOException {
        synchronized (LOCK) {
            Map<String, Kept> all = new LinkedHashMap<>(read());
            Kept kept = all.remove(server);
            List<String> addresses = new ArrayList<>(kept == null ? List.of() : kept.from());
            addresses.remove(from);
            if (!from.isEmpty()) {
                addresses.add(from);
            }
            all.put(server, new Kept(now, kept == null ? null : now.at() - kept.last().at() > APART ? kept.last() : kept.before(),
                    addresses.subList(Math.max(0, addresses.size() - ADDRESSES), addresses.size())));
            while (all.size() > MOST) {
                all.remove(all.keySet().iterator().next());
            }
            Files.createDirectories(file.getParent());
            Path written = file.resolveSibling(file.getFileName() + ".new");
            Files.write(written, mapper.writeValueAsBytes(new Document(all)));
            Files.move(written, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** What cannot be read counts for nothing: it is only what the next visit is compared with. */
    private Map<String, Kept> read() {
        try {
            Document read = Files.exists(file) ? mapper.readValue(file.toFile(), Document.class) : null;
            return read == null || read.servers() == null ? Map.of() : read.servers();
        } catch (IOException unreadable) {
            return Map.of();
        }
    }
}
