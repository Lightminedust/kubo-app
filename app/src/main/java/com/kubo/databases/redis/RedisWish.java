package com.kubo.databases.redis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The settings of a Redis as somebody wants them: what they are, and what was changed of them. */
public final class RedisWish {

    /** Copies itself on the disk after this many seconds when this many keys changed. */
    public record Rhythm(long seconds, long changes) {
    }

    private static final Pattern SIZE = Pattern.compile("(\\d{1,12})(?:[.,](\\d))?\\s*(b|o|k|kb|ko|m|mb|mo|g|gb|go|)");

    private final Map<String, String> now;
    private final Map<String, String> next = new LinkedHashMap<>();

    public RedisWish(Map<String, String> now) {
        this.now = Map.copyOf(now);
    }

    private RedisWish(Map<String, String> now, Map<String, String> next) {
        this(now);
        this.next.putAll(next);
    }

    public String get(String name) {
        return next.getOrDefault(name, now.getOrDefault(name, ""));
    }

    public boolean knows(String name) {
        return now.containsKey(name);
    }

    public String before(String name) {
        return now.getOrDefault(name, "");
    }

    public RedisWish with(String name, String value) {
        RedisWish its = new RedisWish(now, next);
        // The password is never read: one that is given is always a change.
        if (value.equals(now.get(name))) {
            its.next.remove(name);
        } else {
            its.next.put(name, value);
        }
        return its;
    }

    public RedisWish without(String name) {
        RedisWish its = new RedisWish(now, next);
        its.next.remove(name);
        return its;
    }

    public boolean changed(String name) {
        return next.containsKey(name);
    }

    public int changes() {
        return next.size();
    }

    /** Name after value, as CONFIG SET takes them. */
    public List<String> asked() {
        List<String> all = new ArrayList<>();
        next.forEach((name, value) -> {
            all.add(name);
            all.add(value);
        });
        return all;
    }

    public long figure(String name) {
        String its = get(name);
        return its.matches("-?\\d{1,18}") ? Long.parseLong(its) : 0;
    }

    public List<Rhythm> rhythm() {
        List<Rhythm> all = new ArrayList<>();
        String[] words = get("save").strip().split("\\s+");
        for (int i = 0; i + 1 < words.length; i += 2) {
            if (words[i].matches("\\d{1,9}") && words[i + 1].matches("\\d{1,9}")) {
                all.add(new Rhythm(Long.parseLong(words[i]), Long.parseLong(words[i + 1])));
            }
        }
        return all;
    }

    public boolean journal() {
        return get("appendonly").equals("yes");
    }

    /** Whether nothing of it would be on the disk. */
    public boolean forgetful() {
        return !journal() && rhythm().isEmpty();
    }

    /** "256 mb" in bytes, -1 for what is no size. */
    public static long size(String typed) {
        Matcher its = SIZE.matcher(typed.strip().toLowerCase(java.util.Locale.ROOT));
        if (!its.matches()) {
            return -1;
        }
        long unit = switch (its.group(3)) {
            case "k", "kb", "ko" -> 1L << 10;
            case "g", "gb", "go" -> 1L << 30;
            case "b", "o" -> 1;
            default -> 1L << 20;
        };
        return Long.parseLong(its.group(1)) * unit + (its.group(2) == null ? 0 : Long.parseLong(its.group(2)) * unit / 10);
    }
}
