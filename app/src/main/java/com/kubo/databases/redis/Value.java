package com.kubo.databases.redis;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** What a key holds, or the part of it that was read. */
public sealed interface Value {

    record Text(byte[] bytes) implements Value {
    }

    /** What the JSON module of Redis keeps. */
    record Json(String text) implements Value {
    }

    record Pair(byte[] name, byte[] value) {
    }

    /** @param next where to go on reading, "0" once all of it was */
    record Fields(List<Pair> all, long total, String next) implements Value {
    }

    /** @param from the place of the first one read */
    record Items(List<byte[]> all, long from, long total) implements Value {
    }

    record Members(List<byte[]> all, long total, String next) implements Value {
    }

    record Rank(byte[] member, double score) {
    }

    /** The highest first. */
    record Ranks(List<Rank> all, long from, long total) implements Value {
    }

    record Entry(String id, List<Pair> fields) {
        /** When it was added, in milliseconds, 0 when its number is not a moment. */
        public long at() {
            int dash = id.indexOf('-');
            String its = dash < 0 ? id : id.substring(0, dash);
            return its.matches("\\d{12,14}") ? Long.parseLong(its) : 0;
        }
    }

    /**
     * Those who read a stream together.
     *
     * @param waiting given to one of them and not done yet
     * @param behind  not given to anyone yet, -1 when Redis does not say
     */
    record Group(String name, int readers, long waiting, long behind, String last) {
    }

    /** The last added first. */
    record Entries(List<Entry> all, long total, List<Group> groups) implements Value {
    }

    /** Of a module Kubo does not read. */
    record Other(String type) implements Value {
    }

    /** It is not there any more. */
    record Gone() implements Value {
    }

    /** Bytes as somebody reads them: their text when they are some, else each of them that is no letter as {@code \x1f}. */
    static String shown(byte[] bytes) {
        String text = text(bytes);
        if (text != null) {
            return text;
        }
        StringBuilder all = new StringBuilder();
        for (byte one : bytes) {
            if (one >= 32 && one < 127 && one != '\\') {
                all.append((char) one);
            } else {
                all.append(String.format("\\x%02x", one & 0xff));
            }
        }
        return all.toString();
    }

    /** @return null when the bytes are no text */
    static String text(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return text.chars().anyMatch(one -> one < 32 && one != '\n' && one != '\r' && one != '\t') ? null : text;
        } catch (CharacterCodingException noText) {
            return null;
        }
    }
}
