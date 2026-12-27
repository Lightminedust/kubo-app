package com.kubo.ui.databases.redis;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Heard;
import com.kubo.databases.redis.RedisBook;
import com.kubo.databases.redis.RedisBook.Act;
import com.kubo.databases.redis.RedisBook.Word;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** What was heard while Kubo listened: who asked for what, by program and by family of keys. */
final class LivePlan {

    /** @param reads how many times it only looked; @param writes how many times it changed something */
    record Tie(String who, String what, int reads, int writes, Map<String, Integer> commands) {
        int all() {
            return reads + writes;
        }
    }

    /** Keys that are in none of the families that were read. */
    static final String OTHER = "\u0000other";
    /** Commands about no key at all. */
    static final String ITSELF = "\u0000itself";

    private record Shape(String pattern, Pattern its) {
    }

    private final List<Shape> shapes = new ArrayList<>();
    private final Map<String, String> known = new HashMap<>();
    private final Map<String, String> people = new HashMap<>();
    private final Map<String, Tie> ties = new LinkedHashMap<>();
    private final List<Heard> last = new ArrayList<>();
    private int heard;
    private double from = -1;
    private double to;

    LivePlan(Room room) {
        for (Family family : room.families()) {
            if (family.pattern().contains("*")) {
                shapes.add(new Shape(family.pattern(), Pattern.compile(java.util.Arrays.stream(family.pattern().split("\\*", -1)).map(Pattern::quote)
                        .collect(java.util.stream.Collectors.joining(".+")), Pattern.DOTALL)));
            } else {
                known.put(family.pattern(), family.pattern());
            }
        }
        // The most telling of them first.
        shapes.sort(Comparator.comparingInt((Shape one) -> one.pattern().length()).reversed());
        for (Caller caller : room.callers()) {
            people.put(caller.address(), com.kubo.ui.databases.DataWords.who(caller));
        }
    }

    void add(Heard one) {
        from = from < 0 ? one.at() : from;
        to = one.at();
        heard++;
        last.add(one);
        if (last.size() > 400) {
            last.remove(0);
        }
        List<String> words = one.words();
        Word word = RedisBook.of(words);
        String who = people.getOrDefault(one.address(), one.address().isEmpty() || one.address().startsWith("127.")
                ? com.kubo.i18n.Words.t("the server")
                : one.address());
        List<Integer> keys = RedisBook.keys(words);
        boolean write = word != null && word.act() != Act.READ && word.act() != Act.SELF;
        java.util.Set<String> all = new java.util.LinkedHashSet<>();
        keys.stream().limit(50).forEach(at -> all.add(family(words.get(at))));
        if (keys.isEmpty()) {
            all.add(ITSELF);
        }
        String name = word == null ? one.command() : word.name();
        for (String what : all) {
            Tie was = ties.getOrDefault(who + "\u0000" + what, new Tie(who, what, 0, 0, new LinkedHashMap<>()));
            was.commands().merge(name, 1, Integer::sum);
            ties.put(who + "\u0000" + what, new Tie(who, what, was.reads() + (write ? 0 : 1), was.writes() + (write ? 1 : 0), was.commands()));
        }
    }

    private String family(String key) {
        String its = known.get(key);
        if (its == null) {
            its = shapes.stream().filter(one -> one.its().matcher(key).matches()).map(Shape::pattern).findFirst().orElse(OTHER);
            if (known.size() < 50_000) {
                known.put(key, its);
            }
        }
        return its;
    }

    List<Tie> ties() {
        return ties.values().stream().sorted(Comparator.comparingInt(Tie::all).reversed()).toList();
    }

    List<Tie> of(String pattern) {
        return ties().stream().filter(one -> one.what().equals(pattern)).toList();
    }

    List<Heard> last() {
        return last;
    }

    int heard() {
        return heard;
    }

    /** How many seconds were listened to. */
    double lasted() {
        return from < 0 ? 0 : to - from;
    }
}
