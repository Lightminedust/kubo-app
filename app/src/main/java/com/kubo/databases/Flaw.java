package com.kubo.databases;

import com.kubo.databases.Held.State;
import com.kubo.databases.Store.Door;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.Value;
import com.kubo.model.network.Firewall;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * Something to put right in a database.
 *
 * @param about  what it is about when it is a piece of it: a family, a key, a group
 * @param figure how much, in the unit of its kind
 */
public record Flaw(Kind kind, Store store, boolean grave, String about, long figure) {

    private static final long SMALL = 64L << 20;

    public enum Kind {
        /** Whoever reaches the server reads and writes everything. */
        OPEN,
        /** Its port is open to everybody, behind a password. */
        KNOCKED,
        SAVE_FAILED, JOURNAL_FAILED,
        /** The one it copies does not answer. */
        ASTRAY,
        /** Nearly full, and it refuses to write once it is. */
        FULL,
        /** Connections it turned away for want of room. */
        REFUSED,
        /** Nothing of it is kept on the disk. */
        FORGETFUL,
        /** What it keeps goes with its container. */
        LOOSE,
        /** No limit to what it may take of the memory. */
        ENDLESS,
        /** Somebody goes through every key at once. */
        KEYS,
        BIG,
        /** Keys that stay for good and nobody asked for in a long time. */
        ASLEEP,
        /** Memory it holds for nothing. */
        WASTED,
        /** A group of a stream that does not follow. */
        BEHIND
    }

    private static final long ASLEEP = Duration.ofDays(30).toSeconds();
    private static final long BIG = 5L << 20;

    /** @param blocked whether the firewall stops this port */
    public static List<Flaw> of(Held held, IntPredicate blocked) {
        List<Flaw> all = new ArrayList<>();
        Store store = held.store();
        Door wide = store.wide();
        if (!store.runs()) {
            return all;
        }
        RedisFacts redis = held.redis();
        boolean open = wide != null && !blocked.test(wide.port());
        if (open && store.kind() == Store.Kind.REDIS && held.state() == State.READ && redis.settable() && !redis.locked()) {
            all.add(new Flaw(Kind.OPEN, store, true, "", wide.port()));
        } else if (open) {
            all.add(new Flaw(Kind.KNOCKED, store, false, "", wide.port()));
        }
        if (store.docker() && store.keeps().isEmpty() && store.volume().isEmpty() && !(redis.known() && redis.forgetful())) {
            all.add(new Flaw(Kind.LOOSE, store, store.kind() != Store.Kind.REDIS, "", 0));
        }
        if (redis.known()) {
            redis(all, store, redis);
        }
        all.sort(Comparator.comparing(Flaw::grave).reversed());
        return all;
    }

    private static void redis(List<Flaw> all, Store store, RedisFacts its) {
        if (its.saveFailed()) {
            all.add(new Flaw(Kind.SAVE_FAILED, store, true, "", its.unsaved()));
        }
        if (its.journalFailed()) {
            all.add(new Flaw(Kind.JOURNAL_FAILED, store, true, "", 0));
        }
        if (its.astray()) {
            all.add(new Flaw(Kind.ASTRAY, store, true, its.info().getOrDefault("master_host", ""), its.figure("master_link_down_since_seconds")));
        }
        if (its.most() > 0 && its.refusesWhenFull() && its.used() > its.most() * 0.85) {
            all.add(new Flaw(Kind.FULL, store, true, "", Math.round(100.0 * its.used() / its.most())));
        }
        if (its.figure("rejected_connections") > 0) {
            all.add(new Flaw(Kind.REFUSED, store, false, "", its.figure("rejected_connections")));
        }
        if (its.forgetful() && its.keys() > 0) {
            all.add(new Flaw(Kind.FORGETFUL, store, false, "", its.keys()));
        }
        // A small one takes nothing from anybody.
        if (its.most() == 0 && its.settable() && its.used() > SMALL) {
            all.add(new Flaw(Kind.ENDLESS, store, false, "", its.used()));
        }
        // Once by hand is nothing; a program that does it goes on.
        if (its.asked("keys") > 20) {
            all.add(new Flaw(Kind.KEYS, store, false, "", its.asked("keys")));
        }
        if (its.used() > 200L << 20 && its.part("mem_fragmentation_ratio") > 1.6) {
            all.add(new Flaw(Kind.WASTED, store, false, "", its.figure("used_memory_rss") - its.used()));
        }
    }

    /** What is wrong with its keys: one big one, families nobody reads. */
    public static List<Flaw> of(Store store, List<Family> families) {
        List<Flaw> all = new ArrayList<>();
        families.stream().flatMap(family -> family.keys().stream()).filter(key -> key.bytes() > BIG)
                .sorted(Comparator.comparingLong(Key::bytes).reversed())
                .limit(3).forEach(key -> all.add(new Flaw(Kind.BIG, store, false, key.name(), key.bytes())));
        for (Family family : families) {
            List<Key> asleep = family.asleep(ASLEEP);
            boolean told = family.alone() && family.bytes() > BIG;
            if (!told && asleep.size() * 2 > family.keys().size() && family.leaving() == 0 && family.bytes() > 100_000) {
                all.add(new Flaw(Kind.ASLEEP, store, false, family.pattern(), asleep.stream().mapToLong(Key::bytes).sum()));
            }
        }
        return all;
    }

    /** A group that left more than a few behind. */
    public static List<Flaw> of(Store store, Key key, Value.Entries stream) {
        return stream.groups().stream().filter(group -> group.behind() > 100 || group.waiting() > 100)
                .map(group -> new Flaw(Kind.BEHIND, store, false, key.name() + " " + group.name(), Math.max(group.behind(), group.waiting())))
                .toList();
    }

    /** Whether the firewall lets nobody at this port; a port Docker opens goes past most of them. */
    public static boolean blocked(Store store, int port, Firewall wall) {
        return !store.docker() && wall != null && wall.isEnforcing() && wall.blocks(port);
    }
}
