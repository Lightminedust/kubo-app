package com.kubo.databases;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.redis.RedisFacts;
import java.util.List;

/**
 * One database server with what was read of it.
 *
 * @param said    why it does not say more, as it said it
 * @param redis   what a Redis says of itself
 * @param parts   what is in it, the biggest first: its databases, or the families of its keys
 * @param more    how many of those are not among the parts
 * @param bytes   how much it holds, -1 when that is not known
 * @param disk    how much its folder takes, -1 when that is not known
 * @param callers who is connected to it now
 */
public record Held(Store store, State state, String said, RedisFacts redis, List<Part> parts, int more, long bytes, long disk, List<Caller> callers) {

    public enum State {
        READING, READ,
        /** It wants a password Kubo does not have. */
        LOCKED,
        /** It runs and does not answer. */
        SILENT,
        /** It does not run. */
        STOPPED,
        /** Only root is told. */
        CLOSED
    }

    /** @param count how many keys, or -1 when nobody counts them */
    public record Part(String name, long bytes, long count) {
    }

    public Held {
        parts = List.copyOf(parts);
        callers = List.copyOf(callers);
    }

    public static Held of(Store store) {
        return new Held(store, store.runs() ? State.READING : State.STOPPED, "", RedisFacts.NOTHING, List.of(), 0, -1, -1, List.of());
    }

    public Held said(State state, String said) {
        return new Held(store, state, said == null ? "" : said, redis, parts, more, bytes, disk, callers);
    }

    public Held redis(RedisFacts facts, List<Part> parts, int more) {
        return new Held(store, State.READ, "", facts, parts, more, facts.used(), disk, callers);
    }

    public Held sql(List<Part> parts, int more, long bytes) {
        return new Held(store, State.READ, "", redis, parts, more, bytes, disk, callers);
    }

    public Held disk(long disk) {
        return new Held(store, state, said, redis, parts, more, bytes, disk, callers);
    }

    public Held callers(List<Caller> callers) {
        return new Held(store, state, said, redis, parts, more, bytes, disk, callers);
    }

    public Held store(Store store) {
        return new Held(store, store.runs() ? state == State.STOPPED ? State.READING : state : State.STOPPED, said, redis, parts, more, bytes, disk,
                callers);
    }

    public int lines() {
        return callers.stream().mapToInt(Caller::count).sum();
    }
}
