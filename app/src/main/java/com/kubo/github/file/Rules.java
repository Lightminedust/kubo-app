package com.kubo.github.file;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** A file that says something of files by a pattern on each line: which ones git does not see, how it treats them, who is asked. */
public final class Rules {

    /** What git makes of a file now. */
    public enum State {
        /** In the repository. */
        FOLLOWED,
        /** Seen, and in no commit yet. */
        NEW,
        /** Not seen, because some rule says so. */
        HELD
    }

    /** @param folder whether it is a folder with all that is in it, whose name does not end with a slash here */
    public record Item(String path, boolean folder, State state) {
        public String name() {
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    /**
     * One line.
     *
     * @param line    counted from 1
     * @param pattern without what stands in front of it to turn it round
     * @param not     whether it brings back what a line before took away
     * @param said    what follows the pattern: owners, or how it is treated
     */
    public record Rule(int line, String pattern, boolean not, List<String> said) {

        public String written() {
            return (not ? "!" : "") + pattern;
        }

        /** Only what is right in the folder of the file, or on the way that is written. */
        public boolean here() {
            return pattern.substring(0, Math.max(0, pattern.length() - 1)).contains("/");
        }

        public boolean folder() {
            return pattern.endsWith("/");
        }
    }

    private final GitKind kind;
    private final List<Rule> all;
    private final Map<Integer, Pattern> made = new HashMap<>();

    private Rules(GitKind kind, List<Rule> all) {
        this.kind = kind;
        this.all = List.copyOf(all);
    }

    public static Rules of(GitKind kind, String text) {
        List<Rule> all = new ArrayList<>();
        int line = 0;
        for (String one : text.split("\n", -1)) {
            line++;
            String its = one.replaceFirst("\r$", "");
            // A space at the end counts only behind a stroke.
            its = kind == GitKind.IGNORE ? its.replaceFirst("(?<!\\\\)\\s+$", "") : its.strip();
            if (its.isBlank() || its.startsWith("#") || its.startsWith("[attr]")) {
                continue;
            }
            if (kind == GitKind.IGNORE) {
                boolean not = its.startsWith("!");
                String pattern = not ? its.substring(1) : its;
                all.add(new Rule(line, pattern, not, List.of()));
            } else {
                String[] words = its.split("(?<!\\\\)\\s+");
                List<String> said = new ArrayList<>();
                for (int i = 1; i < words.length && !words[i].startsWith("#"); i++) {
                    said.add(words[i]);
                }
                all.add(new Rule(line, words[0], false, List.copyOf(said)));
            }
        }
        return new Rules(kind, all);
    }

    public GitKind kind() {
        return kind;
    }

    public List<Rule> all() {
        return all;
    }

    public Rule at(int line) {
        return all.stream().filter(one -> one.line() == line).findFirst().orElse(null);
    }

    public boolean has(String written) {
        return all.stream().anyMatch(one -> one.written().equals(written));
    }

    // Which files a pattern is about

    private Pattern made(Rule rule) {
        return made.computeIfAbsent(rule.line(), any -> pattern(rule));
    }

    private static Pattern pattern(Rule rule) {
        String its = rule.pattern().replaceFirst("/$", "");
        boolean here = rule.here();
        its = its.replaceFirst("^/", "");
        StringBuilder made = new StringBuilder(here ? "" : "(?:.*/)?");
        for (int i = 0; i < its.length(); i++) {
            char c = its.charAt(i);
            if (c == '*') {
                boolean two = i + 1 < its.length() && its.charAt(i + 1) == '*';
                if (two && i + 2 < its.length() && its.charAt(i + 2) == '/' && (i == 0 || its.charAt(i - 1) == '/')) {
                    made.append("(?:.*/)?");
                    i += 2;
                } else if (two) {
                    made.append(".*");
                    i++;
                } else {
                    made.append("[^/]*");
                }
            } else if (c == '?') {
                made.append("[^/]");
            } else if (c == '[' && its.indexOf(']', i + 2) > 0) {
                int end = its.indexOf(']', i + 2);
                String in = its.substring(i + 1, end);
                made.append('[').append(in.startsWith("!") ? "^" + in.substring(1) : in).append(']');
                i = end;
            } else if (c == '\\' && i + 1 < its.length()) {
                made.append(Pattern.quote(String.valueOf(its.charAt(++i))));
            } else {
                made.append(Pattern.quote(String.valueOf(c)));
            }
        }
        try {
            return Pattern.compile(made.toString());
        } catch (PatternSyntaxException wrong) {
            return Pattern.compile("(?!)");
        }
    }

    private boolean fits(Rule rule, String path, boolean folder) {
        return (folder || !rule.folder()) && made(rule).matcher(path).matches();
    }

    /** The last rule about one path itself, null for none. */
    private Rule last(String path, boolean folder) {
        for (int i = all.size() - 1; i >= 0; i--) {
            if (fits(all.get(i), path, folder)) {
                return all.get(i);
            }
        }
        return null;
    }

    /** The rule that says something of a file in the end, null when none does. */
    public Rule rule(String path, boolean folder) {
        return rule(path, folder, new HashMap<>());
    }

    private Rule rule(String path, boolean folder, Map<String, Rule> known) {
        if (kind == GitKind.ATTRIBUTES) {
            return folder ? null : last(path, false);
        }
        if (kind == GitKind.OWNERS) {
            for (int i = all.size() - 1; i >= 0; i--) {
                Rule one = all.get(i);
                if (fits(one, path, folder)) {
                    return one;
                }
                String end = one.pattern().replaceFirst("/$", "");
                boolean open = end.substring(end.lastIndexOf('/') + 1).contains("*") && !one.folder();
                for (int at = path.indexOf('/'); at > 0 && !open; at = path.indexOf('/', at + 1)) {
                    if (fits(one, path.substring(0, at), true)) {
                        return one;
                    }
                }
            }
            return null;
        }
        // A folder git does not look into takes all that is in it with it.
        for (int at = path.indexOf('/'); at > 0; at = path.indexOf('/', at + 1)) {
            String over = path.substring(0, at);
            Rule its = known.containsKey(over) ? known.get(over) : last(over, true);
            known.put(over, its);
            if (its != null && !its.not()) {
                return its;
            }
        }
        return last(path, folder);
    }

    /** What each rule is about among some files; one that is about none has an empty list. */
    public Map<Rule, List<Item>> about(Collection<Item> files) {
        Map<Rule, List<Item>> found = new LinkedHashMap<>();
        all.forEach(one -> found.put(one, new ArrayList<>()));
        Map<String, Rule> known = new HashMap<>();
        for (Item one : files) {
            Rule its = its(one, known);
            if (its != null) {
                found.get(its).add(one);
            }
        }
        return found;
    }

    /** Whether git sees a file, as far as this file says. */
    public boolean holds(Item file) {
        Rule its = its(file, new HashMap<>());
        return its != null && !its.not();
    }

    /** Git tells a folder when all that is in it is held back, also when the rule is about what is in it. */
    private Rule its(Item one, Map<String, Rule> known) {
        Rule its = rule(one.path(), one.folder(), known);
        return its == null && one.folder() && one.state() == State.HELD ? last(one.path() + "/any", false) : its;
    }

    // The text with one line changed

    private static String end(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    /** One more line, at the end, or at the top. */
    public static String add(String text, String line, boolean first) {
        String end = end(text);
        return first ? line + end + text : text + (text.isEmpty() || text.endsWith("\n") ? "" : end) + line + end;
    }

    /** Some lines that go together, under a name; those that are there already are not written again. */
    public static String add(String text, GitKind kind, String name, List<String> lines) {
        Rules now = of(kind, text);
        List<String> more = lines.stream().filter(one -> !now.has(one)).toList();
        if (more.isEmpty()) {
            return text;
        }
        String end = end(text);
        String start = text.isBlank() ? "" : text + (text.endsWith("\n") ? "" : end) + end;
        return start + "# " + name + end + String.join(end, more) + end;
    }

    public static String put(String text, int line, String now) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        if (line < 1 || line > lines.size()) {
            return text;
        }
        lines.set(line - 1, now + (lines.get(line - 1).endsWith("\r") ? "\r" : ""));
        return String.join("\n", lines);
    }

    public static String drop(String text, int line) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        if (line < 1 || line > lines.size()) {
            return text;
        }
        lines.remove(line - 1);
        return String.join("\n", lines);
    }
}
