package com.kubo.model.apps;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What happened to an application, as far back as the journal of its manager goes: each time it fell, was restarted
 * or stopped. Times are the server's own, as in the logs of the application.
 *
 * @param moments the oldest first
 * @param cut     more happened before the first of them than was read
 */
public record AppLife(List<Moment> moments, boolean cut) {

    public static final AppLife NONE = new AppLife(List.of(), false);

    /** Falls further apart than this are not one trouble that goes on. */
    private static final Duration APART = Duration.ofMinutes(5);

    public enum Kind {
        /** Started, and it was not running. */
        STARTED,
        /** Started again with the server. */
        REBOOTED,
        /** Started again with its manager, which had stopped while the server went on. */
        RETURNED,
        /** Stopped and started at once, because somebody or a schedule asked for it. */
        RESTARTED,
        /** Its processes replaced one after another, without a stop. */
        RELOADED,
        /** Restarted because one of its files changed. */
        CHANGED,
        /** Restarted because it took more memory than it may. */
        TOO_BIG,
        /** Ended by itself, on an error or a signal. */
        FELL,
        /** Ended by itself, and well. */
        ENDED,
        /** Fell so often that its manager does not start it any more. */
        GIVEN_UP,
        /** Stopped because somebody asked for it. */
        STOPPED;

        /** Something went wrong. */
        public boolean bad() {
            return this == FELL || this == GIVEN_UP || this == TOO_BIG;
        }
    }

    /**
     * Something that happened, or the same thing several times.
     *
     * @param first     when, the first time
     * @param last      when, the last time
     * @param count     how many times
     * @param processes to how many of its processes
     * @param code      what it ended with, for what ended by itself
     * @param signal    what ended it, or empty
     * @param up        whether it ran after that
     */
    public record Moment(Kind kind, LocalDateTime first, LocalDateTime last, int count, int processes, int code,
                         String signal, boolean up) {

        public Moment {
            signal = signal == null ? "" : signal;
        }

        /** The same, known to have happened that many times. */
        public Moment times(int all) {
            return new Moment(kind, first, last, all, processes, code, signal, up);
        }

        private Moment and(Moment next) {
            return new Moment(kind, first, next.last, count + next.count, Math.max(processes, next.processes), next.code,
                    next.signal, next.up);
        }
    }

    public AppLife {
        moments = List.copyOf(moments);
    }

    /**
     * No more than this many moments: what is alike and close together is told as one, and what is left over is the
     * oldest.
     */
    public AppLife told(int most) {
        List<Moment> all = new ArrayList<>(moments);
        boolean left = cut;
        while (all.size() > Math.max(1, most)) {
            int closest = -1;
            long gap = Long.MAX_VALUE;
            for (int i = 1; i < all.size(); i++) {
                long apart = Duration.between(all.get(i - 1).last(), all.get(i).first()).toSeconds();
                if (all.get(i).kind() == all.get(i - 1).kind() && apart < gap) {
                    closest = i;
                    gap = apart;
                }
            }
            if (closest < 0) {
                all.remove(0);
                left = true;
            } else {
                all.set(closest - 1, all.get(closest - 1).and(all.get(closest)));
                all.remove(closest);
            }
        }
        return new AppLife(all, left);
    }

    /** How many times it fell since then. */
    public int falls(LocalDateTime since) {
        return moments.stream().filter(one -> one.kind().bad() && !one.last().isBefore(since)).mapToInt(Moment::count)
                .sum();
    }

    /**
     * It falls again and again, and its manager starts it again each time: that it runs at the moment it is read says
     * nothing of that. PM2 only gives up on one that falls within its first second. Three times at least, close
     * together, and it has not held longer since; whoever starts it again gives it another chance.
     */
    public boolean falling(LocalDateTime clock) {
        LocalDateTime first = null;
        LocalDateTime last = null;
        int falls = 0;
        for (int i = moments.size() - 1; i >= 0 && moments.get(i).kind().bad(); i--) {
            Moment one = moments.get(i);
            if (last != null && Duration.between(one.last(), first).compareTo(APART) > 0) {
                break;
            }
            last = last == null ? one.last() : last;
            first = one.first();
            falls += one.count();
        }
        if (falls < 3) {
            return false;
        }
        Duration each = Duration.between(first, last).dividedBy(falls - 1);
        long held = Duration.between(last, clock).toSeconds();
        return each.compareTo(APART) <= 0 && held <= Math.max(60, 3 * each.toSeconds());
    }

    /** The last thing that went wrong, or null. */
    public Moment trouble() {
        return moments.stream().filter(one -> one.kind().bad()).reduce((before, after) -> after).orElse(null);
    }
}
