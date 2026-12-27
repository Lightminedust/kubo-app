package com.kubo.docker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What can be written in one kind of file, each thing with what it is for and what it may be. Nobody opens it: it is what Kubo knows
 * when it proposes a word, sees that one is wrong, or draws the right control for a setting.
 */
public final class Book {

    /** What is written after a key. */
    public enum Kind {
        /** Any words. */
        WORD,
        /** One of a few. */
        CHOICE, TRUTH, FIGURE, CORES, SIZE, TIME, LIST,
        /** Names, each with its value. */
        PAIRS,
        /** Keys that are known too. */
        PARTS,
        /** Things somebody names, each with known keys. */
        NAMED
    }

    /**
     * @param said   what it is for, in a few words; empty for what few people write, which is only known to be right
     * @param values those that are offered: all there are for a {@link Kind#CHOICE}, a few usual ones otherwise
     */
    public record Term(String key, Kind kind, String said, List<String> values) {
        public Term {
            values = List.copyOf(values);
        }
    }

    /** By where they stand: {@code services.*} for any service, {@code services.*.ports.[]} for one thing of a list. */
    private final Map<String, Map<String, Term>> places = new LinkedHashMap<>();

    public static Term one(String key, Kind kind, String said, String... values) {
        return new Term(key, kind, said, List.of(values));
    }

    public Book place(String where, Term... terms) {
        Map<String, Term> its = places.computeIfAbsent(where, any -> new LinkedHashMap<>());
        for (Term term : terms) {
            its.put(term.key(), term);
        }
        return this;
    }

    private Map<String, Term> at(List<String> over) {
        for (Map.Entry<String, Map<String, Term>> one : places.entrySet()) {
            String[] part = one.getKey().isEmpty() ? new String[0] : one.getKey().split("\\.");
            boolean fits = part.length == over.size();
            for (int i = 0; i < part.length && fits; i++) {
                fits = part[i].equals("*") ? !over.get(i).equals("[]") : part[i].equals(over.get(i));
            }
            if (fits) {
                return one.getValue();
            }
        }
        return Map.of();
    }

    /** What a Compose file may hold. */
    public static Book compose() {
        return ComposeBook.book();
    }

    /** What the settings of Docker itself may hold, /etc/docker/daemon.json. */
    public static Book daemon() {
        return DaemonBook.book();
    }

    /** What a file of Kubernetes may hold: where a path of it stands in there depends on the kind of object. */
    public static Book kubernetes() {
        return KubeBook.book();
    }

    /** What may stand under something; nothing when that is not known. */
    public List<Term> under(List<String> over) {
        return List.copyOf(at(over).values());
    }

    /** One key where it stands, or null when it is not known there. */
    public Term term(List<String> path) {
        return path.isEmpty() ? null : at(path.subList(0, path.size() - 1)).get(path.get(path.size() - 1));
    }

    /** Whether a key is wrong for sure: others are known there, and this one is not. Those that start with x- are anybody's. */
    public boolean wrong(List<String> path) {
        String key = path.get(path.size() - 1);
        Map<String, Term> all = at(path.subList(0, path.size() - 1));
        return !all.isEmpty() && !all.containsKey(key) && !key.startsWith("x-") && !key.equals("<<");
    }

    /** The one that was meant, or empty when none looks like it. */
    public String nearest(List<String> path) {
        String key = path.get(path.size() - 1).toLowerCase(java.util.Locale.ROOT);
        String found = "";
        int least = Math.max(1, key.length() / 3) + 1;
        for (String one : at(path.subList(0, path.size() - 1)).keySet()) {
            String flat = one.replaceAll("[_-]", "");
            int far = flat.equals(key.replaceAll("[_-]", "")) ? 0 : distance(key, one);
            if (far < least) {
                least = far;
                found = one;
            }
        }
        return found;
    }

    /** Whether somebody who wrote one of them may have meant the other. */
    public static boolean near(String one, String two) {
        return !one.equals(two) && distance(one, two) <= Math.max(1, Math.min(one.length(), two.length()) / 4);
    }

    /** How many letters are to be changed to go from one to the other, two that changed places being one. */
    static int distance(String one, String two) {
        int[][] all = new int[one.length() + 1][two.length() + 1];
        for (int i = 0; i <= one.length(); i++) {
            for (int j = 0; j <= two.length(); j++) {
                if (i == 0 || j == 0) {
                    all[i][j] = i + j;
                    continue;
                }
                int same = one.charAt(i - 1) == two.charAt(j - 1) ? 0 : 1;
                all[i][j] = Math.min(Math.min(all[i - 1][j] + 1, all[i][j - 1] + 1), all[i - 1][j - 1] + same);
                if (i > 1 && j > 1 && one.charAt(i - 1) == two.charAt(j - 2) && one.charAt(i - 2) == two.charAt(j - 1)) {
                    all[i][j] = Math.min(all[i][j], all[i - 2][j - 2] + 1);
                }
            }
        }
        return all[one.length()][two.length()];
    }

    /** Every key there is, for what looks after its words. */
    List<Term> all() {
        List<Term> all = new ArrayList<>();
        places.values().forEach(one -> all.addAll(one.values()));
        return all;
    }
}
