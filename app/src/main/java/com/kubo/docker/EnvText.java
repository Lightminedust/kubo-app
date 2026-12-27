package com.kubo.docker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A .env file: its variables, and one of them changed without touching the comments and the order of the others. */
public final class EnvText {

    private static final Pattern LINE = Pattern.compile("^(\\s*(?:export\\s+)?)([A-Za-z_][A-Za-z0-9_.-]*)(\\s*[=:]\\s*)(.*)$");

    /** @param line counted from 1 */
    public record Entry(String name, String value, int line) {
    }

    private final List<String> lines = new ArrayList<>();
    private final String end;

    private EnvText(String text) {
        end = text.contains("\r\n") ? "\r\n" : "\n";
        String[] all = text.split("\r?\n", -1);
        for (int i = 0; i < all.length - (all[all.length - 1].isEmpty() ? 1 : 0); i++) {
            lines.add(all[i]);
        }
    }

    /** @param text null for a file that is not there */
    public static EnvText of(String text) {
        return new EnvText(text == null ? "" : text);
    }

    public String text() {
        return lines.isEmpty() ? "" : String.join(end, lines) + end;
    }

    /** Every variable; when one is written twice, the last one counts. */
    public List<Entry> entries() {
        Map<String, Entry> all = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher line = LINE.matcher(lines.get(i));
            if (line.matches() && !lines.get(i).strip().startsWith("#")) {
                all.put(line.group(2), new Entry(line.group(2), read(line.group(4)), i + 1));
            }
        }
        return List.copyOf(all.values());
    }

    public Map<String, String> values() {
        Map<String, String> all = new LinkedHashMap<>();
        entries().forEach(one -> all.put(one.name(), one.value()));
        return all;
    }

    private static String read(String written) {
        String text = written.strip();
        if (text.length() > 1 && text.startsWith("'") && text.indexOf('\'', 1) > 0) {
            return text.substring(1, text.indexOf('\'', 1));
        }
        if (text.length() > 1 && text.startsWith("\"")) {
            StringBuilder value = new StringBuilder();
            for (int i = 1; i < text.length() && text.charAt(i) != '"'; i++) {
                char c = text.charAt(i);
                if (c == '\\' && i + 1 < text.length()) {
                    char next = text.charAt(++i);
                    value.append(next == 'n' ? '\n' : next == 't' ? '\t' : next == 'r' ? '\r' : next);
                } else {
                    value.append(c);
                }
            }
            return value.toString();
        }
        int comment = text.startsWith("#") ? 0 : text.indexOf(" #");
        return comment < 0 ? text : text.substring(0, comment).strip();
    }

    /** As Compose reads it back: as it is when it can be, between marks otherwise. A dollar would start another variable. */
    static String written(String value) {
        if (value.matches("[A-Za-z0-9_./:@%+=,~^?&*()!-]*")) {
            return value;
        }
        if (!value.contains("'") && !value.contains("\n") && !value.contains("\r")) {
            return "'" + value + "'";
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    /** Gives a variable a value: where it is written already, or at the end. */
    public EnvText set(String name, String value) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("not a variable: " + name);
        }
        boolean there = false;
        for (int i = 0; i < lines.size(); i++) {
            Matcher line = LINE.matcher(lines.get(i));
            if (line.matches() && line.group(2).equals(name) && !lines.get(i).strip().startsWith("#")) {
                lines.set(i, line.group(1) + name + line.group(3) + written(value));
                there = true;
            }
        }
        if (!there) {
            lines.add(name + "=" + written(value));
        }
        return this;
    }

    public EnvText drop(String name) {
        lines.removeIf(one -> {
            Matcher line = LINE.matcher(one);
            return line.matches() && line.group(2).equals(name) && !one.strip().startsWith("#");
        });
        return this;
    }
}
