package com.kubo.model.tasks;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * What the server answers once its tasks are known: what its logs say of them, what is running now, whether what their
 * lines need is there. It takes longer to read than the tasks themselves, which are on screen before it.
 *
 * @param read    false while it is on its way
 * @param closed  true when cron's log is there but closed to this account
 * @param at      the server's clock when what runs was looked at, just before its logs were
 * @param from    the oldest thing the log of cron has, from which on a run it does not show did not happen; null without
 *                a log
 * @param runs    what cron logged, oldest first
 * @param most    how many runs of one command were read at most: with that many there may be older ones
 * @param own     the runs whose output and end were kept, oldest first, by the name they have in the journal, or by the
 *                key of a timer
 * @param on      when the machine was on, oldest first, none when its journal does not say
 * @param alive   what cron or Kubo started and still runs
 * @param sights  what the server says of what the lines need, by {@link Need#key}
 * @param scripts the text of the scripts they run, by path; one that is not there was not read
 * @param facts   what the server says of the files they write, by the name they have in {@link Doing.Step#pattern}
 */
public record Findings(boolean read, boolean closed, Instant at, Instant from, List<CronRun> runs, int most,
                       Map<String, List<Run>> own, List<On> on, List<Alive> alive, Map<String, Sight> sights,
                       Map<String, String> scripts, Map<String, Doing.Fact> facts) {

    public static final Findings NONE = new Findings(false, false, null, null, List.of(), 60, Map.of(), List.of(),
            List.of(), Map.of(), Map.of(), Map.of());

    /** From one start of the machine to when it went off, or to now. */
    public record On(Instant from, Instant to) {

        /** Cron takes a moment to start, and to be stopped. */
        private static final Duration MOMENT = Duration.ofMinutes(2);

        private boolean covers(Instant at) {
            return !at.isBefore(from.plus(MOMENT)) && !at.isAfter(to.minus(MOMENT));
        }
    }

    /**
     * Something that is running.
     *
     * @param group what is stopped with it: everything it started
     * @param words the command as the system has it
     */
    public record Alive(int pid, int group, String user, Instant since, String words) {
    }

    /**
     * What the server says of something a line needs.
     *
     * @param where the folder a program is in when that is not one where it is looked for; the program that should read
     *              a script and is not there; empty otherwise
     */
    public record Sight(Found found, String where) {

        public enum Found {
            THERE,
            /** There, and nobody may run it. */
            NOT_EXECUTABLE,
            /** A script whose lines end the way Windows ends them: its first one names a program that does not exist. */
            WINDOWS,
            /** A script whose first line names a program that is not there. */
            NO_READER,
            MISSING,
            /** Closed to this account: nobody can say. */
            UNKNOWN
        }
    }

    public Findings {
        runs = List.copyOf(runs);
        own = Map.copyOf(own);
        on = List.copyOf(on);
        alive = List.copyOf(alive);
        sights = Map.copyOf(sights);
        scripts = Map.copyOf(scripts);
        facts = Map.copyOf(facts);
    }

    /** Whether the machine was off at that time. Before the oldest start its journal knows of, nobody can say. */
    public boolean wasOff(Instant at) {
        return !on.isEmpty() && !at.isBefore(on.get(0).from()) && on.stream().noneMatch(one -> one.covers(at));
    }

    /** The same, on a machine that keeps no log of its runs under lock: more rights would show nothing more. */
    public Findings open() {
        return new Findings(read, false, at, from, runs, most, own, on, alive, sights, scripts, facts);
    }

    /**
     * The same, with the runs a computer notes itself. What the lines need is not said: it is asked in the words of a
     * Linux, and a program Windows would find is not always found so.
     */
    public Findings told(Map<String, List<Run>> runs, List<Alive> alive) {
        Map<String, List<Run>> all = new java.util.HashMap<>(own);
        all.putAll(runs);
        return new Findings(read, false, at, from, this.runs, most, all, on, alive, Map.of(), scripts, facts);
    }

    /** The same, with what was asked once the scripts were read. */
    public Findings with(Map<String, Sight> seen, Map<String, Doing.Fact> found) {
        Map<String, Sight> all = new java.util.HashMap<>(sights);
        all.putAll(seen);
        return new Findings(read, closed, at, from, runs, most, own, on, alive, all, scripts, found);
    }

    /** The same, with runs that nothing on the server keeps, by the name they would have there. */
    public Findings heard(Map<String, Run> runs) {
        Map<String, List<Run>> all = new java.util.HashMap<>(own);
        runs.forEach((name, run) -> all.put(name, Stream.concat(own.getOrDefault(name, List.of()).stream()
                .filter(one -> !one.log().isEmpty()), Stream.of(run)).sorted(Comparator.comparing(Run::at)).toList()));
        return new Findings(read, closed, at, from, this.runs, most, all, on, alive, sights, scripts, facts);
    }

    Sight sight(Need need) {
        return sights.getOrDefault(need.key(), new Sight(Sight.Found.UNKNOWN, ""));
    }
}
