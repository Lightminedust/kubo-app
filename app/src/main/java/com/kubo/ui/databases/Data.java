package com.kubo.ui.databases;

import com.kubo.databases.Calls;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Every database there is to draw.
 *
 * @param here    those of the server
 * @param away    those elsewhere somebody told Kubo of, and those the programs of this server call
 * @param flaws   what is wrong with them, worst first
 * @param memory  all the memory of the server
 * @param refused Docker does not answer this account
 */
record Data(String server, List<Held> here, List<Held> away, List<Flaw> flaws, long memory, Instant now, boolean root, boolean refused,
        boolean read) {

    static final Data EMPTY = new Data("", List.of(), List.of(), List.of(), 0, Instant.EPOCH, false, false, false);

    Data {
        here = List.copyOf(here);
        away = List.copyOf(away);
        flaws = flaws.stream().sorted(Comparator.comparing(Flaw::grave).reversed().thenComparing(Flaw::kind)).toList();
    }

    Stream<Held> all() {
        return Stream.concat(here.stream(), away.stream());
    }

    Held of(String key) {
        return all().filter(one -> one.store().key().equals(key)).findFirst().orElse(null);
    }

    List<Flaw> flaws(Store store) {
        return flaws.stream().filter(one -> one.store().key().equals(store.key())).toList();
    }

    /** The one that is wrong about its port, null when it is as it should be. */
    Flaw open(Store store) {
        return flaws(store).stream().filter(one -> one.kind() == Flaw.Kind.OPEN || one.kind() == Flaw.Kind.KNOCKED).findFirst().orElse(null);
    }

    long lines() {
        return all().flatMap(one -> one.callers().stream()).mapToInt(Calls.Caller::count).sum();
    }

    long bytes() {
        return here.stream().filter(one -> one.store().kind() == Store.Kind.REDIS).mapToLong(one -> Math.max(0, one.bytes())).sum();
    }
}
