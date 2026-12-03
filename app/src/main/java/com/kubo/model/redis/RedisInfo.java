package com.kubo.model.redis;

import java.util.List;

/**
 * The dashboard figures read from {@code redis-cli info}.
 *
 * @param usedMemory     human memory in use, e.g. "32.7M"
 * @param peakMemory     human peak memory
 * @param connectedClients how many clients are connected
 * @param opsPerSec      commands per second right now
 * @param keyspace       the databases that hold keys
 * @param health         how full it is, what it does when full, and how much of it is on the disk
 */
public record RedisInfo(String version, long uptimeSeconds, String usedMemory, String peakMemory,
                        int connectedClients, long opsPerSec, List<Db> keyspace, Health health) {

    public RedisInfo(String version, long uptimeSeconds, String usedMemory, String peakMemory, int connectedClients,
                     long opsPerSec, List<Db> keyspace) {
        this(version, uptimeSeconds, usedMemory, peakMemory, connectedClients, opsPerSec, keyspace, Health.UNKNOWN);
    }

    /**
     * What INFO says of the memory, the disk and the reads, in bytes and counts.
     *
     * @param maxBytes    the ceiling set with maxmemory, 0 for none
     * @param systemBytes the server's memory, 0 when Redis does not say
     * @param policy      what Redis does once at the ceiling, such as noeviction or allkeys-lru
     * @param lastSave    when the last snapshot was written, in seconds since 1970, 0 for never
     * @param unsaved     changes made since that snapshot
     * @param saveFailed  the last snapshot could not be written
     * @param aof         every write is also appended to a log on the disk
     * @param role        "master", or "slave" for a copy of another Redis
     * @param replicas    copies that follow this one
     */
    public record Health(long usedBytes, long peakBytes, long maxBytes, long systemBytes, String policy, long hits,
                         long misses, long evicted, long lastSave, long unsaved, boolean saveFailed, boolean aof,
                         String role, int replicas) {

        public static final Health UNKNOWN = new Health(0, 0, 0, 0, "", 0, 0, 0, 0, 0, false, false, "", 0);

        public Health {
            policy = policy == null ? "" : policy;
            role = role == null ? "" : role;
        }

        public boolean known() {
            return usedBytes > 0;
        }

        /** What the memory is measured against: the ceiling, or the server's memory without one. */
        public long capacity() {
            return maxBytes > 0 ? maxBytes : systemBytes;
        }

        /** The share of reads that found their key, or -1 before any read. */
        public double found() {
            return hits + misses == 0 ? -1 : (double) hits / (hits + misses);
        }
    }

    /**
     * One database and how many keys it holds.
     */
    public record Db(int index, long keys, long expires) {
    }

    public RedisInfo {
        version = version == null ? "" : version;
        usedMemory = usedMemory == null ? "—" : usedMemory;
        peakMemory = peakMemory == null ? "—" : peakMemory;
        keyspace = List.copyOf(keyspace == null ? List.of() : keyspace);
        health = health == null ? Health.UNKNOWN : health;
    }

    public long totalKeys() {
        return keyspace.stream().mapToLong(Db::keys).sum();
    }
}
