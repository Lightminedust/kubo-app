package com.kubo.docker;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.CollectionNode;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Changes one thing of a YAML text and leaves every other character of it alone. Where a thing begins and ends is what the reader of
 * YAML says, not what the lines look like. After each change the text is read again: when what was wanted is not there, nothing is
 * changed and it is refused.
 *
 * <p>A place is a path: names of keys, and numbers for the things of a list.
 */
public final class YamlPen {

    private static final Pattern PLAIN = Pattern.compile("(?:[A-Za-z0-9/$]|\\.{1,2}/|~/)[A-Za-z0-9 _./:@+=,${}?()-]*");
    /** What would be read as something else than words. */
    private static final Pattern OTHER = Pattern.compile("(?i)(?:y|yes|n|no|true|false|on|off|null|~)|[-+]?[0-9][0-9_]*(?:\\.[0-9]*|(?::[0-9]*)+(?:\\.[0-9]*)?)?"
            + "(?:e[-+]?\\d+)?|0x[0-9a-f]+");

    private String text;
    private final String end;
    private List<Node> roots = List.of();
    private int[] starts = {0};
    private int document;
    /** How far things of a list, and things under a key, are written to the right of what is over them in this text. */
    private int listStep = 2;
    private int step = 2;
    /** In which order the keys of a thing are usually written. */
    private List<String> order = List.of();

    private YamlPen(String text) {
        this.text = text;
        end = text.contains("\r\n") ? "\r\n" : "\n";
    }

    public static YamlPen of(String text) throws Refused {
        YamlPen pen = new YamlPen(text);
        pen.read();
        pen.habits();
        return pen;
    }

    /** The usual order of the keys: a new one goes after those that come before it. */
    public YamlPen order(List<String> keys) {
        order = List.copyOf(keys);
        return this;
    }

    /** Which of the texts of this one, parted by three dashes, is worked on. */
    public YamlPen document(int number) {
        document = number;
        return this;
    }

    public int documents() {
        return roots.size();
    }

    public String text() {
        return text;
    }

    // Reading

    private void read() throws Refused {
        List<Integer> at = new ArrayList<>(List.of(0));
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                at.add(i + 1);
            }
        }
        starts = at.stream().mapToInt(Integer::intValue).toArray();
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(4_000_000);
            List<Node> all = new ArrayList<>();
            new Yaml(options).composeAll(new StringReader(text)).forEach(all::add);
            roots = all;
        } catch (YAMLException wrong) {
            throw new Refused(Why.SHAPE, wrong.getMessage() == null ? "" : wrong.getMessage().lines().findFirst().orElse(""));
        }
    }

    /** How this text is written: far to the right, and its lists under their key or right below it. */
    private void habits() {
        int[] seen = {0, -1};
        roots.forEach(root -> habits(root, 0, seen));
        step = seen[0] > 0 ? Math.min(8, seen[0]) : 2;
        listStep = seen[1] >= 0 ? Math.min(8, seen[1]) : step;
    }

    private void habits(Node node, int deep, int[] seen) {
        if (deep > 12 || !(node instanceof MappingNode map) || map.getFlowStyle() != DumperOptions.FlowStyle.BLOCK) {
            return;
        }
        for (NodeTuple one : map.getValue()) {
            Node value = one.getValueNode();
            if (aliased(one.getKeyNode(), value) || !block(value)) {
                continue;
            }
            int key = one.getKeyNode().getStartMark().getColumn();
            if (value instanceof MappingNode under && !under.getValue().isEmpty() && seen[0] == 0) {
                seen[0] = under.getValue().get(0).getKeyNode().getStartMark().getColumn() - key;
            } else if (value instanceof SequenceNode list && !list.getValue().isEmpty() && seen[1] < 0) {
                seen[1] = Math.max(0, dash(list, 0) - key);
            }
            habits(value, deep + 1, seen);
        }
    }

    private Node root() {
        return document < roots.size() ? roots.get(document) : null;
    }

    private static boolean block(Node node) {
        return node instanceof CollectionNode<?> many && many.getFlowStyle() == DumperOptions.FlowStyle.BLOCK;
    }

    /** What an anchor somewhere above gives: it is written there, not here. */
    private static boolean aliased(Node before, Node value) {
        return value.getStartMark().getIndex() < before.getStartMark().getIndex();
    }

    private static NodeTuple entry(Node node, Object key) {
        if (node instanceof MappingNode map) {
            for (NodeTuple one : map.getValue()) {
                if (one.getKeyNode() instanceof ScalarNode its && its.getValue().equals(key)) {
                    return one;
                }
            }
        }
        return null;
    }

    private static Node child(Node node, Object step) {
        if (step instanceof Integer at) {
            return node instanceof SequenceNode list && at >= 0 && at < list.getValue().size() ? list.getValue().get(at) : null;
        }
        NodeTuple its = entry(node, step);
        return its == null ? null : its.getValueNode();
    }

    private Node node(Object... path) {
        Node now = root();
        for (Object one : path) {
            now = now == null ? null : child(now, one);
        }
        return now;
    }

    public boolean has(Object... path) {
        return node(path) != null;
    }

    /** Whether something is given by another part of the text, brought in with {@code <<}. */
    public boolean inherits(String key, Object... over) {
        Node node = node(over);
        return entry(node, key) == null && merged(node, key, 0);
    }

    private static boolean merged(Node node, String key, int deep) {
        NodeTuple from = entry(node, "<<");
        if (from == null || deep > 6) {
            return false;
        }
        List<Node> all = from.getValueNode() instanceof SequenceNode many ? many.getValue() : List.of(from.getValueNode());
        return all.stream().anyMatch(one -> entry(one, key) != null || merged(one, key, deep + 1));
    }

    /** What is written there when it is one value, null otherwise. */
    public String value(Object... path) {
        return node(path) instanceof ScalarNode one ? one.getValue() : null;
    }

    public boolean list(Object... path) {
        return node(path) instanceof SequenceNode;
    }

    public boolean map(Object... path) {
        return node(path) instanceof MappingNode;
    }

    /** How many things are there. */
    public int size(Object... path) {
        Node node = node(path);
        return node instanceof MappingNode map ? map.getValue().size() : node instanceof SequenceNode list ? list.getValue().size() : 0;
    }

    public List<String> keys(Object... path) {
        return node(path) instanceof MappingNode map ? map.getValue().stream().map(NodeTuple::getKeyNode).filter(ScalarNode.class::isInstance)
                .map(one -> ((ScalarNode) one).getValue()).toList() : List.of();
    }

    /** The line it begins on, counted from 1, or 0. */
    public int line(Object... path) {
        if (path.length == 0) {
            return 0;
        }
        Object last = path[path.length - 1];
        Node over = node(java.util.Arrays.copyOf(path, path.length - 1));
        if (last instanceof Integer) {
            Node its = child(over, last);
            return its == null ? 0 : its.getStartMark().getLine() + 1;
        }
        NodeTuple its = entry(over, last);
        return its == null ? 0 : its.getKeyNode().getStartMark().getLine() + 1;
    }

    /** Which thing of a list begins on this line, or -1. */
    public int at(int line, Object... path) {
        for (int i = 0; i < size(path); i++) {
            Object[] its = java.util.Arrays.copyOf(path, path.length + 1);
            its[path.length] = i;
            if (line(its) == line) {
                return i;
            }
        }
        return -1;
    }

    private int offset(Mark mark) {
        int start = starts[Math.min(mark.getLine(), starts.length - 1)];
        int column = mark.getColumn();
        try {
            return Math.min(text.length(), text.offsetByCodePoints(start, column));
        } catch (IndexOutOfBoundsException beyond) {
            return text.length();
        }
    }

    /** The last line something is written on, counted from 0. */
    private int last(Node node) {
        if (block(node)) {
            int last = node.getStartMark().getLine();
            if (node instanceof MappingNode map) {
                for (NodeTuple one : map.getValue()) {
                    last = Math.max(last, last(one));
                }
            } else if (node instanceof SequenceNode list) {
                int before = node.getStartMark().getIndex();
                for (Node one : list.getValue()) {
                    boolean elsewhere = one.getStartMark().getIndex() < before;
                    last = Math.max(last, elsewhere ? last + 1 : last(one));
                    before = elsewhere ? before : one.getStartMark().getIndex();
                }
            }
            return last;
        }
        Mark mark = node.getEndMark();
        int line = mark.getLine();
        if (mark.getColumn() == 0 && line > node.getStartMark().getLine()) {
            line--;
            while (line > node.getStartMark().getLine() && lineText(line).isBlank()) {
                line--;
            }
        }
        return line;
    }

    private int last(NodeTuple one) {
        Node key = one.getKeyNode();
        return aliased(key, one.getValueNode()) || empty(one) ? key.getStartMark().getLine() : last(one.getValueNode());
    }

    /** A key with nothing after it. */
    private static boolean empty(NodeTuple one) {
        return one.getValueNode() instanceof ScalarNode value && value.isPlain() && value.getValue().isEmpty();
    }

    private String lineText(int line) {
        if (line < 0 || line >= starts.length) {
            return "";
        }
        int to = line + 1 < starts.length ? starts[line + 1] : text.length();
        return text.substring(starts[line], to).replaceAll("[\r\n]+$", "");
    }

    /** Where the dash of one thing of a list is. */
    private int dash(SequenceNode list, int at) {
        Mark mark = list.getValue().get(at).getStartMark();
        if (list.getValue().get(at).getStartMark().getIndex() < list.getStartMark().getIndex()) {
            return list.getStartMark().getColumn();
        }
        String before = lineText(mark.getLine()).substring(0, Math.min(mark.getColumn(), lineText(mark.getLine()).length()));
        int dash = before.lastIndexOf('-');
        return dash >= 0 ? dash : list.getStartMark().getColumn();
    }

    // Changing

    private interface Change {
        void run() throws Refused;
    }

    /** Does it, and undoes it when what is there afterwards is not what was wanted. */
    private void sure(Change change, java.util.function.BooleanSupplier there, String what) throws Refused {
        String before = text;
        try {
            change.run();
            read();
            if (!there.getAsBoolean()) {
                throw new Refused(Why.SHAPE, what);
            }
        } catch (Refused | RuntimeException wrong) {
            text = before;
            read();
            if (wrong instanceof Refused refused) {
                throw refused;
            }
            throw new Refused(Why.SHAPE, what);
        }
    }

    private void splice(int from, int to, String with) {
        text = text.substring(0, from) + with + text.substring(to);
    }

    /** Puts whole lines after one of the text, counted from 0. */
    private void linesAfter(int line, List<String> lines) {
        String block = String.join(end, lines);
        if (line + 1 < starts.length) {
            splice(starts[line + 1], starts[line + 1], block + end);
        } else {
            boolean open = !text.isEmpty() && !text.endsWith("\n");
            text = text + (open ? end : "") + block + end;
        }
    }

    private void cutLines(int from, int to) {
        splice(starts[from], to + 1 < starts.length ? starts[to + 1] : text.length(), "");
    }

    /**
     * Gives something one value, where it is written already or after what is there.
     *
     * @throws Refused with {@link Why#VARIABLE} when it is taken from a variable
     */
    public YamlPen set(Object value, Object... path) throws Refused {
        String now = value(path);
        Node its = node(path);
        if (its instanceof ScalarNode one && !(value instanceof Collection) && !(value instanceof Map)) {
            if (variable(now)) {
                throw new Refused(Why.VARIABLE, now);
            }
            NodeTuple entry = tuple(path);
            if (entry != null && aliased(entry.getKeyNode(), one)) {
                throw new Refused(Why.SHAPE, String.valueOf(path[path.length - 1]));
            }
            boolean marks = one.getScalarStyle() == DumperOptions.ScalarStyle.SINGLE_QUOTED
                    || one.getScalarStyle() == DumperOptions.ScalarStyle.DOUBLE_QUOTED;
            if (marks || one.isPlain()) {
                String said = String.valueOf(value);
                // A figure stays one.
                boolean figure = one.isPlain() && OTHER.matcher(now).matches() && OTHER.matcher(said).matches();
                String written = marks ? marked(said, one.getScalarStyle()) : figure ? said : word(value);
                boolean nothing = one.isPlain() && one.getValue().isEmpty() && entry != null;
                sure(() -> {
                    if (nothing) {
                        int after = offset(entry.getKeyNode().getEndMark());
                        int colon = text.indexOf(':', after);
                        splice(colon + 1, colon + 1, " " + written);
                    } else {
                        splice(offset(one.getStartMark()), offset(one.getEndMark()), written);
                    }
                }, () -> said.equals(value(path)), said);
                return this;
            }
        }
        return put(value, path);
    }

    private static boolean variable(String text) {
        return text != null && !Filled.uses(text).isEmpty();
    }

    private NodeTuple tuple(Object... path) {
        Object last = path[path.length - 1];
        return last instanceof Integer ? null : entry(node(java.util.Arrays.copyOf(path, path.length - 1)), last);
    }

    /** Writes something whole, in place of what is there: a value, a list, or things under their keys. */
    public YamlPen put(Object value, Object... path) throws Refused {
        int known = 0;
        Node over = root();
        while (known < path.length) {
            Node next = over == null ? null : child(over, path[known]);
            if (next == null) {
                break;
            }
            if (known < path.length - 1 && next instanceof ScalarNode nothing && nothing.getValue().isEmpty() && nothing.isPlain()) {
                break;
            }
            over = next;
            known++;
        }
        Object whole = value;
        for (int i = path.length - 1; i > known; i--) {
            if (path[i] instanceof Integer) {
                throw new Refused(Why.ABSENT, String.valueOf(path[i]));
            }
            whole = Collections.singletonMap(path[i], whole);
        }
        Object wanted = value;
        Object written = whole;
        if (known == path.length) {
            replace(written, path);
        } else {
            Object[] at = java.util.Arrays.copyOf(path, known);
            String key = String.valueOf(path[known]);
            if (path[known] instanceof Integer) {
                throw new Refused(Why.ABSENT, key);
            }
            NodeTuple there = entry(over, key);
            if (there != null) {
                // The key is there with nothing under it.
                Object[] its = java.util.Arrays.copyOf(path, known + 1);
                replace(written, its);
            } else {
                sure(() -> enter(at, key, written), () -> same(node(path), wanted), key);
            }
        }
        if (!same(node(path), wanted)) {
            throw new Refused(Why.SHAPE, String.valueOf(path[path.length - 1]));
        }
        return this;
    }

    private void replace(Object value, Object... path) throws Refused {
        Object last = path[path.length - 1];
        Object[] over = java.util.Arrays.copyOf(path, path.length - 1);
        Node parent = node(over);
        if (last instanceof Integer at) {
            SequenceNode list = (SequenceNode) parent;
            if (!block(list)) {
                Node its = list.getValue().get(at);
                sure(() -> splice(offset(its.getStartMark()), offset(its.getEndMark()), flow(value)), () -> same(node(path), value), "list");
                return;
            }
            int dash = dash(list, at);
            Node its = list.getValue().get(at);
            int first = its.getStartMark().getLine();
            int to = last(its);
            List<String> lines = new ArrayList<>();
            item(lines, dash, value, mark(its));
            sure(() -> {
                cutLines(first, to);
                starts();
                linesAfter(first - 1, lines);
            }, () -> same(node(path), value), "list");
            return;
        }
        NodeTuple entry = entry(parent, last);
        Node key = entry.getKeyNode();
        if (!block(parent)) {
            sure(() -> splice(offset(key.getEndMark()), offset(entry.getValueNode().getEndMark()), ": " + flow(value)), () -> same(node(path), value),
                    String.valueOf(last));
            return;
        }
        int first = key.getStartMark().getLine();
        int to = last(entry);
        String before = lineText(first).substring(0, key.getStartMark().getColumn());
        List<String> lines = new ArrayList<>();
        entry(lines, before.length(), String.valueOf(last), value);
        // One that opens a thing of a list keeps the dash before it.
        String name = word(String.valueOf(last));
        String own = text.substring(offset(key.getStartMark()), offset(key.getEndMark()));
        lines.set(0, before + own + lines.get(0).substring(before.length() + name.length()));
        sure(() -> {
            cutLines(first, to);
            starts();
            linesAfter(first - 1, lines);
        }, () -> same(node(path), value), String.valueOf(last));
    }

    /** The lines are found again in the middle of a change. */
    private void starts() {
        List<Integer> at = new ArrayList<>(List.of(0));
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                at.add(i + 1);
            }
        }
        starts = at.stream().mapToInt(Integer::intValue).toArray();
    }

    /** A new key under something that is there, or at the top of the text. */
    private void enter(Object[] over, String key, Object value) throws Refused {
        Node node = node(over);
        List<String> lines = new ArrayList<>();
        if (over.length == 0) {
            if (node instanceof MappingNode top && !block(top) && !top.getValue().isEmpty()) {
                throw new Refused(Why.SHAPE, key);
            }
            entry(lines, 0, key, value);
            int last = starts.length - 1;
            while (last >= 0 && lineText(last).isBlank()) {
                last--;
            }
            // Between two parts of a file there is a line with nothing on it.
            int until = last + 1 < starts.length ? starts[last + 1] : text.length();
            boolean more = document < roots.size() - 1;
            if (more) {
                last = last(node);
                until = last + 1 < starts.length ? starts[last + 1] : text.length();
                splice(until, until, String.join(end, lines) + end);
                return;
            }
            String kept = text.substring(0, until);
            text = kept + (kept.isEmpty() || kept.endsWith("\n") ? "" : end) + (last < 0 ? "" : end) + String.join(end, lines) + end;
            return;
        }
        if (!(node instanceof MappingNode map)) {
            throw new Refused(Why.SHAPE, key);
        }
        if (!block(map)) {
            int close = offset(map.getEndMark()) - 1;
            int from = close;
            while (from > 0 && Character.isWhitespace(text.charAt(from - 1))) {
                from--;
            }
            splice(from, close, (map.getValue().isEmpty() ? "" : ", ") + word(key) + ": " + flow(value) + (text.charAt(from) == ' ' ? " " : ""));
            return;
        }
        NodeTuple[] all = map.getValue().toArray(NodeTuple[]::new);
        int column = all[0].getKeyNode().getStartMark().getColumn();
        entry(lines, column, key, value);
        linesAfter(trailing(last(after(all, key)), column), lines);
    }

    /** The last of the keys that usually come before this one, or the last of all. */
    private NodeTuple after(NodeTuple[] all, String key) {
        int its = order.indexOf(key);
        NodeTuple found = null;
        if (its >= 0) {
            for (NodeTuple one : all) {
                int at = one.getKeyNode() instanceof ScalarNode name ? order.indexOf(name.getValue()) : -1;
                if (at >= 0 && at < its) {
                    found = one;
                }
            }
        }
        return found == null ? all[all.length - 1] : found;
    }

    /** Adds one thing to a list, written as the others are. The list is made when there is none. */
    public YamlPen add(Object item, Object... path) throws Refused {
        Node node = node(path);
        if (node == null || node instanceof ScalarNode nothing && nothing.isPlain() && nothing.getValue().isEmpty()) {
            return put(List.of(item), path);
        }
        if (node instanceof ScalarNode one) {
            return put(List.of(one.getValue(), item), path);
        }
        if (!(node instanceof SequenceNode list)) {
            throw new Refused(Why.SHAPE, String.valueOf(path[path.length - 1]));
        }
        int many = list.getValue().size();
        NodeTuple entry = tuple(path);
        if (entry != null && aliased(entry.getKeyNode(), list)) {
            throw new Refused(Why.SHAPE, String.valueOf(path[path.length - 1]));
        }
        if (many == 0) {
            return put(List.of(item), path);
        }
        Object[] its = java.util.Arrays.copyOf(path, path.length + 1);
        its[path.length] = many;
        if (!block(list)) {
            Node before = list.getValue().get(many - 1);
            int at = offset(before.getEndMark());
            sure(() -> splice(at, at, ", " + (item instanceof String said && !mark(before).isEmpty() ? marked(said, style(before)) : flow(item))),
                    () -> same(node(its), item), "list");
            return this;
        }
        List<String> lines = new ArrayList<>();
        item(lines, dash(list, 0), item, mark(list.getValue().get(many - 1)));
        sure(() -> linesAfter(last(list), lines), () -> same(node(its), item), "list");
        return this;
    }

    /** Takes something out, and what is over it when nothing is left in it, up to {@code keep} steps from the top. */
    public YamlPen drop(int keep, Object... path) throws Refused {
        Node its = node(path);
        if (its == null) {
            throw new Refused(Why.ABSENT, String.valueOf(path[path.length - 1]));
        }
        Object[] over = java.util.Arrays.copyOf(path, path.length - 1);
        Node parent = node(over);
        if (over.length > 0 && size(over) == 1) {
            if (over.length <= keep) {
                throw new Refused(Why.SHAPE, String.valueOf(over[over.length - 1]));
            }
            return drop(keep, over);
        }
        int before = size(over);
        sure(() -> cut(parent, path[path.length - 1], its), () -> size(over) == before - 1, String.valueOf(path[path.length - 1]));
        return this;
    }

    private void cut(Node parent, Object which, Node its) throws Refused {
        if (parent instanceof SequenceNode list) {
            int at = (Integer) which;
            if (!block(list)) {
                cutFlow(list.getValue().stream().map(one -> new int[]{offset(one.getStartMark()), offset(one.getEndMark())}).toList(), at);
                return;
            }
            int first = its.getStartMark().getLine();
            if (its.getStartMark().getIndex() < list.getStartMark().getIndex()) {
                throw new Refused(Why.SHAPE, "list");
            }
            cutLines(first, trailing(last(its), dash(list, at)));
            return;
        }
        MappingNode map = (MappingNode) parent;
        List<NodeTuple> all = map.getValue();
        NodeTuple entry = entry(map, which);
        int at = all.indexOf(entry);
        if (!block(map)) {
            cutFlow(all.stream().map(one -> new int[]{offset(one.getKeyNode().getStartMark()), offset(one.getValueNode().getEndMark())})
                    .toList(), at);
            return;
        }
        Mark mark = entry.getKeyNode().getStartMark();
        String before = lineText(mark.getLine()).substring(0, mark.getColumn());
        if (!before.isBlank() && at + 1 < all.size()) {
            // The first under a dash: the next one takes its place.
            splice(offset(mark), offset(all.get(at + 1).getKeyNode().getStartMark()), "");
            return;
        }
        cutLines(mark.getLine(), trailing(last(entry), mark.getColumn()));
    }

    /** One thing of a list changes places with the one after it, each with the comments that are over it. */
    public YamlPen swap(int at, Object... path) throws Refused {
        if (!(node(path) instanceof SequenceNode list) || !block(list) || at < 0 || at + 1 >= list.getValue().size()) {
            throw new Refused(Why.SHAPE, "list");
        }
        List<Object> wanted = new ArrayList<>(list.getValue().stream().map(YamlPen::plain).toList());
        Collections.swap(wanted, at, at + 1);
        int from = over(list.getValue().get(at).getStartMark().getLine());
        int middle = over(list.getValue().get(at + 1).getStartMark().getLine());
        int to = last(list.getValue().get(at + 1)) + 1;
        sure(() -> {
            List<String> one = new ArrayList<>();
            List<String> between = new ArrayList<>();
            for (int i = from; i < middle; i++) {
                one.add(lineText(i));
            }
            while (one.get(one.size() - 1).isBlank()) {
                between.add(one.remove(one.size() - 1));
            }
            List<String> all = new ArrayList<>();
            for (int i = middle; i < to; i++) {
                all.add(lineText(i));
            }
            all.addAll(between);
            all.addAll(one);
            cutLines(from, to - 1);
            starts();
            linesAfter(from - 1, all);
        }, () -> Objects.equals(plain(node(path)), wanted), "list");
        return this;
    }

    /** The first of the comments right over a line. */
    private int over(int line) {
        int at = line;
        while (at > 0 && lineText(at - 1).strip().startsWith("#")) {
            at--;
        }
        return at;
    }

    /** What is put aside with a hash under something goes with it. */
    private int trailing(int last, int column) {
        int to = last;
        for (int line = last + 1; line < starts.length; line++) {
            String text = lineText(line);
            if (!text.strip().startsWith("#") || text.length() - text.stripLeading().length() <= column) {
                break;
            }
            to = line;
        }
        return to;
    }

    private void cutFlow(List<int[]> parts, int at) {
        if (at + 1 < parts.size()) {
            splice(parts.get(at)[0], parts.get(at + 1)[0], "");
        } else {
            splice(parts.get(at - 1)[1], parts.get(at)[1], "");
        }
    }

    /** Another name for a key, on the line it is written on, counted from 1. */
    public YamlPen rename(int line, String key, String name) throws Refused {
        String said = line < 1 || line > starts.length ? "" : lineText(line - 1);
        java.util.regex.Matcher found = Pattern.compile("^([\\s-]*[\"']?)" + Pattern.quote(key) + "(?=[\"']?\\s*:)").matcher(said);
        if (!found.find()) {
            throw new Refused(Why.ABSENT, key);
        }
        String before = text;
        splice(starts[line - 1] + found.group(1).length(), starts[line - 1] + found.end(), name);
        try {
            read();
        } catch (Refused wrong) {
            text = before;
            read();
            throw wrong;
        }
        return this;
    }

    // Writing

    private static DumperOptions.ScalarStyle style(Node node) {
        return node instanceof ScalarNode one ? one.getScalarStyle() : DumperOptions.ScalarStyle.PLAIN;
    }

    private static String mark(Node node) {
        DumperOptions.ScalarStyle style = style(node);
        return style == DumperOptions.ScalarStyle.DOUBLE_QUOTED ? "\"" : style == DumperOptions.ScalarStyle.SINGLE_QUOTED ? "'" : "";
    }

    /** Between the marks the text has there. */
    private static String marked(String value, DumperOptions.ScalarStyle style) {
        return style == DumperOptions.ScalarStyle.SINGLE_QUOTED ? "'" + value.replace("'", "''") + "'"
                : "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static String word(Object value) {
        return value == null ? "" : value instanceof String said ? word(said) : String.valueOf(value);
    }

    /** Words as they are, between marks when they would be read as something else. */
    static String word(String said) {
        boolean plain = PLAIN.matcher(said).matches() && !OTHER.matcher(said).matches() && !said.contains(": ") && !said.endsWith(":")
                && !said.endsWith(" ");
        return plain ? said : marked(said, DumperOptions.ScalarStyle.DOUBLE_QUOTED);
    }

    /** On one line. */
    private static String flow(Object value) {
        if (value instanceof Map<?, ?> map) {
            return "{" + String.join(", ", map.entrySet().stream().map(one -> word(String.valueOf(one.getKey())) + ": " + flow(one.getValue()))
                    .toList())
                    + "}";
        }
        if (value instanceof Collection<?> list) {
            return "[" + String.join(", ", list.stream().map(YamlPen::flow).toList()) + "]";
        }
        String said = word(value);
        // A comma or a bracket ends a word there.
        return value instanceof String its && said.equals(its) && its.matches(".*[,\\[\\]{}].*")
                ? marked(its, DumperOptions.ScalarStyle.DOUBLE_QUOTED)
                : said;
    }

    private void entry(List<String> lines, int column, String key, Object value) {
        String start = " ".repeat(column) + word(key) + ":";
        if (value instanceof Map<?, ?> map) {
            lines.add(start + (map.isEmpty() ? " {}" : ""));
            map.forEach((name, its) -> entry(lines, column + step, String.valueOf(name), its));
        } else if (value instanceof Collection<?> list) {
            lines.add(start + (list.isEmpty() ? " []" : ""));
            list.forEach(one -> item(lines, column + listStep, one, ""));
        } else if (value instanceof String said && said.matches("(?s)[^\\s].*\\n.*\\S\\n?") && !said.matches("(?s).*[ \\t\\r]\\n.*")) {
            // Several lines stay lines, as somebody would write them.
            lines.add(start + (said.endsWith("\n") ? " |" : " |-"));
            said.lines().forEach(one -> lines.add(one.isEmpty() ? "" : " ".repeat(column + step) + one));
        } else {
            lines.add(value == null ? start : start + " " + word(value));
        }
    }

    private void item(List<String> lines, int column, Object value, String mark) {
        String start = " ".repeat(column) + "- ";
        if (value instanceof Map<?, ?> map && !map.isEmpty()) {
            List<String> under = new ArrayList<>();
            map.forEach((name, its) -> entry(under, column + 2, String.valueOf(name), its));
            under.set(0, start + under.get(0).substring(column + 2));
            lines.addAll(under);
        } else if (value instanceof String said && !mark.isEmpty()) {
            lines.add(start + marked(said, mark.equals("'") ? DumperOptions.ScalarStyle.SINGLE_QUOTED : DumperOptions.ScalarStyle.DOUBLE_QUOTED));
        } else {
            lines.add(start + flow(value));
        }
    }

    /** Whether what is read there is what was to be written. */
    private static boolean same(Node node, Object value) {
        return Objects.equals(plain(node), told(value));
    }

    private static Object told(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> all = new LinkedHashMap<>();
            map.forEach((key, its) -> all.put(String.valueOf(key), told(its)));
            return all;
        }
        return value instanceof Collection<?> list ? list.stream().map(YamlPen::told).toList() : value == null ? "" : String.valueOf(value);
    }

    private static Object plain(Node node) {
        if (node instanceof MappingNode map) {
            Map<String, Object> all = new LinkedHashMap<>();
            map.getValue().forEach(one -> all.put(one.getKeyNode() instanceof ScalarNode key ? key.getValue() : "", plain(one.getValueNode())));
            return all;
        }
        return node instanceof SequenceNode list ? list.getValue().stream().map(YamlPen::plain).toList() : node instanceof ScalarNode one
                ? one.getValue()
                : null;
    }
}
