package com.kubo.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Service;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * What can be written where somebody is in a file of Docker: the keys that fit there, their values, the names the file gives to its
 * own things, and what is usually written whole, such as a log that stops growing.
 *
 * <p>A key is found by its name or by what it does: "log" gives {@code logging}, "memory" gives {@code mem_limit}.
 */
public final class ComposeHints extends Hints {

    private final boolean json;
    private final ComposeFile file;
    private final Collection<String> variables;

    private ComposeHints(Book book, boolean json, String text, int caret, ComposeFile file, Collection<String> variables,
                         Function<String, List<String>> versions) {
        super(book, json, text, caret, versions);
        this.json = json;
        this.file = file;
        this.variables = variables;
    }

    @Override
    protected Collection<String> variables() {
        Set<String> names = new LinkedHashSet<>(variables);
        file.uses().forEach(one -> names.add(one.name()));
        return names;
    }

    /**
     * What fits at the caret of a Compose file.
     *
     * @param file      what the text said the last time it could be read
     * @param variables those of its .env
     * @param versions  the tags of an image, null for one nobody asked for yet
     * @return null where nothing can be proposed: in a comment, in the middle of a word
     */
    public static Ask compose(String text, int caret, ComposeFile file, Collection<String> variables,
                              Function<String, List<String>> versions) {
        return new ComposeHints(Book.compose(), false, text, caret, file, variables, versions).ask();
    }

    /** The same in the settings of Docker itself. */
    public static Ask daemon(String text, int caret) {
        return new ComposeHints(Book.daemon(), true, text, caret, ComposeFile.EMPTY, List.of(), image -> List.of()).ask();
    }

    // What is proposed

    @Override
    protected List<Hint> ready(List<String> path, String key, int column) {
        String one = "\n" + " ".repeat(column + 2);
        String two = one + "  ";
        if (json) {
            String end = "\n" + " ".repeat(column);
            return !key.equals("log-driver") ? List.of() : List.of(new Hint(quoted(key) + ": \"json-file\"," + end + "\"log-opts\": {"
                    + one + "\"max-size\": \"10m\"," + one + "\"max-file\": \"3\"" + end + "}",
                    "log-driver 10m x 3", t("no log grows without an end"), Kind.READY));
        }
        if (path.size() != 2 || !path.get(0).equals("services")) {
            return List.of();
        }
        Service its = file.service(path.get(1));
        Known known = its == null ? null : Known.of(its.image());
        return switch (key) {
            case "logging" -> List.of(
                    new Hint("logging:" + one + "driver: json-file" + one + "options:" + two + "max-size: \"10m\"" + two + "max-file: \"3\"",
                            "logging 10m x 3", t("its log stops growing"), Kind.READY),
                    new Hint("logging:" + one + "driver: \"none\"", "logging none", t("nothing it writes is kept"), Kind.READY));
            case "healthcheck" -> known == null || known.check().isEmpty() ? List.of() : List.of(
                    new Hint("healthcheck:" + one + "test: [\"CMD-SHELL\", \"" + known.check().replace("$", "$$").replace("\"", "\\\"") + "\"]"
                            + one + "interval: 10s" + one + "timeout: 5s" + one + "retries: 5",
                            "healthcheck " + known.program(), t("docker knows when it is ready"), Kind.READY));
            default -> List.of();
        };
    }

    /** The names the file gives to its own things, and what the program of an image asks for. */
    @Override
    protected void names(List<Hint> all, List<String> path, String typed) {
        boolean thing = !path.isEmpty() && path.get(path.size() - 1).equals("[]");
        List<String> its = thing ? path.subList(0, path.size() - 1) : path;
        if (its.size() != 3 || !its.get(0).equals("services")) {
            if (thing) {
                listed(all, its, typed);
            }
            return;
        }
        String service = its.get(1);
        Service self = file.service(service);
        Known known = self == null ? null : Known.of(self.image());
        String more = thing ? "" : ":";
        switch (its.get(2)) {
            case "networks" -> file.networks().stream().map(ComposeFile.Net::name)
                    .filter(one -> self == null || !self.networks().contains(one))
                    .forEach(one -> name(all, one + more, one, "", typed));
            case "depends_on" -> file.services().stream().map(Service::name)
                    .filter(one -> !one.equals(service) && (self == null || self.need(one) == null))
                    .forEach(one -> name(all, thing ? one : one + ":\n" + " ".repeat(column() + 2) + "condition: " + CARET, one, "", typed));
            case "volumes" -> {
                if (thing) {
                    String at = known == null ? "" : known.at();
                    String end = at.isEmpty() || self.at(at) != null ? "" + CARET : at;
                    file.volumes().forEach(one -> name(all, one.name() + ":" + end, one.name(), at, typed));
                    listed(all, its, typed);
                }
            }
            case "ports" -> {
                int port = known == null ? 0 : known.port();
                if (thing && port > 0) {
                    String quote = open() ? "" : "\"";
                    for (String one : List.of("127.0.0.1:" + port + ":" + port, port + ":" + port)) {
                        name(all, quote + one + quote, one, one.startsWith("127") ? t("this server only") : t("open to everybody"), typed);
                    }
                } else if (thing) {
                    listed(all, its, typed);
                }
            }
            case "environment" -> asked(self).forEach(one -> name(all, one + (thing ? "=" : ": ") + CARET, one, "", typed));
            default -> {
                if (thing) {
                    listed(all, its, typed);
                }
            }
        }
    }

    /** The variables the program of a service looks for, that it is not given yet. */
    private static List<String> asked(Service self) {
        if (self == null) {
            return List.of();
        }
        String program = Box.program(self.image());
        return ReadyMade.ALL.stream().filter(one -> Box.program(one.image()).equals(program))
                .flatMap(one -> one.values().keySet().stream()).filter(one -> self.variable(one) == null).toList();
    }

    @Override
    protected String values(List<Hint> all, List<String> path, String typed) {
        String key = path.isEmpty() ? "" : path.get(path.size() - 1);
        boolean service = path.size() == 3 && path.get(0).equals("services");
        if (service && key.equals("image")) {
            return images(all, file.services().stream().map(Service::image).toList(), typed);
        }
        if (service && (key.equals("networks") || key.equals("depends_on"))) {
            names(all, List.of(path.get(0), path.get(1), key, "[]"), typed);
            return "";
        }
        if (service && key.equals("network_mode")) {
            file.services().stream().map(Service::name).filter(one -> !one.equals(path.get(1)))
                    .forEach(one -> name(all, "service:" + one, "service:" + one, t("the network of {0}", one), typed));
        }
        return super.values(all, path, typed);
    }
}
