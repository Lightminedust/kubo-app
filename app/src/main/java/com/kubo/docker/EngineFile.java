package com.kubo.docker;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.model.docker.ComposeFile.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * The settings of Docker itself: what holds for every container that is made once it has read them. Each change gives the whole text
 * again, with all that was not changed as it was written.
 */
public final class EngineFile {

    public static final String PATH = "/etc/docker/daemon.json";
    /** Whether containers go on while Docker is not there. */
    public static final String GOES_ON = "live-restore";
    private static final String NETWORKS = "default-network-opts";
    private static final String BINDING = "com.docker.network.bridge.host_binding_ipv4";
    /** What a restart takes while the containers go on: nothing of theirs is made of it. */
    private static final Set<String> GENTLE = Set.of("log-driver", "log-opts", GOES_ON, "registry-mirrors", "insecure-registries", "dns",
            "dns-search", "dns-opts", "ip",
            NETWORKS, "default-address-pools", "default-shm-size", "default-ulimits", "max-concurrent-downloads", "max-concurrent-uploads",
            "max-download-attempts",
            "shutdown-timeout", "debug", "log-level", "builder", "labels", "init", "no-new-privileges", "metrics-addr");

    /** @param line counted from 1 */
    public record Broken(int line, String why) {
    }

    /** Where one of its settings stands in the text: its name, its value, and what follows it. */
    private record Field(int from, int value, int to) {
    }

    private final String text;
    private final ObjectNode all;
    private final Map<String, Field> fields = new LinkedHashMap<>();
    private final List<String> twice = new ArrayList<>();
    private Broken broken;

    private EngineFile(String text) {
        this.text = text;
        ObjectNode read = JsonNodeFactory.instance.objectNode();
        if (!text.isBlank()) {
            try {
                read = places();
            } catch (JsonProcessingException e) {
                broken = new Broken(e.getLocation() == null ? 1 : Math.max(1, e.getLocation().getLineNr()),
                        e.getOriginalMessage().lines().findFirst().orElse(""));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        all = read;
    }

    public static EngineFile of(String text) {
        return new EngineFile(text);
    }

    private ObjectNode places() throws IOException {
        try (JsonParser parser = new JsonFactory().createParser(text)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                broken = new Broken(1, "");
                return JsonNodeFactory.instance.objectNode();
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                int from = (int) parser.currentTokenLocation().getCharOffset();
                JsonToken value = parser.nextToken();
                int at = (int) parser.currentTokenLocation().getCharOffset();
                if (value.isStructStart()) {
                    parser.skipChildren();
                } else {
                    parser.finishToken();
                }
                int to = value.isStructStart() || value == JsonToken.VALUE_STRING ? (int) parser.currentLocation().getCharOffset() : at
                        + parser.getText().length();
                if (fields.put(name, new Field(from, at, to)) != null) {
                    twice.add(name);
                }
            }
            if (parser.nextToken() != null) {
                broken = new Broken(parser.currentTokenLocation().getLineNr(), "");
            }
        }
        return (ObjectNode) new ObjectMapper().readTree(text);
    }

    // What it says

    /** Why it cannot be read, null when it can. */
    public Broken broken() {
        return broken;
    }

    public String text() {
        return text;
    }

    public List<String> keys() {
        return List.copyOf(fields.keySet());
    }

    /** Those that are written more than once: Docker keeps the last. */
    public List<String> twice() {
        return List.copyOf(twice);
    }

    public JsonNode at(String key) {
        return all.path(key);
    }

    /** The line of a setting, counted from 1. */
    public int line(String key) {
        Field its = fields.get(key);
        return its == null ? 1 : (int) text.substring(0, its.from()).chars().filter(one -> one == '\n').count() + 1;
    }

    /** What is written as one word, empty when it is not there. */
    public String word(String key) {
        return all.path(key).isValueNode() ? all.path(key).asText() : "";
    }

    public boolean on(String key) {
        return all.path(key).asBoolean(false);
    }

    public List<String> list(String key) {
        return StreamSupport.stream(all.path(key).spliterator(), false).map(JsonNode::asText).toList();
    }

    /** What becomes of what containers write, null when nothing is said: Docker keeps all of it then. */
    public Log log() {
        if (!fields.containsKey("log-driver") && !fields.containsKey("log-opts")) {
            return null;
        }
        return new Log(word("log-driver"), all.path("log-opts").path("max-size").asText(""), all.path("log-opts").path("max-file").asText(""));
    }

    /**
     * What a container does with its log in the end: what nobody says of it is what Docker does by itself.
     *
     * @param own   what its own file says, null for nothing
     * @param usual what Docker is told, null for nothing
     */
    public static Log given(Log own, Log usual) {
        if (usual == null) {
            return own;
        }
        String driver = usual.driver().isEmpty() ? "json-file" : usual.driver();
        if (own == null || own.driver().isEmpty() || own.driver().equals(driver)) {
            return new Log(driver, own == null || own.most().isEmpty() ? usual.most() : own.most(),
                    own == null || own.files().isEmpty() ? usual.files() : own.files());
        }
        return own;
    }

    /** Whether the log of a new container stops growing at some point. */
    public boolean limited() {
        Log log = log();
        return log != null && !(log.driver().isEmpty() || log.driver().equals("json-file")) || log != null && !log.most().isEmpty();
    }

    /** The address a port of a container opens at when nobody says which one: empty for all of them. */
    public String opensAt() {
        String networks = all.path(NETWORKS).path("bridge").path(BINDING).asText("");
        return networks.isEmpty() ? word("ip") : networks;
    }

    /** Whether it holds for the network Docker made and for those of the stacks alike. */
    public boolean opensAtOne() {
        return word("ip").equals(all.path(NETWORKS).path("bridge").path(BINDING).asText(""));
    }

    // What is changed: each gives the whole text again

    public String log(Log log) {
        if (log == null) {
            return of(set("log-driver", null)).set("log-opts", null);
        }
        EngineFile next = of(set("log-driver", JsonNodeFactory.instance.textNode(log.driver())));
        // The options of one way of keeping a log mean nothing to another one.
        ObjectNode options = log.driver().equals(word("log-driver").isEmpty() ? "json-file" : word("log-driver")) && all.path("log-opts").isObject()
                ? all.path("log-opts").deepCopy() : JsonNodeFactory.instance.objectNode();
        options.remove(List.of("max-size", "max-file"));
        if (!log.most().isEmpty()) {
            options.put("max-size", log.most());
        }
        if (!log.files().isEmpty()) {
            options.put("max-file", log.files());
        }
        return next.set("log-opts", options.isEmpty() ? null : options);
    }

    /** @param address empty for all of them */
    public String opensAt(String address) {
        ObjectNode networks = all.path(NETWORKS).isObject() ? all.path(NETWORKS).deepCopy() : JsonNodeFactory.instance.objectNode();
        ObjectNode bridge = networks.path("bridge").isObject() ? (ObjectNode) networks.path("bridge") : networks.putObject("bridge");
        if (address.isEmpty()) {
            bridge.remove(BINDING);
        } else {
            bridge.put(BINDING, address);
        }
        if (bridge.isEmpty()) {
            networks.remove("bridge");
        }
        return of(set("ip", address.isEmpty() ? null : JsonNodeFactory.instance.textNode(address)))
                .set(NETWORKS, networks.isEmpty() ? null : networks);
    }

    public String goesOn(boolean on) {
        return set(GOES_ON, JsonNodeFactory.instance.booleanNode(on));
    }

    /** @param words none to take it out */
    public String list(String key, List<String> words) {
        ArrayNode all = JsonNodeFactory.instance.arrayNode();
        words.forEach(all::add);
        return set(key, words.isEmpty() ? null : all);
    }

    /** @param value null to take it out */
    public String set(String key, JsonNode value) {
        Field its = fields.get(key);
        if (its == null) {
            return value == null ? text : more(key, value);
        }
        if (value != null) {
            return text.substring(0, its.value()) + written(value, indent(), indent()) + text.substring(its.to());
        }
        List<Field> order = new ArrayList<>(fields.values());
        order.sort(java.util.Comparator.comparingInt(Field::from));
        int at = order.indexOf(its);
        if (order.size() == 1) {
            return text.substring(0, text.indexOf('{')) + "{}" + text.substring(text.lastIndexOf('}') + 1);
        }
        return at + 1 < order.size() ? text.substring(0, its.from()) + text.substring(order.get(at + 1).from())
                : text.substring(0, order.get(at - 1).to()) + text.substring(its.to());
    }

    private String more(String key, JsonNode value) {
        String pair = "\"" + key + "\": " + written(value, indent(), indent());
        if (fields.isEmpty()) {
            return "{\n" + indent() + pair + "\n}\n";
        }
        int end = fields.values().stream().mapToInt(Field::to).max().orElse(0);
        return text.substring(0, end) + (indent().isEmpty() ? ", " : ",\n" + indent()) + pair + text.substring(end);
    }

    /** What stands before its settings on their lines, empty when all of it is on one. */
    private String indent() {
        if (fields.isEmpty()) {
            return "  ";
        }
        int from = fields.values().stream().mapToInt(Field::from).min().orElse(0);
        String before = text.substring(text.lastIndexOf('\n', from) + 1, from);
        return before.isBlank() ? before : "";
    }

    /** @param indent what stands before the line it is on; @param unit how much further what it holds goes, empty to stay on one line */
    private static String written(JsonNode value, String indent, String unit) {
        if (value.isArray()) {
            return StreamSupport.stream(value.spliterator(), false).map(one -> written(one, "", "")).collect(Collectors.joining(", ", "[", "]"));
        }
        if (!value.isObject()) {
            return value.toString();
        }
        String step = unit.isEmpty() ? "" : "\n" + indent + unit;
        List<String> pairs = new ArrayList<>();
        value.properties().forEach(one -> pairs.add("\"" + one.getKey() + "\": " + written(one.getValue(), indent + unit, unit)));
        return pairs.isEmpty() ? "{}" : "{" + step + String.join(unit.isEmpty() ? ", " : "," + step, pairs) + (unit.isEmpty() ? "" : "\n" + indent)
                + "}";
    }

    // How it is taken

    /** What is not the same in another one. */
    public List<String> changed(EngineFile other) {
        Set<String> names = new java.util.LinkedHashSet<>(keys());
        names.addAll(other.keys());
        return names.stream().filter(one -> !at(one).equals(other.at(one))).toList();
    }

    /** Whether Docker can take this one in place of another without any container being stopped. */
    public boolean gentle(EngineFile before) {
        return broken == null && before.broken == null && GENTLE.containsAll(changed(before));
    }
}
