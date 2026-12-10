package com.kubo.conf;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A configuration file cut into the pieces it is made of, each with what it is: a comment, a section or a block, a
 * key, a value, and inside the values what Kubo can follow: a path, an address, a number, a switch, a variable. The
 * editor paints each piece in its colour; nothing here decides what a line means, {@link ConfReading} does.
 */
public final class ConfLexer {

    private ConfLexer() {
    }

    public enum Part { COMMENT, SECTION, KEY, VALUE, STRING, NUMBER, PATH, VARIABLE, PUNCT, ADDRESS, BOOL, URL }

    /** A piece of the text, from {@code start} to {@code end}. */
    public record Span(int start, int end, Part part) {
    }

    /** The nginx directives that open a block, and whose words name it. */
    static final Set<String> NGINX_BLOCKS = Set.of("http", "server", "location", "upstream", "events", "map", "if",
            "types", "geo", "stream", "mail", "limit_except", "split_clients", "match");

    private static final Pattern URL = Pattern.compile("^[a-z][a-z0-9+.-]*://.*");
    private static final Pattern ADDRESS = Pattern.compile(
            "^(\\[[0-9a-fA-F:]+](:\\d{1,5})?|\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5}|/\\d{1,2})?|localhost(:\\d{1,5})?|\\*:\\d{1,5}"
                    + "|[A-Za-z0-9][\\w.-]*:\\d{1,5}|[0-9a-fA-F]*:[0-9a-fA-F:]+/\\d{1,3})$");
    private static final Pattern NUMBER = Pattern.compile(
            "^-?\\d+(\\.\\d+)?([kKmMgGsShHdDwWyY]|ms|min|sec|r/s|r/m|%)?$");
    private static final Pattern BOOL = Pattern.compile("(?i)^(on|off|yes|no|true|false|enabled|disabled)$");

    /** Every piece of the text, in order; what no piece covers is blank. */
    public static List<Span> lex(ConfKind kind, String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Span> out = new ArrayList<>();
        switch (kind) {
            case NGINX -> nginx(text, out);
            case SSHD -> spaced(text, out);
            case ENV -> env(text, out);
            default -> ini(text, out, kind);
        }
        return List.copyOf(out);
    }

    /** What a word of a value is, from its shape alone. */
    public static Part classify(String word) {
        if (word.isEmpty()) {
            return Part.VALUE;
        }
        if (word.startsWith("$") || word.startsWith("%") && word.length() == 2) {
            return Part.VARIABLE;
        }
        if (URL.matcher(word).matches()) {
            return Part.URL;
        }
        if (word.startsWith("unix:")) {
            return Part.PATH;
        }
        if (ADDRESS.matcher(word).matches()) {
            return Part.ADDRESS;
        }
        if (NUMBER.matcher(word).matches()) {
            return Part.NUMBER;
        }
        if (BOOL.matcher(word).matches()) {
            return Part.BOOL;
        }
        if (word.startsWith("/") || word.startsWith("~/") || word.startsWith("./") || word.startsWith("-/")
                || word.startsWith("!/")) {
            return Part.PATH;
        }
        return Part.VALUE;
    }

    // nginx

    private static void nginx(String text, List<Span> out) {
        int n = text.length();
        int k = 0;
        int index = 0;
        boolean block = false;
        while (k < n) {
            char c = text.charAt(k);
            if (Character.isWhitespace(c)) {
                k++;
                continue;
            }
            if (c == '#') {
                int end = lineEnd(text, k);
                out.add(new Span(k, end, Part.COMMENT));
                k = end;
                continue;
            }
            if (c == '{' || c == '}' || c == ';') {
                out.add(new Span(k, k + 1, Part.PUNCT));
                index = 0;
                block = false;
                k++;
                continue;
            }
            if (c == '"' || c == '\'') {
                int end = quoted(text, k);
                if (block && index > 0) {
                    out.add(new Span(k, end, Part.SECTION));
                } else {
                    variables(text, k, end, Part.STRING, out, false);
                }
                index++;
                k = end;
                continue;
            }
            int start = k;
            // nginx asks for quotes around a regular expression holding a brace or a semicolon: unquoted, they end
            // the word, as they do for nginx.
            while (k < n && !Character.isWhitespace(text.charAt(k)) && ";{}\"'".indexOf(text.charAt(k)) < 0) {
                k++;
            }
            String word = text.substring(start, k);
            if (index == 0) {
                out.add(new Span(start, k, Part.KEY));
                block = NGINX_BLOCKS.contains(word);
            } else if (block) {
                out.add(new Span(start, k, Part.SECTION));
            } else {
                variables(text, start, k, classify(word), out, false);
            }
            index++;
        }
    }

    // sshd_config: Key value, Match starts a block

    private static void spaced(String text, List<Span> out) {
        int k = 0;
        int n = text.length();
        while (k < n) {
            int end = lineEnd(text, k);
            int s = skipBlank(text, k, end);
            if (s < end) {
                char c = text.charAt(s);
                if (c == '#') {
                    out.add(new Span(s, end, Part.COMMENT));
                } else {
                    int keyEnd = s;
                    while (keyEnd < end && !Character.isWhitespace(text.charAt(keyEnd)) && text.charAt(keyEnd) != '=') {
                        keyEnd++;
                    }
                    String key = text.substring(s, keyEnd);
                    boolean match = key.equalsIgnoreCase("Match");
                    out.add(new Span(s, keyEnd, match ? Part.SECTION : Part.KEY));
                    int v = keyEnd;
                    if (v < end && text.charAt(v) == '=') {
                        out.add(new Span(v, v + 1, Part.PUNCT));
                        v++;
                    }
                    words(text, v, end, out, match ? Part.SECTION : null, false);
                }
            }
            k = end + 1;
        }
    }

    // Key=value files: systemd, WireGuard, ini

    private static void ini(String text, List<Span> out, ConfKind kind) {
        int k = 0;
        int n = text.length();
        boolean going = false;
        while (k < n) {
            int end = lineEnd(text, k);
            int s = skipBlank(text, k, end);
            int last = end;
            while (last > s && Character.isWhitespace(text.charAt(last - 1))) {
                last--;
            }
            boolean continues = kind == ConfKind.SYSTEMD && last > s && text.charAt(last - 1) == '\\';
            if (s < end) {
                char c = text.charAt(s);
                if (going) {
                    words(text, s, end, out, null, kind == ConfKind.SYSTEMD);
                } else if (c == '#' || c == ';') {
                    out.add(new Span(s, end, Part.COMMENT));
                } else if (c == '[') {
                    int close = text.indexOf(']', s);
                    int to = close < 0 || close > end ? end : close + 1;
                    out.add(new Span(s, to, Part.SECTION));
                } else {
                    int eq = -1;
                    for (int j = s; j < end; j++) {
                        char d = text.charAt(j);
                        if (d == '=' || kind == ConfKind.GENERIC && d == ':' && j + 1 < end
                                && Character.isWhitespace(text.charAt(j + 1))) {
                            eq = j;
                            break;
                        }
                    }
                    if (eq < 0) {
                        words(text, s, end, out, kind == ConfKind.GENERIC ? Part.KEY : null, false);
                    } else {
                        int keyEnd = eq;
                        while (keyEnd > s && Character.isWhitespace(text.charAt(keyEnd - 1))) {
                            keyEnd--;
                        }
                        out.add(new Span(s, keyEnd, Part.KEY));
                        out.add(new Span(eq, eq + 1, Part.PUNCT));
                        words(text, eq + 1, end, out, null, kind == ConfKind.SYSTEMD);
                    }
                }
            }
            going = continues;
            k = end + 1;
        }
    }

    // .env: KEY=value, export KEY=value

    private static void env(String text, List<Span> out) {
        int k = 0;
        int n = text.length();
        while (k < n) {
            int end = lineEnd(text, k);
            int s = skipBlank(text, k, end);
            if (s < end) {
                if (text.charAt(s) == '#') {
                    out.add(new Span(s, end, Part.COMMENT));
                } else {
                    int from = s;
                    if (text.startsWith("export", s) && s + 6 < end && Character.isWhitespace(text.charAt(s + 6))) {
                        out.add(new Span(s, s + 6, Part.PUNCT));
                        from = skipBlank(text, s + 6, end);
                    }
                    int eq = text.indexOf('=', from);
                    if (eq < 0 || eq > end) {
                        words(text, from, end, out, null, false);
                    } else {
                        out.add(new Span(from, eq, Part.KEY));
                        out.add(new Span(eq, eq + 1, Part.PUNCT));
                        int v = eq + 1;
                        if (v < end && (text.charAt(v) == '"' || text.charAt(v) == '\'')) {
                            int close = quoted(text, v);
                            close = Math.min(close, end);
                            variables(text, v, close, Part.STRING, out, false);
                            comment(text, close, end, out);
                        } else {
                            int stop = v;
                            while (stop < end && !(text.charAt(stop) == '#' && stop > v
                                    && Character.isWhitespace(text.charAt(stop - 1)))) {
                                stop++;
                            }
                            int valueEnd = stop;
                            while (valueEnd > v && Character.isWhitespace(text.charAt(valueEnd - 1))) {
                                valueEnd--;
                            }
                            if (valueEnd > v) {
                                String value = text.substring(v, valueEnd);
                                Part part = value.contains(" ") ? Part.VALUE : classify(value);
                                variables(text, v, valueEnd, part, out, false);
                            }
                            comment(text, stop, end, out);
                        }
                    }
                }
            }
            k = end + 1;
        }
    }

    private static void comment(String text, int from, int end, List<Span> out) {
        int s = skipBlank(text, from, end);
        if (s < end && text.charAt(s) == '#') {
            out.add(new Span(s, end, Part.COMMENT));
        }
    }

    // Pieces

    /** The words of a value, each painted for its shape, or all as {@code as} when given. */
    private static void words(String text, int from, int end, List<Span> out, Part as, boolean specifiers) {
        int k = from;
        while (k < end) {
            char c = text.charAt(k);
            if (Character.isWhitespace(c)) {
                k++;
                continue;
            }
            if (c == '"' || c == '\'') {
                int close = Math.min(quoted(text, k), end);
                variables(text, k, close, as != null ? as : Part.STRING, out, specifiers);
                k = close;
                continue;
            }
            int start = k;
            while (k < end && !Character.isWhitespace(text.charAt(k))) {
                k++;
            }
            String word = text.substring(start, k);
            Part part = as != null ? as : classify(word.startsWith("-") && word.length() > 1
                    && word.charAt(1) == '/' ? word.substring(1) : word);
            if (as == null && (word.startsWith("-") || word.startsWith("@") || word.startsWith("+")
                    || word.startsWith("!")) && word.length() > 1 && word.charAt(1) == '/') {
                part = Part.PATH;
            }
            variables(text, start, k, part, out, specifiers);
        }
    }

    /**
     * A word, with its variables picked out: {@code $name}, {@code ${name}}, and for systemd the {@code %i} kind.
     */
    private static void variables(String text, int start, int end, Part part, List<Span> out, boolean specifiers) {
        if (part == Part.COMMENT || part == Part.KEY || part == Part.SECTION) {
            out.add(new Span(start, end, part));
            return;
        }
        boolean single = end > start && text.charAt(start) == '\'';
        int k = start;
        int run = start;
        while (k < end) {
            char c = text.charAt(k);
            int to = -1;
            if (c == '$' && !single && k + 1 < end) {
                char d = text.charAt(k + 1);
                if (d == '{') {
                    int close = text.indexOf('}', k);
                    to = close < 0 || close >= end ? end : close + 1;
                } else if (Character.isLetterOrDigit(d) || d == '_') {
                    to = k + 1;
                    while (to < end && (Character.isLetterOrDigit(text.charAt(to)) || text.charAt(to) == '_')) {
                        to++;
                    }
                }
            } else if (specifiers && c == '%' && k + 1 < end && Character.isLetter(text.charAt(k + 1))) {
                to = k + 2;
            }
            if (to > k) {
                if (k > run) {
                    out.add(new Span(run, k, part));
                }
                out.add(new Span(k, to, Part.VARIABLE));
                k = to;
                run = to;
            } else {
                k++;
            }
        }
        if (end > run) {
            out.add(new Span(run, end, part));
        }
    }

    static int lineEnd(String text, int from) {
        int end = text.indexOf('\n', from);
        return end < 0 ? text.length() : end;
    }

    private static int skipBlank(String text, int from, int end) {
        int k = from;
        while (k < end && (text.charAt(k) == ' ' || text.charAt(k) == '\t' || text.charAt(k) == '\r')) {
            k++;
        }
        return k;
    }

    /** The end of a quoted piece, past its closing quote; the line's end when it is not closed. */
    static int quoted(String text, int from) {
        char quote = text.charAt(from);
        int k = from + 1;
        while (k < text.length()) {
            char c = text.charAt(k);
            if (c == '\\' && quote == '"' && k + 1 < text.length()) {
                k += 2;
                continue;
            }
            if (c == quote) {
                return k + 1;
            }
            if (c == '\n') {
                return k;
            }
            k++;
        }
        return text.length();
    }
}
