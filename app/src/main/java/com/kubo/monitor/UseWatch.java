package com.kubo.monitor;

import com.kubo.monitor.Usage.Share;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Who uses the server, followed from one reading to the next, the ones that use the most first. What a program takes of the
 * processors goes up and down all the time: they are put in order by what they took lately, and one only goes over another
 * when it clearly uses more, or the list would never stand still.
 */
public final class UseWatch {

    /** How much of what it takes now goes into what it took lately. */
    private static final double NEWS = 0.4;
    private static final double CLEARLY = 0.02;

    private Usage last;
    private double busy = -1;
    private long memory;
    private long used;
    private List<Share> shares = List.of();
    private final Map<String, Double> lately = new HashMap<>();

    /** @param containers what the containers are called, by their number */
    public void read(Usage now, Map<String, String> containers) {
        // One that counts less than before started again: nothing can be told between the two.
        Usage before = last != null && last.ticks() < now.ticks() ? last : null;
        busy = now.busySince(before);
        List<Share> read = now.since(before, containers);
        Map<String, Double> then = new HashMap<>(lately);
        lately.clear();
        if (busy >= 0) {
            for (Share one : read) {
                double was = then.getOrDefault(key(one), one.cpu());
                lately.put(key(one), was + (one.cpu() - was) * NEWS);
            }
        }
        // The order they had before means nothing for a server that started again.
        List<String> former = busy < 0 ? List.of() : shares.stream().map(UseWatch::key).toList();
        memory = now.memory();
        used = now.used();
        shares = ranked(read, former, one -> Math.max(lately.getOrDefault(key(one), 0.0), one.bytes() / (double) Math.max(1, memory)));
        last = now;
    }

    /** From 0 to 1; negative until there were two readings. */
    public double busy() {
        return busy;
    }

    public long memory() {
        return memory;
    }

    public long used() {
        return used;
    }

    /** Every program, the ones that use the most first. */
    public List<Share> shares() {
        return shares;
    }

    static String key(Share one) {
        return one.what() + ":" + one.name();
    }

    static List<Share> ranked(List<Share> read, List<String> former, ToDoubleFunction<Share> weight) {
        List<Share> all = new ArrayList<>(read);
        Comparator<Share> asBefore = Comparator.comparingInt(one -> {
            int at = former.indexOf(key(one));
            return at < 0 ? former.size() : at;
        });
        all.sort(asBefore.thenComparing(Comparator.comparingDouble(weight).reversed()).thenComparing(Share::name));
        for (int i = 1; i < all.size(); i++) {
            Share one = all.get(i);
            int at = i;
            while (at > 0 && weight.applyAsDouble(one) > weight.applyAsDouble(all.get(at - 1))
                    + (former.contains(key(one)) && former.contains(key(all.get(at - 1))) ? CLEARLY : 0)) {
                all.set(at, all.get(at - 1));
                at--;
            }
            all.set(at, one);
        }
        return List.copyOf(all);
    }
}
