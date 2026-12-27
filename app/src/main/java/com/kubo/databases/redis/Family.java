package com.kubo.databases.redis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Keys that are of the same kind to whoever wrote them: {@code session:9f2a} and {@code session:77c1} are both {@code session:*}.
 *
 * @param pattern what their names have in common, with a star where they differ
 * @param keys    the heaviest first
 */
public record Family(String pattern, List<Key> keys) {

    /** Beyond that many different words at one place, they are names given to things and not kinds of things. */
    private static final int WORDS = 24;
    private static final int ALIKE = 4;
    /** What people put between the parts of a name. */
    private static final Pattern PARTS = Pattern.compile("(?<=[:/|.])|(?=[:/|.])");
    /** A number, a date, a fingerprint, an address: never the name of a kind of thing. */
    private static final Pattern GIVEN = Pattern.compile("\\d+|[0-9a-fA-F]{8,}|[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|\\d{4}-\\d{2}(-\\d{2})?|.*@.*|(?=.*\\d)[A-Za-z0-9_=-]{10,}"
            + "|(?=.*\\d.*\\d)[a-z0-9]{4,}|\\{.*}");

    public Family {
        keys = List.copyOf(keys);
    }

    public long bytes() {
        return keys.stream().mapToLong(Key::bytes).sum();
    }

    /** What they hold, the most usual when they do not all hold the same. */
    public Key.Kind kind() {
        Map<Key.Kind, Integer> all = new HashMap<>();
        keys.forEach(key -> all.merge(key.kind(), 1, Integer::sum));
        return all.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(Key.Kind.OTHER);
    }

    public boolean mixed() {
        return keys.stream().map(Key::kind).distinct().count() > 1;
    }

    public boolean alone() {
        return keys.size() == 1;
    }

    /** How many of them go away by themselves. */
    public long leaving() {
        return keys.stream().filter(key -> !key.stays()).count();
    }

    /** How long is left to the one in the middle, of those that go away; -1 when none does. */
    public long left() {
        long[] all = keys.stream().filter(key -> !key.stays()).mapToLong(Key::left).sorted().toArray();
        return all.length == 0 ? -1 : all[all.length / 2];
    }

    /** Since when nobody asked for the one asked for last, in seconds; -1 when that is not known. */
    public long idle() {
        return keys.stream().mapToLong(Key::idle).filter(one -> one >= 0).min().orElse(-1);
    }

    /** Those nobody asked for since then. */
    public List<Key> asleep(long seconds) {
        return keys.stream().filter(key -> key.idle() >= seconds).toList();
    }

    /** Whether a key called this is one of them. */
    public boolean has(String name) {
        String[] its = parts(name);
        String[] ours = parts(pattern);
        if (its.length != ours.length) {
            return false;
        }
        for (int i = 0; i < its.length; i++) {
            if (!ours[i].equals("*") && !ours[i].equals(its[i])) {
                return false;
            }
        }
        return true;
    }

    /** What Redis looks for them with: it finds these keys, and maybe some that only look like them. */
    public String sought() {
        return pattern.replaceAll("([\\\\\\[\\]?])", "\\\\$1");
    }

    /** Puts keys that go together together, the heaviest family first. */
    public static List<Family> of(List<Key> keys) {
        Map<String, List<Key>> all = new LinkedHashMap<>();
        Branch root = new Branch();
        for (Key key : keys) {
            root.add(parts(key.name()), 0, key);
        }
        root.gather("", all);
        List<Family> families = new ArrayList<>();
        all.forEach((pattern, its) -> {
            its.sort(Comparator.comparingLong(Key::bytes).reversed().thenComparing(Key::name));
            // One alone is called by its name.
            families.add(new Family(its.size() == 1 ? its.get(0).name() : pattern, its));
        });
        families.sort(Comparator.comparingLong(Family::bytes).reversed().thenComparing(Family::pattern));
        return families;
    }

    private static String[] parts(String name) {
        // A name is no path of a hundred steps: what is further is of the last one.
        return PARTS.split(name, 24);
    }

    /** One place in the names, with what stands there. */
    private static final class Branch {
        private final Map<String, Branch> words = new TreeMap<>();
        private Branch given;
        private final List<Key> ends = new ArrayList<>();

        void add(String[] parts, int at, Key key) {
            if (at == parts.length) {
                ends.add(key);
                return;
            }
            String part = parts[at];
            boolean between = part.length() == 1 && ":/|.".contains(part);
            if (!between && GIVEN.matcher(part).matches()) {
                given = given == null ? new Branch() : given;
                given.add(parts, at + 1, key);
            } else {
                words.computeIfAbsent(part, key0 -> new Branch()).add(parts, at + 1, key);
            }
        }

        private void take(Branch other) {
            other.words.forEach((word, branch) -> {
                Branch its = words.get(word);
                if (its == null) {
                    words.put(word, branch);
                } else {
                    its.take(branch);
                }
            });
            if (other.given != null) {
                if (given == null) {
                    given = other.given;
                } else {
                    given.take(other.given);
                }
            }
            ends.addAll(other.ends);
        }

        private int size() {
            return ends.size() + words.values().stream().mapToInt(Branch::size).sum() + (given == null ? 0 : given.size());
        }

        /** Names given to things: many different ones, or a few that all stand once beside others that were already told to be some. */
        private void settle(boolean first) {
            if (words.size() < 2 || words.containsKey(":")) {
                return;
            }
            long once = words.values().stream().filter(one -> one.size() == 1).count();
            boolean many = words.size() > WORDS;
            boolean names = !first && once == words.size() && (given != null || words.size() >= ALIKE);
            if (many || names) {
                Branch all = given == null ? new Branch() : given;
                words.values().forEach(all::take);
                words.clear();
                given = all;
            }
        }

        void gather(String before, Map<String, List<Key>> all) {
            settle(before.isEmpty());
            if (!ends.isEmpty()) {
                all.computeIfAbsent(before, key -> new ArrayList<>()).addAll(ends);
            }
            words.forEach((word, branch) -> branch.gather(before + word, all));
            if (given != null) {
                given.gather(before + "*", all);
            }
        }
    }
}
