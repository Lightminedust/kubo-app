package com.kubo.databases.mongo;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What a MongoDB says of itself.
 *
 * @param set     the name of the set it is one of, empty when it stands alone
 * @param me      how the others of the set call it
 * @param writes  whether it takes what is written; one that follows another only gives
 * @param shares  it hands the questions on to others that each hold a part
 * @param open    it lets whoever comes in do everything
 * @param counts  how many of each it was asked since it started, null when it does not say
 * @param used    what its cache holds, of {@code most}
 * @param refused why it does not say how it is, empty when it does
 */
public record MongoFacts(String version, String set, String me, boolean writes, boolean shares, boolean open, List<Member> members, List<Base> bases,
        long uptime, int lines, int free, long memory, long used, long most, Map<String, Long> counts, long read, long written, String refused,
        Instant at) {

    /** @param bytes on the disk, -1 when that is not known */
    public record Base(String name, long bytes, boolean empty) {
        public boolean system() {
            return name.equals("admin") || name.equals("config") || name.equals("local");
        }
    }

    /**
     * One of the servers of the set.
     *
     * @param late how many seconds it is behind, -1 when that is not known
     */
    public record Member(String name, Role role, long late, boolean self) {
    }

    public enum Role { FIRST, FOLLOWS, VOTES, STARTS, GONE, UNKNOWN }

    public long bytes() {
        return bases.stream().mapToLong(one -> Math.max(0, one.bytes())).sum();
    }

    public long count(String what) {
        return counts == null ? 0 : counts.getOrDefault(what, 0L);
    }
}
