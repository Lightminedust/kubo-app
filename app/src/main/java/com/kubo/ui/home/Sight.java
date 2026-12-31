package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;

import java.util.List;

/**
 * What is known of a place, from what was read of the server.
 *
 * @param state   whether it was read, and whether there is anything there
 * @param count   what stands at the end of its title: how many there are, how much is left; why there is nothing when there is not
 * @param trouble the worst there is to say of it, null when there is nothing
 * @param items   each thing it holds, the ones that need somebody first
 * @param day     how many tasks start at each hour of the day; empty when nobody knows
 * @param hour    what time it is there, in hours; negative when nobody knows
 * @param wall    the firewall, by its name; empty when none was read
 * @param holds   whether it holds, null when nobody could tell
 */
public record Sight(State state, String count, Trouble trouble, List<Item> items, List<Integer> day, double hour, String wall, Boolean holds) {

    public enum State {
        /** Being read, or not asked yet. */
        READING,
        KNOWN,
        /** The server has nothing of the kind. */
        ABSENT
    }

    /**
     * What is wrong there.
     *
     * @param tone  {@link Tone#BAD} to repair, {@link Tone#WARN} to look at, {@link Tone#UNKNOWN} for what could not be read
     * @param opens the screen a click opens, on that very thing
     */
    public record Trouble(String words, Tone tone, String opens) {
    }

    static final Sight READING = new Sight(State.READING, "", null, List.of(), List.of(), -1, "", null);

    public Sight {
        items = List.copyOf(items);
        day = List.copyOf(day);
    }

    static Sight of(String count, List<Item> items) {
        return new Sight(State.KNOWN, count, null, items, List.of(), -1, "", null);
    }

    static Sight absent(String why) {
        return new Sight(State.ABSENT, why, null, List.of(), List.of(), -1, "", null);
    }

    /** The same with something wrong; null for nothing. */
    Sight but(Trouble trouble) {
        return new Sight(state, count, trouble, items, day, hour, wall, holds);
    }

    /** The same with what the day looks like. */
    Sight at(List<Integer> day, double hour) {
        return new Sight(state, count, trouble, items, day, hour, wall, holds);
    }

    /** The same behind this firewall. */
    Sight behind(String wall, Boolean holds) {
        return new Sight(state, count, trouble, items, day, hour, wall, holds);
    }

    boolean known() {
        return state == State.KNOWN;
    }

    Tone tone() {
        return trouble == null ? Tone.GOOD : trouble.tone();
    }
}
