package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.kubo.docker.Book.Kind;
import com.kubo.docker.Book.Term;
import com.kubo.model.docker.ComposeFile.Log;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** What is wrong in the settings of Docker itself: what it would not start with, what lets anybody in, what fills the disk. */
public final class EngineCheck {

    public enum What {
        BROKEN,
        UNKNOWN,
        /** A word where a list or a yes is asked. */
        SHAPE,
        /** It would start, and no container could be made any more. */
        NO_DRIVER, NO_SIZE,
        /** An address of a registry without https:// or http:// in front. */
        NO_SCHEME,
        /** Orders are taken from the network without asking who gives them. */
        OPEN,
        TWICE,
        NO_LOG_LIMIT
    }

    /**
     * @param key  the setting
     * @param said what is wrong of it, or what it should be
     * @param cure what puts the text right, null when somebody has to choose
     */
    public record Flaw(What what, boolean grave, String key, String said, int line, UnaryOperator<String> cure) {
    }

    private static final Set<String> DRIVERS = Set.of("json-file", "local", "journald", "syslog", "none", "fluentd", "gelf", "awslogs", "gcplogs",
            "splunk", "etwlogs", "logentries");
    private static final String SIZE = "\\d+(\\.\\d+)?\\s*([bkmgtBKMGT][bB]?)?";

    private EngineCheck() {
    }

    public static List<Flaw> of(EngineFile file) {
        if (file.broken() != null) {
            return List.of(new Flaw(What.BROKEN, true, "", file.broken().why(), file.broken().line(), null));
        }
        List<Flaw> all = new ArrayList<>();
        Book book = Book.daemon();
        for (String key : file.keys()) {
            int line = file.line(key);
            Term term = book.term(List.of(key));
            if (term == null) {
                String near = book.nearest(List.of(key));
                all.add(new Flaw(What.UNKNOWN, true, key, near == null ? "" : near, line, near == null || near.isEmpty() ? text ->
                        EngineFile.of(text).set(key, null) : text -> renamed(text, key, near)));
                continue;
            }
            JsonNode value = file.at(key);
            boolean word = value.isTextual();
            if (term.kind() == Kind.TRUTH && word && value.asText().matches("(?i)true|false|yes|no|on|off")) {
                boolean yes = value.asText().matches("(?i)true|yes|on");
                all.add(new Flaw(What.SHAPE, true, key, String.valueOf(yes), line,
                        text -> EngineFile.of(text).set(key, com.fasterxml.jackson.databind.node.BooleanNode.valueOf(yes))));
            } else if (term.kind() == Kind.LIST && word) {
                all.add(new Flaw(What.SHAPE, true, key, "[\"" + value.asText() + "\"]", line, text ->
                        EngineFile.of(text).list(key, List.of(value.asText()))));
            }
        }
        for (String key : file.twice()) {
            all.add(new Flaw(What.TWICE, false, key, "", file.line(key), null));
        }
        log(file, all);
        for (String mirror : file.list("registry-mirrors")) {
            if (!mirror.matches("https?://.+")) {
                all.add(new Flaw(What.NO_SCHEME, true, "registry-mirrors", "https://" + mirror, file.line("registry-mirrors"), text ->
                        EngineFile.of(text).list("registry-mirrors",
                        EngineFile.of(text).list("registry-mirrors").stream().map(one -> one.equals(mirror) ? "https://" + one : one).toList())));
            }
        }
        for (String host : file.list("hosts")) {
            if (host.startsWith("tcp://") && !host.matches("tcp://(127\\.|localhost|\\[::1]).*") && !file.on("tlsverify")) {
                all.add(new Flaw(What.OPEN, true, "hosts", host, file.line("hosts"),
                        text -> EngineFile.of(text).list("hosts", EngineFile.of(text).list("hosts").stream().filter(one -> !one.equals(host))
                        .toList())));
            }
        }
        all.sort(Comparator.comparing((Flaw one) -> !one.grave()).thenComparing(Flaw::what));
        return List.copyOf(all);
    }

    private static void log(EngineFile file, List<Flaw> all) {
        String driver = file.word("log-driver");
        if (!driver.isEmpty() && !DRIVERS.contains(driver) && !driver.contains("/") && !driver.contains(":")) {
            String near = DRIVERS.stream().filter(one -> Book.near(one, driver)).findFirst().orElse("json-file");
            all.add(new Flaw(What.NO_DRIVER, true, "log-driver", driver, file.line("log-driver"),
                    text -> EngineFile.of(text).set("log-driver", new com.fasterxml.jackson.databind.node.TextNode(near))));
        }
        JsonNode options = file.at("log-opts");
        if (options.properties().stream().anyMatch(one -> !one.getValue().isTextual())) {
            all.add(new Flaw(What.SHAPE, true, "log-opts", "\"…\"", file.line("log-opts"), text -> {
                com.fasterxml.jackson.databind.node.ObjectNode its = EngineFile.of(text).at("log-opts").deepCopy();
                List.copyOf(its.properties()).forEach(one -> its.put(one.getKey(), one.getValue().asText()));
                return EngineFile.of(text).set("log-opts", its);
            }));
        }
        String most = options.path("max-size").asText("");
        if (!most.isEmpty() && !most.equals("-1") && !most.matches(SIZE)) {
            all.add(new Flaw(What.NO_SIZE, true, "log-opts", most, file.line("log-opts"), null));
        }
        if (!file.limited()) {
            all.add(new Flaw(What.NO_LOG_LIMIT, false, "log-opts", "", file.line("log-driver"), text ->
                    EngineFile.of(text).log(new Log("json-file", "10m", "3"))));
        }
    }

    private static String renamed(String text, String key, String near) {
        EngineFile file = EngineFile.of(text);
        return file.keys().contains(near) ? file.set(key, null) : EngineFile.of(file.set(near, file.at(key))).set(key, null);
    }
}
