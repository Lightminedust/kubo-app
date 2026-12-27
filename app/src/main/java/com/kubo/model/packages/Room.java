package com.kubo.model.packages;

import java.util.List;
import java.util.Map;

/**
 * The room on the disks apt writes to.
 *
 * @param downloads what was fetched and is still kept, by file name
 */
public record Room(List<Disk> disks, Map<String, Long> downloads) {

    public static final Room UNKNOWN = new Room(List.of(), Map.of());

    /** @param path what was asked: several of them may be on the same device */
    public record Disk(String device, long total, long free, String path) {
    }

    public Room {
        disks = List.copyOf(disks);
        downloads = Map.copyOf(downloads);
    }

    /** The disk a path is on, null when it was not read. */
    public Disk of(String path) {
        return disks.stream().filter(disk -> disk.path().equals(path)).findFirst().orElse(null);
    }

    public long kept() {
        return downloads.values().stream().mapToLong(Long::longValue).sum();
    }
}
