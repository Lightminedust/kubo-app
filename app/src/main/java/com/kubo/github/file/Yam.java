package com.kubo.github.file;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/** One place of a YAML text, with the line it is on. What is not there is empty, never null. */
final class Yam {

    /** Why a text cannot be read. @param line counted from 1, 0 when it is not known */
    static final class Broken extends Exception {
        private static final long serialVersionUID = 1L;
        final int line;

        Broken(int line, String why) {
            super(why);
            this.line = line;
        }
    }

    static final Yam NONE = new Yam(null, null);

    private final Node key;
    private final Node node;

    private Yam(Node key, Node node) {
        this.key = key;
        this.node = node;
    }

    static Yam of(String text) throws Broken {
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(4_000_000);
            return new Yam(null, new Yaml(options).compose(new StringReader(text)));
        } catch (MarkedYAMLException wrong) {
            int line = wrong.getProblemMark() == null ? 0 : wrong.getProblemMark().getLine() + 1;
            throw new Broken(line, wrong.getProblem() == null ? "" : wrong.getProblem());
        } catch (YAMLException wrong) {
            throw new Broken(0, wrong.getMessage() == null ? "" : wrong.getMessage().lines().findFirst().orElse(""));
        }
    }

    boolean there() {
        return node != null;
    }

    boolean map() {
        return node instanceof MappingNode;
    }

    boolean list() {
        return node instanceof SequenceNode;
    }

    /** Nothing is written after its name. */
    boolean empty() {
        return node instanceof ScalarNode one && one.getValue().isBlank() || node instanceof MappingNode map && map.getValue().isEmpty()
                || node instanceof SequenceNode list && list.getValue().isEmpty();
    }

    /** The line it begins on, counted from 1, 0 when it is not there. */
    int line() {
        return key != null ? key.getStartMark().getLine() + 1 : node != null ? node.getStartMark().getLine() + 1 : 0;
    }

    String word() {
        return node instanceof ScalarNode one ? one.getValue() : "";
    }

    Yam at(String name) {
        return under().getOrDefault(name, NONE);
    }

    /** What stands under it, by its name, in the order it is written. */
    Map<String, Yam> under() {
        Map<String, Yam> all = new LinkedHashMap<>();
        if (node instanceof MappingNode map) {
            for (NodeTuple one : map.getValue()) {
                if (one.getKeyNode() instanceof ScalarNode name) {
                    if (name.getValue().equals("<<")) {
                        new Yam(null, one.getValueNode()).under().forEach(all::putIfAbsent);
                    } else {
                        all.put(name.getValue(), new Yam(one.getKeyNode(), one.getValueNode()));
                    }
                }
            }
        }
        return all;
    }

    /** What it lists. */
    List<Yam> each() {
        List<Yam> all = new ArrayList<>();
        if (node instanceof SequenceNode list) {
            list.getValue().forEach(one -> all.add(new Yam(null, one)));
        }
        return all;
    }

    /** One word, or the words it lists. */
    List<String> words() {
        return node instanceof ScalarNode one ? one.getValue().isBlank() ? List.of() : List.of(one.getValue())
                : each().stream().map(Yam::word).toList();
    }

    /** Names with their values; one that is not a word says nothing. */
    Map<String, String> pairs() {
        Map<String, String> all = new LinkedHashMap<>();
        under().forEach((name, its) -> all.put(name, its.word()));
        return all;
    }

    /** Every word in it, however deep. */
    void every(List<String> into) {
        if (node instanceof ScalarNode one) {
            into.add(one.getValue());
        }
        each().forEach(one -> one.every(into));
        under().values().forEach(one -> one.every(into));
    }
}
