package com.kubo.ui.servers;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which servers stand in one cabinet of the map. A few have each their own while there is room for what they say. Then
 * the ones called alike that do the same work stand together, and what they share is said once; then the ones nothing
 * ties to another; then the ones that only serve others; at last everything one network leads to.
 */
final class Folding {

    /**
     * A server, as far as it decides where it stands.
     *
     * @param road  how it is reached: only what is reached the same way stands together
     * @param alone true when it has something on the map no other has: a bridge, a link, an account coming in
     * @param uses  true when it uses another server
     * @param used  true when another one uses it
     * @param work  the programs that answer there, or null when nobody read them
     */
    record One(String id, String name, String road, boolean alone, boolean uses, boolean used, Set<String> work) {
    }

    /**
     * What stands in one cabinet: a server, or several.
     *
     * @param title what several are called, or empty when nothing in their names says it
     * @param same  whether they do the same work: what one is entered by, they all are
     */
    record Stand(List<String> ids, String title, boolean same) {

        String id() {
            return ids.size() == 1 ? ids.get(0) : "+" + ids.get(0);
        }

        boolean many() {
            return ids.size() > 1;
        }
    }

    /** How much each says: all there is room for, what tells it from the others, or how it is doing and no more. */
    enum Size { WHOLE, SMALL, BARE }

    /** One way to set them out. */
    record Try(List<Stand> stands, Size size) {
    }

    /** With more servers than this, the ones that do the same work are one thing to look at, room or no room. */
    private static final int FEW = 8;
    /** "web" of "web-01" and "web01", "db" of "db-b", "10.0.0" of "10.0.0.12". */
    private static final Pattern NUMBERED = Pattern.compile("(.*?[^-_. 0-9])(?:[-_. ]*\\d+|[-_ ][a-z])|([0-9.]+)\\.\\d+");
    private static final Pattern PIECES = Pattern.compile("\\d+|\\D+");

    private final List<One> all;

    private Folding(List<One> all) {
        this.all = all;
    }

    /**
     * What to try, the one that says the most first.
     *
     * @param most how many can stand one under another in a cabinet
     */
    static List<Try> tries(List<One> all, int most) {
        Folding one = new Folding(all);
        List<Stand> many = one.alike(3, true, most);
        List<Stand> pairs = one.alike(2, true, most);
        List<Stand> rest = one.gathered(most, server -> !server.uses() && !server.used());
        List<Stand> tiers = one.gathered(most, server -> !server.uses());
        List<Try> tries = new ArrayList<>();
        if (all.size() <= FEW) {
            tries.add(new Try(all.stream().map(Folding::alone).toList(), Size.WHOLE));
            tries.add(new Try(many, Size.WHOLE));
        }
        tries.add(new Try(pairs, Size.WHOLE));
        if (all.size() <= FEW) {
            tries.add(new Try(many, Size.SMALL));
        }
        List.of(pairs, one.alike(2, false, most), rest, tiers).forEach(stands -> tries.add(new Try(stands, Size.SMALL)));
        List.of(pairs, rest, tiers).forEach(stands -> tries.add(new Try(stands, Size.BARE)));
        for (int part = 1; part <= 3; part++) {
            // Shorter ones find a place under what has to stand by itself.
            tries.add(new Try(one.gathered(Math.max(4, most / part), server -> true), Size.SMALL));
        }
        return List.copyOf(new LinkedHashSet<>(tries));
    }

    private static Stand alone(One one) {
        return new Stand(List.of(one.id()), one.name(), true);
    }

    /**
     * The ones called alike together, when there are this many of them.
     *
     * @param working whether they have to do the same work too
     */
    private List<Stand> alike(int least, boolean working, int most) {
        List<Stand> stands = new ArrayList<>();
        for (List<One> group : groups(working)) {
            if (group.size() < least) {
                group.forEach(one -> stands.add(alone(one)));
            } else {
                stands.addAll(stands(group, stem(group.get(0).name()), most));
            }
        }
        return ordered(stands);
    }

    private List<List<One>> groups(boolean working) {
        Map<String, List<List<One>>> called = new LinkedHashMap<>();
        for (One one : all) {
            String stem = one.alone() ? "" : stem(one.name());
            List<List<One>> groups = called.computeIfAbsent(stem.isEmpty() ? "\n" + one.id() : one.road() + "\n" + stem,
                    key -> new ArrayList<>());
            groups.stream().filter(group -> !working || group.stream().allMatch(other -> same(one, other))).findFirst()
                    .ifPresentOrElse(group -> group.add(one), () -> groups.add(new ArrayList<>(List.of(one))));
        }
        return called.values().stream().flatMap(List::stream).toList();
    }

    /** Whether they do the same work, as far as it is known: one that was not read is taken by its name. */
    private static boolean same(One one, One other) {
        if (one.work() == null || other.work() == null) {
            return true;
        }
        Set<String> both = new HashSet<>(one.work());
        both.retainAll(other.work());
        Set<String> any = new HashSet<>(one.work());
        any.addAll(other.work());
        return 2 * both.size() >= any.size();
    }

    /**
     * The ones called alike together, and of the others these: the ones that serve somebody apart from the ones that do
     * not, each by the way they are reached.
     */
    private List<Stand> gathered(int most, Predicate<One> which) {
        List<Stand> stands = new ArrayList<>();
        Map<String, List<One>> together = new LinkedHashMap<>();
        for (List<One> group : groups(false)) {
            One first = group.get(0);
            if (!first.alone() && group.stream().allMatch(which)) {
                // Everything there is goes in the same ones.
                boolean serves = all.stream().anyMatch(one -> !which.test(one)) && group.stream().anyMatch(One::used);
                together.computeIfAbsent(first.road() + serves, key -> new ArrayList<>()).addAll(group);
            } else {
                stands.addAll(group.size() == 1 ? List.of(alone(first)) : stands(group, stem(first.name()), most));
            }
        }
        for (List<One> group : together.values()) {
            String stem = stem(group.get(0).name());
            stands.addAll(group.size() == 1 ? List.of(alone(group.get(0))) : stands(group, !stem.isEmpty()
                    && group.stream().allMatch(one -> stem(one.name()).equals(stem)) ? stem : "", most));
        }
        return ordered(stands);
    }

    /** These under one title, by their names; in several cabinets when there are more than one can hold. */
    private static List<Stand> stands(List<One> group, String title, int most) {
        List<One> sorted = group.stream().sorted(Comparator.comparing(One::name, Folding::compare)).toList();
        boolean same = sorted.stream().allMatch(one -> same(one, sorted.get(0)));
        int parts = (sorted.size() + most - 1) / most;
        List<Stand> stands = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            stands.add(new Stand(sorted.subList(sorted.size() * i / parts, sorted.size() * (i + 1) / parts).stream()
                    .map(One::id).toList(), title, same));
        }
        return stands;
    }

    private List<Stand> ordered(List<Stand> stands) {
        List<String> ids = all.stream().map(One::id).toList();
        return stands.stream().sorted(Comparator.comparingInt(stand -> stand.ids().stream().mapToInt(ids::indexOf).min()
                .orElse(0))).toList();
    }

    /** What a name says besides the number that tells it from the next one; empty when it has none. */
    static String stem(String name) {
        // Of a whole address only the machine is numbered: "web-01.example.com".
        int dot = name.matches("[0-9.]+") ? -1 : name.indexOf('.');
        Matcher numbered = NUMBERED.matcher(dot < 0 ? name : name.substring(0, dot));
        return !numbered.matches() ? "" : numbered.group(1) != null ? numbered.group(1) : numbered.group(2);
    }

    /** "web-2" before "web-10". */
    static int compare(String one, String other) {
        Matcher a = PIECES.matcher(one);
        Matcher b = PIECES.matcher(other);
        while (a.find() && b.find()) {
            boolean numbers = Character.isDigit(a.group().charAt(0)) && Character.isDigit(b.group().charAt(0));
            int by = numbers ? new BigInteger(a.group()).compareTo(new BigInteger(b.group()))
                    : a.group().compareToIgnoreCase(b.group());
            if (by != 0) {
                return by;
            }
        }
        return Integer.compare(one.length(), other.length());
    }
}
