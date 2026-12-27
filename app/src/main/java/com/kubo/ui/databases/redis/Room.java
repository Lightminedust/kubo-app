package com.kubo.ui.databases.redis;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.RedisFacts;
import java.time.Instant;
import java.util.List;

/**
 * What is known of the Redis that is open.
 *
 * @param base     which of its databases is looked at
 * @param total    how many keys there are in it
 * @param whole    whether all of them were read
 * @param families what was read of them, the biggest first
 * @param pattern  what was looked for, "*" for all
 */
record Room(Held held, int base, List<Family> families, String pattern, long read, long total, boolean whole, List<Flaw> flaws, Instant now) {

    Room {
        families = List.copyOf(families);
        flaws = List.copyOf(flaws);
    }

    RedisFacts facts() {
        return held.redis();
    }

    List<Caller> callers() {
        return held.callers();
    }

    Family family(String pattern) {
        return families.stream().filter(one -> one.pattern().equals(pattern)).findFirst().orElse(null);
    }

    /** How much the keys take, as far as it is known. */
    long known() {
        return families.stream().mapToLong(this::bytes).sum();
    }

    /** What a family takes: measured on those of its keys that were read. One key alone is what it is. */
    long bytes(Family family) {
        return family.alone() ? family.bytes() : Math.round(family.bytes() * times());
    }

    long many(Family family) {
        return family.alone() ? 1 : Math.round(family.keys().size() * times());
    }

    /** What one that was read stands for, when only a part of them was. */
    private double times() {
        return whole || read == 0 ? 1 : Math.max(1, (double) total / read);
    }
}
