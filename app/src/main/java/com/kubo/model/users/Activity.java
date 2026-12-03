package com.kubo.model.users;

import java.util.Set;

/**
 * What runs as one account right now, from /proc: how many processes, the memory they hold, and the groups they
 * carry.
 *
 * <p>A process keeps the groups it was started with. An account put in a group gets it at its next sign in, and an
 * account taken out keeps it in every process still running: {@code liveGids} is what its processes hold now, which
 * says both.
 *
 * @param processes how many processes run as it, kernel threads aside
 * @param memoryKb  the resident memory they hold together, in KiB
 * @param liveGids  every supplementary group number one of its processes holds
 */
public record Activity(int processes, long memoryKb, Set<Integer> liveGids) {

    public static final Activity NONE = new Activity(0, 0, Set.of());

    public Activity {
        liveGids = liveGids == null ? Set.of() : Set.copyOf(liveGids);
    }

    public boolean running() {
        return processes > 0;
    }
}
