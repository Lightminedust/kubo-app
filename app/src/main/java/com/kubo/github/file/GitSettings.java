package com.kubo.github.file;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The settings of git as a file holds them: sections, some of them with a name, and in each a word and what it is set to. */
public final class GitSettings {

    /** @param sub the name of the section, empty for one without; @param line counted from 1 */
    public record Entry(int line, String section, String sub, String key, String value) {
    }

    /** One section, with the lines it goes over, counted from 1. */
    public record Part(int line, int last, String section, String sub) {
    }

    /** Another place the repository is kept in. */
    public record Remote(String name, String url, int line) {

        private static final Pattern SHORT = Pattern.compile("(?:([^@/]+)@)?([^:/]+):(?!//)(.+)");
        private static final Pattern LONG = Pattern.compile("(https?|ssh|git)://(?:([^@/]*)@)?([^/:]+)(?::\\d+)?/(.+)");

        public String host() {
            Matcher its = LONG.matcher(url);
            if (its.matches()) {
                return its.group(3);
            }
            its = SHORT.matcher(url);
            return its.matches() ? its.group(2) : "";
        }

        /** Owner and name, or the folder it is in. */
        public String path() {
            Matcher its = LONG.matcher(url);
            String path = its.matches() ? its.group(4) : (its = SHORT.matcher(url)).matches() ? its.group(3) : url;
            return path.replaceFirst("\\.git/?$", "").replaceFirst("/$", "");
        }

        public boolean key() {
            return url.startsWith("ssh://") || SHORT.matcher(url).matches() && !url.contains("://");
        }

        public boolean web() {
            return url.startsWith("https://") || url.startsWith("http://");
        }

        /** Whether a password or a token stands in the address. */
        public boolean told() {
            Matcher its = LONG.matcher(url);
            return web() && its.matches() && its.group(2) != null && (its.group(2).contains(":") || its.group(2).length() > 20);
        }

        public String bare() {
            return url.replaceFirst("://[^@/]*@", "://");
        }

        /** The same place, reached with a key or over the web. */
        public String by(boolean key) {
            return key ? "git@" + host() + ":" + path() + ".git" : "https://" + host() + "/" + path() + ".git";
        }
    }

    /** One branch, and the one it is kept level with. */
    public record Follows(String branch, String remote, String merge, int line) {
        public String there() {
            return merge.replaceFirst("^refs/heads/", "");
        }
    }

    private static final Pattern HEAD = Pattern.compile("^\\s*\\[\\s*([A-Za-z0-9.-]+)(?:\\s+\"((?:[^\"\\\\]|\\\\.)*)\")?\\s*](.*)$");
    private static final Pattern LINE = Pattern.compile("^\\s*([A-Za-z][A-Za-z0-9-]*)\\s*(?:=\\s*(.*))?$");

    private final List<Entry> all = new ArrayList<>();
    private final List<Part> parts = new ArrayList<>();
    private int wrong;

    public static GitSettings of(String text) {
        GitSettings its = new GitSettings();
        its.read(text);
        return its;
    }

    private void read(String text) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replaceFirst("\r$", "");
            if (line.isBlank() || line.strip().startsWith("#") || line.strip().startsWith(";")) {
                continue;
            }
            Matcher head = HEAD.matcher(line);
            if (head.matches()) {
                parts.add(new Part(i + 1, i + 1, head.group(1).toLowerCase(java.util.Locale.ROOT), head.group(2) == null ? ""
                        : head.group(2).replaceAll("\\\\(.)", "$1")));
                continue;
            }
            Matcher its = LINE.matcher(line);
            if (!its.matches() || parts.isEmpty()) {
                wrong = wrong == 0 ? i + 1 : wrong;
                continue;
            }
            int at = i;
            String value = its.group(2) == null ? "true" : its.group(2);
            while (value.endsWith("\\") && !value.endsWith("\\\\") && i + 1 < lines.length) {
                value = value.substring(0, value.length() - 1) + lines[++i].replaceFirst("\r$", "");
            }
            Part in = parts.get(parts.size() - 1);
            parts.set(parts.size() - 1, new Part(in.line(), i + 1, in.section(), in.sub()));
            all.add(new Entry(at + 1, in.section(), in.sub(), its.group(1), plain(value)));
        }
    }

    /** A value without its marks, and without the comment after it. */
    private static String plain(String value) {
        StringBuilder said = new StringBuilder();
        boolean in = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                said.append(next == 'n' ? '\n' : next == 't' ? '\t' : next);
            } else if (c == '"') {
                in = !in;
            } else if (!in && (c == '#' || c == ';')) {
                break;
            } else {
                said.append(c);
            }
        }
        return said.toString().strip();
    }

    /** The first line that is neither, 0 when all are right. */
    public int wrong() {
        return wrong;
    }

    public List<Entry> all() {
        return List.copyOf(all);
    }

    public List<Part> parts() {
        return List.copyOf(parts);
    }

    private Entry entry(String section, String sub, String key) {
        Entry found = null;
        for (Entry one : all) {
            if (one.section().equalsIgnoreCase(section) && one.sub().equals(sub) && one.key().equalsIgnoreCase(key)) {
                found = one;
            }
        }
        return found;
    }

    /** What it is set to, empty when it is not. The last one counts. */
    public String value(String section, String sub, String key) {
        Entry one = entry(section, sub, key);
        return one == null ? "" : one.value();
    }

    public int line(String section, String sub, String key) {
        Entry one = entry(section, sub, key);
        return one == null ? 0 : one.line();
    }

    public List<Remote> remotes() {
        return subs("remote").map(one -> new Remote(one, value("remote", one, "url"), line("remote", one, "url"))).toList();
    }

    private java.util.stream.Stream<String> subs(String section) {
        return parts.stream().filter(one -> one.section().equals(section) && !one.sub().isEmpty()).map(Part::sub).distinct();
    }

    public List<Follows> branches() {
        return subs("branch").map(one -> new Follows(one, value("branch", one, "remote"), value("branch", one, "merge"),
                line("branch", one, "remote"))).toList();
    }

    /** The repositories inside this one: the folder, and where each comes from. */
    public Map<String, Remote> modules() {
        Map<String, Remote> found = new LinkedHashMap<>();
        subs("submodule").forEach(one -> found.put(value("submodule", one, "path").isEmpty() ? one : value("submodule", one, "path"),
                new Remote(one, value("submodule", one, "url"), line("submodule", one, "url"))));
        return found;
    }

    // The text with one thing changed

    /** @param value empty to take it out */
    public static String set(String text, String section, String sub, String key, String value) {
        GitSettings now = of(text);
        String end = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        Entry its = now.entry(section, sub, key);
        if (its != null) {
            String was = lines.get(its.line() - 1);
            if (value.isEmpty()) {
                lines.remove(its.line() - 1);
                String next = String.join("\n", lines);
                boolean left = now.all.stream().anyMatch(one -> one != its && one.section().equals(its.section()) && one.sub().equals(sub));
                return left ? next : drop(next, section, sub);
            }
            String start = was.contains("=") ? was.substring(0, was.indexOf('=') + 1) + " " : was.stripTrailing() + " = ";
            lines.set(its.line() - 1, start + written(value) + (was.endsWith("\r") ? "\r" : ""));
            return String.join("\n", lines);
        }
        if (value.isEmpty()) {
            return text;
        }
        String line = "\t" + key + " = " + written(value);
        Part in = null;
        for (Part one : now.parts) {
            in = one.section().equalsIgnoreCase(section) && one.sub().equals(sub) ? one : in;
        }
        if (in != null) {
            lines.add(in.last(), line + (end.equals("\r\n") ? "\r" : ""));
            return String.join("\n", lines);
        }
        String head = "[" + section + (sub.isEmpty() ? "" : " \"" + sub.replace("\\", "\\\\").replace("\"", "\\\"") + "\"") + "]";
        return text + (text.isEmpty() || text.endsWith("\n") ? "" : end) + head + end + line + end;
    }

    private static String written(String value) {
        String its = value.replace("\\", "\\\\").replace("\"", "\\\"");
        return value.matches(".*[#;].*|\\s.*|.*\\s") ? "\"" + its + "\"" : its;
    }

    /** A whole section goes, with what is in it. */
    public static String drop(String text, String section, String sub) {
        GitSettings now = of(text);
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        for (int i = now.parts.size() - 1; i >= 0; i--) {
            Part one = now.parts.get(i);
            if (one.section().equalsIgnoreCase(section) && one.sub().equals(sub)) {
                lines.subList(one.line() - 1, one.last()).clear();
            }
        }
        return String.join("\n", lines);
    }
}
