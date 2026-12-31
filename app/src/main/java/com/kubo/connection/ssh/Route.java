package com.kubo.connection.ssh;

import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * The servers a connection goes through before its own, the nearest first, as {@code ssh -J a,b} does.
 *
 * @param hops     empty to go straight
 * @param crossing told, off the JavaFX thread, which one is being signed in to; and how many there are once all are behind
 */
public record Route(List<Hop> hops, IntConsumer crossing) {

    public static final Route STRAIGHT = new Route(List.of());

    /** @param credentials what signs in to it, or null when it takes what signs in to the server at the end */
    public record Hop(SshTarget target, SshCredentials credentials) {

        public Hop {
            Objects.requireNonNull(target, "target");
        }
    }

    public Route {
        hops = List.copyOf(hops);
        Objects.requireNonNull(crossing, "crossing");
    }

    public Route(List<Hop> hops) {
        this(hops, hop -> { });
    }

    void wipe() {
        for (Hop hop : hops) {
            if (hop.credentials() != null) {
                hop.credentials().wipe();
            }
        }
    }
}
