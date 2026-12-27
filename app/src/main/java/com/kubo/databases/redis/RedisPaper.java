package com.kubo.databases.redis;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.databases.redis.RedisTalk.Whole;
import com.kubo.databases.redis.Value.Pair;
import com.kubo.databases.redis.Value.Rank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Keys in a file of this computer, as JSON somebody can read and change. What is no text, and what JSON has no shape for, goes as Redis
 * writes it itself.
 */
public final class RedisPaper {

    static final String FORMAT = "kubo.redis.keys/v1";
    /** One key alone, as earlier versions of Kubo wrote it. */
    static final String BEFORE = "kubo.redis.key/v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** A key that goes into the file. @param value null for one that only goes whole */
    public record Sheet(Key key, Value value, Whole whole) {
    }

    /**
     * A key that comes from one.
     *
     * @param left  in milliseconds, -1 for good
     * @param value null when only the whole of it is there
     */
    public record Made(byte[] name, Key.Kind kind, long left, Value value, byte[] whole) {

        public List<List<byte[]>> commands() {
            List<List<byte[]>> all = new ArrayList<>(List.of(RedisTalk.about("DEL", name)));
            if (whole != null) {
                all.add(RedisTalk.about("RESTORE", name, Math.max(0, left), whole));
            } else {
                all.addAll(RedisTalk.making(name, value));
                if (left > 0) {
                    all.add(RedisTalk.about("PEXPIRE", name, left));
                }
            }
            return all;
        }
    }

    private RedisPaper() {
    }

    public static byte[] write(int base, List<Sheet> sheets) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("format", FORMAT);
        root.put("database", base);
        ArrayNode keys = root.putArray("keys");
        for (Sheet one : sheets) {
            ObjectNode its = keys.addObject();
            String name = Value.text(one.key().raw());
            if (name != null) {
                its.put("key", name);
            } else {
                its.put("key64", Base64.getEncoder().encodeToString(one.key().raw()));
            }
            its.put("type", one.key().kind().name().toLowerCase(Locale.ROOT));
            if (one.key().stays()) {
                its.putNull("ttl");
            } else {
                its.put("ttl", Math.max(1, one.key().left() / 1000));
            }
            JsonNode value = one.value() == null ? null : value(one.value());
            if (value != null) {
                its.set("value", value);
            } else if (one.whole() != null) {
                its.put("dump", Base64.getEncoder().encodeToString(one.whole().dump()));
            } else {
                throw new IOException(t("{0} could not be read whole", one.key().name()));
            }
        }
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
    }

    /** @return null when something of it is no text */
    private static JsonNode value(Value value) {
        return switch (value) {
            case Value.Text its -> Value.text(its.bytes()) == null ? null : MAPPER.getNodeFactory().textNode(Value.text(its.bytes()));
            case Value.Json its -> {
                try {
                    yield MAPPER.readTree(its.text());
                } catch (IOException notJson) {
                    yield null;
                }
            }
            case Value.Fields its -> {
                ObjectNode all = MAPPER.createObjectNode();
                for (Pair pair : its.all()) {
                    if (Value.text(pair.name()) == null || Value.text(pair.value()) == null) {
                        yield null;
                    }
                    all.put(Value.text(pair.name()), Value.text(pair.value()));
                }
                yield all;
            }
            case Value.Items its -> texts(its.all());
            case Value.Members its -> texts(its.all());
            case Value.Ranks its -> {
                ArrayNode all = MAPPER.createArrayNode();
                for (Rank rank : its.all()) {
                    if (Value.text(rank.member()) == null || Double.isInfinite(rank.score())) {
                        yield null;
                    }
                    all.addObject().put("member", Value.text(rank.member())).put("score", rank.score());
                }
                yield all;
            }
            case Value.Entries its -> null;
            case Value.Other its -> null;
            case Value.Gone its -> null;
        };
    }

    private static ArrayNode texts(List<byte[]> each) {
        ArrayNode all = MAPPER.createArrayNode();
        for (byte[] one : each) {
            if (Value.text(one) == null) {
                return null;
            }
            all.add(Value.text(one));
        }
        return all;
    }

    public static List<Made> read(byte[] file) throws IOException {
        JsonNode root;
        try {
            root = MAPPER.readTree(file);
        } catch (IOException notJson) {
            throw new IOException(t("this file is not json"));
        }
        List<Made> all = new ArrayList<>();
        if (root != null && root.path("format").asText().equals(BEFORE)) {
            all.add(made(root));
        } else if (root != null && root.path("format").asText().equals(FORMAT)) {
            for (JsonNode one : root.path("keys")) {
                all.add(made(one));
            }
        } else {
            throw new IOException(t("these are not keys kubo wrote"));
        }
        return all;
    }

    private static Made made(JsonNode its) throws IOException {
        byte[] name = its.hasNonNull("key64") ? Base64.getDecoder().decode(its.path("key64").asText())
                : its.path("key").asText().getBytes(StandardCharsets.UTF_8);
        long left = its.path("ttl").isNumber() ? its.path("ttl").asLong() * 1000 : -1;
        Key.Kind kind = kind(its.path("type").asText());
        if (name.length == 0) {
            throw new IOException(t("a key has no name in this file"));
        }
        if (its.hasNonNull("dump")) {
            return new Made(name, kind, left, null, Base64.getDecoder().decode(its.path("dump").asText()));
        }
        return new Made(name, kind, left, value(kind, its.get("value"), Value.shown(name)), null);
    }

    private static Key.Kind kind(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            // As earlier versions called them.
            case "string" -> Key.Kind.TEXT;
            case "zset" -> Key.Kind.RANKED;
            default -> {
                try {
                    yield Key.Kind.valueOf(type.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException later) {
                    yield Key.Kind.OTHER;
                }
            }
        };
    }

    /** What JSON says of a value of this kind, as somebody writes it. */
    static Value value(Key.Kind kind, JsonNode node, String name) throws IOException {
        IOException wrong = new IOException(t("{0} is not written as it should be", name));
        if (node == null || node.isNull()) {
            throw wrong;
        }
        Value value = switch (kind) {
            case TEXT -> new Value.Text((node.isTextual() ? node.asText() : node.toString()).getBytes(StandardCharsets.UTF_8));
            case JSON -> new Value.Json(node.toString());
            case HASH -> {
                List<Pair> all = new ArrayList<>();
                node.fields().forEachRemaining(one -> all.add(new Pair(utf(one.getKey()), utf(text(one.getValue())))));
                yield all.isEmpty() ? null : new Value.Fields(all, all.size(), "0");
            }
            case LIST, SET -> {
                List<byte[]> all = new ArrayList<>();
                if (node.isArray()) {
                    node.forEach(one -> all.add(utf(text(one))));
                }
                yield all.isEmpty() ? null : kind == Key.Kind.LIST ? new Value.Items(all, 0, all.size()) : new Value.Members(all, all.size(), "0");
            }
            case RANKED -> {
                List<Rank> all = new ArrayList<>();
                for (JsonNode one : node) {
                    String score = one.path("score").asText();
                    if (!one.has("member") || !score.matches("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?")) {
                        throw wrong;
                    }
                    all.add(new Rank(utf(one.path("member").asText()), Double.parseDouble(score)));
                }
                yield all.isEmpty() ? null : new Value.Ranks(all, 0, all.size());
            }
            case STREAM, OTHER -> null;
        };
        if (value == null) {
            throw wrong;
        }
        return value;
    }

    private static String text(JsonNode node) {
        return node.isValueNode() ? node.asText() : node.toString();
    }

    private static byte[] utf(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
