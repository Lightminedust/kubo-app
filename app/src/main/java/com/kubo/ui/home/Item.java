package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;

/**
 * One thing in a place: a container, an account, a disk.
 *
 * @param said  what is said at the end of its line, empty for nothing
 * @param more  what is said under its name where there is room for it, empty for nothing
 * @param share how full it is, from 0 to 1; negative when that means nothing for it
 * @param opens the screen a click opens, on that very thing: "services:nginx". No two things of the home have the same
 * @param of    what it belongs to, such as the project of a container; empty for nothing
 * @param on    what it runs on, by what that one opens: the container of a database, the service behind a port; empty when nobody knows
 */
public record Item(String name, String said, String more, Tone tone, double share, String opens, String of, String on) {

    static Item of(String name, String said, Tone tone, String opens) {
        return new Item(name, said, "", tone, -1, opens, "", "");
    }

    Item more(String more) {
        return new Item(name, said, more, tone, share, opens, of, on);
    }

    Item full(double share) {
        return new Item(name, said, more, tone, share, opens, of, on);
    }

    Item in(String project) {
        return new Item(name, said, more, tone, share, opens, project, on);
    }

    Item on(String what) {
        return new Item(name, said, more, tone, share, opens, of, what);
    }

    /** Whether they are the same thing, one runs on the other, or both on the same. */
    boolean tied(Item other) {
        return opens.equals(other.opens) || on.equals(other.opens) || other.on.equals(opens) || !on.isEmpty() && on.equals(other.on);
    }
}
