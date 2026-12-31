package com.kubo.monitor;

import com.kubo.monitor.Pulse.Box;
import com.kubo.monitor.Pulse.Entry;
import com.kubo.monitor.Pulse.State;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What happened to a server from one pulse to the next, told once each. The first one tells nothing: nobody can say what is new. What
 * comes and goes all the time is told the first time only.
 */
public final class PulseWatch {

    /** The worst first. */
    public enum What {
        /** A service failed; a container ended on an error, or is started again each time it does. */
        FAILED, FELL, RESTARTS,
        /** A container was ended by force, or no longer answers; programs were stopped to have their memory back. */
        KILLED, SICK, MEMORY,
        CAME,
        /** A container ended as it was asked to. */
        ENDED,
        RECOVERED, RUNS
    }

    /**
     * @param names those it happened to, most often one; none for what has no name
     * @param code  what the container ended on, or how many programs were stopped; negative when there is nothing to count
     * @param from  where somebody came from, empty when that is not known
     */
    public record News(What what, List<String> names, int code, String from) {
    }

    private static final long MINUTE = 60_000_000_000L;
    /** The same is not told again before that; who comes back from the same place is hardly news. */
    private static final long AGAIN = 30 * MINUTE;
    private static final long KNOWN = 360 * MINUTE;
    /** Asked to stop: it ended by itself, or on the signal that asks it. */
    private static final Set<Integer> ASKED = Set.of(0, 130, 143);
    private static final int FORCED = 137;

    private Pulse before;
    private final Map<String, Long> told = new HashMap<>();
    /** The containers that did not run as they should when they were last seen. */
    private final Set<String> down = new HashSet<>();

    /**
     * @param own  whether something was changed from here since the last pulse: the containers that stop or start are then no news
     * @param nano when it was read, as {@link System#nanoTime} counts
     */
    public List<News> read(Pulse now, boolean own, long nano) {
        Pulse was = before;
        // What had no answer this time is compared the next time.
        before = was == null ? now : new Pulse(now.failed() == null ? was.failed() : now.failed(), now.boxes() == null ? was.boxes() : now.boxes(),
                now.killed() < 0 ? was.killed() : now.killed(), now.in(), now.lines(), now.here());
        if (was == null) {
            return List.of();
        }
        Map<What, List<News>> all = new EnumMap<>(What.class);
        services(was, now, all);
        containers(was, now, own, all);
        if (was.killed() >= 0 && now.killed() > was.killed()) {
            add(all, What.MEMORY, "", (int) Math.min(Integer.MAX_VALUE, now.killed() - was.killed()));
        }
        came(was, now, all);
        List<News> news = new ArrayList<>();
        all.forEach((what, each) -> {
            List<News> fresh = each.stream().filter(one -> fresh(one, nano)).toList();
            if (what == What.CAME || fresh.size() < 2) {
                news.addAll(fresh);
            } else {
                news.add(new News(what, fresh.stream().flatMap(one -> one.names().stream()).toList(), -1, ""));
            }
        });
        return news;
    }

    private static void add(Map<What, List<News>> all, What what, String name, int code) {
        all.computeIfAbsent(what, some -> new ArrayList<>()).add(new News(what, name.isEmpty() ? List.of() : List.of(name), code, ""));
    }

    private boolean fresh(News one, long nano) {
        String key = one.what() + " " + String.join(" ", one.names()) + " " + one.from();
        Long last = told.get(key);
        if (last != null && nano - last < (one.what() == What.CAME ? KNOWN : AGAIN)) {
            return false;
        }
        told.put(key, nano);
        return true;
    }

    private static void services(Pulse was, Pulse now, Map<What, List<News>> all) {
        if (was.failed() == null || now.failed() == null) {
            return;
        }
        now.failed().stream().filter(one -> !was.failed().contains(one)).forEach(one -> add(all, What.FAILED, one, -1));
        was.failed().stream().filter(one -> !now.failed().contains(one)).forEach(one -> add(all, What.RECOVERED, one, -1));
    }

    private void containers(Pulse was, Pulse now, boolean own, Map<What, List<News>> all) {
        if (was.boxes() == null || now.boxes() == null) {
            return;
        }
        down.retainAll(now.boxes().keySet());
        now.boxes().forEach((name, box) -> {
            Box then = was.boxes().get(name);
            if (then == null) {
                return;
            }
            if (box.state() == State.ENDED && then.up()) {
                down.add(name);
                boolean asked = ASKED.contains(box.code());
                // One that does its work and ends is not told each time.
                if (!own && (!asked || then.settled())) {
                    add(all, asked ? What.ENDED : box.code() == FORCED ? What.KILLED : What.FELL, name, box.code());
                }
            } else if (box.state() == State.RESTARTS && then.state() != State.RESTARTS) {
                down.add(name);
                add(all, What.RESTARTS, name, box.code());
            } else if (box.state() == State.SICK && then.state() != State.SICK) {
                down.add(name);
                add(all, What.SICK, name, -1);
            } else if (box.state() == State.RUNS && box.settled() && down.remove(name) && !own) {
                add(all, What.RUNS, name, -1);
            }
        });
    }

    private static void came(Pulse was, Pulse now, Map<What, List<News>> all) {
        Set<Integer> there = new HashSet<>();
        was.in().forEach(one -> there.add(one.pid()));
        List<Entry> fresh = now.in().stream().filter(one -> !one.mine() && !there.contains(one.pid())).toList();
        if (fresh.isEmpty()) {
            return;
        }
        String self = now.in().stream().filter(Entry::mine).map(Entry::user).findFirst().orElse("");
        List<String> from = now.lines().stream().filter(one -> !was.lines().contains(one)).map(Pulse::address).distinct().toList();
        for (Entry one : fresh) {
            String its = !one.from().isEmpty() ? one.from() : from.size() == 1 ? from.get(0) : "";
            // This program opens a second line of its own at times, and so do the others of who uses it.
            boolean own = its.isEmpty() ? from.isEmpty() || one.user().equals(self) && from.contains(now.here()) : one.user().equals(self) && its.equals(now.here());
            if (!own) {
                all.computeIfAbsent(What.CAME, some -> new ArrayList<>()).add(new News(What.CAME, List.of(one.user()), -1, its));
            }
        }
    }
}
