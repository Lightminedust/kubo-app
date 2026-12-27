package com.kubo.docker;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Where somebody is in a YAML text: under which keys, on a key or on a value. It is told from the lines alone, since a text that is
 * being typed cannot be read most of the time.
 *
 * @param path  the keys over the place, and the one it is on when that is written; {@code []} for one thing of a list
 * @param typed what is written before the caret of the word it is in
 * @param from  where that word begins in the text
 * @param value whether a value is written there, and not a key
 */
public record YamlPlace(List<String> path, String typed, int from, boolean value) {

    /** A key and the line it is on, counted from 1. */
    public record Key(List<String> path, int line) {
    }

    private static final Pattern KEY = Pattern.compile("^(\\s*)((?:- +)*)(\"[^\"]+\"|'[^']+'|[^\\s#:\"'\\[{][^:#]*?)\\s*:(?:\\s+(.*))?$");

    public YamlPlace {
        path = List.copyOf(path);
    }

    /** What the line of the caret is about, seen from the caret. */
    public static YamlPlace of(String text, int caret) {
        int start = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        if (caret == 0) {
            start = 0;
        }
        String before = text.substring(start, caret);
        Matcher key = KEY.matcher(before);
        String content = before.strip();
        LinkedList<String> path = new LinkedList<>();
        if (!content.startsWith("#") && key.matches() && !content.isEmpty()) {
            // On the value of a key.
            int column = key.group(1).length() + key.group(2).length();
            over(text, start, column, dashes(key.group(2)), key.group(1).length(), path);
            path.add(bare(key.group(3)));
            String said = key.group(4) == null ? "" : key.group(4);
            String typed = said.contains("#") && said.contains(" #") ? "" : last(said);
            return new YamlPlace(path, typed.replaceAll("^[\"']", ""), caret - typed.replaceAll("^[\"']", "").length(), true);
        }
        int dash = 0;
        String rest = before.stripLeading();
        int column = before.length() - rest.length();
        int first = column;
        while (rest.startsWith("- ") || rest.equals("-")) {
            String after = rest.substring(1);
            String next = after.stripLeading();
            column += 1 + after.length() - next.length();
            rest = next;
            dash++;
        }
        over(text, start, dash > 0 ? column : before.length() - rest.length(), dash, first, path);
        String typed = rest.replaceAll("^[\"']", "");
        return new YamlPlace(path, typed, caret - typed.length(), false);
    }

    private static int dashes(String marks) {
        return (int) marks.chars().filter(one -> one == '-').count();
    }

    private static String last(String said) {
        int at = Math.max(said.lastIndexOf(' '), Math.max(said.lastIndexOf('['), said.lastIndexOf(',')));
        return said.startsWith("\"") || said.startsWith("'") ? said : said.substring(at + 1);
    }

    private static String bare(String key) {
        return key.replaceAll("^[\"']|[\"']$", "").strip();
    }

    /** The keys a line stands under: each one above that is written further to the left than what was found last. */
    private static void over(String text, int start, int column, int dashes, int first, LinkedList<String> path) {
        for (int i = 0; i < dashes; i++) {
            path.addFirst("[]");
        }
        int left = dashes > 0 ? first : column;
        // What is under a list may be written right below the key it belongs to.
        boolean list = dashes > 0;
        int at = start;
        while (at > 0 && (left > 0 || list)) {
            int end = at - 1;
            int from = text.lastIndexOf('\n', end - 1) + 1;
            String line = text.substring(from, end).replaceAll("\\r$", "");
            at = from;
            String said = line.strip();
            if (said.isEmpty() || said.startsWith("#")) {
                continue;
            }
            int depth = line.length() - line.stripLeading().length();
            Matcher key = KEY.matcher(line);
            boolean opens = key.matches();
            int marks = opens ? dashes(key.group(2)) : said.startsWith("-") ? 1 : 0;
            int its = depth + (opens ? key.group(2).length() : 0);
            if (marks > 0 && depth < left && its < left || marks > 0 && !list && depth < left) {
                // Inside one thing of a list: its own key when it is further to the left, and the thing itself.
                if (opens && its < left) {
                    path.addFirst(bare(key.group(3)));
                }
                for (int i = 0; i < marks; i++) {
                    path.addFirst("[]");
                }
                left = depth;
                list = true;
            } else if (opens && marks == 0 && (depth < left || list && depth == left)) {
                path.addFirst(bare(key.group(3)));
                left = depth;
                list = false;
            }
        }
    }

    /** Every key of a text that can be read, with the line it is on. */
    static List<Key> keys(String text) {
        return documents(text).stream().flatMap(List::stream).toList();
    }

    /** The same, apart for each of the texts that three dashes part. */
    public static List<List<Key>> documents(String text) {
        List<List<Key>> parts = new ArrayList<>();
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(4_000_000);
            for (Node root : new Yaml(options).composeAll(new StringReader(text))) {
                List<Key> all = new ArrayList<>();
                walk(root, new ArrayList<>(), all, 0);
                parts.add(all);
            }
        } catch (YAMLException wrong) {
            return List.of();
        }
        return parts;
    }

    private static void walk(Node node, List<String> path, List<Key> all, int deep) {
        if (deep > 20) {
            return;
        }
        if (node instanceof MappingNode map) {
            for (NodeTuple one : map.getValue()) {
                if (one.getKeyNode() instanceof ScalarNode key) {
                    List<String> its = new ArrayList<>(path);
                    its.add(key.getValue());
                    all.add(new Key(List.copyOf(its), key.getStartMark().getLine() + 1));
                    // What an anchor gives was walked where it is written.
                    if (one.getValueNode().getStartMark().getIndex() >= key.getStartMark().getIndex()) {
                        walk(one.getValueNode(), its, all, deep + 1);
                    }
                }
            }
        } else if (node instanceof SequenceNode list) {
            List<String> its = new ArrayList<>(path);
            its.add("[]");
            list.getValue().forEach(one -> walk(one, its, all, deep + 1));
        }
    }
}
