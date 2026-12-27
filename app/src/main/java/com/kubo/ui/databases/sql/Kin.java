package com.kubo.ui.databases.sql;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Who stands with whom when tables are drawn: those many others are tied to, each with its own around it, and what hangs from one of these
 * under it. It has no more ties than a tree has, so that it can always be drawn without a crossing. Tables are only numbers here.
 *
 * @param islands the hubs, those that are tied to one another together, in the order in which they are drawn
 * @param under   what hangs from each: around a hub, under any other
 */
record Kin(List<List<Integer>> islands, List<List<Integer>> under, List<Map<Integer, Integer>> near) {

    /** One with that many of its own is no longer under another. */
    private static final int OWN = 4;

    /** @param calls who leads to whom and how many times, as {from, to, times}, one for each pair */
    static Kin of(int many, List<int[]> calls) {
        List<Map<Integer, Integer>> near = new ArrayList<>();
        int[] called = new int[many];
        for (int i = 0; i < many; i++) {
            near.add(new TreeMap<>());
        }
        for (int[] one : calls) {
            if (one[0] != one[1]) {
                near.get(one[0]).merge(one[1], one[2], Integer::sum);
                near.get(one[1]).merge(one[0], one[2], Integer::sum);
                called[one[1]]++;
            }
        }
        List<List<Integer>> under = new ArrayList<>();
        for (int i = 0; i < many; i++) {
            under.add(new ArrayList<>());
        }
        List<List<Integer>> islands = new ArrayList<>();
        boolean[] seen = new boolean[many];
        List<List<Integer>> parts = new ArrayList<>();
        for (int i = 0; i < many; i++) {
            if (!seen[i] && !near.get(i).isEmpty()) {
                parts.add(island(i, near, seen));
            }
        }
        parts.sort(Comparator.comparingInt((List<Integer> one) -> one.size()).reversed());
        for (List<Integer> part : parts) {
            islands.add(spine(hubs(part, near, called, under), under, near));
        }
        return new Kin(List.copyOf(islands), List.copyOf(under), List.copyOf(near));
    }

    private static List<Integer> island(int from, List<Map<Integer, Integer>> near, boolean[] seen) {
        List<Integer> all = new ArrayList<>(List.of(from));
        seen[from] = true;
        for (int i = 0; i < all.size(); i++) {
            for (int next : near.get(all.get(i)).keySet()) {
                if (!seen[next]) {
                    seen[next] = true;
                    all.add(next);
                }
            }
        }
        return all;
    }

    /** The one with the most neighbours first, then those that have enough of their own to stand by themselves. */
    private static TreeSet<Integer> hubs(List<Integer> part, List<Map<Integer, Integer>> near, int[] called, List<List<Integer>> under) {
        TreeSet<Integer> hubs = new TreeSet<>();
        hubs.add(part.stream().max(Comparator.comparingInt((Integer one) -> near.get(one).size()).thenComparingInt(one -> called[one])
                .thenComparing(Comparator.reverseOrder())).orElseThrow());
        int[] depth = new int[near.size()];
        while (true) {
            grown(part, hubs, near, under, depth);
            Integer next = part.stream().filter(one -> !hubs.contains(one) && (under.get(one).size() >= OWN
                    || depth[one] == 2 && !under.get(one).isEmpty())).max(Comparator.comparingInt((Integer one) -> under.get(one).size())
                    .thenComparingInt(one -> near.get(one).size()).thenComparing(Comparator.reverseOrder())).orElse(null);
            if (next == null) {
                return hubs;
            }
            hubs.add(next);
        }
    }

    /** Each hangs from the nearest hub, by the one it is the most tied to. */
    private static void grown(List<Integer> part, TreeSet<Integer> hubs, List<Map<Integer, Integer>> near, List<List<Integer>> under, int[] depth) {
        for (int one : part) {
            under.get(one).clear();
            depth[one] = hubs.contains(one) ? 0 : -1;
        }
        int left = part.size() - hubs.size();
        for (int level = 1; left > 0; level++) {
            int its = level;
            List<Integer> now = part.stream().filter(one -> depth[one] < 0 && near.get(one).keySet().stream().anyMatch(to -> depth[to] == its - 1))
                    // Those that have no choice first.
                    .sorted(Comparator.comparingLong((Integer one) -> near.get(one).keySet().stream().filter(to -> depth[to] == its - 1).count())
                            .thenComparing(Comparator.naturalOrder())).toList();
            for (int one : now) {
                int to = near.get(one).entrySet().stream().filter(way -> depth[way.getKey()] == its - 1)
                        .max(Comparator.comparingInt((Map.Entry<Integer, Integer> way) -> way.getValue())
                                .thenComparing(way -> under.get(way.getKey()).size(), Comparator.reverseOrder())
                                .thenComparing(Map.Entry::getKey, Comparator.reverseOrder())).orElseThrow().getKey();
                under.get(to).add(one);
            }
            now.forEach(one -> depth[one] = its);
            left -= now.size();
        }
        part.forEach(one -> under.get(one).sort(Comparator.naturalOrder()));
    }

    /** The hubs one under another, those that have the most in common next to one another. */
    private static List<Integer> spine(TreeSet<Integer> hubs, List<List<Integer>> under, List<Map<Integer, Integer>> near) {
        List<Integer> left = new ArrayList<>(hubs);
        left.sort(Comparator.comparingInt((Integer one) -> under.get(one).size()).reversed());
        List<Integer> all = new ArrayList<>(List.of(left.remove(0)));
        while (!left.isEmpty()) {
            int first = all.get(0);
            int last = all.get(all.size() - 1);
            Integer next = left.stream().max(Comparator.comparingInt((Integer one) -> Math.max(common(one, last, under, near),
                    common(one, first, under, near))).thenComparing(left::indexOf, Comparator.reverseOrder())).orElseThrow();
            left.remove(next);
            if (common(next, first, under, near) > common(next, last, under, near)) {
                all.add(0, next);
            } else {
                all.add(next);
            }
        }
        return all;
    }

    /** How much two hubs have to do with one another, by themselves or by what is around them. */
    private static int common(int one, int other, List<List<Integer>> under, List<Map<Integer, Integer>> near) {
        int its = near.get(one).containsKey(other) ? 3 : 0;
        its += (int) under.get(one).stream().filter(each -> near.get(each).containsKey(other)).count();
        return its + (int) under.get(other).stream().filter(each -> near.get(each).containsKey(one)).count();
    }

    boolean tied(int one, int other) {
        return near.get(one).containsKey(other);
    }
}
