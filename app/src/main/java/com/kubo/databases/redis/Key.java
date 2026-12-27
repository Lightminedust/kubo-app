package com.kubo.databases.redis;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * One key.
 *
 * @param raw   its name as Redis has it, which may be no text
 * @param type  what Redis calls what it holds
 * @param left  how long before it goes away by itself, in milliseconds, -1 for never
 * @param bytes what it takes in memory, 0 when that is not known
 * @param idle  since when nobody asked for it, in seconds, -1 when that is not known
 */
public record Key(String name, byte[] raw, String type, long left, long bytes, long idle) {

    /** What a key holds: each is drawn and changed in its own way. */
    public enum Kind { TEXT, HASH, LIST, SET, RANKED, STREAM, JSON, OTHER }

    public static Key named(String name) {
        return new Key(name, name.getBytes(StandardCharsets.UTF_8), "", -1, 0, -1);
    }

    public Kind kind() {
        return kind(type);
    }

    public static Kind kind(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "string" -> Kind.TEXT;
            case "hash" -> Kind.HASH;
            case "list" -> Kind.LIST;
            case "set" -> Kind.SET;
            case "zset" -> Kind.RANKED;
            case "stream" -> Kind.STREAM;
            case "rejson-rl" -> Kind.JSON;
            default -> Kind.OTHER;
        };
    }

    public boolean stays() {
        return left < 0;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Key key && java.util.Arrays.equals(raw, key.raw);
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(raw);
    }
}
