package com.kubo.model.network;

import java.util.ArrayList;
import java.util.List;

/**
 * How two of them talk: what was asked and answered in the last minute, and for how long nobody has said a word.
 *
 * @param open  how many connections are open between them
 * @param met   how many were seen open during the last minute, those that are over since included
 * @param beats the last minute, one for each {@link #STEP} seconds, the oldest first
 * @param quiet for how many seconds nothing has been said on what is open, negative when that is not known
 */
public record Voice(int open, int met, List<Beat> beats, double quiet) {

    /** How many seconds each beat is for, and how many of them are kept. */
    public static final int STEP = 2;
    public static final int BEATS = 30;
    /** What is said to be going on now is what went through in that many of them. */
    private static final int LATELY = 5;

    /**
     * Which conversation: from who calls to who answers, on a port. Whoever is outside is null.
     *
     * @param where what kind of place is called outside, null for all the others
     */
    public record Between(Program from, Program to, int port, Naming.Place where) {

        /** A program of the server and another one. */
        public static Between programs(Program from, Program to, int port) {
            return new Between(from, to, port, null);
        }

        /** Everybody who comes from outside to a port. */
        public static Between visits(Program to, int port) {
            return new Between(null, to, port, null);
        }

        /** What a program calls outside, by its port and the kind of place it is. */
        public static Between away(Program from, int port, Naming.Place where) {
            return new Between(from, null, port, where);
        }
    }

    /**
     * What went through during one step.
     *
     * @param asked    bytes a second towards who answers, negative when nobody was listening then
     * @param answered bytes a second the other way
     * @param ended    how many calls were over during that step
     */
    public record Beat(double asked, double answered, int ended) {

        public static final Beat UNHEARD = new Beat(-1, -1, 0);

        public boolean heard() {
            return asked >= 0;
        }

        private Beat and(Beat other) {
            return !heard() ? new Beat(other.asked, other.answered, ended + other.ended)
                    : !other.heard() ? new Beat(asked, answered, ended + other.ended)
                    : new Beat(asked + other.asked, answered + other.answered, ended + other.ended);
        }
    }

    public Voice {
        beats = List.copyOf(beats);
    }

    /** The two together, as when several programs are drawn as one. */
    public Voice and(Voice other) {
        List<Beat> both = new ArrayList<>();
        for (int i = 0; i < beats.size(); i++) {
            both.add(beats.get(i).and(other.beats.get(i)));
        }
        return new Voice(open + other.open, met + other.met, both, quiet < 0 ? other.quiet : other.quiet < 0 ? quiet
                : Math.min(quiet, other.quiet));
    }

    /** Short calls one after the other, most of them over before anybody could listen to them. */
    public boolean calls() {
        return ended() > met;
    }

    /** How many calls were over in the last minute. */
    public int ended() {
        return beats.stream().mapToInt(Beat::ended).sum();
    }

    /** Bytes a second towards who answers, lately; negative when that was not heard. */
    public double asked() {
        return lately(true);
    }

    /** The same the other way. */
    public double answered() {
        return lately(false);
    }

    private double lately(boolean asked) {
        return beats.subList(Math.max(0, beats.size() - LATELY), beats.size()).stream().filter(Beat::heard)
                .mapToDouble(beat -> asked ? beat.asked() : beat.answered()).average().orElse(-1);
    }

    /** Whether something goes through right now. */
    public boolean talks() {
        return asked() > 0 || answered() > 0;
    }
}
